package com.coinchecker.android.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "coins",
    indices = [
        Index(value = ["identityKey"], unique = true),
        Index(value = ["createdAt"]),
    ],
)
data class CoinEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val identityKey: String,
    val denomination: String,
    val currency: String,
    val country: String,
    val variant: String,
    val notes: String,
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
    indices = [Index(value = ["coinId"])],
)
data class CoinImageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val coinId: Long,
    val fileName: String,
    val side: String,
    val width: Int,
    val height: Int,
    val createdAt: Long,
)
