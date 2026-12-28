package com.coinchecker.android.ui.review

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
import com.coinchecker.android.domain.CoinWithImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DuplicateReviewUiState(
    val coin: CoinWithImages? = null,
    val candidates: List<CoinDuplicateCandidate> = emptyList(),
    val isLoading: Boolean = true,
    val hasError: Boolean = false,
)

/** Read-only review of stored #8 candidates; keeping separate never writes or merges rows. */
class DuplicateReviewViewModel(
    private val coinId: Long,
    private val repository: CoinRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DuplicateReviewUiState())
    val uiState: StateFlow<DuplicateReviewUiState> = _uiState.asStateFlow()
    private val dismissedPairs = mutableSetOf<String>()
    private var loadStarted = false

    init {
        load()
    }

    fun load() {
        if (loadStarted && _uiState.value.isLoading) return
        loadStarted = true
        _uiState.update { it.copy(isLoading = true, hasError = false) }
        viewModelScope.launch {
            try {
                val coin = repository.getCoin(coinId)
                val candidates = repository.getDuplicateCandidates().filter { candidate ->
                    val involvesCoin = candidate.sourceCoin.coin.id == coinId ||
                        candidate.targetCoin.coin.id == coinId
                    involvesCoin && candidate.pairKey !in dismissedPairs
                }
                _uiState.update {
                    it.copy(
                        coin = coin,
                        candidates = candidates,
                        isLoading = false,
                        hasError = false,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoading = false, hasError = true) }
            }
        }
    }

    /** Dismisses only this review presentation; persisted match data remains available later. */
    fun keepSeparate(candidate: CoinDuplicateCandidate) {
        dismissedPairs += candidate.pairKey
        _uiState.update { state ->
            state.copy(candidates = state.candidates.filterNot { it.pairKey == candidate.pairKey })
        }
    }
}

class DuplicateReviewViewModelFactory(
    private val context: Context,
    private val coinId: Long,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(DuplicateReviewViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        val appContext = context.applicationContext
        val matchingService = CoinMatchingServiceProvider.getInstance(appContext)
        val repository = RoomCoinRepository(
            database = CoinDatabase.getInstance(appContext),
            storage = AndroidCoinImageStorage(appContext),
            duplicateCandidateProvider = matchingService,
        )
        return DuplicateReviewViewModel(coinId, repository) as T
    }
}
