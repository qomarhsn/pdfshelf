package com.qomarhsn.pdfshelf.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.qomarhsn.pdfshelf.PdfshelfApplication
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.CategoryCoverRow
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.feature.category.CategoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Sheet state that changes independently of the database. */
data class LibraryTransient(
    val sheetBookId: String? = null,
)

private data class ShelfData(
    val roots: List<CategoryEntity>,
    val counts: Map<String, Int>,
    val covers: Map<String, List<String>>,
)

private data class Relations(
    val tags: List<TagEntity>,
    val tagIdsByBook: Map<String, Set<String>>,
    val allCategories: List<CategoryEntity>,
    val membershipsByBook: Map<String, Set<String>>,
)

data class LibraryUiState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val recentlyOpened: List<BookEntity> = emptyList(),
    val hasAnyBooks: Boolean = false,
    val booksById: Map<String, BookEntity> = emptyMap(),
    val roots: List<CategoryEntity> = emptyList(),
    val bookCounts: Map<String, Int> = emptyMap(),
    val coversByCategory: Map<String, List<String>> = emptyMap(),
    val viewMode: LibraryViewMode = LibraryViewMode.GRID,
    // Book sheet data (shared composable, PRD F3)
    val sheetBookId: String? = null,
    val allCategories: List<CategoryEntity> = emptyList(),
    val membershipsByBook: Map<String, Set<String>> = emptyMap(),
    val allTags: List<TagEntity> = emptyList(),
    val tagIdsByBook: Map<String, Set<String>> = emptyMap(),
) {
    val sheetBook: BookEntity? get() = sheetBookId?.let { booksById[it] }
}

/**
 * Library home (PRD F1/F2): continue row, shelves with counts and covers, import via
 * SAF with duplicate summary, and the book sheet. State flows down, events up.
 */
