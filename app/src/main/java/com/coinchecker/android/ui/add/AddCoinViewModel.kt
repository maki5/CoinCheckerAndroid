package com.coinchecker.android.ui.add

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinMatchingServiceApi
import com.coinchecker.android.data.matching.CoinMatchingServiceProvider
import com.coinchecker.android.data.matching.StoredVisualMatch
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorageException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AddCoinError {
    NO_IMAGE,
    CAMERA_PERMISSION_DENIED,
    CAMERA_ERROR,
    IMAGE_SAVE_FAILED,
    SAVE_FAILED,
}

enum class MatchingUiStatus {
    IDLE,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
}

data class AddCoinUiState(
    val notes: String = "",
    val selectedImageUri: String? = null,
    val isCameraVisible: Boolean = false,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val matchStatus: MatchingUiStatus = MatchingUiStatus.IDLE,
    val matches: List<StoredVisualMatch> = emptyList(),
    val error: AddCoinError? = null,
)

class AddCoinViewModel(
    private val repository: CoinRepository,
    private val matchingService: CoinMatchingServiceApi? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AddCoinUiState())
    val uiState: StateFlow<AddCoinUiState> = _uiState.asStateFlow()

    fun updateNotes(value: String) {
        _uiState.update { it.clearSavedResult().copy(notes = value, error = null) }
    }

    fun selectImage(uri: String?) {
        if (uri.isNullOrBlank()) return
        _uiState.update {
            it.clearSavedResult().copy(
                selectedImageUri = uri,
                isCameraVisible = false,
                error = null,
            )
        }
    }

    fun clearImage() {
        _uiState.update {
            it.clearSavedResult().copy(selectedImageUri = null, error = null)
        }
    }

    fun showCamera() {
        _uiState.update { it.clearSavedResult().copy(isCameraVisible = true, error = null) }
    }

    fun hideCamera() {
        _uiState.update { it.copy(isCameraVisible = false) }
    }

    fun onCameraPermissionDenied() {
        _uiState.update {
            it.copy(isCameraVisible = false, error = AddCoinError.CAMERA_PERMISSION_DENIED)
        }
    }

    fun onCameraError() {
        _uiState.update {
            it.copy(isCameraVisible = false, error = AddCoinError.CAMERA_ERROR)
        }
    }

    fun saveCoin() {
        val snapshot = _uiState.value
        if (snapshot.isSaving || snapshot.isSaved) return

        val imageUri = snapshot.selectedImageUri
        if (imageUri.isNullOrBlank()) {
            _uiState.update { it.copy(error = AddCoinError.NO_IMAGE) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isSaving = true, error = null, matchStatus = MatchingUiStatus.IDLE, matches = emptyList())
            }
            try {
                val saved = repository.addCoin(snapshot.notes, imageUri)
                val service = matchingService
                val imageId = saved.images.singleOrNull()?.id
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        isSaved = true,
                        matchStatus = if (service != null && imageId != null) {
                            MatchingUiStatus.IN_PROGRESS
                        } else {
                            MatchingUiStatus.IDLE
                        },
                    )
                }

                if (service != null && imageId != null) {
                    try {
                        val matches = service.matchAsync(imageId).await()
                        _uiState.update {
                            it.copy(matchStatus = MatchingUiStatus.COMPLETED, matches = matches)
                        }
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (_: Exception) {
                        _uiState.update { it.copy(matchStatus = MatchingUiStatus.FAILED) }
                    }
                }
            } catch (exception: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw exception
            } catch (_: CoinImageStorageException) {
                _uiState.update {
                    it.copy(isSaving = false, error = AddCoinError.IMAGE_SAVE_FAILED)
                }
            } catch (_: CoinRepositoryException) {
                _uiState.update {
                    it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED)
                }
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED)
                }
            }
        }
    }

    private fun AddCoinUiState.clearSavedResult() = copy(
        isSaved = false,
        matchStatus = MatchingUiStatus.IDLE,
        matches = emptyList(),
    )
}

class AddCoinViewModelFactory(
    private val context: Context,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(AddCoinViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        val appContext = context.applicationContext
        val database = CoinDatabase.getInstance(appContext)
        val repository = RoomCoinRepository(
            database = database,
            storage = AndroidCoinImageStorage(appContext),
        )
        val matchingService = CoinMatchingServiceProvider.getInstance(appContext)
        return AddCoinViewModel(repository, matchingService) as T
    }
}
