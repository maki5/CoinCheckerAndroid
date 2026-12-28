package com.coinchecker.android.data.matching

/**
 * The user-configurable part of image matching.
 *
 * All other matcher and OpenCV parameters remain at [MatchThresholds.Default] or the
 * feature extractor's existing defaults.
 */
data class MatchingSettings(
    /** Minimum combined confidence, in percent, for a photo pair to be a review candidate. */
    val similarityThresholdPercent: Int = 40,
) {
    init {
        require(similarityThresholdPercent in 0..100) {
            "similarityThresholdPercent must be within 0..100"
        }
    }

    fun toMatchThresholds(): MatchThresholds = MatchThresholds.Default.copy(
        minConfidence = similarityThresholdPercent / 100f,
    )

    companion object {
        val Default = MatchingSettings()
    }
}
