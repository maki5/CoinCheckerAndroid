package com.coinchecker.android.ui.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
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
}
