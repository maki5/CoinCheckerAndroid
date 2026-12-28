package com.coinchecker.android.data.matching

/**
 * A single ORB keypoint in normalized-image coordinates.
 * Plain data holder so extracted features can be persisted by the data layer
 * (e.g. through a Room TypeConverter).
 */
data class OrbKeypoint(
    val x: Float,
    val y: Float,
    val size: Float,
    val angle: Float,
    val response: Float,
    val octave: Int,
)

/**
 * ORB features extracted from one normalized image, ready to be persisted and later
 * matched against other images.
 *
 * [descriptorBytes] holds [descriptorRows] x [descriptorCols] bytes in row-major order
 * (one ORB descriptor per row). Rebuild a `Mat` with `Mat(rows, cols, CV_8UC1)` and
 * `put(0, 0, descriptorBytes)` when matching outside [ImageMatcher].
 *
 * Note: like any data class holding a `ByteArray`, `equals`/`hashCode` use referential
 * equality for [descriptorBytes]; persist fields instead of comparing instances.
 */
data class ExtractedImageFeatures(
    val imageWidth: Int,
    val imageHeight: Int,
    val keypoints: List<OrbKeypoint>,
    val descriptorBytes: ByteArray,
    val descriptorRows: Int,
    val descriptorCols: Int,
    val perceptualHash: Long,
) {
    val keypointCount: Int get() = keypoints.size

    val isEmpty: Boolean get() =
        keypoints.isEmpty() || descriptorRows <= 0 || descriptorCols <= 0
}

/** A stored reference image whose features are matched against a query image. */
data class MatchCandidate(
    val candidateId: String,
    val features: ExtractedImageFeatures,
)

/** Match outcome for one [MatchCandidate], keeping the candidate id attached. */
data class CandidateMatchResult(
    val candidateId: String,
    val result: MatchResult,
)

enum class MatchStatus {
    /** Inlier verification passed every configured threshold. */
    MATCH,

    /** Matching ran but the images did not verify as the same design/side. */
    NO_MATCH,

    /** There was not enough visual evidence to decide (too few features or matches). */
    INSUFFICIENT_DATA,
}

/**
 * Result of comparing a query image against one candidate image.
 *
 * [homography] is the 3x3 matrix (9 values, row-major, `CV_64F` layout) mapping query
 * normalized-image coordinates to candidate normalized-image coordinates; it is only
 * present when RANSAC produced an estimate. [confidence] combines the RANSAC inlier
 * ratio with an absolute inlier-count factor (see [MatchThresholds.fullConfidenceInlierCount]).
 */
data class MatchResult(
    val status: MatchStatus,
    val confidence: Float = 0f,
    val goodMatchCount: Int = 0,
    val inlierCount: Int = 0,
    val inlierRatio: Float = 0f,
    val homography: List<Double>? = null,
    val perceptualHashDistance: Int? = null,
    val reason: String? = null,
) {
    val isMatch: Boolean get() = status == MatchStatus.MATCH
}

/**
 * Tunable thresholds for [ImageMatcher]. Defaults target same-visible-design,
 * same-side coin photos and should be validated against real captures.
 *
 * [perceptualHashMaxDistance] optionally enables a fast negative path: when set, a
 * query/candidate pair whose 64-bit perceptual hash Hamming distance exceeds this
 * value is rejected as [MatchStatus.NO_MATCH] without running ORB matching. It can
 * only reject, never approve, and defaults to `null` (disabled) so it is never a
 * mandatory filter.
 */
data class MatchThresholds(
    /** Lowe ratio-test threshold applied to the two nearest descriptor matches. */
    val ratioTestThreshold: Float = 0.75f,

    /** Minimum ratio-test matches required before homography estimation is attempted. */
    val minGoodMatches: Int = 12,

    /** RANSAC reprojection threshold in normalized-image pixels. */
    val ransacReprojThresholdPx: Double = 4.0,

    /** Minimum RANSAC inliers required for a match. */
    val minInlierCount: Int = 8,

    /** Minimum inlier ratio (inliers / good matches) required for a match. */
    val minInlierRatio: Float = 0.30f,

    /** Minimum combined confidence required for a match. */
    val minConfidence: Float = 0.40f,

    /** Inlier count at which the count factor saturates, i.e. confidence equals the inlier ratio. */
    val fullConfidenceInlierCount: Int = 25,

    /** Fast-path reject limit for the perceptual hash Hamming distance, or `null` to disable. */
    val perceptualHashMaxDistance: Int? = null,
) {
    init {
        require(ratioTestThreshold in 0f..1f) { "ratioTestThreshold must be within 0..1" }
        require(minGoodMatches >= 4) { "minGoodMatches must be at least 4 (homography needs 4 points)" }
        require(ransacReprojThresholdPx > 0.0) { "ransacReprojThresholdPx must be positive" }
        require(minInlierCount >= 4) { "minInlierCount must be at least 4 (homography needs 4 points)" }
        require(minInlierRatio in 0f..1f) { "minInlierRatio must be within 0..1" }
        require(minConfidence in 0f..1f) { "minConfidence must be within 0..1" }
        require(fullConfidenceInlierCount > 0) { "fullConfidenceInlierCount must be positive" }
        require(perceptualHashMaxDistance == null || perceptualHashMaxDistance in 0..64) {
            "perceptualHashMaxDistance must be within 0..64 or null"
        }
    }

    /** Returns whether verified RANSAC evidence satisfies all configured match thresholds. */
    fun isMatch(
        inlierCount: Int,
        goodMatchCount: Int,
        confidence: Float,
    ): Boolean {
        if (goodMatchCount <= 0) return false
        val inlierRatio = inlierCount.toFloat() / goodMatchCount
        return inlierCount >= minInlierCount &&
            inlierRatio >= minInlierRatio &&
            confidence >= minConfidence
    }

    companion object {
        val Default = MatchThresholds()
    }
}

/**
 * Applies Lowe's ratio test while allowing exact zero-distance matches through.
 * Two zero distances are common for identical images with repeated descriptors;
 * the usual strict comparison would otherwise reject them before RANSAC verification.
 */
internal fun passesRatioTest(
    bestDistance: Float,
    secondDistance: Float,
    threshold: Float,
): Boolean = bestDistance == 0f && secondDistance == 0f ||
    bestDistance < threshold * secondDistance

open class ImageMatchingException(message: String, cause: Throwable? = null) : Exception(message, cause)

class OpenCVUnavailableException(message: String, cause: Throwable? = null) : ImageMatchingException(message, cause)

class ImageDecodingException(message: String, cause: Throwable? = null) : ImageMatchingException(message, cause)
