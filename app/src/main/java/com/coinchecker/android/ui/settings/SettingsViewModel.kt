package com.coinchecker.android.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.coinchecker.android.data.matching.MatchingSettings
import com.coinchecker.android.data.matching.MatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettingsRepositoryProvider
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
    val hasError: Boolean = false,
    val isSaved: Boolean = false,
)

class SettingsViewModel(
    private val settingsRepository: MatchingSettingsRepository,
) : ViewModel() {
    private val initialSettings = settingsRepository.getSettings()
    private val _uiState = MutableStateFlow(
        SettingsUiState(
            settings = initialSettings,
            form = MatchingSettingsForm.from(initialSettings),
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun updateForm(form: MatchingSettingsForm) {
        _uiState.update {
            it.copy(form = form, hasError = false, isSaved = false)
        }
    }

    fun save() {
        val settings = try {
            _uiState.value.form.toSettings()
        } catch (_: IllegalArgumentException) {
            _uiState.update { it.copy(hasError = true, isSaved = false) }
            return
        }
        try {
            settingsRepository.updateSettings(settings)
            _uiState.update {
                it.copy(
                    settings = settings,
                    form = MatchingSettingsForm.from(settings),
                    hasError = false,
                    isSaved = true,
                )
            }
        } catch (_: Exception) {
            _uiState.update { it.copy(hasError = true, isSaved = false) }
        }
    }

    fun restoreDefaults() {
        updateForm(MatchingSettingsForm.defaults())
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
        ) as T
    }
}
