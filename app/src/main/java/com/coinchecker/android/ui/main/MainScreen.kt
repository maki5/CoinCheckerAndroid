package com.coinchecker.android.ui.main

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
) {
    val uiState by viewModel.uiState.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.loadCoins()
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
        uiState.hasError -> {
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
                onAddCoinClick = onAddCoinClick,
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
    onAddCoinClick: () -> Unit,
) {
    val context = LocalContext.current
    val storage = remember(context) { AndroidCoinImageStorage(context) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items = coins, key = { it.coin.id }) { coinWithImages ->
                SavedCoinRow(
                    coinWithImages = coinWithImages,
                    storage = storage,
                )
            }
        }
        Button(
            onClick = onAddCoinClick,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.add_coin))
        }
    }
}

@Composable
private fun SavedCoinRow(
    coinWithImages: CoinWithImages,
    storage: AndroidCoinImageStorage,
) {
    val image = coinWithImages.images.firstOrNull()
    val imageFile = image?.let { runCatching { storage.fileFor(it.fileName) }.getOrNull() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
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
            val identity = coinWithImages.coin.identity
            Text(
                text = stringResource(
                    R.string.coin_summary,
                    identity.denomination,
                    identity.currency,
                    identity.country,
                ),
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
