package com.coinchecker.android.data.matching

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatchingSettingsRepositoryTest {
    @Test
    fun settingsSurviveNewRepositoryInstance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = MatchingSettingsRepositoryProvider.getInstance(context)
        provider.updateSettings(MatchingSettings.Default)
        try {
            val expected = MatchingSettings.Default.copy(similarityThresholdPercent = 73)
            SharedPreferencesMatchingSettingsRepository(context).updateSettings(expected)

            assertEquals(expected, SharedPreferencesMatchingSettingsRepository(context).getSettings())
        } finally {
            provider.updateSettings(MatchingSettings.Default)
        }
    }

    @Test
    fun invalidStoredValueFallsBackToDefault() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = MatchingSettingsRepositoryProvider.getInstance(context)
        provider.updateSettings(MatchingSettings.Default)
        try {
            context.getSharedPreferences("coin_matching_settings", Context.MODE_PRIVATE)
                .edit()
                .putInt("similarity_threshold_percent", 500)
                .commit()

            assertEquals(
                MatchingSettings.Default,
                SharedPreferencesMatchingSettingsRepository(context).getSettings(),
            )
        } finally {
            provider.updateSettings(MatchingSettings.Default)
        }
    }
}
