package dev.turjo.paperless.core.data

import dev.turjo.paperless.core.imaging.SignatureInk
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Log
import dev.turjo.paperless.core.imaging.BookSplitter
import dev.turjo.paperless.core.imaging.Geometry
import dev.turjo.paperless.core.imaging.IdCardComposer
import dev.turjo.paperless.core.imaging.IdCardLayout
import dev.turjo.paperless.core.imaging.InkColour
import dev.turjo.paperless.core.imaging.OpenCv
import dev.turjo.paperless.core.imaging.PageTools
import dev.turjo.paperless.core.imaging.ProcessParams
import dev.turjo.paperless.core.imaging.ProcessResult
import dev.turjo.paperless.core.imaging.detectOnFile
import dev.turjo.paperless.core.imaging.refineOnFile
import dev.turjo.paperless.core.model.Page
import dev.turjo.paperless.core.model.PageBlankInfo
import dev.turjo.paperless.core.model.PageFilter
import dev.turjo.paperless.core.model.PageMode
import dev.turjo.paperless.core.model.UserSettings
import dev.turjo.paperless.core.model.Quad
import dev.turjo.paperless.core.model.paramsHash
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import dev.turjo.paperless.core.imaging.PageProcessor as ImagingPageProcessor

data class PixelSize(val width: Int, val height: Int)

interface PageProcessing {
    val busyPageIds: StateFlow<Set<String>>
    fun enqueueNewPage(pageId: String, filter: PageFilter)
    fun enqueueNewPage(pageId: String, mode: PageMode, filter: PageFilter) =
        enqueueNewPage(pageId, filter)
    /**
     * [hint] is the quad the live camera overlay held steady at capture (normalized upright TL, TR, BR, BL). Plain
     * pages then only refine it instead of running the full search.
     */
    fun enqueueNewPage(pageId: String, mode: PageMode, filter: PageFilter, hint: FloatArray?) =
        enqueueNewPage(pageId, mode, filter)
    suspend fun createIdComposite(sourceIds: List<String>): Boolean = false

    fun enqueueNewPage(pageId: String, mode: PageMode = PageMode.NORMAL, hint: FloatArray? = null) =
        enqueueNewPage(pageId, mode, PageFilter.DOCUMENT, hint)
    suspend fun updateIdLayout(pageId: String, layout: IdCardLayout): Boolean = false
    fun enqueueRender(pageId: String)

    /** Rebuilds ID card sheets of [documentId] that went stale, for example after one of their sides was deleted. */
    fun refreshStaleSheets(documentId: String) {}
    suspend fun awaitIdle(pageIds: Collection<String>)
    suspend fun detectQuad(pageId: String): Quad?
    /** The book fold inside [quad] as (topX, topY, bottomX, bottomY) in upright pixels, or null if none is clear. */
    suspend fun findFold(pageId: String, quad: Quad): FloatArray? = null
    suspend fun originalBitmap(pageId: String, maxSide: Int): Bitmap
    suspend fun previewBitmap(page: Page, maxSide: Int): Bitmap
    suspend fun uprightSize(pageId: String): PixelSize?
    suspend fun blankInfo(pageIds: List<String>): List<PageBlankInfo> =
        throw UnsupportedOperationException("Blank-page detection unavailable")
    suspend fun skewAngle(page: Page): Double? = null
}

