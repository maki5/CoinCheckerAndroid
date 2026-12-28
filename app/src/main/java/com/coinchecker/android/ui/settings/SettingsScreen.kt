package com.coinchecker.android.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.coinchecker.android.R
import com.coinchecker.android.data.language.AppLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onLanguageChanged: () -> Unit = {},
    onDataRestored: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModelFactory(LocalContext.current),
    ),
) {
    val uiState by viewModel.uiState.collectAsState()
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri.toString())
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.inspectRestore(uri.toString())
    }

    LaunchedEffect(uiState.dataRestored) {
        if (uiState.dataRestored) {
            viewModel.consumeDataRestored()
            onDataRestored()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.settings_title)) },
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
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_language),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                Text(
                    text = stringResource(R.string.settings_language_description),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppLanguage.values().forEach { language ->
                        FilterChip(
                            selected = uiState.language == language,
                            onClick = {
                                if (uiState.language != language) {
                                    viewModel.selectLanguage(language)
                                    onLanguageChanged()
                                }
                            },
                            label = { Text(text = stringResource(language.labelResource())) },
                        )
                    }
                }
            }
            item {
                Text(
                    text = stringResource(R.string.settings_matching_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            item {
                Text(
                    text = stringResource(R.string.settings_matching_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            item {
                OutlinedTextField(
                    value = uiState.form.similarityThresholdPercent,
                    onValueChange = { value ->
                        viewModel.updateForm(
                            uiState.form.copy(similarityThresholdPercent = value),
                        )
                    },
                    label = { Text(text = stringResource(R.string.settings_similarity_threshold)) },
                    supportingText = {
                        Text(
                            text = stringResource(R.string.settings_similarity_threshold_description),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Text(
                    text = stringResource(R.string.settings_review_note),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (uiState.backupAvailable) {
                item {
                    Text(
                        text = stringResource(R.string.settings_backup_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                item {
                    Text(
                        text = stringResource(R.string.settings_backup_description),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = viewModel::requestExportConfirmation,
                            enabled = !uiState.isBackupWorking,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.backup_export))
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            enabled = !uiState.isBackupWorking,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.backup_import))
                        }
                    }
                }
                if (uiState.isBackupWorking) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            Text(text = stringResource(R.string.backup_working))
                        }
                    }
                }
                uiState.backupSuccess?.let { success ->
                    item {
                        Text(
                            text = stringResource(
                                if (success == BackupUiSuccess.EXPORT) {
                                    R.string.backup_export_success
                                } else {
                                    R.string.backup_restore_success
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                uiState.backupError?.let { error ->
                    item {
                        Text(
                            text = stringResource(error.messageResource()),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (uiState.hasError) {
                item {
                    Text(
                        text = stringResource(R.string.settings_error_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    if (uiState.showExportConfirmation) {
        AlertDialog(
            onDismissRequest = viewModel::dismissExportConfirmation,
            title = { Text(text = stringResource(R.string.backup_export_confirmation_title)) },
            text = { Text(text = stringResource(R.string.backup_export_confirmation_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissExportConfirmation()
                        exportLauncher.launch("coinchecker-backup-${System.currentTimeMillis()}.zip")
                    },
                ) {
                    Text(text = stringResource(R.string.backup_export))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissExportConfirmation) {
                    Text(text = stringResource(R.string.cancel))
                }
            },
        )
    }

    uiState.pendingRestore?.let { pending ->
        val coinCount = pluralStringResource(
            R.plurals.backup_coin_count,
            pending.summary.coinCount,
            pending.summary.coinCount,
        )
        val photoCount = pluralStringResource(
            R.plurals.backup_photo_count,
            pending.summary.imageCount,
            pending.summary.imageCount,
        )
        val existingCoinCount = pluralStringResource(
            R.plurals.backup_coin_count,
            pending.existingCoinCount,
            pending.existingCoinCount,
        )
        AlertDialog(
            onDismissRequest = {
                if (!uiState.isBackupWorking) viewModel.cancelRestore()
            },
            title = { Text(text = stringResource(R.string.backup_restore_confirmation_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.backup_restore_summary,
                            coinCount,
                            photoCount,
                        ),
                    )
                    if (pending.hasExistingData) {
                        Text(
                            text = if (pending.existingCoinCount > 0) {
                                stringResource(
                                    R.string.backup_restore_replace_warning,
                                    existingCoinCount,
                                )
                            } else {
                                stringResource(R.string.backup_restore_replace_warning_generic)
                            },
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text(text = stringResource(R.string.backup_restore_settings_note))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmRestore,
                    enabled = !uiState.isBackupWorking,
                ) {
                    Text(
                        text = stringResource(
                            if (pending.hasExistingData) {
                                R.string.backup_restore_replace
                            } else {
                                R.string.backup_restore
                            },
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelRestore,
                    enabled = !uiState.isBackupWorking,
                ) {
                    Text(text = stringResource(R.string.cancel))
                }
            },
        )
    }
}

private fun BackupUiError.messageResource(): Int = when (this) {
    BackupUiError.INVALID_FILE -> R.string.backup_error_invalid
    BackupUiError.UNSUPPORTED -> R.string.backup_error_unsupported
    BackupUiError.CONFLICT -> R.string.backup_error_conflict
    BackupUiError.IO -> R.string.backup_error_io
}

private fun AppLanguage.labelResource(): Int = when (this) {
    AppLanguage.ENGLISH -> R.string.language_english
    AppLanguage.ROMANIAN -> R.string.language_romanian
}
