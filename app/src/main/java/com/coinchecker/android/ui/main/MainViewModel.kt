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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val title: String = "CoinChecker",
    val coins: List<CoinWithImages> = emptyList(),
    val isLoading: Boolean = false,
    val hasError: Boolean = false,
)

class MainViewModel(
    private val repository: CoinRepository? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(
        MainUiState(isLoading = repository != null),
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    fun loadCoins() {
        val coinRepository = repository ?: return
        _uiState.update { it.copy(isLoading = true, hasError = false) }
        viewModelScope.launch {
            try {
                val coins = coinRepository.getCoins()
                _uiState.update { it.copy(coins = coins, isLoading = false) }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoading = false, hasError = true) }
            }
        }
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
