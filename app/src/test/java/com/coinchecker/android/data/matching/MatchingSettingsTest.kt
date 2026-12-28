package com.coinchecker.android.data.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingSettingsTest {
    @Test
    fun `default settings preserve existing matcher thresholds`() {
        assertEquals(MatchThresholds.Default, MatchingSettings.Default.toMatchThresholds())
    }

    @Test
    fun `similarity percentage controls the match boundary`() {
        val thresholds = MatchingSettings(similarityThresholdPercent = 60).toMatchThresholds()

        assertTrue(
            thresholds.isMatch(
                inlierCount = 20,
                goodMatchCount = 20,
                confidence = 0.60f,
            ),
        )
        assertFalse(
            thresholds.isMatch(
                inlierCount = 20,
                goodMatchCount = 20,
                confidence = 0.59f,
            ),
        )
        assertEquals(MatchThresholds.Default.ratioTestThreshold, thresholds.ratioTestThreshold)
        assertEquals(MatchThresholds.Default.minGoodMatches, thresholds.minGoodMatches)
        assertEquals(MatchThresholds.Default.minInlierCount, thresholds.minInlierCount)
    }

    @Test
    fun `invalid similarity percentages are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            MatchingSettings(similarityThresholdPercent = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatchingSettings(similarityThresholdPercent = 101)
        }
    }
}
