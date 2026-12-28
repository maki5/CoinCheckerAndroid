package com.coinchecker.android.ui.add

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraZoomSelectorTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun presetClickReportsSelectedRatio() {
        val selectedRatio = mutableStateOf(1f)
        composeRule.setContent {
            CameraZoomSelector(
                ratios = listOf(1f, 2f, 4f),
                selectedRatio = selectedRatio.value,
                onSelect = { selectedRatio.value = it },
            )
        }

        composeRule.onNodeWithText("1×").assertIsDisplayed()
        composeRule.onNodeWithText("2×").performClick()
        composeRule.runOnIdle {
            assertEquals(2f, selectedRatio.value)
        }
        composeRule.onNodeWithText("2×").assertIsDisplayed()
        composeRule.onNodeWithText("2×").assertIsSelected()
    }

    @Test
    fun emptyRatiosRenderNoZoomControls() {
        composeRule.setContent {
            CameraZoomSelector(
                ratios = emptyList(),
                selectedRatio = 1f,
                onSelect = {},
            )
        }

        composeRule.onNodeWithText("1×").assertDoesNotExist()
        composeRule.onNodeWithText("2×").assertDoesNotExist()
        composeRule.onNodeWithText("4×").assertDoesNotExist()
    }
}
