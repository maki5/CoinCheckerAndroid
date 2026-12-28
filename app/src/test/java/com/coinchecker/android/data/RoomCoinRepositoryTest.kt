package com.coinchecker.android.data

import com.coinchecker.android.data.local.CoinDao
import com.coinchecker.android.data.local.CoinEntity
import com.coinchecker.android.data.local.CoinImageEntity
import com.coinchecker.android.data.local.CoinImageGroupMember
import com.coinchecker.android.data.local.CoinMatchEdgeCoinIds
import com.coinchecker.android.data.local.CoinImageIndexer
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.CoinTitleRequiredException
import com.coinchecker.android.data.local.DuplicateCoinTitleException
import com.coinchecker.android.data.local.DuplicateCandidateProvider
import com.coinchecker.android.data.local.CoinTransactionRunner
import com.coinchecker.android.data.local.ImageFeatureEntity
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.local.VisualMatchDao
import com.coinchecker.android.data.local.VisualMatchEdgeEntity
import com.coinchecker.android.data.storage.CoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorageException
import com.coinchecker.android.data.storage.StoredCoinImage
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.domain.CoinDuplicateCandidate
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomCoinRepositoryTest {
    @Test
    fun `saved title and image can be read by a new repository instance`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)

        val saved = repository.addCoin(
            title = "  Weekend coin  ",
            imageUri = "content://photos/first",
        )
        val afterRestart = repository(dao, storage).getCoin(saved.coin.id)

        assertEquals(1, dao.coins.size)
        assertEquals("Weekend coin", saved.coin.title)
        assertEquals(saved.coin.title, afterRestart?.coin?.title)
        assertEquals(saved.images.single().fileName, afterRestart?.images?.single()?.fileName)
        assertEquals("content://photos/first", storage.temporaryUri)
    }

    @Test
    fun `blank titles are rejected without creating a coin`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())

        assertThrows(CoinTitleRequiredException::class.java) {
            runBlocking {
                repository.addCoin(title = " ", imageUri = "content://photos/no-title")
            }
        }
        assertTrue(dao.coins.isEmpty())

        val draft = repository.preparePhoto("content://photos/draft-no-title")
        assertThrows(CoinTitleRequiredException::class.java) {
            runBlocking { repository.savePhotoAsCoin(" ", draft) }
        }
        assertTrue(dao.coins.isEmpty())
    }

    @Test
    fun `duplicate titles are rejected without changing existing coins`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")

        assertThrows(DuplicateCoinTitleException::class.java) {
            runBlocking { repository.addCoin(" first ", "content://photos/duplicate") }
        }
        assertEquals(2, dao.coins.size)
        assertEquals("First", repository.getCoin(first.coin.id)?.coin?.title)
        assertEquals("Second", repository.getCoin(second.coin.id)?.coin?.title)

        assertThrows(DuplicateCoinTitleException::class.java) {
            runBlocking { repository.updateCoin(second.coin.id, "FIRST") }
        }
        assertEquals("Second", repository.getCoin(second.coin.id)?.coin?.title)
    }

    @Test
    fun `failed metadata write removes the newly stored image`() = runBlocking {
        val dao = FakeCoinDao().apply { failOnImageInsert = true }
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)

        assertThrows(CoinRepositoryException::class.java) {
            runBlocking {
                repository.addCoin("Title", "content://photos/broken")
            }
        }
        assertEquals(1, storage.deletedFiles.size)
    }

    @Test
    fun `invalid image does not create a coin record`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage().apply { failOnSave = true }
        val repository = repository(dao, storage)

        assertThrows(CoinImageStorageException::class.java) {
            runBlocking {
                repository.addCoin("Title", "content://photos/invalid")
            }
        }
        assertTrue(dao.coins.isEmpty())
    }

    @Test
    fun `coin pages use the requested limit and offset`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())
        repeat(3) { index ->
            repository.addCoin("Coin $index", "content://photos/$index")
        }

        val page = repository.getCoinsPage(limit = 2, offset = 1)

        assertEquals(listOf(2L, 1L), page.map { it.coin.id })
    }

    @Test
    fun `editing title preserves images and unrelated coins`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")

        val updated = repository.updateCoin(first.coin.id, "  Updated title  ")

        assertEquals("Updated title", updated?.coin?.title)
        assertEquals(first.images, updated?.images)
        assertEquals("Second", repository.getCoin(second.coin.id)?.coin?.title)
    }

    @Test
    fun `deleting a coin removes only its metadata and image files`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")

        assertTrue(repository.deleteCoin(first.coin.id))

        assertNull(repository.getCoin(first.coin.id))
        assertEquals("Second", repository.getCoin(second.coin.id)?.coin?.title)
        assertEquals(listOf(first.images.single().fileName), storage.deletedFiles)
        assertFalse(repository.deleteCoin(first.coin.id))
    }

    @Test
    fun `image cleanup failure does not undo a committed deletion`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage().apply { failOnDelete = true }
        val repository = repository(dao, storage)
        val saved = repository.addCoin("First", "content://photos/first")

        assertTrue(repository.deleteCoin(saved.coin.id))
        assertNull(repository.getCoin(saved.coin.id))
    }

    @Test
    fun `saved and deleted images notify the visual indexer`() = runBlocking {
        val indexer = FakeCoinImageIndexer()
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage(), indexer)
        val saved = repository.addCoin("First", "content://photos/first")

        assertEquals(listOf(saved.images.single().id), indexer.enqueuedImageIds)
        assertTrue(repository.deleteCoin(saved.coin.id))
        assertEquals(listOf(saved.images.single().id), indexer.deletedImageIds)
    }

    @Test
    fun `indexer failure does not undo a committed deletion`() = runBlocking {
        val indexer = FakeCoinImageIndexer().apply { failOnDelete = true }
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage(), indexer)
        val saved = repository.addCoin("First", "content://photos/first")

        assertTrue(repository.deleteCoin(saved.coin.id))
        assertNull(repository.getCoin(saved.coin.id))
    }

    @Test
    fun `photo draft is not collected until explicitly saved`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())

        val draft = repository.preparePhoto("content://photos/draft")

        assertTrue(dao.coins.isEmpty())
        assertTrue(dao.images.isEmpty())

        val saved = repository.savePhotoAsCoin("Title", draft)

        assertEquals(1, dao.coins.size)
        assertEquals(draft.fileName, saved.images.single().fileName)
    }

    @Test
    fun `confirmed attach adds a grouped image and edge to the existing coin`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage())
        val existing = repository.addCoin("Existing", "content://photos/existing")
        val draft = repository.preparePhoto("content://photos/new")
        val targetImage = existing.images.single()

        val attached = repository.attachPhotoToCoin(
            draft = draft,
            targetCoinId = existing.coin.id,
            confirmedMatch = ConfirmedVisualMatch(
                targetImageId = targetImage.id,
                score = 0.72f,
                method = "ORB_RANSAC",
            ),
        )

        assertEquals(1, dao.coins.size)
        assertEquals(2, attached?.images?.size)
        assertEquals("Existing", attached?.coin?.title)
        val newImage = requireNotNull(attached?.images?.first { it.fileName == draft.fileName })
        assertEquals(targetImage.id, newImage.visualGroupId)
        assertEquals(1, dao.matchEdges.size)
        assertEquals(newImage.id, dao.matchEdges.single().sourceImageId)
        assertEquals(targetImage.id, dao.matchEdges.single().targetImageId)
    }

    @Test
    fun `discarding a draft leaves collection rows untouched`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val existing = repository.addCoin("Existing", "content://photos/existing")
        val draft = repository.preparePhoto("content://photos/new")

        repository.discardPhoto(draft)

        assertEquals(1, dao.coins.size)
        assertEquals(existing.coin.id, dao.coins.keys.single())
        assertEquals(listOf(draft.fileName), storage.deletedFiles)
        assertEquals("content://photos/new", storage.temporaryUri)
    }

    @Test
    fun `attach with a missing target leaves the draft available`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val existing = repository.addCoin("Existing", "content://photos/existing")
        val draft = repository.preparePhoto("content://photos/new")

        val result = repository.attachPhotoToCoin(
            draft = draft,
            targetCoinId = 999L,
            confirmedMatch = ConfirmedVisualMatch(
                targetImageId = existing.images.single().id,
                score = 0.5f,
                method = "ORB_RANSAC",
            ),
        )

        assertNull(result)
        assertEquals(1, dao.coins.size)
        assertTrue(storage.deletedFiles.isEmpty())
    }

    @Test
    fun `deleting one photo preserves its coin and other photos`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val indexer = FakeCoinImageIndexer()
        val repository = repository(dao, storage, indexer)
        val saved = repository.addCoin("Existing", "content://photos/existing")
        val draft = repository.preparePhoto("content://photos/new")
        val attached = requireNotNull(
            repository.attachPhotoToCoin(
                draft = draft,
                targetCoinId = saved.coin.id,
                confirmedMatch = ConfirmedVisualMatch(
                    targetImageId = saved.images.single().id,
                    score = 0.9f,
                    method = "ORB_RANSAC",
                ),
            ),
        )
        val deleted = attached.images.first { it.fileName == draft.fileName }
        val remaining = attached.images.first { it.id != deleted.id }

        assertTrue(repository.deleteCoinImage(saved.coin.id, deleted.id))

        val after = requireNotNull(repository.getCoin(saved.coin.id))
        assertEquals(saved.coin.id, after.coin.id)
        assertEquals(listOf(remaining.id), after.images.map { it.id })
        assertEquals(listOf(deleted.fileName), storage.deletedFiles)
        assertEquals(listOf(deleted.id), indexer.deletedImageIds)
    }

    @Test
    fun `deleting the last photo removes the empty coin entry`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val saved = repository.addCoin("Only photo", "content://photos/only")

        assertTrue(repository.deleteCoinImage(saved.coin.id, saved.images.single().id))

        assertNull(repository.getCoin(saved.coin.id))
        assertTrue(dao.coins.isEmpty())
        assertEquals(listOf(saved.images.single().fileName), storage.deletedFiles)
    }

    @Test
    fun `photo deletion rejects an image owned by another coin`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")

        assertFalse(repository.deleteCoinImage(first.coin.id, second.images.single().id))

        assertEquals(2, dao.coins.size)
        assertEquals(2, dao.images.size)
        assertTrue(storage.deletedFiles.isEmpty())
    }

    @Test
    fun `photo deletion preserves a file referenced by another coin`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = repository(dao, storage)
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")
        val secondEntity = dao.images.values.single { it.coinId == second.coin.id }
        dao.images[secondEntity.id] = secondEntity.copy(fileName = first.images.single().fileName)

        assertTrue(repository.deleteCoinImage(first.coin.id, first.images.single().id))

        assertTrue(storage.deletedFiles.isEmpty())
        assertEquals(second.coin.id, requireNotNull(repository.getCoin(second.coin.id)).coin.id)
    }

    @Test
    fun `deleting a group representative promotes a surviving photo`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val visualMatchDao = FakeVisualMatchDao(dao)
        val repository = repository(dao, storage, visualMatchDao = visualMatchDao)
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")
        val firstEntity = dao.images.values.single { it.coinId == first.coin.id }
        val secondEntity = dao.images.values.single { it.coinId == second.coin.id }
        dao.images[secondEntity.id] = secondEntity.copy(visualGroupId = firstEntity.id)

        assertTrue(repository.deleteCoinImage(first.coin.id, firstEntity.id))

        assertNull(repository.getCoin(first.coin.id))
        assertEquals(second.coin.id, requireNotNull(repository.getCoin(second.coin.id)).coin.id)
        assertNull(dao.images[secondEntity.id]?.visualGroupId)
    }

    @Test
    fun `cancellation preserves a draft referenced by a surviving row`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val repository = RoomCoinRepository(
            dao = dao,
            storage = storage,
            transactionRunner = CancelAfterBlockTransactionRunner(),
            clock = { 1_000L },
        )
        val draft = repository.preparePhoto("content://photos/cancelled")

        assertThrows(CancellationException::class.java) {
            runBlocking { repository.savePhotoAsCoin("Title", draft) }
        }

        assertEquals(1, dao.images.size)
        assertTrue(storage.deletedFiles.isEmpty())
    }

    @Test
    fun `coin pages reject invalid limits and offsets`() = runBlocking {
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage())

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.getCoinsPage(limit = 0, offset = 0) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.getCoinsPage(limit = 1, offset = -1) }
        }
        Unit
    }

    @Test
    fun `large collections preserve pagination with batched image reads`() = runBlocking {
        val repository = repository(FakeCoinDao(), FakeCoinImageStorage())
        repeat(250) { index ->
            repository.addCoin("Coin $index", "content://photos/$index")
        }

        val page = repository.getCoinsPage(limit = 20, offset = 200)

        assertEquals(20, page.size)
        assertEquals(50L, page.first().coin.id)
        assertEquals(31L, page.last().coin.id)
        assertEquals(250, repository.getCoins().size)
    }

    @Test
    fun `large page reads chunk coin ids for SQLite variable limits`() = runBlocking {
        val dao = FakeCoinDao()
        repeat(1_001) { index ->
            val coinId = dao.insertCoin(CoinEntity(title = "Coin $index", createdAt = index.toLong()))
            dao.insertCoinImage(
                CoinImageEntity(
                    coinId = coinId,
                    fileName = "image_$index.jpg",
                    width = 1,
                    height = 1,
                    createdAt = index.toLong(),
                ),
            )
        }
        val repository = repository(dao, FakeCoinImageStorage())

        val page = repository.getCoinsPage(limit = 1_000, offset = 0)

        assertEquals(1_000, page.size)
        assertEquals(900, dao.maxImageQueryBatchSize)
    }

    @Test
    fun `stored match edges retain their score and method`() = runBlocking {
        val dao = FakeCoinDao()
        val repository = repository(dao, FakeCoinImageStorage(), visualMatchDao = FakeVisualMatchDao(dao))
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")
        dao.matchEdges += VisualMatchEdgeEntity(
            sourceImageId = first.images.single().id,
            targetImageId = second.images.single().id,
            score = 0.73f,
            method = "ORB_RANSAC",
            createdAt = 1_000L,
        )

        val candidate = repository.getDuplicateCandidates().single()

        assertEquals(0.73f, candidate.score)
        assertEquals("ORB_RANSAC", candidate.method)
        assertEquals(first.images.single().id, candidate.sourceImage.id)
        assertEquals(second.images.single().id, candidate.targetImage.id)
    }

    @Test
    fun `collection summary uses stored edges without fresh matching`() = runBlocking {
        val dao = FakeCoinDao()
        val storage = FakeCoinImageStorage()
        val provider = object : DuplicateCandidateProvider {
            override suspend fun getDuplicateCandidates(): List<CoinDuplicateCandidate> {
                throw AssertionError("Fresh matching must not run for a summary")
            }
        }
        val repository = repository(
            dao = dao,
            storage = storage,
            visualMatchDao = FakeVisualMatchDao(dao),
            duplicateCandidateProvider = provider,
        )
        val first = repository.addCoin("First", "content://photos/first")
        val second = repository.addCoin("Second", "content://photos/second")
        dao.matchEdges += VisualMatchEdgeEntity(
            sourceImageId = first.images.single().id,
            targetImageId = second.images.single().id,
            score = 0.8f,
            method = "ORB_RANSAC",
            createdAt = 1_000L,
        )

        dao.failOnFullCollectionRead = true
        val summary = repository.getCollectionSummary()

        assertEquals(2, summary.totalCoinCount)
        assertEquals(1, summary.uniqueTokenCount)
    }

    private fun repository(
        dao: CoinDao,
        storage: CoinImageStorage,
        imageIndexer: CoinImageIndexer? = null,
        visualMatchDao: VisualMatchDao? = null,
        duplicateCandidateProvider: DuplicateCandidateProvider? = null,
    ) = RoomCoinRepository(
        dao = dao,
        storage = storage,
        transactionRunner = DirectTransactionRunner(),
        clock = { 1_000L },
        imageIndexer = imageIndexer,
        visualMatchDao = visualMatchDao,
        duplicateCandidateProvider = duplicateCandidateProvider,
    )

    private class DirectTransactionRunner : CoinTransactionRunner {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    }

    private class CancelAfterBlockTransactionRunner : CoinTransactionRunner {
        override suspend fun <T> run(block: suspend () -> T): T {
            block()
            throw CancellationException("cancelled after block")
        }
    }

    private class FakeCoinDao : CoinDao {
        val coins = mutableMapOf<Long, CoinEntity>()
        val images = mutableMapOf<Long, CoinImageEntity>()
        val matchEdges = mutableListOf<VisualMatchEdgeEntity>()
        var failOnImageInsert = false
        var failOnFullCollectionRead = false
        var maxImageQueryBatchSize = 0
        private var nextCoinId = 1L
        private var nextImageId = 1L

        override suspend fun insertCoin(coin: CoinEntity): Long {
            val id = nextCoinId++
            coins[id] = coin.copy(id = id)
            return id
        }

        override suspend fun insertCoinImage(image: CoinImageEntity): Long {
            if (failOnImageInsert) throw CoinRepositoryException("insert failed")
            val id = nextImageId++
            images[id] = image.copy(id = id)
            return id
        }

        override suspend fun insertMatchEdge(edge: VisualMatchEdgeEntity) {
            matchEdges.removeAll { it.sourceImageId == edge.sourceImageId && it.targetImageId == edge.targetImageId }
            matchEdges += edge
        }

        override suspend fun updateCoin(coin: CoinEntity): Int {
            if (!coins.containsKey(coin.id)) return 0
            coins[coin.id] = coin
            return 1
        }

        override suspend fun deleteCoin(coinId: Long): Int {
            if (coins.remove(coinId) == null) return 0
            images.keys.toList().forEach { imageId ->
                if (images[imageId]?.coinId == coinId) {
                    images.remove(imageId)
                    matchEdges.removeAll { it.sourceImageId == imageId || it.targetImageId == imageId }
                }
            }
            return 1
        }

        override suspend fun deleteCoinImage(imageId: Long): Int {
            if (images.remove(imageId) == null) return 0
            matchEdges.removeAll { it.sourceImageId == imageId || it.targetImageId == imageId }
            return 1
        }

        override suspend fun findCoinById(coinId: Long): CoinEntity? = coins[coinId]

        override suspend fun findCoins(): List<CoinEntity> {
            if (failOnFullCollectionRead) throw AssertionError("Full coin read is not allowed")
            return coins.values.sortedWith(
                compareByDescending<CoinEntity> { it.createdAt }.thenByDescending { it.id },
            )
        }

        override suspend fun findCoinIds(): List<Long> = coins.keys.sorted()

        override suspend fun findImageGroupMembers(): List<CoinImageGroupMember> =
            images.values.map { CoinImageGroupMember(it.id, it.coinId, it.visualGroupId) }

        override suspend fun findMatchEdgeCoinIds(): List<CoinMatchEdgeCoinIds> =
            matchEdges.mapNotNull { edge ->
                val source = images[edge.sourceImageId] ?: return@mapNotNull null
                val target = images[edge.targetImageId] ?: return@mapNotNull null
                CoinMatchEdgeCoinIds(source.coinId, target.coinId)
            }

        override suspend fun findCoinsPage(limit: Int, offset: Int): List<CoinEntity> =
            findCoins().drop(offset).take(limit)

        override suspend fun findImagesForCoin(coinId: Long): List<CoinImageEntity> =
            images.values.filter { it.coinId == coinId }
                .sortedWith(compareBy<CoinImageEntity> { it.createdAt }.thenBy { it.id })

        override suspend fun findAllImages(): List<CoinImageEntity> {
            if (failOnFullCollectionRead) throw AssertionError("Full image read is not allowed")
            return images.values.sortedWith(
                compareBy<CoinImageEntity> { it.coinId }.thenBy { it.createdAt }.thenBy { it.id },
            )
        }

        override suspend fun findImagesForCoins(coinIds: List<Long>): List<CoinImageEntity> {
            maxImageQueryBatchSize = maxOf(maxImageQueryBatchSize, coinIds.size)
            return images.values.filter { it.coinId in coinIds }.sortedWith(
                compareBy<CoinImageEntity> { it.coinId }.thenBy { it.createdAt }.thenBy { it.id },
            )
        }

        override suspend fun findImageById(imageId: Long): CoinImageEntity? = images[imageId]

        override suspend fun findImageByFileName(fileName: String): CoinImageEntity? =
            images.values.firstOrNull { it.fileName == fileName }
    }

    private class FakeVisualMatchDao(
        private val coinDao: FakeCoinDao,
    ) : VisualMatchDao {
        override suspend fun findImageById(imageId: Long): CoinImageEntity? =
            coinDao.findImageById(imageId)

        override suspend fun findVisualRepresentatives(): List<CoinImageEntity> =
            coinDao.images.values.filter { it.visualGroupId == null }.sortedBy { it.id }

        override suspend fun findVisualGroupMembers(groupId: Long): List<CoinImageEntity> =
            coinDao.images.values.filter { it.id == groupId || it.visualGroupId == groupId }
                .sortedBy { it.id }

        override suspend fun findVisualGroupIds(): List<Long> =
            coinDao.images.values.mapNotNull { it.visualGroupId }.distinct()

        override suspend fun updateImage(image: CoinImageEntity): Int {
            if (!coinDao.images.containsKey(image.id)) return 0
            coinDao.images[image.id] = image
            return 1
        }

        override suspend fun upsertMatchEdge(edge: VisualMatchEdgeEntity) {
            coinDao.insertMatchEdge(edge)
        }

        override suspend fun findMatchEdges(imageId: Long): List<VisualMatchEdgeEntity> =
            coinDao.matchEdges.filter { it.sourceImageId == imageId || it.targetImageId == imageId }

        override suspend fun findAllMatchEdges(): List<VisualMatchEdgeEntity> =
            coinDao.matchEdges.toList()

        override suspend fun deleteMatchEdges(imageId: Long) {
            coinDao.matchEdges.removeAll { it.sourceImageId == imageId || it.targetImageId == imageId }
        }

        override suspend fun findFeature(imageId: Long): ImageFeatureEntity? = null

        override suspend fun deleteFeature(imageId: Long) = Unit

        override suspend fun upsertFeature(feature: ImageFeatureEntity) = Unit

        override suspend fun findImagesNeedingFeatures(algorithmVersion: Int): List<CoinImageEntity> =
            emptyList()

        override suspend fun findFeatures(algorithmVersion: Int): List<ImageFeatureEntity> =
            emptyList()
    }

    private class FakeCoinImageIndexer : CoinImageIndexer {
        val enqueuedImageIds = mutableListOf<Long>()
        val deletedImageIds = mutableListOf<Long>()
        var failOnDelete = false

        override fun enqueueImage(imageId: Long) {
            enqueuedImageIds += imageId
        }

        override suspend fun onImagesDeleted(images: List<CoinImageEntity>) {
            if (failOnDelete) throw IllegalStateException("indexer failed")
            deletedImageIds += images.map { it.id }
        }
    }

    private class FakeCoinImageStorage : CoinImageStorage {
        val deletedFiles = mutableListOf<String>()
        var temporaryUri: String? = null
        var failOnSave = false
        var failOnDelete = false
        private var nextImageId = 1

        override suspend fun save(imageUri: String): StoredCoinImage {
            if (failOnSave) throw CoinImageStorageException("invalid image")
            return StoredCoinImage("image_${nextImageId++}.jpg", 640, 480)
        }

        override suspend fun delete(fileName: String) {
            if (failOnDelete) throw CoinImageStorageException("delete failed")
            deletedFiles += fileName
        }

        override suspend fun deleteTemporary(imageUri: String) {
            temporaryUri = imageUri
        }

        override fun fileFor(fileName: String): File = File(fileName)
    }
}
