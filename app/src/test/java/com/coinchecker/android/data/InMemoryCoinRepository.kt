package com.coinchecker.android.data

import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.CoinTitleRequiredException
import com.coinchecker.android.data.local.DuplicateCoinTitleException
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinCollectionSummary
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinPhotoDraft
import com.coinchecker.android.domain.CoinWithImages
import com.coinchecker.android.domain.summarizeCoinCollection

class InMemoryCoinRepository(
    coins: List<CoinWithImages> = emptyList(),
) : CoinRepository {
    private val coins = coins.toMutableList()
    private val drafts = mutableMapOf<String, CoinPhotoDraft>()
    private var nextCoinId = (coins.maxOfOrNull { it.coin.id } ?: 0L) + 1L
    private var nextImageId = (coins.flatMap { it.images }.maxOfOrNull { it.id } ?: 0L) + 1L
    private var nextDraftId = 1L

    val pageRequests = mutableListOf<Pair<Int, Int>>()
    val discardedDrafts = mutableListOf<CoinPhotoDraft>()
    val discardedTemporaryUris = mutableListOf<String>()
    val confirmedMatches = mutableListOf<Pair<Long, ConfirmedVisualMatch>>()
    var failOnGetCoins = false
    var failOnGetCollectionSummary = false
    var failOnUpdate = false
    var failOnDelete = false
    var failOnDeleteImage = false
    var failOnPrepare = false
    var failOnSaveDraft = false
    var failOnAttach = false
    var beforeSaveDraft: (suspend () -> Unit)? = null

    override suspend fun addCoin(title: String, imageUri: String): CoinWithImages {
        val validatedTitle = validateTitle(title)
        val draft = preparePhoto(imageUri)
        try {
            return savePhotoAsCoin(validatedTitle, draft)
        } catch (exception: Exception) {
            discardPhoto(draft)
            throw exception
        }
    }

    override suspend fun preparePhoto(imageUri: String): CoinPhotoDraft {
        if (failOnPrepare) throw CoinRepositoryException("prepare failed")
        return CoinPhotoDraft(
            fileName = "draft_${nextDraftId++}.jpg",
            width = 1,
            height = 1,
            sourceUri = imageUri,
        ).also { drafts[it.fileName] = it }
    }

    override suspend fun savePhotoAsCoin(title: String, draft: CoinPhotoDraft): CoinWithImages {
        val validatedTitle = validateTitle(title)
        ensureTitleAvailable(validatedTitle)
        beforeSaveDraft?.invoke()
        if (failOnSaveDraft) throw CoinRepositoryException("save draft failed")
        val coinId = nextCoinId++
        val imageId = nextImageId++
        val createdAt = System.currentTimeMillis()
        val result = CoinWithImages(
            coin = Coin(coinId, validatedTitle, createdAt),
            images = listOf(
                CoinImage(
                    id = imageId,
                    coinId = coinId,
                    fileName = draft.fileName,
                    width = draft.width,
                    height = draft.height,
                    createdAt = createdAt,
                ),
            ),
        )
        coins.add(0, result)
        drafts.remove(draft.fileName)
        draft.sourceUri?.let { discardTemporaryPhoto(it) }
        return result
    }

    override suspend fun attachPhotoToCoin(
        draft: CoinPhotoDraft,
        targetCoinId: Long,
        confirmedMatch: ConfirmedVisualMatch,
    ): CoinWithImages? {
        if (failOnAttach) throw CoinRepositoryException("attach failed")
        val index = coins.indexOfFirst { it.coin.id == targetCoinId }
        if (index < 0) return null
        val target = coins[index]
        val targetImage = target.images.firstOrNull { it.id == confirmedMatch.targetImageId }
            ?: return null
        val image = CoinImage(
            id = nextImageId++,
            coinId = targetCoinId,
            fileName = draft.fileName,
            width = draft.width,
            height = draft.height,
            createdAt = System.currentTimeMillis(),
            visualGroupId = targetImage.visualGroupId ?: targetImage.id,
        )
        val updated = target.copy(images = target.images + image)
        coins[index] = updated
        drafts.remove(draft.fileName)
        confirmedMatches += targetCoinId to confirmedMatch
        draft.sourceUri?.let { discardTemporaryPhoto(it) }
        return updated
    }

    override suspend fun discardPhoto(draft: CoinPhotoDraft) {
        discardedDrafts += draft
        drafts.remove(draft.fileName)
        draft.sourceUri?.let { discardTemporaryPhoto(it) }
    }

    override suspend fun discardTemporaryPhoto(imageUri: String) {
        discardedTemporaryUris += imageUri
    }

    override suspend fun getCoins(): List<CoinWithImages> {
        if (failOnGetCoins) throw CoinRepositoryException("read failed")
        return coins.toList()
    }

    override suspend fun getCollectionSummary(): CoinCollectionSummary {
        if (failOnGetCollectionSummary) throw CoinRepositoryException("summary failed")
        return summarizeCoinCollection(getCoins(), getDuplicateCandidates())
    }

    override suspend fun getCoinsPage(limit: Int, offset: Int): List<CoinWithImages> {
        if (failOnGetCoins) throw CoinRepositoryException("read failed")
        pageRequests += limit to offset
        return coins.drop(offset).take(limit)
    }

    override suspend fun getCoin(coinId: Long): CoinWithImages? {
        if (failOnGetCoins) throw CoinRepositoryException("read failed")
        return coins.firstOrNull { it.coin.id == coinId }
    }

    override suspend fun updateCoin(coinId: Long, title: String): CoinWithImages? {
        val validatedTitle = validateTitle(title)
        if (failOnUpdate) throw CoinRepositoryException("update failed")
        val index = coins.indexOfFirst { it.coin.id == coinId }
        if (index < 0) return null
        ensureTitleAvailable(validatedTitle, excludingCoinId = coinId)
        val updated = coins[index].copy(
            coin = coins[index].coin.copy(title = validatedTitle),
        )
        coins[index] = updated
        return updated
    }

    override suspend fun deleteCoin(coinId: Long): Boolean {
        if (failOnDelete) throw CoinRepositoryException("delete failed")
        val previousSize = coins.size
        coins.removeAll { it.coin.id == coinId }
        return coins.size != previousSize
    }

    override suspend fun deleteCoinImage(coinId: Long, imageId: Long): Boolean {
        if (failOnDeleteImage) throw CoinRepositoryException("delete image failed")
        val coinIndex = coins.indexOfFirst { it.coin.id == coinId }
        if (coinIndex < 0) return false
        val coin = coins[coinIndex]
        if (coin.images.none { it.id == imageId }) return false
        val remainingImages = coin.images.filterNot { it.id == imageId }
        if (remainingImages.isEmpty()) {
            coins.removeAt(coinIndex)
        } else {
            coins[coinIndex] = coin.copy(images = remainingImages)
        }
        return true
    }

    private fun validateTitle(title: String): String {
        val validatedTitle = title.trim()
        if (validatedTitle.isEmpty()) throw CoinTitleRequiredException()
        return validatedTitle
    }

    private fun ensureTitleAvailable(title: String, excludingCoinId: Long? = null) {
        val duplicate = coins.any { coin ->
            coin.coin.id != excludingCoinId && coin.coin.title.equals(title, ignoreCase = true)
        }
        if (duplicate) throw DuplicateCoinTitleException(title)
    }
}
