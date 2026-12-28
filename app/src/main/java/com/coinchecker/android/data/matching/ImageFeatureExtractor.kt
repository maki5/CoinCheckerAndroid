package com.coinchecker.android.data.matching

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.Size
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import java.io.File

/**
 * Extracts ORB features from images for later matching.
 *
 * Images are decoded and normalized ([MatchingImageDecoder]): EXIF orientation applied,
 * largest dimension capped at [maxImageDimension], converted to grayscale. A conservative
 * coin ROI mask and CLAHE normalization are applied before ORB when enabled. ORB keypoints
 * and binary descriptors are then computed with [ORB.detectAndCompute]. All work runs on
 * [Dispatchers.Default]; native `Mat`s are released before returning.
 *
 * The returned [ExtractedImageFeatures] contains only plain data, so it can be persisted
 * (e.g. in Room) and matched later by [ImageMatcher] without re-decoding the image.
 */
class ImageFeatureExtractor(
    val maxImageDimension: Int = DEFAULT_MAX_IMAGE_DIMENSION,
    val orbFeatureCount: Int = DEFAULT_ORB_FEATURE_COUNT,
    val coinRoiEnabled: Boolean = true,
) {
    private val decoder = MatchingImageDecoder(maxImageDimension)

    init {
        require(orbFeatureCount > 0) { "orbFeatureCount must be positive" }
    }

    suspend fun extract(file: File): ExtractedImageFeatures = withContext(Dispatchers.Default) {
        OpenCVInitializer.ensureInitialized()
        coroutineContext.ensureActive()
        val decoded = try {
            decoder.decodeFile(file)
        } catch (exception: ImageMatchingException) {
            throw exception
        } catch (exception: Exception) {
            throw ImageDecodingException("Could not decode image file: ${file.name}", exception)
        }
        try {
            coroutineContext.ensureActive()
            extractDecoded(decoded)
        } finally {
            decoded.release()
        }
    }

    suspend fun extract(bytes: ByteArray): ExtractedImageFeatures = withContext(Dispatchers.Default) {
        OpenCVInitializer.ensureInitialized()
        coroutineContext.ensureActive()
        val decoded = try {
            decoder.decodeBytes(bytes)
        } catch (exception: ImageMatchingException) {
            throw exception
        } catch (exception: Exception) {
            throw ImageDecodingException("Could not decode image data", exception)
        }
        try {
            coroutineContext.ensureActive()
            extractDecoded(decoded)
        } finally {
            decoded.release()
        }
    }

    /** The caller keeps ownership of [bitmap]; it is never recycled here. */
    suspend fun extract(bitmap: Bitmap): ExtractedImageFeatures = withContext(Dispatchers.Default) {
        OpenCVInitializer.ensureInitialized()
        coroutineContext.ensureActive()
        val decoded = try {
            decoder.decodeBitmap(bitmap)
        } catch (exception: ImageMatchingException) {
            throw exception
        } catch (exception: Exception) {
            throw ImageDecodingException("Could not decode bitmap", exception)
        }
        try {
            coroutineContext.ensureActive()
            extractDecoded(decoded)
        } finally {
            decoded.release()
        }
    }

    private fun extractDecoded(decoded: MatchingImageDecoder.DecodedGrayImage): ExtractedImageFeatures {
        val orb = ORB.create(orbFeatureCount)
        val keypoints = MatOfKeyPoint()
        val descriptors = Mat()
        val normalized = Mat()
        val emptyMask = Mat()
        var roiMask: Mat? = null
        try {
            if (coinRoiEnabled) {
                roiMask = CoinRoiDetector.detectMask(decoded.gray)
            }
            normalizeGray(decoded.gray, normalized)
            orb.detectAndCompute(normalized, roiMask ?: emptyMask, keypoints, descriptors)
            val rows = descriptors.rows()
            val cols = descriptors.cols()
            val descriptorBytes = ByteArray(rows * cols)
            if (rows > 0 && cols > 0) {
                descriptors.get(0, 0, descriptorBytes)
            }
            val points = keypoints.toList().map { keyPoint ->
                OrbKeypoint(
                    x = keyPoint.pt.x.toFloat(),
                    y = keyPoint.pt.y.toFloat(),
                    size = keyPoint.size,
                    angle = keyPoint.angle,
                    response = keyPoint.response,
                    octave = keyPoint.octave,
                )
            }
            return ExtractedImageFeatures(
                imageWidth = decoded.width,
                imageHeight = decoded.height,
                keypoints = points,
                descriptorBytes = descriptorBytes,
                descriptorRows = rows,
                descriptorCols = cols,
                perceptualHash = decoded.perceptualHash,
            )
        } finally {
            roiMask?.release()
            emptyMask.release()
            normalized.release()
            keypoints.release()
            descriptors.release()
        }
    }

    private fun normalizeGray(source: Mat, destination: Mat) {
        try {
            val clahe = Imgproc.createCLAHE(
                CLAHE_CLIP_LIMIT,
                Size(CLAHE_TILES.toDouble(), CLAHE_TILES.toDouble()),
            )
            try {
                clahe.apply(source, destination)
            } finally {
                clahe.collectGarbage()
            }
        } catch (_: Exception) {
            // Keep matching available if OpenCV cannot normalize this particular image.
            source.copyTo(destination)
        }
    }

    companion object {
        const val DEFAULT_MAX_IMAGE_DIMENSION = 1280
        const val DEFAULT_ORB_FEATURE_COUNT = 1000
        private const val CLAHE_CLIP_LIMIT = 2.0
        private const val CLAHE_TILES = 8
    }
}
