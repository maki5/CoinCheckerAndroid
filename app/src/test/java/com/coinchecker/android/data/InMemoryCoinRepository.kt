package com.coinchecker.android.data

import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinWithImages

class InMemoryCoinRepository(
    coins: List<CoinWithImages> = emptyList(),
) : CoinRepository {
    private val coins = coins.toMutableList()
    val pageRequests = mutableListOf<Pair<Int, Int>>()
    var failOnGetCoins = false
    var failOnUpdate = false
    var failOnDelete = false

    override suspend fun addCoin(notes: String, imageUri: String): CoinWithImages {
        val coinId = (coins.maxOfOrNull { it.coin.id } ?: 0L) + 1L
        val imageId = (coins.flatMap { it.images }.maxOfOrNull { it.id } ?: 0L) + 1L
        val createdAt = System.currentTimeMillis()
        val result = CoinWithImages(
            coin = Coin(coinId, notes.trim(), createdAt),
            images = listOf(
                CoinImage(
                    id = imageId,
                    coinId = coinId,
                    fileName = "image_$imageId.jpg",
                    width = 1,
                    height = 1,
                    createdAt = createdAt,
                ),
            ),
        )
        coins.add(0, result)
        return result
    }

    override suspend fun getCoins(): List<CoinWithImages> {
        if (failOnGetCoins) throw CoinRepositoryException("read failed")
        return coins.toList()
    }

    override suspend fun getCoinsPage(limit: Int, offset: Int): List<CoinWithImages> {
        if (failOnGetCoins) throw CoinRepositoryException("read failed")
        pageRequests += limit to offset
        return coins.drop(offset).take(limit)
    }

    override suspend fun getCoin(coinId: Long): CoinWithImages? {
        if (failOnGetCoins) throw CoinRepositoryException("read failed")
        return coins.firstOrNull { it.coin.id == coinId }
    }

    override suspend fun updateCoin(coinId: Long, notes: String): CoinWithImages? {
        if (failOnUpdate) throw CoinRepositoryException("update failed")
        val index = coins.indexOfFirst { it.coin.id == coinId }
        if (index < 0) return null
        val updated = coins[index].copy(
            coin = coins[index].coin.copy(notes = notes.trim()),
        )
        coins[index] = updated
        return updated
    }

    override suspend fun deleteCoin(coinId: Long): Boolean {
        if (failOnDelete) throw CoinRepositoryException("delete failed")
        val previousSize = coins.size
        coins.removeAll { it.coin.id == coinId }
        return coins.size != previousSize
    }
}
