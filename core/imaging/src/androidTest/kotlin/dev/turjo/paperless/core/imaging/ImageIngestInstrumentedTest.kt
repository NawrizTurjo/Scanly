package dev.turjo.paperless.core.imaging

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real decoders on the emulator: what a gallery import does with each format. */
@RunWith(AndroidJUnit4::class)
class ImageIngestInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var work: File

    @Before
    fun setUp() {
        work = File(context.cacheDir, "ingest-test").also { it.deleteRecursively(); it.mkdirs() }
    }

    @After
    fun tearDown() {
        work.deleteRecursively()
    }

    private fun bitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { image ->
            for (y in 0 until height step 4) for (x in 0 until width step 4) {
                image.setPixel(x, y, Color.rgb(x * 255 / width, y * 255 / height, 120))
            }
        }

    private fun write(name: String, format: Bitmap.CompressFormat, quality: Int, image: Bitmap): File =
        File(work, name).also { file -> file.outputStream().use { check(image.compress(format, quality, it)) } }

    private fun ingest(source: File): File {
        val destination = File(work, "out-${source.name}.jpg")
        ingestImage(context.contentResolver, Uri.fromFile(source), destination)
        return destination
    }

    private fun size(file: File): Pair<Int, Int> {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, bounds)
        return bounds.outWidth to bounds.outHeight
    }

    @Test
    fun aLargeJpegKeepsItsBytes() {
        val source = write("big.jpg", Bitmap.CompressFormat.JPEG, 90, bitmap(3600, 2400))
        val out = ingest(source)
        assertArrayEquals(source.readBytes(), out.readBytes())
    }

    @Test
    fun aPngKeepsItsBytes() {
        val source = write("plain.png", Bitmap.CompressFormat.PNG, 100, bitmap(600, 400))
        assertArrayEquals(source.readBytes(), ingest(source).readBytes())
    }

    @Test
    fun aJpegWithExifRotationIsNotRotatedTwice() {
        val source = write("rotated.jpg", Bitmap.CompressFormat.JPEG, 90, bitmap(800, 400))
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val out = ingest(source)
        // Raw bytes stay, so the pipeline reads the orientation once, from the file.
        assertArrayEquals(source.readBytes(), out.readBytes())
        assertEquals(800 to 400, size(out))
    }

    @Test
    fun losslessAndLossyWebpBecomeReadableJpegs() {
        for ((name, quality) in listOf("lossless.webp" to 100, "lossy.webp" to 80)) {
            val format = if (quality == 100) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
            val source = write(name, format, quality, bitmap(1200, 800))
            val out = ingest(source)
            assertEquals(name, 1200 to 800, size(out))
            val header = out.inputStream().use { s -> ByteArray(3).also { s.read(it) } }
            assertEquals(0xff.toByte(), header[0])
            assertEquals(0xd8.toByte(), header[1])
        }
    }

    @Test
    fun aHugeWebpIsCappedSoItCannotExhaustMemory() {
        val source = write("huge.webp", Bitmap.CompressFormat.WEBP_LOSSY, 50, bitmap(7000, 3000))
        val (width, height) = size(ingest(source))
        assertTrue("$width x $height", maxOf(width, height) <= MAX_CONVERTED_SIDE)
        assertEquals(width.toFloat() / height, 7000f / 3000f, 0.01f)
    }

    @Test
    fun aTransparentPngOnAnUnreadableHeaderStillImportsOnWhite() {
        val transparent = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        val source = write("clear.webp", Bitmap.CompressFormat.WEBP_LOSSLESS, 100, transparent)
        val out = ingest(source)
        val decoded = android.graphics.BitmapFactory.decodeFile(out.path)
        val pixel = decoded.getPixel(100, 50)
        assertTrue("expected near white, got ${Integer.toHexString(pixel)}", Color.red(pixel) > 240 && Color.green(pixel) > 240)
    }

    @Test
    fun corruptAndEmptyFilesFailClearly() {
        val corrupt = File(work, "corrupt.jpg").also { it.writeBytes(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 1, 2, 3)) }
        val empty = File(work, "empty.png").also { it.writeBytes(byteArrayOf()) }
        for (file in listOf(corrupt, empty)) {
            try {
                ingest(file)
                fail("${file.name} should not import")
            } catch (expected: IllegalArgumentException) {
                assertFalse(expected.message.isNullOrBlank())
            }
        }
    }
}
