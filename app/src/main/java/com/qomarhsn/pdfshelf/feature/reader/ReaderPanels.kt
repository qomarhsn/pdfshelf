package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry

/**
 * Contents, bookmarks and highlights as tabs in one modal sheet (UX screen 6). Structures with
 * nothing in them are left out, so a PDF without an outline opens straight on Bookmarks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    outline: List<PdfOutlineEntry>,
    bookmarks: List<BookmarkEntity>,
    highlights: List<HighlightEntity>,
    currentPage: Int,
    canBookmark: Boolean,
    tab: ContentsTab,
    onTab: (ContentsTab) -> Unit,
    onJump: (Int) -> Unit,
    onEditLabel: (BookmarkEntity) -> Unit,
    onJumpHighlight: (HighlightEntity) -> Unit,
    onEditHighlight: (HighlightEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val tabs = buildList {
        if (outline.isNotEmpty()) add(ContentsTab.CONTENTS)
        add(ContentsTab.BOOKMARKS)
        add(ContentsTab.HIGHLIGHTS)
    }
    val selected = if (tab in tabs) tab else tabs.first()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (tabs.size > 1) {
                TabRow(selectedTabIndex = tabs.indexOf(selected)) {
                    tabs.forEach { entry ->
                        Tab(
                            selected = entry == selected,
                            onClick = { onTab(entry) },
                            text = { Text(stringResource(tabLabel(entry))) },
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(tabLabel(selected)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
            when (selected) {
                ContentsTab.CONTENTS -> OutlineList(outline, currentPage, onJump)
                ContentsTab.BOOKMARKS -> BookmarkList(bookmarks, canBookmark, onJump, onEditLabel)
                ContentsTab.HIGHLIGHTS -> HighlightList(highlights, canBookmark, onJumpHighlight, onEditHighlight)
            }
        }
    }
}

private fun tabLabel(tab: ContentsTab): Int = when (tab) {
    ContentsTab.CONTENTS -> R.string.reader_sheet_contents
    ContentsTab.BOOKMARKS -> R.string.reader_sheet_bookmarks
    ContentsTab.HIGHLIGHTS -> R.string.reader_sheet_highlights
}

@Composable
private fun OutlineList(outline: List<PdfOutlineEntry>, currentPage: Int, onJump: (Int) -> Unit) {
    val flat = remember(outline) { OutlineTree.flatten(outline) }
    val current = OutlineTree.currentIndex(flat, currentPage)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().height(480.dp),
        contentPadding = PaddingValues(start = 8.dp, end = 24.dp, bottom = 24.dp),
    ) {
        itemsIndexed(flat, key = { index, _ -> index }) { index, entry ->
            val jumpable = entry.pageIndex >= 0
            val isCurrent = index == current
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = jumpable) { onJump(entry.pageIndex) }
                    .padding(start = (16 + entry.level * 16).dp, top = 10.dp, bottom = 10.dp, end = 16.dp),
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
                    color = when {
                        isCurrent -> MaterialTheme.colorScheme.primary
                        jumpable -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (jumpable) {
                    Text(
                        text = stringResource(R.string.reader_bookmark_page, entry.pageIndex + 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarkList(
    bookmarks: List<BookmarkEntity>,
    canBookmark: Boolean,
    onJump: (Int) -> Unit,
    onEditLabel: (BookmarkEntity) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        Text(
            text = stringResource(
                if (canBookmark) R.string.reader_bookmarks_empty else R.string.reader_bookmarks_empty_external,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().height(360.dp),
        contentPadding = PaddingValues(start = 24.dp, end = 8.dp, bottom = 24.dp),
    ) {
        items(bookmarks, key = { it.id }) { bookmark ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onJump(bookmark.page.toInt()) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookmark.label ?: stringResource(R.string.reader_bookmark_page, bookmark.page.toInt() + 1),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (bookmark.label != null) {
                        Text(
                            text = stringResource(R.string.reader_bookmark_page, bookmark.page.toInt() + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { onEditLabel(bookmark) }) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.cd_bookmark_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Saved highlights of this book: colour, the selected text, page, note, and an edit action. */
