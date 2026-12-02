package com.qomarhsn.pdfshelf.feature.books

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.feature.library.RelinkSnackbarEffect
import com.qomarhsn.pdfshelf.core.datastore.BooksFilters
import com.qomarhsn.pdfshelf.core.datastore.LibrarySort
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.ui.EmptyState
import com.qomarhsn.pdfshelf.core.ui.ErrorState
import com.qomarhsn.pdfshelf.feature.category.CategoryTree
import com.qomarhsn.pdfshelf.feature.library.BookGridCard
import com.qomarhsn.pdfshelf.feature.library.BookListRow
import com.qomarhsn.pdfshelf.feature.library.BookSheet
import com.qomarhsn.pdfshelf.feature.library.SelectionActionsBar
import com.qomarhsn.pdfshelf.feature.library.SelectionTopBar
import com.qomarhsn.pdfshelf.feature.library.message

/** Icons per sort order for the sort menu; labels live in strings.xml. */
private fun LibrarySort.labelRes(): Int = when (this) {
    LibrarySort.ADDED_DESC -> R.string.sort_added_desc
    LibrarySort.ADDED_ASC -> R.string.sort_added_asc
    LibrarySort.TITLE_ASC -> R.string.sort_title_asc
    LibrarySort.TITLE_DESC -> R.string.sort_title_desc
    LibrarySort.RECENTLY_OPENED -> R.string.sort_recent_desc
    LibrarySort.RECENTLY_OPENED_ASC -> R.string.sort_recent_asc
}

/**
 * Books screen (PRD F3/F4, UX screen 3): search, sort and filter chips, grid/list,
 * selection mode with a contextual bulk bar. Tap opens the reader (M4); long-press
 * multi-selects, and a single selection offers the book sheet through Edit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BooksScreen(
    onOpenReader: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: BooksViewModel = viewModel(factory = BooksViewModel.Factory)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val relinkState by viewModel.relinkState.collectAsStateWithLifecycle()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }

    val pickPdfs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.addPdfs(uris.map { it.toString() })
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
        if (summary.duplicates > 0 && shown == androidx.compose.material3.SnackbarResult.ActionPerformed) {
            viewModel.addDuplicatesAnyway()
        } else {
            viewModel.summaryShown()
        }
    }

    var sortMenuOpen by remember { mutableStateOf(false) }
    val clearSearchAndFilters = {
        viewModel.setQuery("")
        viewModel.setFilters(BooksFilters())
    }

    // Back keeps its meaning (user-approved UI batch, item 2): while a search or filters are
    // active it clears them first and only then leaves the screen.
    BackHandler(
        enabled = state.selection.isEmpty() && BookQuery.hasActiveSearch(state.query, state.filters),
        onBack = clearSearchAndFilters,
    )

    Scaffold(
        modifier = modifier,
        topBar = {
            if (state.selection.isEmpty()) {
                TopAppBar(
                    title = { Text(stringResource(R.string.nav_books)) },
                    actions = {
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.Sort,
                                    contentDescription = stringResource(R.string.cd_sort),
                                )
                            }
                            DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                                LibrarySort.entries.forEach { sort ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(sort.labelRes())) },
                                        leadingIcon = {
                                            if (sort == state.sort) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Check,
                                                    contentDescription = null,
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.setSort(sort)
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                            }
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
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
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
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = innerPadding.calculateTopPadding(),
            bottom = innerPadding.calculateBottomPadding() + 96.dp,
        )

        when {
            state.loading -> Unit // grid appears on first emission; no skeleton wall for a sub-second query

            state.loadFailed -> ErrorState(
                message = stringResource(R.string.books_load_failed),
                actionLabel = stringResource(R.string.action_retry),
                onAction = viewModel::retry,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            )

            state.books.isEmpty() && state.libraryEmpty && state.query.isBlank() && !state.filters.hasActive ->
                EmptyState(
                    message = stringResource(R.string.books_empty),
                    actionLabel = stringResource(R.string.fab_add_pdfs),
                    onAction = { pickPdfs.launch(arrayOf("application/pdf")) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                )

            // A search or filter with no hits keeps the screen as-is — the search field and
            // chips stay usable and the empty message renders inline in the list area (below)
            // instead of a separate page (user-approved UI batch, item 2).

            state.viewMode == LibraryViewMode.LIST -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .wrapContentSize(Alignment.TopCenter)
                    .widthIn(max = 600.dp),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item { SearchField(state, viewModel, Modifier.fillMaxWidth()) }
                item { FilterChipsRow(state, viewModel) }
                if (state.books.isEmpty() && BookQuery.hasActiveSearch(state.query, state.filters)) {
                    item { InlineNoMatchState(query = state.query, filters = state.filters, onClear = clearSearchAndFilters) }
                }
                items(state.books, key = { it.id }) { book ->
                    BookListRow(
                        book = book,
                        onClick = {
                            if (state.selection.isEmpty()) onOpenReader(book.id) else viewModel.toggleSelected(book.id)
                        },
                        onLongClick = { viewModel.toggleSelected(book.id) },
                        coverKey = "cover/books/${book.id}",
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
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SearchField(state, viewModel, Modifier.fillMaxWidth())
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FilterChipsRow(state, viewModel)
                }
                if (state.books.isEmpty() && BookQuery.hasActiveSearch(state.query, state.filters)) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        InlineNoMatchState(query = state.query, filters = state.filters, onClear = clearSearchAndFilters)
                    }
                }
                items(state.books, key = { it.id }) { book ->
                    BookGridCard(
                        book = book,
                        onClick = {
                            if (state.selection.isEmpty()) onOpenReader(book.id) else viewModel.toggleSelected(book.id)
                        },
                        onLongClick = { viewModel.toggleSelected(book.id) },
                        coverKey = "cover/books/${book.id}",
                    )
                }
            }
        }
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
private fun SearchField(
    state: BooksUiState,
    viewModel: BooksViewModel,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = state.query,
        onValueChange = viewModel::setQuery,
        placeholder = { Text(stringResource(R.string.books_search_hint)) },
        singleLine = true,
        trailingIcon = {
            if (state.query.isNotEmpty()) {
                IconButton(onClick = { viewModel.setQuery("") }) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.cd_clear_search),
                    )
                }
            }
        },
        modifier = modifier,
    )
}

/**
 * The inline "no books match" state (user-approved UI batch, item 2): icon, a headline specific
 * to the active search or filter, a one-line hint and a Clear action — shown inside the list
 * area while the search field and chips above stay usable.
 */
