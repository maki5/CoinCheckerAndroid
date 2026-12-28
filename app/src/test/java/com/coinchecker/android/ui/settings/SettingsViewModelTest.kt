package com.coinchecker.android.ui.settings

import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.InMemoryLanguageSettingsRepository
import com.coinchecker.android.data.matching.InMemoryMatchingSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsViewModelTest {
    @Test
    fun `valid input is applied immediately`() {
        val repository = InMemoryMatchingSettingsRepository()
        val viewModel = SettingsViewModel(repository)

        viewModel.updateForm(
            MatchingSettingsForm.defaults().copy(similarityThresholdPercent = "65"),
        )

        assertEquals(65, repository.getSettings().similarityThresholdPercent)
        assertEquals(65, viewModel.uiState.value.settings.similarityThresholdPercent)
        assertFalse(viewModel.uiState.value.hasError)

        viewModel.updateForm(
            MatchingSettingsForm.defaults().copy(similarityThresholdPercent = "70"),
        )

        assertEquals(70, repository.getSettings().similarityThresholdPercent)
    }

    @Test
    fun `invalid input does not overwrite the last applied settings`() {
        val repository = InMemoryMatchingSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        viewModel.updateForm(
            MatchingSettingsForm.defaults().copy(similarityThresholdPercent = "65"),
        )

        viewModel.updateForm(
            MatchingSettingsForm.defaults().copy(similarityThresholdPercent = "invalid"),
        )

        assertEquals(65, repository.getSettings().similarityThresholdPercent)
        assertEquals(65, viewModel.uiState.value.settings.similarityThresholdPercent)
        assertTrue(viewModel.uiState.value.hasError)
    }

    @Test
    fun `language defaults to English and selection is persisted`() {
        val languageRepository = InMemoryLanguageSettingsRepository()
        val viewModel = SettingsViewModel(
            InMemoryMatchingSettingsRepository(),
            languageRepository,
        )

        assertEquals(AppLanguage.ENGLISH, viewModel.uiState.value.language)

        viewModel.selectLanguage(AppLanguage.ROMANIAN)

        assertEquals(AppLanguage.ROMANIAN, languageRepository.getLanguage())
        assertEquals(AppLanguage.ROMANIAN, viewModel.uiState.value.language)
    }

    @Test
    fun `stored language is shown initially`() {
        val viewModel = SettingsViewModel(
            InMemoryMatchingSettingsRepository(),
            InMemoryLanguageSettingsRepository(AppLanguage.ROMANIAN),
        )

        assertEquals(AppLanguage.ROMANIAN, viewModel.uiState.value.language)
    }
}
