package com.qomarhsn.pdfshelf.feature.category

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.feature.library.RelinkSnackbarEffect
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.ui.ConfirmDialog
import com.qomarhsn.pdfshelf.core.ui.EmptyState
import com.qomarhsn.pdfshelf.core.ui.ErrorState
import com.qomarhsn.pdfshelf.core.ui.TextInputDialog
import com.qomarhsn.pdfshelf.feature.library.BookGridCard
import com.qomarhsn.pdfshelf.feature.library.BookListRow
import com.qomarhsn.pdfshelf.feature.library.BookSheet
import com.qomarhsn.pdfshelf.feature.library.FannedCovers
import com.qomarhsn.pdfshelf.feature.library.SelectionActionsBar
import com.qomarhsn.pdfshelf.feature.library.SelectionTopBar
import com.qomarhsn.pdfshelf.feature.library.message

private enum class ShelfMenu { NONE, MAIN }

/**
 * One shelf drilled in (PRD F1, UX screen 2): breadcrumbs, sub-shelf row, its books,
 * Add-PDFs-here FAB, rename/move/delete overflow. Tap opens the book sheet until M4.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(
    categoryId: String,
    onOpenCategory: (String) -> Unit,
    onBack: () -> Unit,
    onOpenReader: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: CategoryViewModel = viewModel(
        key = categoryId,
        factory = CategoryViewModel.factory(categoryId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val relinkState by viewModel.relinkState.collectAsStateWithLifecycle()
    val moveMessage by viewModel.moveMessage.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val moveRejectedLabel = stringResource(R.string.shelf_move_rejected)

    val pickPdfs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.addPdfs(uris.map { it.toString() })
    }

    var overflowMenu by remember { mutableStateOf(ShelfMenu.NONE) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showNewSubshelfDialog by remember { mutableStateOf(false) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    // Deleted shelves pop the screen; the state flag fires once.
    LaunchedEffect(state.deleted) {
        if (state.deleted && !state.loading) onBack()
    }

    val summary = importState.summary
    val summaryMessage = summary?.message()
    val addAnywayLabel = stringResource(R.string.import_add_anyway)
    RelinkSnackbarEffect(relinkState, snackbar, viewModel::relinkNoticeShown)

    LaunchedEffect(summary) {
        if (summary == null) return@LaunchedEffect
        val shown = snackbar.showSnackbar(
            message = summaryMessage.orEmpty(),
            actionLabel = if (summary.duplicates > 0) addAnywayLabel else null,
        )
        if (summary.duplicates > 0 && shown == SnackbarResult.ActionPerformed) {
            viewModel.addDuplicatesAnyway()
        } else {
            viewModel.summaryShown()
        }
    }

    LaunchedEffect(moveMessage) {
        if (moveMessage != null) {
            snackbar.showSnackbar(moveRejectedLabel)
            viewModel.moveMessageShown()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (state.selection.isEmpty()) {
                TopAppBar(
                    title = {
                        Text(
                            state.category?.name ?: stringResource(R.string.nav_library),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { overflowMenu = ShelfMenu.MAIN }) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.cd_overflow),
                            )
                        }
                        DropdownMenu(
                            expanded = overflowMenu != ShelfMenu.NONE,
                            onDismissRequest = { overflowMenu = ShelfMenu.NONE },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shelf_action_new_subshelf)) },
                                onClick = {
                                    overflowMenu = ShelfMenu.NONE
                                    showNewSubshelfDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shelf_action_rename)) },
                                leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null) },
                                onClick = {
                                    overflowMenu = ShelfMenu.NONE
                                    showRenameDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shelf_action_move)) },
                                onClick = {
                                    overflowMenu = ShelfMenu.NONE
                                    showMoveDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.shelf_action_delete)) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                                onClick = {
                                    overflowMenu = ShelfMenu.NONE
                                    showDeleteDialog = true
                                },
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            } else {
                SelectionTopBar(
                    count = state.selection.size,
                    onClose = viewModel::clearSelection,
                    onEdit = state.selection.singleOrNull()?.let { id ->
                        { viewModel.clearSelection(); viewModel.openSheet(id) }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.selection.isNotEmpty()) {
                SelectionActionsBar(
                    allCategories = state.allCategories,
                    existingTagNames = state.allTags.map { it.name },
                    onAddToShelves = viewModel::addSelectedToShelves,
                    onTag = viewModel::tagSelected,
                    onFavorite = viewModel::favoriteSelected,
                    onRemove = viewModel::removeSelected,
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.fab_add_pdfs_here)) },
                icon = { Icon(Icons.Outlined.UploadFile, contentDescription = null) },
                expanded = true,
                onClick = { if (!importState.adding) pickPdfs.launch(arrayOf("application/pdf")) },
            )
        },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + 96.dp,
        )

        when {
            state.loading -> Unit

            state.loadFailed -> ErrorState(
                message = stringResource(R.string.shelf_load_failed),
                actionLabel = stringResource(R.string.action_retry),
                onAction = viewModel::retry,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            )

            state.empty -> EmptyState(
                message = stringResource(R.string.shelf_empty),
                actionLabel = stringResource(R.string.fab_add_pdfs_here),
                onAction = { pickPdfs.launch(arrayOf("application/pdf")) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            )

            state.viewMode == LibraryViewMode.LIST -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .wrapContentSize(Alignment.TopCenter)
                    .widthIn(max = 600.dp),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { Breadcrumbs(state.breadcrumbs, onOpenCategory) }
                if (state.children.isNotEmpty()) {
                    item { SubshelfRow(state.children, state.childCounts, state.coversByCategory, onOpenCategory) }
                }
                items(state.books, key = { it.id }) { book ->
                    BookListRow(
                        book = book,
                        onClick = {
                            if (state.selection.isEmpty()) onOpenReader(book.id) else viewModel.toggleSelected(book.id)
                        },
                        onLongClick = { viewModel.toggleSelected(book.id) },
                        coverKey = "cover/cat/${book.id}",
                    )
                }
            }

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(120.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { Breadcrumbs(state.breadcrumbs, onOpenCategory) }
                if (state.children.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SubshelfRow(state.children, state.childCounts, state.coversByCategory, onOpenCategory)
                    }
                }
                gridBookItems(state, viewModel, onOpenReader)
            }
        }
    }

    if (showRenameDialog) {
        TextInputDialog(
            title = stringResource(R.string.shelf_rename_title),
            fieldLabel = stringResource(R.string.shelf_name_field),
            confirmLabel = stringResource(R.string.action_save),
            initialValue = state.category?.name.orEmpty(),
            onConfirm = {
                viewModel.renameShelf(it)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }
    if (showNewSubshelfDialog) {
        TextInputDialog(
            title = stringResource(R.string.shelf_create_sub_title),
            fieldLabel = stringResource(R.string.shelf_name_field),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = {
                viewModel.createSubshelf(it)
                showNewSubshelfDialog = false
            },
            onDismiss = { showNewSubshelfDialog = false },
        )
    }
    if (showMoveDialog) {
        CategoryMoveDialog(
            movingId = categoryId,
            allCategories = state.allCategories,
            onMove = viewModel::moveShelfTo,
            onDismiss = { showMoveDialog = false },
        )
    }
    if (showDeleteDialog) {
        ConfirmDialog(
            title = stringResource(R.string.shelf_delete_title, state.category?.name.orEmpty()),
            text = stringResource(R.string.shelf_delete_text),
            confirmLabel = stringResource(R.string.shelf_action_delete),
            destructive = true,
            onConfirm = {
                showDeleteDialog = false
                viewModel.deleteShelf()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }

    state.sheetBook?.let { book ->
        BookSheet(
            book = book,
            allCategories = state.allCategories,
            selectedCategoryIds = state.membershipsByBook[book.id].orEmpty(),
            allTags = state.allTags,
            bookTagIds = state.tagIdsByBook[book.id].orEmpty(),
            onDismiss = { viewModel.openSheet(null) },
            onToggleCategory = { targetId, checked -> viewModel.setCategory(book.id, targetId, checked) },
            onAddTag = { viewModel.addTag(book.id, it) },
            onRemoveTag = { viewModel.removeTag(book.id, it) },
            onToggleFavorite = { viewModel.toggleFavorite(book) },
            onRename = { viewModel.rename(book.id, it) },
            onRemove = { viewModel.remove(book.id) },
            onRelink = { viewModel.relink(book.id, it) },
            relinkBusy = relinkState.busy,
        )
    }
}

private fun LazyGridScope.gridBookItems(
    state: CategoryUiState,
    viewModel: CategoryViewModel,
    onOpenReader: (String) -> Unit,
) {
    items(state.books, key = { it.id }) { book ->
        BookGridCard(
            book = book,
            onClick = {
                if (state.selection.isEmpty()) onOpenReader(book.id) else viewModel.toggleSelected(book.id)
            },
            onLongClick = { viewModel.toggleSelected(book.id) },
            coverKey = "cover/cat/${book.id}",
        )
    }
}

@Composable
private fun Breadcrumbs(breadcrumbs: List<CategoryEntity>, onOpenCategory: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        breadcrumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Text(
                    text = stringResource(R.string.breadcrumb_separator),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val isLast = index == breadcrumbs.lastIndex
            Text(
                text = crumb.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isLast) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier
                    .clickable(enabled = !isLast) { onOpenCategory(crumb.id) }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
    }
}

/** Sub-shelves as a horizontal tile row (UX screen 2); the FAB menu also creates one. */
@Composable
private fun SubshelfRow(
    children: List<CategoryEntity>,
    counts: Map<String, Int>,
    covers: Map<String, List<String>>,
    onOpenCategory: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(children, key = { it.id }) { child ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.clickable { onOpenCategory(child.id) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val childCovers = covers[child.id].orEmpty()
                    if (childCovers.isEmpty()) {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                    } else {
                        FannedCovers(
                            covers = childCovers,
                            modifier = Modifier.size(width = 44.dp, height = 32.dp),
                        )
                    }
                    Column {
                        Text(
                            text = child.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val childCount = counts[child.id] ?: 0
                        Text(
                            text = pluralStringResource(R.plurals.shelf_books, childCount, childCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
