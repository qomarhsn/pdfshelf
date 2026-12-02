package com.qomarhsn.pdfshelf.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.outlined.MenuBook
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import com.qomarhsn.pdfshelf.core.pdf.PageThumbFiles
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

/** Covers a shelf fan shows before the "+N" chip takes over (UX.md: up to 3 fanned covers). */
private const val FanCoverCount = 3

/** Books look: cover width as a share of its height. */
private const val FanCoverAspect = 0.72f

/** How far each fan cover leans (degrees), the pre-UI4 tile values. */
private const val FanRotationDegrees = 7f

/**
 * Fan height of the grid shelf card is DERIVED from the card width (user-approved UI-7):
 * the fan box spans the card minus a 16dp gap on each side, so the visual padding reads
 * equal on all four sides at any column width. [ShelfFanMinHeight] keeps it above the old
 * compact look; [ShelfFanMaxHeight] stops it swelling on wide cards.
 */
private val ShelfFanMinHeight = 88.dp

private val ShelfFanMaxHeight = 160.dp

/** Fan box width per unit of height: cover width + the spread on both sides. */
private const val FanVisualExtent = FanCoverAspect + 2 * 0.2f

/**
 * A shelf as a quiet tonal container: its books fanned like loose papers centred above the
 * name, the count said to TalkBack on the card itself (the visual count badge retired in the
 * user-approved UI-7 pass). Padding is visually equal on all four sides around the fan, and
 * the whole card is the tap target, well past 48dp.
 */
@Composable
internal fun ShelfCard(
    category: CategoryEntity,
    bookCount: Int,
    covers: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val countLabel = pluralStringResource(R.plurals.shelf_books, bookCount, bookCount)
    Surface(
        onClick = onClick,
        shape = BookCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = countLabel },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The fan box takes the whole padded width, so the card's 16dp padding shows
            // equally on the sides and above/below the fan.
            BoxWithConstraints(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
                val fanHeight = ((maxWidth / FanVisualExtent)).coerceIn(ShelfFanMinHeight, ShelfFanMaxHeight)
                ShelfFan(covers = covers, bookCount = bookCount, height = fanHeight, emptyHint = true)
            }
            Text(
                text = category.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Dense list variant of [ShelfCard]: full-width tonal card, compact fan left, name beside it. */
@Composable
internal fun ShelfCardRow(
    category: CategoryEntity,
    bookCount: Int,
    covers: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val countLabel = pluralStringResource(R.plurals.shelf_books, bookCount, bookCount)
    Surface(
        onClick = onClick,
        shape = BookCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = countLabel },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShelfFan(covers = covers, bookCount = bookCount, height = 56.dp)
            Text(
                text = category.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * The shelf's books fanned like loose papers (the pre-UI4 tile drawing, restored inside the
 * tonal card): slightly rotated, overlapping covers, the list's first cover drawn last so it
 * sits on top. Past [FanCoverCount] covers a "+N" chip sits on the fan's lower corner. An
 * empty shelf shows a small book glyph — plus a quiet "No books" hint when [emptyHint] (the
 * grid card); the dense list row keeps just the glyph. The fan box holds the whole visual
 * extent of the fan (covers + spread), so list rows never get covers bleeding over the name.
 */
@Composable
private fun ShelfFan(
    covers: List<String>,
    bookCount: Int,
    height: Dp,
    modifier: Modifier = Modifier,
    emptyHint: Boolean = false,
) {
    val coverWidth = height * FanCoverAspect
    val spread = height * 0.2f
    Box(
        modifier = modifier
            .width(coverWidth + spread * 2)
            .height(height),
        contentAlignment = Alignment.Center,
    ) {
        val shown = covers.take(FanCoverCount)
        if (shown.isEmpty()) {
            val glyphTint = MaterialTheme.colorScheme.onSurfaceVariant
            if (emptyHint) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.testTag("shelf-fan-empty"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MenuBook,
                        contentDescription = null,
                        tint = glyphTint,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.shelf_empty_no_books),
                        style = MaterialTheme.typography.bodySmall,
                        color = glyphTint,
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Outlined.MenuBook,
                    contentDescription = null,
                    tint = glyphTint,
                    modifier = Modifier
                        .size(20.dp)
                        .testTag("shelf-fan-empty"),
                )
            }
        } else {
            // Draw oldest first so the first cover of the list overlaps on top.
            shown.asReversed().forEachIndexed { drawnIndex, path ->
                val slot = drawnIndex - (shown.size - 1) / 2 // -1, 0, +1 across the fan
                CoverImage(
                    coverPath = path,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(FanCoverAspect)
                        .testTag("shelf-fan-cover")
                        .graphicsLayer {
                            rotationZ = slot * FanRotationDegrees
                            translationX = slot * spread.toPx()
                            transformOrigin = TransformOrigin(0.5f, 0.9f)
                        },
                )
            }
        }
        if (bookCount > shown.size) {
            ShelfMoreChip(
                count = bookCount - shown.size,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/**
 * The "+N" chip of a fanned shelf card: number only, one container step stronger than the card
 * (surfaceContainerHigh on surfaceContainerLow — tonal roles only, so dark, AMOLED and dynamic
 * color all adapt; onSurfaceVariant keeps AA contrast on it).
 */
@Composable
private fun ShelfMoreChip(count: Int, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(R.string.shelf_badge_more, count),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * "Continue reading": one tonal progress card per book, directly on the background — the old
 * single wrapper card and its count badge retired with it (UX anti-slop: no card inside card).
 * Each card shows the page the reader last stopped on and the progress in its border.
 */
@Composable
private fun ContinueSectionCard(
    books: List<BookEntity>,
    onOpenBook: (String) -> Unit,
    onOpenBookLongPress: (String) -> Unit,
) {
    val context = LocalContext.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(books, key = { it.id }) { book ->
            val thumbPath = remember(book.id) {
                PageThumbFiles.fileFor(context.filesDir, book.id).absolutePath
            }
            ContinueCard(
                book = book,
                pageThumbPath = thumbPath,
                onClick = { onOpenBook(book.id) },
                onLongClick = { onOpenBookLongPress(book.id) },
                coverKey = "cover/lib/${book.id}",
            )
        }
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
