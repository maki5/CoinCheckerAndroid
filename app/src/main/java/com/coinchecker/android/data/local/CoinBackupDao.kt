package com.coinchecker.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Backup-specific operations kept separate from the repository-facing DAO interfaces. */
@Dao
interface CoinBackupDao {
    @Query("SELECT * FROM coins ORDER BY id")
    suspend fun findCoins(): List<CoinEntity>

    @Query("SELECT * FROM coin_images ORDER BY id")
    suspend fun findAllImages(): List<CoinImageEntity>

    @Query("SELECT * FROM visual_match_edges ORDER BY sourceImageId, targetImageId")
    suspend fun findAllMatchEdges(): List<VisualMatchEdgeEntity>

    @Query("SELECT * FROM image_features ORDER BY imageId")
    suspend fun findAllFeatures(): List<ImageFeatureEntity>

    @Insert
    suspend fun insertCoins(coins: List<CoinEntity>)

    @Insert
    suspend fun insertCoinImages(images: List<CoinImageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMatchEdges(edges: List<VisualMatchEdgeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeatures(features: List<ImageFeatureEntity>)

    @Query("DELETE FROM image_features")
    suspend fun deleteAllImageFeatures()

    @Query("DELETE FROM visual_match_edges")
    suspend fun deleteAllMatchEdges()

    @Query("DELETE FROM coin_images")
    suspend fun deleteAllCoinImages()

    @Query("DELETE FROM coins")
    suspend fun deleteAllCoins()
}