/**
 * Full-resolution work runs on one thread of an app-wide scope: pages keep processing after the screen that
 * asked for them closes, and at most one 12 MP page is in memory at a time (PRD Â§6). Previews use a cached
 * downsampled upright copy of the original so editor feedback stays fast.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class QueuedPageProcessing internal constructor(
    private val documents: DocumentRepository,
    private val files: FileStore,
    private val thumbnails: ThumbnailMaker,
    private val scope: CoroutineScope,
    private val settings: Flow<UserSettings> = flowOf(UserSettings()),
    private val renderPage: ((File, ProcessParams, File) -> ProcessResult)? = null,
) : PageProcessing {
    @Inject
    constructor(
        documents: DocumentRepository,
        files: FileStore,
        thumbnails: ThumbnailMaker,
        @ApplicationScope scope: CoroutineScope,
        settings: SettingsRepository,
    ) : this(documents, files, thumbnails, scope, settings.settings)

    // Two pages at a time (a 12 MP page needs ~150 MB of native memory while it renders); one job per page at a time.
    private val worker = Dispatchers.Default.limitedParallelism(PARALLEL_PAGES)
    private val slots = Semaphore(PARALLEL_PAGES)
    private val pageLocks = ConcurrentHashMap<String, Mutex>()
    private val compositeLock = Mutex()
    private val previewLock = Mutex()
    private val processor = ImagingPageProcessor()
    private val pending = mutableMapOf<String, Int>()
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    private val sizes = ConcurrentHashMap<String, PixelSize>()

    override val busyPageIds: StateFlow<Set<String>> = busy.asStateFlow()

    override fun enqueueNewPage(pageId: String, filter: PageFilter) =
        enqueueNewPage(pageId, PageMode.NORMAL, filter)

    override fun enqueueNewPage(pageId: String, mode: PageMode, filter: PageFilter) =
        enqueueNewPage(pageId, mode, filter, null)

    override fun enqueueNewPage(pageId: String, mode: PageMode, filter: PageFilter, hint: FloatArray?) =
        prepareNewPage(pageId, mode, filter, hint)

    override fun enqueueNewPage(pageId: String, mode: PageMode, hint: FloatArray?) =
        prepareNewPage(pageId, mode, null, hint)

    private fun prepareNewPage(pageId: String, mode: PageMode, filter: PageFilter?, hint: FloatArray?) = submit(pageId) {
        val page = documents.getPage(pageId) ?: return@submit
        val defaults = settings.first()
        val source = File(page.originalPath)
        val detectStart = System.nanoTime()
        val fromHint = hint?.takeIf { mode == PageMode.NORMAL || mode == PageMode.WHITEBOARD }?.let { start ->
            runCatching { refineOnFile(source, start) }
                .onFailure { Log.w(TAG, "Hint refinement failed for $pageId", it) }
                .getOrNull()
        }
        val detected = fromHint ?: runCatching { detectOnFile(source, aspectPrior = mode.cardAspect()).quad }
            .onFailure { Log.w(TAG, "Detection failed for $pageId", it) }
            .getOrNull()
        Log.d(TIMING, "detect ${(System.nanoTime() - detectStart) / 1_000_000} ms")
        val isCard = mode.cardAspect() != null
        val prepared = page.copy(
            mode = mode,
            quad = detected?.let(Quad::fromArray),
            filter = when {
                isCard -> PageFilter.AUTO
                mode == PageMode.WHITEBOARD -> PageFilter.WHITEBOARD
                filter != null -> filter
                mode == PageMode.NORMAL -> defaults.defaultScanFilter
                else -> PageFilter.DOCUMENT
            },
            glareFix = isCard || mode == PageMode.WHITEBOARD || page.glareFix,
            deskew = !isCard && defaults.defaultScanDeskew,
        )
        if (mode == PageMode.BOOK_L) {
            val halves = detected?.let {
                runCatching { BookSplitter.split(source, it) }
                    .onFailure { error -> Log.w(TAG, "Book split failed for $pageId", error) }
                    .getOrNull()
            }
            if (halves != null) {
                val left = prepared.copy(quad = Quad.fromArray(halves.first))
                val right = documents.splitBookPage(left, Quad.fromArray(halves.second))
                try {
                    render(pageId)
                } finally {
                    render(right.id)
                }
                return@submit
            } else {
                documents.updatePage(prepared.copy(mode = PageMode.NORMAL))
            }
        } else {
            documents.updatePage(prepared)
        }
        render(pageId)
    }

    override suspend fun createIdComposite(sourceIds: List<String>): Boolean {
        require(sourceIds.size in 2..6)
        awaitIdle(sourceIds)
        return withContext(worker) {
            slots.withPermit {
                compositeLock.withLock {
                    if (documents.getPage(idCompositeId(sourceIds.last())) != null) return@withLock true
                    val sources = sourceIds.map { documents.getPage(it) ?: return@withLock false }
                    val layout = IdCardLayout()
                    composeIdCard(sources, layout, sources.indices.toList()) { output ->
                        documents.addIdComposite(sources, output, IdCardComposer.PAGE_WIDTH, IdCardComposer.PAGE_HEIGHT)
                        true
                    }
                }
            }
        }
    }

    override suspend fun updateIdLayout(pageId: String, layout: IdCardLayout): Boolean {
        markPending(pageId)
        try {
            return withContext(worker) {
                slots.withPermit {
                    compositeLock.withLock {
                        val composite = documents.idComposite(pageId) ?: return@withLock false
                        recomposeIdCardLocked(composite.copy(layout = layout))
                    }
                }
            }
        } finally {
            markFinished(pageId)
        }
    }

    private suspend fun recomposeIdCardLocked(composite: IdComposite): Boolean {
        val page = documents.getPage(composite.pageId) ?: return false
        val sources = composite.layout.sourceOrder(composite.sourceIds.size).mapNotNull { index ->
            val id = composite.sourceIds[index] ?: return@mapNotNull null
            val source = documents.getPage(id)?.takeIf { it.documentId == page.documentId }
            source?.let { index to it }
        }
        if (sources.isEmpty()) return false
        return composeIdCard(sources.map { it.second }, composite.layout, sources.map { it.first }) {
            documents.replaceIdComposite(composite, it)
        }
    }

    private suspend fun composeIdCard(
        sources: List<Page>, layout: IdCardLayout, indices: List<Int>, save: suspend (File) -> Boolean,
    ): Boolean {
        val images = sources.map { it.processedPath?.let(::File)?.takeIf(File::isFile) ?: return false }
        val output = files.newTempFile(".jpg")
        try {
            IdCardComposer.compose(images, output, layout, indices)
            return save(output)
        } finally {
            output.delete()
        }
    }

    private fun PageMode.cardAspect(): Float? =
        if (this == PageMode.ID_FRONT || this == PageMode.ID_BACK) 1.586f else null

    internal suspend fun shrinkWhileIdle(pageId: String, shrink: suspend () -> Boolean): Boolean {
        val lock = pageLocks.getOrPut(pageId) { Mutex() }
        if (!lock.tryLock()) return false
        try {
            if (pageId in busyPageIds.value) return false
            return previewLock.withLock {
                if (!shrink()) return@withLock false
                sizes.remove(pageId)
                File(files.pageDir(pageId), "preview-src.jpg").delete()
                true
            }
        } finally {
            lock.unlock()
        }
    }

    override fun enqueueRender(pageId: String) = submit(pageId) { render(pageId) }

    override fun refreshStaleSheets(documentId: String) {
        scope.launch(worker) {
            runCatching {
                documents.observeDocument(documentId).first()?.pages.orEmpty()
                    .filter { it.isIdComposite && it.processedHash != it.paramsHash() }
                    .forEach { enqueueRender(it.id) }
            }.onFailure { Log.w(TAG, "Sheet refresh failed for $documentId", it) }
        }
    }

    override suspend fun awaitIdle(pageIds: Collection<String>) {
        val related = pageIds.toMutableSet()
        for (id in pageIds) {
            val composite = documents.idComposite(id) ?: continue
            related.addAll(composite.sourceIds.filterNotNull())
        }
        busy.first { current -> related.none(current::contains) }
        for (id in pageIds) {
            val sheet = documents.getPage(id)?.takeIf { it.isIdComposite } ?: continue
            if (sheet.processedHash != sheet.paramsHash() || sheetOlderThanSides(sheet)) {
                withContext(worker) { slots.withPermit { render(id) } }
            }
        }
    }

    override suspend fun detectQuad(pageId: String): Quad? = withContext(worker) {
        val page = documents.getPage(pageId) ?: return@withContext null
        detectOnFile(File(page.originalPath), aspectPrior = page.mode.cardAspect()).quad?.let(Quad::fromArray)
    }

    override suspend fun findFold(pageId: String, quad: Quad): FloatArray? = withContext(worker) {
        val page = documents.getPage(pageId) ?: return@withContext null
        val left = runCatching { BookSplitter.split(File(page.originalPath), quad.toArray()) }
            .onFailure { Log.w(TAG, "Fold search failed for $pageId", it) }
            .getOrNull()?.first ?: return@withContext null
        floatArrayOf(left[2], left[3], left[4], left[5])
    }

    override suspend fun originalBitmap(pageId: String, maxSide: Int): Bitmap = withContext(Dispatchers.IO) {
        val page = requireNotNull(documents.getPage(pageId)) { "No page $pageId" }
        decodeUpright(File(page.originalPath), maxSide)
    }

    override suspend fun previewBitmap(page: Page, maxSide: Int): Bitmap = previewLock.withLock {
        withContext(Dispatchers.Default) {
            val source = previewSource(page)
            val upright = uprightSizeOf(page)
            val scale = source.second.width.toFloat() / upright.width
            val out = files.newTempFile(".jpg")
            try {
                processor.process(source.first, page.toParams(scale), out, jpegQuality = 90)
                BitmapFactory.decodeFile(out.path, BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(out, maxSide)
                }) ?: error("Preview decode failed for ${page.id}")
            } finally {
                out.delete()
            }
        }
    }

    override suspend fun uprightSize(pageId: String): PixelSize? = withContext(Dispatchers.IO) {
        documents.getPage(pageId)?.let(::uprightSizeOf)
    }

    private fun markPending(pageId: String) {
        synchronized(pending) {
            pending.merge(pageId, 1, Int::plus)
            busy.update { it + pageId }
        }
    }

    private fun markFinished(pageId: String) {
        synchronized(pending) {
            val left = pending.merge(pageId, -1, Int::plus) ?: 0
            if (left <= 0) {
                pending.remove(pageId)
                busy.update { it - pageId }
            }
        }
    }

    private fun submit(pageId: String, block: suspend () -> Unit) {
        markPending(pageId)
        scope.launch(worker) {
            var sheets = emptyList<String>()
            try {
                pageLocks.getOrPut(pageId) { Mutex() }.withLock {
                    slots.withPermit {
                        // The ID card sheet built from this side is out of date until the render ends.
                        sheets = linkedSheets(pageId)
                        sheets.forEach(::markPending)
                        block()
                    }
                }
            } catch (error: Exception) {
                Log.e(TAG, "Processing failed for $pageId", error)
            } finally {
                sheets.forEach(::markFinished)
                markFinished(pageId)
            }
        }
    }

    private suspend fun linkedSheets(pageId: String): List<String> = runCatching {
        documents.getPage(pageId)?.let { documents.idCompositesFor(it) }.orEmpty().map { it.pageId }
    }.getOrDefault(emptyList())

    private suspend fun render(pageId: String) {
        val page = documents.getPage(pageId) ?: return
        if (page.isIdComposite) {
            // A sheet is stale after a side was deleted (hash cleared) or when a side was rendered
            // after the sheet was written (interrupted or failed refresh).
            if (page.processedHash != page.paramsHash() || sheetOlderThanSides(page)) {
                compositeLock.withLock { documents.idComposite(pageId)?.let { recomposeIdCardLocked(it) } }
            }
            return
        }
        val hash = page.paramsHash()
        val processed = files.processedFile(pageId)
        if (page.processedHash == hash && page.processedPath?.let { File(it).isFile } == true) {
            refreshIdComposites(page)
            return
        }
        val original = File(page.originalPath)
        val params = page.toParams(1f)
        val result = renderPage?.invoke(original, params, processed) ?: processor.process(original, params, processed)
        val thumbStart = System.nanoTime()
        thumbnails.make(processed, pageId)
        Log.d(TIMING, "thumbnail ${(System.nanoTime() - thumbStart) / 1_000_000} ms")
        // Re-read: the user may have edited the page while it rendered; keep their params, record what we rendered.
        val latest = documents.getPage(pageId) ?: return
        documents.updatePage(
            latest.copy(processedPath = processed.path, processedHash = hash, glareWarning = result.glareWarning),
        )
        if (latest.paramsHash() != hash) render(pageId) else refreshIdComposites(latest)
    }

    private suspend fun sheetOlderThanSides(sheet: Page): Boolean {
        val composite = documents.idComposite(sheet.id) ?: return false
        val written = sheet.processedPath?.let(::File)?.lastModified() ?: return true
        val newest = composite.sourceIds.filterNotNull()
            .mapNotNull { documents.getPage(it)?.processedPath?.let(::File)?.takeIf(File::isFile)?.lastModified() }
            .maxOrNull() ?: return false
        return newest > written
    }

    private suspend fun refreshIdComposites(page: Page) {
        documents.idCompositesFor(page).forEach { composite ->
            compositeLock.withLock {
                documents.idComposite(composite.pageId)?.let { recomposeIdCardLocked(it) }
            }
        }
    }

    private fun Page.toParams(scale: Float) = ProcessParams(
        quad = quad?.toArray()?.let { q -> FloatArray(8) { q[it] * scale } },
        rotation = rotation,
        filter = filter.name,
        brightness = brightness,
        contrast = contrast,
        shadowFix = shadowFix,
        glareFix = glareFix,
        snapToPaper = mode.cardAspect() == null,
        deskew = deskew,
        inkRemoval = inkRemoval?.name,
        signatures = signatures.map { (id, rect) ->
            SignatureInk(
                files.signatureImage(id), rect.left, rect.top, rect.right, rect.bottom,
            )
        },
    )

    /** An upright (EXIF applied, tag removed) copy of the original, long side â‰¤ PREVIEW_SOURCE_SIDE. */
    private fun previewSource(page: Page): Pair<File, PixelSize> {
        val file = File(files.pageDir(page.id), "preview-src.jpg")
        if (!file.isFile) {
            val bitmap = decodeUpright(File(page.originalPath), PREVIEW_SOURCE_SIDE)
            val temp = File(file.parentFile, "preview-src.tmp")
            FileOutputStream(temp).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bitmap.recycle()
            check(temp.renameTo(file)) { "Could not write $file" }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return file to PixelSize(bounds.outWidth, bounds.outHeight)
    }

    private fun uprightSizeOf(page: Page): PixelSize = sizes.getOrPut(page.id) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(page.originalPath, bounds)
        if (isTransposed(orientation(File(page.originalPath)))) PixelSize(bounds.outHeight, bounds.outWidth)
        else PixelSize(bounds.outWidth, bounds.outHeight)
    }

    private fun decodeUpright(file: File, maxSide: Int): Bitmap {
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sampleSize(file, maxSide)
        }) ?: error("Cannot decode $file")
        val o = orientation(file)
        val matrix = Matrix().apply {
            when (o) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(-90f)
            }
        }
        val longSide = maxOf(decoded.width, decoded.height)
        if (longSide > maxSide) matrix.postScale(maxSide.toFloat() / longSide, maxSide.toFloat() / longSide)
        if (matrix.isIdentity) return decoded
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { if (it !== decoded) decoded.recycle() }
    }

    private fun sampleSize(file: File, maxSide: Int): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    private fun orientation(file: File) =
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

    private fun isTransposed(o: Int) = o in ExifInterface.ORIENTATION_TRANSPOSE..ExifInterface.ORIENTATION_ROTATE_270

    private companion object {
        const val TAG = "PageProcessing"
        const val TIMING = "ScanTiming"
        const val PARALLEL_PAGES = 2
        const val PREVIEW_SOURCE_SIDE = 1600
    }

    override suspend fun blankInfo(pageIds: List<String>): List<PageBlankInfo> = withContext(worker) {
        awaitIdle(pageIds)
        OpenCv.ensureLoaded()
        pageIds.map { id ->
            val page = documents.getPage(id)
            val file = page?.processedPath?.let(::File)?.takeIf(File::isFile)
            if (file == null || page.processedHash != page.paramsHash()) return@map PageBlankInfo(id, false)
            val bitmap = decodeUpright(file, 800)
            val image = Mat()
            try {
                Utils.bitmapToMat(bitmap, image)
                Imgproc.cvtColor(image, image, Imgproc.COLOR_RGBA2BGR)
                PageBlankInfo(id, PageTools.inkFraction(image) < 0.001)
            } finally {
                image.release()
                bitmap.recycle()
            }
        }
    }

    override suspend fun skewAngle(page: Page): Double? = previewLock.withLock {
        withContext(Dispatchers.Default) {
            OpenCv.ensureLoaded()
            val source = previewSource(page)
            val scale = source.second.width.toFloat() / uprightSizeOf(page).width
            var image = Imgcodecs.imread(source.first.path, Imgcodecs.IMREAD_COLOR)
            try {
                if (image.empty()) return@withContext null
                page.toParams(scale).quad?.let { quad ->
                    val warped = Geometry.warp(image, quad)
                    image.release()
                    image = warped
                }
                page.inkRemoval?.let { ink ->
                    val cleaned = PageTools.removeInk(image, InkColour.valueOf(ink.name))
                    image.release()
                    image = cleaned
                }
                val (angle, confidence) = PageTools.estimateSkew(image)
                angle.takeIf { confidence >= 0.25 && kotlin.math.abs(it) >= 0.3 }
            } finally {
                image.release()
            }
        }
    }
}
