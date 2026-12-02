package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.database.BookDao
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkDao
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.CategoryDao
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.HighlightDao
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.HighlightRects
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfEngine
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.util.UUID

/**
 * Everything the reader reads or writes (PRD F5, F6, F7, F8): opening through the engine, the
 * saved position, the per-book reading mode, bookmarks, search and highlights. Passwords pass
 * through and are never stored.
 */
class ReaderRepository(
    private val books: BookDao,
    private val bookmarks: BookmarkDao,
    private val highlights: HighlightDao,
    private val engine: PdfEngine,
    private val saf: SafGateway? = null,
    /** Shelves, for the toolbar's prev/next book lookup; null in tests that do not use it. */
    private val categories: CategoryDao? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {

    suspend fun book(bookId: String): BookEntity? = books.byId(bookId)

    suspend fun open(uri: String, password: String?): OpenOutcome = engine.open(uri, password)

    /** File name for a document that is not (yet) in the library. */
    suspend fun displayName(uri: String): String =
        saf?.fileMeta(uri)?.displayName ?: uri.substringAfterLast('/')

    suspend fun savePosition(bookId: String, position: ReaderPosition) =
        books.setReadingPosition(bookId, position.page, position.offset)

    suspend fun touchOpened(bookId: String) = books.touchOpened(bookId, now())

    suspend fun setReadingMode(bookId: String, mode: ReadingMode) =
        books.setReadingMode(bookId, mode.name)

    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>> = bookmarks.observeForBook(bookId)

    /** Flips the bookmark on [page] (one per page); returns true when a bookmark now exists. */
    suspend fun toggleBookmark(bookId: String, page: Int): Boolean {
        val existing = bookmarks.forPage(bookId, page.toLong())
        if (existing != null) {
            bookmarks.delete(existing.id)
            return false
        }
        bookmarks.insert(
            BookmarkEntity(id = newId(), bookId = bookId, page = page.toLong(), label = null, createdAt = now()),
        )
        return true
    }

    /** Blank labels are stored as null so the list falls back to the page label. */
    suspend fun setBookmarkLabel(id: String, label: String?) =
        bookmarks.setLabel(id, label?.trim()?.takeIf { it.isNotEmpty() })

    suspend fun deleteBookmark(id: String) = bookmarks.delete(id)

    // ---- Search and highlights (PRD F6, F7) ---------------------------------------

    fun observeHighlights(bookId: String): Flow<List<HighlightEntity>> = highlights.observeForBook(bookId)

    /** Saves a selection as a highlight and returns the stored row. */
    suspend fun addHighlight(
        bookId: String,
        page: Int,
        colorIndex: Int,
        rects: List<PageRect>,
        snippet: String,
        note: String?,
    ): HighlightEntity {
        val entity = HighlightEntity(
            id = newId(),
            bookId = bookId,
            page = page.toLong(),
            colorIndex = colorIndex,
            rectsJson = HighlightRects.encode(rects),
            textSnippet = snippet,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now(),
        )
        highlights.insert(entity)
        return entity
    }

    suspend fun setHighlightColor(id: String, colorIndex: Int) = highlights.setColor(id, colorIndex)

    /** Blank notes are stored as null, like bookmark labels. */
    suspend fun setHighlightNote(id: String, note: String?) =
        highlights.setNote(id, note?.trim()?.takeIf { it.isNotEmpty() })

    suspend fun deleteHighlight(id: String) = highlights.delete(id)

    // ---- Sibling books for the toolbar's prev/next (user-approved UI-5) --------------

    /** The books of one shelf, newest first (the DAO's order; re-sorted by the ViewModel). */
    fun observeBooksInCategory(categoryId: String): Flow<List<BookEntity>> =
        categories?.observeBooksInCategory(categoryId) ?: flowOf(emptyList())

    /** The shelves a book belongs to, name order (the DAO's order). */
    fun observeCategoriesForBook(bookId: String): Flow<List<CategoryEntity>> =
        categories?.observeCategoriesForBook(bookId) ?: flowOf(emptyList())
}