@Composable
private fun HighlightList(
    highlights: List<HighlightEntity>,
    inLibrary: Boolean,
    onJump: (HighlightEntity) -> Unit,
    onEdit: (HighlightEntity) -> Unit,
) {
    if (highlights.isEmpty()) {
        Text(
            text = stringResource(
                if (inLibrary) R.string.reader_highlights_empty else R.string.reader_highlights_empty_external,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().height(420.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 8.dp, bottom = 24.dp),
    ) {
        items(highlights, key = { it.id }) { highlight ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onJump(highlight) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.BorderColor,
                    contentDescription = stringResource(HighlightPalette.label(highlight.colorIndex)),
                    tint = Color(HighlightPalette.color(highlight.colorIndex)),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = highlight.textSnippet,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.reader_bookmark_page, highlight.page.toInt() + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!highlight.note.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Outlined.Notes,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = highlight.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                IconButton(onClick = { onEdit(highlight) }) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.cd_highlight_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** One saved highlight: recolor it, write a note, or delete it (PRD F7). */
@Composable
fun HighlightDialog(
    highlight: HighlightEntity,
    onColor: (Int) -> Unit,
    onSaveNote: (String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var note by remember(highlight.id) { mutableStateOf(highlight.note.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_highlight_title)) },
        text = {
            Column {
                Text(
                    text = highlight.textSnippet,
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(16.dp))
                SheetLabel(stringResource(R.string.reader_highlight_color))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    HighlightPalette.colors.forEachIndexed { index, argb ->
                        val label = stringResource(HighlightPalette.label(index))
                        val isSelected = index == highlight.colorIndex
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onColor(index) }
                                .semantics {
                                    contentDescription = label
                                    selected = isSelected
                                },
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                                        },
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.reader_highlight_note)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Deleting lives in the body, away from the confirm button a thumb reaches first.
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.reader_highlight_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSaveNote(note) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Label editor for one bookmark: save a label or delete the bookmark. */
@Composable
fun BookmarkLabelDialog(bookmark: BookmarkEntity, onSave: (String?) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var label by remember(bookmark.id) { mutableStateOf(bookmark.label.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_bookmark_label_title)) },
        text = {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.reader_bookmark_label_field)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(label.ifBlank { null }) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** Display settings (PRD F5 / F12): mode, fit, night, true black, keep screen on, crop margins. Plain rows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisplaySheet(
    mode: com.qomarhsn.pdfshelf.core.datastore.ReadingMode,
    fit: PageFit,
    night: Boolean,
    trueBlack: Boolean,
    keepScreenOn: Boolean,
    cropMargins: Boolean,
    cropSupported: Boolean,
    onMode: (com.qomarhsn.pdfshelf.core.datastore.ReadingMode) -> Unit,
    onFit: (PageFit) -> Unit,
    onNight: (Boolean) -> Unit,
    onTrueBlack: (Boolean) -> Unit,
    onKeepScreenOn: (Boolean) -> Unit,
    onCropMargins: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(text = stringResource(R.string.reader_display_title), style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(16.dp))
            SheetLabel(stringResource(R.string.reader_display_mode))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = mode == com.qomarhsn.pdfshelf.core.datastore.ReadingMode.CONTINUOUS,
                    onClick = { onMode(com.qomarhsn.pdfshelf.core.datastore.ReadingMode.CONTINUOUS) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text(stringResource(R.string.reader_mode_continuous)) }
                SegmentedButton(
                    selected = mode == com.qomarhsn.pdfshelf.core.datastore.ReadingMode.PAGED,
                    onClick = { onMode(com.qomarhsn.pdfshelf.core.datastore.ReadingMode.PAGED) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text(stringResource(R.string.reader_mode_paged)) }
            }
            Spacer(modifier = Modifier.height(20.dp))
            SheetLabel(stringResource(R.string.reader_display_fit))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = fit == PageFit.WIDTH,
                    onClick = { onFit(PageFit.WIDTH) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                ) { Text(stringResource(R.string.reader_fit_width)) }
                SegmentedButton(
                    selected = fit == PageFit.PAGE,
                    onClick = { onFit(PageFit.PAGE) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                ) { Text(stringResource(R.string.reader_fit_page)) }
            }
            Spacer(modifier = Modifier.height(12.dp))
            SwitchRow(stringResource(R.string.reader_display_night), night, onNight)
            SwitchRow(stringResource(R.string.reader_display_true_black), trueBlack, onTrueBlack, enabled = night)
            SwitchRow(stringResource(R.string.reader_display_keep_screen_on), keepScreenOn, onKeepScreenOn)
            // Per book: a document opened by URI has no book row, so the choice cannot
            // persist — the switch is disabled there (approved for v1).
            SwitchRow(stringResource(R.string.reader_display_crop_margins), cropMargins, onCropMargins, enabled = cropSupported)
        }
    }
}

/** Small first-open hint on a scanned book; both actions answer once and remember the choice. */
@Composable
fun CropSuggestionBanner(
    onTurnOn: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        modifier = modifier.testTag("crop-suggestion-banner"),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                text = stringResource(R.string.reader_crop_suggestion),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onTurnOn) { Text(stringResource(R.string.reader_crop_suggestion_turn_on)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.reader_crop_suggestion_no_thanks)) }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                onValueChange = onChange,
                enabled = enabled,
                role = Role.Switch,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Page number entry bound to the document length (PRD F5 page jump). */
@Composable
fun PageJumpDialog(pageCount: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val parsed = text.trim().toIntOrNull()
    val valid = parsed != null && parsed in 1..pageCount
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_jump_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { value -> if (value.length <= 6) text = value.filter { it.isDigit() } },
                    label = { Text(stringResource(R.string.reader_jump_field)) },
                    singleLine = true,
                    isError = text.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.reader_jump_range, pageCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onGo(parsed ?: 1) }) { Text(stringResource(R.string.action_go)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Password entry for protected PDFs; wrong attempts explain themselves and retry (PRD F5). */
@Composable
fun PasswordDialog(wrong: Boolean, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reader_password_title)) },
        text = {
            Column {
                Text(text = stringResource(R.string.reader_password_text), style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.reader_password_field)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    isError = wrong,
                    supportingText = if (wrong) ({ Text(stringResource(R.string.reader_password_wrong)) }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = password.isNotEmpty(), onClick = { onSubmit(password) }) {
                Text(stringResource(R.string.action_unlock))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
