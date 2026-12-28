package com.coinchecker.android.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "coins",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["title"], unique = true),
    ],
)
data class CoinEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    val title: String,
    val createdAt: Long,
)

@Entity(
    tableName = "coin_images",
    foreignKeys = [
        ForeignKey(
            entity = CoinEntity::class,
            parentColumns = ["id"],
            childColumns = ["coinId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["coinId"]), Index(value = ["visualGroupId"])],
)
data class CoinImageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val coinId: Long,
    val fileName: String,
    val width: Int,
    val height: Int,
    val createdAt: Long,
    val visualGroupId: Long? = null,
)

data class CoinImageGroupMember(
    val id: Long,
    val coinId: Long,
    val visualGroupId: Long?,
)

data class CoinMatchEdgeCoinIds(
    val sourceCoinId: Long,
    val targetCoinId: Long,
)
