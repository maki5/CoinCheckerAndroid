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
import com.coinchecker.android.domain.CoinIdentity
import com.coinchecker.android.domain.CoinSide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AddCoinError {
    INVALID_METADATA,
    NO_IMAGE,
    CAMERA_PERMISSION_DENIED,
    CAMERA_ERROR,
    IMAGE_SAVE_FAILED,
    SAVE_FAILED,
}

data class AddCoinUiState(
    val denomination: String = "2",
    val currency: String = "EUR",
    val country: String = "",
    val variant: String = "",
    val notes: String = "",
    val side: CoinSide = CoinSide.FRONT,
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

    fun updateDenomination(value: String) = updateMetadata { it.copy(denomination = value) }

    fun updateCurrency(value: String) = updateMetadata { it.copy(currency = value) }

    fun updateCountry(value: String) = updateMetadata { it.copy(country = value) }

    fun updateVariant(value: String) = updateMetadata { it.copy(variant = value) }

    fun updateNotes(value: String) = updateMetadata { it.copy(notes = value) }

    fun setSide(side: CoinSide) = updateMetadata { it.copy(side = side) }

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

        val identity = try {
            CoinIdentity.create(
                denomination = snapshot.denomination,
                currency = snapshot.currency,
                country = snapshot.country,
                variant = snapshot.variant,
                notes = snapshot.notes,
            )
        } catch (_: IllegalArgumentException) {
            _uiState.update { it.copy(error = AddCoinError.INVALID_METADATA) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            try {
                repository.addCoin(identity, snapshot.side, imageUri)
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

    private fun updateMetadata(transform: (AddCoinUiState) -> AddCoinUiState) {
        _uiState.update { state ->
            transform(state).copy(error = null, isSaved = false)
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
