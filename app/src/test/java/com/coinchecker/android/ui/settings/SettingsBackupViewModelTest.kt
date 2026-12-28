package com.coinchecker.android.ui.settings

import com.coinchecker.android.data.backup.BackupFormatException
import com.coinchecker.android.data.backup.BackupInspection
import com.coinchecker.android.data.backup.BackupOperations
import com.coinchecker.android.data.backup.BackupSummary
import com.coinchecker.android.data.backup.RestoreMode
import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.InMemoryLanguageSettingsRepository
import com.coinchecker.android.data.matching.InMemoryMatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsBackupViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `restore waits for confirmation and refreshes restored settings`() = runTest {
        val matching = InMemoryMatchingSettingsRepository()
        val language = InMemoryLanguageSettingsRepository()
        val operations = FakeBackupOperations(
            onRestore = {
                matching.updateSettings(MatchingSettings(88))
                language.updateLanguage(AppLanguage.ROMANIAN)
            },
        )
        val viewModel = SettingsViewModel(matching, language, operations)

        viewModel.inspectRestore("content://backup")
        runCurrent()

        assertNotNull(viewModel.uiState.value.pendingRestore)
        assertTrue(operations.restored.isEmpty())

        viewModel.confirmRestore()
        runCurrent()

        assertEquals(listOf("content://backup" to RestoreMode.REPLACE), operations.restored)
        assertEquals(listOf("checked-checksum"), operations.expectedChecksums)
        assertEquals(88, viewModel.uiState.value.settings.similarityThresholdPercent)
        assertEquals(AppLanguage.ROMANIAN, viewModel.uiState.value.language)
        assertEquals(BackupUiSuccess.RESTORE, viewModel.uiState.value.backupSuccess)
        assertTrue(viewModel.uiState.value.dataRestored)
        assertNull(viewModel.uiState.value.pendingRestore)
        viewModel.consumeDataRestored()
        assertTrue(!viewModel.uiState.value.dataRestored)
    }

    @Test
    fun `invalid backup exposes an error without a pending restore`() = runTest {
        val operations = FakeBackupOperations(
            inspectionError = BackupFormatException("bad archive"),
        )
        val viewModel = SettingsViewModel(
            InMemoryMatchingSettingsRepository(),
            InMemoryLanguageSettingsRepository(),
            operations,
        )

        viewModel.inspectRestore("content://bad-backup")
        runCurrent()

        assertEquals(BackupUiError.INVALID_FILE, viewModel.uiState.value.backupError)
        assertNull(viewModel.uiState.value.pendingRestore)
        assertTrue(!viewModel.uiState.value.isBackupWorking)
    }

    private class FakeBackupOperations(
        private val inspectionError: Exception? = null,
        private val onRestore: () -> Unit = {},
    ) : BackupOperations {
        val restored = mutableListOf<Pair<String, RestoreMode>>()
        val expectedChecksums = mutableListOf<String?>()
        private val summary = BackupSummary(
            coinCount = 2,
            imageCount = 3,
            fileCount = 3,
            createdAt = 123L,
        )

        override suspend fun exportBackup(uri: String) = Unit

        override suspend fun inspectRestore(uri: String): BackupInspection {
            inspectionError?.let { throw it }
            return BackupInspection(
                summary,
                existingCoinCount = 1,
                archiveChecksum = "checked-checksum",
            )
        }

        override suspend fun restoreBackup(
            uri: String,
            mode: RestoreMode,
            expectedArchiveChecksum: String?,
        ): BackupSummary {
            restored += uri to mode
            expectedChecksums += expectedArchiveChecksum
            onRestore()
            return summary
        }
    }
}
