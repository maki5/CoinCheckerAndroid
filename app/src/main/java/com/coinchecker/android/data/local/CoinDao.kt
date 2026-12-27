package com.coinchecker.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface CoinDao {
    @Insert
    suspend fun insertCoin(coin: CoinEntity): Long

    @Insert
    suspend fun insertCoinImage(image: CoinImageEntity): Long

    @Query("SELECT * FROM coins WHERE identityKey = :identityKey LIMIT 1")
    suspend fun findCoinByIdentityKey(identityKey: String): CoinEntity?

    @Query("SELECT * FROM coins WHERE id = :coinId")
    suspend fun findCoinById(coinId: Long): CoinEntity?

    @Query("SELECT * FROM coins ORDER BY createdAt DESC, id DESC")
    suspend fun findCoins(): List<CoinEntity>

    @Query("SELECT * FROM coin_images WHERE coinId = :coinId ORDER BY createdAt ASC, id ASC")
    suspend fun findImagesForCoin(coinId: Long): List<CoinImageEntity>
}
