package com.coinchecker.android.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.coinchecker.android.R
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinWithImages
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoinDetailScreen(
    coinId: Long,
    onBack: () -> Unit,
    onDeleted: () -> Unit = {},
    onSaved: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: CoinDetailViewModel = viewModel(
        factory = CoinDetailViewModelFactory(LocalContext.current, coinId),
    ),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val storage = remember(context) { AndroidCoinImageStorage(context) }
    var showDeleteConfirmation by rememberSaveable { mutableStateOf(false) }
    var pendingImageId by rememberSaveable { mutableStateOf<Long?>(null) }
    var previousSaved by remember { mutableStateOf(uiState.isSaved) }
    val coin = uiState.coin
    val imagePendingDeletion = coin?.images?.firstOrNull { it.id == pendingImageId }

    LaunchedEffect(uiState.isDeleted) {
        if (uiState.isDeleted) onDeleted()
    }
    LaunchedEffect(uiState.isSaved) {
        if (uiState.isSaved && !previousSaved) onSaved()
        previousSaved = uiState.isSaved
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.coin_detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    if (coin != null && !uiState.isDeleting && !uiState.isDeletingImage) {
                        TextButton(onClick = { showDeleteConfirmation = true }) {
                            Text(text = stringResource(R.string.delete))
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .padding(innerPadding)
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            coin == null -> {
                val message = when (uiState.error) {
                    CoinDetailError.LOAD_FAILED -> stringResource(R.string.error_coin_load)
                    else -> stringResource(R.string.coin_not_found)
                }
                DetailMessage(
                    modifier = Modifier.padding(innerPadding),
                    message = message,
                    onRetry = if (uiState.error == CoinDetailError.LOAD_FAILED) {
                        { viewModel.loadCoin() }
                    } else {
                        null
                    },
                )
            }
            else -> {
                CoinDetailContent(
                    modifier = Modifier.padding(innerPadding),
                    coin = coin,
                    title = uiState.title,
                    isSaving = uiState.isSaving,
                    isDeleting = uiState.isDeleting,
                    isDeletingImage = uiState.isDeletingImage,
                    isSaved = uiState.isSaved,
                    error = uiState.error,
                    storage = storage,
                    onTitleChange = viewModel::updateTitle,
                    onSaveTitle = viewModel::saveTitle,
                    onDeleteImage = { pendingImageId = it.id },
                )
            }
        }
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text(text = stringResource(R.string.delete_coin)) },
            text = { Text(text = stringResource(R.string.delete_coin_confirmation)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmation = false
                        viewModel.deleteCoin()
                    },
                ) {
                    Text(text = stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(text = stringResource(R.string.cancel))
                }
            },
        )
    }

    imagePendingDeletion?.let { image ->
        AlertDialog(
            onDismissRequest = { pendingImageId = null },
            title = { Text(text = stringResource(R.string.delete_photo)) },
            text = {
                Text(
                    text = stringResource(R.string.delete_photo_confirmation, image.coinId),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingImageId = null
                        viewModel.deleteImage(image.id)
                    },
                ) {
                    Text(text = stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImageId = null }) {
                    Text(text = stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun CoinDetailContent(
    modifier: Modifier,
    coin: CoinWithImages,
    title: String,
    isSaving: Boolean,
    isDeleting: Boolean,
    isDeletingImage: Boolean,
    isSaved: Boolean,
    error: CoinDetailError?,
    storage: AndroidCoinImageStorage,
    onTitleChange: (String) -> Unit,
    onSaveTitle: () -> Unit,
    onDeleteImage: (CoinImage) -> Unit,
) {
    val dateLocale = LocalConfiguration.current.locales[0]
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.coin_identifier, coin.coin.id),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        item {
            Text(
                text = stringResource(
                    R.string.coin_created,
                    DateFormat.getDateInstance(DateFormat.DEFAULT, dateLocale).format(Date(coin.coin.createdAt)),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                label = { Text(text = stringResource(R.string.title_label)) },
                enabled = !isSaving && !isDeleting && !isDeletingImage,
                singleLine = true,
                isError = error == CoinDetailError.TITLE_REQUIRED ||
                    error == CoinDetailError.DUPLICATE_TITLE,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Button(
                onClick = onSaveTitle,
                enabled = !isSaving && !isDeleting && !isDeletingImage && title != coin.coin.title,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.save_title))
            }
            if (isSaving) {
                CenteredProgress()
            }
            if (isSaved) {
                Text(
                    text = stringResource(R.string.title_saved),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (error != null) {
                Text(
                    text = stringResource(error.messageResource()),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (isDeleting || isDeletingImage) {
                CenteredProgress()
            }
        }
        item {
            Text(
                text = stringResource(R.string.attached_photos),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (coin.images.isEmpty()) {
            item {
                Text(text = stringResource(R.string.no_attached_photos))
            }
        }
        items(items = coin.images, key = { it.id }) { image ->
            CoinDetailImage(
                image = image,
                storage = storage,
                deleteEnabled = !isSaving && !isDeleting && !isDeletingImage,
                onDelete = { onDeleteImage(image) },
            )
        }
    }
}

@Composable
private fun CenteredProgress() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun CoinDetailImage(
    image: CoinImage,
    storage: AndroidCoinImageStorage,
    onDelete: () -> Unit,
    deleteEnabled: Boolean = true,
) {
    val imageFile = remember(image.fileName, storage) {
        runCatching { storage.fileFor(image.fileName) }.getOrNull()
    }
    val deleteDescription = stringResource(
        R.string.delete_photo_description,
        image.id,
        image.coinId,
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        AsyncImage(
            model = imageFile,
            contentDescription = stringResource(R.string.coin_detail_image_description, image.id),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp),
        )
        TextButton(
            onClick = onDelete,
            enabled = deleteEnabled,
            modifier = Modifier
                .align(Alignment.End)
                .semantics { contentDescription = deleteDescription },
        ) {
            Text(text = stringResource(R.string.delete_photo))
        }
    }
}

@Composable
private fun DetailMessage(
    modifier: Modifier,
    message: String,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onRetry) {
                Text(text = stringResource(R.string.retry))
            }
        }
    }
}

private fun CoinDetailError.messageResource(): Int = when (this) {
    CoinDetailError.LOAD_FAILED -> R.string.error_coin_load
    CoinDetailError.NOT_FOUND -> R.string.coin_not_found
    CoinDetailError.SAVE_FAILED -> R.string.error_save_title
    CoinDetailError.DELETE_FAILED -> R.string.error_delete_coin
    CoinDetailError.DELETE_IMAGE_FAILED -> R.string.error_delete_photo
    CoinDetailError.TITLE_REQUIRED -> R.string.error_title_required
    CoinDetailError.DUPLICATE_TITLE -> R.string.error_duplicate_title
}
