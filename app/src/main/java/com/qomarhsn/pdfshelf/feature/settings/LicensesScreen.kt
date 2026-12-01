package com.qomarhsn.pdfshelf.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Open-source licences (PRD F12), fully offline: the list of everything the app bundles,
 * each row opening the full licence text shipped in assets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(onOpenLicense: (String) -> Unit, modifier: Modifier = Modifier) {
    SettingsSubScreen(
        title = stringResource(R.string.settings_about_licenses),
        modifier = modifier,
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            LicenseRegistry.all.forEachIndexed { index, entry ->
                item(key = entry.id) {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(entry.nameRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = { Text(stringResource(entry.licenseLabelRes)) },
                        modifier = Modifier.clickable { onOpenLicense(entry.id) },
                    )
                    if (index != LicenseRegistry.all.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(start = 16.dp, end = 16.dp))
                    }
                }
            }
        }
    }
}

/**
 * The full text of one licence, read from assets (no network).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicenseTextScreen(licenseId: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val entry = LicenseRegistry.byId(licenseId)
    val context = LocalContext.current
    val text = produceState(initialValue = "", key1 = licenseId) {
        value = entry?.let { license ->
            withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open(license.assetPath).use { stream ->
                        stream.readBytes().decodeToString()
                    }
                }.getOrDefault("")
            }
        } ?: ""
    }
    SettingsSubScreen(
        title = entry?.let { stringResource(it.nameRes) } ?: stringResource(R.string.settings_about_licenses),
        onBack = onBack,
        modifier = modifier,
    ) { contentPadding ->
        if (text.value.isEmpty()) return@SettingsSubScreen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            Text(
                text = text.value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(contentPadding)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            )
        }
    }
}

/**
 * Shared chrome for the pushed settings screens: a back-carrying top bar and a body that
 * receives the screen padding. Kept narrow (600dp) on wide windows like the settings list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSubScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        val padding = PaddingValues(
            start = 0.dp,
            end = 0.dp,
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + 96.dp,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .wrapContentSize(Alignment.TopCenter),
        ) {
            Box(modifier = Modifier.widthIn(max = 600.dp)) { content(padding) }
        }
    }
}
