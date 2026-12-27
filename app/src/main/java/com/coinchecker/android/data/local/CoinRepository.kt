package com.coinchecker.android.data.local

import androidx.room.withTransaction
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import kotlinx.coroutines.CancellationException

interface CoinRepository {
    suspend fun addCoin(
        notes: String,
        imageUri: String,
    ): CoinWithImages

    suspend fun getCoins(): List<CoinWithImages>

    suspend fun getCoinsPage(limit: Int, offset: Int): List<CoinWithImages> {
        require(limit > 0) { "Page size must be positive" }
        require(offset >= 0) { "Page offset cannot be negative" }
        return getCoins().drop(offset).take(limit)
    }

    suspend fun getCoin(coinId: Long): CoinWithImages?

    suspend fun updateCoin(coinId: Long, notes: String): CoinWithImages?

    suspend fun deleteCoin(coinId: Long): Boolean
}

class CoinRepositoryException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

interface CoinTransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

class RoomCoinTransactionRunner(
    private val database: CoinDatabase,
) : CoinTransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = database.withTransaction(block)
}

class RoomCoinRepository(
    private val dao: CoinDao,
    private val storage: CoinImageStorage,
    private val transactionRunner: CoinTransactionRunner,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val imageIndexer: CoinImageIndexer? = null,
) : CoinRepository {
    constructor(
        database: CoinDatabase,
        storage: CoinImageStorage,
        imageIndexer: CoinImageIndexer? = null,
    ) : this(
        dao = database.coinDao(),
        storage = storage,
        transactionRunner = RoomCoinTransactionRunner(database),
        imageIndexer = imageIndexer,
    )

    override suspend fun addCoin(
        notes: String,
        imageUri: String,
    ): CoinWithImages {
        val validatedNotes = notes.trim()
        val storedImage = storage.save(imageUri)
        var transactionCompleted = false
        var savedImageId: Long? = null

        try {
            val result = transactionRunner.run {
                val coinId = dao.insertCoin(
                    CoinEntity(
                        notes = validatedNotes,
                        createdAt = clock(),
                    ),
                )
                savedImageId = dao.insertCoinImage(
                    CoinImageEntity(
                        coinId = coinId,
                        fileName = storedImage.fileName,
                        width = storedImage.width,
                        height = storedImage.height,
                        createdAt = clock(),
                    ),
                )
                toCoinWithImages(coinId)
                    ?: throw CoinRepositoryException("Saved coin could not be read")
            }
            transactionCompleted = true
            savedImageId?.let { imageId ->
                try {
                    imageIndexer?.enqueueImage(imageId)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    // A committed coin must remain saved when visual indexing cannot start.
                }
            }
            deleteTemporaryImage(imageUri)
            return result
        } catch (exception: CancellationException) {
            if (!transactionCompleted) deleteStoredImage(storedImage.fileName)
            throw exception
        } catch (exception: Exception) {
            if (!transactionCompleted) deleteStoredImage(storedImage.fileName)
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not save coin and image metadata", exception)
        }
    }

    override suspend fun getCoins(): List<CoinWithImages> = try {
        dao.findCoins().mapNotNull { coin -> toCoinWithImages(coin.id) }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw CoinRepositoryException("Could not read saved coins", exception)
    }

    override suspend fun getCoinsPage(limit: Int, offset: Int): List<CoinWithImages> {
        require(limit > 0) { "Page size must be positive" }
        require(offset >= 0) { "Page offset cannot be negative" }
        return try {
            dao.findCoinsPage(limit, offset).mapNotNull { coin -> toCoinWithImages(coin.id) }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw CoinRepositoryException("Could not read saved coins", exception)
        }
    }

    override suspend fun getCoin(coinId: Long): CoinWithImages? = try {
        toCoinWithImages(coinId)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw CoinRepositoryException("Could not read saved coin", exception)
    }

    override suspend fun updateCoin(coinId: Long, notes: String): CoinWithImages? {
        val validatedNotes = notes.trim()
        return try {
            transactionRunner.run {
                val coin = dao.findCoinById(coinId) ?: return@run null
                dao.updateCoin(coin.copy(notes = validatedNotes))
                toCoinWithImages(coinId)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not update coin", exception)
        }
    }

    override suspend fun deleteCoin(coinId: Long): Boolean {
        val deletedImages = try {
            transactionRunner.run {
                if (dao.findCoinById(coinId) == null) return@run null
                val images = dao.findImagesForCoin(coinId)
                dao.deleteCoin(coinId)
                images
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not delete coin", exception)
        } ?: return false

        try {
            imageIndexer?.onImagesDeleted(deletedImages)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // Visual index maintenance is best-effort and must not undo a committed deletion.
        }

        // The metadata transaction is committed first so a cleanup failure cannot leave
        // a deleted coin with broken image references. Orphaned files are best-effort cleanup.
        deletedImages.forEach { image -> deleteStoredImage(image.fileName) }
        return true
    }

    private suspend fun toCoinWithImages(coinId: Long): CoinWithImages? {
        val coin = dao.findCoinById(coinId) ?: return null
        val images = dao.findImagesForCoin(coinId).map { it.toDomain() }
        return CoinWithImages(
            coin = coin.toDomain(),
            images = images,
        )
    }

    private suspend fun deleteTemporaryImage(imageUri: String) {
        try {
            storage.deleteTemporary(imageUri)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // The committed coin must remain usable even if temporary cleanup fails.
        }
    }

    private suspend fun deleteStoredImage(fileName: String) {
        try {
            storage.delete(fileName)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // Preserve the original persistence result when cleanup also fails.
        }
    }
}
