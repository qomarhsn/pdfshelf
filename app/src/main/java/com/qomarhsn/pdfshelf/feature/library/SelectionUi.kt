package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.ui.ConfirmDialog
import com.qomarhsn.pdfshelf.core.ui.TextInputDialog
import com.qomarhsn.pdfshelf.feature.category.CategoryTree

/** Contextual bar that replaces the screen title in selection mode (UX screen 3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(
    count: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
) {
    TopAppBar(
        modifier = modifier,
        title = { Text(stringResource(R.string.selection_count, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.cd_selection_close),
                )
            }
        },
        actions = {
            // Exactly one book selected: the book sheet (shelves, tags, rename) stays one tap away.
            onEdit?.let { edit ->
                IconButton(onClick = edit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.cd_edit_book),
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

/**
 * Bulk actions for the current selection (PRD F3): add to shelf, tag, favorite,
 * remove. The favorite action sets the flag on (no dialog); remove confirms.
 */
@Composable
fun SelectionActionsBar(
    allCategories: List<CategoryEntity>,
    existingTagNames: List<String>,
    onAddToShelves: (categoryIds: Set<String>) -> Unit,
    onTag: (name: String) -> Unit,
    onFavorite: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showShelfDialog by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showRemoveDialog by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            BarAction(
                icon = Icons.Outlined.DriveFileMove,
                label = stringResource(R.string.bulk_add_to_shelf),
                onClick = { showShelfDialog = true },
            )
            BarAction(
                icon = Icons.AutoMirrored.Outlined.Label,
                label = stringResource(R.string.bulk_tag),
                onClick = { showTagDialog = true },
            )
            BarAction(
                icon = Icons.Outlined.Star,
                label = stringResource(R.string.bulk_favorite),
                onClick = onFavorite,
            )
            BarAction(
                icon = Icons.Outlined.Delete,
                label = stringResource(R.string.book_action_remove),
                onClick = { showRemoveDialog = true },
            )
        }
    }

    if (showShelfDialog) {
        ShelfPickerDialog(
            allCategories = allCategories,
            onApply = {
                onAddToShelves(it)
                showShelfDialog = false
            },
            onDismiss = { showShelfDialog = false },
        )
    }
    if (showTagDialog) {
        TextInputDialog(
            title = stringResource(R.string.bulk_tag_dialog_title),
            fieldLabel = stringResource(R.string.bulk_tag_dialog_field),
            confirmLabel = stringResource(R.string.action_add),
            onConfirm = {
                onTag(it)
                showTagDialog = false
            },
            onDismiss = { showTagDialog = false },
        )
    }
    if (showRemoveDialog) {
        ConfirmDialog(
            title = stringResource(R.string.bulk_remove_title),
            text = stringResource(R.string.bulk_remove_text),
            confirmLabel = stringResource(R.string.book_action_remove),
            destructive = true,
            onConfirm = {
                onRemove()
                showRemoveDialog = false
            },
            onDismiss = { showRemoveDialog = false },
        )
    }
}

@Composable
private fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Checkbox list of shelves, depth-indented; Apply adds the selection to every selected book. */
@Composable
fun ShelfPickerDialog(
    allCategories: List<CategoryEntity>,
    onApply: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    val rows = remember(allCategories) { CategoryTree.orderedWithDepth(allCategories) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bulk_shelf_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (rows.isEmpty()) {
                    Text(stringResource(R.string.bulk_shelf_dialog_empty))
                }
                rows.forEach { (category, depth) ->
                    val checked = category.id in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (checked) selected - category.id else selected + category.id
                            }
                            .padding(start = (depth * 12).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { checkedNow ->
                            selected = if (checkedNow) selected + category.id else selected - category.id
                        })
                        Text(category.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = selected.isNotEmpty(),
                onClick = { onApply(selected) },
            ) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
