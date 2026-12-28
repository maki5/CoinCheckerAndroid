package com.coinchecker.android.data.matching

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Provides the current matching configuration to every matching flow. */
interface MatchingSettingsRepository {
    fun getSettings(): MatchingSettings

    fun updateSettings(settings: MatchingSettings)
}

/** In-memory implementation for tests and callers that do not need Android preferences. */
class InMemoryMatchingSettingsRepository(
    initialSettings: MatchingSettings = MatchingSettings.Default,
) : MatchingSettingsRepository {
    private val _settings = MutableStateFlow(initialSettings)
    val settings: StateFlow<MatchingSettings> = _settings.asStateFlow()

    override fun getSettings(): MatchingSettings = _settings.value

    override fun updateSettings(settings: MatchingSettings) {
        _settings.value = settings
    }
}

/** Persists the similarity threshold in app-private preferences. */
class SharedPreferencesMatchingSettingsRepository(
    context: Context,
) : MatchingSettingsRepository {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )
    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<MatchingSettings> = _settings.asStateFlow()

    override fun getSettings(): MatchingSettings = _settings.value

    override fun updateSettings(settings: MatchingSettings) {
        preferences.edit()
            .putInt(KEY_SIMILARITY_THRESHOLD, settings.similarityThresholdPercent)
            .apply()
        _settings.value = settings
    }

    private fun readSettings(): MatchingSettings {
        val value = runCatching {
            preferences.getInt(KEY_SIMILARITY_THRESHOLD, MatchingSettings.Default.similarityThresholdPercent)
        }.getOrDefault(MatchingSettings.Default.similarityThresholdPercent)
        return MatchingSettings(
            similarityThresholdPercent = if (value in 0..100) {
                value
            } else {
                MatchingSettings.Default.similarityThresholdPercent
            },
        )
    }

    private companion object {
        const val PREFERENCES_NAME = "coin_matching_settings"
        const val KEY_SIMILARITY_THRESHOLD = "similarity_threshold_percent"
    }
}

/** Shares one preferences-backed repository between the settings screen and matching service. */
object MatchingSettingsRepositoryProvider {
    @Volatile
    private var instance: SharedPreferencesMatchingSettingsRepository? = null

    fun getInstance(context: Context): SharedPreferencesMatchingSettingsRepository =
        instance ?: synchronized(this) {
            instance ?: SharedPreferencesMatchingSettingsRepository(context).also { instance = it }
        }
}
