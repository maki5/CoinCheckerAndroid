package com.coinchecker.android.data.matching

import android.graphics.Bitmap
import java.io.File

/**
 * Facade combining [ImageFeatureExtractor] and [ImageMatcher] for the image-only
 * matching flow: decode an image, extract its features (persist them via the data
 * layer), then match the features against stored candidates.
 *
 * All functions are suspending and offload work to [Dispatchers.Default]. When a
 * [MatchingSettingsRepository] is supplied, each match reads the latest similarity threshold.
 * Image extraction always uses the constructor's existing defaults.
 */
class CoinImageMatcher(
    maxImageDimension: Int = ImageFeatureExtractor.DEFAULT_MAX_IMAGE_DIMENSION,
    orbFeatureCount: Int = ImageFeatureExtractor.DEFAULT_ORB_FEATURE_COUNT,
    private val settingsRepository: MatchingSettingsRepository? = null,
    coinRoiEnabled: Boolean = true,
) {
    private val featureExtractor = ImageFeatureExtractor(
        maxImageDimension = maxImageDimension,
        orbFeatureCount = orbFeatureCount,
        coinRoiEnabled = coinRoiEnabled,
    )
    private val matcher = ImageMatcher()

    private fun currentThresholds(overrides: MatchThresholds?): MatchThresholds =
        overrides ?: settingsRepository?.getSettings()?.toMatchThresholds() ?: MatchThresholds.Default

    suspend fun extractFeatures(file: File): ExtractedImageFeatures = featureExtractor.extract(file)

    suspend fun extractFeatures(bytes: ByteArray): ExtractedImageFeatures = featureExtractor.extract(bytes)

    /** The caller keeps ownership of [bitmap]; it is never recycled here. */
    suspend fun extractFeatures(bitmap: Bitmap): ExtractedImageFeatures = featureExtractor.extract(bitmap)

    suspend fun match(
        query: ExtractedImageFeatures,
        candidate: ExtractedImageFeatures,
        thresholds: MatchThresholds? = null,
    ): MatchResult = matcher.match(query, candidate, currentThresholds(thresholds))

    suspend fun matchCandidate(
        query: ExtractedImageFeatures,
        candidate: MatchCandidate,
        thresholds: MatchThresholds? = null,
    ): CandidateMatchResult = matcher.matchCandidate(query, candidate, currentThresholds(thresholds))

    /** Matches [query] against all [candidates], best confidence first. */
    suspend fun matchAgainstAll(
        query: ExtractedImageFeatures,
        candidates: List<MatchCandidate>,
        thresholds: MatchThresholds? = null,
    ): List<CandidateMatchResult> = matcher.matchAgainstAll(
        query,
        candidates,
        currentThresholds(thresholds),
    )

    /** Convenience: extract features from both files, then match them. */
    suspend fun matchFiles(
        queryFile: File,
        candidateFile: File,
        thresholds: MatchThresholds? = null,
    ): MatchResult {
        val queryFeatures = featureExtractor.extract(queryFile)
        val candidateFeatures = featureExtractor.extract(candidateFile)
        return matcher.match(queryFeatures, candidateFeatures, currentThresholds(thresholds))
    }
}
