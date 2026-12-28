package com.coinchecker.android.data.matching

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.CoinImageIndexer
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.data.local.toDomain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

data class StoredVisualMatch(
    val imageId: Long,
    val fileName: String?,
    val score: Float,
    val method: String,
    val visualGroupId: Long?,
)

/**
 * Coordinates feature extraction, representative-based matching, and visual groups.
 * The enqueue methods return immediately; the suspend methods are useful for tests and
 * for callers that explicitly want to wait for processing.
 */
class CoinMatchingService(
    private val database: CoinDatabase,
    private val storage: CoinImageStorage,
    private val matcher: CoinImageMatcher = CoinImageMatcher(),
    private val thresholds: MatchThresholds = MatchThresholds.Default,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : CoinImageIndexer, CoinMatchingServiceApi {
    private val dao = database.visualMatchDao()
    private val coinDao = database.coinDao()
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val backfillMutex = Mutex()
    private val indexMutex = Mutex()

    override fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>> = scope.async {
        indexAndMatch(imageId)
        getStoredMatches(imageId)
    }

    override fun matchPhotoAsync(fileName: String): Deferred<List<CoinMatchCandidate>> =
        scope.async { matchPhoto(fileName) }

    @Synchronized
    override fun enqueueImage(imageId: Long) {
        if (jobs[imageId]?.isActive == true) return
        val job = scope.launch {
            try {
                indexAndMatch(imageId)
            } catch (exception: CancellationException) {
                throw exception
            } catch (throwable: Throwable) {
                Log.w(TAG, "Could not index image $imageId", throwable)
            }
        }
        jobs[imageId] = job
        job.invokeOnCompletion { jobs.remove(imageId, job) }
    }

    fun backfillMissingFeaturesAsync() {
        scope.launch {
            try {
                backfillMissingFeatures()
            } catch (exception: CancellationException) {
                throw exception
            } catch (throwable: Throwable) {
                Log.w(TAG, "Could not backfill image features", throwable)
            }
        }
    }

    /** Extracts missing/old features and validates current cached rows so corruption can recover. */
    suspend fun backfillMissingFeatures() = backfillMutex.withLock {
        indexMutex.withLock { reconcileVisualGroups() }
        dao.findFeatures(ImageFeatureMapper.ALGORITHM_VERSION).forEach { feature ->
            try {
                ImageFeatureMapper.toFeatures(feature)
            } catch (exception: Exception) {
                Log.w(TAG, "Discarding corrupt cached features for image ${feature.imageId}", exception)
                dao.deleteFeature(feature.imageId)
            }
        }
        dao.findImagesNeedingFeatures(ImageFeatureMapper.ALGORITHM_VERSION).forEach { image ->
            ensureFeature(image)
        }
    }

    private suspend fun reconcileVisualGroups() = database.withTransaction {
        // Best-effort deletion cleanup can leave a group pointing at a removed image.
        dao.findVisualGroupIds().forEach { groupId ->
            if (dao.findImageById(groupId) != null) return@forEach
            val members = dao.findVisualGroupMembers(groupId)
            val newRepresentative = members.minByOrNull { it.id } ?: return@forEach
            members.forEach { member ->
                val newGroupId = if (member.id == newRepresentative.id) null else newRepresentative.id
                if (member.visualGroupId != newGroupId) {
                    dao.updateImage(member.copy(visualGroupId = newGroupId))
                }
            }
        }
    }

    /** Promotes a surviving group member when a representative image is deleted. */
    override suspend fun onImagesDeleted(images: List<CoinImageEntity>) {
        indexMutex.withLock { onImagesDeletedInternal(images) }
    }

    private suspend fun onImagesDeletedInternal(images: List<CoinImageEntity>) {
        if (images.isEmpty()) return
        val deletedIds = images.map { it.id }.toSet()
        val affectedGroups = images.map { it.visualGroupId ?: it.id }.toSet()
        affectedGroups.forEach { groupId ->
            val remaining = dao.findVisualGroupMembers(groupId).filter { it.id !in deletedIds }
            if (remaining.isEmpty()) return@forEach
            val newRepresentative = remaining.minByOrNull { it.id } ?: return@forEach
            remaining.forEach { member ->
                val newGroupId = if (member.id == newRepresentative.id) null else newRepresentative.id
                if (member.visualGroupId != newGroupId) {
                    dao.updateImage(member.copy(visualGroupId = newGroupId))
                }
            }
        }
    }

    /** Extracts a new image, matches it against representatives, and stores the results. */
    suspend fun indexAndMatch(imageId: Long) {
        indexMutex.withLock { indexAndMatchInternal(imageId) }
    }

    private suspend fun indexAndMatchInternal(imageId: Long) {
        val image = dao.findImageById(imageId) ?: return
        val queryFeatures = ensureFeature(image) ?: return
        val queryGroupId = image.visualGroupId ?: image.id
        val representatives = dao.findVisualRepresentatives().filter { candidate ->
            candidate.id != imageId && (candidate.visualGroupId ?: candidate.id) != queryGroupId
        }
        val candidates = representatives.mapNotNull { candidate ->
            val features = ensureFeature(candidate) ?: return@mapNotNull null
            MatchCandidate(candidate.id.toString(), features)
        }
        if (candidates.isEmpty()) return

        val results = matcher.matchAgainstAll(queryFeatures, candidates, thresholds)
        val matches = results.filter { it.result.isMatch }
        database.withTransaction {
            // Native matching can outlive the candidate snapshot; revalidate before writing.
            val currentImage = dao.findImageById(imageId) ?: return@withTransaction
            val currentRepresentatives = dao.findVisualRepresentatives()
            val matchedTargets = matches.mapNotNull { match ->
                val targetId = match.candidateId.toLongOrNull() ?: return@mapNotNull null
                val target = currentRepresentatives.firstOrNull { it.id == targetId }
                    ?: return@mapNotNull null
                dao.upsertMatchEdge(
                    VisualMatchEdgeEntity(
                        sourceImageId = imageId,
                        targetImageId = targetId,
                        score = match.result.confidence,
                        method = MATCH_METHOD,
                        createdAt = clock(),
                    ),
                )
                target
            }

            if (currentImage.visualGroupId != null) return@withTransaction
            val onlyTarget = matchedTargets.singleOrNull() ?: return@withTransaction
            dao.updateImage(
                currentImage.copy(visualGroupId = onlyTarget.visualGroupId ?: onlyTarget.id),
            )
        }
    }

    /**
     * Matches a processed draft without inserting its metadata or changing visual groups.
     * Only one representative per coin is returned, keeping the review list focused on coins.
     */
    override suspend fun matchPhoto(fileName: String): List<CoinMatchCandidate> {
        val representatives = dao.findVisualRepresentatives()
        if (representatives.isEmpty()) return emptyList()
        val queryFeatures = matcher.extractFeatures(storage.fileFor(fileName))
        val candidates = representatives.mapNotNull { candidate ->
            val features = ensureFeature(candidate) ?: return@mapNotNull null
            MatchCandidate(candidate.id.toString(), features)
        }
        if (candidates.isEmpty()) return emptyList()

        val results = matcher.matchAgainstAll(queryFeatures, candidates, thresholds)
        val reviewedMatches = mutableListOf<CoinMatchCandidate>()
        val seenCoinIds = mutableSetOf<Long>()
        for (match in results) {
            if (!match.result.isMatch) continue
            val targetId = match.candidateId.toLongOrNull() ?: continue
            val target = dao.findImageById(targetId) ?: continue
            if (!seenCoinIds.add(target.coinId)) continue
            val coin = coinDao.findCoinById(target.coinId) ?: continue
            val photos = coinDao.findImagesForCoin(target.coinId)
            reviewedMatches += CoinMatchCandidate(
                coin = coin.toDomain(),
                image = target.toDomain(),
                score = match.result.confidence,
                method = MATCH_METHOD,
                photoCount = photos.size,
            )
        }
        return reviewedMatches
    }

    /** Returns stored candidate edges without running the matcher again. */
    suspend fun getStoredMatches(imageId: Long): List<StoredVisualMatch> =
        dao.findMatchEdges(imageId).mapNotNull { edge ->
            val otherId = if (edge.sourceImageId == imageId) {
                edge.targetImageId
            } else {
                edge.sourceImageId
            }
            val other = dao.findImageById(otherId) ?: return@mapNotNull null
            StoredVisualMatch(
                imageId = otherId,
                fileName = other.fileName,
                score = edge.score,
                method = edge.method,
                visualGroupId = other.visualGroupId,
            )
        }

    /** Finds related images through group membership and stored edges, without matching files. */
    suspend fun getRelatedImages(imageId: Long): List<CoinImage> {
        val origin = dao.findImageById(imageId) ?: return emptyList()
        val related = linkedMapOf<Long, CoinImageEntity>()
        val visited = mutableSetOf(imageId)
        val queue = ArrayDeque<Long>()
        queue.add(imageId)

        suspend fun addWithGroup(image: CoinImageEntity) {
            val groupId = image.visualGroupId ?: image.id
            dao.findVisualGroupMembers(groupId).forEach { member ->
                if (member.id != imageId) related[member.id] = member
                if (visited.add(member.id)) queue.add(member.id)
            }
        }

        addWithGroup(origin)
        while (queue.isNotEmpty()) {
            val currentId = queue.removeFirst()
            dao.findMatchEdges(currentId).forEach { edge ->
                val otherId = if (edge.sourceImageId == currentId) {
                    edge.targetImageId
                } else {
                    edge.sourceImageId
                }
                if (visited.add(otherId)) {
                    val other = dao.findImageById(otherId) ?: return@forEach
                    addWithGroup(other)
                    queue.add(otherId)
                }
            }
        }
        return related.values.map { it.toDomain() }.sortedBy { it.id }
    }

    private suspend fun ensureFeature(image: CoinImageEntity): ExtractedImageFeatures? {
        return try {
            val existing = dao.findFeature(image.id)
            if (existing != null && existing.algorithmVersion == ImageFeatureMapper.ALGORITHM_VERSION) {
                try {
                    ImageFeatureMapper.toFeatures(existing)
                } catch (exception: Exception) {
                    // A current-version row can still contain truncated or corrupt data.
                    // Remove it so both this pass and the next backfill can rebuild it.
                    Log.w(TAG, "Discarding corrupt cached features for image ${image.id}", exception)
                    dao.deleteFeature(image.id)
                    extractAndCacheFeature(image)
                }
            } else {
                extractAndCacheFeature(image)
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (throwable: Throwable) {
            Log.w(TAG, "Could not extract features for image ${image.id}", throwable)
            null
        }
    }

    private suspend fun extractAndCacheFeature(image: CoinImageEntity): ExtractedImageFeatures {
        val features = matcher.extractFeatures(storage.fileFor(image.fileName))
        dao.upsertFeature(ImageFeatureMapper.toEntity(features, image.id, clock()))
        return features
    }

    private companion object {
        const val TAG = "CoinMatchingService"
        const val MATCH_METHOD = "ORB_RANSAC"
    }
}

/** Lazily creates one application-scope matcher for all ViewModel factories. */
object CoinMatchingServiceProvider {
    @Volatile
    private var instance: CoinMatchingService? = null

    fun getInstance(context: Context): CoinMatchingService = instance ?: synchronized(this) {
        instance ?: run {
            val appContext = context.applicationContext
            val service = CoinMatchingService(
                database = CoinDatabase.getInstance(appContext),
                storage = AndroidCoinImageStorage(appContext),
            )
            instance = service
            service.backfillMissingFeaturesAsync()
            service
        }
    }
}
