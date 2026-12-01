package com.qomarhsn.pdfshelf.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * One progress screen with a cancel action (UX screen 8), shared by the scan and restore
 * flows. Deterministic when [done] and [total] are known, otherwise a quiet indeterminate bar.
 * Dismissing by tapping outside is deliberately ignored: these flows write data.
 */
@Composable
fun ProgressDialog(
    title: String,
    message: String? = null,
    done: Int? = null,
    total: Int? = null,
    cancelLabel: String,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message != null) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val fraction = if (done != null && total != null && total > 0) {
                    done.toFloat() / total.toFloat()
                } else {
                    null
                }
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) { Text(cancelLabel) }
        },
    )
}
