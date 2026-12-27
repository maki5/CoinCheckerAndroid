package com.coinchecker.android.data.local

/** Receives saved image IDs without making the repository wait for visual processing. */
interface CoinImageIndexer {
    fun enqueueImage(imageId: Long)

    suspend fun onImagesDeleted(images: List<CoinImageEntity>) {}
}
