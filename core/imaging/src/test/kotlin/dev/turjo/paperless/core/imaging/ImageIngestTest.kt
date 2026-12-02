package dev.turjo.paperless.core.imaging

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageIngestTest {
    @Test fun recognizesOnlyJpegAndPngHeaders() {
        assertTrue(isNativeImage(byteArrayOf(-1, -40, -1, 0, 0, 0, 0, 0), 8))
        assertTrue(isNativeImage(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10), 8))
        assertFalse(isNativeImage(byteArrayOf(82, 73, 70, 70, 0, 0, 0, 0), 8))
        assertFalse(isNativeImage(ByteArray(8), -1))
        assertFalse(isNativeImage(byteArrayOf(-1, -40, 0, 0, 0, 0, 0, 0), 2))
    }
}
