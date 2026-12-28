package com.coinchecker.android.domain

data class Coin(
    val id: Long,
    val title: String,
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

/** A processed photo that has not been added to the coin collection yet. */
data class CoinPhotoDraft(
    val fileName: String,
    val width: Int,
    val height: Int,
    val sourceUri: String? = null,
)

/** The user-confirmed visual relationship used when attaching a draft photo. */
data class ConfirmedVisualMatch(
    val targetImageId: Long,
    val score: Float,
    val method: String,
)
