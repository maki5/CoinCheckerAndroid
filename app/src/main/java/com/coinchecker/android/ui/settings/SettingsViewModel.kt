package com.coinchecker.android.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.coinchecker.android.data.matching.MatchingSettings
import com.coinchecker.android.data.matching.MatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettingsRepositoryProvider
import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.InMemoryLanguageSettingsRepository
import com.coinchecker.android.data.language.LanguageSettingsRepository
import com.coinchecker.android.data.language.SharedPreferencesLanguageSettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Text form state keeps incomplete input from being written to preferences. */
data class MatchingSettingsForm(
    val similarityThresholdPercent: String,
) {
    fun toSettings(): MatchingSettings {
        val value = similarityThresholdPercent.trim().toIntOrNull()
            ?: throw IllegalArgumentException("Similarity threshold must be a whole number")
        require(value in 0..100) { "Similarity threshold must be between 0 and 100" }
        return MatchingSettings(similarityThresholdPercent = value)
    }

    companion object {
        fun from(settings: MatchingSettings): MatchingSettingsForm = MatchingSettingsForm(
            similarityThresholdPercent = settings.similarityThresholdPercent.toString(),
        )

        fun defaults(): MatchingSettingsForm = from(MatchingSettings.Default)
    }
}

data class SettingsUiState(
    val settings: MatchingSettings = MatchingSettings.Default,
    val form: MatchingSettingsForm = MatchingSettingsForm.defaults(),
    val language: AppLanguage = AppLanguage.Default,
    val hasError: Boolean = false,
)

class SettingsViewModel(
    private val settingsRepository: MatchingSettingsRepository,
    private val languageRepository: LanguageSettingsRepository = InMemoryLanguageSettingsRepository(),
) : ViewModel() {
    private val initialSettings = settingsRepository.getSettings()
    private val initialLanguage = languageRepository.getLanguage()
    private val _uiState = MutableStateFlow(
        SettingsUiState(
            settings = initialSettings,
            form = MatchingSettingsForm.from(initialSettings),
            language = initialLanguage,
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun updateForm(form: MatchingSettingsForm) {
        val settings = try {
            form.toSettings()
        } catch (_: IllegalArgumentException) {
            _uiState.update { it.copy(form = form, hasError = true) }
            return
        }
        try {
            settingsRepository.updateSettings(settings)
            _uiState.update {
                it.copy(
                    settings = settings,
                    form = form,
                    hasError = false,
                )
            }
        } catch (_: Exception) {
            _uiState.update { it.copy(form = form, hasError = true) }
        }
    }

    fun selectLanguage(language: AppLanguage) {
        if (language == _uiState.value.language) return
        languageRepository.updateLanguage(language)
        _uiState.update { it.copy(language = language) }
    }
}

class SettingsViewModelFactory(
    private val context: Context,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        return SettingsViewModel(
            MatchingSettingsRepositoryProvider.getInstance(context.applicationContext),
            SharedPreferencesLanguageSettingsRepository(context.applicationContext),
        ) as T
    }
}
