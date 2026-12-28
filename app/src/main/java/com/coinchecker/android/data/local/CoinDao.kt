package com.coinchecker.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface CoinDao {
    @Insert
    suspend fun insertCoin(coin: CoinEntity): Long

    @Insert
    suspend fun insertCoinImage(image: CoinImageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMatchEdge(edge: VisualMatchEdgeEntity)

    @Update
    suspend fun updateCoin(coin: CoinEntity): Int

    @Query("DELETE FROM coins WHERE id = :coinId")
    suspend fun deleteCoin(coinId: Long): Int

    @Query("DELETE FROM coin_images WHERE id = :imageId")
    suspend fun deleteCoinImage(imageId: Long): Int

    @Query("SELECT * FROM coins WHERE id = :coinId")
    suspend fun findCoinById(coinId: Long): CoinEntity?

    @Query("SELECT * FROM coins ORDER BY createdAt DESC, id DESC")
    suspend fun findCoins(): List<CoinEntity>

    @Query("SELECT id FROM coins")
    suspend fun findCoinIds(): List<Long>

    @Query("SELECT id, coinId, visualGroupId FROM coin_images")
    suspend fun findImageGroupMembers(): List<CoinImageGroupMember>

    @Query(
        "SELECT source.coinId AS sourceCoinId, target.coinId AS targetCoinId " +
            "FROM visual_match_edges AS edge " +
            "JOIN coin_images AS source ON source.id = edge.sourceImageId " +
            "JOIN coin_images AS target ON target.id = edge.targetImageId",
    )
    suspend fun findMatchEdgeCoinIds(): List<CoinMatchEdgeCoinIds>

    @Query("SELECT * FROM coins ORDER BY createdAt DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun findCoinsPage(limit: Int, offset: Int): List<CoinEntity>

    @Query("SELECT * FROM coin_images WHERE coinId = :coinId ORDER BY createdAt ASC, id ASC")
    suspend fun findImagesForCoin(coinId: Long): List<CoinImageEntity>

    @Query("SELECT * FROM coin_images ORDER BY coinId ASC, createdAt ASC, id ASC")
    suspend fun findAllImages(): List<CoinImageEntity>

    @Query("SELECT * FROM coin_images WHERE coinId IN (:coinIds) ORDER BY coinId ASC, createdAt ASC, id ASC")
    suspend fun findImagesForCoins(coinIds: List<Long>): List<CoinImageEntity>

    @Query("SELECT * FROM coin_images WHERE id = :imageId")
    suspend fun findImageById(imageId: Long): CoinImageEntity?

    @Query("SELECT * FROM coin_images WHERE fileName = :fileName LIMIT 1")
    suspend fun findImageByFileName(fileName: String): CoinImageEntity?
}
