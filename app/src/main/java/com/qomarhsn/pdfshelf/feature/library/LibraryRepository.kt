package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.BookCategoryEntity
import com.qomarhsn.pdfshelf.core.database.BookDao
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookTagEntity
import com.qomarhsn.pdfshelf.core.database.CategoryDao
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.TagDao
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PageThumbStore
import com.qomarhsn.pdfshelf.core.pdf.crop.CropCache
import kotlinx.coroutines.flow.Flow

/**
 * Book, tag, favourite and membership operations (PRD F2/F3). Books are linked, never copied:
 * removing one from the library only drops the row and its cached cover and page thumb.
 */
class LibraryRepository(
    private val books: BookDao,
    private val categories: CategoryDao,
    private val tags: TagDao,
    private val covers: CoverStore,
    /** Current-page thumb cache (user-approved UI-6); null in tests that do not use it. */
    private val pageThumbs: PageThumbStore? = null,
    /** Crop-margin cache (M3); null in tests that do not use it. */
    private val crops: CropCache? = null,
    /** Crop-enabled book set (M3); null in tests that do not use it. */
    private val settings: SettingsRepository? = null,
) {

    // ---- Observers ---------------------------------------------------------

    fun observeAll(): Flow<List<BookEntity>> = books.observeAll()

    fun observeFavorites(): Flow<List<BookEntity>> = books.observeFavorites()

    fun observeRecentlyOpened(limit: Int): Flow<List<BookEntity>> = books.observeRecentlyOpened(limit)

    fun observeById(id: String): Flow<BookEntity?> = books.observeById(id)

    fun observeCategoriesForBook(bookId: String): Flow<List<CategoryEntity>> =
        categories.observeCategoriesForBook(bookId)

    fun observeBooksInCategory(categoryId: String): Flow<List<BookEntity>> =
        categories.observeBooksInCategory(categoryId)

    fun observeAllTags(): Flow<List<TagEntity>> = tags.observeAll()

    fun observeTagsForBook(bookId: String): Flow<List<TagEntity>> = tags.observeTagsForBook(bookId)

    /** All join rows; the Books screen joins tag names in memory for search. */
    fun observeAllBookTags(): Flow<List<BookTagEntity>> = tags.observeAllBookTags()

    // ---- One-shot reads ----------------------------------------------------

    suspend fun byId(id: String): BookEntity? = books.byId(id)

    suspend fun byUri(uri: String): BookEntity? = books.byUri(uri)

    suspend fun byFingerprint(fingerprint: String): BookEntity? = books.byFingerprint(fingerprint)

    suspend fun allBooks(): List<BookEntity> = books.allBooks()

    // ---- Books -------------------------------------------------------------

    suspend fun insert(book: BookEntity) = books.insert(book)

    /** Remove from the library (the PDF file itself is never touched), caches included. */
    suspend fun remove(bookId: String) {
        covers.delete(bookId)
        pageThumbs?.delete(bookId)
        crops?.delete(bookId)
        settings?.setCropEnabled(bookId, false)
        books.delete(bookId)
    }

    suspend fun setTitle(id: String, title: String) = books.setTitle(id, title.trim())

    suspend fun setFavorite(id: String, favorite: Boolean) = books.setFavorite(id, favorite)

    suspend fun setMissing(id: String, missing: Boolean) = books.setMissing(id, missing)

    /** Writes back a whole row, used when a book moves to a new file URI (PRD F3 relink). */
    suspend fun update(book: BookEntity) = books.update(book)

    // ---- Membership --------------------------------------------------------

    /** A book can sit on several shelves (PRD F3). */
    suspend fun addToCategory(bookId: String, categoryId: String) =
        categories.addToCategory(BookCategoryEntity(bookId, categoryId))

    suspend fun removeFromCategory(bookId: String, categoryId: String) =
        categories.removeFromCategory(bookId, categoryId)

    // ---- Tags --------------------------------------------------------------

    /**
     * Tag a book with a free-text tag name (PRD F3): creates the tag when needed
     * (case-insensitive unique), then links it. Returns the tag, or null for blank names.
     */
    suspend fun addTag(bookId: String, tagName: String): TagEntity? {
        val name = tagName.trim()
        if (name.isEmpty()) return null
        val tag = tags.byName(name) ?: run {
            val entity = TagEntity(id = java.util.UUID.randomUUID().toString(), name = name)
            tags.insert(entity)
            tags.byName(name) ?: entity
        }
        tags.addToBook(BookTagEntity(bookId, tag.id))
        return tag
    }

    suspend fun removeTag(bookId: String, tagId: String) = tags.removeFromBook(bookId, tagId)

    suspend fun renameTag(tagId: String, name: String) = tags.rename(tagId, name.trim())
}
