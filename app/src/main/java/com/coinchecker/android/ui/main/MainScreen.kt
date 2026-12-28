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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.coinchecker.android.domain.CoinImage
import com.coinchecker.android.domain.CoinVisualGroup
import com.coinchecker.android.domain.CoinWithImages

@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel(),
    onCoinClick: (Long) -> Unit = {},
    onReviewClick: (Long) -> Unit = {},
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

    val hasCollection = uiState.coins.isNotEmpty() || uiState.allCoins.isNotEmpty()
    val needsSnapshot = uiState.viewMode != CollectionViewMode.ALL || uiState.searchQuery.isNotBlank()
    val snapshotUnavailable = needsSnapshot && uiState.allCoins.isEmpty()
    val snapshotLoading = snapshotUnavailable && (uiState.isLoading || uiState.isRefreshing)
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CollectionHeader(
            isRefreshing = uiState.isRefreshing,
            totalCoinCount = uiState.totalCoinCount,
            uniqueTokenCount = uiState.uniqueTokenCount,
        )
        CollectionFilters(
            selected = uiState.viewMode,
            onSelect = viewModel::setViewMode,
        )
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = viewModel::setSearchQuery,
            label = { Text(text = stringResource(R.string.search_coins)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        when {
            (uiState.isLoading && !hasCollection) || snapshotLoading -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            uiState.hasError && (!hasCollection || snapshotUnavailable) -> {
                MainMessage(
                    modifier = Modifier.weight(1f),
                    message = stringResource(R.string.error_collection),
                    actionLabel = stringResource(R.string.retry),
                    onAction = viewModel::loadCoins,
                )
            }
            uiState.viewMode == CollectionViewMode.SIMILAR && uiState.hasError -> {
                MainMessage(
                    modifier = Modifier.weight(1f),
                    message = stringResource(R.string.error_collection),
                    actionLabel = stringResource(R.string.retry),
                    onAction = viewModel::loadCoins,
                )
            }
            uiState.viewMode == CollectionViewMode.SIMILAR -> {
                SimilarCoinsContent(
                    modifier = Modifier.weight(1f),
                    groups = uiState.visibleSimilarGroups,
                    searchQuery = uiState.searchQuery,
                    storage = rememberCoinStorage(),
                    onCoinClick = onCoinClick,
                    onReviewClick = onReviewClick,
                    onClearSearch = viewModel::clearSearch,
                )
            }
            uiState.visibleCoins.isEmpty() -> {
                EmptyCollectionMessage(
                    modifier = Modifier.weight(1f),
                    viewMode = uiState.viewMode,
                    hasSearch = uiState.searchQuery.isNotBlank(),
                    onClearSearch = viewModel::clearSearch,
                )
            }
            else -> {
                SavedCoinCollection(
                    modifier = Modifier.weight(1f),
                    coins = uiState.visibleCoins,
                    isLoadingMore = uiState.isLoadingMore,
                    hasRefreshError = uiState.hasError,
                    hasLoadMoreError = uiState.hasLoadMoreError,
                    canLoadMore = uiState.canLoadMore &&
                        uiState.viewMode == CollectionViewMode.ALL &&
                        uiState.searchQuery.isBlank(),
                    onLoadMore = viewModel::loadNextPage,
                    onRetryRefresh = viewModel::loadCoins,
                    onCoinClick = onCoinClick,
                    storage = rememberCoinStorage(),
                )
            }
        }
    }
}

@Composable
private fun rememberCoinStorage(): AndroidCoinImageStorage {
    val context = LocalContext.current
    return remember(context) { AndroidCoinImageStorage(context) }
}

