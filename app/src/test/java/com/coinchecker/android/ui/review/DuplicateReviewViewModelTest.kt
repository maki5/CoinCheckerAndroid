package com.coinchecker.android.ui.review

import com.coinchecker.android.data.InMemoryCoinRepository
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinWithImages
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DuplicateReviewViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `keep separate dismisses only the review presentation`() = runTest {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(id = 1, imageId = 11, groupId = 100),
                coin(id = 2, imageId = 21, groupId = 100),
                coin(id = 3, imageId = 31, groupId = 200),
            ),
        )
        val viewModel = DuplicateReviewViewModel(coinId = 1, repository = repository)
        runCurrent()

        val candidate = viewModel.uiState.value.candidates.single()
        viewModel.keepSeparate(candidate)

        assertTrue(viewModel.uiState.value.candidates.isEmpty())
        assertEquals(3, repository.getCoins().size)
        assertEquals(1, repository.getDuplicateCandidates().size)
    }

    @Test
    fun `load failure can be retried without losing the collection`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(id = 1, imageId = 11)))
        repository.failOnGetCoins = true
        val viewModel = DuplicateReviewViewModel(coinId = 1, repository = repository)
        runCurrent()

        assertTrue(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isLoading)

        repository.failOnGetCoins = false
        viewModel.load()
        runCurrent()

        assertFalse(viewModel.uiState.value.hasError)
        assertEquals(1L, viewModel.uiState.value.coin?.coin?.id)
    }

    private fun coin(id: Long, imageId: Long, groupId: Long? = null) = CoinWithImages(
        coin = Coin(id = id, notes = "Coin $id", createdAt = id),
        images = listOf(
            CoinImage(
                id = imageId,
                coinId = id,
                fileName = "image_$imageId.jpg",
                width = 1,
                height = 1,
                createdAt = id,
                visualGroupId = groupId,
            ),
        ),
    )
}
