package com.qomarhsn.pdfshelf.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.ViewList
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
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.ui.CoverImage
import com.qomarhsn.pdfshelf.core.ui.EmptyState
import com.qomarhsn.pdfshelf.core.ui.ErrorState
import com.qomarhsn.pdfshelf.core.ui.SkeletonBox
import com.qomarhsn.pdfshelf.core.ui.TextInputDialog

/**
 * Library home (PRD F1/F2, UX screen 1): continue row, shelves with fanned covers,
 * grid/list toggle, FAB menu with New shelf / Add PDFs. Tapping a book opens the
 * reader (M4); long-press on a continue card opens the book sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenCategory: (String) -> Unit,
    onOpenBooks: () -> Unit,
    onOpenReader: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val scanState by viewModel.scanState.collectAsStateWithLifecycle()
    val relinkState by viewModel.relinkState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scanFallbackName = stringResource(R.string.scan_default_shelf)

    val pickPdfs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.addPdfs(uris.map { it.toString() }, categoryId = null)
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.scanFolder(uri.toString(), scanFallbackName)
    }

    var fabMenuOpen by remember { mutableStateOf(false) }
    var showNewShelfDialog by remember { mutableStateOf(false) }

    val summary = importState.summary
    val summaryMessage = summary?.message()
    val addAnywayLabel = stringResource(R.string.import_add_anyway)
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

    RelinkSnackbarEffect(relinkState, snackbar, viewModel::relinkNoticeShown)

    val scanCancelledMessage = stringResource(R.string.scan_cancelled)
    LaunchedEffect(scanState.wasCancelled) {
        if (!scanState.wasCancelled) return@LaunchedEffect
        snackbar.showSnackbar(scanCancelledMessage)
        viewModel.scanSummaryShown()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            // Same compact title treatment as Books and Settings: the name sits in the bar and
            // the content area starts with the sections directly (user-approved UI batch, item 1).
            TopAppBar(
                title = { Text(stringResource(R.string.nav_library)) },
                actions = {
                    IconButton(onClick = onOpenBooks) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = stringResource(R.string.cd_open_search),
                        )
                    }
                    IconButton(
                        onClick = {
                            viewModel.setViewMode(
                                if (state.viewMode == LibraryViewMode.GRID) LibraryViewMode.LIST else LibraryViewMode.GRID,
                            )
                        },
                    ) {
                        val toList = state.viewMode == LibraryViewMode.GRID
                        Icon(
                            imageVector = if (toList) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                            contentDescription = stringResource(
                                if (toList) R.string.cd_switch_to_list else R.string.cd_switch_to_grid,
                            ),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.action_add)) },
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    expanded = true,
                    onClick = { if (!importState.adding) fabMenuOpen = true },
                )
                DropdownMenu(expanded = fabMenuOpen, onDismissRequest = { fabMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.fab_new_shelf)) },
                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, contentDescription = null) },
                        onClick = {
                            fabMenuOpen = false
                            showNewShelfDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.fab_add_pdfs)) },
                        leadingIcon = { Icon(Icons.Outlined.UploadFile, contentDescription = null) },
                        onClick = {
                            fabMenuOpen = false
                            pickPdfs.launch(arrayOf("application/pdf"))
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.fab_scan_folder)) },
                        leadingIcon = { Icon(Icons.Outlined.FolderOpen, contentDescription = null) },
                        onClick = {
                            fabMenuOpen = false
                            pickFolder.launch(null)
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + 96.dp,
        )

        when {
            state.loading -> LibrarySkeleton(contentPadding)

            state.loadFailed -> ErrorState(
                message = stringResource(R.string.library_load_failed),
                actionLabel = stringResource(R.string.action_retry),
                onAction = viewModel::retry,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            )

            !state.hasAnyBooks && state.roots.isEmpty() -> EmptyState(
                message = stringResource(R.string.library_empty),
                actionLabel = stringResource(R.string.fab_add_pdfs),
                onAction = { pickPdfs.launch(arrayOf("application/pdf")) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            )

            else -> LibraryContent(state, viewModel, contentPadding, onOpenCategory, onOpenReader)
        }
    }

    ScanFlow(
        state = scanState,
        fallbackName = scanFallbackName,
        onStart = viewModel::startScan,
        onCancel = viewModel::cancelScan,
        onDismissPreview = viewModel::dismissScanPreview,
        onSummaryShown = viewModel::scanSummaryShown,
        onFailureShown = viewModel::scanFailureShown,
    )

    if (showNewShelfDialog) {
        TextInputDialog(
            title = stringResource(R.string.shelf_create_title),
            fieldLabel = stringResource(R.string.shelf_name_field),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = {
                viewModel.createCategory(it, parentId = null)
                showNewShelfDialog = false
            },
            onDismiss = { showNewShelfDialog = false },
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
            onToggleCategory = { categoryId, checked ->
                viewModel.setCategory(book.id, categoryId, checked)
            },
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

@Composable
private fun LibraryContent(
    state: LibraryUiState,
    viewModel: LibraryViewModel,
    contentPadding: PaddingValues,
    onOpenCategory: (String) -> Unit,
    onOpenReader: (String) -> Unit,
) {
    if (state.viewMode == LibraryViewMode.LIST) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listShelfSections(
                state = state,
                onOpenCategory = onOpenCategory,
                onOpenBook = onOpenReader,
                onOpenBookLongPress = viewModel::openSheet,
            )
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            gridShelfSections(
                state = state,
                onOpenCategory = onOpenCategory,
                onOpenBook = onOpenReader,
                onOpenBookLongPress = viewModel::openSheet,
            )
        }
    }
}

private fun LazyGridScope.gridShelfSections(
    state: LibraryUiState,
    onOpenCategory: (String) -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenBookLongPress: (String) -> Unit,
) {
    if (state.recentlyOpened.isNotEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.section_continue),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(state.recentlyOpened, key = { it.id }) { book ->
                    ContinueCard(
                        book = book,
                        onClick = { onOpenBook(book.id) },
                        onLongClick = { onOpenBookLongPress(book.id) },
                        coverKey = "cover/lib/${book.id}",
                    )
                }
            }
        }
    }

    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(
            text = stringResource(R.string.section_shelves),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
        )
    }

    if (state.roots.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.library_no_shelves),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        items(state.roots, key = { it.id }) { category ->
            ShelfTile(
                category = category,
                bookCount = state.bookCounts[category.id] ?: 0,
                covers = state.coversByCategory[category.id].orEmpty(),
                onClick = { onOpenCategory(category.id) },
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.listShelfSections(
    state: LibraryUiState,
    onOpenCategory: (String) -> Unit,
    onOpenBook: (String) -> Unit,
    onOpenBookLongPress: (String) -> Unit,
) {
    if (state.recentlyOpened.isNotEmpty()) {
        item {
            Text(
                text = stringResource(R.string.section_continue),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(state.recentlyOpened, key = { it.id }) { book ->
                    ContinueCard(
                        book = book,
                        onClick = { onOpenBook(book.id) },
                        onLongClick = { onOpenBookLongPress(book.id) },
                        coverKey = "cover/lib/${book.id}",
                    )
                }
            }
        }
    }

    item {
        Text(
            text = stringResource(R.string.section_shelves),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
        )
    }

    if (state.roots.isEmpty()) {
        item {
            Text(
                text = stringResource(R.string.library_no_shelves),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        items(state.roots, key = { it.id }) { category ->
            ShelfRow(
                category = category,
                bookCount = state.bookCounts[category.id] ?: 0,
                covers = state.coversByCategory[category.id].orEmpty(),
                onClick = { onOpenCategory(category.id) },
            )
        }
    }
}

@Composable
private fun ShelfTile(
    category: CategoryEntity,
    bookCount: Int,
    covers: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FannedCovers(covers = covers, modifier = Modifier.fillMaxWidth().height(136.dp))
        Text(
            text = category.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = shelfCountLabel(bookCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ShelfRow(
    category: CategoryEntity,
    bookCount: Int,
    covers: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FannedCovers(covers = covers, modifier = Modifier.size(width = 64.dp, height = 48.dp))
        Column {
            Text(
                text = category.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = shelfCountLabel(bookCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun shelfCountLabel(count: Int): String =
    pluralStringResource(R.plurals.shelf_books, count, count)

@Composable
private fun LibrarySkeleton(contentPadding: PaddingValues) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(count = 4, span = { GridItemSpan(maxLineSpan) }) {
            SkeletonBox(modifier = Modifier.fillMaxWidth().height(176.dp))
        }
    }
}
