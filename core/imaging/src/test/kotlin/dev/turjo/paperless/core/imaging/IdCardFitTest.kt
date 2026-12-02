package dev.turjo.paperless.core.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class IdCardFitTest {
    private val slot = CardRect(100, 200, 1586, 1000)

    @Test
    fun cardShapedCropFillsTheSlot() {
        assertSame(slot, IdCardComposer.fitInside(slot, IdCardComposer.CARD_ASPECT))
        assertSame(slot, IdCardComposer.fitInside(slot, IdCardComposer.CARD_ASPECT * 1.01f))
    }

    @Test
    fun squarerCropKeepsItsShapeAndIsCentred() {
        val fitted = IdCardComposer.fitInside(slot, 1.0f)
        assertEquals(1000, fitted.width)
        assertEquals(1000, fitted.height)
        assertEquals(100 + (1586 - 1000) / 2, fitted.left)
        assertEquals(200, fitted.top)
    }

    @Test
    fun widerCropKeepsItsShapeAndIsCentred() {
        val fitted = IdCardComposer.fitInside(slot, 3.0f)
        assertEquals(1586, fitted.width)
        assertEquals(529, fitted.height)
        assertEquals(100, fitted.left)
        assertEquals(200 + (1000 - 529) / 2, fitted.top)
    }
}
