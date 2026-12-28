package com.coinchecker.android.data.matching

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A circle in the coordinate system of the normalized, full-frame grayscale image. */
internal data class CoinRoi(
    val centerX: Int,
    val centerY: Int,
    val radius: Int,
)

/**
 * Conservatively finds one complete circular coin and returns an ORB mask in full-image
 * coordinates. Detection is deliberately best-effort: uncertain results fall back to the
 * unmasked image rather than making feature extraction fail.
 */
internal object CoinRoiDetector {
    private const val MAX_WORKING_DIMENSION = 320
    private const val MIN_SOURCE_DIMENSION = 32
    private const val MIN_WORKING_DIMENSION = 24
    private const val MAX_HOUGH_CANDIDATES = 64
    private const val RADIAL_SAMPLE_COUNT = 72

    private const val MIN_EDGE_DENSITY = 0.001
    private const val MAX_EDGE_DENSITY = 0.35
    private const val MIN_STRUCTURE_RATIO = 0.18
    private const val MIN_COARSE_DEVIATION = 3.0
    private const val MIN_COARSE_RANGE = 12.0

    private const val MIN_RADIAL_SUPPORT = 0.42
    private const val MIN_SUPPORTED_SAMPLES = 18
    private const val MIN_GRADIENT_MAGNITUDE = 80.0
    private const val MIN_RADIAL_GRADIENT = 60.0
    private const val MIN_RADIAL_ALIGNMENT = 0.80
    private const val MASK_PADDING_RATIO = 0.05
    private const val DETECTION_CLAHE_CLIP_LIMIT = 2.0
    private const val DETECTION_CLAHE_TILES = 8

    /**
     * Returns a newly allocated mask owned by the caller, or `null` for full-image fallback.
     * The source [gray] remains owned by the caller and is never modified.
     */
    fun detectMask(gray: Mat): Mat? {
        return try {
            val roi = detect(gray) ?: return null
            createMask(roi, gray.cols(), gray.rows())
        } catch (_: Exception) {
            null
        }
    }

    /** Detects a single complete coin, returning `null` for every uncertain result. */
    fun detect(gray: Mat): CoinRoi? = try {
        detectInternal(gray)
    } catch (_: Exception) {
        null
    }

    /** Builds a full-size, single-channel mask without changing any feature coordinates. */
    fun createMask(roi: CoinRoi, width: Int, height: Int): Mat? {
        if (width <= 0 || height <= 0 || roi.radius <= 0) return null
        val maskRadius = ceil(roi.radius * (1.0 + MASK_PADDING_RATIO)).toInt()
        if (roi.centerX - maskRadius < 0 || roi.centerY - maskRadius < 0 ||
            roi.centerX + maskRadius >= width || roi.centerY + maskRadius >= height
        ) {
            return null
        }
        val mask = try {
            Mat.zeros(height, width, CvType.CV_8UC1)
        } catch (_: Exception) {
            return null
        }
        return try {
            Imgproc.circle(
                mask,
                Point(roi.centerX.toDouble(), roi.centerY.toDouble()),
                maskRadius,
                Scalar(255.0),
                Imgproc.FILLED,
                Imgproc.LINE_8,
            )
            if (Core.countNonZero(mask) < 16) {
                mask.release()
                null
            } else {
                mask
            }
        } catch (_: Exception) {
            mask.release()
            null
        }
    }

