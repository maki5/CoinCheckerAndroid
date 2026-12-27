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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.coinchecker.android.R
import com.coinchecker.android.data.matching.StoredVisualMatch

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
    val uiState by viewModel.uiState.collectAsState()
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

    BackHandler(enabled = uiState.isCameraVisible) {
        viewModel.hideCamera()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.add_coin_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.choose_photo))
                    }
                }
            }

            if (uiState.selectedImageUri != null && !uiState.isCameraVisible) {
                TextButton(onClick = viewModel::clearImage) {
                    Text(text = stringResource(R.string.remove_photo))
                }
            }

            uiState.error?.let { error ->
                Text(
                    text = stringResource(error.messageResource()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            OutlinedTextField(
                value = uiState.notes,
                onValueChange = viewModel::updateNotes,
                label = { Text(text = stringResource(R.string.notes_label)) },
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = viewModel::saveCoin,
                enabled = !uiState.isSaving && !uiState.isSaved,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.save_coin))
            }
            if (uiState.isSaving) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }

            MatchingResults(
                status = uiState.matchStatus,
                matches = uiState.matches,
            )
            if (uiState.isSaved && uiState.matchStatus != MatchingUiStatus.IN_PROGRESS) {
                Button(
                    onClick = onSaved,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.back_to_collection))
                }
            }
        }
    }
}

@Composable
private fun MatchingResults(
    status: MatchingUiStatus,
    matches: List<StoredVisualMatch>,
) {
    when (status) {
        MatchingUiStatus.IDLE -> Unit
        MatchingUiStatus.IN_PROGRESS -> {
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
        MatchingUiStatus.FAILED -> {
            Text(
                text = stringResource(R.string.matching_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        MatchingUiStatus.COMPLETED -> {
            if (matches.isEmpty()) {
                Text(text = stringResource(R.string.matching_no_results))
            } else {
                Text(
                    text = stringResource(R.string.matching_results_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                matches.forEach { match ->
                    Text(
                        text = stringResource(
                            R.string.matching_candidate,
                            match.imageId,
                            (match.score * 100).roundToInt(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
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
}
