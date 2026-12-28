package com.coinchecker.android.data.matching

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.DMatch
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.features2d.BFMatcher

/**
 * Matches extracted ORB features of two images to decide whether they show the same
 * visible design from the same side.
 *
 * Pipeline per pair: optional perceptual-hash fast negative path, BFMatcher (Hamming)
 * k=2 nearest-neighbor search, Lowe ratio test, then RANSAC homography estimation with
 * inlier verification. Confidence combines the inlier ratio with an absolute inlier-count
 * factor; a pair is a [MatchStatus.MATCH] only when [MatchThresholds] are all satisfied.
 *
 * All work runs on [Dispatchers.Default]; every native `Mat` is released before returning.
 * OpenCV calls are blocking and not interruptible mid-call, but cancellation is observed
 * between pipeline stages and between candidates in [matchAgainstAll].
 */
class ImageMatcher {

    suspend fun match(
        query: ExtractedImageFeatures,
        candidate: ExtractedImageFeatures,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): MatchResult = withContext(Dispatchers.Default) {
        OpenCVInitializer.ensureInitialized()
        coroutineContext.ensureActive()
        matchInternal(query, candidate, thresholds)
    }

    suspend fun matchCandidate(
        query: ExtractedImageFeatures,
        candidate: MatchCandidate,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): CandidateMatchResult = CandidateMatchResult(
        candidateId = candidate.candidateId,
        result = match(query, candidate.features, thresholds),
    )

    /**
     * Matches [query] against every candidate sequentially, best confidence first.
     * Candidates are compared one at a time to keep native memory usage bounded.
     */
    suspend fun matchAgainstAll(
        query: ExtractedImageFeatures,
        candidates: List<MatchCandidate>,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): List<CandidateMatchResult> = withContext(Dispatchers.Default) {
        OpenCVInitializer.ensureInitialized()
        val results = ArrayList<CandidateMatchResult>(candidates.size)
        for (candidate in candidates) {
            coroutineContext.ensureActive()
            results += CandidateMatchResult(
                candidateId = candidate.candidateId,
                result = matchInternal(query, candidate.features, thresholds),
            )
        }
        results.sortWith(
            compareByDescending<CandidateMatchResult> { it.result.confidence }
                .thenByDescending { it.result.inlierCount },
        )
        results
    }

