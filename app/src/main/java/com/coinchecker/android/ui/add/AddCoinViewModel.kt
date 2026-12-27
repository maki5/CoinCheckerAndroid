package com.coinchecker.android.ui.add

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.RoomCoinRepository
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

data class AddCoinUiState(
    val notes: String = "",
    val selectedImageUri: String? = null,
    val isCameraVisible: Boolean = false,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val error: AddCoinError? = null,
)

class AddCoinViewModel(
    private val repository: CoinRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AddCoinUiState())
    val uiState: StateFlow<AddCoinUiState> = _uiState.asStateFlow()

    fun updateNotes(value: String) {
        _uiState.update { it.copy(notes = value, error = null, isSaved = false) }
    }

    fun selectImage(uri: String?) {
        if (uri.isNullOrBlank()) return
        _uiState.update {
            it.copy(
                selectedImageUri = uri,
                isCameraVisible = false,
                isSaved = false,
                error = null,
            )
        }
    }

    fun clearImage() {
        _uiState.update { it.copy(selectedImageUri = null, error = null, isSaved = false) }
    }

    fun showCamera() {
        _uiState.update { it.copy(isCameraVisible = true, error = null, isSaved = false) }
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
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.addCoin(snapshot.notes, imageUri)
                _uiState.update { it.copy(isSaving = false, isSaved = true) }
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
        return AddCoinViewModel(repository) as T
    }
}
