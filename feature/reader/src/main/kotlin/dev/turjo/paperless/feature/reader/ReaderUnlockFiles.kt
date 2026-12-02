package dev.turjo.paperless.feature.reader

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.turjo.paperless.core.data.ReaderRepository
import dev.turjo.paperless.core.model.PdfKey
import dev.turjo.paperless.core.pdf.tools.PdfPassword
import dev.turjo.paperless.core.pdf.AndroidPdfSessionManager
import dev.turjo.paperless.core.pdf.PdfDocumentHandle
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ReaderUnlockFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ReaderRepository,
) {
    private val files = mutableMapOf<PdfKey, File>()
    private val sessions = AndroidPdfSessionManager(context, { key -> Uri.fromFile(requireNotNull(files[key])) })

    internal suspend fun open(key: PdfKey): PdfDocumentHandle = sessions.open(key)
    internal fun file(key: PdfKey): File? = files[key]
    internal fun release(key: PdfKey) = sessions.release(key)

    /** Deletes the decrypted copy once its tab closes. */
    internal fun discard(key: PdfKey) {
        files.remove(key)?.delete()
    }

    internal suspend fun unlock(key: PdfKey, password: String): PdfKey = withContext(Dispatchers.IO) {
        val source = readerSource(context, repository, key)
        val output = File.createTempFile("reader-unlocked-", ".pdf", context.cacheDir)
        try {
            PdfPassword.decrypt(source.file, password, output)
            files.put(key, output)?.delete()
            key
        } catch (error: Exception) {
            output.delete()
            throw error
        } finally {
            if (source.temporary) source.file.delete()
        }
    }
}
