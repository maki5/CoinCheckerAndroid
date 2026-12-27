package com.coinchecker.android.data

import com.coinchecker.android.data.local.CoinDao
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.CoinTransactionRunner
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorageException
import com.coinchecker.android.data.storage.StoredCoinImage
import com.coinchecker.android.domain.CoinIdentity
import com.coinchecker.android.domain.CoinSide
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCoinRepositoryTest {
    @Test
    fun `saved coin and image can be read by a new repository instance`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)

        val saved = repository.addCoin(
            identity = CoinIdentity.create("2", "EUR", "Germany"),
            side = CoinSide.FRONT,
            imageUri = "content://photos/first",
        )
        val afterRestart = repository(dao, storage).getCoin(saved.coin.id)

        assertEquals(1, dao.coins.size)
        assertEquals(saved.coin.identity, afterRestart?.coin?.identity)
        assertEquals(saved.images.single().fileName, afterRestart?.images?.single()?.fileName)
        assertEquals(CoinSide.FRONT, afterRestart?.images?.single()?.side)
        assertEquals("content://photos/first", storage.temporaryUri)
    }

    @Test
    fun `another side is attached to the same coin identity`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val identity = CoinIdentity.create("2", "EUR", "Germany")

        val first = repository.addCoin(identity, CoinSide.FRONT, "content://photos/front")
        val second = repository.addCoin(identity.copy(notes = "national side"), CoinSide.BACK, "content://photos/back")

        assertEquals(first.coin.id, second.coin.id)
        assertEquals(1, dao.coins.size)
        assertEquals(
            setOf(CoinSide.FRONT, CoinSide.BACK),
            second.images.map { it.side }.toSet(),
        )
    }

    @Test
    fun `failed metadata write removes the newly stored image`() = runBlocking {
        val dao = FakeCoinDao().apply { failOnImageInsert = true }
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)

        assertThrows(CoinRepositoryException::class.java) {
            runBlocking {
                repository.addCoin(
                    CoinIdentity.create("2", "EUR", "Germany"),
                    CoinSide.FRONT,
                    "content://photos/broken",
                )
            }
        }
        assertEquals(1, storage.deletedFiles.size)
    }

    @Test
    fun `invalid image does not create a coin record`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage().apply { failOnSave = true }
        val repository = repository(dao, storage)

        assertThrows(CoinImageStorageException::class.java) {
            runBlocking {
                repository.addCoin(
                    CoinIdentity.create("2", "EUR", "Germany"),
                    CoinSide.FRONT,
                    "content://photos/invalid",
                )
            }
        }
        assertTrue(dao.coins.isEmpty())
    }

    private fun repository(dao: CoinDao, storage: CoinImageStorage) = RoomCoinRepository(
        dao = dao,
        storage = storage,
        transactionRunner = DirectTransactionRunner(),
        clock = { 1_000L },
    )

    private class DirectTransactionRunner : CoinTransactionRunner {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    }

    private class FakeCoinDao : CoinDao {
        val coins = mutableMapOf<Long, CoinEntity>()
        val images = mutableMapOf<Long, CoinImageEntity>()
        var failOnImageInsert = false
        private var nextCoinId = 1L
        private var nextImageId = 1L

        override suspend fun insertCoin(coin: CoinEntity): Long {
            val id = nextCoinId++
            coins[id] = coin.copy(id = id)
            return id
        }

        override suspend fun insertCoinImage(image: CoinImageEntity): Long {
            if (failOnImageInsert) throw CoinRepositoryException("insert failed")
            val id = nextImageId++
            images[id] = image.copy(id = id)
            return id
        }

        override suspend fun findCoinByIdentityKey(identityKey: String): CoinEntity? =
            coins.values.firstOrNull { it.identityKey == identityKey }

        override suspend fun findCoinById(coinId: Long): CoinEntity? = coins[coinId]

        override suspend fun findCoins(): List<CoinEntity> = coins.values.toList()

        override suspend fun findImagesForCoin(coinId: Long): List<CoinImageEntity> =
            images.values.filter { it.coinId == coinId }
    }

    private class FakeCoinImageStorage : CoinImageStorage {
        val deletedFiles = mutableListOf<String>()
        var temporaryUri: String? = null
        var failOnSave = false
        private var nextImageId = 1

        override suspend fun save(imageUri: String): StoredCoinImage {
            if (failOnSave) throw CoinImageStorageException("invalid image")
            return StoredCoinImage("image_${nextImageId++}.jpg", 640, 480)
        }

        override suspend fun delete(fileName: String) {
            deletedFiles += fileName
        }

        override suspend fun deleteTemporary(imageUri: String) {
            temporaryUri = imageUri
        }

        override fun fileFor(fileName: String): File = File(fileName)
    }
}
