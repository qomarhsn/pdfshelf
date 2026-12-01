package com.qomarhsn.pdfshelf.feature.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.qomarhsn.pdfshelf.PdfshelfApplication
import com.qomarhsn.pdfshelf.core.datastore.BooksFilters
import com.qomarhsn.pdfshelf.core.datastore.LibrarySort
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.feature.category.CategoryRepository
import com.qomarhsn.pdfshelf.feature.library.BookOperations
import com.qomarhsn.pdfshelf.feature.library.ImportController
import com.qomarhsn.pdfshelf.feature.library.ImportState
import com.qomarhsn.pdfshelf.feature.library.LibraryRepository
import com.qomarhsn.pdfshelf.feature.library.MissingScanner
import com.qomarhsn.pdfshelf.feature.library.RelinkController
import com.qomarhsn.pdfshelf.feature.library.RelinkState
import com.qomarhsn.pdfshelf.feature.library.RelinkUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BooksTransient(
    val query: String = "",
    val selection: Set<String> = emptySet(),
    val sheetBookId: String? = null,
)

data class BooksUiState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    /** The filtered, sorted list — everything the list shows. */
    val books: List<BookEntity> = emptyList(),
    val libraryEmpty: Boolean = false,
    val query: String = "",
    val sort: LibrarySort = LibrarySort.ADDED_DESC,
    val filters: BooksFilters = BooksFilters(),
    val viewMode: LibraryViewMode = LibraryViewMode.GRID,
    val selection: Set<String> = emptySet(),
    // Pickers and the book sheet
    val allTags: List<TagEntity> = emptyList(),
    val allCategories: List<CategoryEntity> = emptyList(),
    val sheetBookId: String? = null,
    val booksById: Map<String, BookEntity> = emptyMap(),
    val membershipsByBook: Map<String, Set<String>> = emptyMap(),
    val tagIdsByBook: Map<String, Set<String>> = emptyMap(),
) {
    val sheetBook: BookEntity? get() = sheetBookId?.let { booksById[it] }
}

/**
 * Books screen (PRD F3/F4, UX screen 3): search across titles, tags and shelf names;
 * remembered sort and filter chips; multi-select with bulk actions.
 */
