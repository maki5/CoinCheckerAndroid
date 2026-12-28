package com.coinchecker.android.ui.detail

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinTitleRequiredException
import com.coinchecker.android.data.local.DuplicateCoinTitleException
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinMatchingServiceProvider
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CoinDetailError {
    LOAD_FAILED,
    NOT_FOUND,
    SAVE_FAILED,
    DELETE_FAILED,
    DELETE_IMAGE_FAILED,
    TITLE_REQUIRED,
    DUPLICATE_TITLE,
}

data class CoinDetailUiState(
    val coin: CoinWithImages? = null,
    val title: String = "",
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isDeleting: Boolean = false,
    val isDeletingImage: Boolean = false,
    val isSaved: Boolean = false,
    val isDeleted: Boolean = false,
    val error: CoinDetailError? = null,
)

class CoinDetailViewModel(
    private val coinId: Long,
    private val repository: CoinRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CoinDetailUiState())
    val uiState: StateFlow<CoinDetailUiState> = _uiState.asStateFlow()

    init {
        loadCoin()
    }

    fun loadCoin() {
        _uiState.update {
            it.copy(isLoading = true, error = null, isDeleted = false)
        }
        viewModelScope.launch {
            try {
                val coin = repository.getCoinVisualGroup(coinId)
                _uiState.update {
                    it.copy(
                        coin = coin,
                        title = coin?.coin?.title.orEmpty(),
                        isLoading = false,
                        isSaved = false,
                        error = if (coin == null) CoinDetailError.NOT_FOUND else null,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        coin = null,
                        title = "",
                        isLoading = false,
                        error = CoinDetailError.LOAD_FAILED,
                    )
                }
            }
        }
    }

    fun updateTitle(value: String) {
        _uiState.update {
            it.copy(title = value, error = null, isSaved = false)
        }
    }

    fun saveTitle() {
        val snapshot = _uiState.value
        if (snapshot.isSaving || snapshot.isDeleting || snapshot.isDeletingImage || snapshot.coin == null) return
        if (snapshot.title.isBlank()) {
            _uiState.update { it.copy(error = CoinDetailError.TITLE_REQUIRED) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isSaving = true, error = null, isSaved = false)
            }
            try {
                val updated = repository.updateCoin(coinId, snapshot.title)
                if (updated == null) {
                    _uiState.update {
                        it.copy(
                            coin = null,
                            title = "",
                            isSaving = false,
                            error = CoinDetailError.NOT_FOUND,
                        )
                    }
                } else {
                    val refreshed = updated.copy(images = snapshot.coin.images)
                    _uiState.update {
                        it.copy(
                            coin = refreshed,
                            title = refreshed.coin.title,
                            isSaving = false,
                            isSaved = true,
                        )
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: CoinTitleRequiredException) {
                _uiState.update {
                    it.copy(isSaving = false, error = CoinDetailError.TITLE_REQUIRED)
                }
            } catch (_: DuplicateCoinTitleException) {
                _uiState.update {
                    it.copy(isSaving = false, error = CoinDetailError.DUPLICATE_TITLE)
                }
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isSaving = false, error = CoinDetailError.SAVE_FAILED)
                }
            }
        }
    }

    fun deleteCoin() {
        val snapshot = _uiState.value
        if (snapshot.isSaving || snapshot.isDeleting || snapshot.isDeletingImage || snapshot.coin == null) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(isDeleting = true, error = null)
            }
            try {
                val deleted = repository.deleteCoin(coinId)
                _uiState.update {
                    it.copy(
                        coin = if (deleted) it.coin else null,
                        title = if (deleted) it.title else "",
                        isDeleting = false,
                        isDeleted = deleted,
                        error = if (deleted) null else CoinDetailError.NOT_FOUND,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isDeleting = false, error = CoinDetailError.DELETE_FAILED)
                }
            }
        }
    }

    fun deleteImage(imageId: Long) {
        val snapshot = _uiState.value
        val image = snapshot.coin?.images?.firstOrNull { it.id == imageId } ?: return
        if (snapshot.isSaving || snapshot.isDeleting || snapshot.isDeletingImage) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(isDeletingImage = true, error = null)
            }
            try {
                val deleted = repository.deleteCoinImage(image.coinId, image.id)
                if (!deleted) {
                    _uiState.update {
                        it.copy(
                            isDeletingImage = false,
                            error = CoinDetailError.DELETE_IMAGE_FAILED,
                        )
                    }
                    return@launch
                }
                val refreshed = try {
                    repository.getCoinVisualGroup(coinId)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: Exception) {
                    _uiState.update { it.copy(isDeletingImage = false) }
                    loadCoin()
                    return@launch
                }
                val coinDeleted = refreshed == null
                _uiState.update {
                    it.copy(
                        coin = if (coinDeleted) it.coin else refreshed,
                        title = it.title,
                        isDeletingImage = false,
                        isSaved = false,
                        isDeleted = coinDeleted,
                        error = null,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isDeletingImage = false,
                        error = CoinDetailError.DELETE_IMAGE_FAILED,
                    )
                }
            }
        }
    }
}

class CoinDetailViewModelFactory(
    private val context: Context,
    private val coinId: Long,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(CoinDetailViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        val appContext = context.applicationContext
        val matchingService = CoinMatchingServiceProvider.getInstance(appContext)
        val repository = RoomCoinRepository(
            database = CoinDatabase.getInstance(appContext),
            storage = AndroidCoinImageStorage(appContext),
            duplicateCandidateProvider = matchingService,
        )
        return CoinDetailViewModel(coinId, repository) as T
    }
}
