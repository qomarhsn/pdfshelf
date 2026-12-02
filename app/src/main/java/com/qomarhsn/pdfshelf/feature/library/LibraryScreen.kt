package com.qomarhsn.pdfshelf.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
            ContinueSectionCard(
                books = state.recentlyOpened,
                onOpenBook = onOpenBook,
                onOpenBookLongPress = onOpenBookLongPress,
            )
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
            ShelfCard(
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
            ContinueSectionCard(
                books = state.recentlyOpened,
                onOpenBook = onOpenBook,
                onOpenBookLongPress = onOpenBookLongPress,
            )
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
            ShelfCardRow(
                category = category,
                bookCount = state.bookCounts[category.id] ?: 0,
                covers = state.coversByCategory[category.id].orEmpty(),
                onClick = { onOpenCategory(category.id) },
            )
        }
    }
}

/** Corner radius shared by every tonal container card on Library home. */
private val LibraryCardShape = RoundedCornerShape(16.dp)

/** Covers a shelf card shows before the "+N" chip takes over. */
private const val MaxShelfCardCovers = 5

/**
 * A shelf as a quiet tonal container (user-approved UI batch, item 3): its books' covers in a
 * clipped row, the name centred below, and a number-only count badge on the card's top-left
 * corner. The old "N books" line is gone — the badge (read as "N books" by TalkBack) carries
 * the count. The whole card is the tap target, well past 48dp.
 */
@Composable
internal fun ShelfCard(
    category: CategoryEntity,
    bookCount: Int,
    covers: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Surface(
            onClick = onClick,
            shape = LibraryCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CoversRow(
                    covers = covers,
                    bookCount = bookCount,
                    // 72dp keeps chip and no-chip cards near-equal in height (3-slot tiles
                    // compute ~71dp covers), so grid rows stay level.
                    maxCoverHeight = 72.dp,
                )
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ShelfCountBadge(
            count = bookCount,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
        )
    }
}

/** Dense list variant of [ShelfCard]: full-width tonal card, covers left, name beside them. */
@Composable
internal fun ShelfCardRow(
    category: CategoryEntity,
    bookCount: Int,
    covers: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            onClick = onClick,
            shape = LibraryCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoversRow(
                    covers = covers,
                    bookCount = bookCount,
                    maxCoverHeight = 56.dp,
                )
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ShelfCountBadge(
            count = bookCount,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
        )
    }
}

/**
 * The books of a shelf shown as clipped, rounded covers sized to fit the card (past the fitted
 * count a "+N" chip — from the true book count — closes the row). Without covers the shelf
 * shows one quiet book glyph.
 */
@Composable
private fun CoversRow(
    covers: List<String>,
    bookCount: Int,
    maxCoverHeight: Dp,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val gap = 6.dp
        val minCoverWidth = 44.dp
        val capacity = (((maxWidth + gap) / (minCoverWidth + gap)).toInt()).coerceIn(1, MaxShelfCardCovers)
        val shown = covers.take(if (bookCount > capacity) capacity - 1 else capacity)
        val overflow = (bookCount - shown.size).coerceAtLeast(0)
        val slots = shown.size + if (overflow > 0) 1 else 0
        if (slots == 0) {
            CoverImage(
                coverPath = null,
                modifier = Modifier
                    .height(maxCoverHeight)
                    .aspectRatio(0.72f)
                    .clip(RoundedCornerShape(6.dp)),
            )
        } else {
            val slotWidth = (maxWidth - gap * (slots - 1)) / slots
            val coverHeight = minOf(slotWidth / 0.72f, maxCoverHeight)
            val coverWidth = coverHeight * 0.72f
            Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                if (shown.isEmpty()) {
                    CoverImage(
                        coverPath = null,
                        modifier = Modifier
                            .height(coverHeight)
                            .width(coverWidth)
                            .clip(RoundedCornerShape(6.dp)),
                    )
                }
                shown.forEach { path ->
                    CoverImage(
                        coverPath = path,
                        modifier = Modifier
                            .height(coverHeight)
                            .width(coverWidth)
                            .clip(RoundedCornerShape(6.dp)),
                    )
                }
                if (overflow > 0) {
                    Box(
                        modifier = Modifier
                            .height(coverHeight)
                            .width(slotWidth)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.shelf_badge_more, overflow),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The count badge on a tonal card: number only, in a small rounded container a step stronger
 * than the card (surfaceContainerHigh on surfaceContainerLow — tonal roles only, so dark,
 * AMOLED and dynamic color all adapt; onSurfaceVariant keeps AA contrast on it).
 */
@Composable
internal fun ShelfCountBadge(count: Int, modifier: Modifier = Modifier) {
    val countLabel = pluralStringResource(R.plurals.shelf_books, count, count)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.semantics { contentDescription = countLabel },
    ) {
        Text(
            text = stringResource(R.string.shelf_badge_count, count),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** The "Continue reading" carousel inside the same tonal card treatment, with its count badge. */
@Composable
private fun ContinueSectionCard(
    books: List<BookEntity>,
    onOpenBook: (String) -> Unit,
    onOpenBookLongPress: (String) -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = LibraryCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(books, key = { it.id }) { book ->
                    ContinueCard(
                        book = book,
                        onClick = { onOpenBook(book.id) },
                        onLongClick = { onOpenBookLongPress(book.id) },
                        coverKey = "cover/lib/${book.id}",
                    )
                }
            }
        }
        ShelfCountBadge(
            count = books.size,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp),
        )
    }
}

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
