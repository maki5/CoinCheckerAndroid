package com.coinchecker.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "visual_match_edges",
    primaryKeys = ["sourceImageId", "targetImageId"],
    foreignKeys = [
        ForeignKey(
            entity = CoinImageEntity::class,
            parentColumns = ["id"],
            childColumns = ["sourceImageId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CoinImageEntity::class,
            parentColumns = ["id"],
            childColumns = ["targetImageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["targetImageId"])],
)
data class VisualMatchEdgeEntity(
    val sourceImageId: Long,
    val targetImageId: Long,
    val score: Float,
    val method: String,
    val createdAt: Long,
)

@Entity(
    tableName = "image_features",
    foreignKeys = [
        ForeignKey(
            entity = CoinImageEntity::class,
            parentColumns = ["id"],
            childColumns = ["imageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["algorithmVersion"])],
)
data class ImageFeatureEntity(
    @PrimaryKey
    val imageId: Long,
    val algorithmVersion: Int,
    val imageWidth: Int,
    val imageHeight: Int,
    val keypointsBlob: ByteArray,
    val descriptorBytes: ByteArray,
    val descriptorRows: Int,
    val descriptorCols: Int,
    val perceptualHash: Long,
    val updatedAt: Long,
)
