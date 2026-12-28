package com.coinchecker.android.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.coinchecker.android.R
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.domain.CoinDuplicateCandidate
import com.coinchecker.android.domain.CoinWithImages

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateReviewScreen(
    coinId: Long,
    onBack: () -> Unit,
    onCoinClick: (Long) -> Unit,
    onAddPhotoClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DuplicateReviewViewModel = viewModel(
        factory = DuplicateReviewViewModelFactory(LocalContext.current, coinId),
    ),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val storage = remember(context) { AndroidCoinImageStorage(context) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.load()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.duplicate_review_title)) },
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
        when {
            uiState.isLoading -> Box(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            uiState.hasError -> ReviewMessage(
                modifier = Modifier.padding(innerPadding),
                message = stringResource(R.string.error_duplicate_review),
                actionLabel = stringResource(R.string.retry),
                onAction = viewModel::load,
            )
            uiState.coin == null -> ReviewMessage(
                modifier = Modifier.padding(innerPadding),
                message = stringResource(R.string.coin_not_found),
                actionLabel = stringResource(R.string.back),
                onAction = onBack,
            )
            else -> LazyColumn(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.similar_candidates_description),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                item {
                    Button(
                        onClick = onAddPhotoClick,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.add_photo_for_review))
                    }
                }
                if (uiState.candidates.isEmpty()) {
                    item {
                        ReviewMessage(
                            modifier = Modifier.fillMaxWidth(),
                            message = stringResource(R.string.no_duplicate_candidates),
                            actionLabel = null,
                            onAction = {},
                        )
                    }
                }
                items(items = uiState.candidates, key = { it.pairKey }) { candidate ->
                    ReviewCandidateCard(
                        candidate = candidate,
                        storage = storage,
                        onCoinClick = {
                            val targetId = if (candidate.targetCoin.coin.id == coinId) {
                                candidate.sourceCoin.coin.id
                            } else {
                                candidate.targetCoin.coin.id
                            }
                            onCoinClick(targetId)
                        },
                        onKeepSeparate = { viewModel.keepSeparate(candidate) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReviewCandidateCard(
    candidate: CoinDuplicateCandidate,
    storage: AndroidCoinImageStorage,
    onCoinClick: () -> Unit,
    onKeepSeparate: () -> Unit,
) {
    val title = if (candidate.sourceCoin.coin.id == candidate.targetCoin.coin.id) {
        stringResource(R.string.review_candidate_same_coin, candidate.targetCoin.coin.id)
    } else {
        stringResource(
            R.string.review_candidate_pair,
            candidate.sourceCoin.coin.id,
            candidate.targetCoin.coin.id,
        )
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(candidate.sourceImage, candidate.targetImage).forEach { image ->
                    val file = remember(image.fileName, storage) {
                        runCatching { storage.fileFor(image.fileName) }.getOrNull()
                    }
                    AsyncImage(
                        model = file,
                        contentDescription = stringResource(R.string.coin_thumbnail_description),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(72.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.matching_candidate_confidence,
                            (candidate.score.coerceIn(0f, 1f) * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.coin_photo_count,
                            candidate.targetCoin.images.size,
                            candidate.targetCoin.images.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            TextButton(onClick = onCoinClick, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.view_coin_details))
            }
            Button(onClick = onKeepSeparate, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.keep_separate))
            }
        }
    }
}

@Composable
private fun ReviewMessage(
    modifier: Modifier,
    message: String,
    actionLabel: String?,
    onAction: () -> Unit,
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
        if (actionLabel != null) {
            Button(onClick = onAction) {
                Text(text = actionLabel)
            }
        }
    }
}
