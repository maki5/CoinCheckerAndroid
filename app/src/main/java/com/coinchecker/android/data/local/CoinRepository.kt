package com.coinchecker.android.data.local

import androidx.room.withTransaction
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.domain.CoinCollectionSummary
import com.coinchecker.android.domain.CoinDuplicateCandidate
import com.coinchecker.android.domain.CoinIdentityImage
import com.coinchecker.android.domain.CoinIdentityLink
import com.coinchecker.android.domain.CoinPhotoDraft
import com.coinchecker.android.domain.CoinWithImages
import com.coinchecker.android.domain.findDuplicateCandidates
import com.coinchecker.android.domain.findVisualGroups
import com.coinchecker.android.domain.summarizeCoinCollection
import com.coinchecker.android.domain.summarizeCoinIdentityGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Supplies duplicate candidates using the current matching configuration. */
interface DuplicateCandidateProvider {
    suspend fun getDuplicateCandidates(): List<CoinDuplicateCandidate>
}

interface CoinRepository {
    suspend fun addCoin(
        title: String,
        imageUri: String,
    ): CoinWithImages

    /** Processes a photo into private storage without creating a collection row. */
    suspend fun preparePhoto(imageUri: String): CoinPhotoDraft =
        throw UnsupportedOperationException("Photo drafts are not implemented")

    /** Commits a draft as a new coin after the user explicitly chooses to save it. */
    suspend fun savePhotoAsCoin(title: String, draft: CoinPhotoDraft): CoinWithImages =
        throw UnsupportedOperationException("Photo drafts are not implemented")

    /** Attaches a draft to an existing coin using an explicitly confirmed match. */
    suspend fun attachPhotoToCoin(
        draft: CoinPhotoDraft,
        targetCoinId: Long,
        confirmedMatch: ConfirmedVisualMatch,
    ): CoinWithImages? = throw UnsupportedOperationException("Photo drafts are not implemented")

    /** Deletes only the temporary photo and its source, leaving collection rows untouched. */
    suspend fun discardPhoto(draft: CoinPhotoDraft): Unit =
        throw UnsupportedOperationException("Photo drafts are not implemented")

    suspend fun discardTemporaryPhoto(imageUri: String) {}

    suspend fun getCoins(): List<CoinWithImages>

    /** Calculates collection-wide counts without changing the paged collection API. */
    suspend fun getCollectionSummary(): CoinCollectionSummary =
        summarizeCoinCollection(getCoins(), getDuplicateCandidates())

    suspend fun getCoinsPage(limit: Int, offset: Int): List<CoinWithImages> {
        require(limit > 0) { "Page size must be positive" }
        require(offset >= 0) { "Page offset cannot be negative" }
        return getCoins().drop(offset).take(limit)
    }

    suspend fun getCoin(coinId: Long): CoinWithImages?

    /** Returns an entry with all photos in its display group. */
    suspend fun getCoinVisualGroup(coinId: Long): CoinWithImages? {
        val coin = getCoin(coinId) ?: return null
        if (coin.images.isEmpty()) return coin
        val allCoins = getCoins()
        val group = findVisualGroups(allCoins, getDuplicateCandidates())
            .firstOrNull { candidate -> candidate.coins.any { it.coin.id == coinId } }
        return group?.let { coin.copy(images = it.images) } ?: coin
    }

    /** Stored duplicate candidates, or visual-group hints for lightweight repositories. */
    suspend fun getDuplicateCandidates(): List<CoinDuplicateCandidate> =
        findDuplicateCandidates(getCoins())

    suspend fun updateCoin(coinId: Long, title: String): CoinWithImages?

    suspend fun deleteCoin(coinId: Long): Boolean

    /** Deletes one photo without deleting its coin while other photos remain. */
    suspend fun deleteCoinImage(coinId: Long, imageId: Long): Boolean =
        throw UnsupportedOperationException("Photo deletion is not implemented")
}

open class CoinRepositoryException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

class CoinTitleRequiredException : CoinRepositoryException("Coin title is required")

class DuplicateCoinTitleException(title: String) :
    CoinRepositoryException("A coin with this title already exists: $title")

interface CoinTransactionRunner {
    suspend fun <T> run(block: suspend () -> T): T
}

