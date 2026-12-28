package com.coinchecker.android.ui.add

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.coinchecker.android.data.local.CoinDatabase
import com.coinchecker.android.data.local.CoinRepository
import com.coinchecker.android.data.local.CoinRepositoryException
import com.coinchecker.android.data.local.CoinTitleRequiredException
import com.coinchecker.android.data.local.DuplicateCoinTitleException
import com.coinchecker.android.data.local.RoomCoinRepository
import com.coinchecker.android.data.matching.CoinMatchCandidate
import com.coinchecker.android.data.matching.CoinMatchingServiceApi
import com.coinchecker.android.data.matching.CoinMatchingServiceProvider
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorageException
import com.coinchecker.android.domain.ConfirmedVisualMatch
import com.coinchecker.android.domain.CoinPhotoDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AddCoinError {
    NO_IMAGE,
    CAMERA_PERMISSION_DENIED,
    CAMERA_ERROR,
    IMAGE_SAVE_FAILED,
    SAVE_FAILED,
    TITLE_REQUIRED,
    DUPLICATE_TITLE,
}

enum class MatchingUiStatus {
    IDLE,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
}

data class AddCoinUiState(
    val title: String = "",
    val selectedImageUri: String? = null,
    val photoDraft: CoinPhotoDraft? = null,
    val isCameraVisible: Boolean = false,
    val isSaving: Boolean = false,
    val isSaved: Boolean = false,
    val matchStatus: MatchingUiStatus = MatchingUiStatus.IDLE,
    val matches: List<CoinMatchCandidate> = emptyList(),
    val matchesRejected: Boolean = false,
    val pendingCandidate: CoinMatchCandidate? = null,
    val error: AddCoinError? = null,
) {
    val canSaveSeparately: Boolean
        get() = photoDraft != null &&
            !isSaving &&
            !isSaved &&
            matchStatus == MatchingUiStatus.COMPLETED &&
            (matches.isEmpty() || matchesRejected)
}

