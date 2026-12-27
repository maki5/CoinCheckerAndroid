package com.coinchecker.android.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.coinchecker.android.R
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinWithImages

@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel(),
    onAddCoinClick: () -> Unit = {},
    onCoinClick: (Long) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.loadCoins()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    when {
        uiState.isLoading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        uiState.hasError && uiState.coins.isEmpty() -> {
            MainMessage(
                modifier = modifier,
                message = stringResource(R.string.error_collection),
                actionLabel = stringResource(R.string.retry),
                onAction = viewModel::loadCoins,
                onAddCoinClick = onAddCoinClick,
            )
        }
        uiState.coins.isEmpty() -> {
            MainMessage(
                modifier = modifier,
                message = stringResource(R.string.collection_empty_message),
                actionLabel = stringResource(R.string.add_coin),
                onAction = onAddCoinClick,
            )
        }
        else -> {
            SavedCoinList(
                modifier = modifier,
                coins = uiState.coins,
                isRefreshing = uiState.isRefreshing,
                isLoadingMore = uiState.isLoadingMore,
                hasRefreshError = uiState.hasError,
                hasLoadMoreError = uiState.hasLoadMoreError,
                canLoadMore = uiState.canLoadMore,
                onLoadMore = viewModel::loadNextPage,
                onRetryRefresh = viewModel::loadCoins,
                onAddCoinClick = onAddCoinClick,
                onCoinClick = onCoinClick,
            )
        }
    }
}

@Composable
private fun MainMessage(
    modifier: Modifier,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    onAddCoinClick: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onAction) {
            Text(text = actionLabel)
        }
        if (onAddCoinClick != null) {
            Button(onClick = onAddCoinClick) {
                Text(text = stringResource(R.string.add_coin))
            }
        }
    }
}

@Composable
private fun SavedCoinList(
    modifier: Modifier,
    coins: List<CoinWithImages>,
    isRefreshing: Boolean,
    isLoadingMore: Boolean,
    hasRefreshError: Boolean,
    hasLoadMoreError: Boolean,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    onRetryRefresh: () -> Unit,
    onAddCoinClick: () -> Unit,
    onCoinClick: (Long) -> Unit,
) {
    val context = LocalContext.current
    val storage = remember(context) { AndroidCoinImageStorage(context) }
    val listState = rememberSaveable(saver = LazyListState.Saver) {
        LazyListState()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
            )
            if (isRefreshing) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        }
        if (hasRefreshError) {
            Text(
                text = stringResource(R.string.error_collection),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onRetryRefresh) {
                Text(text = stringResource(R.string.retry))
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items = coins, key = { it.coin.id }) { coinWithImages ->
                SavedCoinRow(
                    coinWithImages = coinWithImages,
                    storage = storage,
                    onClick = { onCoinClick(coinWithImages.coin.id) },
                )
            }
            if (isLoadingMore) {
                item(key = "loading_more") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            if (hasLoadMoreError) {
                item(key = "load_more_error") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.error_load_more),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = onLoadMore) {
                            Text(text = stringResource(R.string.retry))
                        }
                    }
                }
            }
        }
        Button(
            onClick = onAddCoinClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.add_coin))
        }
    }

    LaunchedEffect(
        listState,
        canLoadMore,
        isRefreshing,
        isLoadingMore,
        hasRefreshError,
        hasLoadMoreError,
    ) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastVisibleIndex ->
                if (
                    lastVisibleIndex != null &&
                    canLoadMore &&
                    !isRefreshing &&
                    !isLoadingMore &&
                    !hasRefreshError &&
                    !hasLoadMoreError
                ) {
                    val totalItemsCount = listState.layoutInfo.totalItemsCount
                    if (lastVisibleIndex >= totalItemsCount - 2) onLoadMore()
                }
            }
    }
}

@Composable
private fun SavedCoinRow(
    coinWithImages: CoinWithImages,
    storage: AndroidCoinImageStorage,
    onClick: () -> Unit,
) {
    val image = coinWithImages.images.firstOrNull()
    val imageFile = remember(image?.fileName, storage) {
        image?.let { runCatching { storage.fileFor(it.fileName) }.getOrNull() }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (imageFile != null) {
            AsyncImage(
                model = imageFile,
                contentDescription = stringResource(R.string.coin_thumbnail_description),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(72.dp),
            )
        } else {
            Box(modifier = Modifier.size(72.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val notes = coinWithImages.coin.notes
            Text(
                text = if (notes.isBlank()) {
                    stringResource(R.string.coin_default_title)
                } else {
                    notes
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = pluralStringResource(
                    R.plurals.coin_photo_count,
                    coinWithImages.images.size,
                    coinWithImages.images.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
