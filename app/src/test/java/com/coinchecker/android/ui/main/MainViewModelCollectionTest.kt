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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelCollectionTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `ALL view lists every loaded coin`() {
        val repository = InMemoryCoinRepository((1L..5L).map { coin(it) })
        val viewModel = MainViewModel(repository)

        viewModel.loadCoins()

        assertEquals(CollectionViewMode.ALL, viewModel.uiState.value.viewMode)
        assertEquals(
            (1L..5L).toSet(),
            viewModel.uiState.value.visibleCoins.map { it.coin.id }.toSet(),
        )
    }

    @Test
    fun `UNIQUE view excludes entries sharing a photo group`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, imageIds = listOf(11, 12), groupId = 100),
                coin(2, imageIds = listOf(21), groupId = 100),
                coin(3, imageIds = listOf(31), groupId = 200),
                coin(4, imageIds = listOf(41)),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        viewModel.setViewMode(CollectionViewMode.UNIQUE)

        val visible = viewModel.uiState.value.visibleCoins
        assertEquals(listOf(3L, 4L), visible.map { it.coin.id })
    }

    @Test
    fun `UNIQUE view loads the complete snapshot on demand`() {
        val repository = InMemoryCoinRepository(
            (1L..25L).map { id ->
                coin(id, imageIds = listOf(id * 10), groupId = if (id <= 2L) 100 else id * 100)
            },
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        assertEquals(20, viewModel.uiState.value.coins.size)
        assertTrue(viewModel.uiState.value.allCoins.isEmpty())

        viewModel.setViewMode(CollectionViewMode.UNIQUE)

        assertEquals(25, viewModel.uiState.value.allCoins.size)
        assertEquals(23, viewModel.uiState.value.visibleCoins.size)
        assertFalse(viewModel.uiState.value.visibleCoins.any { it.coin.id == 1L || it.coin.id == 2L })
        assertTrue(viewModel.uiState.value.visibleCoins.any { it.coin.id == 25L })
    }

    @Test
    fun `SIMILAR view exposes visual groups`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, imageIds = listOf(11), groupId = 100),
                coin(2, imageIds = listOf(21), groupId = 100),
                coin(3, imageIds = listOf(31)),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        viewModel.setViewMode(CollectionViewMode.SIMILAR)

        val groups = viewModel.uiState.value.visibleSimilarGroups
        assertEquals(1, groups.size)
        assertEquals(listOf(11L, 21L), groups.single().images.map { it.id })
        assertEquals(listOf(1L, 2L), groups.single().coins.map { it.coin.id })
        assertEquals(listOf(1L, 2L), viewModel.uiState.value.visibleCoins.map { it.coin.id })
        assertEquals(1, viewModel.uiState.value.visibleDuplicateCandidates.size)
        assertEquals(listOf(1L, 2L), viewModel.uiState.value.similarCoins.map { it.coin.id })
    }

    @Test
    fun `SIMILAR view includes photos attached to one coin and UNIQUE excludes that coin`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, imageIds = listOf(11, 12), groupId = 100),
                coin(2, imageIds = listOf(21)),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        viewModel.setViewMode(CollectionViewMode.SIMILAR)

        val group = viewModel.uiState.value.visibleSimilarGroups.single()
        assertEquals(listOf(11L, 12L), group.images.map { it.id })
        assertEquals(listOf(1L), group.coins.map { it.coin.id })

        viewModel.setViewMode(CollectionViewMode.UNIQUE)

        assertEquals(listOf(2L), viewModel.uiState.value.visibleCoins.map { it.coin.id })
    }

    @Test
    fun `view mode switching updates the selection`() {
        val viewModel = MainViewModel(InMemoryCoinRepository())

        assertEquals(CollectionViewMode.SIMILAR, CollectionViewMode.DUPLICATES)
        viewModel.setCollectionView(CollectionViewMode.UNIQUE)
        assertEquals(CollectionViewMode.UNIQUE, viewModel.uiState.value.selectedView)
        viewModel.setViewMode(CollectionViewMode.ALL)
        assertEquals(CollectionViewMode.ALL, viewModel.uiState.value.viewMode)
    }

    @Test
    fun `search filters the ALL view using title and photo names`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, title = "Alpha"),
                coin(2, title = "Beta", imageIds = listOf(21)),
                coin(3, title = "Gamma"),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        viewModel.setSearchQuery("alpha")
        assertEquals(listOf(1L), viewModel.uiState.value.visibleCoins.map { it.coin.id })
        assertFalse(viewModel.uiState.value.isSearchEmpty)

        viewModel.updateSearchQuery("image_21")
        assertEquals(listOf(2L), viewModel.uiState.value.visibleCoins.map { it.coin.id })

        viewModel.clearSearch()
        assertEquals(3, viewModel.uiState.value.visibleCoins.size)
    }

    @Test
    fun `search within UNIQUE excludes grouped entries`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, title = "Alpha", imageIds = listOf(11), groupId = 100),
                coin(2, title = "Alpha", imageIds = listOf(21), groupId = 100),
                coin(3, title = "Beta", imageIds = listOf(31), groupId = 200),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()
        viewModel.setViewMode(CollectionViewMode.UNIQUE)

        viewModel.setSearchQuery("beta")
        assertEquals(listOf(3L), viewModel.uiState.value.visibleCoins.map { it.coin.id })

        viewModel.setSearchQuery("alpha")
        assertTrue(viewModel.uiState.value.visibleCoins.isEmpty())
        assertTrue(viewModel.uiState.value.isSearchEmpty)
    }

    @Test
    fun `search within SIMILAR filters groups after detecting them`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, title = "Alpha", imageIds = listOf(11), groupId = 100),
                coin(2, title = "Beta", imageIds = listOf(21), groupId = 100),
                coin(3, title = "Gamma", imageIds = listOf(31)),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()
        viewModel.setViewMode(CollectionViewMode.SIMILAR)

        viewModel.setSearchQuery("image_21")

        assertEquals(1, viewModel.uiState.value.visibleSimilarGroups.size)
        assertEquals(
            listOf(11L, 21L),
            viewModel.uiState.value.visibleSimilarGroups.single().images.map { it.id },
        )
    }

    @Test
    fun `isSearchEmpty is true when nothing matches`() {
        val repository = InMemoryCoinRepository(listOf(coin(1, title = "Alpha")))
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        viewModel.setSearchQuery("no-match")

        assertTrue(viewModel.uiState.value.isSearchEmpty)
        assertTrue(viewModel.uiState.value.visibleCoins.isEmpty())
    }

    @Test
    fun `summary counts include entries beyond the first ALL page`() {
        val repository = InMemoryCoinRepository((1L..25L).map { coin(it) })
        val viewModel = MainViewModel(repository)

        viewModel.loadCoins()

        assertEquals(20, viewModel.uiState.value.coins.size)
        assertTrue(viewModel.uiState.value.allCoins.isEmpty())
        assertEquals(25, viewModel.uiState.value.totalCoinCount)
        assertEquals(25, viewModel.uiState.value.uniqueTokenCount)
    }

    @Test
    fun `summary counts use grouping and do not change with search`() {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, imageIds = listOf(11), groupId = 100),
                coin(2, imageIds = listOf(21), groupId = 100),
                coin(3, imageIds = listOf(31, 32)),
                coin(4, imageIds = listOf(41)),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()

        assertEquals(4, viewModel.uiState.value.totalCoinCount)
        assertEquals(3, viewModel.uiState.value.uniqueTokenCount)

        viewModel.setSearchQuery("no-match")

        assertTrue(viewModel.uiState.value.visibleCoins.isEmpty())
        assertEquals(4, viewModel.uiState.value.totalCoinCount)
        assertEquals(3, viewModel.uiState.value.uniqueTokenCount)
    }

    @Test
    fun `summary counts refresh after additions deletions and regrouping`() = runTest {
        val repository = InMemoryCoinRepository(
            listOf(
                coin(1, imageIds = listOf(11), groupId = 100),
                coin(2, imageIds = listOf(21), groupId = 100),
                coin(3, imageIds = listOf(31)),
            ),
        )
        val viewModel = MainViewModel(repository)
        viewModel.loadCoins()
        assertEquals(3, viewModel.uiState.value.totalCoinCount)
        assertEquals(2, viewModel.uiState.value.uniqueTokenCount)

        repository.deleteCoin(2)
        viewModel.loadCoins()

        assertEquals(2, viewModel.uiState.value.totalCoinCount)
        assertEquals(2, viewModel.uiState.value.uniqueTokenCount)

        repository.addCoin("New coin", "content://photos/new")
        viewModel.loadCoins()

        assertEquals(3, viewModel.uiState.value.totalCoinCount)
        assertEquals(3, viewModel.uiState.value.uniqueTokenCount)

        repository.getCoins().forEach { repository.deleteCoin(it.coin.id) }
        viewModel.loadCoins()

        assertEquals(0, viewModel.uiState.value.totalCoinCount)
        assertEquals(0, viewModel.uiState.value.uniqueTokenCount)
    }

    @Test
    fun `empty collection has zero summary counts`() {
        val viewModel = MainViewModel(InMemoryCoinRepository())

        viewModel.loadCoins()

        assertEquals(0, viewModel.uiState.value.totalCoinCount)
        assertEquals(0, viewModel.uiState.value.uniqueTokenCount)
    }

    @Test
    fun `summary failure clears counts without preventing paged collection load`() {
        val repository = InMemoryCoinRepository(listOf(coin(1)))
        val viewModel = MainViewModel(repository)
        assertNull(viewModel.uiState.value.totalCoinCount)

        viewModel.loadCoins()
        assertEquals(1, viewModel.uiState.value.totalCoinCount)

        repository.failOnGetCollectionSummary = true
        viewModel.loadCoins()

        assertEquals(1, viewModel.uiState.value.coins.size)
        assertFalse(viewModel.uiState.value.hasError)
        assertNull(viewModel.uiState.value.totalCoinCount)
        assertNull(viewModel.uiState.value.uniqueTokenCount)
    }

    private fun coin(
        id: Long,
        title: String = "Coin $id",
        imageIds: List<Long> = listOf(id * 10),
        groupId: Long? = null,
    ) = CoinWithImages(
        coin = Coin(id = id, title = title, createdAt = id),
        images = imageIds.map { imageId ->
            CoinImage(
                id = imageId,
                coinId = id,
                fileName = "image_$imageId.jpg",
                width = 1,
                height = 1,
                createdAt = id,
                visualGroupId = groupId,
            )
        },
    )
}
