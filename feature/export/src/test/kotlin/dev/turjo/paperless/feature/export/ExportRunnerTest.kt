package dev.turjo.paperless.feature.export

import androidx.lifecycle.viewModelScope
import dev.turjo.paperless.core.data.DocumentRepository
import dev.turjo.paperless.core.data.PageProcessing
import dev.turjo.paperless.core.model.*
import dev.turjo.paperless.core.ocr.RecognizedText
import dev.turjo.paperless.core.ocr.RecognizedWord
import dev.turjo.paperless.core.pdf.ExportPage
import dev.turjo.paperless.core.pdf.QualityPreset
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ExportRunnerTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var cache: File
    private lateinit var original: File
    private lateinit var processed: File
    private val repository = FakeRepository()
    private val processing = FakeProcessing()
    private lateinit var document: DocumentWithPages
    private var encoded = 0
    private var pdfSources: List<File> = emptyList()

    @Before
    fun setup() {
        cache = temp.newFolder("exports")
        original = temp.newFile("original.jpg").apply { writeBytes(ByteArray(200)) }
        processed = temp.newFile("processed.jpg").apply { writeBytes(ByteArray(100)) }
        val first = page("one", 0, original.path).copy(processedPath = processed.path, processedHash = "stale")
        val second = page("two", 1, original.path)
        document = DocumentWithPages(Document("doc", "Receipt", null, false, false, 0, 0, null, null), listOf(second, first))
        repository.pages.putAll(document.pages.associateBy(Page::id))
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun waitsForRendersAndUsesProcessedThenOriginalInPageOrder() = runTest {
        val first = repository.pages.getValue("one")
        repository.pages["one"] = first.copy(processedPath = null)
        val ops = RecordingPipelineOps()
        runner(pipelineOps = ops).quickShare(document) { files, mime ->
            assertEquals(listOf("Receipt.pdf"), files.map(File::getName))
            assertEquals(PDF_MIME, mime)
            assertTrue(files.single().isFile)
        }
        assertTrue(ops.calls.isEmpty())
        assertEquals(listOf(processed, original), pdfSources)
        assertEquals(listOf("idle:one,two", "render:one", "render:two", "idle:one,two"), processing.calls)
    }

    @Test
    fun failedRenderDoesNotExportStalePixels() = runTest {
        processing.completeRenders = false
        try {
            runner().quickShare(document) { _, _ -> fail("Export must fail") }
            fail("Expected render failure")
        } catch (error: PageRenderException) {
            assertEquals(1, error.pageNumber)
        }
    }

    @Test
    fun bothSharesNormalizedA4PdfAndNumberedJpegs() = runTest {
        val ops = RecordingPipelineOps()
        runner(pipelineOps = ops).share(document, ExportOptions(format = ExportFormat.BOTH), "A/B") { files, mime ->
            assertEquals(listOf("A_B.pdf", "A_B_1.jpg", "A_B_2.jpg"), files.map(File::getName))
            assertEquals("*/*", mime)
            assertEquals("pdf SAME_WIDTH", files.first().readText())
            assertEquals(listOf(PdfStep.SameWidth), ops.steps)
        }
    }

    @Test
    fun pipelineAppliesOnlyToPdfOutputs() = runTest {
        for (format in ExportFormat.entries) {
            val ops = RecordingPipelineOps()
            val options = ExportOptions(format = format, pipeline = PdfPipeline(listOf(PdfStep.Grayscale)))
            runner(pipelineOps = ops).share(document, options, "Receipt") { files, _ ->
                assertEquals(format.pdf, files.any { it.extension == "pdf" })
                files.forEach {
                    assertEquals(if (it.extension == "pdf") "pdf GRAYSCALE" else "jpg", it.readText())
                }
                assertEquals(files.toSet(), requireNotNull(files.first().parentFile).listFiles().orEmpty().toSet())
            }
            assertEquals(if (format.pdf) listOf("GRAYSCALE") else emptyList<String>(), ops.calls)
        }
    }

    @Test
    fun searchableExportRecognizesInPageOrderBeforePdfTransforms() = runTest {
        val ops = RecordingPipelineOps()
        val visited = mutableListOf<String>()
        val progress = mutableListOf<Pair<Int, Int>>()
        val second = repository.pages.getValue("two")
        repository.pages["two"] = second.copy(processedPath = original.path, processedHash = second.paramsHash())
        val word = RecognizedWord("Receipt", 98f, 10f, 20f, 40f, 30f)
        val runner = runner(
            pipelineOps = ops,
            recognize = { id, image, hash ->
                assertEquals(repository.pages.getValue(id).processedPath, image.path)
                assertEquals(repository.pages.getValue(id).paramsHash(), hash)
                visited += id
                RecognizedText(word.text, listOf(word))
            },
        ) { pages, _, output, _ ->
            assertEquals(listOf("one", "two"), visited)
            assertEquals(listOf(listOf(word), listOf(word)), pages.map(ExportPage::words))
            assertTrue(pages.all { it.jpeg.parentFile == output.parentFile && it.jpeg.isFile })
            output.writeText("pdf")
        }
        val options = ExportOptions(pipeline = PdfPipeline(listOf(PdfStep.SearchableText, PdfStep.SameWidth)))
        runner.share(document, options, "Receipt", { done, total -> progress += done to total }) { files, _ ->
            assertEquals("pdf SAME_WIDTH", files.single().readText())
            assertEquals(files.toSet(), files.single().parentFile?.listFiles().orEmpty().toSet())
        }
        assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), progress)
        assertEquals(listOf(PdfStep.SameWidth), ops.steps)
    }

    @Test
    fun dismissClearsPasswordAndKeepsSteps() {
        val preferences = ExportPreferences()
        val model = ExportViewModel("doc", repository, runner(), preferences)
        try {
            val pipeline = PdfPipeline(listOf(PdfStep.Grayscale), password = "")
            model.select(ExportOptions(pipeline = pipeline))
            assertFalse(model.options.value.canExport)
            model.select(ExportOptions(pipeline = pipeline.copy(password = "secret")))
            assertEquals("secret", model.options.value.pipeline.password)
            assertNull(preferences.options.value.pipeline.password)

            model.dismiss()
            assertEquals(PdfPipeline(listOf(PdfStep.Grayscale)), model.options.value.pipeline)
            assertTrue(model.options.value.canExport)
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test
    fun editsStepsAndMovesThemByOneOrMoreRows() {
        val model = ExportViewModel("doc", repository, runner(), ExportPreferences())
        try {
            fun order() = model.options.value.pipeline.steps.map(PdfStep::kind)
            val width = StepKind.SAME_WIDTH
            val gray = StepKind.GRAYSCALE
            val compress = StepKind.COMPRESS
            val layout = StepKind.LAYOUT
            model.addStep(gray)
            model.addStep(gray)
            model.addStep(compress)
            model.addStep(layout)
            assertEquals(listOf(width, gray, compress, layout), order())

            model.moveStep(gray, -1)
            model.moveStep(gray, -1)
            assertEquals(listOf(gray, width, compress, layout), order())
            model.moveStep(gray, 1)
            assertEquals(listOf(width, gray, compress, layout), order())
            model.moveStep(layout, -3)
            assertEquals(listOf(layout, width, gray, compress), order())

            model.updateStep(PdfStep.Compress(QualityPreset.SMALL))
            assertEquals(PdfStep.Compress(QualityPreset.SMALL), model.options.value.pipeline.steps.last())
            model.removeStep(width)
            assertEquals(listOf(layout, gray, compress), order())
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test
    fun estimatesFromFirstPageRatioAndCachesPerQuality() = runTest {
        val runner = runner()
        assertEquals(300L, runner.estimate(document, QualityPreset.HIGH))
        assertEquals(150L, runner.estimate(document, QualityPreset.MEDIUM))
        assertEquals(150L, runner.estimate(document, QualityPreset.MEDIUM))
        assertEquals(1, encoded)
        assertEquals(150L, runner.estimate(document, QualityPreset.SMALL))
        assertEquals(2, encoded)
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun cancellationRemovesPartialOutputsAndSkipsShare() = runTest {
        val started = CompletableDeferred<Unit>()
        val runner = runner { _, _, output, _ ->
            output.writeText("partial")
            started.complete(Unit)
            awaitCancellation()
        }
        val job = launch {
            runner.quickShare(document) { _, _ -> error("Chooser launched after cancellation") }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun sanitizesPathSeparatorsAndReservedFileNames() {
        assertEquals("Scan", sanitizeExportName(" ... "))
        assertEquals("A_B_C_", sanitizeExportName("A/B\\C?"))
        assertEquals("_con.txt", sanitizeExportName("con.txt"))
        assertEquals(60, sanitizeExportName("a".repeat(100)).length)
    }

    private fun runner(
        pipelineOps: PipelineOps = RecordingPipelineOps(),
        recognize: suspend (String, File, String) -> RecognizedText? = { _, _, _ -> error("Unexpected OCR") },
        writePdf: suspend (List<ExportPage>, ExportOptions, File, String) -> Unit =
            { sources, _, file, _ ->
                pdfSources = sources.map(ExportPage::jpeg)
                file.writeText("pdf")
            },
    ) = ExportRunner(
        repository, processing, { cache }, { 100 to 200 },
        { _, _, _, file -> encoded++; file.writeBytes(ByteArray(50)) },
        writePdf,
        { sources, _, folder, name ->
            sources.mapIndexed { index, _ -> File(folder, "${name}_${index + 1}.jpg").apply { writeText("jpg") } }
        },
        { _, _ -> error("Unexpected MediaStore call") },
        pipelineOps,
        recognize,
    )

    private inner class FakeProcessing : PageProcessing {
        val calls = mutableListOf<String>()
        var completeRenders = true
        override val busyPageIds = MutableStateFlow(emptySet<String>())
        override fun enqueueNewPage(pageId: String, filter: PageFilter) = error("Unexpected capture")
        override fun enqueueRender(pageId: String) {
            calls += "render:$pageId"
        }
        override suspend fun awaitIdle(pageIds: Collection<String>) {
            calls += "idle:${pageIds.joinToString(",")}"
            if (completeRenders && calls.size > 1) {
                val page = repository.pages.getValue("one")
                repository.pages["one"] = page.copy(
                    processedPath = processed.path,
                    processedHash = page.paramsHash(),
                )
                val second = repository.pages.getValue("two")
                repository.pages["two"] = second.copy(processedPath = original.path, processedHash = second.paramsHash())
            }
        }
        override suspend fun detectQuad(pageId: String) = error("Unexpected detection")
        override suspend fun originalBitmap(pageId: String, maxSide: Int) = error("Unexpected decode")
        override suspend fun previewBitmap(page: Page, maxSide: Int) = error("Unexpected preview")
        override suspend fun uprightSize(pageId: String) = error("Unexpected lookup")
    }

    private class FakeRepository : DocumentRepository {
        val pages = mutableMapOf<String, Page>()
        override suspend fun getPage(id: String) = pages[id]
        override fun observeLibrary() = unsupported()
        override fun observeDocument(id: String) = flowOf(null)
        override suspend fun updatePage(page: Page) = unsupported()
        override suspend fun addPage(documentId: String, originalFile: File, width: Int, height: Int, at: Int?) =
            unsupported()
        override suspend fun reorderPages(documentId: String, orderedPageIds: List<String>) = unsupported()
        override suspend fun deletePage(pageId: String) = unsupported()
        override suspend fun rotatePage(pageId: String, delta: Int) = unsupported()
        override suspend fun rename(id: String, title: String) = unsupported()
        override suspend fun setFavorite(id: String, isFavorite: Boolean) = unsupported()
        override suspend fun softDelete(id: String) = unsupported()
        override suspend fun restore(id: String) = unsupported()
        override suspend fun commitDraft(draftId: String, title: String, targetDocumentId: String?, insertAt: Int?) =
            unsupported()
        private fun unsupported(): Nothing = error("Unexpected repository call")
    }
}

private fun page(id: String, index: Int, original: String = "unused") = Page(
    id, "doc", index, PageMode.NORMAL, original, 100, 200, null, 0,
    PageFilter.DOCUMENT, 0f, 0f, false, false, null, null, false, 0,
)
