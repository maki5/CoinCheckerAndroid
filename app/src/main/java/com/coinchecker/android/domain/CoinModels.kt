package com.coinchecker.android.domain

data class Coin(
    val id: Long,
    val identity: CoinIdentity,
    val createdAt: Long,
)

data class CoinImage(
    val id: Long,
    val coinId: Long,
    val fileName: String,
    val side: CoinSide,
    val width: Int,
    val height: Int,
    val createdAt: Long,
)

data class CoinWithImages(
    val coin: Coin,
    val images: List<CoinImage>,
)
