package dev.turjo.paperless.core.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.turjo.paperless.core.pdf.PdfBox
import dev.turjo.paperless.core.pdf.AndroidPdfSessionManager
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** A provider backed by one file whose writes can be made to die the way a killed process would. */
class KillableProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String = "application/pdf"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val writing = mode.contains('w')
        val pfd = ParcelFileDescriptor.open(target, ParcelFileDescriptor.parseMode(mode))
        // The provider has truncated the file by now; dying here leaves it empty.
        if (writing && dieOnWrite) throw ProcessKilled()
        return pfd
    }

    companion object {
        lateinit var target: File
        var dieOnWrite = false
    }
}

/** Not an Exception, so none of the service's own error handling runs, as when the process is killed. */
class ProcessKilled : Error("process killed")

@RunWith(RobolectricTestRunner::class)
class PdfSaveServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, PaperlessDatabase::class.java).build()
    private val repository = RoomReaderRepository(db, context) { document, _ -> document.updatedAt }
    private val sessions = AndroidPdfSessionManager(context, { repository.resolveUri(it) })
    private lateinit var uri: Uri

    @Before
    fun setUp() {
        PdfBox.ensureInit(context)
        Robolectric.setupContentProvider(KillableProvider::class.java, "test.pdfs")
        KillableProvider.target = File(context.cacheDir, "target.pdf").also { writePdf(it, pages = 2) }
        KillableProvider.dieOnWrite = false
        uri = Uri.parse("content://test.pdfs/doc.pdf")
        File(context.filesDir, "reader/recovery").deleteRecursively()
    }

    @After
    fun tearDown() {
        db.close()
        KillableProvider.dieOnWrite = false
    }

    private fun writePdf(file: File, pages: Int) {
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { doc ->
            repeat(pages) { doc.addPage(com.tom_roush.pdfbox.pdmodel.PDPage()) }
            doc.save(file)
        }
    }

    private val published = mutableListOf<String>()
    private var failPublish = false

    private fun service() = SafPdfSaveService(context, repository, sessions) { _, name ->
        if (failPublish) throw java.io.IOException("storage full")
        published += name
        Uri.EMPTY
    }

    private fun recoveryFiles() = File(context.filesDir, "reader/recovery").listFiles().orEmpty().toList()

    @Test
    fun overwriteReplacesTheTargetAndLeavesNoRecoveryFiles() = runBlocking {
        val key = repository.registerExternal(uri, "doc.pdf")
        val edited = File(context.cacheDir, "edited.pdf").also { writePdf(it, pages = 2); it.appendBytes(byteArrayOf(10)) }
        val result = service().replaceExternal(key, edited)
        assertTrue(result is SaveResult.Saved)
        assertArrayEquals(edited.readBytes(), KillableProvider.target.readBytes())
        assertTrue(recoveryFiles().isEmpty())
    }

    @Test
    fun aKilledProcessAfterTruncationIsRecoveredOnTheNextStart() = runBlocking {
        val original = KillableProvider.target.readBytes()
        val key = repository.registerExternal(uri, "doc.pdf")
        val edited = File(context.cacheDir, "edited.pdf").also { writePdf(it, pages = 2); it.appendBytes(byteArrayOf(10)) }

        KillableProvider.dieOnWrite = true
        val killed = try {
            service().replaceExternal(key, edited)
            false
        } catch (_: ProcessKilled) {
            true
        }
        assertTrue(killed)
        // The provider truncated the file and the process died before anything was written.
        assertEquals(0L, KillableProvider.target.length())
        assertFalse(recoveryFiles().isEmpty())

        // A new process: the writes work again, and a fresh service finishes the job.
        KillableProvider.dieOnWrite = false
        val restored = service().recoverInterrupted()
        assertEquals(1, restored)
        assertArrayEquals(original, KillableProvider.target.readBytes())
        assertTrue(recoveryFiles().isEmpty())
    }

    @Test
    fun recoveryLeavesAWholeTargetAlone() = runBlocking {
        val key = repository.registerExternal(uri, "doc.pdf")
        val edited = File(context.cacheDir, "edited.pdf").also { writePdf(it, pages = 2); it.appendBytes(byteArrayOf(10)) }
        KillableProvider.dieOnWrite = true
        try { service().replaceExternal(key, edited) } catch (_: ProcessKilled) { }
        KillableProvider.dieOnWrite = false
        // Pretend the write had in fact completed before the process died.
        KillableProvider.target.writeBytes(edited.readBytes())
        assertEquals(0, service().recoverInterrupted())
        assertArrayEquals(edited.readBytes(), KillableProvider.target.readBytes())
        assertTrue(recoveryFiles().isEmpty())
    }

    @Test
    fun anUnreadableEditNeverTouchesTheTarget() = runBlocking {
        val original = KillableProvider.target.readBytes()
        val key = repository.registerExternal(uri, "doc.pdf")
        val broken = File(context.cacheDir, "broken.pdf").also { it.writeText("not a pdf") }
        val result = service().replaceExternal(key, broken)
        assertTrue(result is SaveResult.Failed)
        assertArrayEquals(original, KillableProvider.target.readBytes())
        assertTrue(recoveryFiles().isEmpty())
    }

    @Test
    fun aNewerValidFileIsNeverOverwrittenByRecovery() = runBlocking {
        val key = repository.registerExternal(uri, "doc.pdf")
        val edited = File(context.cacheDir, "edited.pdf").also { writePdf(it, pages = 2); it.appendBytes(byteArrayOf(10)) }
        KillableProvider.dieOnWrite = true
        try { service().replaceExternal(key, edited) } catch (_: ProcessKilled) { }
        KillableProvider.dieOnWrite = false
        // Someone replaced the truncated file with a different, valid PDF before Scanly started again.
        val newer = File(context.cacheDir, "newer.pdf").also { writePdf(it, pages = 5) }
        KillableProvider.target.writeBytes(newer.readBytes())

        assertEquals(0, service().recoverInterrupted())
        assertArrayEquals(newer.readBytes(), KillableProvider.target.readBytes())
        assertTrue(published.any { it.contains("original before an interrupted save") })
        assertTrue(recoveryFiles().isEmpty())
    }

    @Test
    fun theEditSurvivesUntilItHasBeenSavedSomewhere() = runBlocking {
        val key = repository.registerExternal(uri, "doc.pdf")
        val original = KillableProvider.target.readBytes()
        val edited = File(context.cacheDir, "edited.pdf").also { writePdf(it, pages = 2); it.appendBytes(byteArrayOf(10)) }
        KillableProvider.dieOnWrite = true
        try { service().replaceExternal(key, edited) } catch (_: ProcessKilled) { }
        KillableProvider.dieOnWrite = false

        failPublish = true
        service().recoverInterrupted()
        // The original is back, but the edit has nowhere to go yet, so it stays.
        assertArrayEquals(original, KillableProvider.target.readBytes())
        assertTrue(recoveryFiles().any { it.name.endsWith(".edit.pdf") })

        failPublish = false
        service().recoverInterrupted()
        assertTrue(published.any { it.contains("recovered edit") })
        assertTrue(recoveryFiles().isEmpty())
    }
}
