package com.coinchecker.android.data.local

import androidx.room.withTransaction
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.domain.CoinIdentity
import com.coinchecker.android.domain.CoinSide
import com.coinchecker.android.domain.CoinWithImages

interface CoinRepository {
    suspend fun addCoin(
        identity: CoinIdentity,
        side: CoinSide,
        imageUri: String,
    ): CoinWithImages

    suspend fun getCoins(): List<CoinWithImages>
    suspend fun getCoin(coinId: Long): CoinWithImages?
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
) : CoinRepository {
    constructor(
        database: CoinDatabase,
        storage: CoinImageStorage,
    ) : this(
        dao = database.coinDao(),
        storage = storage,
        transactionRunner = RoomCoinTransactionRunner(database),
    )

    override suspend fun addCoin(
        identity: CoinIdentity,
        side: CoinSide,
        imageUri: String,
    ): CoinWithImages {
        val validatedIdentity = identity.validated()
        val storedImage = storage.save(imageUri)
        var transactionCompleted = false

        try {
            val result = transactionRunner.run {
                val existingCoin = dao.findCoinByIdentityKey(validatedIdentity.identityKey)
                val coinId = existingCoin?.id
                    ?: dao.insertCoin(validatedIdentity.toEntity(clock()))
                val createdAt = clock()
                dao.insertCoinImage(
                    CoinImageEntity(
                        coinId = coinId,
                        fileName = storedImage.fileName,
                        side = side.wireValue,
                        width = storedImage.width,
                        height = storedImage.height,
                        createdAt = createdAt,
                    ),
                )
                toCoinWithImages(coinId)
                    ?: throw CoinRepositoryException("Saved coin could not be read")
            }
            transactionCompleted = true
            deleteTemporaryImage(imageUri)
            return result
        } catch (exception: kotlinx.coroutines.CancellationException) {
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
    } catch (exception: kotlinx.coroutines.CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw CoinRepositoryException("Could not read saved coins", exception)
    }

    override suspend fun getCoin(coinId: Long): CoinWithImages? = try {
        toCoinWithImages(coinId)
    } catch (exception: kotlinx.coroutines.CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw CoinRepositoryException("Could not read saved coin", exception)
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
        } catch (_: Exception) {
            // The committed coin must remain usable even if temporary cleanup fails.
        }
    }

    private suspend fun deleteStoredImage(fileName: String) {
        try {
            storage.delete(fileName)
        } catch (_: Exception) {
            // Preserve the original persistence failure when cleanup also fails.
        }
    }
}
