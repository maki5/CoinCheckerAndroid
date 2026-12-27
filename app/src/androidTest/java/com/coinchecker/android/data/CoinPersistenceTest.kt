package com.coinchecker.android.data

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinIdentity
import com.coinchecker.android.domain.CoinSide
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinPersistenceTest {
    @Test
    fun coinImageAndMetadataSurviveDatabaseReopen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "coin-persistence-test.db"
        context.deleteDatabase(databaseName)
        val source = File(context.cacheDir, "coin-test-source.jpg")
        val bitmap = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        FileOutputStream(source).use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
        }
        bitmap.recycle()

        var database = openDatabase(context, databaseName)
        val storage = AndroidCoinImageStorage(context)
        var savedImageFile: File? = null
        try {
            val saved = runBlocking {
                RoomCoinRepository(database, storage).addCoin(
                    identity = CoinIdentity.create("2", "EUR", "Germany"),
                    side = CoinSide.FRONT,
                    imageUri = source.toURI().toString(),
                )
            }
            savedImageFile = storage.fileFor(saved.images.single().fileName)
            database.close()

            database = openDatabase(context, databaseName)
            val restored = runBlocking {
                RoomCoinRepository(database, storage).getCoin(saved.coin.id)
            }

            assertEquals(saved.coin.identity, restored?.coin?.identity)
            assertEquals(saved.images.single().fileName, restored?.images?.single()?.fileName)
            assertTrue(savedImageFile.exists())
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            source.delete()
            savedImageFile?.delete()
        }
    }

    private fun openDatabase(context: Context, name: String): CoinDatabase =
        Room.databaseBuilder(context, CoinDatabase::class.java, name)
            .allowMainThreadQueries()
            .addMigrations(CoinDatabase.MIGRATION_1_2)
            .build()
}
