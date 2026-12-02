package dev.turjo.paperless.core.data

import android.content.Context
import android.graphics.PointF
import androidx.test.core.app.ApplicationProvider
import dev.turjo.paperless.core.model.Annotation
import dev.turjo.paperless.core.model.AnnotationType
import dev.turjo.paperless.core.model.PageRect
import dev.turjo.paperless.core.model.PdfKey
import dev.turjo.paperless.core.model.SignaturePlacement
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AnnotationDraftsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val drafts = AnnotationDrafts(context)
    private val key = PdfKey("e1")

    @After
    fun tearDown() {
        File(context.filesDir, "reader/drafts").deleteRecursively()
    }

    private val marks = listOf(
        Annotation("a", key, 0, AnnotationType.INK, 0xFF215DC8.toInt(), 3f,
            points = listOf(PointF(1f, 2f), PointF(3f, 4f))),
        Annotation("b", key, 2, AnnotationType.NOTE, 0xFFCE3030.toInt(), 1.5f,
            points = listOf(PointF(10f, 20f)), note = "check this"),
        Annotation("c", key, 1, AnnotationType.SIGNATURE, 0, 1f,
            signature = SignaturePlacement("11111111-1111-1111-1111-111111111111", PageRect(0.1f, 0.2f, 0.4f, 0.3f))),
    )

    @Test
    fun marksComeBackExactlyAsStored() {
        drafts.save("tab1", marks)
        assertEquals(marks, drafts.load("tab1", key))
    }

    @Test
    fun savingNothingRemovesTheDraft() {
        drafts.save("tab1", marks)
        drafts.save("tab1", emptyList())
        assertNull(drafts.load("tab1", key))
    }

    @Test
    fun aDraftDoesNotLoadOnADifferentPdf() {
        drafts.save("tab1", marks)
        assertNull(drafts.load("tab1", PdfKey("other")))
    }

    @Test
    fun aDamagedDraftIsDroppedInsteadOfCrashing() {
        drafts.save("tab1", marks)
        File(context.filesDir, "reader/drafts/tab1.json").writeText("{not json")
        assertNull(drafts.load("tab1", key))
        assertFalse(File(context.filesDir, "reader/drafts/tab1.json").exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun aTabIdCannotEscapeTheFolder() {
        drafts.save("../evil", marks)
    }
}
