package com.qomarhsn.pdfshelf.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.core.ui.ConfirmDialog
import com.qomarhsn.pdfshelf.core.ui.CoverImage
import com.qomarhsn.pdfshelf.core.ui.TextInputDialog
import com.qomarhsn.pdfshelf.feature.category.CategoryTree

/**
 * Book sheet (PRD F3, UX screen 4): shelves multi-select, tags with autocomplete,
 * favorite, rename, remove, and relink for a book whose file went missing.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookSheet(
    book: BookEntity,
    allCategories: List<CategoryEntity>,
    selectedCategoryIds: Set<String>,
    allTags: List<TagEntity>,
    bookTagIds: Set<String>,
    onDismiss: () -> Unit,
    onToggleCategory: (categoryId: String, checked: Boolean) -> Unit,
    onAddTag: (name: String) -> Unit,
    onRemoveTag: (tagId: String) -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: (title: String) -> Unit,
    onRemove: () -> Unit,
    onRelink: (uri: String) -> Unit,
    modifier: Modifier = Modifier,
    relinkBusy: Boolean = false,
) {
    var showRename by remember { mutableStateOf(false) }
    var showRemove by remember { mutableStateOf(false) }
    var tagInput by remember { mutableStateOf("") }
    val pickRelink = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onRelink(uri.toString())
    }

    val categoryRows = remember(allCategories) { CategoryTree.orderedWithDepth(allCategories) }
    val bookTags = remember(allTags, bookTagIds) { allTags.filter { it.id in bookTagIds } }
    val bookTagNames = bookTags.mapTo(HashSet()) { it.name }
    val suggestions = if (tagInput.isBlank()) {
        emptyList()
    } else {
        allTags.map { it.name }
            .filter { it !in bookTagNames && it.contains(tagInput, ignoreCase = true) }
            .take(5)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CoverImage(
                    coverPath = book.coverPath,
                    modifier = Modifier
                        .width(64.dp)
                        .aspectRatio(0.72f),
                    contentDescription = stringResource(R.string.cd_book_cover, book.title),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bookMetaLine(book),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (book.isMissing) {
                        Text(
                            text = stringResource(R.string.book_missing_sheet),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            SheetActionRow(
                icon = if (book.isFavorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                label = stringResource(
                    if (book.isFavorite) R.string.book_action_unfavorite else R.string.book_action_favorite,
                ),
                tint = if (book.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = onToggleFavorite,
            )
            if (book.isMissing) {
                SheetActionRow(
                    icon = Icons.Outlined.Link,
                    label = stringResource(R.string.book_action_relink),
                    enabled = !relinkBusy,
                    onClick = { pickRelink.launch(arrayOf("application/pdf")) },
                )
            }
            SheetActionRow(
                icon = Icons.Outlined.Edit,
                label = stringResource(R.string.book_action_rename),
                onClick = { showRename = true },
            )
            SheetActionRow(
                icon = Icons.Outlined.Delete,
                label = stringResource(R.string.book_action_remove),
                tint = MaterialTheme.colorScheme.error,
                onClick = { showRemove = true },
            )

            SectionLabel(stringResource(R.string.book_sheet_shelves))
            categoryRows.forEach { (category, depth) ->
                val checked = category.id in selectedCategoryIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleCategory(category.id, !checked) }
                        .padding(start = (depth * 16).dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = checked, onCheckedChange = { onToggleCategory(category.id, it) })
                    Text(
                        text = category.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SectionLabel(stringResource(R.string.book_sheet_tags))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                bookTags.forEach { tag ->
                    InputChip(
                        selected = false,
                        onClick = { onRemoveTag(tag.id) },
                        label = { Text(tag.name) },
                    )
                }
            }
            OutlinedTextField(
                value = tagInput,
                onValueChange = { tagInput = it },
                placeholder = { Text(stringResource(R.string.book_sheet_tag_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    TextButton(
                        enabled = tagInput.isNotBlank(),
                        onClick = {
                            onAddTag(tagInput)
                            tagInput = ""
                        },
                    ) { Text(stringResource(R.string.action_add)) }
                },
            )
            suggestions.forEach { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onAddTag(name)
                            tagInput = ""
                        }
                        .padding(vertical = 8.dp, horizontal = 8.dp),
                )
            }
        }
    }

    if (showRename) {
        TextInputDialog(
            title = stringResource(R.string.book_rename_title),
            fieldLabel = stringResource(R.string.book_rename_field),
            confirmLabel = stringResource(R.string.action_save),
            initialValue = book.title,
            onConfirm = {
                onRename(it)
                showRename = false
            },
            onDismiss = { showRename = false },
        )
    }
    if (showRemove) {
        ConfirmDialog(
            title = stringResource(R.string.book_remove_title),
            text = stringResource(R.string.book_remove_text, book.title),
            confirmLabel = stringResource(R.string.book_action_remove),
            destructive = true,
            onConfirm = {
                onRemove()
                showRemove = false
            },
            onDismiss = { showRemove = false },
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
) {
    val color = if (enabled) tint else tint.copy(alpha = 0.38f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color)
        Text(text = label, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}
