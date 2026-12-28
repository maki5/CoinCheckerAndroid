package com.coinchecker.android.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface VisualMatchDao {
    @Query("SELECT * FROM coin_images WHERE id = :imageId")
    suspend fun findImageById(imageId: Long): CoinImageEntity?

    @Query(
        "SELECT * FROM coin_images WHERE id IN (" +
            "SELECT MIN(id) FROM coin_images GROUP BY COALESCE(visualGroupId, id)" +
            ") ORDER BY id",
    )
    suspend fun findVisualRepresentatives(): List<CoinImageEntity>

    @Query("SELECT * FROM coin_images WHERE id = :groupId OR visualGroupId = :groupId ORDER BY id")
    suspend fun findVisualGroupMembers(groupId: Long): List<CoinImageEntity>

    @Query("SELECT DISTINCT visualGroupId FROM coin_images WHERE visualGroupId IS NOT NULL")
    suspend fun findVisualGroupIds(): List<Long>

    @Update
    suspend fun updateImage(image: CoinImageEntity): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMatchEdge(edge: VisualMatchEdgeEntity)

    @Query("SELECT * FROM visual_match_edges WHERE sourceImageId = :imageId OR targetImageId = :imageId ORDER BY createdAt DESC")
    suspend fun findMatchEdges(imageId: Long): List<VisualMatchEdgeEntity>

    @Query("SELECT * FROM visual_match_edges ORDER BY createdAt DESC")
    suspend fun findAllMatchEdges(): List<VisualMatchEdgeEntity>

    @Query("DELETE FROM visual_match_edges WHERE sourceImageId = :imageId OR targetImageId = :imageId")
    suspend fun deleteMatchEdges(imageId: Long)

    @Query("SELECT * FROM image_features WHERE imageId = :imageId")
    suspend fun findFeature(imageId: Long): ImageFeatureEntity?

    @Query("DELETE FROM image_features WHERE imageId = :imageId")
    suspend fun deleteFeature(imageId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFeature(feature: ImageFeatureEntity)

    @Query(
        "SELECT ci.* FROM coin_images ci " +
            "LEFT JOIN image_features f ON f.imageId = ci.id " +
            "WHERE f.imageId IS NULL OR f.algorithmVersion <> :algorithmVersion ORDER BY ci.id",
    )
    suspend fun findImagesNeedingFeatures(algorithmVersion: Int): List<CoinImageEntity>

    @Query("SELECT * FROM image_features WHERE algorithmVersion = :algorithmVersion ORDER BY imageId")
    suspend fun findFeatures(algorithmVersion: Int): List<ImageFeatureEntity>
}
