package com.coinchecker.android.ui.settings

import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.backup.BackupInspection
import com.coinchecker.android.data.backup.BackupOperations
import com.coinchecker.android.data.backup.BackupSummary
import com.coinchecker.android.data.backup.RestoreMode
import com.coinchecker.android.data.language.InMemoryLanguageSettingsRepository
import com.coinchecker.android.data.matching.InMemoryMatchingSettingsRepository
import com.coinchecker.android.ui.theme.CoinCheckerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun thresholdEditsApplyImmediatelyWithoutSaveControls() {
        val repository = InMemoryMatchingSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        composeRule.setContent {
            CoinCheckerTheme {
                SettingsScreen(viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText("Save settings").assertDoesNotExist()
        composeRule.onNodeWithText("Restore default").assertDoesNotExist()
        composeRule.onNodeWithText("40").performTextReplacement("65")

        assertEquals(65, repository.getSettings().similarityThresholdPercent)
    }

    @Test
    fun backupExportShowsConsentDialog() {
        val operations = object : BackupOperations {
            override suspend fun exportBackup(uri: String) = Unit

            override suspend fun inspectRestore(uri: String): BackupInspection =
                throw UnsupportedOperationException()

            override suspend fun restoreBackup(
                uri: String,
                mode: RestoreMode,
                expectedArchiveChecksum: String?,
            ): BackupSummary = throw UnsupportedOperationException()
        }
        val viewModel = SettingsViewModel(
            InMemoryMatchingSettingsRepository(),
            InMemoryLanguageSettingsRepository(),
            operations,
        )
        composeRule.setContent {
            CoinCheckerTheme {
                SettingsScreen(viewModel = viewModel)
            }
        }

        composeRule.onNodeWithText("Data & backup").assertExists()
        composeRule.onNodeWithText("Export backup").performClick()
        composeRule.onNodeWithText("Export a backup?").assertExists()
        composeRule.onNodeWithText("Import backup").assertExists()
    }

    @Test
    fun restoreCompletionIsConsumedOnlyOnce() {
        val summary = BackupSummary(1, 1, 1, 123L)
        val operations = object : BackupOperations {
            override suspend fun exportBackup(uri: String) = Unit

            override suspend fun inspectRestore(uri: String): BackupInspection = BackupInspection(
                summary = summary,
                existingCoinCount = 0,
                archiveChecksum = "checksum",
                hasExistingData = false,
            )

            override suspend fun restoreBackup(
                uri: String,
                mode: RestoreMode,
                expectedArchiveChecksum: String?,
            ): BackupSummary = summary
        }
        val viewModel = SettingsViewModel(
            InMemoryMatchingSettingsRepository(),
            InMemoryLanguageSettingsRepository(),
            operations,
        )
        var restoreCallbacks = 0
        val compositionKey = mutableStateOf(0)
        composeRule.setContent {
            key(compositionKey.value) {
                CoinCheckerTheme {
                    SettingsScreen(
                        viewModel = viewModel,
                        onDataRestored = { restoreCallbacks += 1 },
                    )
                }
            }
        }

        composeRule.runOnIdle { viewModel.inspectRestore("content://backup") }
        composeRule.waitForIdle()
        composeRule.runOnIdle { viewModel.confirmRestore() }
        composeRule.waitForIdle()
        assertEquals(1, restoreCallbacks)

        composeRule.runOnIdle { compositionKey.value += 1 }
        composeRule.waitForIdle()
        assertEquals(1, restoreCallbacks)
    }
}
