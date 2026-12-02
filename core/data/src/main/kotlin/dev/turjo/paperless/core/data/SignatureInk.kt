package dev.turjo.paperless.core.data

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns a photo of a signature on paper into dark ink on a transparent background. */
object SignatureInk {
    private const val MAX_SIDE = 1400
    private const val BLOCKS = 12

    /**
     * Returns the ink cropped to its bounds, or null when the photo holds no ink worth keeping.
     * The paper level is estimated per block, so a shadow or an uneven light across the page does not turn into ink.
     */
    fun fromPhoto(source: Bitmap): Bitmap? {
        val scale = min(1f, MAX_SIDE.toFloat() / max(source.width, source.height))
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(source, width, height, true) else source
        try {
            val pixels = IntArray(width * height)
            scaled.getPixels(pixels, 0, width, 0, 0, width, height)
            val luma = IntArray(pixels.size) { index ->
                val p = pixels[index]
                ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            }
            val paper = paperLevels(luma, width, height)
            val alpha = IntArray(pixels.size)
            var left = width
            var top = height
            var right = -1
            var bottom = -1
            var inkPixels = 0
            for (y in 0 until height) {
                val blockRow = min(BLOCKS - 1, y * BLOCKS / height)
                for (x in 0 until width) {
                    val level = paper[blockRow * BLOCKS + min(BLOCKS - 1, x * BLOCKS / width)].coerceAtLeast(60)
                    // Fully ink at 55% of the paper level or darker, fading out up to 80%.
                    val value = ((0.80f * level - luma[y * width + x]) / (0.25f * level)).coerceIn(0f, 1f)
                    val a = (value * 255).roundToInt()
                    if (a > 40) {
                        alpha[y * width + x] = a
                        inkPixels++
                        if (x < left) left = x
                        if (x > right) right = x
                        if (y < top) top = y
                        if (y > bottom) bottom = y
                    }
                }
            }
            // Specks and dust are not a signature.
            if (inkPixels < width * height / 2000 || right < left || bottom < top) return null
            val pad = max(4, max(right - left, bottom - top) / 25)
            val x0 = max(0, left - pad)
            val y0 = max(0, top - pad)
            val x1 = min(width - 1, right + pad)
            val y1 = min(height - 1, bottom + pad)
            val outWidth = x1 - x0 + 1
            val outHeight = y1 - y0 + 1
            val out = IntArray(outWidth * outHeight)
            for (y in 0 until outHeight) for (x in 0 until outWidth) {
                val a = alpha[(y0 + y) * width + x0 + x]
                if (a > 0) out[y * outWidth + x] = (a shl 24) or INK
            }
            return Bitmap.createBitmap(out, outWidth, outHeight, Bitmap.Config.ARGB_8888)
        } finally {
            if (scaled !== source) scaled.recycle()
        }
    }

    private const val INK = 0x1B1B28

    private fun paperLevels(luma: IntArray, width: Int, height: Int): IntArray {
        val global = luma.sortedArray().let { it[it.size * 7 / 10] }
        val levels = IntArray(BLOCKS * BLOCKS)
        val histogram = IntArray(256)
        for (by in 0 until BLOCKS) for (bx in 0 until BLOCKS) {
            histogram.fill(0)
            var count = 0
            for (y in by * height / BLOCKS until (by + 1) * height / BLOCKS) {
                for (x in bx * width / BLOCKS until (bx + 1) * width / BLOCKS) {
                    histogram[luma[y * width + x]]++
                    count++
                }
            }
            if (count == 0) {
                levels[by * BLOCKS + bx] = global
                continue
            }
            // The 80th percentile of a block is paper, because ink covers a small share of any block.
            val target = count * 8 / 10
            var seen = 0
            var level = 255
            for (value in 0..255) {
                seen += histogram[value]
                if (seen >= target) { level = value; break }
            }
            // A block that is mostly ink (a thick stroke) must not become its own paper.
            levels[by * BLOCKS + bx] = max(level, global * 3 / 4)
        }
        return levels
    }
}