@Composable
private fun CollectionHeader(
    isRefreshing: Boolean,
    totalCoinCount: Int?,
    uniqueTokenCount: Int?,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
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
        if (totalCoinCount != null && uniqueTokenCount != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.collection_total_coins, totalCoinCount),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.collection_unique_tokens, uniqueTokenCount),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CollectionFilters(
    selected: CollectionViewMode,
    onSelect: (CollectionViewMode) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == CollectionViewMode.ALL,
            onClick = { onSelect(CollectionViewMode.ALL) },
            label = { Text(text = stringResource(R.string.collection_view_all)) },
        )
        FilterChip(
            selected = selected == CollectionViewMode.UNIQUE,
            onClick = { onSelect(CollectionViewMode.UNIQUE) },
            label = { Text(text = stringResource(R.string.collection_view_unique)) },
        )
        FilterChip(
            selected = selected == CollectionViewMode.SIMILAR,
            onClick = { onSelect(CollectionViewMode.SIMILAR) },
            label = { Text(text = stringResource(R.string.collection_view_similar)) },
        )
    }
}

@Composable
private fun MainMessage(
    modifier: Modifier,
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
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
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(24.dp))
            Button(onClick = onAction) {
                Text(text = actionLabel)
            }
        }
    }
}

@Composable
private fun EmptyCollectionMessage(
    modifier: Modifier,
    viewMode: CollectionViewMode,
    hasSearch: Boolean,
    onClearSearch: () -> Unit,
) {
    val message = when {
        hasSearch -> stringResource(R.string.no_search_results)
        viewMode == CollectionViewMode.UNIQUE -> stringResource(R.string.unique_empty_message)
        viewMode == CollectionViewMode.SIMILAR -> stringResource(R.string.similar_empty_message)
        else -> stringResource(R.string.collection_empty_message)
    }
    MainMessage(
        modifier = modifier,
        message = message,
        actionLabel = if (hasSearch) stringResource(R.string.clear_search) else null,
        onAction = if (hasSearch) onClearSearch else null,
    )
}

@Composable
private fun SavedCoinCollection(
    modifier: Modifier,
    coins: List<CoinWithImages>,
    isLoadingMore: Boolean,
    hasRefreshError: Boolean,
    hasLoadMoreError: Boolean,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    onRetryRefresh: () -> Unit,
    onCoinClick: (Long) -> Unit,
    storage: AndroidCoinImageStorage,
) {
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
    SavedCoinGrid(
        coins = coins,
        isLoadingMore = isLoadingMore,
        hasLoadMoreError = hasLoadMoreError,
        canLoadMore = canLoadMore,
        onLoadMore = onLoadMore,
        onCoinClick = onCoinClick,
        storage = storage,
        modifier = modifier,
    )
}

@Composable
private fun SavedCoinGrid(
    modifier: Modifier,
    coins: List<CoinWithImages>,
    isLoadingMore: Boolean,
    hasLoadMoreError: Boolean,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
    onCoinClick: (Long) -> Unit,
    storage: AndroidCoinImageStorage,
) {
    val gridState = rememberSaveable(
        saver = androidx.compose.foundation.lazy.grid.LazyGridState.Saver,
    ) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gridItems(items = coins, key = { it.coin.id }) { coinWithImages ->
            SavedCoinGridCard(
                coinWithImages = coinWithImages,
                storage = storage,
                onClick = { onCoinClick(coinWithImages.coin.id) },
            )
        }
        paginationItems(
            isLoadingMore = isLoadingMore,
            hasLoadMoreError = hasLoadMoreError,
            onLoadMore = onLoadMore,
        )
    }
    LaunchedEffect(gridState, canLoadMore, isLoadingMore, hasLoadMoreError, onLoadMore) {
        snapshotFlow {
            gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to
                gridState.layoutInfo.totalItemsCount
        }.collect { (lastVisibleIndex, totalItemsCount) ->
            if (
                lastVisibleIndex != null &&
                canLoadMore &&
                !isLoadingMore &&
                !hasLoadMoreError &&
                lastVisibleIndex >= totalItemsCount - 2
            ) {
                onLoadMore()
            }
        }
    }
}

