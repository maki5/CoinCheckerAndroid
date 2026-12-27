package com.coinchecker.android.ui.add

import com.coinchecker.android.data.InMemoryCoinRepository
import com.coinchecker.android.data.matching.CoinMatchingServiceApi
import com.coinchecker.android.data.matching.StoredVisualMatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `completed comparison with no matches is visible in state`() = runTest {
        val matchingService = FakeMatchingService()
        val viewModel = AddCoinViewModel(InMemoryCoinRepository(), matchingService)

        viewModel.selectImage("content://photos/first")
        viewModel.saveCoin()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(MatchingUiStatus.COMPLETED, viewModel.uiState.value.matchStatus)
        assertTrue(viewModel.uiState.value.matches.isEmpty())
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun `match candidates and confidence are exposed in state`() = runTest {
        val candidate = StoredVisualMatch(
            imageId = 7L,
            fileName = "candidate.jpg",
            score = 0.97f,
            method = "ORB_RANSAC",
            visualGroupId = 1L,
        )
        val matchingService = FakeMatchingService(listOf(candidate))
        val viewModel = AddCoinViewModel(InMemoryCoinRepository(), matchingService)

        viewModel.selectImage("content://photos/first")
        viewModel.saveCoin()

        assertEquals(MatchingUiStatus.COMPLETED, viewModel.uiState.value.matchStatus)
        assertEquals(listOf(candidate), viewModel.uiState.value.matches)
    }

    @Test
    fun `comparison failure does not report a coin save failure`() = runTest {
        val matchingService = FakeMatchingService(fail = true)
        val viewModel = AddCoinViewModel(InMemoryCoinRepository(), matchingService)

        viewModel.selectImage("content://photos/first")
        viewModel.saveCoin()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(MatchingUiStatus.FAILED, viewModel.uiState.value.matchStatus)
        assertEquals(null, viewModel.uiState.value.error)
    }

    private class FakeMatchingService(
        private val matches: List<StoredVisualMatch> = emptyList(),
        private val fail: Boolean = false,
    ) : CoinMatchingServiceApi {
        override fun matchAsync(imageId: Long): Deferred<List<StoredVisualMatch>> {
            val result = CompletableDeferred<List<StoredVisualMatch>>()
            if (fail) {
                result.completeExceptionally(IllegalStateException("matching failed"))
            } else {
                result.complete(matches)
            }
            return result
        }
    }
}
