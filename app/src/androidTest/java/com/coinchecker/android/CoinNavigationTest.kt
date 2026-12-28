package com.coinchecker.android

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import com.coinchecker.android.ui.navigation.CoinCheckerNavHost
import com.coinchecker.android.ui.theme.CoinCheckerTheme
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CoinNavigationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun collectionOpensDetailAndEditsTitle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "coin-navigation-source.jpg")
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
        }
        bitmap.recycle()

        val repository = RoomCoinRepository(
            database = CoinDatabase.getInstance(context),
            storage = AndroidCoinImageStorage(context),
        )
        val originalTitle = "Collection coin ${System.currentTimeMillis()}"
        val updatedTitle = "Updated collection coin"
        var saved: CoinWithImages? = null
        try {
            saved = runBlocking {
                repository.addCoin(originalTitle, source.toURI().toString())
            }

            composeRule.setContent {
                CoinCheckerTheme {
                    CoinCheckerNavHost()
                }
            }
            composeRule.waitUntilAtLeastOneExists(hasText(originalTitle), 5_000)
            composeRule.onNodeWithText("Collection").assertIsDisplayed()
            composeRule.onNodeWithText(originalTitle).performClick()
            composeRule.onNodeWithText("Coin details").assertIsDisplayed()
            composeRule.waitUntilAtLeastOneExists(hasText("Attached photos"), 5_000)
            composeRule.onNodeWithText("Attached photos").assertIsDisplayed()
            composeRule.onNodeWithText(originalTitle).performTextReplacement(updatedTitle)
            composeRule.onNodeWithText("Save title").performClick()
            composeRule.waitUntilAtLeastOneExists(hasText("Collection"), 5_000)
            composeRule.onNodeWithText("Collection").assertIsDisplayed()
            composeRule.onNodeWithText(updatedTitle).assertIsDisplayed()

            val savedCoin = requireNotNull(saved)
            assertEquals(
                updatedTitle,
                runBlocking { repository.getCoin(savedCoin.coin.id)?.coin?.title },
            )
        } finally {
            saved?.let { coin ->
                runBlocking { repository.deleteCoin(coin.coin.id) }
            }
            source.delete()
        }
    }
}
