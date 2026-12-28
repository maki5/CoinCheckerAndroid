package com.coinchecker.android.data.matching

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchThresholdsTest {
    @Test
    fun `match decisions include every configured boundary`() {
        val thresholds = MatchThresholds(
            minGoodMatches = 4,
            minInlierCount = 8,
            minInlierRatio = 0.30f,
            minConfidence = 0.40f,
            fullConfidenceInlierCount = 25,
        )

        assertTrue(thresholds.isMatch(inlierCount = 8, goodMatchCount = 26, confidence = 0.40f))
        assertFalse(thresholds.isMatch(inlierCount = 7, goodMatchCount = 26, confidence = 0.40f))
        assertFalse(thresholds.isMatch(inlierCount = 8, goodMatchCount = 27, confidence = 0.40f))
        assertFalse(thresholds.isMatch(inlierCount = 8, goodMatchCount = 26, confidence = 0.39f))
        assertFalse(thresholds.isMatch(inlierCount = 8, goodMatchCount = 0, confidence = 1f))
    }

    @Test
    fun `ratio test accepts exact zero distance matches but rejects weak matches`() {
        assertTrue(passesRatioTest(bestDistance = 0f, secondDistance = 0f, threshold = 0.75f))
        assertTrue(passesRatioTest(bestDistance = 0f, secondDistance = 10f, threshold = 0.75f))
        assertTrue(passesRatioTest(bestDistance = 2f, secondDistance = 4f, threshold = 0.75f))
        assertFalse(passesRatioTest(bestDistance = 3f, secondDistance = 4f, threshold = 0.75f))
    }

    @Test
    fun `threshold values are validated at construction`() {
        assertInvalid { MatchThresholds(ratioTestThreshold = -0.01f) }
        assertInvalid { MatchThresholds(ratioTestThreshold = 1.01f) }
        assertInvalid { MatchThresholds(minGoodMatches = 3) }
        assertInvalid { MatchThresholds(ransacReprojThresholdPx = 0.0) }
        assertInvalid { MatchThresholds(minInlierCount = 3) }
        assertInvalid { MatchThresholds(minInlierRatio = -0.01f) }
        assertInvalid { MatchThresholds(minInlierRatio = 1.01f) }
        assertInvalid { MatchThresholds(minConfidence = -0.01f) }
        assertInvalid { MatchThresholds(minConfidence = 1.01f) }
        assertInvalid { MatchThresholds(fullConfidenceInlierCount = 0) }
        assertInvalid { MatchThresholds(perceptualHashMaxDistance = -1) }
        assertInvalid { MatchThresholds(perceptualHashMaxDistance = 65) }
    }

    @Test
    fun `perceptual hash rejection distance supports the full hash range`() {
        MatchThresholds(perceptualHashMaxDistance = 0)
        MatchThresholds(perceptualHashMaxDistance = 64)
        MatchThresholds(perceptualHashMaxDistance = null)
        Unit
    }

    private fun assertInvalid(block: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { block() }
        Unit
    }
}
