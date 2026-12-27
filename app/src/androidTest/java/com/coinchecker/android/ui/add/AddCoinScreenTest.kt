package com.coinchecker.android.ui.add

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.matching.CoinMatchingServiceApi
import com.coinchecker.android.data.matching.StoredVisualMatch
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinWithImages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AddCoinScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun comparisonResultsAndReturnActionAreDisplayed() {
        val candidate = StoredVisualMatch(
            imageId = 7L,
            fileName = "candidate.jpg",
            score = 0.97f,
            method = "ORB_RANSAC",
            visualGroupId = 1L,
        )
        val viewModel = AddCoinViewModel(FakeRepository(), FakeMatchingService(candidate))
        composeRule.setContent {
            AddCoinScreen(
                onBack = {},
                onSaved = {},
                viewModel = viewModel,
            )
        }
        composeRule.runOnIdle {
            viewModel.selectImage("content://photos/test")
            viewModel.saveCoin()
        }

        composeRule.waitUntilAtLeastOneExists(hasText("Possible similar coin photos"), 5_000)
        composeRule.onNodeWithText("Possible similar coin photos").assertIsDisplayed()
        composeRule.onNodeWithText("Photo #7 — 97% similar").assertIsDisplayed()
        composeRule.onNodeWithText("Back to collection").assertIsDisplayed()
    }

    private class FakeRepository : CoinRepository {
        override suspend fun addCoin(notes: String, imageUri: String): CoinWithImages = CoinWithImages(
            coin = Coin(id = 1L, notes = notes, createdAt = 1L),
            images = listOf(
                CoinImage(
                    id = 1L,
                    coinId = 1L,
                    fileName = "image.jpg",
                    width = 1,
                    height = 1,
                    createdAt = 1L,
                ),
            ),
        )

        override suspend fun getCoins(): List<CoinWithImages> = emptyList()
        override suspend fun getCoin(coinId: Long): CoinWithImages? = null
        override suspend fun updateCoin(coinId: Long, notes: String): CoinWithImages? = null
        override suspend fun deleteCoin(coinId: Long): Boolean = false
    }

    private class FakeMatchingService(candidate: StoredVisualMatch) : CoinMatchingServiceApi {
        private val result = CompletableDeferred<List<StoredVisualMatch>>(
            listOf(candidate),
        )

        override fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>> = result
    }
}