@Composable
internal fun InlineNoMatchState(
    query: String,
    filters: BooksFilters,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.SearchOff,
            contentDescription = null, // decorative; the headline says what happened
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = noMatchHeadline(query, filters),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.books_no_match_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onClear) {
            Text(text = stringResource(R.string.filter_clear))
        }
    }
}

@Composable
internal fun noMatchHeadline(query: String, filters: BooksFilters): String {
    val res = BookQuery.emptyResultHeadlineRes(query, filters)
    return if (res == R.string.books_no_match_query) {
        stringResource(res, query.trim())
    } else {
        stringResource(res)
    }
}

@Composable
private fun FilterChipsRow(state: BooksUiState, viewModel: BooksViewModel) {
    var shelfMenuOpen by remember { mutableStateOf(false) }
    var tagMenuOpen by remember { mutableStateOf(false) }
    val filters = state.filters

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 12.dp),
    ) {
        item {
            FilterChip(
                selected = filters.favorites,
                onClick = { viewModel.setFilters(filters.copy(favorites = !filters.favorites)) },
                label = { Text(stringResource(R.string.filter_favorites)) },
            )
        }
        item {
            FilterChip(
                selected = filters.unread,
                onClick = { viewModel.setFilters(filters.copy(unread = !filters.unread)) },
                label = { Text(stringResource(R.string.filter_unread)) },
            )
        }
        item {
            FilterChip(
                selected = filters.inProgress,
                onClick = { viewModel.setFilters(filters.copy(inProgress = !filters.inProgress)) },
                label = { Text(stringResource(R.string.filter_in_progress)) },
            )
        }
        item {
            FilterChip(
                selected = filters.missing,
                onClick = { viewModel.setFilters(filters.copy(missing = !filters.missing)) },
                label = { Text(stringResource(R.string.filter_missing)) },
            )
        }
        item {
            Box {
                val shelfName = filters.categoryId?.let { id ->
                    state.allCategories.firstOrNull { it.id == id }?.name
                }
                FilterChip(
                    selected = shelfName != null,
                    onClick = { shelfMenuOpen = true },
                    label = {
                        Text(
                            shelfName ?: stringResource(R.string.filter_any_shelf),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                DropdownMenu(expanded = shelfMenuOpen, onDismissRequest = { shelfMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.filter_any_shelf)) },
                        onClick = {
                            viewModel.setFilters(filters.copy(categoryId = null))
                            shelfMenuOpen = false
                        },
                    )
                    CategoryTree.orderedWithDepth(state.allCategories).forEach { (category, depth) ->
                        DropdownMenuItem(
                            text = { Text("  ".repeat(depth) + category.name) },
                            onClick = {
                                viewModel.setFilters(filters.copy(categoryId = category.id))
                                shelfMenuOpen = false
                            },
                        )
                    }
                }
            }
        }
        item {
            Box {
                val tagName = filters.tagId?.let { id -> state.allTags.firstOrNull { it.id == id }?.name }
                FilterChip(
                    selected = tagName != null,
                    onClick = { tagMenuOpen = true },
                    label = {
                        Text(
                            tagName ?: stringResource(R.string.filter_any_tag),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
                DropdownMenu(expanded = tagMenuOpen, onDismissRequest = { tagMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.filter_any_tag)) },
                        onClick = {
                            viewModel.setFilters(filters.copy(tagId = null))
                            tagMenuOpen = false
                        },
                    )
                    state.allTags.forEach { tag ->
                        DropdownMenuItem(
                            text = { Text(tag.name) },
                            onClick = {
                                viewModel.setFilters(filters.copy(tagId = tag.id))
                                tagMenuOpen = false
                            },
                        )
                    }
                }
            }
        }
        if (filters.hasActive || state.query.isNotBlank()) {
            item {
                InputChip(
                    selected = false,
                    onClick = {
                        viewModel.setQuery("")
                        viewModel.setFilters(BooksFilters())
                    },
                    label = { Text(stringResource(R.string.filter_clear)) },
                )
            }
        }
    }
}
