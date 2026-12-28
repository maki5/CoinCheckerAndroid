package com.coinchecker.android.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.CoinImageIndexer
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinImageMatcher
import com.coinchecker.android.data.matching.CoinMatchingService
import com.coinchecker.android.data.matching.OpenCVInitializer
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.opencv.core.Core
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinMatchingEngineTest {
    @Test
    fun sameDesignVariantMatchesAndDifferentDesignDoesNot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val files = listOf(
            copyAsset(context, GERMANY),
            copyAsset(context, GERMANY_VARIANT),
            copyAsset(context, SPAIN),
        )
        try {
            val matcher = CoinImageMatcher()
            val positive = runBlocking { matcher.matchFiles(files[0], files[1]) }
            val negative = runBlocking { matcher.matchFiles(files[0], files[2]) }

            println("Same-design result: $positive")
            println("Different-design result: $negative")
            assertTrue("Expected the same design to match: $positive", positive.isMatch)
            assertFalse("Expected different designs not to match: $negative", negative.isMatch)
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test
    fun identicalPhotoMatchesItself() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = copyAsset(context, GERMANY)
        try {
            val result = runBlocking { CoinImageMatcher().matchFiles(source, source) }

            assertTrue("Expected an identical photo to match: $result", result.isMatch)
        } finally {
            source.delete()
        }
    }

    @Test
    fun servicePersistsMatchesAndFindsRelatedImagesWithoutRecomparison() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "coin-matching-test.db"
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
        val storedFiles = mutableListOf<File>()
        try {
            val service = CoinMatchingService(database, storage)
            val repository = RoomCoinRepository(
                database = database,
                storage = storage,
                imageIndexer = object : CoinImageIndexer {
                    override fun enqueueImage(imageId: Long) = Unit
                    override suspend fun onImagesDeleted(images: List<CoinImageEntity>) {
                        service.onImagesDeleted(images)
                    }
                },
            )
            val saved = mutableListOf<CoinWithImages>()
            runBlocking {
                sourceFiles.forEachIndexed { index, source ->
                    val coin = repository.addCoin("Coin $index", source.toURI().toString())
                    saved += coin
                    storedFiles += storage.fileFor(coin.images.single().fileName)
                    service.indexAndMatch(coin.images.single().id)
                }

                val first = saved[0].images.single()
                val second = saved[1].images.single()
                val third = saved[2].images.single()
                val secondMatches = service.getStoredMatches(second.id)
                val thirdMatches = service.getStoredMatches(third.id)
                val related = service.getRelatedImages(second.id)

                println("Stored second-image matches: $secondMatches")
                println("Stored third-image matches: $thirdMatches")
                assertTrue(secondMatches.any { it.imageId == first.id })
                assertTrue(related.any { it.id == first.id })
                assertTrue(thirdMatches.none { it.imageId == first.id || it.imageId == second.id })
                val secondGroup = database.visualMatchDao().findImageById(second.id)?.visualGroupId
                println("Expected group ${first.id}, actual group $secondGroup")
                assertTrue("Expected group ${first.id}, actual group $secondGroup", secondGroup == first.id)

                assertTrue(repository.deleteCoin(saved[0].coin.id))
                assertTrue(database.visualMatchDao().findImageById(second.id)?.visualGroupId == null)

                val survivingImage = database.visualMatchDao().findImageById(second.id)!!
                database.visualMatchDao().updateImage(survivingImage.copy(visualGroupId = 999L))
                service.backfillMissingFeatures()
                assertTrue(database.visualMatchDao().findImageById(second.id)?.visualGroupId == null)
            }
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            sourceFiles.forEach { it.delete() }
            storedFiles.forEach { it.delete() }
        }
    }

    @Test
    fun concurrentIndexingDoesNotCreateCircularGroups() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "coin-matching-concurrency-test.db"
        context.deleteDatabase(databaseName)
        val sourceFiles = listOf(
            copyAsset(context, GERMANY),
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
        val storedFiles = mutableListOf<File>()
        try {
            val repository = RoomCoinRepository(database, storage)
            runBlocking {
                val saved = sourceFiles.mapIndexed { index, source ->
                    repository.addCoin("Coin $index", source.toURI().toString()).also { coin ->
                        storedFiles += storage.fileFor(coin.images.single().fileName)
                    }
                }
                val service = CoinMatchingService(database, storage)
                val firstId = saved[0].images.single().id
                val secondId = saved[1].images.single().id
                OpenCVInitializer.ensureInitialized()
                Core.setRNGSeed(12345)
                coroutineScope {
                    listOf(
                        async(Dispatchers.IO) { service.indexAndMatch(firstId) },
                        async(Dispatchers.IO) { service.indexAndMatch(secondId) },
                    ).awaitAll()
                }

                val firstGroup = database.visualMatchDao().findImageById(firstId)?.visualGroupId
                val secondGroup = database.visualMatchDao().findImageById(secondId)?.visualGroupId
                val representatives = database.visualMatchDao().findVisualRepresentatives()
                if (firstGroup == null && secondGroup == null) {
                    assertEquals(2, representatives.size)
                } else {
                    assertTrue(
                        "Invalid group assignment: first=$firstGroup second=$secondGroup",
                        (firstGroup == secondId && secondGroup == null) ||
                            (secondGroup == firstId && firstGroup == null),
                    )
                    assertEquals(1, representatives.size)
                }
            }
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            sourceFiles.forEach { it.delete() }
            storedFiles.forEach { it.delete() }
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