private fun LazyGridScope.paginationItems(
    isLoadingMore: Boolean,
    hasLoadMoreError: Boolean,
    onLoadMore: () -> Unit,
) {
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
            LoadMoreError(onLoadMore = onLoadMore)
        }
    }
}

@Composable
private fun LoadMoreError(onLoadMore: () -> Unit) {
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

@Composable
private fun SavedCoinGridCard(
    coinWithImages: CoinWithImages,
    storage: AndroidCoinImageStorage,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CoinThumbnail(
                coinWithImages = coinWithImages,
                storage = storage,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            )
            CoinTitle(coinWithImages = coinWithImages)
            CoinPhotoCount(coinWithImages = coinWithImages)
        }
    }
}

@Composable
private fun CoinThumbnail(
    coinWithImages: CoinWithImages,
    storage: AndroidCoinImageStorage,
    modifier: Modifier = Modifier,
) {
    CoinImageThumbnail(
        image = coinWithImages.images.firstOrNull(),
        storage = storage,
        modifier = modifier,
    )
}

@Composable
private fun CoinImageThumbnail(
    image: CoinImage?,
    storage: AndroidCoinImageStorage,
    modifier: Modifier = Modifier,
) {
    val imageFile = remember(image?.fileName, storage) {
        image?.let { runCatching { storage.fileFor(it.fileName) }.getOrNull() }
    }
    if (imageFile != null) {
        AsyncImage(
            model = imageFile,
            contentDescription = stringResource(R.string.coin_thumbnail_description),
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier)
    }
}

@Composable
private fun CoinTitle(coinWithImages: CoinWithImages) {
    val title = coinWithImages.coin.title
    Text(
        text = if (title.isBlank()) {
            stringResource(R.string.coin_default_title)
        } else {
            title
        },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun CoinPhotoCount(coinWithImages: CoinWithImages) {
    Text(
        text = pluralStringResource(
            R.plurals.coin_photo_count,
            coinWithImages.images.size,
            coinWithImages.images.size,
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun SimilarCoinsContent(
    modifier: Modifier,
    groups: List<CoinVisualGroup>,
    searchQuery: String,
    storage: AndroidCoinImageStorage,
    onCoinClick: (Long) -> Unit,
    onReviewClick: (Long) -> Unit,
    onClearSearch: () -> Unit,
) {
    if (groups.isEmpty()) {
        MainMessage(
            modifier = modifier,
            message = if (searchQuery.isBlank()) {
                stringResource(R.string.similar_empty_message)
            } else {
                stringResource(R.string.no_search_results)
            },
            actionLabel = if (searchQuery.isBlank()) null else stringResource(R.string.clear_search),
            onAction = if (searchQuery.isBlank()) null else onClearSearch,
        )
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.similar_candidates_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        gridItems(items = groups, key = { it.key }) { group ->
            CoinVisualGroupCard(
                group = group,
                storage = storage,
                onCoinClick = { onCoinClick(group.representativeCoinId) },
                onReviewClick = { onReviewClick(group.representativeCoinId) },
            )
        }
    }
}

@Composable
private fun CoinVisualGroupCard(
    group: CoinVisualGroup,
    storage: AndroidCoinImageStorage,
    onCoinClick: () -> Unit,
    onReviewClick: () -> Unit,
) {
    val coinIds = group.coins.joinToString { it.coin.id.toString() }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                group.images.take(2).forEach { image ->
                    CoinImageThumbnail(
                        image = image,
                        storage = storage,
                        modifier = Modifier.weight(1f).height(88.dp),
                    )
                }
            }
            Text(
                text = if (group.coins.size == 1) {
                    stringResource(R.string.coin_identifier, group.coins.first().coin.id)
                } else {
                    stringResource(R.string.similar_group_coins, coinIds)
                },
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = pluralStringResource(
                    R.plurals.coin_photo_count,
                    group.images.size,
                    group.images.size,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onCoinClick, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.view_coin_details))
            }
            Button(onClick = onReviewClick, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.review_duplicates))
            }
        }
    }
}
