package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.feature.category.CategoryRepository

/**
 * Book-level mutations shared by the Library, Category and Books screens (PRD F3):
 * sheet actions and the bulk operations behind multi-select. Thin on purpose —
 * the rules live in the repositories.
 */
class BookOperations(
    private val library: LibraryRepository,
    private val categories: CategoryRepository,
) {

    suspend fun toggleFavorite(book: BookEntity) {
        library.setFavorite(book.id, !book.isFavorite)
    }

    suspend fun setFavorite(bookId: String, favorite: Boolean) {
        library.setFavorite(bookId, favorite)
    }

    suspend fun rename(bookId: String, title: String) {
        library.setTitle(bookId, title)
    }

    suspend fun remove(bookId: String) {
        library.remove(bookId)
    }

    suspend fun addTag(bookId: String, tagName: String) {
        library.addTag(bookId, tagName)
    }

    suspend fun removeTag(bookId: String, tagId: String) {
        library.removeTag(bookId, tagId)
    }

    suspend fun addCategory(bookId: String, categoryId: String) {
        categories.addBook(bookId, categoryId)
    }

    suspend fun removeCategory(bookId: String, categoryId: String) {
        categories.removeBook(bookId, categoryId)
    }
}
