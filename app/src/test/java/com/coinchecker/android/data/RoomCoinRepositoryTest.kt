package com.coinchecker.android.data

import com.coinchecker.android.data.local.CoinDao
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.CoinImageIndexer
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.CoinTransactionRunner
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorageException
import com.coinchecker.android.data.storage.StoredCoinImage
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCoinRepositoryTest {
    @Test
    fun `saved notes and image can be read by a new repository instance`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)

        val saved = repository.addCoin(
            notes = "  Weekend coin  ",
            imageUri = "content://photos/first",
        )
        val afterRestart = repository(dao, storage).getCoin(saved.coin.id)

        assertEquals(1, dao.coins.size)
        assertEquals("Weekend coin", saved.coin.notes)
        assertEquals(saved.coin.notes, afterRestart?.coin?.notes)
        assertEquals(saved.images.single().fileName, afterRestart?.images?.single()?.fileName)
        assertEquals("content://photos/first", storage.temporaryUri)
    }

    @Test
    fun `notes are optional`() = runBlocking {
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage())

        val saved = repository.addCoin(notes = " ", imageUri = "content://photos/no-notes")

        assertEquals("", saved.coin.notes)
    }

    @Test
    fun `failed metadata write removes the newly stored image`() = runBlocking {
        val dao = FakeCoinDao().apply { failOnImageInsert = true }
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)

        assertThrows(CoinRepositoryException::class.java) {
            runBlocking {
                repository.addCoin("Notes", "content://photos/broken")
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
                repository.addCoin("Notes", "content://photos/invalid")
            }
        }
        assertTrue(dao.coins.isEmpty())
    }

    @Test
    fun `coin pages use the requested limit and offset`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())
        repeat(3) { index ->
            repository.addCoin("Coin $index", "content://photos/$index")
        }

        val page = repository.getCoinsPage(limit = 2, offset = 1)

        assertEquals(listOf(2L, 1L), page.map { it.coin.id })
    }

    @Test
    fun `editing notes preserves images and unrelated coins`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")

        val updated = repository.updateCoin(first.coin.id, "  Updated notes  ")

        assertEquals("Updated notes", updated?.coin?.notes)
        assertEquals(first.images, updated?.images)
        assertEquals("Second", repository.getCoin(second.coin.id)?.coin?.notes)
    }

    @Test
    fun `deleting a coin removes only its metadata and image files`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")

        assertTrue(repository.deleteCoin(first.coin.id))

        assertNull(repository.getCoin(first.coin.id))
        assertEquals("Second", repository.getCoin(second.coin.id)?.coin?.notes)
        assertEquals(listOf(first.images.single().fileName), storage.deletedFiles)
        assertFalse(repository.deleteCoin(first.coin.id))
    }

    @Test
    fun `image cleanup failure does not undo a committed deletion`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage().apply { failOnDelete = true }
        val repository = repository(dao, storage)
        val saved = repository.addCoin("First", "content://photos/first")

        assertTrue(repository.deleteCoin(saved.coin.id))
        assertNull(repository.getCoin(saved.coin.id))
    }

    @Test
    fun `saved and deleted images notify the visual indexer`() = runBlocking {
        val indexer = FakeCoinImageIndexer()
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage(), indexer)
        val saved = repository.addCoin("First", "content://photos/first")

        assertEquals(listOf(saved.images.single().id), indexer.enqueuedImageIds)
        assertTrue(repository.deleteCoin(saved.coin.id))
        assertEquals(listOf(saved.images.single().id), indexer.deletedImageIds)
    }

    @Test
    fun `indexer failure does not undo a committed deletion`() = runBlocking {
        val indexer = FakeCoinImageIndexer().apply { failOnDelete = true }
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage(), indexer)
        val saved = repository.addCoin("First", "content://photos/first")

        assertTrue(repository.deleteCoin(saved.coin.id))
        assertNull(repository.getCoin(saved.coin.id))
    }

    private fun repository(
        dao: CoinDao,
        storage: CoinImageStorage,
        imageIndexer: CoinImageIndexer? = null,
    ) = RoomCoinRepository(
        dao = dao,
        storage = storage,
        transactionRunner = DirectTransactionRunner(),
        clock = { 1_000L },
        imageIndexer = imageIndexer,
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

        override suspend fun updateCoin(coin: CoinEntity): Int {
            if (!coins.containsKey(coin.id)) return 0
            coins[coin.id] = coin
            return 1
        }

        override suspend fun deleteCoin(coinId: Long): Int {
            if (coins.remove(coinId) == null) return 0
            images.keys.toList().forEach { imageId ->
                if (images[imageId]?.coinId == coinId) images.remove(imageId)
            }
            return 1
        }

        override suspend fun findCoinById(coinId: Long): CoinEntity? = coins[coinId]

        override suspend fun findCoins(): List<CoinEntity> = coins.values.sortedWith(
            compareByDescending<CoinEntity> { it.createdAt }.thenByDescending { it.id },
        )

        override suspend fun findCoinsPage(limit: Int, offset: Int): List<CoinEntity> =
            findCoins().drop(offset).take(limit)

        override suspend fun findImagesForCoin(coinId: Long): List<CoinImageEntity> =
            images.values.filter { it.coinId == coinId }
                .sortedWith(compareBy<CoinImageEntity> { it.createdAt }.thenBy { it.id })
    }

    private class FakeCoinImageIndexer : CoinImageIndexer {
        val enqueuedImageIds = mutableListOf<Long>()
        val deletedImageIds = mutableListOf<Long>()
        var failOnDelete = false

        override fun enqueueImage(imageId: Long) {
            enqueuedImageIds += imageId
        }

        override suspend fun onImagesDeleted(images: List<CoinImageEntity>) {
            if (failOnDelete) throw IllegalStateException("indexer failed")
            deletedImageIds += images.map { it.id }
        }
    }

    private class FakeCoinImageStorage : CoinImageStorage {
        val deletedFiles = mutableListOf<String>()
        var temporaryUri: String? = null
        var failOnSave = false
        var failOnDelete = false
        private var nextImageId = 1

        override suspend fun save(imageUri: String): StoredCoinImage {
            if (failOnSave) throw CoinImageStorageException("invalid image")
            return StoredCoinImage("image_${nextImageId++}.jpg", 640, 480)
        }

        override suspend fun delete(fileName: String) {
            if (failOnDelete) throw CoinImageStorageException("delete failed")
            deletedFiles += fileName
        }

        override suspend fun deleteTemporary(imageUri: String) {
            temporaryUri = imageUri
        }

        override fun fileFor(fileName: String): File = File(fileName)
    }
}
