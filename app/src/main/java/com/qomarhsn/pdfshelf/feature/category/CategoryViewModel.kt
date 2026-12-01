package com.qomarhsn.pdfshelf.feature.category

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
import com.qomarhsn.pdfshelf.feature.library.BookOperations
import com.qomarhsn.pdfshelf.feature.library.ImportController
import com.qomarhsn.pdfshelf.feature.library.ImportState
import com.qomarhsn.pdfshelf.feature.library.LibraryRepository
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

data class CategoryTransient(
    val selection: Set<String> = emptySet(),
    val sheetBookId: String? = null,
)

data class CategoryUiState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    /** The shelf was deleted while open; the screen pops back. */
    val deleted: Boolean = false,
    val category: CategoryEntity? = null,
    val breadcrumbs: List<CategoryEntity> = emptyList(),
    val children: List<CategoryEntity> = emptyList(),
    val childCounts: Map<String, Int> = emptyMap(),
    val coversByCategory: Map<String, List<String>> = emptyMap(),
    val books: List<BookEntity> = emptyList(),
    val viewMode: LibraryViewMode = LibraryViewMode.GRID,
    val selection: Set<String> = emptySet(),
    val allCategories: List<CategoryEntity> = emptyList(),
    val allTags: List<TagEntity> = emptyList(),
    val sheetBookId: String? = null,
    val booksById: Map<String, BookEntity> = emptyMap(),
    val membershipsByBook: Map<String, Set<String>> = emptyMap(),
    val tagIdsByBook: Map<String, Set<String>> = emptyMap(),
) {
    val sheetBook: BookEntity? get() = sheetBookId?.let { booksById[it] }
    val empty: Boolean get() = children.isEmpty() && books.isEmpty()
}

/**
 * One shelf, drilled in (PRD F1, UX screen 2): breadcrumbs, sub-shelves, its books,
 * Add-PDFs-here, rename/move/delete with the cycle-proof rules of [CategoryRepository].
 */
