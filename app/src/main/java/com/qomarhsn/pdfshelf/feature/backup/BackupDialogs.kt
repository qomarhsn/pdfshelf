package com.qomarhsn.pdfshelf.feature.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.backup.BackupRead
import com.qomarhsn.pdfshelf.core.backup.ImportMode
import com.qomarhsn.pdfshelf.core.ui.ProgressDialog

/** Progress title of a restore phase (UX screen 8). */
@Composable
private fun RestorePhase.label(): String = when (this) {
    RestorePhase.CHECKING_FILES -> stringResource(R.string.backup_phase_checking)
    RestorePhase.WRITING -> stringResource(R.string.backup_phase_writing)
    RestorePhase.COVERS -> stringResource(R.string.backup_phase_covers)
}

/**
 * Everything the backup flow shows (UX screen 8): the restore choice, progress with cancel,
 * the unusable-file explanation, and the result summary.
 */
@Composable
fun BackupFlow(
    state: BackupUiState,
    onRestore: (ImportMode) -> Unit,
    onCancelPending: () -> Unit,
    onCancelTask: () -> Unit,
    onNoticeShown: () -> Unit,
) {
    val pending = state.pending
    val task = state.task
    val progress = state.progress
    when {
        pending != null -> RestoreChoiceDialog(
            preview = state.preview,
            onRestore = onRestore,
            onDismiss = onCancelPending,
        )

        task == BackupTask.EXPORTING -> ProgressDialog(
            title = stringResource(R.string.backup_exporting),
            message = stringResource(R.string.backup_exporting_text),
            cancelLabel = stringResource(R.string.action_cancel),
            onCancel = onCancelTask,
        )

        task == BackupTask.READING -> ProgressDialog(
            title = stringResource(R.string.backup_reading),
            message = stringResource(R.string.backup_reading_text),
            cancelLabel = stringResource(R.string.action_cancel),
            onCancel = onCancelTask,
        )

        task == BackupTask.RESTORING -> ProgressDialog(
            title = stringResource(R.string.backup_restoring),
            message = progress?.let {
                val line = stringResource(R.string.backup_phase_progress, it.done, it.total)
                "${it.phase.label()} · $line"
            },
            done = progress?.done,
            total = progress?.total,
            cancelLabel = stringResource(R.string.action_cancel),
            onCancel = onCancelTask,
        )

        else -> {
            when (val notice = state.notice) {
                is BackupNotice.Restored -> RestoreSummaryDialog(
                    summary = notice.summary,
                    onDone = onNoticeShown,
                )

                is BackupNotice.UnusableFile -> UnusableFileDialog(
                    reason = notice.reason,
                    onDone = onNoticeShown,
                )

                else -> Unit
            }
        }
    }
}

@Composable
private fun RestoreChoiceDialog(
    preview: BackupPreview?,
    onRestore: (ImportMode) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by remember(preview) { mutableStateOf(ImportMode.MERGE) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_restore_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.selectableGroup(),
            ) {
                if (preview != null) {
                    Text(
                        text = listOf(
                            pluralStringResource(R.plurals.backup_books, preview.books, preview.books),
                            pluralStringResource(R.plurals.backup_shelves, preview.categories, preview.categories),
                            pluralStringResource(R.plurals.backup_bookmarks, preview.bookmarks, preview.bookmarks),
                            pluralStringResource(R.plurals.backup_highlights, preview.highlights, preview.highlights),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                ModeRow(
                    selected = mode == ImportMode.MERGE,
                    title = stringResource(R.string.backup_mode_merge),
                    support = stringResource(R.string.backup_mode_merge_support),
                    onClick = { mode = ImportMode.MERGE },
                )
                ModeRow(
                    selected = mode == ImportMode.REPLACE,
                    title = stringResource(R.string.backup_mode_replace),
                    support = stringResource(R.string.backup_mode_replace_support),
                    onClick = { mode = ImportMode.REPLACE },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onRestore(mode) }) {
                Text(stringResource(R.string.backup_restore_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun ModeRow(
    selected: Boolean,
    title: String,
    support: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = support,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnusableFileDialog(reason: BackupRead, onDone: () -> Unit) {
    val message = when (reason) {
        BackupRead.Empty -> stringResource(R.string.backup_file_empty)
        BackupRead.NotJson, BackupRead.NotABackup -> stringResource(R.string.backup_file_not_json)
        is BackupRead.NewerVersion -> stringResource(R.string.backup_file_newer)
        is BackupRead.Ok -> stringResource(R.string.backup_file_not_json)
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.backup_file_title)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.action_close)) }
        },
    )
}

@Composable
private fun RestoreSummaryDialog(summary: RestoreSummary, onDone: () -> Unit) {
    val counts = summary.counts
    val lines = buildList {
        if (counts.booksAdded > 0) {
            add(pluralStringResource(R.plurals.backup_books_added, counts.booksAdded, counts.booksAdded))
        }
        if (counts.booksMatched > 0) {
            add(pluralStringResource(R.plurals.backup_books_matched, counts.booksMatched, counts.booksMatched))
        }
        if (counts.categoriesAdded > 0) {
            add(pluralStringResource(R.plurals.backup_shelves_added, counts.categoriesAdded, counts.categoriesAdded))
        }
        if (counts.bookmarksAdded > 0) {
            add(
                pluralStringResource(
                    R.plurals.backup_bookmarks_added,
                    counts.bookmarksAdded,
                    counts.bookmarksAdded,
                ),
            )
        }
        if (counts.highlightsAdded > 0) {
            add(
                pluralStringResource(
                    R.plurals.backup_highlights_added,
                    counts.highlightsAdded,
                    counts.highlightsAdded,
                ),
            )
        }
        if (summary.missingBooks > 0) {
            add(pluralStringResource(R.plurals.backup_need_relink, summary.missingBooks, summary.missingBooks))
        }
        if (isEmpty()) add(stringResource(R.string.backup_done_nothing))
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.backup_done_title)) },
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
