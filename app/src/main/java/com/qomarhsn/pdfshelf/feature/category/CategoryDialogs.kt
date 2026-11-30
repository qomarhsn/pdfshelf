package com.qomarhsn.pdfshelf.feature.category

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.CategoryEntity

/**
 * Move dialog (PRD F1): pick a new parent from the tree, self and own subtree disabled
 * (a move there would cycle, CategoryRules refuses it in the repository too).
 */
@Composable
fun CategoryMoveDialog(
    movingId: String,
    allCategories: List<CategoryEntity>,
    onMove: (newParentId: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var target by remember(allCategories) {
        mutableStateOf(allCategories.firstOrNull { it.id == movingId }?.parentId)
    }
    val rows = remember(allCategories) { CategoryTree.orderedWithDepth(allCategories) }
    val currentParent = allCategories.firstOrNull { it.id == movingId }?.parentId

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shelf_move_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RadioRow(
                    label = stringResource(R.string.shelf_move_top_level),
                    selected = target == null,
                    enabled = true,
                    onClick = { target = null },
                )
                rows.forEach { (category, depth) ->
                    val isSelf = category.id == movingId
                    val isSubtree = CategoryRules.moveWouldCycle(allCategories, movingId, category.id)
                    RadioRow(
                        label = category.name,
                        selected = target == category.id,
                        enabled = !isSelf && !isSubtree,
                        onClick = { target = category.id },
                        indent = depth,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = target != currentParent,
                onClick = {
                    onMove(target)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.shelf_move_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun RadioRow(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    indent: Int = 0,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = (indent * 12).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            },
        )
    }
}
