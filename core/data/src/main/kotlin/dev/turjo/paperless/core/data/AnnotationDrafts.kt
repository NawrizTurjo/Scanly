package dev.turjo.paperless.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.turjo.paperless.core.model.Annotation
import dev.turjo.paperless.core.model.PdfKey
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray
import org.json.JSONObject

/**
 * Unsaved reader annotations, one file per reader tab. A killed process used to take the marks with it; the reader
 * writes them here while you draw and offers them back on the next start.
 */
@Singleton
class AnnotationDrafts @Inject constructor(@ApplicationContext private val context: Context) {
    private val directory get() = File(context.filesDir, "reader/drafts")

    private fun file(tabId: String): File {
        require(tabId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "Invalid tab id" }
        return File(directory, "$tabId.json")
    }

    /** Stores [marks], or removes the draft when there is nothing to keep. */
    fun save(tabId: String, marks: List<Annotation>) {
        if (marks.isEmpty()) return delete(tabId)
        directory.mkdirs()
        val rows = JSONArray(marks.mapIndexed { index, mark ->
            AnnotationPayload.encode(mark, index.toLong()).backupJson()
        })
        val target = file(tabId)
        val temp = File(target.path + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(JSONObject().put("marks", rows).toString().toByteArray())
            out.fd.sync()
        }
        if (!temp.renameTo(target)) {
            target.delete()
            check(temp.renameTo(target)) { "Cannot store the annotation draft" }
        }
    }

    /**
     * The stored marks for [key], or null when there is no readable draft for that PDF. A damaged draft is dropped.
     * A tab that was pointed at another PDF keeps its id, so a draft drawn on the old PDF must not load on the new one.
     */
    fun load(tabId: String, key: PdfKey): List<Annotation>? {
        val source = file(tabId)
        if (!source.isFile) return null
        return try {
            val rows = JSONObject(source.readText()).getJSONArray("marks")
            List(rows.length()) { AnnotationPayload.decode(rows.getJSONObject(it).readAnnotation()) }
                .takeIf { marks -> marks.isNotEmpty() && marks.all { it.pdfKey == key } }
        } catch (_: Exception) {
            source.delete()
            null
        }
    }

    fun delete(tabId: String) {
        file(tabId).delete()
    }
}
