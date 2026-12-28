package com.coinchecker.android.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinMatchingService
import com.coinchecker.android.data.matching.ImageFeatureMapper
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinMatchingRecoveryTest {
    @Test
    fun backfillRebuildsCorruptAndOldFeatures() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "coin-matching-recovery-test.db"
        context.deleteDatabase(databaseName)
        val source = copyAsset(context, "germany-2-euro.jpg")
        val database = Room.databaseBuilder(context, CoinDatabase::class.java, databaseName).build()
        val storage = AndroidCoinImageStorage(context)
        var storedFile: File? = null
        try {
            val saved = runBlocking {
                RoomCoinRepository(database, storage).addCoin("Coin", source.toURI().toString())
            }
            val imageId = saved.images.single().id
            storedFile = storage.fileFor(saved.images.single().fileName)
            val service = CoinMatchingService(database, storage)
            runBlocking { service.indexAndMatch(imageId) }
            val dao = database.visualMatchDao()
            val cached = runBlocking { dao.findFeature(imageId) }!!
            val corrupt = cached.copy(keypointsBlob = byteArrayOf(1, 2, 3))
            runBlocking { dao.upsertFeature(corrupt) }

            runBlocking { service.backfillMissingFeatures() }

            val rebuilt = runBlocking { dao.findFeature(imageId) }!!
            assertEquals(ImageFeatureMapper.ALGORITHM_VERSION, rebuilt.algorithmVersion)
            assertFalse(rebuilt.keypointsBlob.contentEquals(corrupt.keypointsBlob))
            assertTrue(ImageFeatureMapper.toFeatures(rebuilt).keypointCount > 0)

            val oldVersion = rebuilt.copy(algorithmVersion = ImageFeatureMapper.ALGORITHM_VERSION - 1)
            runBlocking { dao.upsertFeature(oldVersion) }
            runBlocking { service.backfillMissingFeatures() }

            val rebuiltOldVersion = runBlocking { dao.findFeature(imageId) }!!
            assertEquals(ImageFeatureMapper.ALGORITHM_VERSION, rebuiltOldVersion.algorithmVersion)
            assertTrue(ImageFeatureMapper.toFeatures(rebuiltOldVersion).keypointCount > 0)
        } finally {
            storedFile?.delete()
            database.close()
            context.deleteDatabase(databaseName)
            source.delete()
        }
    }

    private fun copyAsset(context: Context, name: String): File {
        val destination = File(context.cacheDir, name)
        InstrumentationRegistry.getInstrumentation().context.assets.open("coin_samples/$name").use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }
        return destination
    }
}
