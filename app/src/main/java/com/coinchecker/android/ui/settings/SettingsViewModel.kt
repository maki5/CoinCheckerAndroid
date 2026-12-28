package com.coinchecker.android.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.backup.BackupConflictException
import com.coinchecker.android.data.backup.BackupFormatException
import com.coinchecker.android.data.backup.BackupOperations
import com.coinchecker.android.data.backup.BackupSummary
import com.coinchecker.android.data.backup.BackupUnsupportedException
import com.coinchecker.android.data.backup.CoinBackupManager
import com.coinchecker.android.data.backup.RestoreMode
import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.InMemoryLanguageSettingsRepository
import com.coinchecker.android.data.language.LanguageSettingsRepository
import com.coinchecker.android.data.language.SharedPreferencesLanguageSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettings
import com.coinchecker.android.data.matching.MatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettingsRepositoryProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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

data class PendingRestore(
    val uri: String,
    val summary: BackupSummary,
    val existingCoinCount: Int,
    val archiveChecksum: String = "",
    val hasExistingData: Boolean = existingCoinCount > 0,
)

enum class BackupUiError {
    INVALID_FILE,
    UNSUPPORTED,
    CONFLICT,
    IO,
}

enum class BackupUiSuccess {
    EXPORT,
    RESTORE,
}

data class SettingsUiState(
    val settings: MatchingSettings = MatchingSettings.Default,
    val form: MatchingSettingsForm = MatchingSettingsForm.defaults(),
    val language: AppLanguage = AppLanguage.Default,
    val hasError: Boolean = false,
    val backupAvailable: Boolean = false,
    val isBackupWorking: Boolean = false,
    val showExportConfirmation: Boolean = false,
    val pendingRestore: PendingRestore? = null,
    val backupError: BackupUiError? = null,
    val backupSuccess: BackupUiSuccess? = null,
    val dataRestored: Boolean = false,
)

class SettingsViewModel(
    private val settingsRepository: MatchingSettingsRepository,
    private val languageRepository: LanguageSettingsRepository = InMemoryLanguageSettingsRepository(),
    private val backupOperations: BackupOperations? = null,
) : ViewModel() {
    private val initialSettings = settingsRepository.getSettings()
    private val initialLanguage = languageRepository.getLanguage()
    private val _uiState = MutableStateFlow(
        SettingsUiState(
            settings = initialSettings,
            form = MatchingSettingsForm.from(initialSettings),
            language = initialLanguage,
            backupAvailable = backupOperations != null,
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

    fun requestExportConfirmation() {
        _uiState.update {
            it.copy(
                showExportConfirmation = true,
                backupError = null,
                backupSuccess = null,
            )
        }
    }

    fun dismissExportConfirmation() {
        if (!_uiState.value.isBackupWorking) {
            _uiState.update { it.copy(showExportConfirmation = false) }
        }
    }

    fun exportBackup(uri: String) {
        val operations = backupOperations ?: return
        if (_uiState.value.isBackupWorking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBackupWorking = true,
                    showExportConfirmation = false,
                    backupError = null,
                    backupSuccess = null,
                )
            }
            try {
                operations.exportBackup(uri)
                _uiState.update {
                    it.copy(isBackupWorking = false, backupSuccess = BackupUiSuccess.EXPORT)
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                showBackupError(exception)
            }
        }
    }

    fun inspectRestore(uri: String) {
        val operations = backupOperations ?: return
        if (_uiState.value.isBackupWorking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBackupWorking = true,
                    pendingRestore = null,
                    backupError = null,
                    backupSuccess = null,
                )
            }
            try {
                val inspection = operations.inspectRestore(uri)
                _uiState.update {
                    it.copy(
                        isBackupWorking = false,
                        pendingRestore = PendingRestore(
                            uri = uri,
                            summary = inspection.summary,
                            existingCoinCount = inspection.existingCoinCount,
                            archiveChecksum = inspection.archiveChecksum,
                            hasExistingData = inspection.hasExistingData,
                        ),
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                showBackupError(exception)
            }
        }
    }

    fun confirmRestore() {
        val operations = backupOperations ?: return
        val pending = _uiState.value.pendingRestore ?: return
        if (_uiState.value.isBackupWorking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isBackupWorking = true, backupError = null, backupSuccess = null)
            }
            try {
                val mode = if (pending.hasExistingData) {
                    RestoreMode.REPLACE
                } else {
                    RestoreMode.IF_EMPTY
                }
                operations.restoreBackup(
                    pending.uri,
                    mode,
                    pending.archiveChecksum,
                )
                val restoredSettings = runCatching { settingsRepository.getSettings() }
                    .getOrElse { _uiState.value.settings }
                val restoredLanguage = runCatching { languageRepository.getLanguage() }
                    .getOrElse { _uiState.value.language }
                _uiState.update {
                    it.copy(
                        isBackupWorking = false,
                        pendingRestore = null,
                        settings = restoredSettings,
                        form = MatchingSettingsForm.from(restoredSettings),
                        language = restoredLanguage,
                        hasError = false,
                        backupSuccess = BackupUiSuccess.RESTORE,
                        dataRestored = true,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                showBackupError(exception)
            }
        }
    }

    fun cancelRestore() {
        if (!_uiState.value.isBackupWorking) {
            _uiState.update { it.copy(pendingRestore = null, backupError = null) }
        }
    }

    fun consumeDataRestored() {
        _uiState.update { it.copy(dataRestored = false) }
    }

    private fun showBackupError(exception: Exception) {
        val error = when (exception) {
            is BackupConflictException -> BackupUiError.CONFLICT
            is BackupUnsupportedException -> BackupUiError.UNSUPPORTED
            is BackupFormatException -> BackupUiError.INVALID_FILE
            else -> BackupUiError.IO
        }
        _uiState.update {
            it.copy(
                isBackupWorking = false,
                pendingRestore = null,
                backupError = error,
                backupSuccess = null,
            )
        }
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
        val appContext = context.applicationContext
        val matchingRepository = MatchingSettingsRepositoryProvider.getInstance(appContext)
        val languageRepository = SharedPreferencesLanguageSettingsRepository(appContext)
        val backupOperations = CoinBackupManager(
            context = appContext,
            languageRepository = languageRepository,
            matchingSettingsRepository = matchingRepository,
        )
        return SettingsViewModel(
            matchingRepository,
            languageRepository,
            backupOperations,
        ) as T
    }
}
