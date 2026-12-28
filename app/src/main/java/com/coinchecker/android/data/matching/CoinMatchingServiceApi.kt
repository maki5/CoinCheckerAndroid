package com.coinchecker.android.data.matching

import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import kotlinx.coroutines.Deferred

/** A collection coin/photo pair that may belong to a draft photo. */
data class CoinMatchCandidate(
    val coin: Coin,
    val image: CoinImage,
    val score: Float,
    val method: String,
    val photoCount: Int,
)

interface CoinMatchingServiceApi {
    fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>>

    /**
     * Matches an already processed but not-yet-collected photo against stored representatives.
     * Implementations must not add the draft to the collection or change visual groups.
     */
    fun matchPhotoAsync(fileName: String): Deferred<List<CoinMatchCandidate>> =
        throw UnsupportedOperationException("Temporary photo matching is not implemented")

    /** Caller-scoped variant used by the review flow so cancellation stops matching. */
    suspend fun matchPhoto(fileName: String): List<CoinMatchCandidate> =
        throw UnsupportedOperationException("Caller-scoped photo matching is not implemented")
}
