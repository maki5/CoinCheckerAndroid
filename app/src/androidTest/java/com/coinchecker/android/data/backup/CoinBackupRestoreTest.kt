package com.coinchecker.android.data.backup

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.InMemoryLanguageSettingsRepository
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.ImageFeatureEntity
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import com.coinchecker.android.data.matching.InMemoryMatchingSettingsRepository
import com.coinchecker.android.data.matching.MatchingSettings
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinBackupRestoreTest {
    private lateinit var context: Context
    private lateinit var database: CoinDatabase
    private lateinit var storage: AndroidCoinImageStorage
    private lateinit var source: File
    private val createdFiles = mutableListOf<File>()
    private lateinit var backupFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TEST_DATABASE)
        database = openDatabase()
        storage = AndroidCoinImageStorage(context)
        source = File(context.cacheDir, "backup-source.jpg")
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
        }
        bitmap.recycle()
        backupFile = File(context.cacheDir, "coin-backup-test.zip")
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(TEST_DATABASE)
        source.delete()
        backupFile.delete()
        createdFiles.forEach { it.delete() }
    }

    @Test
    fun roundTripRestoresCoinsPhotosRelationshipsFeaturesAndSettings() {
        val first = addCoin("First")
        val second = addCoin("Second")
        val firstImage = runBlocking { database.coinDao().findImagesForCoin(first.coin.id).single() }
        val secondImage = runBlocking { database.coinDao().findImagesForCoin(second.coin.id).single() }
        runBlocking {
            database.visualMatchDao().upsertMatchEdge(
                VisualMatchEdgeEntity(
                    sourceImageId = firstImage.id,
                    targetImageId = secondImage.id,
                    score = 0.82f,
                    method = "test",
                    createdAt = 100L,
                ),
            )
            database.visualMatchDao().upsertFeature(
                ImageFeatureEntity(
                    imageId = firstImage.id,
                    algorithmVersion = 1,
                    imageWidth = firstImage.width,
                    imageHeight = firstImage.height,
                    keypointsBlob = byteArrayOf(1, 2, 3),
                    descriptorBytes = byteArrayOf(4, 5),
                    descriptorRows = 1,
                    descriptorCols = 2,
                    perceptualHash = 123L,
                    updatedAt = 101L,
                ),
            )
        }
        val expectedCoins = runBlocking { database.backupDao().findCoins() }
        val expectedImages = runBlocking { database.backupDao().findAllImages() }
        val expectedEdges = runBlocking { database.backupDao().findAllMatchEdges() }
        val expectedFeatures = runBlocking { database.backupDao().findAllFeatures() }
        val expectedBytes = createdFiles.associate { file ->
            file.name to file.readBytes()
        }
        val language = InMemoryLanguageSettingsRepository(AppLanguage.ROMANIAN)
        val matching = InMemoryMatchingSettingsRepository(MatchingSettings(73))
        val manager = CoinBackupManager(context, database, storage, language, matching)
        runBlocking { manager.exportBackup(backupFile.toURI().toString()) }

        database.close()
        context.deleteDatabase(TEST_DATABASE)
        createdFiles.forEach { it.delete() }
        database = openDatabase()
        val restoredLanguage = InMemoryLanguageSettingsRepository()
        val restoredMatching = InMemoryMatchingSettingsRepository()
        val restoredManager = CoinBackupManager(
            context,
            database,
            storage,
            restoredLanguage,
            restoredMatching,
        )
        val inspection = runBlocking { restoredManager.inspectRestore(backupFile.toURI().toString()) }
        assertEquals(0, inspection.existingCoinCount)
        assertEquals(2, inspection.summary.coinCount)
        assertEquals(2, inspection.summary.imageCount)

        runBlocking {
            restoredManager.restoreBackup(backupFile.toURI().toString(), RestoreMode.IF_EMPTY)
        }

        val restoredCoins = runBlocking { database.backupDao().findCoins() }
        val restoredImages = runBlocking { database.backupDao().findAllImages() }
        assertEquals(expectedCoins, restoredCoins)
        assertEquals(
            expectedImages.map { it.copy(fileName = "") },
            restoredImages.map { it.copy(fileName = "") },
        )
        assertEquals(expectedEdges, runBlocking { database.backupDao().findAllMatchEdges() })
        val restoredFeatures = runBlocking { database.backupDao().findAllFeatures() }
        assertEquals(1, restoredFeatures.size)
        assertArrayEquals(
            expectedFeatures.single().keypointsBlob,
            restoredFeatures.single().keypointsBlob,
        )
        assertArrayEquals(
            expectedFeatures.single().descriptorBytes,
            restoredFeatures.single().descriptorBytes,
        )
        expectedImages.forEach { expected ->
            val restored = restoredImages.single { it.id == expected.id }
            val restoredFile = storage.fileFor(restored.fileName)
            assertTrue(restoredFile.isFile)
            assertArrayEquals(expectedBytes.getValue(expected.fileName), restoredFile.readBytes())
            createdFiles += restoredFile
        }
        assertEquals(AppLanguage.ROMANIAN, restoredLanguage.getLanguage())
        assertEquals(73, restoredMatching.getSettings().similarityThresholdPercent)
    }

    @Test
    fun conflictAndCorruptArchiveLeaveCurrentCollectionUntouched() {
        val coin = addCoin("Keep me")
        val originalFile = createdFiles.single()
        val language = InMemoryLanguageSettingsRepository()
        val matching = InMemoryMatchingSettingsRepository()
        val manager = CoinBackupManager(context, database, storage, language, matching)
        runBlocking { manager.exportBackup(backupFile.toURI().toString()) }

        assertThrows(BackupConflictException::class.java) {
            runBlocking {
                manager.restoreBackup(backupFile.toURI().toString(), RestoreMode.IF_EMPTY)
            }
        }
        assertEquals("Keep me", runBlocking { database.backupDao().findCoins().single().title })
        assertTrue(originalFile.isFile)

        backupFile.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertThrows(BackupException::class.java) {
            runBlocking {
                manager.restoreBackup(backupFile.toURI().toString(), RestoreMode.REPLACE)
            }
        }
        assertEquals("Keep me", runBlocking { database.backupDao().findCoins().single().title })
        assertTrue(originalFile.isFile)
        assertEquals(coin.coin.id, runBlocking { database.backupDao().findCoins().single().id })
    }

    @Test
    fun replaceRestoreRemovesExistingRowsAndFiles() {
        addCoin("From backup")
        val manager = CoinBackupManager(
            context,
            database,
            storage,
            InMemoryLanguageSettingsRepository(),
            InMemoryMatchingSettingsRepository(),
        )
        runBlocking { manager.exportBackup(backupFile.toURI().toString()) }
        val inspection = runBlocking { manager.inspectRestore(backupFile.toURI().toString()) }
        addCoin("Existing")
        val existingFile = createdFiles.last()

        runBlocking {
            manager.restoreBackup(
                backupFile.toURI().toString(),
                RestoreMode.REPLACE,
                inspection.archiveChecksum,
            )
        }

        assertEquals(
            listOf("From backup"),
            runBlocking { database.backupDao().findCoins().map { it.title } },
        )
        assertFalse(existingFile.exists())
        val restoredImage = runBlocking { database.backupDao().findAllImages().single() }
        assertTrue(storage.fileFor(restoredImage.fileName).isFile)
        createdFiles += storage.fileFor(restoredImage.fileName)
    }

    @Test
    fun changedArchiveIsRejectedBeforeRestore() {
        addCoin("Keep me")
        val originalFile = createdFiles.single()
        val manager = CoinBackupManager(
            context,
            database,
            storage,
            InMemoryLanguageSettingsRepository(),
            InMemoryMatchingSettingsRepository(),
        )
        runBlocking { manager.exportBackup(backupFile.toURI().toString()) }
        val inspection = runBlocking { manager.inspectRestore(backupFile.toURI().toString()) }
        backupFile.writeBytes(backupFile.readBytes() + byteArrayOf(9))

        assertThrows(BackupFormatException::class.java) {
            runBlocking {
                manager.restoreBackup(
                    backupFile.toURI().toString(),
                    RestoreMode.REPLACE,
                    inspection.archiveChecksum,
                )
            }
        }

        assertEquals("Keep me", runBlocking { database.backupDao().findCoins().single().title })
        assertTrue(originalFile.isFile)
    }

    private fun addCoin(title: String): CoinWithImages {
        val coin = runBlocking {
            RoomCoinRepository(database, storage).addCoin(title, source.toURI().toString())
        }
        createdFiles += storage.fileFor(coin.images.single().fileName)
        return coin
    }

    private fun openDatabase(): CoinDatabase = Room.databaseBuilder(
        context,
        CoinDatabase::class.java,
        TEST_DATABASE,
    ).allowMainThreadQueries().build()

    private companion object {
        const val TEST_DATABASE = "coin-backup-test.db"
    }
}
