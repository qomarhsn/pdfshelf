package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R

/**
 * The selection toolbar (UX screen 5): copy, a swatch per highlight colour and a note action.
 * Colours and notes are library-only, so they grey out for a document opened from outside.
 */
@Composable
fun ReaderSelectionBar(
    canHighlight: Boolean,
    onCopy: () -> Unit,
    onColor: (Int) -> Unit,
    onNote: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            // The actions scroll horizontally on narrow phones; the dismiss button below stays
            // pinned at the end so "Clear the selection" is always fully visible.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .horizontalScroll(rememberScrollState()),
            ) {
                IconButton(onClick = onCopy) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.reader_selection_copy))
                }
                HighlightPalette.colors.forEachIndexed { index, argb ->
                    val label = stringResource(HighlightPalette.label(index))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(enabled = canHighlight) { onColor(index) }
                            .semantics { contentDescription = label },
                    ) {
                        Box(
                            modifier = Modifier
                                .alpha(if (canHighlight) 1f else 0.4f)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)), CircleShape),
                        )
                    }
                }
                IconButton(onClick = onNote, enabled = canHighlight) {
                    Icon(Icons.Outlined.Notes, contentDescription = stringResource(R.string.reader_selection_note))
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cd_reader_selection_close))
            }
        }
    }
}