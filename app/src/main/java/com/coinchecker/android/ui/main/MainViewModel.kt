package com.coinchecker.android.ui.main

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val title: String = "CoinChecker",
    val coins: List<CoinWithImages> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasError: Boolean = false,
    val hasLoadMoreError: Boolean = false,
    val canLoadMore: Boolean = true,
)

class MainViewModel(
    private val repository: CoinRepository? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        MainUiState(isLoading = repository != null),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    fun loadCoins() {
        val coinRepository = repository ?: return
        val snapshot = _uiState.value
        val isRefresh = snapshot.coins.isNotEmpty()
        val requestedCount = if (isRefresh) snapshot.coins.size else PAGE_SIZE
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
                _uiState.update {
                    it.copy(
                        coins = page.take(requestedCount),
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
                        canLoadMore = if (it.coins.isEmpty()) false else it.canLoadMore,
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
        _uiState.update {
            it.copy(isLoadingMore = true, hasLoadMoreError = false)
        }
        loadMoreJob = viewModelScope.launch {
            try {
                val page = coinRepository.getCoinsPage(PAGE_SIZE + 1, offset)
                val newPage = page.take(PAGE_SIZE)
                _uiState.update { current ->
                    val knownIds = current.coins.mapTo(mutableSetOf()) { it.coin.id }
                    val newCoins = newPage.filterNot { knownIds.contains(it.coin.id) }
                    current.copy(
                        coins = current.coins + newCoins,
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
        val repository = RoomCoinRepository(
            database = CoinDatabase.getInstance(appContext),
            storage = AndroidCoinImageStorage(appContext),
        )
        return MainViewModel(repository) as T
    }
}
