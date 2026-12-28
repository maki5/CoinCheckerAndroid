package com.coinchecker.android.ui.detail

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.ui.theme.CoinCheckerTheme
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CoinDetailPhotoDeletionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun photoDeletionRequiresConfirmationAndPreservesCoinOnCancel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = AndroidCoinImageStorage(context)
        val repository = RoomCoinRepository(database, storage)
        val source = File(context.cacheDir, "coin-detail-photo-delete-source.jpg")
        val storedFiles = mutableListOf<File>()
        var coinId: Long? = null
        var deletedByNavigation = false
        writeBitmap(source)

        try {
            val saved = runBlocking {
                val first = repository.addCoin("Grouped coin", source.toURI().toString())
                coinId = first.coin.id
                storedFiles += storage.fileFor(first.images.single().fileName)
                val draft = repository.preparePhoto(source.toURI().toString())
                storedFiles += storage.fileFor(draft.fileName)
                requireNotNull(
                    repository.attachPhotoToCoin(
                        draft = draft,
                        targetCoinId = first.coin.id,
                        confirmedMatch = ConfirmedVisualMatch(
                            targetImageId = first.images.single().id,
                            score = 1f,
                            method = "TEST",
                        ),
                    ),
                )
            }
            val selectedCoinId = requireNotNull(coinId)
            val deletedImage = saved.images.first()
            val remainingImage = saved.images.last()
            val viewModel = CoinDetailViewModel(selectedCoinId, repository)

            composeRule.setContent {
                CoinCheckerTheme {
                    CoinDetailScreen(
                        coinId = selectedCoinId,
                        viewModel = viewModel,
                        onBack = {},
                        onDeleted = { deletedByNavigation = true },
                    )
                }
            }
            composeRule.waitUntilAtLeastOneExists(hasText("Attached photos"), 5_000)

            composeRule.onAllNodesWithText("Delete photo")[0].performClick()
            composeRule.onNodeWithText("Cancel").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.onNodeWithText("Cancel").assertDoesNotExist()
            assertEquals(2, runBlocking { repository.getCoin(selectedCoinId)?.images?.size })

            composeRule.onAllNodesWithText("Delete photo")[0].performClick()
            composeRule.onAllNodesWithText("Delete")[1].performClick()
            composeRule.waitUntil(5_000) {
                runBlocking { repository.getCoin(selectedCoinId)?.images?.size == 1 }
            }

            assertEquals(1, runBlocking { repository.getCoin(selectedCoinId)?.images?.size })
            assertEquals(
                selectedCoinId,
                runBlocking { repository.getCoin(selectedCoinId)?.coin?.id },
            )
            val deletedDescription = "Attached coin photo ${deletedImage.id}"
            val remainingDescription = "Attached coin photo ${remainingImage.id}"
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithContentDescription(deletedDescription)
                    .fetchSemanticsNodes().isEmpty() &&
                    composeRule.onAllNodesWithContentDescription(remainingDescription)
                        .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription(deletedDescription).assertDoesNotExist()
            composeRule.onNodeWithContentDescription(remainingDescription).assertIsDisplayed()
            assertFalse(deletedByNavigation)
        } finally {
            coinId?.let { id -> runBlocking { repository.deleteCoin(id) } }
            storedFiles.forEach { it.delete() }
            source.delete()
            database.close()
        }
    }

    private fun writeBitmap(file: File) {
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
        }
        bitmap.recycle()
    }
}