    private fun matchInternal(
        query: ExtractedImageFeatures,
        candidate: ExtractedImageFeatures,
        thresholds: MatchThresholds,
    ): MatchResult {
        // Fast negative path only: a large hash distance rejects, a small one never approves.
        var hashDistance: Int? = null
        val hashLimit = thresholds.perceptualHashMaxDistance
        if (hashLimit != null) {
            val distance = PerceptualHash.hammingDistance(query.perceptualHash, candidate.perceptualHash)
            hashDistance = distance
            if (distance > hashLimit) {
                return MatchResult(
                    status = MatchStatus.NO_MATCH,
                    perceptualHashDistance = distance,
                    reason = "Perceptual hash distance $distance exceeds fast-path limit $hashLimit",
                )
            }
        }

        if (query.isEmpty || candidate.isEmpty) {
            return MatchResult(
                status = MatchStatus.INSUFFICIENT_DATA,
                perceptualHashDistance = hashDistance,
                reason = "One of the images has no ORB features to match",
            )
        }
        if (query.descriptorRows < 2 || candidate.descriptorRows < 2) {
            return MatchResult(
                status = MatchStatus.INSUFFICIENT_DATA,
                perceptualHashDistance = hashDistance,
                reason = "At least two descriptors per image are required for ratio matching",
            )
        }
        if (query.descriptorCols != candidate.descriptorCols) {
            throw ImageMatchingException(
                "Descriptor size mismatch between query (${query.descriptorCols}) " +
                    "and candidate (${candidate.descriptorCols})",
            )
        }

        val queryDescriptors = descriptorMat(query)
        val candidateDescriptors = try {
            descriptorMat(candidate)
        } catch (throwable: Throwable) {
            queryDescriptors.release()
            throw throwable
        }
        val matcher = BFMatcher.create(Core.NORM_HAMMING)
        val knnMatches = ArrayList<MatOfDMatch>(query.descriptorRows)
        try {
            matcher.knnMatch(queryDescriptors, candidateDescriptors, knnMatches, 2)

            val goodMatches = ArrayList<DMatch>()
            for (entry in knnMatches) {
                val pair = entry.toArray()
                if (pair.size >= 2 && passesRatioTest(
                        pair[0].distance,
                        pair[1].distance,
                        thresholds.ratioTestThreshold,
                    )
                ) {
                    goodMatches += pair[0]
                }
            }
            if (goodMatches.size < thresholds.minGoodMatches) {
                return MatchResult(
                    status = MatchStatus.INSUFFICIENT_DATA,
                    goodMatchCount = goodMatches.size,
                    perceptualHashDistance = hashDistance,
                    reason = "Only ${goodMatches.size} matches passed the ratio test " +
                        "(minimum ${thresholds.minGoodMatches})",
                )
            }

            val sourcePoints = MatOfPoint2f()
            val targetPoints = MatOfPoint2f()
            val inlierMask = Mat()
            try {
                val sourceList = ArrayList<Point>(goodMatches.size)
                val targetList = ArrayList<Point>(goodMatches.size)
                for (goodMatch in goodMatches) {
                    val queryKeypoint = query.keypoints.getOrNull(goodMatch.queryIdx) ?: continue
                    val candidateKeypoint = candidate.keypoints.getOrNull(goodMatch.trainIdx) ?: continue
                    sourceList += Point(queryKeypoint.x.toDouble(), queryKeypoint.y.toDouble())
                    targetList += Point(candidateKeypoint.x.toDouble(), candidateKeypoint.y.toDouble())
                }
                if (sourceList.size < thresholds.minGoodMatches) {
                    return MatchResult(
                        status = MatchStatus.INSUFFICIENT_DATA,
                        goodMatchCount = goodMatches.size,
                        perceptualHashDistance = hashDistance,
                        reason = "Too few valid keypoint correspondences for homography estimation",
                    )
                }
                sourcePoints.fromList(sourceList)
                targetPoints.fromList(targetList)

                val estimated = Calib3d.findHomography(
                    sourcePoints,
                    targetPoints,
                    Calib3d.RANSAC,
                    thresholds.ransacReprojThresholdPx,
                    inlierMask,
                )
                try {
                    if (estimated.empty()) {
                        return MatchResult(
                            status = MatchStatus.NO_MATCH,
                            goodMatchCount = goodMatches.size,
                            perceptualHashDistance = hashDistance,
                            reason = "RANSAC could not estimate a consistent homography",
                        )
                    }
                    val maskBytes = ByteArray(inlierMask.rows())
                    if (maskBytes.isNotEmpty()) {
                        inlierMask.get(0, 0, maskBytes)
                    }
                    val inlierCount = maskBytes.count { it != 0.toByte() }
                    val inlierRatio = inlierCount.toFloat() / goodMatches.size
                    // Scale confidence down when too few inliers support the ratio.
                    val countFactor = (inlierCount.toFloat() / thresholds.fullConfidenceInlierCount)
                        .coerceAtMost(1f)
                    val confidence = (inlierRatio * countFactor).coerceIn(0f, 1f)
                    val homographyValues = DoubleArray(9)
                    estimated.get(0, 0, homographyValues)
                    val isMatch = thresholds.isMatch(
                        inlierCount = inlierCount,
                        goodMatchCount = goodMatches.size,
                        confidence = confidence,
                    )
                    return MatchResult(
                        status = if (isMatch) MatchStatus.MATCH else MatchStatus.NO_MATCH,
                        confidence = confidence,
                        goodMatchCount = goodMatches.size,
                        inlierCount = inlierCount,
                        inlierRatio = inlierRatio,
                        homography = homographyValues.toList(),
                        perceptualHashDistance = hashDistance,
                        reason = if (isMatch) {
                            null
                        } else {
                            "Below match thresholds (inliers=$inlierCount/${goodMatches.size}, " +
                                "ratio=$inlierRatio, confidence=$confidence)"
                        },
                    )
                } finally {
                    estimated.release()
                }
            } finally {
                sourcePoints.release()
                targetPoints.release()
                inlierMask.release()
            }
        } finally {
            for (entry in knnMatches) entry.release()
            queryDescriptors.release()
            candidateDescriptors.release()
        }
    }

    private fun descriptorMat(features: ExtractedImageFeatures): Mat {
        val rows = features.descriptorRows
        val cols = features.descriptorCols
        if (rows <= 0 || cols <= 0 || features.descriptorBytes.size != rows * cols) {
            throw ImageMatchingException(
                "Corrupted descriptor data (rows=$rows, cols=$cols, bytes=${features.descriptorBytes.size})",
            )
        }
        val mat = Mat(rows, cols, CvType.CV_8UC1)
        try {
            mat.put(0, 0, features.descriptorBytes)
        } catch (throwable: Throwable) {
            mat.release()
            throw throwable
        }
        return mat
    }
}