    private fun detectInternal(gray: Mat): CoinRoi? {
        if (gray.empty() || gray.channels() != 1 || gray.depth() != CvType.CV_8U) return null
        val sourceWidth = gray.cols()
        val sourceHeight = gray.rows()
        if (sourceWidth < MIN_SOURCE_DIMENSION || sourceHeight < MIN_SOURCE_DIMENSION) return null

        // Hough accumulation is bounded even for a full-resolution camera frame.
        val scale = min(1.0, MAX_WORKING_DIMENSION.toDouble() / max(sourceWidth, sourceHeight))
        val workWidth = max(1, (sourceWidth * scale).roundToInt())
        val workHeight = max(1, (sourceHeight * scale).roundToInt())
        val minDimension = min(workWidth, workHeight)
        if (minDimension < MIN_WORKING_DIMENSION) return null

        val mats = mutableListOf<Mat>()
        fun newMat(): Mat = Mat().also { mats += it }
        try {
            val working = newMat()
            Imgproc.resize(
                gray,
                working,
                Size(workWidth.toDouble(), workHeight.toDouble()),
                0.0,
                0.0,
                Imgproc.INTER_AREA,
            )

            val smoothKernel = if (minDimension >= 48) 5 else 3
            val smooth = newMat()
            Imgproc.GaussianBlur(
                working,
                smooth,
                Size(smoothKernel.toDouble(), smoothKernel.toDouble()),
                0.0,
            )

            // Compare coarse structure with the original variation. This rejects blank
            // images and suppresses high-frequency random noise before Hough accumulation.
            val coarseKernel = oddKernel((minDimension / 16).coerceIn(3, 15))
            val coarse = newMat()
            Imgproc.GaussianBlur(
                working,
                coarse,
                Size(coarseKernel.toDouble(), coarseKernel.toDouble()),
                0.0,
            )
            val rawMean = MatOfDouble().also { mats += it }
            val rawDeviation = MatOfDouble().also { mats += it }
            Core.meanStdDev(working, rawMean, rawDeviation)
            val rawStd = rawDeviation.toArray().firstOrNull() ?: return null
            if (rawStd < 2.0) return null

            val coarseMean = MatOfDouble().also { mats += it }
            val coarseDeviation = MatOfDouble().also { mats += it }
            Core.meanStdDev(coarse, coarseMean, coarseDeviation)
            val coarseStd = coarseDeviation.toArray().firstOrNull() ?: return null
            val limits = Core.minMaxLoc(coarse)
            if (coarseStd < MIN_COARSE_DEVIATION ||
                limits.maxVal - limits.minVal < MIN_COARSE_RANGE ||
                coarseStd / max(rawStd, 1.0) < MIN_STRUCTURE_RATIO
            ) {
                return null
            }

            val edges = newMat()
            Imgproc.Canny(smooth, edges, 30.0, 80.0)
            val edgeDensity = Core.countNonZero(edges).toDouble() / (workWidth * workHeight)
            if (edgeDensity < MIN_EDGE_DENSITY || edgeDensity > MAX_EDGE_DENSITY) return null

            // Use normalized pixels only for the Hough hypothesis. The safety gates above
            // intentionally inspect the original grayscale so CLAHE cannot amplify noise.
            val normalized = newMat()
            val clahe = Imgproc.createCLAHE(
                DETECTION_CLAHE_CLIP_LIMIT,
                Size(DETECTION_CLAHE_TILES.toDouble(), DETECTION_CLAHE_TILES.toDouble()),
            )
            try {
                clahe.apply(working, normalized)
            } finally {
                clahe.collectGarbage()
            }
            val houghSmooth = newMat()
            Imgproc.GaussianBlur(
                normalized,
                houghSmooth,
                Size(smoothKernel.toDouble(), smoothKernel.toDouble()),
                0.0,
            )

            val gradientX = newMat()
            val gradientY = newMat()
            Imgproc.Sobel(houghSmooth, gradientX, CvType.CV_16S, 1, 0, 3)
            Imgproc.Sobel(houghSmooth, gradientY, CvType.CV_16S, 0, 1, 3)

            val minRadius = max(6.0, minDimension * 0.06)
            val maxRadius = minDimension * 0.48
            if (maxRadius <= minRadius + 2.0) return null
            val circles = newMat()
            Imgproc.HoughCircles(
                houghSmooth,
                circles,
                Imgproc.HOUGH_GRADIENT_ALT,
                1.5,
                max(8.0, minDimension * 0.10),
                300.0,
                0.90,
                minRadius.roundToInt(),
                maxRadius.roundToInt(),
            )

            val candidates = readCircles(circles) ?: return null
            val verified = ArrayList<VerifiedCircle>(candidates.size)
            for (candidate in candidates) {
                if (!hasPlausibleGeometry(candidate, workWidth, workHeight, minRadius, maxRadius)) {
                    continue
                }
                val support = radialSupport(candidate, gradientX, gradientY, workWidth, workHeight)
                    ?: continue
                verified += VerifiedCircle(candidate, support)
            }
            if (verified.isEmpty()) return null

            // Multiple distinct verified circles are not safe to resolve automatically.
            val clusters = cluster(verified)
            if (clusters.size != 1) return null
            val best = clusters.single().maxWithOrNull(
                compareBy<VerifiedCircle> { it.circle.radius }.thenBy { it.support },
            ) ?: return null
            // If a larger concentric hypothesis exists, do not silently crop to an inner ring.
            val hasLargerConcentricCandidate = candidates.any { candidate ->
                candidate.radius > best.circle.radius * 1.10 &&
                    hypot(
                        candidate.centerX - best.circle.centerX,
                        candidate.centerY - best.circle.centerY,
                    ) < max(3.0, best.circle.radius * 0.25)
            }
            if (hasLargerConcentricCandidate) return null
            return toFullRoi(best.circle, sourceWidth, sourceHeight, workWidth, workHeight)
        } finally {
            for (mat in mats.asReversed()) mat.release()
        }
    }

    private fun readCircles(circles: Mat): List<Circle>? {
        if (circles.empty()) return emptyList()
        val count = when {
            circles.rows() == 1 -> circles.cols()
            circles.cols() == 1 -> circles.rows()
            else -> return null
        }
        if (count <= 0 || count > MAX_HOUGH_CANDIDATES) return null
        val result = ArrayList<Circle>(count)
        for (index in 0 until count) {
            val values = if (circles.rows() == 1) {
                circles.get(0, index)
            } else {
                circles.get(index, 0)
            } ?: return null
            if (values.size < 3) return null
            result += Circle(values[0], values[1], values[2])
        }
        return result
    }