class AddCoinViewModel(
    private val repository: CoinRepository,
    private val matchingService: CoinMatchingServiceApi? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AddCoinUiState())
    val uiState: StateFlow<AddCoinUiState> = _uiState.asStateFlow()

    private var reviewJob: Job? = null
    private var selectionVersion = 0L
    private var saveTransactionStarted = false

    fun updateTitle(value: String) {
        _uiState.update { it.copy(title = value, error = null) }
    }

    /** Starts processing and matching immediately; no collection row is created here. */
    fun selectImage(uri: String?) {
        if (uri.isNullOrBlank() || _uiState.value.isSaving) return
        val previousDraft = _uiState.value.photoDraft
        val previousReview = reviewJob
        val previousReviewActive = previousReview?.isActive == true
        val version = ++selectionVersion
        previousReview?.cancel()
        _uiState.update {
            it.copy(
                selectedImageUri = uri,
                photoDraft = null,
                isCameraVisible = false,
                isSaving = false,
                isSaved = false,
                matchStatus = MatchingUiStatus.IN_PROGRESS,
                matches = emptyList(),
                matchesRejected = false,
                pendingCandidate = null,
                error = null,
            )
        }

        reviewJob = viewModelScope.launch {
            var preparedDraft: CoinPhotoDraft? = null
            try {
                // An active previous job cleans its own draft in finally. If it already
                // finished, this job owns cleanup of the superseded draft instead.
                if (previousDraft != null && !previousReviewActive) {
                    discardDraftQuietly(previousDraft)
                }
                val draft = try {
                    repository.preparePhoto(uri)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (_: CoinImageStorageException) {
                    if (version == selectionVersion) {
                        _uiState.update {
                            it.copy(
                                matchStatus = MatchingUiStatus.IDLE,
                                error = AddCoinError.IMAGE_SAVE_FAILED,
                            )
                        }
                    }
                    return@launch
                } catch (_: Exception) {
                    if (version == selectionVersion) {
                        _uiState.update {
                            it.copy(
                                matchStatus = MatchingUiStatus.IDLE,
                                error = AddCoinError.IMAGE_SAVE_FAILED,
                            )
                        }
                    }
                    return@launch
                }
                preparedDraft = draft
                if (version != selectionVersion) return@launch
                _uiState.update { current ->
                    if (current.selectedImageUri == uri) current.copy(photoDraft = draft) else current
                }
                matchDraft(draft, version)
            } finally {
                if (version != selectionVersion) {
                    discardDraftQuietly(preparedDraft)
                    if (preparedDraft == null) discardTemporaryPhotoQuietly(uri)
                }
            }
        }
    }

    fun clearImage() {
        discardPhoto()
    }

    /** Discards only the pending photo; existing collection data is never changed. */
    fun discardPhoto(onComplete: (() -> Unit)? = null) {
        val snapshot = _uiState.value
        if (snapshot.isSaving) return
        if (snapshot.selectedImageUri == null && snapshot.photoDraft == null) {
            onComplete?.invoke()
            return
        }
        val cancelledReview = reviewJob
        val reviewActive = cancelledReview?.isActive == true
        selectionVersion += 1
        cancelledReview?.cancel()
        _uiState.update { state ->
            state.copy(
                selectedImageUri = null,
                photoDraft = null,
                isCameraVisible = false,
                isSaving = false,
                isSaved = false,
                matchStatus = MatchingUiStatus.IDLE,
                matches = emptyList(),
                matchesRejected = false,
                pendingCandidate = null,
                error = null,
            )
        }
        viewModelScope.launch {
            if (reviewActive) {
                // The cancelled review job removes its draft in finally after matching stops.
                cancelledReview?.join()
            } else {
                val draft = snapshot.photoDraft
                if (draft != null) {
                    discardDraftQuietly(draft)
                } else if (!snapshot.selectedImageUri.isNullOrBlank()) {
                    discardTemporaryPhotoQuietly(snapshot.selectedImageUri)
                }
            }
            onComplete?.invoke()
        }
    }

    fun showCamera() {
        _uiState.update { it.copy(isCameraVisible = true, error = null) }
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

    /** Saves a draft as a new coin only after no-match or explicit rejection of candidates. */
    fun saveCoin() {
        val snapshot = _uiState.value
        if (snapshot.isSaving || snapshot.isSaved) return
        val draft = snapshot.photoDraft
        if (draft == null) {
            _uiState.update { it.copy(error = AddCoinError.NO_IMAGE) }
            return
        }
        if (snapshot.matchStatus != MatchingUiStatus.COMPLETED ||
            (snapshot.matches.isNotEmpty() && !snapshot.matchesRejected)
        ) {
            return
        }
        if (snapshot.title.isBlank()) {
            _uiState.update { it.copy(error = AddCoinError.TITLE_REQUIRED) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            saveTransactionStarted = true
            try {
                repository.savePhotoAsCoin(snapshot.title, draft)
                saveTransactionStarted = false
                _uiState.update { completeSave(it) }
            } catch (exception: CancellationException) {
                // The repository cleans up an uncommitted transaction. If it committed,
                // the saved row and file must both be preserved.
                throw exception
            } catch (_: CoinImageStorageException) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.IMAGE_SAVE_FAILED) }
            } catch (_: CoinTitleRequiredException) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.TITLE_REQUIRED) }
            } catch (_: DuplicateCoinTitleException) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.DUPLICATE_TITLE) }
            } catch (_: CoinRepositoryException) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED) }
            } catch (_: Exception) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED) }
            }
        }
    }

    /** Exact matches still require an Attach tap; near matches require a second confirmation. */
    fun attachToCoin(candidate: CoinMatchCandidate) {
        val snapshot = _uiState.value
        if (snapshot.isSaving || snapshot.isSaved || snapshot.photoDraft == null) return
        if (candidate.score < EXACT_MATCH_CONFIDENCE) {
            _uiState.update { it.copy(pendingCandidate = candidate, error = null) }
        } else {
            attachConfirmed(candidate)
        }
    }

    fun confirmPendingAttach() {
        val candidate = _uiState.value.pendingCandidate ?: return
        _uiState.update { it.copy(pendingCandidate = null) }
        attachConfirmed(candidate)
    }

    fun cancelAttachConfirmation() {
        _uiState.update { it.copy(pendingCandidate = null) }
    }

    /** Rejects all candidates and offers the explicit separate-save/discard choices. */
    fun rejectMatches() {
        val snapshot = _uiState.value
        if (snapshot.matches.isEmpty() || snapshot.isSaving || snapshot.isSaved) return
        _uiState.update {
            it.copy(
                matches = emptyList(),
                matchesRejected = true,
                pendingCandidate = null,
                error = null,
            )
        }
    }

    fun retryMatching() {
        val snapshot = _uiState.value
        val draft = snapshot.photoDraft
        if (draft == null) {
            snapshot.selectedImageUri?.let(::selectImage)
            return
        }
        if (snapshot.isSaving || snapshot.isSaved || reviewJob?.isActive == true) return
        val version = ++selectionVersion
        _uiState.update {
            it.copy(
                matchStatus = MatchingUiStatus.IN_PROGRESS,
                matches = emptyList(),
                matchesRejected = false,
                pendingCandidate = null,
                error = null,
            )
        }
        reviewJob = viewModelScope.launch {
            try {
                matchDraft(draft, version)
            } finally {
                if (version != selectionVersion) discardDraftQuietly(draft)
            }
        }
    }

    private suspend fun matchDraft(draft: CoinPhotoDraft, version: Long) {
        try {
            val candidates = matchingService?.matchPhoto(draft.fileName).orEmpty()
            if (version == selectionVersion) {
                _uiState.update {
                    it.copy(
                        matchStatus = MatchingUiStatus.COMPLETED,
                        matches = candidates,
                        error = null,
                    )
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            if (version == selectionVersion) {
                _uiState.update { it.copy(matchStatus = MatchingUiStatus.FAILED, matches = emptyList()) }
            }
        }
    }

    private fun attachConfirmed(candidate: CoinMatchCandidate) {
        val snapshot = _uiState.value
        val draft = snapshot.photoDraft
        if (draft == null || snapshot.isSaving || snapshot.isSaved) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null, pendingCandidate = null) }
            saveTransactionStarted = true
            try {
                val attached = repository.attachPhotoToCoin(
                    draft = draft,
                    targetCoinId = candidate.coin.id,
                    confirmedMatch = ConfirmedVisualMatch(
                        targetImageId = candidate.image.id,
                        score = candidate.score,
                        method = candidate.method,
                    ),
                )
                saveTransactionStarted = false
                if (attached == null) {
                    _uiState.update {
                        it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED)
                    }
                } else {
                    _uiState.update { completeSave(it) }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: CoinRepositoryException) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED) }
            } catch (_: Exception) {
                saveTransactionStarted = false
                _uiState.update { it.copy(isSaving = false, error = AddCoinError.SAVE_FAILED) }
            }
        }
    }

    private fun completeSave(state: AddCoinUiState) = state.copy(
        selectedImageUri = null,
        photoDraft = null,
        isSaving = false,
        isSaved = true,
        matchStatus = MatchingUiStatus.IDLE,
        matches = emptyList(),
        matchesRejected = false,
        pendingCandidate = null,
        error = null,
    )

    private suspend fun discardDraftQuietly(draft: CoinPhotoDraft?) {
        if (draft == null) return
        try {
            withContext(NonCancellable) { repository.discardPhoto(draft) }
        } catch (_: Exception) {
            // The collection is unchanged; a cleanup failure must not block another action.
        }
    }

    private suspend fun discardTemporaryPhotoQuietly(imageUri: String) {
        try {
            withContext(NonCancellable) { repository.discardTemporaryPhoto(imageUri) }
        } catch (_: Exception) {
            // Best-effort cleanup of a camera/cache source.
        }
    }

    override fun onCleared() {
        val snapshot = _uiState.value
        selectionVersion += 1
        val activeReview = reviewJob
        val reviewActive = activeReview?.isActive == true
        activeReview?.cancel()
        if (!saveTransactionStarted && !reviewActive) {
            val draft = snapshot.photoDraft
            val imageUri = snapshot.selectedImageUri
            if (draft != null || !imageUri.isNullOrBlank()) {
                CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
                    if (draft != null) {
                        try {
                            repository.discardPhoto(draft)
                        } catch (_: Exception) {
                            // Best-effort cleanup during ViewModel destruction.
                        }
                    } else if (!imageUri.isNullOrBlank()) {
                        try {
                            repository.discardTemporaryPhoto(imageUri)
                        } catch (_: Exception) {
                            // Best-effort cleanup during ViewModel destruction.
                        }
                    }
                }
            }
        }
        super.onCleared()
    }

    companion object {
        const val EXACT_MATCH_CONFIDENCE = 0.90f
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
        val matchingService = CoinMatchingServiceProvider.getInstance(appContext)
        val repository = RoomCoinRepository(
            database = database,
            storage = AndroidCoinImageStorage(appContext),
            duplicateCandidateProvider = matchingService,
        )
        return AddCoinViewModel(repository, matchingService) as T
    }
}
