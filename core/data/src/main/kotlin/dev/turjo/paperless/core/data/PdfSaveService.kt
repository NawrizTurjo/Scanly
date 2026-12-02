package dev.turjo.paperless.core.data

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.turjo.paperless.core.model.PdfKey
import dev.turjo.paperless.core.pdf.AndroidPdfSessionManager
import dev.turjo.paperless.core.pdf.MediaStoreSaver
import dev.turjo.paperless.core.pdf.PdfInfo
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SaveResult {
    data class Saved(val uri: Uri) : SaveResult
    data object NotEditable : SaveResult
    data class Failed(val cause: Exception, val backup: File? = null) : SaveResult
}

interface PdfSaveService {
    suspend fun replaceExternal(key: PdfKey, newFile: File): SaveResult
    suspend fun saveCopy(key: PdfKey, newFile: File): SaveResult

    /**
     * Finishes any overwrite a killed process left half done: the original PDF goes back into place and the
     * edited copy is saved to Downloads. Returns how many files were put back.
     */
    suspend fun recoverInterrupted(): Int = 0
}

@Singleton
class SafPdfSaveService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: RoomReaderRepository,
    private val sessions: AndroidPdfSessionManager,
) : PdfSaveService {
    private val resolver = context.contentResolver
    private val saver = MediaStoreSaver(context)
    private val overwriteLock = Mutex()

    private val recoveryDir get() = File(context.filesDir, "reader/recovery")

    override suspend fun replaceExternal(key: PdfKey, newFile: File): SaveResult = withContext(Dispatchers.IO) {
        if (key.isLibraryDocument()) return@withContext SaveResult.NotEditable
        overwriteLock.withLock {
            var backup: File? = null
            var record: File? = null
            var edited: File? = null
            var writeStarted = false
            try {
                val pages = PdfInfo.pageCount(context, newFile)
                val uri = repository.resolveUri(key)
                if (uri.scheme != "content") return@withLock SaveResult.NotEditable
                if (newFile.length() == 0L) throw IOException("Replacement PDF is empty")

                val directory = recoveryDir
                if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Cannot create PDF backup directory")
                // The original, the edit and their checksums must fit before the target is touched.
                val needed = newFile.length() * 2 + (originalLength(uri) ?: newFile.length()) + SPACE_MARGIN
                if (directory.usableSpace < needed) throw IOException("Not enough free space to save safely")

                val id = UUID.randomUUID().toString()
                val original = File(directory, "$id.original.pdf")
                backup = original
                val input = resolver.openInputStream(uri) ?: throw IOException("Cannot read original PDF")
                input.use { source -> original.outputStream().use { source.copyTo(it) } }
                if (PdfInfo.pageCount(context, original) != pages) throw IOException("Replacement page count differs")
                val keptEdit = File(directory, "$id.edit.pdf")
                edited = keptEdit
                newFile.copyTo(keptEdit, overwrite = true)
                val expected = keptEdit.inputStream().use(::sha256)
                val originalSha = original.inputStream().use(::sha256)
                ensureActive()

                // Durable note, written before the target is opened: a provider can truncate the moment the
                // output stream opens, and a killed process cannot roll anything back.
                val note = File(directory, "$id.json")
                record = note
                writeRecord(note, RecoveryRecord(
                    uri.toString(), original.path, keptEdit.path, expected, originalSha,
                    repository.readerTitle(key).orEmpty(),
                ))

                withContext(NonCancellable) {
                    try {
                        keptEdit.inputStream().use { source ->
                            // A provider may truncate and then fail while opening, so count the write as begun first.
                            writeStarted = true
                            val output = resolver.openOutputStream(uri, "wt")
                                ?: throw IOException("Cannot write PDF")
                            output.use { source.copyTo(it) }
                        }
                        val written = resolver.openInputStream(uri)?.use(::sha256)
                        if (written != expected) throw IOException("The saved PDF does not match the edit")
                    } catch (error: Exception) {
                        if (writeStarted) {
                            try {
                                putBack(uri, original, originalSha)
                                // The original is safe again, so the notes can go.
                                note.delete()
                                original.delete()
                                keptEdit.delete()
                                backup = null
                                record = null
                                edited = null
                            } catch (restoreError: Exception) {
                                error.addSuppressed(restoreError)
                            }
                        }
                        throw error
                    } finally {
                        if (writeStarted) sessions.invalidate(key)
                    }
                    original.delete()
                    note.delete()
                    keptEdit.delete()
                    backup = null
                    record = null
                    edited = null
                    SaveResult.Saved(uri)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                SaveResult.Failed(error, backup.takeIf { writeStarted })
            } finally {
                if (!writeStarted) {
                    backup?.delete()
                    record?.delete()
                    edited?.delete()
                }
            }
        }
    }

    override suspend fun recoverInterrupted(): Int = withContext(Dispatchers.IO) {
        overwriteLock.withLock {
            var restored = 0
            val notes = recoveryDir.listFiles { file -> file.extension == "json" }.orEmpty()
            for (note in notes) {
                try {
                    val record = readRecord(note)
                    val original = File(record.backup)
                    val edit = File(record.edit)
                    val uri = Uri.parse(record.uri)
                    if (!original.isFile) {
                        // Nothing to restore from; do not keep a note that can never be acted on.
                        note.delete()
                        edit.delete()
                        continue
                    }
                    val current = try { resolver.openInputStream(uri)?.use(::sha256) } catch (_: Exception) { null }
                    if (current == record.editSha || current == record.originalSha) {
                        // The write either finished or never started: the target is whole.
                        original.delete(); edit.delete(); note.delete()
                        continue
                    }
                    putBack(uri, original, record.originalSha)
                    // The edit is not in the target any more, so keep it where the user can find it.
                    if (edit.isFile) {
                        val title = record.title.substringBeforeLast('.').ifBlank { "Document" }
                            .replace(Regex("""[/\\\p{Cntrl}]"""), "_")
                        try { saver.savePdf(edit, "$title (recovered edit).pdf") } catch (_: Exception) { }
                        edit.delete()
                    }
                    original.delete(); note.delete()
                    restored++
                } catch (_: Exception) {
                    // Keep the note and the backup; the next start tries again.
                }
            }
            restored
        }
    }

    private fun putBack(uri: Uri, original: File, originalSha: String) {
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot restore original PDF")
        output.use { destination -> original.inputStream().use { it.copyTo(destination) } }
        val now = resolver.openInputStream(uri)?.use(::sha256)
        if (now != originalSha) throw IOException("The restored PDF does not match the original")
    }

    private fun originalLength(uri: Uri): Long? = try {
        resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }?.takeIf { it >= 0 }
    } catch (_: Exception) { null }

    private data class RecoveryRecord(
        val uri: String, val backup: String, val edit: String, val editSha: String, val originalSha: String,
        val title: String,
    )

    private fun writeRecord(target: File, record: RecoveryRecord) {
        val json = JSONObject()
            .put("uri", record.uri).put("backup", record.backup).put("edit", record.edit)
            .put("editSha", record.editSha).put("originalSha", record.originalSha).put("title", record.title)
        val temp = File(target.path + ".tmp")
        java.io.FileOutputStream(temp).use { out ->
            out.write(json.toString().toByteArray())
            out.fd.sync()
        }
        if (!temp.renameTo(target)) throw IOException("Cannot write the recovery note")
    }

    private fun readRecord(file: File): RecoveryRecord {
        val json = JSONObject(file.readText())
        return RecoveryRecord(
            json.getString("uri"), json.getString("backup"), json.getString("edit"),
            json.getString("editSha"), json.getString("originalSha"), json.optString("title"),
        )
    }

    override suspend fun saveCopy(key: PdfKey, newFile: File): SaveResult = withContext(Dispatchers.IO) {
        try {
            PdfInfo.pageCount(context, newFile)
            val title = repository.readerTitle(key)?.substringBeforeLast('.')?.ifBlank { "Document" } ?: "Document"
            val filename = title.replace(Regex("""[/\\\p{Cntrl}]"""), "_") + " (edited).pdf"
            SaveResult.Saved(saver.savePdf(newFile, filename))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SaveResult.Failed(error)
        }
    }
}

private const val SPACE_MARGIN = 8L * 1024 * 1024

private fun sha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
