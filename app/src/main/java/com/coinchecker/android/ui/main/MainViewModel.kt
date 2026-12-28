package com.coinchecker.android.ui.main

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinMatchingServiceProvider
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinDuplicateCandidate
import com.coinchecker.android.domain.CoinVisualGroup
import com.coinchecker.android.domain.CoinWithImages
import com.coinchecker.android.domain.coinMatchesQuery
import com.coinchecker.android.domain.findVisualGroups
import com.coinchecker.android.domain.uniqueCoinsByVisualGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val title: String = "CoinChecker",
    // [coins] remains the paged ALL view for compatibility with the original screen.
    val coins: List<CoinWithImages> = emptyList(),
    // The complete snapshot powers photo grouping, search, and stored #8 candidates.
    val allCoins: List<CoinWithImages> = emptyList(),
    // Summary counts cover the whole collection, not just the paged ALL grid.
    val totalCoinCount: Int? = null,
    val uniqueTokenCount: Int? = null,
    val duplicateCandidates: List<CoinDuplicateCandidate> = emptyList(),
    val viewMode: CollectionViewMode = CollectionViewMode.ALL,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasError: Boolean = false,
    val hasLoadMoreError: Boolean = false,
    val canLoadMore: Boolean = true,
) {
    val selectedView: CollectionViewMode
        get() = viewMode

    private val collectionSource: List<CoinWithImages>
        get() = when {
            viewMode != CollectionViewMode.ALL || searchQuery.isNotBlank() -> allCoins
            else -> coins.ifEmpty { allCoins }
        }

    private val searchedCoins: List<CoinWithImages>
        get() = collectionSource.filter { coinMatchesQuery(it, searchQuery) }

    private val groupingSource: List<CoinWithImages>
        get() = allCoins.ifEmpty { coins }

    private val visualGroupsInCollection: List<CoinVisualGroup>
        get() = findVisualGroups(groupingSource, duplicateCandidates)

    private val uniqueCoinsInCollection: List<CoinWithImages>
        get() = uniqueCoinsByVisualGroup(groupingSource, duplicateCandidates)

    val visibleSimilarGroups: List<CoinVisualGroup>
        get() = visualGroupsInCollection.filter { group ->
            group.coins.any { coinMatchesQuery(it, searchQuery) } ||
                group.images.any { image ->
                    image.fileName.contains(searchQuery.trim(), ignoreCase = true)
                }
        }

    val visibleCoins: List<CoinWithImages>
        get() = when (viewMode) {
            CollectionViewMode.ALL -> searchedCoins
            CollectionViewMode.UNIQUE -> uniqueCoinsInCollection.filter {
                coinMatchesQuery(it, searchQuery)
            }
            CollectionViewMode.SIMILAR -> visibleSimilarGroups.flatMap { it.coins }
                .distinctBy { it.coin.id }
        }

    val filteredCoins: List<CoinWithImages>
        get() = visibleCoins

    val uniqueCoins: List<CoinWithImages>
        get() = uniqueCoinsInCollection.filter { coinMatchesQuery(it, searchQuery) }

    val visibleDuplicateCandidates: List<CoinDuplicateCandidate>
        get() = duplicateCandidates.filter { candidate ->
            coinMatchesQuery(candidate.sourceCoin, searchQuery) ||
                coinMatchesQuery(candidate.targetCoin, searchQuery)
        }

    val similarCoins: List<CoinWithImages>
        get() = visibleSimilarGroups.flatMap { it.coins }.distinctBy { it.coin.id }

    val isSearchEmpty: Boolean
        get() = searchQuery.isNotBlank() && when (viewMode) {
            CollectionViewMode.SIMILAR -> visibleSimilarGroups.isEmpty()
            else -> visibleCoins.isEmpty()
        }
}