class CategoryViewModel(
    private val categoryId: String,
    private val library: LibraryRepository,
    private val categories: CategoryRepository,
    private val settings: SettingsRepository,
    private val bookOps: BookOperations,
    relinkUseCase: RelinkUseCase,
    importFactory: (CoroutineScope) -> ImportController,
) : ViewModel() {

    private val retry = MutableStateFlow(0)
    private val transient = MutableStateFlow(CategoryTransient())
    private val imports = importFactory(viewModelScope)

    val importState: StateFlow<ImportState> = imports.state

    private val relinks = RelinkController(relinkUseCase, viewModelScope)

    /** Relink attempts from the book sheet (PRD F3). */
    val relinkState: StateFlow<RelinkState> = relinks.state

    val state: StateFlow<CategoryUiState> = retry.flatMapLatest {
        val treeFlow = combine(
            categories.observeAll(),
            categories.observeBookCounts(),
            categories.observeCategoryCovers(),
        ) { all, counts, covers ->
            Triple(
                all,
                counts.associate { it.categoryId to it.bookCount },
                covers.groupBy { it.categoryId }
                    .mapValues { (_, rows) -> rows.take(SHELF_COVER_COUNT).map(CategoryCoverRow::coverPath) },
            )
        }

        val booksAndTags = combine(
            categories.observeBooksInCategory(categoryId),
            library.observeAllTags(),
            library.observeAllBookTags(),
            categories.observeAllMemberships(),
        ) { books, tags, bookTags, memberships ->
            Quadruple(
                books,
                tags,
                bookTags.groupBy { it.bookId }.mapValues { (_, joins) -> joins.mapTo(HashSet()) { it.tagId } },
                memberships.groupBy { it.bookId }.mapValues { (_, joins) -> joins.mapTo(HashSet()) { it.categoryId } },
            )
        }

        combine(treeFlow, booksAndTags, settings.settings, transient) { tree, booksTags, userSettings, current ->
            val (all, counts, covers) = tree
            val category = all.firstOrNull { it.id == categoryId }
            CategoryUiState(
                loading = false,
                deleted = category == null,
                category = category,
                breadcrumbs = category?.let { CategoryTree.breadcrumbs(it, all) }.orEmpty(),
                children = all.filter { it.parentId == categoryId }.sortedWith(
                    compareBy({ it.sortOrder }, { it.name.lowercase() }),
                ),
                childCounts = counts,
                coversByCategory = covers,
                books = booksTags.books,
                viewMode = userSettings.libraryViewMode,
                selection = current.selection,
                allCategories = all,
                allTags = booksTags.tags,
                sheetBookId = current.sheetBookId,
                booksById = booksTags.books.associateBy { it.id },
                membershipsByBook = booksTags.membershipsByBook,
                tagIdsByBook = booksTags.tagIdsByBook,
            )
        }.catch { emit(CategoryUiState(loading = false, loadFailed = true)) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CategoryUiState(),
    )

    private data class Quadruple(
        val books: List<BookEntity>,
        val tags: List<TagEntity>,
        val tagIdsByBook: Map<String, Set<String>>,
        val membershipsByBook: Map<String, Set<String>>,
    )

    fun retry() {
        retry.value += 1
    }

    // ---- Shelf actions (PRD F1) -----------------------------------------------

    fun addPdfs(uris: List<String>) = imports.add(uris, categoryId)

    fun addDuplicatesAnyway() = imports.addDuplicatesAnyway()

    fun summaryShown() = imports.summaryShown()

    fun relink(bookId: String, uri: String) = relinks.relink(bookId, uri)

    fun relinkNoticeShown() = relinks.noticeShown()

    fun createSubshelf(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { categories.create(name, categoryId) }
    }

    fun renameShelf(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { categories.rename(categoryId, name) }
    }

    private val moveMessageFlow = MutableStateFlow<MoveRejection?>(null)
    val moveMessage: StateFlow<MoveRejection?> = moveMessageFlow

    /** Rejected moves surface as a one-shot message; the reason is never silent. */
    fun moveShelfTo(newParentId: String?) {
        viewModelScope.launch {
            when (categories.move(categoryId, newParentId)) {
                is MoveResult.Moved -> moveMessageFlow.value = null
                is MoveResult.Rejected -> moveMessageFlow.value = MoveRejection.WOULD_CYCLE
            }
        }
    }

    fun moveMessageShown() {
        moveMessageFlow.value = null
    }

    fun deleteShelf() {
        viewModelScope.launch { categories.delete(categoryId) }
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

    fun addSelectedToShelves(targetIds: Set<String>) {
        val selected = transient.value.selection.toList()
        if (selected.isEmpty() || targetIds.isEmpty()) return
        viewModelScope.launch {
            targetIds.forEach { target ->
                selected.forEach { bookId -> bookOps.addCategory(bookId, target) }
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
        transient.value = current.copy(sheetBookId = null, selection = current.selection - bookId)
    }

    fun setCategory(bookId: String, targetId: String, checked: Boolean) = viewModelScope.launch {
        if (checked) bookOps.addCategory(bookId, targetId) else bookOps.removeCategory(bookId, targetId)
    }

    fun addTag(bookId: String, name: String) = viewModelScope.launch { bookOps.addTag(bookId, name) }

    fun removeTag(bookId: String, tagId: String) = viewModelScope.launch { bookOps.removeTag(bookId, tagId) }

    companion object {
        const val SHELF_COVER_COUNT = 3

        fun factory(categoryId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PdfshelfApplication
                CategoryViewModel(
                    categoryId = categoryId,
                    library = app.container.libraryRepository,
                    categories = app.container.categoryRepository,
                    settings = app.container.settingsRepository,
                    bookOps = app.container.bookOperations,
                    relinkUseCase = app.container.relinkUseCase,
                    importFactory = { scope -> ImportController(app.container.addBooks, scope) },
                )
            }
        }
    }
}
