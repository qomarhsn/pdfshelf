package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.database.BookDao
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkDao
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PdfEngine
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Everything the reader reads or writes (PRD F5, F8): opening through the engine, the saved
 * position, the per-book reading mode and bookmarks. Passwords pass through and are never stored.
 */
class ReaderRepository(
    private val books: BookDao,
    private val bookmarks: BookmarkDao,
    private val engine: PdfEngine,
    private val saf: SafGateway? = null,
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
}
