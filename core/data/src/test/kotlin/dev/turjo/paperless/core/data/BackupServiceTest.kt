package dev.turjo.paperless.core.data

import android.graphics.Bitmap
import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.turjo.paperless.core.model.InkRemoval
import dev.turjo.paperless.core.model.PageFilter
import dev.turjo.paperless.core.model.PageMode
import dev.turjo.paperless.core.model.Quad
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupServiceTest {
    @get:Rule val temp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun restoresFoldersDocumentPagesAnnotationsAndTagsAndSkipsExistingIds() = runBlocking {
        val root = temp.newFolder("backup")
        val parent = FolderEntity("parent", "Courses", null, 123, false)
        val folder = FolderEntity("folder", "Notes / cards", parent.id, 234, true)
        val document = DocumentEntity("doc", "Card: 01", folder.id, true, false,
            1, 2, "page-1", null, lastOpenedAt = 123, lastPage = 1, pageCount = 2)
        val annotation = AnnotationEntity("a", "doc:doc", 1, "NOTE", "{}", 0, 1.5f, 345)
        val tag = TagEntity("t1", "Physics", 4, 567)
        val source = storage("source")
        val pages = List(2) { index ->
            val id = "page-$index"
            val files = FileStore(source)
            val original = files.originalFile(id).apply { parentFile!!.mkdirs(); outputStream().use { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) } }
            val processed = files.processedFile(id).apply { outputStream().use { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) } }
            PageEntity(id, document.id, index, PageMode.ID_FRONT, original.path, 250, 300,
                Quad(.1f, .2f, .8f, .2f, .8f, .9f, .1f, .9f), 90, PageFilter.DOCUMENT,
                .15f, .25f, true, true, processed.path, "hash-$index", true, 123, false, InkRemoval.BLUE)
        }
        val backup = database().withDatabase { db ->
            db.folderDao().insert(parent)
            db.folderDao().insert(folder)
            db.documentDao().insertDocument(document)
            for (page in pages) db.documentDao().insertPage(page)
            db.tagDao().insert(tag)
            db.tagDao().insertLinks(listOf(DocumentTagEntity(document.id, tag.id)))
            db.annotationDao().upsert(listOf(annotation))
            service(db, source).backup(FileBackupTree(root), setOf(folder.id)) {}
        }
        assertEquals(1, backup.documents)
        val backupDir = File(root, backup.location)
        assertTrue(File(backupDir, "Notes _ cards/Card_ 01/Card_ 01.pdf").isFile)
        val target = storage("target")
        database().withDatabase { db ->
            val service = service(db, target)
            val tree = FileBackupTree(backupDir)
            assertEquals(1, service.restore(tree) {}.documents)
            assertEquals(setOf(parent, folder), db.folderDao().observeFolders().first().map { it.folder }.toSet())
            val restored = db.documentDao().pages(document.id)
            assertEquals(pages.size, restored.size)
            assertEquals(document.copy(coverPageId = restored[1].id), db.documentDao().document(document.id))
            for ((before, after) in pages.zip(restored)) {
                assertNotEquals(before.id, after.id)
                assertEquals(before.copy(id = after.id, originalPath = after.originalPath,
                    processedPath = after.processedPath), after)
                assertTrue(File(before.originalPath).readBytes().contentEquals(File(after.originalPath).readBytes()))
                assertTrue(File(before.processedPath!!).readBytes().contentEquals(File(after.processedPath!!).readBytes()))
            }
            assertEquals(listOf(annotation), db.annotationDao().all(annotation.pdfKey))
            assertEquals(listOf(tag), db.tagDao().observeDocumentTags(document.id).first())
            db.documentDao().updateDocument(document.copy(title = "Renamed", coverPageId = restored[1].id))
            assertEquals(1, service.restore(tree) {}.skipped)
            assertEquals("Renamed", db.documentDao().document(document.id)?.title)
        }
    }

    @Test
    fun restoresLegacyManifestWithoutTags() = runBlocking {
        val root = temp.newFolder("legacy")
        File(root, "library.json").writeText(
            """
            {"schemaVersion":1,"folders":[{"id":"old","name":"Legacy","createdAt":1,"isPrivate":false}],
             "documents":[{"id":"doc","title":"Legacy PDF","folderId":"old","isFavorite":false,
             "createdAt":1,"updatedAt":1,"lastOpenedAt":0,"lastPage":0,"pageCount":0,"folderDirectory":"Legacy","documentDirectory":"Legacy PDF",
             "pages":[],"annotations":[]}]}
            """.trimIndent(),
        )
        File(root, "Legacy/Legacy PDF").apply {
            resolve("orig").mkdirs()
            resolve("proc").mkdirs()
            fixture("text-vector.pdf").copyTo(resolve("Legacy PDF.pdf"))
        }
        database().withDatabase { db ->
            assertEquals(1, service(db, storage("legacy-target")).restore(FileBackupTree(root)) {}.documents)
            assertEquals("Legacy PDF", db.documentDao().document("doc")?.title)
            assertTrue(db.tagDao().all().isEmpty())
            assertTrue(db.tagDao().links().isEmpty())
        }
    }

    @Test
    fun rejectsEmptyArchiveWithoutPublishingDocument() = runBlocking {
        val root = temp.newFolder("empty-archive")
        File(root, "library.json").writeText(
            """{"schemaVersion":1,"folders":[],"documents":[{"id":"bad","title":"Bad PDF",
            "isFavorite":false,"createdAt":1,"updatedAt":1,"lastOpenedAt":0,"lastPage":0,
            "pageCount":0,"folderDirectory":"Unfiled","documentDirectory":"Bad PDF",
            "pages":[],"annotations":[]}]}""",
        )
        File(root, "Unfiled/Bad PDF").apply {
            resolve("orig").mkdirs()
            resolve("proc").mkdirs()
            resolve("Bad PDF.pdf").writeBytes(byteArrayOf())
        }
        database().withDatabase { db ->
            val result = service(db, storage("empty-target")).restore(FileBackupTree(root)) {}
            assertEquals("failed", result.outcomes.single().status)
            assertEquals(null, db.documentDao().document("bad"))
        }
    }

    @Test
    fun rejectsUnsupportedSchemaBeforeImporting() = runBlocking {
        val root = temp.newFolder("future")
        File(root, "library.json").writeText("""{"schemaVersion":99}""")
        database().withDatabase { db ->
            val error = runCatching { service(db, storage("target")).restore(FileBackupTree(root)) {} }.exceptionOrNull()
            assertEquals("Unsupported backup schema version: 99", error?.message)
            assertTrue(db.folderDao().observeFolders().first().isEmpty())
        }
    }

    private fun png(): ByteArray = java.io.ByteArrayOutputStream().also {
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    /** One saved document with one page, plus whatever [extra] adds to the source storage and database. */
    private fun seeded(
        source: Context,
        db: PaperlessDatabase,
        extra: (FileStore, PageEntity) -> Unit = { _, _ -> },
        annotations: List<AnnotationEntity> = emptyList(),
    ): PageEntity {
        val files = FileStore(source)
        val id = "page-0"
        val original = files.originalFile(id).apply { parentFile!!.mkdirs(); writeBytes(png()) }
        val processed = files.processedFile(id).apply { writeBytes(png()) }
        val document = DocumentEntity("doc", "Card", null, false, false, 1, 2, id, null,
            lastOpenedAt = 0, lastPage = 0, pageCount = 1)
        val page = PageEntity(id, document.id, 0, PageMode.NORMAL, original.path, 2, 2,
            Quad(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), 0, PageFilter.DOCUMENT,
            0f, 0f, false, false, processed.path, "h", false, 1, false, InkRemoval.BLUE)
        kotlinx.coroutines.runBlocking {
            db.documentDao().insertDocument(document)
            db.documentDao().insertPage(page)
            if (annotations.isNotEmpty()) db.annotationDao().upsert(annotations)
        }
        extra(files, page)
        return page
    }

    private fun backupOf(source: Context, db: PaperlessDatabase, root: File): File {
        val result = runBlocking { service(db, source).backup(FileBackupTree(root), null) {} }
        return File(root, result.location)
    }

    @Test
    fun signaturesOnScansAndInReaderMarksSurviveARoundTrip() = runBlocking {
        val source = storage("sig-source")
        val scanSignature = "11111111-1111-1111-1111-111111111111"
        val markSignature = "22222222-2222-2222-2222-222222222222"
        val mark = AnnotationEntity("m", "doc:doc", 0, "SIGNATURE",
            """{"signature":{"id":"$markSignature","bounds":[0.1,0.1,0.4,0.2]}}""", 0, 1f, 5)
        val backupDir = database().withDatabase { db ->
            seeded(source, db, { files, page ->
                files.signaturePlacements(page.id).writeText(
                    """[{"id":"$scanSignature","bounds":[0.2,0.2,0.5,0.3]}]""",
                )
                placedSignatureFile(source, scanSignature).apply { parentFile!!.mkdirs(); writeBytes(png()) }
                placedSignatureFile(source, markSignature).apply { parentFile!!.mkdirs(); writeBytes(png()) }
            }, listOf(mark))
            backupOf(source, db, temp.newFolder("sig-backup"))
        }
        val target = storage("sig-target")
        database().withDatabase { db ->
            assertEquals(1, service(db, target).restore(FileBackupTree(backupDir)) {}.documents)
            val restored = db.documentDao().pages("doc").single()
            val placements = FileStore(target).signaturePlacements(restored.id).readSignatures()
            assertEquals(listOf(scanSignature), placements.map { it.signatureId })
            assertTrue(placedSignatureFile(target, scanSignature).isFile)
            assertTrue(placedSignatureFile(target, markSignature).isFile)
            assertEquals(listOf(mark), db.annotationDao().all(mark.pdfKey))
        }
    }

    @Test
    fun aDamagedOriginalIsNotPublishedAndAnIntactRetryRestoresIt() = runBlocking {
        val source = storage("damage-source")
        val backupDir = database().withDatabase { db ->
            seeded(source, db)
            backupOf(source, db, temp.newFolder("damage-backup"))
        }
        val original = backupDir.walkTopDown().first { it.isFile && it.parentFile.name == "orig" }
        val intact = original.readBytes()
        original.writeBytes(byteArrayOf())

        val target = storage("damage-target")
        database().withDatabase { db ->
            val first = service(db, target).restore(FileBackupTree(backupDir)) {}
            assertEquals(0, first.documents)
            assertEquals("failed", first.outcomes.single().status)
            assertEquals(null, db.documentDao().document("doc"))
            assertTrue(File(target.filesDir, "pages").walkTopDown().none { it.isFile })

            original.writeBytes(intact)
            assertEquals(1, service(db, target).restore(FileBackupTree(backupDir)) {}.documents)
            assertTrue(File(db.documentDao().pages("doc").single().originalPath).isFile)
        }
    }

    @Test
    fun aFlippedByteFailsTheChecksumEvenWhenTheSizeMatches() = runBlocking {
        val source = storage("flip-source")
        val backupDir = database().withDatabase { db ->
            seeded(source, db)
            backupOf(source, db, temp.newFolder("flip-backup"))
        }
        val processed = backupDir.walkTopDown().first { it.isFile && it.parentFile.name == "proc" }
        val bytes = processed.readBytes()
        // Keep the PNG signature and size, damage the data after it.
        bytes[bytes.size - 5] = (bytes[bytes.size - 5].toInt() xor 0x55).toByte()
        processed.writeBytes(bytes)
        database().withDatabase { db ->
            val result = service(db, storage("flip-target")).restore(FileBackupTree(backupDir)) {}
            assertEquals(0, result.documents)
            assertTrue(result.outcomes.single().reason.orEmpty().contains("checksum", ignoreCase = true))
        }
    }

    @Test
    fun aFailureMidRestoreLeavesExistingDocumentsUntouched() = runBlocking {
        val source = storage("keep-source")
        val backupDir = database().withDatabase { db ->
            seeded(source, db)
            backupOf(source, db, temp.newFolder("keep-backup"))
        }
        File(backupDir, "library.json").let { manifest ->
            // A second document that points at files that are not there.
            val json = org.json.JSONObject(manifest.readText())
            val broken = org.json.JSONObject(json.getJSONArray("documents").getJSONObject(0).toString())
                .put("id", "ghost").put("title", "Ghost").put("documentDirectory", "Ghost")
            json.getJSONArray("documents").put(broken)
            manifest.writeText(json.toString())
        }
        val target = storage("keep-target")
        database().withDatabase { db ->
            val existing = DocumentEntity("kept", "Kept", null, false, false, 1, 1, null, null,
                lastOpenedAt = 0, lastPage = 0, pageCount = 0)
            db.documentDao().insertDocument(existing)
            val result = service(db, target).restore(FileBackupTree(backupDir)) {}
            assertEquals(1, result.documents)
            assertTrue(result.outcomes.any { it.title == "Ghost" && it.status == "failed" })
            assertEquals(existing, db.documentDao().document("kept"))
            assertEquals(null, db.documentDao().document("ghost"))
        }
    }

    @Test
    fun aDamagedOrMissingSignatureImageFailsTheDocumentInsteadOfDroppingIt() = runBlocking {
        val source = storage("sigbad-source")
        val signature = "33333333-3333-3333-3333-333333333333"
        val backupDir = database().withDatabase { db ->
            seeded(source, db, { files, page ->
                files.signaturePlacements(page.id).writeText("""[{"id":"$signature","bounds":[0.2,0.2,0.5,0.3]}]""")
                placedSignatureFile(source, signature).apply { parentFile!!.mkdirs(); writeBytes(png()) }
            })
            backupOf(source, db, temp.newFolder("sigbad-backup"))
        }
        val image = backupDir.walkTopDown().first { it.isFile && it.name == "$signature.png" }
        val intact = image.readBytes()
        image.writeBytes(intact.copyOf(intact.size / 2))
        database().withDatabase { db ->
            val damaged = service(db, storage("sigbad-target")).restore(FileBackupTree(backupDir)) {}
            assertEquals(0, damaged.documents)
            assertEquals(null, db.documentDao().document("doc"))
        }
        image.delete()
        database().withDatabase { db ->
            val missing = service(db, storage("sigbad-target2")).restore(FileBackupTree(backupDir)) {}
            assertEquals(0, missing.documents)
        }
        image.writeBytes(intact)
        database().withDatabase { db ->
            assertEquals(1, service(db, storage("sigbad-target3")).restore(FileBackupTree(backupDir)) {}.documents)
        }
    }

    private fun database() = Room.inMemoryDatabaseBuilder(app, PaperlessDatabase::class.java).build()

    private fun storage(name: String): Context {
        val directory = temp.newFolder(name)
        return object : ContextWrapper(app) {
            override fun getFilesDir() = File(directory, "files")
            override fun getCacheDir() = File(directory, "cache")
        }
    }

    private fun service(db: PaperlessDatabase, context: Context) = BackupService(db, context, FileStore(context)) { doc, file ->
        fixture("text-vector.pdf").copyTo(file, overwrite = true)
        doc.updatedAt
    }
}

internal fun fixture(name: String) = File(requireNotNull(System.getProperty("paperless.pdfFixtures")), name)

internal inline fun <T> PaperlessDatabase.withDatabase(block: (PaperlessDatabase) -> T): T =
    try {
        block(this)
    } finally {
        close()
    }

