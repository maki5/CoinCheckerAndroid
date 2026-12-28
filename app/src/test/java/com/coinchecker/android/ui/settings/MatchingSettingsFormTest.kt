package com.coinchecker.android.ui.settings

import com.coinchecker.android.data.matching.MatchingSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MatchingSettingsFormTest {
    @Test
    fun `form round trips similarity threshold`() {
        val settings = MatchingSettings(similarityThresholdPercent = 55)

        assertEquals(settings, MatchingSettingsForm.from(settings).toSettings())
    }

    @Test
    fun `default form preserves default settings`() {
        assertEquals(MatchingSettings.Default, MatchingSettingsForm.defaults().toSettings())
    }

    @Test
    fun `invalid form values are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            MatchingSettingsForm.defaults()
                .copy(similarityThresholdPercent = "101")
                .toSettings()
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatchingSettingsForm.defaults()
                .copy(similarityThresholdPercent = "not-a-number")
                .toSettings()
        }
        assertThrows(IllegalArgumentException::class.java) {
            MatchingSettingsForm.defaults()
                .copy(similarityThresholdPercent = "-1")
                .toSettings()
        }
    }
}
