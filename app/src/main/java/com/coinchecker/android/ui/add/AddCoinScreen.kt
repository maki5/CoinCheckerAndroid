package com.coinchecker.android.ui.add

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.coinchecker.android.R
import com.coinchecker.android.data.matching.CoinMatchCandidate
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCoinScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: AddCoinViewModel = viewModel(
        factory = AddCoinViewModelFactory(LocalContext.current),
    ),
) {
    val context = LocalContext.current
    val storage = remember { AndroidCoinImageStorage(context) }
    val uiState by viewModel.uiState.collectAsState()
    var previousSaved by remember { mutableStateOf(uiState.isSaved) }
    LaunchedEffect(uiState.isSaved) {
        if (uiState.isSaved && !previousSaved) onSaved()
        previousSaved = uiState.isSaved
    }
    val scrollState = rememberScrollState()
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            hasCameraPermission = true
            viewModel.showCamera()
        } else {
            viewModel.onCameraPermissionDenied()
        }
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        // A null result means that the picker was cancelled; keep the current selection.
        viewModel.selectImage(uri?.toString())
    }

    val requestBack: () -> Unit = {
        when {
            uiState.isSaving -> Unit
            uiState.pendingCandidate != null -> viewModel.cancelAttachConfirmation()
            uiState.isCameraVisible -> viewModel.hideCamera()
            else -> viewModel.discardPhoto(onComplete = onBack)
        }
    }
    BackHandler(
        enabled = uiState.isCameraVisible ||
            uiState.pendingCandidate != null ||
            uiState.selectedImageUri != null,
    ) {
        requestBack()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.add_coin_title)) },
                navigationIcon = {
                    IconButton(onClick = requestBack, enabled = !uiState.isSaving) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.isCameraVisible && hasCameraPermission) {
                CameraCapture(
                    onImageCaptured = { uri -> viewModel.selectImage(uri.toString()) },
                    onError = viewModel::onCameraError,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (uiState.selectedImageUri != null) {
                AsyncImage(
                    model = Uri.parse(uiState.selectedImageUri),
                    contentDescription = stringResource(R.string.selected_photo_description),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = stringResource(R.string.photo_placeholder))
                }
            }

            if (!uiState.isCameraVisible) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val permissionGranted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA,
                            ) == PackageManager.PERMISSION_GRANTED
                            hasCameraPermission = permissionGranted
                            if (permissionGranted) {
                                viewModel.showCamera()
                            } else {
                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        enabled = !uiState.isSaving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.take_photo))
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                ),
                            )
                        },
                        enabled = !uiState.isSaving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.choose_photo))
                    }
                }
            }

            if (uiState.selectedImageUri != null &&
                !uiState.isCameraVisible &&
                !uiState.isSaved &&
                !uiState.isSaving
            ) {
                TextButton(onClick = viewModel::discardPhoto) {
                    Text(text = stringResource(R.string.discard_photo))
                }
            }

            uiState.error?.let { error ->
                Text(
                    text = stringResource(error.messageResource()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            if (uiState.selectedImageUri != null && !uiState.isSaved) {
                OutlinedTextField(
                    value = uiState.title,
                    onValueChange = viewModel::updateTitle,
                    enabled = !uiState.isSaving,
                    label = { Text(text = stringResource(R.string.title_label)) },
                    singleLine = true,
                    isError = uiState.error == AddCoinError.TITLE_REQUIRED ||
                        uiState.error == AddCoinError.DUPLICATE_TITLE,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            when {
                uiState.isSaving || uiState.isSaved -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                uiState.matchStatus == MatchingUiStatus.IN_PROGRESS -> {
                    MatchingProgress()
                }
                uiState.matchStatus == MatchingUiStatus.FAILED -> {
                    Text(
                        text = stringResource(R.string.matching_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = viewModel::retryMatching, modifier = Modifier.fillMaxWidth()) {
                        Text(text = stringResource(R.string.retry))
                    }
                    OutlinedButton(
                        onClick = viewModel::discardPhoto,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.discard_photo))
                    }
                }
                uiState.matchStatus == MatchingUiStatus.COMPLETED && uiState.photoDraft != null -> {
                    when {
                        uiState.matchesRejected -> {
                            Text(
                                text = stringResource(R.string.matches_rejected_message),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(
                                onClick = viewModel::saveCoin,
                                enabled = uiState.canSaveSeparately,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.save_as_new_coin))
                            }
                            OutlinedButton(
                                onClick = viewModel::discardPhoto,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.discard_photo))
                            }
                        }
                        uiState.matches.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.matching_no_results),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Button(
                                onClick = viewModel::saveCoin,
                                enabled = uiState.canSaveSeparately,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.add_photo))
                            }
                            OutlinedButton(
                                onClick = viewModel::discardPhoto,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.discard_photo))
                            }
                        }
                        else -> {
                            MatchingResults(
                                matches = uiState.matches,
                                storage = storage,
                                onAttach = viewModel::attachToCoin,
                                enabled = !uiState.isSaving,
                            )
                            OutlinedButton(
                                onClick = viewModel::rejectMatches,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.reject_matches))
                            }
                            OutlinedButton(
                                onClick = viewModel::discardPhoto,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.discard_photo))
                            }
                        }
                    }
                }
                uiState.selectedImageUri != null -> {
                    Button(onClick = viewModel::retryMatching, modifier = Modifier.fillMaxWidth()) {
                        Text(text = stringResource(R.string.retry))
                    }
                    OutlinedButton(
                        onClick = viewModel::discardPhoto,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.discard_photo))
                    }
                }
            }

            uiState.pendingCandidate?.let { candidate ->
                AlertDialog(
                    onDismissRequest = viewModel::cancelAttachConfirmation,
                    title = { Text(text = stringResource(R.string.confirm_attach_title)) },
                    text = {
                        Text(
                            text = stringResource(
                                R.string.non_exact_match_confirmation,
                                candidate.coin.id,
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = viewModel::confirmPendingAttach) {
                            Text(text = stringResource(R.string.confirm_attach))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = viewModel::cancelAttachConfirmation) {
                            Text(text = stringResource(R.string.cancel))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun MatchingProgress() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp,
        )
        Text(text = stringResource(R.string.matching_in_progress))
    }
}

@Composable
private fun MatchingResults(
    matches: List<CoinMatchCandidate>,
    storage: AndroidCoinImageStorage,
    onAttach: (CoinMatchCandidate) -> Unit,
    enabled: Boolean,
) {
    Text(
        text = stringResource(R.string.matching_results_title),
        style = MaterialTheme.typography.titleMedium,
    )
    matches.forEach { candidate ->
        MatchCandidateCard(
            candidate = candidate,
            storage = storage,
            onAttach = onAttach,
            enabled = enabled,
        )
    }
}

@Composable
private fun MatchCandidateCard(
    candidate: CoinMatchCandidate,
    storage: AndroidCoinImageStorage,
    onAttach: (CoinMatchCandidate) -> Unit,
    enabled: Boolean,
) {
    val imageFile = remember(candidate.image.fileName, storage) {
        runCatching { storage.fileFor(candidate.image.fileName) }.getOrNull()
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = imageFile,
                    contentDescription = stringResource(R.string.coin_thumbnail_description),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(72.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.coin_identifier, candidate.coin.id),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = candidate.coin.title.ifBlank { stringResource(R.string.no_title) },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.coin_photo_count,
                            candidate.photoCount,
                            candidate.photoCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = stringResource(
                            R.string.matching_candidate_confidence,
                            (candidate.score * 100).roundToInt(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Button(
                onClick = { onAttach(candidate) },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.attach_to_existing_coin))
            }
        }
    }
}

private fun AddCoinError.messageResource(): Int = when (this) {
    AddCoinError.NO_IMAGE -> R.string.error_no_image
    AddCoinError.CAMERA_PERMISSION_DENIED -> R.string.error_camera_permission_denied
    AddCoinError.CAMERA_ERROR -> R.string.error_camera
    AddCoinError.IMAGE_SAVE_FAILED -> R.string.error_image_save
    AddCoinError.SAVE_FAILED -> R.string.error_save
    AddCoinError.TITLE_REQUIRED -> R.string.error_title_required
    AddCoinError.DUPLICATE_TITLE -> R.string.error_duplicate_title
}
