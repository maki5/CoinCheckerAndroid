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
    fun collectionOpensDetailAndEditsNotes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("coin_checker_welcome", Context.MODE_PRIVATE)
        val previousWelcomeState = preferences.getBoolean("welcome_completed", false)
        preferences.edit().putBoolean("welcome_completed", true).commit()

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
        val originalNotes = "Collection coin ${System.currentTimeMillis()}"
        val updatedNotes = "Updated collection coin"
        var saved: CoinWithImages? = null
        try {
            saved = runBlocking {
                repository.addCoin(originalNotes, source.toURI().toString())
            }

            composeRule.setContent {
                CoinCheckerTheme {
                    CoinCheckerNavHost()
                }
            }
            composeRule.waitUntilAtLeastOneExists(hasText(originalNotes), 5_000)
            composeRule.onNodeWithText(originalNotes).performClick()
            composeRule.onNodeWithText("Coin details").assertIsDisplayed()
            composeRule.onNodeWithText("Attached photos").assertIsDisplayed()
            composeRule.onNodeWithText(originalNotes).performTextReplacement(updatedNotes)
            composeRule.onNodeWithText("Save notes").performClick()
            composeRule.waitUntilAtLeastOneExists(hasText("Notes saved."), 5_000)

            val savedCoin = requireNotNull(saved)
            assertEquals(
                updatedNotes,
                runBlocking { repository.getCoin(savedCoin.coin.id)?.coin?.notes },
            )
        } finally {
            saved?.let { coin ->
                runBlocking { repository.deleteCoin(coin.coin.id) }
            }
            source.delete()
            preferences.edit().putBoolean("welcome_completed", previousWelcomeState).apply()
        }
    }
}
