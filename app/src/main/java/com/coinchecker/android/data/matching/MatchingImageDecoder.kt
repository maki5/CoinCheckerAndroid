package com.coinchecker.android.data.matching

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes camera/gallery images into the normalized grayscale representation used for
 * matching: EXIF orientation is applied, the largest dimension is capped at
 * [maxDimension], and pixels are converted to a single-channel 8-bit `Mat`.
 *
 * Internal to the matching package; callers receive [ExtractedImageFeatures] instead.
 * Every [DecodedGrayImage] holds a native `Mat` that the caller must release.
 */
internal class MatchingImageDecoder(
    private val maxDimension: Int,
) {
    init {
        require(maxDimension > 0) { "maxDimension must be positive" }
    }

    internal data class DecodedGrayImage(
        val gray: Mat,
        val width: Int,
        val height: Int,
        val perceptualHash: Long,
    ) {
        fun release() {
            gray.release()
        }
    }

    fun decodeFile(file: File): DecodedGrayImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw ImageDecodingException("File is not a decodable image: ${file.name}")
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw ImageDecodingException("Could not decode image file: ${file.name}")
        var oriented: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            oriented = applyOrientation(sampled, readOrientation(file.absolutePath))
            scaled = scaleToMaximumDimension(oriented)
            return toGrayImage(scaled)
        } finally {
            if (scaled != null && scaled !== oriented && scaled !== sampled) scaled.recycle()
            if (oriented != null && oriented !== sampled) oriented.recycle()
            sampled.recycle()
        }
    }

    fun decodeBytes(bytes: ByteArray): DecodedGrayImage {
        if (bytes.isEmpty()) throw ImageDecodingException("Empty image data")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw ImageDecodingException("Data is not a decodable image")
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw ImageDecodingException("Could not decode image data")
        var oriented: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            oriented = applyOrientation(sampled, readOrientation(ByteArrayInputStream(bytes)))
            scaled = scaleToMaximumDimension(oriented)
            return toGrayImage(scaled)
        } finally {
            if (scaled != null && scaled !== oriented && scaled !== sampled) scaled.recycle()
            if (oriented != null && oriented !== sampled) oriented.recycle()
            sampled.recycle()
        }
    }

    /** The caller keeps ownership of [source]; it is never recycled here. */
    fun decodeBitmap(source: Bitmap): DecodedGrayImage {
        var scaled: Bitmap? = null
        try {
            scaled = scaleToMaximumDimension(source)
            return toGrayImage(scaled)
        } finally {
            if (scaled != null && scaled !== source) scaled.recycle()
        }
    }

    private fun toGrayImage(bitmap: Bitmap): DecodedGrayImage {
        // Hardware bitmaps cannot be read with getPixels; work on a software copy.
        var softwareCopy: Bitmap? = null
        val effective = if (bitmap.config == Bitmap.Config.HARDWARE) {
            softwareCopy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            softwareCopy ?: bitmap
        } else {
            bitmap
        }
        try {
            val width = effective.width
            val height = effective.height
            val pixels = IntArray(width * height)
            effective.getPixels(pixels, 0, width, 0, 0, width, height)
            val gray = ByteArray(width * height)
            for (index in gray.indices) {
                val pixel = pixels[index]
                val red = (pixel shr 16) and 0xFF
                val green = (pixel shr 8) and 0xFF
                val blue = pixel and 0xFF
                gray[index] = ((red * 299 + green * 587 + blue * 114) / 1000).toByte()
            }
            val hash = PerceptualHash.fromGrayscale(gray, width, height)
            val mat = Mat(height, width, CvType.CV_8UC1)
            try {
                mat.put(0, 0, gray)
            } catch (throwable: Throwable) {
                mat.release()
                throw throwable
            }
            return DecodedGrayImage(mat, width, height, hash)
        } finally {
            softwareCopy?.recycle()
        }
    }

    // Decodes at a power-of-two sample size so the sampled bitmap stays within
    // [maxDimension, 2 * maxDimension) on its largest dimension before final scaling.
    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sampleSize = 1
        while (height / (sampleSize * 2) >= maxDimension || width / (sampleSize * 2) >= maxDimension) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun scaleToMaximumDimension(bitmap: Bitmap): Bitmap {
        val largestDimension = max(bitmap.width, bitmap.height)
        if (largestDimension <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / largestDimension
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun readOrientation(path: String): Int = try {
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun readOrientation(stream: ByteArrayInputStream): Int = try {
        ExifInterface(stream).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        if (orientation == ExifInterface.ORIENTATION_NORMAL) return bitmap
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.postRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> matrix.postRotate(-90f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
