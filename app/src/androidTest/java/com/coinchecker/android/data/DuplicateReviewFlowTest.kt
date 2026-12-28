package com.coinchecker.android.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinMatchingService
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.domain.CoinPhotoDraft
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DuplicateReviewFlowTest {
    @Test
    fun preSaveReviewAttachAndDiscardPreserveCollectionInvariants() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "coin-duplicate-review-test.db"
        context.deleteDatabase(databaseName)
        val sourceFiles = listOf(
            copyAsset(context, GERMANY),
            copyAsset(context, GERMANY_VARIANT),
            copyAsset(context, SPAIN),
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
        val service = CoinMatchingService(database, storage)
        var existingCoinId: Long? = null
        var germanDraft: CoinPhotoDraft? = null
        var spainDraft: CoinPhotoDraft? = null
        try {
            val existing = runBlocking {
                repository.addCoin("German 2 EUR", sourceFiles[0].toURI().toString())
            }
            existingCoinId = existing.coin.id
            runBlocking { service.indexAndMatch(existing.images.single().id) }

            val draft = runBlocking {
                repository.preparePhoto(sourceFiles[1].toURI().toString())
            }
            germanDraft = draft
            val candidates = runBlocking { service.matchPhoto(draft.fileName) }
            val candidate = requireNotNull(candidates.firstOrNull { it.coin.id == existing.coin.id })

            assertEquals(1, runBlocking { repository.getCoins().size })
            assertEquals(1, runBlocking { repository.getCoin(existing.coin.id)?.images?.size })

            val attached = runBlocking {
                repository.attachPhotoToCoin(
                    draft = draft,
                    targetCoinId = existing.coin.id,
                    confirmedMatch = ConfirmedVisualMatch(
                        targetImageId = candidate.image.id,
                        score = candidate.score,
                        method = candidate.method,
                    ),
                )
            }
            assertNotNull(attached)
            assertEquals(1, runBlocking { repository.getCoins().size })
            assertEquals(2, runBlocking { repository.getCoin(existing.coin.id)?.images?.size })
            val attachedImage = requireNotNull(attached?.images?.first { it.fileName == draft.fileName })
            assertEquals(existing.images.single().id, attachedImage.visualGroupId)
            assertTrue(
                runBlocking {
                    database.visualMatchDao().findMatchEdges(attachedImage.id)
                        .any { it.targetImageId == candidate.image.id }
                },
            )

            val differentDraft = runBlocking {
                repository.preparePhoto(sourceFiles[2].toURI().toString())
            }
            spainDraft = differentDraft
            val spainMatches = runBlocking { service.matchPhoto(differentDraft.fileName) }
            assertTrue(spainMatches.none { it.coin.id == existing.coin.id })
            runBlocking { repository.discardPhoto(differentDraft) }
            assertEquals(1, runBlocking { repository.getCoins().size })
            assertEquals(2, runBlocking { repository.getCoin(existing.coin.id)?.images?.size })
        } finally {
            existingCoinId?.let { coinId ->
                runBlocking { repository.deleteCoin(coinId) }
            }
            listOf(germanDraft, spainDraft).forEach { draft ->
                draft?.let { value ->
                    runBlocking {
                        runCatching { storage.delete(value.fileName) }
                    }
                }
            }
            database.close()
            context.deleteDatabase(databaseName)
            sourceFiles.forEach { it.delete() }
        }
    }

    private fun copyAsset(context: Context, name: String): File {
        val destination = File(context.cacheDir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open("coin_samples/$name").use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }
        return destination
    }

    private companion object {
        const val GERMANY = "germany-2-euro.jpg"
        const val GERMANY_VARIANT = "germany-2-euro-variant.jpg"
        const val SPAIN = "spain-2-euro.jpg"
    }
}
