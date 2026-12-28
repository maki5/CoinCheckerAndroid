package com.coinchecker.android.ui.main

import com.coinchecker.android.data.InMemoryCoinRepository
import com.coinchecker.android.domain.Coin
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinWithImages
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
class MainViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `MainUiState default title is CoinChecker`() {
        assertEquals("CoinChecker", MainUiState().title)
    }

    @Test
    fun `MainViewModel initial uiState has default title CoinChecker`() {
        val viewModel = MainViewModel()
        assertEquals("CoinChecker", viewModel.uiState.value.title)
    }

    @Test
    fun `loads the first page and appends the next page`() {
        val repository = InMemoryCoinRepository((1L..21L).map(::coin))
        val viewModel = MainViewModel(repository)

        viewModel.loadCoins()

        assertEquals(20, viewModel.uiState.value.coins.size)
        assertTrue(viewModel.uiState.value.canLoadMore)
        assertFalse(viewModel.uiState.value.isLoading)

        viewModel.loadNextPage()

        assertEquals(21, viewModel.uiState.value.coins.size)
        assertFalse(viewModel.uiState.value.canLoadMore)
        assertEquals(listOf(21 to 0, 21 to 20), repository.pageRequests)

        viewModel.loadNextPage()
        assertEquals(2, repository.pageRequests.size)
    }

    @Test
    fun `refresh retains loaded pages and includes newly saved coins`() = runTest {
        val repository = InMemoryCoinRepository((1L..25L).map(::coin))
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()
        viewModel.loadNextPage()
        assertEquals(25, viewModel.uiState.value.coins.size)

        repository.addCoin("New coin", "content://photos/new")
        viewModel.loadCoins()

        assertEquals(25, viewModel.uiState.value.coins.size)
        assertEquals("New coin", viewModel.uiState.value.coins.first().coin.title)
        assertEquals(26 to 0, repository.pageRequests.last())
    }

    @Test
    fun `failed initial load exposes an error state`() {
        val repository = InMemoryCoinRepository().apply { failOnGetCoins = true }
        val viewModel = MainViewModel(repository)

        viewModel.loadCoins()

        assertTrue(viewModel.uiState.value.hasError)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `successful next page clears a refresh error`() = runTest {
        val repository = InMemoryCoinRepository((1L..21L).map(::coin))
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()
        repository.failOnGetCoins = true
        viewModel.loadCoins()
        assertTrue(viewModel.uiState.value.hasError)
        assertEquals(20, viewModel.uiState.value.coins.size)

        repository.failOnGetCoins = false
        viewModel.loadNextPage()

        assertFalse(viewModel.uiState.value.hasError)
        assertEquals(21, viewModel.uiState.value.coins.size)
    }

    private fun coin(id: Long): CoinWithImages = CoinWithImages(
        coin = Coin(
            id = id,
            title = "Coin $id",
            createdAt = id,
        ),
        images = listOf(
            CoinImage(
                id = id,
                coinId = id,
                fileName = "image_$id.jpg",
                width = 1,
                height = 1,
                createdAt = id,
            ),
        ),
    )
}