class LibraryViewModel(
    private val library: LibraryRepository,
    private val categories: CategoryRepository,
    private val settings: SettingsRepository,
    private val bookOps: BookOperations,
    folderScan: FolderScanUseCase,
    relinkUseCase: RelinkUseCase,
    importFactory: (CoroutineScope) -> ImportController,
) : ViewModel() {

    private val retry = MutableStateFlow(0)
    private val transient = MutableStateFlow(LibraryTransient())
    private val imports = importFactory(viewModelScope)

    /** Import progress + snackbar summary, observed next to [state]. */
    val importState: StateFlow<ImportState> = imports.state

    private val scans = ScanController(folderScan, viewModelScope)

    /** Folder scan preview, progress and summary (PRD F11). */
    val scanState: StateFlow<ScanState> = scans.state

    private val relinks = RelinkController(relinkUseCase, viewModelScope)

    /** Relink attempts from the book sheet (PRD F3). */
    val relinkState: StateFlow<RelinkState> = relinks.state

    val state: StateFlow<LibraryUiState> = retry.flatMapLatest {
        val books = combine(
            library.observeAll(),
            library.observeRecentlyOpened(CONTINUE_ROW_LIMIT),
        ) { all, recent -> all to recent }

        val shelves = combine(
            categories.observeRoots(),
            categories.observeBookCounts(),
            categories.observeCategoryCovers(),
        ) { roots, counts, covers ->
            ShelfData(
                roots = roots,
                counts = counts.associate { it.categoryId to it.bookCount },
                covers = covers.groupBy { it.categoryId }
                    .mapValues { (_, rows) -> rows.take(SHELF_COVER_COUNT).map(CategoryCoverRow::coverPath) },
            )
        }

        val relations = combine(
            library.observeAllTags(),
            library.observeAllBookTags(),
            categories.observeAll(),
            categories.observeAllMemberships(),
        ) { tags, bookTags, allCategories, memberships ->
            Relations(
                tags = tags,
                tagIdsByBook = bookTags.groupBy { it.bookId }
                    .mapValues { (_, joins) -> joins.mapTo(HashSet()) { it.tagId } },
                allCategories = allCategories,
                membershipsByBook = memberships.groupBy { it.bookId }
                    .mapValues { (_, joins) -> joins.mapTo(HashSet()) { it.categoryId } },
            )
        }

        combine(books, shelves, relations, settings.settings, transient) {
                (allBooks, recent),
                shelfData,
                relationsData,
                userSettings,
                current,
            ->
            LibraryUiState(
                loading = false,
                recentlyOpened = recent,
                hasAnyBooks = allBooks.isNotEmpty(),
                booksById = allBooks.associateBy { it.id },
                roots = shelfData.roots,
                bookCounts = shelfData.counts,
                coversByCategory = shelfData.covers,
                viewMode = userSettings.libraryViewMode,
                sheetBookId = current.sheetBookId,
                allCategories = relationsData.allCategories,
                membershipsByBook = relationsData.membershipsByBook,
                allTags = relationsData.tags,
                tagIdsByBook = relationsData.tagIdsByBook,
            )
        }.catch { emit(LibraryUiState(loading = false, loadFailed = true)) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    fun retry() {
        retry.value += 1
    }

    // ---- Import (PRD F2) ----------------------------------------------------

    fun addPdfs(uris: List<String>, categoryId: String?) = imports.add(uris, categoryId)

    fun addDuplicatesAnyway() = imports.addDuplicatesAnyway()

    fun summaryShown() = imports.summaryShown()

    // ---- Folder scan (PRD F11) ----------------------------------------------

    fun scanFolder(treeUri: String, fallbackName: String) = scans.picked(treeUri, fallbackName)

    fun startScan(perFolderShelves: Boolean, skipKnown: Boolean) = scans.start(perFolderShelves, skipKnown)

    fun cancelScan() = scans.cancel()

    fun dismissScanPreview() = scans.dismissPreview()

    fun scanFailureShown() = scans.dismissFailure()

    fun scanSummaryShown() = scans.summaryShown()

    fun relink(bookId: String, uri: String) = relinks.relink(bookId, uri)

    fun relinkNoticeShown() = relinks.noticeShown()

    // ---- Categories (PRD F1) ------------------------------------------------

    fun createCategory(name: String, parentId: String?) {
        if (name.isBlank()) return
        viewModelScope.launch { categories.create(name, parentId) }
    }

    // ---- Book sheet + book ops (PRD F3) --------------------------------------

    fun openSheet(bookId: String?) {
        transient.value = transient.value.copy(sheetBookId = bookId)
    }

    fun toggleFavorite(book: BookEntity) = viewModelScope.launch { bookOps.toggleFavorite(book) }

    fun rename(bookId: String, title: String) = viewModelScope.launch { bookOps.rename(bookId, title) }

    fun remove(bookId: String) = viewModelScope.launch {
        bookOps.remove(bookId)
        if (transient.value.sheetBookId == bookId) {
            transient.value = transient.value.copy(sheetBookId = null)
        }
    }

    fun setCategory(bookId: String, categoryId: String, checked: Boolean) = viewModelScope.launch {
        if (checked) bookOps.addCategory(bookId, categoryId) else bookOps.removeCategory(bookId, categoryId)
    }

    fun addTag(bookId: String, name: String) = viewModelScope.launch { bookOps.addTag(bookId, name) }

    fun removeTag(bookId: String, tagId: String) = viewModelScope.launch { bookOps.removeTag(bookId, tagId) }

    fun setViewMode(mode: LibraryViewMode) {
        viewModelScope.launch { settings.setLibraryViewMode(mode) }
    }

    companion object {
        const val CONTINUE_ROW_LIMIT = 12

        /** Covers fed to a shelf card: 5 shown plus one spare so the "+N" chip never lies. */
        const val SHELF_COVER_COUNT = 6

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PdfshelfApplication
                LibraryViewModel(
                    library = app.container.libraryRepository,
                    categories = app.container.categoryRepository,
                    settings = app.container.settingsRepository,
                    bookOps = app.container.bookOperations,
                    folderScan = app.container.folderScan,
                    relinkUseCase = app.container.relinkUseCase,
                    importFactory = { scope -> ImportController(app.container.addBooks, scope) },
                )
            }
        }
    }
}
