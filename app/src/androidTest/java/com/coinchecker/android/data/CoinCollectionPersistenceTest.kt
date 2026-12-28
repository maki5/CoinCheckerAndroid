package com.coinchecker.android.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinCollectionPersistenceTest {
    @Test
    fun pagedReadsUpdatesAndDeletionWorkWithRoomAndPrivateImageFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = DATABASE_NAME
        context.deleteDatabase(databaseName)
        val source = File(context.cacheDir, "coin-collection-source.jpg")
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
        }
        bitmap.recycle()

        val storage = AndroidCoinImageStorage(context)
        val storedFiles = mutableListOf<File>()
        var database = openDatabase(context, databaseName)
        try {
            val saved = mutableListOf<CoinWithImages>()
            runBlocking {
                val repository = RoomCoinRepository(database, storage)
                repeat(3) { index ->
                    val coin = repository.addCoin("Coin $index", source.toURI().toString())
                    saved += coin
                    storedFiles += storage.fileFor(coin.images.single().fileName)
                }

                val expectedPage = repository.getCoins().drop(1).take(2).map { it.coin.id }
                assertEquals(
                    expectedPage,
                    repository.getCoinsPage(limit = 2, offset = 1).map { it.coin.id },
                )

                val updated = repository.updateCoin(saved.first().coin.id, "  Updated  ")
                assertEquals("Updated", updated?.coin?.title)
                assertEquals("Coin 1", repository.getCoin(saved[1].coin.id)?.coin?.title)

                val deletedImage = storedFiles.first()
                assertTrue(deletedImage.exists())
                assertTrue(repository.deleteCoin(saved.first().coin.id))
                assertNull(repository.getCoin(saved.first().coin.id))
                assertFalse(deletedImage.exists())
                assertTrue(database.coinDao().findImagesForCoin(saved.first().coin.id).isEmpty())
            }

            database.close()
            database = openDatabase(context, databaseName)
            runBlocking {
                val restored = RoomCoinRepository(database, storage)
                assertNull(restored.getCoin(saved.first().coin.id))
                assertEquals("Coin 1", restored.getCoin(saved[1].coin.id)?.coin?.title)
            }
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            source.delete()
            storedFiles.forEach { it.delete() }
        }
    }

    @Test
    fun titleUniqueIndexRejectsCaseVariants() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, CoinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                database.coinDao().insertCoin(CoinEntity(title = "Coin", createdAt = 1L))
                assertThrows(SQLiteConstraintException::class.java) {
                    runBlocking {
                        database.coinDao().insertCoin(CoinEntity(title = "coin", createdAt = 2L))
                    }
                }
            }
        } finally {
            database.close()
        }
    }

    private fun openDatabase(context: Context, name: String): CoinDatabase =
        Room.databaseBuilder(context, CoinDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(CoinDatabase.MIGRATION_1_2, CoinDatabase.MIGRATION_2_3, CoinDatabase.MIGRATION_3_4)
            .build()

    private companion object {
        const val DATABASE_NAME = "coin-collection-test.db"
    }
}
