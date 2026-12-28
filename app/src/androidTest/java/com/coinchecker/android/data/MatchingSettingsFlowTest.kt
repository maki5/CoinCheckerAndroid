package com.coinchecker.android.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinImageMatcher
import com.coinchecker.android.data.matching.CoinMatchingService
import com.coinchecker.android.data.matching.InMemoryMatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettings
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MatchingSettingsFlowTest {
    @Test
    fun settingsChangeReviewAndPreSaveCandidatesWithoutChangingCollection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "coin-matching-settings-test.db"
        context.deleteDatabase(databaseName)
        val sourceFiles = listOf(
            copyAsset(context, GERMANY),
            copyAsset(context, GERMANY_VARIANT),
            copyAsset(context, GERMANY_VARIANT),
        )
        val database = Room.databaseBuilder(context, CoinDatabase::class.java, databaseName)
            .addMigrations(
                CoinDatabase.MIGRATION_1_2,
                CoinDatabase.MIGRATION_2_3,
                CoinDatabase.MIGRATION_3_4,
            )
            .build()
        val storage = AndroidCoinImageStorage(context)
        val repository = RoomCoinRepository(database, storage)
        val settingsRepository = InMemoryMatchingSettingsRepository()
        val service = CoinMatchingService(
            database = database,
            storage = storage,
            matcher = CoinImageMatcher(settingsRepository = settingsRepository),
            settingsRepository = settingsRepository,
        )
        val coinIds = mutableListOf<Long>()
        try {
            runBlocking {
                val coin = repository.addCoin("Coin 0", sourceFiles[0].toURI().toString())
                coinIds += coin.coin.id
            }
            val pendingDraft = runBlocking {
                repository.preparePhoto(sourceFiles[1].toURI().toString())
            }
            try {
                val initialPreSave = runBlocking { service.matchPhoto(pendingDraft.fileName) }
                assertTrue(
                    "Expected an initial pre-save candidate: $initialPreSave",
                    initialPreSave.isNotEmpty(),
                )

                settingsRepository.updateSettings(
                    MatchingSettings.Default.copy(similarityThresholdPercent = 100),
                )
                val strictPreSave = runBlocking { service.matchPhoto(pendingDraft.fileName) }
                assertTrue(
                    "Expected the strict threshold to remove pre-save candidates: $strictPreSave",
                    strictPreSave.isEmpty(),
                )
            } finally {
                runBlocking { repository.discardPhoto(pendingDraft) }
            }

            settingsRepository.updateSettings(MatchingSettings.Default)
            runBlocking {
                val coin = repository.addCoin("Coin 1", sourceFiles[2].toURI().toString())
                coinIds += coin.coin.id
            }
            val initialReview = runBlocking { service.getDuplicateCandidates() }
            assertTrue("Expected an initial review candidate: $initialReview", initialReview.isNotEmpty())
            val repeatedReview = runBlocking { service.getDuplicateCandidates() }
            assertEquals(initialReview, repeatedReview)
            val collectionBeforeReview = runBlocking { repository.getCoins().map { it.coin.id } }

            settingsRepository.updateSettings(
                MatchingSettings.Default.copy(similarityThresholdPercent = 100),
            )
            val strictReview = runBlocking { service.getDuplicateCandidates() }

            assertTrue(
                "Expected the strict threshold to remove review candidates: $strictReview",
                strictReview.isEmpty(),
            )
            assertEquals(
                collectionBeforeReview,
                runBlocking { repository.getCoins().map { it.coin.id } },
            )
        } finally {
            coinIds.forEach { coinId -> runBlocking { runCatching { repository.deleteCoin(coinId) } } }
            database.close()
            context.deleteDatabase(databaseName)
            sourceFiles.forEach { it.delete() }
        }
    }

    private fun copyAsset(context: Context, name: String): File {
        val destination = File(context.cacheDir, "settings-$name")
        InstrumentationRegistry.getInstrumentation().context.assets.open("coin_samples/$name").use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }
        return destination
    }

    private companion object {
        const val GERMANY = "germany-2-euro.jpg"
        const val GERMANY_VARIANT = "germany-2-euro-variant.jpg"
    }
}
