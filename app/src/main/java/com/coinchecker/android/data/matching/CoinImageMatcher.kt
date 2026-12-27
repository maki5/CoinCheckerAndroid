package com.coinchecker.android.data.matching

import android.graphics.Bitmap
import java.io.File

/**
 * Facade combining [ImageFeatureExtractor] and [ImageMatcher] for the image-only
 * matching flow: decode an image, extract its features (persist them via the data
 * layer), then match the features against stored candidates.
 *
 * All functions are suspending and offload work to [Dispatchers.Default].
 */
class CoinImageMatcher(
    maxImageDimension: Int = ImageFeatureExtractor.DEFAULT_MAX_IMAGE_DIMENSION,
    orbFeatureCount: Int = ImageFeatureExtractor.DEFAULT_ORB_FEATURE_COUNT,
) {
    private val extractor = ImageFeatureExtractor(maxImageDimension, orbFeatureCount)
    private val matcher = ImageMatcher()

    suspend fun extractFeatures(file: File): ExtractedImageFeatures = extractor.extract(file)

    suspend fun extractFeatures(bytes: ByteArray): ExtractedImageFeatures = extractor.extract(bytes)

    /** The caller keeps ownership of [bitmap]; it is never recycled here. */
    suspend fun extractFeatures(bitmap: Bitmap): ExtractedImageFeatures = extractor.extract(bitmap)

    suspend fun match(
        query: ExtractedImageFeatures,
        candidate: ExtractedImageFeatures,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): MatchResult = matcher.match(query, candidate, thresholds)

    suspend fun matchCandidate(
        query: ExtractedImageFeatures,
        candidate: MatchCandidate,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): CandidateMatchResult = matcher.matchCandidate(query, candidate, thresholds)

    /** Matches [query] against all [candidates], best confidence first. */
    suspend fun matchAgainstAll(
        query: ExtractedImageFeatures,
        candidates: List<MatchCandidate>,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): List<CandidateMatchResult> = matcher.matchAgainstAll(query, candidates, thresholds)

    /** Convenience: extract features from both files, then match them. */
    suspend fun matchFiles(
        queryFile: File,
        candidateFile: File,
        thresholds: MatchThresholds = MatchThresholds.Default,
    ): MatchResult {
        val queryFeatures = extractor.extract(queryFile)
        val candidateFeatures = extractor.extract(candidateFile)
        return matcher.match(queryFeatures, candidateFeatures, thresholds)
    }
}
