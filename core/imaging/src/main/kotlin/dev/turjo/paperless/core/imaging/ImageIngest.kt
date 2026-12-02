package dev.turjo.paperless.core.imaging

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import org.opencv.imgcodecs.Imgcodecs
import java.io.File

/**
 * Copies [uri] into [destination] as a page original the pipeline can read. Blocking; call on a worker thread.
 *
 * JPEG and PNG keep their bytes exactly, whatever their size, so imports lose no quality. Anything else (HEIC, WebP,
 * GIF, BMP, AVIF) and any JPEG or PNG that OpenCV cannot read is decoded by Android, which also applies the EXIF
 * rotation, and stored as a JPEG at quality 95 on a white background. Only that conversion path caps the long side
 * (at [MAX_CONVERTED_SIDE]) so a very large file cannot exhaust memory. Throws IllegalArgumentException when the image
 * cannot be read at all.
 */
fun ingestImage(resolver: ContentResolver, uri: Uri, destination: File) {
    try {
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            destination.outputStream().use { input.copyTo(it) }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(destination.path, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image" }
        val native = destination.inputStream().use { stream ->
            val header = ByteArray(8)
            isNativeImage(header, stream.read(header))
        }
        if (!native || !opencvReads(destination)) convertToJpeg(destination, maxOf(bounds.outWidth, bounds.outHeight))
        require(opencvReads(destination)) { "Unsupported image" }
    } catch (error: OutOfMemoryError) {
        throw IllegalArgumentException("Unable to decode image", error)
    }
}

internal const val MAX_CONVERTED_SIDE = 5000

private fun opencvReads(file: File): Boolean {
    OpenCv.ensureLoaded()
    val decoded = Imgcodecs.imread(file.path, Imgcodecs.IMREAD_COLOR or Imgcodecs.IMREAD_IGNORE_ORIENTATION)
    return try { !decoded.empty() } finally { decoded.release() }
}

private fun convertToJpeg(file: File, longest: Int) {
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val side = maxOf(info.size.width, info.size.height)
            if (side > MAX_CONVERTED_SIDE) decoder.setTargetSize(
                (info.size.width.toLong() * MAX_CONVERTED_SIDE / side).toInt().coerceAtLeast(1),
                (info.size.height.toLong() * MAX_CONVERTED_SIDE / side).toInt().coerceAtLeast(1),
            )
        }
    } else {
        val options = BitmapFactory.Options()
        while (longest / options.inSampleSize.coerceAtLeast(1) > MAX_CONVERTED_SIDE) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        requireNotNull(BitmapFactory.decodeFile(file.path, options)) { "Unsupported image" }
    }
    try {
        val converted = File.createTempFile("ingest-", ".jpg", file.parentFile)
        try {
            val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            try {
                Canvas(flattened).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
                converted.outputStream().use { check(flattened.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            } finally { flattened.recycle() }
            converted.copyTo(file, overwrite = true)
        } finally { converted.delete() }
    } finally { bitmap.recycle() }
}

fun imageDisplayName(resolver: ContentResolver, uri: Uri): String {
    return try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment ?: "image"
    } catch (_: Exception) { uri.lastPathSegment ?: "image" }
}

internal fun isNativeImage(header: ByteArray, count: Int): Boolean =
    count >= 3 && header[0] == 0xff.toByte() && header[1] == 0xd8.toByte() && header[2] == 0xff.toByte() ||
        count == 8 && header.contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))
