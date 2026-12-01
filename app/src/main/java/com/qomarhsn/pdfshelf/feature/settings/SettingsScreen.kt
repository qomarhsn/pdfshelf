package com.qomarhsn.pdfshelf.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.feature.backup.BackupFlow
import com.qomarhsn.pdfshelf.feature.backup.BackupNotice
import com.qomarhsn.pdfshelf.feature.backup.BackupViewModel

/**
 * Settings, plain grouped list (UX screen 7). M6 adds the backup and restore entries; the rest
 * of the list (theme, reading defaults, about) arrives with the settings milestone (M7).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val viewModel: BackupViewModel = viewModel(factory = BackupViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val backupFileName = stringResource(R.string.backup_file_name)

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) viewModel.export(uri.toString()) }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.readBackup(uri.toString()) }

    val exported = stringResource(R.string.backup_exported)
    val exportFailed = stringResource(R.string.backup_export_failed)
    val readFailed = stringResource(R.string.backup_read_failed)
    val restoreFailed = stringResource(R.string.backup_restore_failed)
    LaunchedEffect(state.notice) {
        val message = when (state.notice) {
            BackupNotice.Exported -> exported
            BackupNotice.ExportFailed -> exportFailed
            BackupNotice.ReadFailed -> readFailed
            BackupNotice.ImportFailed -> restoreFailed
            else -> null
        } ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        viewModel.noticeShown()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_settings)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            start = 0.dp,
            end = 0.dp,
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + 96.dp,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_section_backup),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_export_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_export_support)) },
                    leadingContent = { Icon(Icons.Outlined.FileUpload, contentDescription = null) },
                    modifier = Modifier.clickable { createDocument.launch(backupFileName) },
                )
            }
            item { HorizontalDivider(modifier = Modifier.padding(start = 72.dp)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_restore_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_restore_support)) },
                    leadingContent = { Icon(Icons.Outlined.FileDownload, contentDescription = null) },
                    modifier = Modifier.clickable { openDocument.launch(BackupMimeTypes) },
                )
            }
        }
    }

    BackupFlow(
        state = state,
        onRestore = viewModel::restore,
        onCancelPending = viewModel::cancelPending,
        onCancelTask = viewModel::cancelTask,
        onNoticeShown = viewModel::noticeShown,
    )
}

/** Document providers are loose about backup MIME types, so accept the common ones. */
private val BackupMimeTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
