package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.ui.ProgressDialog

/**
 * The whole scan flow as dialogs (UX screen 8): walking the folder, the preview with its two
 * choices, the add loop with cancel, then a summary of what happened and why.
 */
@Composable
fun ScanFlow(
    state: ScanState,
    fallbackName: String,
    onStart: (perFolderShelves: Boolean, skipKnown: Boolean) -> Unit,
    onCancel: () -> Unit,
    onDismissPreview: () -> Unit,
    onSummaryShown: () -> Unit,
    onFailureShown: () -> Unit,
) {
    val preview = state.preview
    val running = state.running
    when {
        state.looking -> ProgressDialog(
            title = stringResource(R.string.scan_looking_title),
            message = stringResource(R.string.scan_looking_text, fallbackName),
            cancelLabel = stringResource(R.string.action_cancel),
            onCancel = onCancel,
        )

        preview != null -> ScanPreviewDialog(
            preview = preview,
            onStart = onStart,
            onDismiss = onDismissPreview,
        )

        running != null -> ProgressDialog(
            title = stringResource(R.string.scan_progress_title),
            message = stringResource(R.string.scan_progress_text, running.done, running.total),
            done = running.done,
            total = running.total,
            cancelLabel = stringResource(R.string.action_cancel),
            onCancel = onCancel,
        )

        state.summary != null -> ScanSummaryDialog(summary = state.summary, onDone = onSummaryShown)

        state.failed -> AlertDialog(
            onDismissRequest = onFailureShown,
            title = { Text(stringResource(R.string.scan_failed_title)) },
            text = { Text(stringResource(R.string.scan_failed_text)) },
            confirmButton = {
                TextButton(onClick = onFailureShown) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@Composable
private fun ScanPreviewDialog(
    preview: ScanPreview,
    onStart: (perFolderShelves: Boolean, skipKnown: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var skipKnown by remember(preview) { mutableStateOf(true) }
    var perFolderShelves by remember(preview) { mutableStateOf(true) }
    val count = preview.pdfs.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scan_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (count == 0) {
                        stringResource(R.string.scan_preview_empty)
                    } else {
                        pluralStringResource(R.plurals.scan_found_pdfs, count, count, preview.rootName)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (preview.folderCount > 0) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.scan_subfolders,
                            preview.folderCount,
                            preview.folderCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (count > 0) {
                    CheckRow(
                        checked = skipKnown,
                        label = stringResource(R.string.scan_option_skip_known),
                        onCheckedChange = { skipKnown = it },
                    )
                    if (preview.folderCount > 0) {
                        CheckRow(
                            checked = perFolderShelves,
                            label = stringResource(R.string.scan_option_per_folder),
                            onCheckedChange = { perFolderShelves = it },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = count > 0,
                onClick = { onStart(perFolderShelves, skipKnown) },
            ) { Text(stringResource(R.string.scan_start)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun CheckRow(checked: Boolean, label: String, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ScanSummaryDialog(summary: ScanSummary, onDone: () -> Unit) {
    val lines = buildList {
        if (summary.added > 0) {
            add(pluralStringResource(R.plurals.import_added, summary.added, summary.added))
        }
        if (summary.skipped > 0) {
            add(pluralStringResource(R.plurals.import_duplicates, summary.skipped, summary.skipped))
        }
        if (summary.failedUnreadable > 0) {
            add(pluralStringResource(R.plurals.scan_unreadable, summary.failedUnreadable, summary.failedUnreadable))
        }
        if (summary.failedNotPdf > 0) {
            add(pluralStringResource(R.plurals.scan_not_pdf, summary.failedNotPdf, summary.failedNotPdf))
        }
        if (summary.shelvesCreated > 0) {
            add(pluralStringResource(R.plurals.scan_shelves_created, summary.shelvesCreated, summary.shelvesCreated))
        }
        if (isEmpty()) add(stringResource(R.string.scan_done_nothing))
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.scan_done_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lines.forEach { line ->
                    Text(text = line, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.action_done)) }
        },
    )
}