class BooksViewModel(
    private val library: LibraryRepository,
    private val categories: CategoryRepository,
    private val settings: SettingsRepository,
    private val bookOps: BookOperations,
    relinkUseCase: RelinkUseCase,
    importFactory: (CoroutineScope) -> ImportController,
    private val missingScanner: MissingScanner? = null,
) : ViewModel() {

    init {
        // Refresh the Missing badge once per process while the screen that shows it is open
        // (PRD F3): files can disappear while the app was not running.
        if (missingScanner != null) {
            viewModelScope.launch { missingScanner.scanAll() }
        }
    }

    private val retry = MutableStateFlow(0)
    private val transient = MutableStateFlow(BooksTransient())
    private val imports = importFactory(viewModelScope)

    val importState: StateFlow<ImportState> = imports.state

    private val relinks = RelinkController(relinkUseCase, viewModelScope)

    /** Relink attempts from the book sheet (PRD F3). */
    val relinkState: StateFlow<RelinkState> = relinks.state

    val state: StateFlow<BooksUiState> = retry.flatMapLatest {
        val relations = combine(
            library.observeAllTags(),
            library.observeAllBookTags(),
            categories.observeAll(),
            categories.observeAllMemberships(),
        ) { tags, bookTags, allCategories, memberships ->
            RawRelations(
                tags = tags,
                tagIdsByBook = bookTags.groupBy { it.bookId }
                    .mapValues { (_, joins) -> joins.mapTo(HashSet()) { it.tagId } },
                allCategories = allCategories,
                membershipsByBook = memberships.groupBy { it.bookId }
                    .mapValues { (_, joins) -> joins.mapTo(HashSet()) { it.categoryId } },
            )
        }

        combine(library.observeAll(), relations, settings.settings, transient) {
                books,
                raw,
                userSettings,
                current,
            ->
            val tagNamesById = raw.tags.associateBy { it.id }
            val categoryNamesById = raw.allCategories.associateBy { it.id }
            val relationsByBook = books.associate { book ->
                val tagIds = raw.tagIdsByBook[book.id].orEmpty()
                val categoryIds = raw.membershipsByBook[book.id].orEmpty()
                book.id to BookRelations(
                    tagIds = tagIds,
                    tagNames = tagIds.mapNotNull { tagNamesById[it]?.name },
                    categoryIds = categoryIds,
                    categoryNames = categoryIds.mapNotNull { categoryNamesById[it]?.name },
                )
            }

            val filtered = books
                .filter { book -> BookQuery.matches(book, current.query, userSettings.booksFilters, relationsByBook) }
                .let { BookQuery.sorted(it, userSettings.librarySort) }

            BooksUiState(
                loading = false,
                books = filtered,
                libraryEmpty = books.isEmpty(),
                query = current.query,
                sort = userSettings.librarySort,
                filters = userSettings.booksFilters,
                viewMode = userSettings.libraryViewMode,
                selection = current.selection,
                allTags = raw.tags,
                allCategories = raw.allCategories,
                sheetBookId = current.sheetBookId,
                booksById = books.associateBy { it.id },
                membershipsByBook = raw.membershipsByBook,
                tagIdsByBook = raw.tagIdsByBook,
            )
        }.catch { emit(BooksUiState(loading = false, loadFailed = true)) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BooksUiState(),
    )

    private data class RawRelations(
        val tags: List<TagEntity>,
        val tagIdsByBook: Map<String, Set<String>>,
        val allCategories: List<CategoryEntity>,
        val membershipsByBook: Map<String, Set<String>>,
    )

    fun retry() {
        retry.value += 1
    }

    // ---- Import (the empty-state Add action, PRD F2) --------------------------

    fun addPdfs(uris: List<String>) = imports.add(uris, categoryId = null)

    fun addDuplicatesAnyway() = imports.addDuplicatesAnyway()

    fun summaryShown() = imports.summaryShown()

    fun relink(bookId: String, uri: String) = relinks.relink(bookId, uri)

    fun relinkNoticeShown() = relinks.noticeShown()

    // ---- Search, sort, filters (PRD F4; choice remembered) --------------------

    fun setQuery(query: String) {
        transient.value = transient.value.copy(query = query)
    }

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { settings.setLibrarySort(sort) }
    }

    fun setFilters(filters: BooksFilters) {
        viewModelScope.launch { settings.setBooksFilters(filters) }
    }

    fun setViewMode(mode: LibraryViewMode) {
        viewModelScope.launch { settings.setLibraryViewMode(mode) }
    }

    // ---- Selection + bulk (PRD F3) --------------------------------------------

    fun toggleSelected(bookId: String) {
        val current = transient.value.selection
        transient.value = transient.value.copy(
            selection = if (bookId in current) current - bookId else current + bookId,
        )
    }

    fun clearSelection() {
        transient.value = transient.value.copy(selection = emptySet())
    }

    fun addSelectedToShelves(categoryIds: Set<String>) {
        val selected = transient.value.selection.toList()
        if (selected.isEmpty() || categoryIds.isEmpty()) return
        viewModelScope.launch {
            categoryIds.forEach { categoryId ->
                selected.forEach { bookId -> bookOps.addCategory(bookId, categoryId) }
            }
            clearSelection()
        }
    }

    fun tagSelected(name: String) {
        val selected = transient.value.selection.toList()
        if (selected.isEmpty() || name.isBlank()) return
        viewModelScope.launch {
            selected.forEach { bookId -> bookOps.addTag(bookId, name) }
            clearSelection()
        }
    }

    fun favoriteSelected() {
        val selected = transient.value.selection.toList()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            selected.forEach { bookId -> bookOps.setFavorite(bookId, true) }
            clearSelection()
        }
    }

    fun removeSelected() {
        val selected = transient.value.selection.toList()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            selected.forEach { bookId -> bookOps.remove(bookId) }
            clearSelection()
        }
    }

    // ---- Book sheet ------------------------------------------------------------

    fun openSheet(bookId: String?) {
        transient.value = transient.value.copy(sheetBookId = bookId)
    }

    fun toggleFavorite(book: BookEntity) = viewModelScope.launch { bookOps.toggleFavorite(book) }

    fun rename(bookId: String, title: String) = viewModelScope.launch { bookOps.rename(bookId, title) }

    fun remove(bookId: String) = viewModelScope.launch {
        bookOps.remove(bookId)
        val current = transient.value
        transient.value = current.copy(
            sheetBookId = null,
            selection = current.selection - bookId,
        )
    }

    fun setCategory(bookId: String, categoryId: String, checked: Boolean) = viewModelScope.launch {
        if (checked) bookOps.addCategory(bookId, categoryId) else bookOps.removeCategory(bookId, categoryId)
    }

    fun addTag(bookId: String, name: String) = viewModelScope.launch { bookOps.addTag(bookId, name) }

    fun removeTag(bookId: String, tagId: String) = viewModelScope.launch { bookOps.removeTag(bookId, tagId) }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PdfshelfApplication
                BooksViewModel(
                    library = app.container.libraryRepository,
                    categories = app.container.categoryRepository,
                    settings = app.container.settingsRepository,
                    bookOps = app.container.bookOperations,
                    relinkUseCase = app.container.relinkUseCase,
                    importFactory = { scope -> ImportController(app.container.addBooks, scope) },
                    missingScanner = app.container.missingScanner,
                )
            }
        }
    }
}
