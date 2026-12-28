package com.coinchecker.android.ui.detail

import com.coinchecker.android.data.InMemoryCoinRepository
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinRepositoryException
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoinDetailViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `loads a coin and saves edited notes`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(1L, "Before")))
        val viewModel = CoinDetailViewModel(1L, repository)

        assertEquals("Before", viewModel.uiState.value.notes)
        viewModel.updateNotes("  After  ")
        viewModel.saveNotes()

        assertEquals("After", viewModel.uiState.value.coin?.coin?.notes)
        assertEquals("After", repository.getCoin(1L)?.coin?.notes)
        assertTrue(viewModel.uiState.value.isSaved)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun `missing coin exposes not found state`() = runTest {
        val viewModel = CoinDetailViewModel(99L, InMemoryCoinRepository())

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(CoinDetailError.NOT_FOUND, viewModel.uiState.value.error)
        assertNull(viewModel.uiState.value.coin)
    }

    @Test
    fun `deleting a coin marks it deleted`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(1L, "Notes")))
        val viewModel = CoinDetailViewModel(1L, repository)

        viewModel.deleteCoin()

        assertTrue(viewModel.uiState.value.isDeleted)
        assertFalse(viewModel.uiState.value.isDeleting)
        assertNull(repository.getCoin(1L))
    }

    @Test
    fun `failed notes save exposes an error without losing the original notes`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(1L, "Before"))).apply {
            failOnUpdate = true
        }
        val viewModel = CoinDetailViewModel(1L, repository)
        viewModel.updateNotes("Changed")

        viewModel.saveNotes()

        assertEquals(CoinDetailError.SAVE_FAILED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isSaving)
        assertEquals("Before", repository.getCoin(1L)?.coin?.notes)
    }

    @Test
    fun `failed deletion exposes an error and preserves the coin`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(1L, "Notes"))).apply {
            failOnDelete = true
        }
        val viewModel = CoinDetailViewModel(1L, repository)

        viewModel.deleteCoin()

        assertEquals(CoinDetailError.DELETE_FAILED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isDeleting)
        assertFalse(viewModel.uiState.value.isDeleted)
        assertEquals("Notes", repository.getCoin(1L)?.coin?.notes)
    }

    @Test
    fun `deleting one photo keeps the coin and refreshes the remaining photos`() = runTest {
        val original = coin(1L, "Notes").let { value ->
            value.copy(images = value.images + value.images.single().copy(id = 2L, fileName = "image_2.jpg"))
        }
        val repository = InMemoryCoinRepository(listOf(original))
        val viewModel = CoinDetailViewModel(1L, repository)

        viewModel.deleteImage(2L)

        assertEquals(1L, viewModel.uiState.value.coin?.coin?.id)
        assertEquals(listOf(1L), viewModel.uiState.value.coin?.images?.map { it.id })
        assertEquals(listOf(1L), repository.getCoin(1L)?.images?.map { it.id })
        assertFalse(viewModel.uiState.value.isDeleted)
        assertFalse(viewModel.uiState.value.isDeletingImage)
    }

    @Test
    fun `deleting the last photo marks the coin deleted`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(1L, "Notes")))
        val viewModel = CoinDetailViewModel(1L, repository)

        viewModel.deleteImage(1L)

        assertTrue(viewModel.uiState.value.isDeleted)
        assertFalse(viewModel.uiState.value.isDeletingImage)
        assertNull(viewModel.uiState.value.error)
        assertNull(repository.getCoin(1L))
    }

    @Test
    fun `failed photo deletion preserves the current photos`() = runTest {
        val repository = InMemoryCoinRepository(listOf(coin(1L, "Notes"))).apply {
            failOnDeleteImage = true
        }
        val viewModel = CoinDetailViewModel(1L, repository)

        viewModel.deleteImage(1L)

        assertEquals(CoinDetailError.DELETE_IMAGE_FAILED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isDeletingImage)
        assertEquals(1, viewModel.uiState.value.coin?.images?.size)
        assertEquals(1, repository.getCoin(1L)?.images?.size)
    }

    @Test
    fun `refresh failure after photo deletion reloads instead of reporting delete failure`() = runTest {
        val original = coin(1L, "Notes").let { value ->
            value.copy(images = value.images + value.images.single().copy(id = 2L, fileName = "image_2.jpg"))
        }
        val delegate = InMemoryCoinRepository(listOf(original))
        val repository = RefreshFailingCoinRepository(delegate)
        val viewModel = CoinDetailViewModel(1L, repository)
        repository.failRefresh = true

        viewModel.deleteImage(2L)

        assertEquals(CoinDetailError.LOAD_FAILED, viewModel.uiState.value.error)
        assertFalse(viewModel.uiState.value.isDeletingImage)
        assertEquals(1, delegate.getCoin(1L)?.images?.size)

        repository.failRefresh = false
        viewModel.loadCoin()
        assertEquals(listOf(1L), viewModel.uiState.value.coin?.images?.map { it.id })
    }

    private class RefreshFailingCoinRepository(
        private val delegate: InMemoryCoinRepository,
    ) : CoinRepository by delegate {
        var failRefresh = false

        override suspend fun getCoinVisualGroup(coinId: Long): CoinWithImages? {
            if (failRefresh) throw CoinRepositoryException("refresh failed")
            return delegate.getCoinVisualGroup(coinId)
        }
    }

    private fun coin(id: Long, notes: String): CoinWithImages = CoinWithImages(
        coin = Coin(
            id = id,
            notes = notes,
            createdAt = 1_000L,
        ),
        images = listOf(
            CoinImage(
                id = id,
                coinId = id,
                fileName = "image_$id.jpg",
                width = 1,
                height = 1,
                createdAt = 1_000L,
            ),
        ),
    )
}
