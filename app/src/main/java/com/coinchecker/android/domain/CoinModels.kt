package com.coinchecker.android.domain

data class Coin(
    val id: Long,
    val notes: String,
    val createdAt: Long,
)

data class CoinImage(
    val id: Long,
    val coinId: Long,
    val fileName: String,
    val width: Int,
    val height: Int,
    val createdAt: Long,
    val visualGroupId: Long? = null,
)

data class CoinWithImages(
    val coin: Coin,
    val images: List<CoinImage>,
)
