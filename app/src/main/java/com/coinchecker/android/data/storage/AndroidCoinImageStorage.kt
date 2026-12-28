package com.coinchecker.android.data.storage

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

class AndroidCoinImageStorage(
    context: Context,
) : CoinImageStorage {
    private val appContext = context.applicationContext

    init {
        // A process can die after compression but before the atomic rename. Remove only
        // old temporary files so an active save owned by another storage instance is safe.
        val cutoff = System.currentTimeMillis() - STALE_TEMP_FILE_AGE_MS
        runCatching {
            File(appContext.filesDir, IMAGES_DIRECTORY).listFiles { file ->
                file.isFile &&
                    file.name.startsWith(TEMP_OUTPUT_PREFIX) &&
                    file.name.endsWith(TEMP_FILE_SUFFIX) &&
                    file.lastModified() < cutoff
            }?.forEach { it.delete() }
        }
    }

    override suspend fun save(imageUri: String): StoredCoinImage {
        var storedFile: File? = null
        try {
            return withContext(Dispatchers.IO) {
                var sourceFile: File? = null
                var temporaryOutput: File? = null
                var sourceBitmap: Bitmap? = null
                var orientedBitmap: Bitmap? = null
                var scaledBitmap: Bitmap? = null

                try {
                    val directory = imagesDirectory()
                    val source = File.createTempFile("coin_source_", ".tmp", appContext.cacheDir)
                    sourceFile = source
                    copySource(Uri.parse(imageUri), source)

                    val decoded = decodeSampledBitmap(source)
                    sourceBitmap = decoded
                    val oriented = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        decoded
                    } else {
                        applyOrientation(decoded, readOrientation(source))
                    }
                    orientedBitmap = oriented
                    val scaled = scaleToMaximumDimension(oriented)
                    scaledBitmap = scaled

                    val outputFile = File(directory, "coin_${UUID.randomUUID()}.jpg")
                    val output = File.createTempFile("coin_output_", ".tmp", directory)
                    temporaryOutput = output
                    FileOutputStream(output).use { stream ->
                        check(scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                            IOException("Could not compress image")
                        }
                    }
                    check(output.renameTo(outputFile)) {
                        IOException("Could not move image into private storage")
                    }
                    storedFile = outputFile

                    StoredCoinImage(
                        fileName = outputFile.name,
                        width = scaled.width,
                        height = scaled.height,
                    )
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    throw CoinImageStorageException("Could not save coin image", exception)
                } finally {
                    sourceFile?.delete()
                    temporaryOutput?.delete()
                    val scaled = scaledBitmap
                    val oriented = orientedBitmap
                    val source = sourceBitmap
                    if (scaled != null && scaled !== oriented && scaled !== source) scaled.recycle()
                    if (oriented != null && oriented !== source) oriented.recycle()
                    source?.recycle()
                }
            }
        } catch (exception: Exception) {
            // withContext can report cancellation after the output file was renamed.
            storedFile?.delete()
            throw exception
        }
    }

    override suspend fun delete(fileName: String) = withContext(Dispatchers.IO) {
        val file = fileFor(fileName)
        if (file.exists() && !file.delete()) {
            throw CoinImageStorageException("Could not delete coin image")
        }
    }

    override suspend fun deleteTemporary(imageUri: String) = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(imageUri)
            val path = uri.path ?: return@withContext
            val file = File(path)
            val isCameraCapture = uri.scheme == ContentResolver.SCHEME_FILE &&
                file.parentFile?.canonicalFile == appContext.cacheDir.canonicalFile &&
                file.name.startsWith(CAMERA_CAPTURE_PREFIX)
            if (isCameraCapture) file.delete()
        } catch (_: Exception) {
            // Cleanup is best-effort and must not turn a committed save into a failure.
        }
    }

    override fun fileFor(fileName: String): File {
        require(
            fileName.isNotBlank() &&
                fileName != "." &&
                fileName != ".." &&
                File(fileName).name == fileName,
        ) {
            "Invalid image file name"
        }
        return File(imagesDirectory(), fileName)
    }

    private fun imagesDirectory(): File {
        val directory = File(appContext.filesDir, IMAGES_DIRECTORY)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Could not create private image directory")
        }
        return directory
    }

    private fun copySource(uri: Uri, destination: File) {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open selected image")
        input.use { source ->
            destination.outputStream().use { output -> source.copyTo(output) }
        }
    }

    private fun readOrientation(file: File): Int = try {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun decodeSampledBitmap(file: File): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return decodeWithImageDecoder(file)
        }
        return decodeWithBitmapFactory(file)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(file: File): Bitmap = ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(file),
    ) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize(calculateSampleSize(info.size.width, info.size.height))
    }

    private fun decodeWithBitmapFactory(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Selected file is not a valid image")
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
            ?: throw IOException("Could not decode selected image")
    }

    private fun calculateSampleSize(width: Int, height: Int): Int {
        var sampleSize = 1
        while (
            height / (sampleSize * 2) >= MAX_IMAGE_DIMENSION ||
            width / (sampleSize * 2) >= MAX_IMAGE_DIMENSION
        ) {
            sampleSize *= 2
        }
        return sampleSize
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
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(
            bitmap,
            0,
            0,
            bitmap.width,
            bitmap.height,
            matrix,
            true,
        )
    }

    private fun scaleToMaximumDimension(bitmap: Bitmap): Bitmap {
        val largestDimension = max(bitmap.width, bitmap.height)
        if (largestDimension <= MAX_IMAGE_DIMENSION) return bitmap

        val scale = MAX_IMAGE_DIMENSION.toFloat() / largestDimension
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private companion object {
        const val IMAGES_DIRECTORY = "coin_images"
        const val MAX_IMAGE_DIMENSION = 1600
        const val JPEG_QUALITY = 85
        const val TEMP_OUTPUT_PREFIX = "coin_output_"
        const val TEMP_FILE_SUFFIX = ".tmp"
        const val STALE_TEMP_FILE_AGE_MS = 60 * 60 * 1000L
    }
}