class MainViewModel(
    private val repository: CoinRepository? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        MainUiState(
            isLoading = repository != null,
        ),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    fun loadCoins() {
        val coinRepository = repository ?: return
        val snapshot = _uiState.value
        val isRefresh = snapshot.coins.isNotEmpty() || snapshot.allCoins.isNotEmpty()
        val requestedCount = if (isRefresh) snapshot.coins.size.coerceAtLeast(1) else PAGE_SIZE
        val needsSnapshot = snapshot.viewMode != CollectionViewMode.ALL ||
            snapshot.searchQuery.isNotBlank()
        loadJob?.cancel()
        loadMoreJob?.cancel()
        _uiState.update {
            it.copy(
                isLoading = !isRefresh,
                isRefreshing = isRefresh,
                isLoadingMore = false,
                hasError = false,
                hasLoadMoreError = false,
                canLoadMore = if (isRefresh) it.canLoadMore else true,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                // Fetch one extra row to distinguish a full page from the end of the collection.
                val page = coinRepository.getCoinsPage(requestedCount + 1, offset = 0)
                val allCoins = if (needsSnapshot) coinRepository.getCoins() else null
                val duplicates = if (needsSnapshot) {
                    coinRepository.getDuplicateCandidates()
                } else {
                    null
                }
                // A summary failure must not prevent the paged collection from loading.
                val summary = try {
                    coinRepository.getCollectionSummary()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    null
                }
                _uiState.update {
                    it.copy(
                        coins = page.take(requestedCount),
                        allCoins = allCoins.orEmpty(),
                        duplicateCandidates = duplicates.orEmpty(),
                        totalCoinCount = summary?.totalCoinCount,
                        uniqueTokenCount = summary?.uniqueTokenCount,
                        isLoading = false,
                        isRefreshing = false,
                        canLoadMore = page.size > requestedCount,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        hasError = true,
                        canLoadMore = if (it.coins.isEmpty() && it.allCoins.isEmpty()) false else it.canLoadMore,
                    )
                }
            }
        }
    }

    fun loadNextPage() {
        val coinRepository = repository ?: return
        val snapshot = _uiState.value
        if (
            snapshot.isLoading ||
            snapshot.isRefreshing ||
            snapshot.isLoadingMore ||
            !snapshot.canLoadMore
        ) return

        val offset = snapshot.coins.size
        val needsSnapshot = snapshot.viewMode != CollectionViewMode.ALL ||
            snapshot.searchQuery.isNotBlank()
        _uiState.update {
            it.copy(isLoadingMore = true, hasLoadMoreError = false)
        }
        loadMoreJob = viewModelScope.launch {
            try {
                val page = coinRepository.getCoinsPage(PAGE_SIZE + 1, offset)
                val newPage = page.take(PAGE_SIZE)
                val allCoins = if (needsSnapshot) coinRepository.getCoins() else null
                val duplicates = if (needsSnapshot) {
                    coinRepository.getDuplicateCandidates()
                } else {
                    null
                }
                _uiState.update { current ->
                    val knownIds = current.coins.mapTo(mutableSetOf()) { it.coin.id }
                    val newCoins = newPage.filterNot { knownIds.contains(it.coin.id) }
                    current.copy(
                        coins = current.coins + newCoins,
                        allCoins = allCoins ?: current.allCoins,
                        duplicateCandidates = duplicates ?: current.duplicateCandidates,
                        isLoadingMore = false,
                        hasError = false,
                        canLoadMore = page.size > PAGE_SIZE,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isLoadingMore = false, hasLoadMoreError = true)
                }
            }
        }
    }

    fun setViewMode(mode: CollectionViewMode) {
        _uiState.update { it.copy(viewMode = mode) }
        if (mode != CollectionViewMode.ALL && _uiState.value.allCoins.isEmpty()) {
            loadCoins()
        }
    }

    fun setCollectionView(mode: CollectionViewMode) = setViewMode(mode)

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        if (query.isNotBlank() && _uiState.value.allCoins.isEmpty()) {
            loadCoins()
        }
    }

    fun updateSearchQuery(query: String) = setSearchQuery(query)

    fun clearSearch() = setSearchQuery("")

    private companion object {
        const val PAGE_SIZE = 20
    }
}

class MainViewModelFactory(
    private val context: Context,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        val appContext = context.applicationContext
        val matchingService = CoinMatchingServiceProvider.getInstance(appContext)
        val repository = RoomCoinRepository(
            database = CoinDatabase.getInstance(appContext),
            storage = AndroidCoinImageStorage(appContext),
            duplicateCandidateProvider = matchingService,
        )
        return MainViewModel(
            repository = repository,
        ) as T
    }
}
