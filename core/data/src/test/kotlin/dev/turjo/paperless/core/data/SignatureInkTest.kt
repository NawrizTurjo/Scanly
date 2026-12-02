package dev.turjo.paperless.core.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SignatureInkTest {
    /** Paper that is darker on one side, like a photo taken beside a window. */
    private fun paper(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (x in 0 until width) {
            val level = 235 - 70 * x / width
            for (y in 0 until height) bitmap.setPixel(x, y, Color.rgb(level, level, level - 5))
        }
        return bitmap
    }

    @Test
    fun inkBecomesOpaqueAndPaperAndShadowBecomeTransparent() {
        val photo = paper(900, 500)
        val pen = Paint().apply { color = Color.rgb(25, 25, 60); strokeWidth = 9f; isAntiAlias = true }
        Canvas(photo).apply {
            drawLine(200f, 300f, 450f, 180f, pen)
            drawLine(450f, 180f, 700f, 320f, pen)
        }
        val ink = checkNotNull(SignatureInk.fromPhoto(photo))
        // Cropped to the strokes, not the whole photo.
        assertTrue("width ${ink.width}", ink.width in 480..620)
        assertTrue("height ${ink.height}", ink.height in 150..260)
        assertEquals(Color.TRANSPARENT, ink.getPixel(0, 0))
        assertEquals(Color.TRANSPARENT, ink.getPixel(ink.width - 1, ink.height - 1))
        var opaque = 0
        for (y in 0 until ink.height) for (x in 0 until ink.width) if (Color.alpha(ink.getPixel(x, y)) > 200) opaque++
        assertTrue("opaque pixels $opaque", opaque > 800)
    }

    @Test
    fun aBlankPhotoOfPaperHasNoSignature() {
        assertNull(SignatureInk.fromPhoto(paper(600, 400)))
    }

}
