package com.qomarhsn.pdfshelf.feature.settings

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode
import com.qomarhsn.pdfshelf.core.ui.theme.PdfshelfTypography
import com.qomarhsn.pdfshelf.feature.backup.BackupFlow
import com.qomarhsn.pdfshelf.feature.backup.BackupNotice
import com.qomarhsn.pdfshelf.feature.backup.BackupViewModel

/**
 * Settings, a plain grouped list (UX screen 7): appearance (theme, true black, dynamic
 * colour), library layout, reading defaults, language (system picker on Android 13+),
 * backup and restore (PRD F12). Nothing here is a dead control: dynamic colour hides below
 * Android 12 and the language row hides below Android 13, where the system picker does not
 * exist (see .plan/STATE.md Decisions).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(modifier: Modifier = Modifier, onOpenLicenses: () -> Unit = {}) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)
    val backupViewModel: BackupViewModel = viewModel(factory = BackupViewModel.Factory)
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val backupState by backupViewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val backupFileName = stringResource(R.string.backup_file_name)

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) backupViewModel.export(uri.toString()) }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) backupViewModel.readBackup(uri.toString()) }

    val languageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { /* the system language screen applies changes itself */ }

    // Custom ROMs can lack the per-app language screen; a row that would crash on
    // launch must not exist (Waydroid's LineageOS build is one such ROM).
    val localeSettingsResolvable = remember {
        context.packageManager.queryIntentActivities(languageSettingsIntent(context), 0).isNotEmpty()
    }

    val exported = stringResource(R.string.backup_exported)
    val exportFailed = stringResource(R.string.backup_export_failed)
    val readFailed = stringResource(R.string.backup_read_failed)
    val restoreFailed = stringResource(R.string.backup_restore_failed)
    LaunchedEffect(backupState.notice) {
        val message = when (backupState.notice) {
            BackupNotice.Exported -> exported
            BackupNotice.ExportFailed -> exportFailed
            BackupNotice.ReadFailed -> readFailed
            BackupNotice.ImportFailed -> restoreFailed
            else -> null
        } ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        backupViewModel.noticeShown()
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
            modifier = Modifier
                .fillMaxSize()
                .wrapContentSize(Alignment.TopCenter)
                .widthIn(max = 600.dp),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item {
                SectionHeader(stringResource(R.string.settings_section_appearance))
            }
            item {
                ChoiceRow(
                    label = stringResource(R.string.settings_theme_label),
                    options = listOf(
                        stringResource(R.string.settings_theme_system),
                        stringResource(R.string.settings_theme_light),
                        stringResource(R.string.settings_theme_dark),
                    ),
                    selected = settings.themeMode.ordinal,
                ) { index ->
                    viewModel.setThemeMode(ThemeMode.entries[index])
                }
            }
            item {
                SwitchRow(
                    label = stringResource(R.string.settings_amoled),
                    supporting = stringResource(R.string.settings_amoled_support),
                    checked = settings.amoled,
                    onChecked = viewModel::setAmoled,
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item {
                    SwitchRow(
                        label = stringResource(R.string.settings_dynamic_color),
                        supporting = stringResource(R.string.settings_dynamic_color_support),
                        checked = settings.dynamicColor,
                        onChecked = viewModel::setDynamicColor,
                    )
                }
            }
            item {
                SectionHeader(stringResource(R.string.settings_section_library))
            }
            item {
                ChoiceRow(
                    label = stringResource(R.string.settings_view_mode_label),
                    options = listOf(
                        stringResource(R.string.settings_view_mode_grid),
                        stringResource(R.string.settings_view_mode_list),
                    ),
                    selected = settings.libraryViewMode.ordinal,
                ) { index ->
                    viewModel.setLibraryViewMode(LibraryViewMode.entries[index])
                }
            }
            item {
                SectionHeader(stringResource(R.string.settings_section_reading))
            }
            item {
                ChoiceRow(
                    label = stringResource(R.string.settings_reading_mode_label),
                    options = listOf(
                        stringResource(R.string.reader_mode_continuous),
                        stringResource(R.string.reader_mode_paged),
                    ),
                    selected = settings.defaultReadingMode.ordinal,
                ) { index ->
                    viewModel.setDefaultReadingMode(ReadingMode.entries[index])
                }
            }
            item {
                SwitchRow(
                    label = stringResource(R.string.settings_keep_screen_on),
                    supporting = stringResource(R.string.settings_keep_screen_on_support),
                    checked = settings.keepScreenOn,
                    onChecked = viewModel::setKeepScreenOn,
                )
            }
            item {
                SwitchRow(
                    label = stringResource(R.string.settings_crop_margins_default),
                    supporting = stringResource(R.string.settings_crop_margins_default_support),
                    checked = settings.cropMarginsByDefault,
                    onChecked = viewModel::setCropMarginsByDefault,
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && localeSettingsResolvable) {
                item {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.settings_language)) },
                        supportingContent = { Text(stringResource(R.string.settings_language_support)) },
                        modifier = Modifier.clickable {
                            languageLauncher.launch(languageSettingsIntent(context))
                        },
                    )
                }
            }
            item {
                SectionHeader(stringResource(R.string.settings_section_backup))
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
            item {
                SectionHeader(stringResource(R.string.settings_section_about))
            }
            item {
                AboutBlock()
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_about_licenses)) },
                    supportingContent = { Text(stringResource(R.string.settings_about_licenses_support)) },
                    modifier = Modifier.clickable { onOpenLicenses() },
                )
            }
        }
    }

    BackupFlow(
        state = backupState,
        onRestore = backupViewModel::restore,
        onCancelPending = backupViewModel::cancelPending,
        onCancelTask = backupViewModel::cancelTask,
        onNoticeShown = backupViewModel::noticeShown,
    )
}

/** Section label of the grouped list; announced as a heading by screen readers. */
@Composable
private fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/**
 * A labelled segmented choice (theme, layout, reading mode). The label belongs to the row so
 * TalkBack reads it before the options.
 */
@Composable
private fun ChoiceRow(
    label: String,
    options: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        )
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp),
        ) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = selected == index,
                    onClick = { onSelect(index) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = { Text(option) },
                )
            }
        }
    }
}

/**
 * Switch row as one reachable target: the whole row toggles and is announced as a switch,
 * while the visual [Switch] is display-only (onCheckedChange null).
 */
@Composable
private fun SwitchRow(
    label: String,
    supporting: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(supporting) },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        modifier = modifier.toggleable(
            value = checked,
            onValueChange = onChecked,
            role = Role.Switch,
        ),
    )
}

/**
 * App identity block: the name set in Literata (the one serif moment of the app, see
 * .plan/UX.md) with the quiet version line under it.
 */
@Composable
private fun AboutBlock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember(context.packageName) {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }
    Column(modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
        Text(text = stringResource(R.string.app_name), style = PdfshelfTypography.titleLarge)
        Text(
            text = stringResource(R.string.settings_about_version, version),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** System screen for per-app languages (Android 13+). */
private fun languageSettingsIntent(context: android.content.Context) =
    Intent("android.settings.APP_LOCALE_SETTINGS")
        .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)

/** Document providers are loose about backup MIME types, so accept the common ones. */
private val BackupMimeTypes = arrayOf("application/json", "text/plain", "application/octet-stream")