class RoomCoinTransactionRunner(
    private val database: CoinDatabase,
) : CoinTransactionRunner {
    override suspend fun <T> run(block: suspend () -> T): T = database.withTransaction(block)
}

class RoomCoinRepository(
    private val dao: CoinDao,
    private val storage: CoinImageStorage,
    private val transactionRunner: CoinTransactionRunner,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val imageIndexer: CoinImageIndexer? = null,
    private val visualMatchDao: VisualMatchDao? = null,
    private val duplicateCandidateProvider: DuplicateCandidateProvider? = null,
) : CoinRepository {
    constructor(
        database: CoinDatabase,
        storage: CoinImageStorage,
        imageIndexer: CoinImageIndexer? = null,
        duplicateCandidateProvider: DuplicateCandidateProvider? = null,
    ) : this(
        dao = database.coinDao(),
        storage = storage,
        transactionRunner = RoomCoinTransactionRunner(database),
        imageIndexer = imageIndexer,
        visualMatchDao = database.visualMatchDao(),
        duplicateCandidateProvider = duplicateCandidateProvider,
    )

    override suspend fun addCoin(
        title: String,
        imageUri: String,
    ): CoinWithImages {
        val validatedTitle = validateTitle(title)
        val draft = preparePhoto(imageUri)
        try {
            // The legacy entry point retains its background indexing behavior. Draft-based
            // review saves do not index automatically because grouping requires a decision.
            return insertCoin(validatedTitle, draft, notifyIndexer = true)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            discardPhoto(draft)
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not save coin and image metadata", exception)
        }
    }

    override suspend fun preparePhoto(imageUri: String): CoinPhotoDraft {
        val storedImage = storage.save(imageUri)
        return CoinPhotoDraft(
            fileName = storedImage.fileName,
            width = storedImage.width,
            height = storedImage.height,
            sourceUri = imageUri,
        )
    }

    override suspend fun savePhotoAsCoin(title: String, draft: CoinPhotoDraft): CoinWithImages =
        insertCoin(validateTitle(title), draft, notifyIndexer = false)

    override suspend fun attachPhotoToCoin(
        draft: CoinPhotoDraft,
        targetCoinId: Long,
        confirmedMatch: ConfirmedVisualMatch,
    ): CoinWithImages? {
        var transactionCompleted = false
        var insertedImageId: Long? = null
        try {
            val result = transactionRunner.run {
                val targetCoin = dao.findCoinById(targetCoinId) ?: return@run null
                val targetImage = dao.findImageById(confirmedMatch.targetImageId)
                    ?: return@run null
                if (targetImage.coinId != targetCoinId) return@run null

                val groupId = targetImage.visualGroupId ?: targetImage.id
                val imageId = dao.insertCoinImage(
                    CoinImageEntity(
                        coinId = targetCoinId,
                        fileName = draft.fileName,
                        width = draft.width,
                        height = draft.height,
                        createdAt = clock(),
                        visualGroupId = groupId,
                    ),
                )
                insertedImageId = imageId
                dao.insertMatchEdge(
                    VisualMatchEdgeEntity(
                        sourceImageId = imageId,
                        targetImageId = targetImage.id,
                        score = confirmedMatch.score,
                        method = confirmedMatch.method,
                        createdAt = clock(),
                    ),
                )
                toCoinWithImages(targetCoin.id)
                    ?: throw CoinRepositoryException("Attached coin could not be read")
            }
            transactionCompleted = true
            if (result != null) {
                // The confirmed group and edge are already written. Do not run automatic
                // grouping for this draft; indexing can be backfilled later.
                deleteTemporaryImageSafely(draft.sourceUri)
            }
            return result
        } catch (exception: CancellationException) {
            if (!transactionCompleted) {
                discardDraftAfterCancellation(draft, insertedImageId)
            }
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not attach photo to coin", exception)
        }
    }

    override suspend fun discardPhoto(draft: CoinPhotoDraft) {
        try {
            deleteStoredImage(draft.fileName)
        } finally {
            deleteTemporaryImageSafely(draft.sourceUri)
        }
    }

    override suspend fun discardTemporaryPhoto(imageUri: String) {
        deleteTemporaryImageSafely(imageUri)
    }

    override suspend fun getCoins(): List<CoinWithImages> = try {
        val coins = dao.findCoins()
        val imagesByCoinId = dao.findAllImages().groupBy { it.coinId }
        coins.map { coin -> toCoinWithImages(coin, imagesByCoinId[coin.id].orEmpty()) }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw CoinRepositoryException("Could not read saved coins", exception)
    }

    override suspend fun getCoinsPage(limit: Int, offset: Int): List<CoinWithImages> {
        require(limit > 0) { "Page size must be positive" }
        require(offset >= 0) { "Page offset cannot be negative" }
        return try {
            val coins = dao.findCoinsPage(limit, offset)
            if (coins.isEmpty()) {
                emptyList()
            } else {
                val imagesByCoinId = findImagesForCoinPage(coins.map { it.id }).groupBy { it.coinId }
                coins.map { coin -> toCoinWithImages(coin, imagesByCoinId[coin.id].orEmpty()) }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw CoinRepositoryException("Could not read saved coins", exception)
        }
    }

    override suspend fun getCoin(coinId: Long): CoinWithImages? = try {
        toCoinWithImages(coinId)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw CoinRepositoryException("Could not read saved coin", exception)
    }

    override suspend fun getCoinVisualGroup(coinId: Long): CoinWithImages? {
        try {
            val coin = getCoin(coinId) ?: return null
            val matchDao = visualMatchDao ?: return coin
            val images = coin.images.toMutableList()
            coin.images.map { it.visualGroupId ?: it.id }.distinct().forEach { groupId ->
                matchDao.findVisualGroupMembers(groupId).forEach { entity ->
                    images += entity.toDomain()
                }
            }
            return coin.copy(
                images = images.distinctBy { it.id }.sortedBy { it.id },
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not read saved coin", exception)
        }
    }

    override suspend fun getDuplicateCandidates(): List<CoinDuplicateCandidate> {
        duplicateCandidateProvider?.let { provider ->
            return try {
                provider.getDuplicateCandidates()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                throw CoinRepositoryException("Could not evaluate duplicate candidates", exception)
            }
        }
        return getStoredDuplicateCandidates(getCoins())
    }

    /** Uses lightweight persisted IDs so summary refreshes do not load or match every photo. */
    override suspend fun getCollectionSummary(): CoinCollectionSummary = try {
        transactionRunner.run {
            val coinIds = dao.findCoinIds()
            val images = dao.findImageGroupMembers().map { member ->
                CoinIdentityImage(
                    id = member.id,
                    coinId = member.coinId,
                    visualGroupId = member.visualGroupId,
                )
            }
            val matchEdges = dao.findMatchEdgeCoinIds().map { edge ->
                CoinIdentityLink(edge.sourceCoinId, edge.targetCoinId)
            }
            summarizeCoinIdentityGraph(coinIds, images, matchEdges)
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        if (exception is CoinRepositoryException) throw exception
        throw CoinRepositoryException("Could not read collection summary", exception)
    }

    private suspend fun getStoredDuplicateCandidates(
        coins: List<CoinWithImages>,
    ): List<CoinDuplicateCandidate> {
        val coinsById = coins.associateBy { it.coin.id }
        val imagesById = coins.flatMap { it.images }.associateBy { it.id }
        val candidates = linkedMapOf<String, CoinDuplicateCandidate>()

        try {
            visualMatchDao?.findAllMatchEdges().orEmpty().forEach { edge ->
                val sourceImage = imagesById[edge.sourceImageId] ?: return@forEach
                val targetImage = imagesById[edge.targetImageId] ?: return@forEach
                val sourceCoin = coinsById[sourceImage.coinId] ?: return@forEach
                val targetCoin = coinsById[targetImage.coinId] ?: return@forEach
                val candidate = CoinDuplicateCandidate(
                    sourceCoin = sourceCoin,
                    sourceImage = sourceImage,
                    targetCoin = targetCoin,
                    targetImage = targetImage,
                    score = edge.score,
                    method = edge.method,
                )
                val previous = candidates[candidate.pairKey]
                if (previous == null || candidate.score > previous.score) {
                    candidates[candidate.pairKey] = candidate
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw CoinRepositoryException("Could not read duplicate candidates", exception)
        }

        findDuplicateCandidates(coins).forEach { candidate ->
            if (!candidates.containsKey(candidate.pairKey)) {
                candidates[candidate.pairKey] = candidate
            }
        }
        return candidates.values.sortedWith(
            compareByDescending<CoinDuplicateCandidate> { it.score }
                .thenBy { it.sourceCoin.coin.id }
                .thenBy { it.targetCoin.coin.id },
        )
    }

    override suspend fun updateCoin(coinId: Long, title: String): CoinWithImages? {
        val validatedTitle = validateTitle(title)
        return try {
            transactionRunner.run {
                val coin = dao.findCoinById(coinId) ?: return@run null
                ensureTitleAvailable(validatedTitle, excludingCoinId = coinId)
                dao.updateCoin(coin.copy(title = validatedTitle))
                toCoinWithImages(coinId)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            if (exception.isDuplicateTitleConstraint()) throw DuplicateCoinTitleException(validatedTitle)
            throw CoinRepositoryException("Could not update coin", exception)
        }
    }

    override suspend fun deleteCoin(coinId: Long): Boolean {
        val deletedImages = try {
            transactionRunner.run {
                if (dao.findCoinById(coinId) == null) return@run null
                val images = dao.findImagesForCoin(coinId)
                dao.deleteCoin(coinId)
                reconcileVisualGroupsAfterDeletion(images)
                images
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not delete coin", exception)
        } ?: return false

        notifyImagesDeleted(deletedImages)
        // The metadata transaction is committed first so a cleanup failure cannot leave
        // a deleted coin with broken image references. Orphaned files are best-effort cleanup.
        deleteStoredImagesIfUnreferenced(deletedImages)
        return true
    }

    override suspend fun deleteCoinImage(coinId: Long, imageId: Long): Boolean {
        val deletedImage = try {
            transactionRunner.run {
                val image = dao.findImageById(imageId) ?: return@run null
                if (image.coinId != coinId) return@run null
                val remainingImages = dao.findImagesForCoin(coinId).filter { it.id != imageId }
                if (dao.deleteCoinImage(imageId) == 0) return@run null
                if (remainingImages.isEmpty()) {
                    // A coin is created with a photo, so do not leave an unreachable empty entry.
                    dao.deleteCoin(coinId)
                }
                reconcileVisualGroupsAfterDeletion(listOf(image))
                image
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            throw CoinRepositoryException("Could not delete photo", exception)
        }
        if (deletedImage == null) return false

        notifyImagesDeleted(listOf(deletedImage))
        deleteStoredImagesIfUnreferenced(listOf(deletedImage))
        return true
    }

    private suspend fun insertCoin(
        title: String,
        draft: CoinPhotoDraft,
        notifyIndexer: Boolean,
    ): CoinWithImages {
        val validatedTitle = validateTitle(title)
        var savedImageId: Long? = null
        var transactionCompleted = false
        try {
            val result = transactionRunner.run {
                ensureTitleAvailable(validatedTitle)
                val coinId = dao.insertCoin(
                    CoinEntity(
                        title = validatedTitle,
                        createdAt = clock(),
                    ),
                )
                savedImageId = dao.insertCoinImage(
                    CoinImageEntity(
                        coinId = coinId,
                        fileName = draft.fileName,
                        width = draft.width,
                        height = draft.height,
                        createdAt = clock(),
                    ),
                )
                toCoinWithImages(coinId)
                    ?: throw CoinRepositoryException("Saved coin could not be read")
            }
            transactionCompleted = true
            if (notifyIndexer) {
                savedImageId?.let { imageId ->
                    try {
                        imageIndexer?.enqueueImage(imageId)
                    } catch (_: Exception) {
                        // A committed coin must remain saved when visual indexing cannot start.
                    }
                }
            }
            deleteTemporaryImageSafely(draft.sourceUri)
            return result
        } catch (exception: CancellationException) {
            if (!transactionCompleted) {
                discardDraftAfterCancellation(draft, savedImageId)
            }
            throw exception
        } catch (exception: Exception) {
            if (exception is CoinRepositoryException) throw exception
            if (exception.isDuplicateTitleConstraint()) throw DuplicateCoinTitleException(validatedTitle)
            throw CoinRepositoryException("Could not save coin and image metadata", exception)
        }
    }

    private fun validateTitle(title: String): String {
        val validatedTitle = title.trim()
        if (validatedTitle.isEmpty()) throw CoinTitleRequiredException()
        return validatedTitle
    }

    private suspend fun ensureTitleAvailable(title: String, excludingCoinId: Long? = null) {
        val duplicate = dao.findCoins().any { coin ->
            coin.id != excludingCoinId && coin.title.equals(title, ignoreCase = true)
        }
        if (duplicate) throw DuplicateCoinTitleException(title)
    }

    private fun Throwable.isDuplicateTitleConstraint(): Boolean {
        val constraintMessage = message.orEmpty()
        return constraintMessage.contains("UNIQUE", ignoreCase = true) &&
            constraintMessage.contains("title", ignoreCase = true)
    }

    private suspend fun toCoinWithImages(coinId: Long): CoinWithImages? {
        val coin = dao.findCoinById(coinId) ?: return null
        val images = dao.findImagesForCoin(coinId)
        return toCoinWithImages(coin, images)
    }

    private suspend fun findImagesForCoinPage(coinIds: List<Long>): List<CoinImageEntity> =
        coinIds.chunked(MAX_COIN_IDS_PER_QUERY).flatMap { chunk ->
            dao.findImagesForCoins(chunk)
        }

    private fun toCoinWithImages(
        coin: CoinEntity,
        images: List<CoinImageEntity>,
    ): CoinWithImages = CoinWithImages(
        coin = coin.toDomain(),
        images = images.map { it.toDomain() },
    )

    private suspend fun discardDraftAfterCancellation(
        draft: CoinPhotoDraft,
        imageId: Long? = null,
    ) {
        try {
            withContext(NonCancellable) {
                val committed = try {
                    val byId = imageId?.let { dao.findImageById(it) }
                    byId != null || dao.findImageByFileName(draft.fileName) != null
                } catch (_: Exception) {
                    // If existence cannot be determined, preserve the file rather than
                    // risking a committed row with a missing image.
                    true
                }
                if (!committed) discardPhoto(draft)
            }
        } catch (_: Exception) {
            // Preserve the original cancellation/result if cleanup also fails.
        }
    }

    private suspend fun deleteTemporaryImageSafely(imageUri: String?) {
        if (imageUri.isNullOrBlank()) return
        try {
            withContext(NonCancellable) { storage.deleteTemporary(imageUri) }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // Cleanup must not turn a committed save or a committed discard into a failure.
        }
    }

    private suspend fun notifyImagesDeleted(images: List<CoinImageEntity>) {
        if (images.isEmpty()) return
        try {
            imageIndexer?.onImagesDeleted(images)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // Visual index maintenance is best-effort and must not undo a committed deletion.
        }
    }

    private suspend fun reconcileVisualGroupsAfterDeletion(images: List<CoinImageEntity>) {
        val matchDao = visualMatchDao ?: return
        val deletedIds = images.map { it.id }.toSet()
        images.map { it.visualGroupId ?: it.id }.distinct().forEach { groupId ->
            val remaining = matchDao.findVisualGroupMembers(groupId)
                .filter { it.id !in deletedIds }
            if (remaining.isEmpty()) return@forEach
            val representative = remaining.minByOrNull { it.id } ?: return@forEach
            remaining.forEach { member ->
                val newGroupId = if (member.id == representative.id) null else representative.id
                if (member.visualGroupId != newGroupId) {
                    matchDao.updateImage(member.copy(visualGroupId = newGroupId))
                }
            }
        }
    }

    private suspend fun deleteStoredImagesIfUnreferenced(images: List<CoinImageEntity>) {
        images.map { it.fileName }.distinct().forEach { fileName ->
            val isReferenced = try {
                dao.findImageByFileName(fileName) != null
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                // If references cannot be checked, preserve the file rather than risking data loss.
                true
            }
            if (!isReferenced) deleteStoredImage(fileName)
        }
    }

    private suspend fun deleteStoredImage(fileName: String) {
        try {
            storage.delete(fileName)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            // Preserve the original persistence result when cleanup also fails.
        }
    }

    private companion object {
        const val MAX_COIN_IDS_PER_QUERY = 900
    }
}
