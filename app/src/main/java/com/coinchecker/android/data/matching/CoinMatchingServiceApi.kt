package com.coinchecker.android.data.matching

import kotlinx.coroutines.Deferred

interface CoinMatchingServiceApi {
    fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>>
}