    private fun hasPlausibleGeometry(
        circle: Circle,
        width: Int,
        height: Int,
        minRadius: Double,
        maxRadius: Double,
    ): Boolean {
        if (!circle.centerX.isFinite() || !circle.centerY.isFinite() || !circle.radius.isFinite()) {
            return false
        }
        if (circle.radius < minRadius || circle.radius > maxRadius) return false
        val margin = max(1.0, min(width, height) * 0.005)
        return circle.centerX - circle.radius >= margin &&
            circle.centerY - circle.radius >= margin &&
            circle.centerX + circle.radius <= width - margin &&
            circle.centerY + circle.radius <= height - margin
    }

    /** Requires radially aligned Sobel edges around most of the circumference. */
    private fun radialSupport(
        circle: Circle,
        gradientX: Mat,
        gradientY: Mat,
        width: Int,
        height: Int,
    ): Double? {
        val supported = BooleanArray(RADIAL_SAMPLE_COUNT)
        val quadrantCounts = IntArray(4)
        for (index in 0 until RADIAL_SAMPLE_COUNT) {
            val angle = index * (2.0 * Math.PI / RADIAL_SAMPLE_COUNT)
            val cosAngle = cos(angle)
            val sinAngle = sin(angle)
            val x = (circle.centerX + cosAngle * circle.radius).roundToInt()
            val y = (circle.centerY + sinAngle * circle.radius).roundToInt()
            if (x <= 0 || y <= 0 || x >= width - 1 || y >= height - 1) continue
            val xValues = gradientX.get(y, x) ?: continue
            val yValues = gradientY.get(y, x) ?: continue
            val gx = xValues.getOrNull(0) ?: continue
            val gy = yValues.getOrNull(0) ?: continue
            val magnitude = hypot(gx, gy)
            if (magnitude < MIN_GRADIENT_MAGNITUDE) continue
            val radialGradient = abs(gx * cosAngle + gy * sinAngle)
            if (radialGradient / magnitude < MIN_RADIAL_ALIGNMENT ||
                radialGradient < MIN_RADIAL_GRADIENT
            ) {
                continue
            }
            supported[index] = true
            quadrantCounts[index * 4 / RADIAL_SAMPLE_COUNT] += 1
        }
        val supportedCount = supported.count { it }
        val support = supportedCount.toDouble() / RADIAL_SAMPLE_COUNT
        if (supportedCount < MIN_SUPPORTED_SAMPLES || support < MIN_RADIAL_SUPPORT) return null
        if (quadrantCounts.count { it >= 2 } < 3) return null
        return support
    }

    private fun cluster(candidates: List<VerifiedCircle>): List<List<VerifiedCircle>> {
        val clusters = mutableListOf<MutableList<VerifiedCircle>>()
        for (candidate in candidates.sortedByDescending { it.support }) {
            val matching = clusters.firstOrNull { cluster ->
                cluster.any { sameCircle(it.circle, candidate.circle) }
            }
            if (matching == null) {
                clusters += mutableListOf(candidate)
            } else {
                matching += candidate
            }
        }
        return clusters
    }

    private fun sameCircle(first: Circle, second: Circle): Boolean {
        val centerDistance = hypot(first.centerX - second.centerX, first.centerY - second.centerY)
        val smallerRadius = min(first.radius, second.radius)
        val largerRadius = max(first.radius, second.radius)
        if (centerDistance > max(3.0, smallerRadius * 0.30)) return false
        return abs(first.radius - second.radius) <= max(3.0, largerRadius * 0.30)
    }

    private fun toFullRoi(
        circle: Circle,
        sourceWidth: Int,
        sourceHeight: Int,
        workWidth: Int,
        workHeight: Int,
    ): CoinRoi? {
        val scaleX = sourceWidth.toDouble() / workWidth
        val scaleY = sourceHeight.toDouble() / workHeight
        val centerX = ((circle.centerX + 0.5) * scaleX - 0.5).roundToInt()
        val centerY = ((circle.centerY + 0.5) * scaleY - 0.5).roundToInt()
        val radius = ceil(circle.radius * max(scaleX, scaleY)).toInt()
        if (radius < 2 || centerX - radius < 0 || centerY - radius < 0 ||
            centerX + radius >= sourceWidth || centerY + radius >= sourceHeight
        ) {
            return null
        }
        return CoinRoi(centerX, centerY, radius)
    }

    private fun oddKernel(requested: Int): Int {
        val bounded = requested.coerceIn(3, 15)
        return if (bounded % 2 == 0) bounded + 1 else bounded
    }

    private data class Circle(
        val centerX: Double,
        val centerY: Double,
        val radius: Double,
    )

    private data class VerifiedCircle(
        val circle: Circle,
        val support: Double,
    )
}
