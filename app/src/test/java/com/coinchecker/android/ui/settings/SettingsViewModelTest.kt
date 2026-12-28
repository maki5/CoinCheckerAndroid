package com.coinchecker.android.ui.settings

import com.coinchecker.android.data.matching.InMemoryMatchingSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsViewModelTest {
    @Test
    fun `save persists valid settings`() {
        val repository = InMemoryMatchingSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        viewModel.updateForm(
            MatchingSettingsForm.defaults().copy(similarityThresholdPercent = "65"),
        )

        viewModel.save()

        assertEquals(65, repository.getSettings().similarityThresholdPercent)
        assertTrue(viewModel.uiState.value.isSaved)
        assertFalse(viewModel.uiState.value.hasError)
    }

    @Test
    fun `invalid input does not overwrite saved settings`() {
        val repository = InMemoryMatchingSettingsRepository()
        val viewModel = SettingsViewModel(repository)
        viewModel.updateForm(
            MatchingSettingsForm.defaults().copy(similarityThresholdPercent = "invalid"),
        )

        viewModel.save()

        assertEquals(40, repository.getSettings().similarityThresholdPercent)
        assertTrue(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isSaved)
    }
}
