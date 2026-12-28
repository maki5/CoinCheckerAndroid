package com.coinchecker.android.ui.add

import com.coinchecker.android.data.InMemoryCoinRepository
import com.coinchecker.android.data.matching.CoinMatchCandidate
import com.coinchecker.android.data.matching.CoinMatchingServiceApi
import com.coinchecker.android.data.matching.StoredVisualMatch
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinWithImages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddCoinViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `matching does not save and no-match allows an explicit add`() = runTest {
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())

        viewModel.selectImage("content://photos/first")
        runCurrent()

        assertEquals(MatchingUiStatus.COMPLETED, viewModel.uiState.value.matchStatus)
        assertTrue(viewModel.uiState.value.matches.isEmpty())
        assertNotNull(viewModel.uiState.value.photoDraft)
        assertTrue(repository.getCoins().isEmpty())

        viewModel.updateTitle("First coin")
        viewModel.saveCoin()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.getCoins().size)
    }

    @Test
    fun `candidate identity metadata and confidence are exposed without saving`() = runTest {
        val candidate = candidate(score = 0.97f)
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(listOf(candidate)))

        viewModel.selectImage("content://photos/first")
        runCurrent()

        assertEquals(listOf(candidate), viewModel.uiState.value.matches)
        assertEquals("German 2 EUR", viewModel.uiState.value.matches.single().coin.title)
        assertEquals(2, viewModel.uiState.value.matches.single().photoCount)
        assertTrue(repository.getCoins().isEmpty())
    }

    @Test
    fun `multiple candidates remain pending review`() = runTest {
        val candidates = listOf(
            candidate(coinId = 7L, imageId = 70L),
            candidate(coinId = 8L, imageId = 80L),
        )
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(candidates))

        viewModel.selectImage("content://photos/first")
        runCurrent()

        assertEquals(candidates, viewModel.uiState.value.matches)
        assertFalse(viewModel.uiState.value.canSaveSeparately)
        assertTrue(repository.getCoins().isEmpty())
    }

    @Test
    fun `matching failure keeps the photo pending and does not save`() = runTest {
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(fail = true))

        viewModel.selectImage("content://photos/first")
        runCurrent()

        assertEquals(MatchingUiStatus.FAILED, viewModel.uiState.value.matchStatus)
        assertNotNull(viewModel.uiState.value.photoDraft)
        assertNull(viewModel.uiState.value.error)
        assertTrue(repository.getCoins().isEmpty())
        assertFalse(viewModel.uiState.value.canSaveSeparately)
    }

    @Test
    fun `non-exact match requires confirmation before attaching`() = runTest {
        val existing = existingCoin()
        val candidate = candidate(score = 0.70f, coinId = existing.coin.id, imageId = existing.images.single().id)
        val repository = InMemoryCoinRepository(listOf(existing))
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(listOf(candidate)))
        viewModel.selectImage("content://photos/first")
        runCurrent()

        viewModel.attachToCoin(candidate)

        assertEquals(candidate, viewModel.uiState.value.pendingCandidate)
        assertEquals(1, repository.getCoin(existing.coin.id)?.images?.size)
        assertFalse(viewModel.uiState.value.isSaved)

        viewModel.confirmPendingAttach()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.getCoins().size)
        assertEquals(2, repository.getCoin(existing.coin.id)?.images?.size)
        assertEquals(1, repository.confirmedMatches.size)
    }

    @Test
    fun `exact match attaches after the explicit attach action`() = runTest {
        val existing = existingCoin()
        val candidate = candidate(score = 0.97f, coinId = existing.coin.id, imageId = existing.images.single().id)
        val repository = InMemoryCoinRepository(listOf(existing))
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(listOf(candidate)))
        viewModel.selectImage("content://photos/first")
        runCurrent()

        viewModel.attachToCoin(candidate)
        runCurrent()

        assertNull(viewModel.uiState.value.pendingCandidate)
        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(2, repository.getCoin(existing.coin.id)?.images?.size)
    }

    @Test
    fun `rejecting candidates offers separate save without changing the existing coin`() = runTest {
        val existing = existingCoin()
        val candidate = candidate(coinId = existing.coin.id, imageId = existing.images.single().id)
        val repository = InMemoryCoinRepository(listOf(existing))
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(listOf(candidate)))
        viewModel.selectImage("content://photos/first")
        runCurrent()

        viewModel.rejectMatches()

        assertTrue(viewModel.uiState.value.matchesRejected)
        assertTrue(viewModel.uiState.value.canSaveSeparately)
        assertEquals(1, repository.getCoin(existing.coin.id)?.images?.size)

        viewModel.updateTitle("Separate coin")
        viewModel.saveCoin()
        runCurrent()

        assertEquals(2, repository.getCoins().size)
        assertEquals(1, repository.getCoin(existing.coin.id)?.images?.size)
    }

    @Test
    fun `discard removes only the pending photo`() = runTest {
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService(listOf(candidate())))
        viewModel.selectImage("content://photos/first")
        runCurrent()

        viewModel.discardPhoto()
        runCurrent()

        assertTrue(repository.getCoins().isEmpty())
        assertEquals(1, repository.discardedDrafts.size)
        assertEquals("content://photos/first", repository.discardedTemporaryUris.single())
        assertNull(viewModel.uiState.value.selectedImageUri)
        assertNull(viewModel.uiState.value.photoDraft)
    }

    @Test
    fun `discard cannot interrupt an in-flight separate save`() = runTest {
        val repository = InMemoryCoinRepository()
        val saveGate = CompletableDeferred<Unit>()
        repository.beforeSaveDraft = { saveGate.await() }
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())
        viewModel.selectImage("content://photos/first")
        runCurrent()
        viewModel.updateTitle("Pending coin")
        viewModel.saveCoin()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaving)
        viewModel.discardPhoto()

        assertTrue(viewModel.uiState.value.isSaving)
        assertNotNull(viewModel.uiState.value.photoDraft)
        assertTrue(repository.getCoins().isEmpty())

        saveGate.complete(Unit)
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.getCoins().size)
    }

    @Test
    fun `discard waits for active matching before cleaning the draft`() = runTest {
        val matchGate = CompletableDeferred<Unit>()
        val repository = InMemoryCoinRepository()
        val matchingService = FakeMatchingService(
            beforeMatch = {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    matchGate.await()
                }
            },
        )
        val viewModel = AddCoinViewModel(repository, matchingService)
        viewModel.selectImage("content://photos/first")
        runCurrent()

        viewModel.discardPhoto()
        runCurrent()

        assertTrue(repository.discardedDrafts.isEmpty())

        matchGate.complete(Unit)
        runCurrent()

        assertEquals(1, repository.discardedDrafts.size)
    }

    @Test
    fun `camera permission and capture errors leave the photo flow recoverable`() = runTest {
        val viewModel = AddCoinViewModel(InMemoryCoinRepository(), FakeMatchingService())

        viewModel.showCamera()
        viewModel.onCameraPermissionDenied()

        assertEquals(AddCoinError.CAMERA_PERMISSION_DENIED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isCameraVisible)

        viewModel.onCameraError()

        assertEquals(AddCoinError.CAMERA_ERROR, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isCameraVisible)
    }

    @Test
    fun `failed separate save keeps the draft available for retry`() = runTest {
        val repository = InMemoryCoinRepository().apply { failOnSaveDraft = true }
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())
        viewModel.selectImage("content://photos/retry")
        runCurrent()

        viewModel.updateTitle("Retry coin")
        viewModel.saveCoin()
        runCurrent()

        assertEquals(AddCoinError.SAVE_FAILED, viewModel.uiState.value.error)
        assertNotNull(viewModel.uiState.value.photoDraft)
        assertFalse(viewModel.uiState.value.isSaving)
        assertTrue(repository.getCoins().isEmpty())

        repository.failOnSaveDraft = false
        viewModel.saveCoin()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.getCoins().size)
    }

    @Test
    fun `selecting a new photo cleans up the superseded draft`() = runTest {
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())
        viewModel.selectImage("content://photos/first")
        runCurrent()

        viewModel.selectImage("content://photos/second")
        runCurrent()

        assertEquals(1, repository.discardedDrafts.size)
        assertEquals("content://photos/second", viewModel.uiState.value.selectedImageUri)
        assertNotNull(viewModel.uiState.value.photoDraft)
    }

    @Test
    fun `blank title keeps the draft available and shows a required error`() = runTest {
        val repository = InMemoryCoinRepository()
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())
        viewModel.selectImage("content://photos/blank-title")
        runCurrent()

        viewModel.saveCoin()
        runCurrent()

        assertEquals(AddCoinError.TITLE_REQUIRED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSaved)
        assertNotNull(viewModel.uiState.value.photoDraft)
        assertTrue(repository.getCoins().isEmpty())

        viewModel.updateTitle("Valid title")
        viewModel.saveCoin()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.getCoins().size)
    }

    @Test
    fun `duplicate title preserves the draft and existing collection entry`() = runTest {
        val existing = existingCoin()
        val repository = InMemoryCoinRepository(listOf(existing))
        val viewModel = AddCoinViewModel(repository, FakeMatchingService())
        viewModel.selectImage("content://photos/duplicate-title")
        runCurrent()
        viewModel.updateTitle(existing.coin.title)

        viewModel.saveCoin()
        runCurrent()

        assertEquals(AddCoinError.DUPLICATE_TITLE, viewModel.uiState.value.error)
        assertNotNull(viewModel.uiState.value.photoDraft)
        assertEquals(1, repository.getCoins().size)
        assertEquals(1, repository.getCoin(existing.coin.id)?.images?.size)

        viewModel.updateTitle("Unique title")
        viewModel.saveCoin()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(2, repository.getCoins().size)
    }

    private fun candidate(
        score: Float = 0.97f,
        coinId: Long = 7L,
        imageId: Long = 70L,
    ) = CoinMatchCandidate(
        coin = Coin(id = coinId, title = "German 2 EUR", createdAt = 1L),
        image = CoinImage(
            id = imageId,
            coinId = coinId,
            fileName = "candidate.jpg",
            width = 1,
            height = 1,
            createdAt = 1L,
            visualGroupId = 1L,
        ),
        score = score,
        method = "ORB_RANSAC",
        photoCount = 2,
    )

    private fun existingCoin() = CoinWithImages(
        coin = Coin(id = 7L, title = "Existing coin", createdAt = 1L),
        images = listOf(
            CoinImage(
                id = 70L,
                coinId = 7L,
                fileName = "existing.jpg",
                width = 1,
                height = 1,
                createdAt = 1L,
            ),
        ),
    )

    private class FakeMatchingService(
        private val matches: List<CoinMatchCandidate> = emptyList(),
        private val fail: Boolean = false,
        private val beforeMatch: (suspend () -> Unit)? = null,
    ) : CoinMatchingServiceApi {
        override fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>> =
            CompletableDeferred(emptyList())

        override suspend fun matchPhoto(fileName: String): List<CoinMatchCandidate> {
            beforeMatch?.invoke()
            if (fail) throw IllegalStateException("matching failed")
            return matches
        }

        override fun matchPhotoAsync(fileName: String): Deferred<List<CoinMatchCandidate>> {
            val result = CompletableDeferred<List<CoinMatchCandidate>>()
            if (fail) {
                result.completeExceptionally(IllegalStateException("matching failed"))
            } else {
                result.complete(matches)
            }
            return result
        }
    }
}
