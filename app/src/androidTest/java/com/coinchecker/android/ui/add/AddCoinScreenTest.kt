package com.coinchecker.android.ui.add

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.matching.CoinMatchCandidate
import com.coinchecker.android.data.matching.CoinMatchingServiceApi
import com.coinchecker.android.data.matching.StoredVisualMatch
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinPhotoDraft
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
    fun candidateReviewShowsIdentityConfidenceAndActions() {
        val viewModel = AddCoinViewModel(FakeRepository(), FakeMatchingService(candidate(score = 0.97f)))
        composeRule.setContent {
            AddCoinScreen(
                onBack = {},
                onSaved = {},
                viewModel = viewModel,
            )
        }
        composeRule.runOnIdle {
            viewModel.selectImage("content://photos/test")
        }

        composeRule.waitUntilAtLeastOneExists(hasText("Possible similar coins"), 5_000)
        composeRule.onNodeWithText("Possible similar coins").assertIsDisplayed()
        composeRule.onNodeWithText("Coin #7").assertIsDisplayed()
        composeRule.onNodeWithText("German 2 EUR").assertIsDisplayed()
        composeRule.onNodeWithText("97% similar").assertIsDisplayed()
        composeRule.onNodeWithText("Attach to this coin").assertIsDisplayed()
        composeRule.onNodeWithText("These aren’t matches").assertIsDisplayed()
    }

    @Test
    fun noMatchOffersAddWithoutSavingAutomatically() {
        val repository = FakeRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())
        composeRule.setContent {
            AddCoinScreen(onBack = {}, viewModel = viewModel)
        }
        composeRule.runOnIdle {
            viewModel.selectImage("content://photos/test")
        }

        composeRule.waitUntilAtLeastOneExists(hasText("No similarities found."), 5_000)
        composeRule.onNodeWithText("No similarities found.").assertIsDisplayed()
        composeRule.onNodeWithText("Add photo").assertIsDisplayed()
        composeRule.runOnIdle {
            org.junit.Assert.assertEquals(0, repository.saveCount)
        }
    }

    @Test
    fun nonExactMatchRequiresConfirmation() {
        val repository = FakeRepository()
        val viewModel = AddCoinViewModel(
            repository,
            FakeMatchingService(candidate(score = 0.70f)),
        )
        var saved = false
        composeRule.setContent {
            AddCoinScreen(
                onBack = {},
                onSaved = { saved = true },
                viewModel = viewModel,
            )
        }
        composeRule.runOnIdle {
            viewModel.selectImage("content://photos/test")
        }
        composeRule.waitUntilAtLeastOneExists(hasText("Attach to this coin"), 5_000)

        composeRule.onNodeWithText("Attach to this coin").performClick()
        composeRule.onNodeWithText("Confirm this match?").assertIsDisplayed()
        composeRule.onNodeWithText("Confirm attach").performClick()

        composeRule.waitUntil(5_000) { saved }
        composeRule.onNodeWithText("Photo saved.").assertDoesNotExist()
        composeRule.onNodeWithText("Back to collection").assertDoesNotExist()
        composeRule.runOnIdle {
            org.junit.Assert.assertEquals(1, repository.attachCount)
            org.junit.Assert.assertTrue(saved)
        }
    }

    private fun candidate(score: Float) = CoinMatchCandidate(
        coin = Coin(id = 7L, notes = "German 2 EUR", createdAt = 1L),
        image = CoinImage(
            id = 70L,
            coinId = 7L,
            fileName = "candidate.jpg",
            width = 1,
            height = 1,
            createdAt = 1L,
        ),
        score = score,
        method = "ORB_RANSAC",
        photoCount = 2,
    )

    private class FakeRepository : CoinRepository {
        var saveCount = 0
        var attachCount = 0

        override suspend fun addCoin(notes: String, imageUri: String): CoinWithImages =
            throw UnsupportedOperationException()

        override suspend fun preparePhoto(imageUri: String) = CoinPhotoDraft(
            fileName = "draft.jpg",
            width = 1,
            height = 1,
            sourceUri = imageUri,
        )

        override suspend fun savePhotoAsCoin(notes: String, draft: CoinPhotoDraft): CoinWithImages {
            saveCount += 1
            return CoinWithImages(Coin(1L, notes, 1L), emptyList())
        }

        override suspend fun attachPhotoToCoin(
            draft: CoinPhotoDraft,
            targetCoinId: Long,
            confirmedMatch: ConfirmedVisualMatch,
        ): CoinWithImages {
            attachCount += 1
            return CoinWithImages(Coin(targetCoinId, "Existing", 1L), emptyList())
        }

        override suspend fun discardPhoto(draft: CoinPhotoDraft) = Unit

        override suspend fun getCoins(): List<CoinWithImages> = emptyList()
        override suspend fun getCoin(coinId: Long): CoinWithImages? = null
        override suspend fun updateCoin(coinId: Long, notes: String): CoinWithImages? = null
        override suspend fun deleteCoin(coinId: Long): Boolean = false
    }

    private class FakeMatchingService(
        private val candidate: CoinMatchCandidate? = null,
    ) : CoinMatchingServiceApi {
        override fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>> =
            CompletableDeferred(emptyList())

        override suspend fun matchPhoto(fileName: String): List<CoinMatchCandidate> =
            listOfNotNull(candidate)

        override fun matchPhotoAsync(fileName: String): Deferred<List<CoinMatchCandidate>> =
            CompletableDeferred(listOfNotNull(candidate))
    }
}
