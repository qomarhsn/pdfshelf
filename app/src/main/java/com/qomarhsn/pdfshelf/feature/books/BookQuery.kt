package com.qomarhsn.pdfshelf.feature.books

import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.datastore.BooksFilters
import com.qomarhsn.pdfshelf.core.datastore.LibrarySort
import com.qomarhsn.pdfshelf.core.database.BookEntity

/**
 * The tags and shelves a book carries, joined in memory by the Books ViewModel from the
 * flat join-table flows. Pure data so [BookQuery] stays JVM-testable.
 */
data class BookRelations(
    val tagIds: Set<String> = emptySet(),
    val tagNames: List<String> = emptyList(),
    val categoryIds: Set<String> = emptySet(),
    val categoryNames: List<String> = emptyList(),
)

/**
 * Search, filter and sort over book rows (PRD F4): search covers title, tag names and
 * shelf names; unread = never opened; in progress = opened at least once. Pure Kotlin,
 * no Android imports, so the whole rule set is unit-tested on the JVM.
 */
object BookQuery {

    fun matches(
        book: BookEntity,
        query: String,
        filters: BooksFilters,
        relations: Map<String, BookRelations>,
    ): Boolean {
        if (filters.favorites && !book.isFavorite) return false
        if (filters.unread && book.lastOpenedAt != null) return false
        if (filters.inProgress && book.lastOpenedAt == null) return false
        if (filters.missing && !book.isMissing) return false

        val bookRelations = relations[book.id] ?: BookRelations()
        if (filters.tagId != null && filters.tagId !in bookRelations.tagIds) return false
        if (filters.categoryId != null && filters.categoryId !in bookRelations.categoryIds) return false

        val needle = query.trim()
        if (needle.isEmpty()) return true

        return book.title.contains(needle, ignoreCase = true) ||
            bookRelations.tagNames.any { it.contains(needle, ignoreCase = true) } ||
            bookRelations.categoryNames.any { it.contains(needle, ignoreCase = true) }
    }

    fun sorted(books: List<BookEntity>, sort: LibrarySort): List<BookEntity> =
        when (sort) {
            LibrarySort.ADDED_DESC -> books.sortedWith(compareByDescending<BookEntity> { it.addedAt }.then(byTitle))
            LibrarySort.ADDED_ASC -> books.sortedWith(compareBy<BookEntity> { it.addedAt }.then(byTitle))
            LibrarySort.TITLE_ASC -> books.sortedWith(byTitle.then(compareByDescending<BookEntity> { it.addedAt }))
            LibrarySort.TITLE_DESC -> books.sortedWith(byTitle.reversed().then(compareByDescending<BookEntity> { it.addedAt }))
            LibrarySort.RECENTLY_OPENED -> books.sortedWith(
                compareByDescending<BookEntity> { it.lastOpenedAt ?: Long.MIN_VALUE }.then(byTitle),
            )
            LibrarySort.RECENTLY_OPENED_ASC -> books.sortedWith(
                compareBy<BookEntity> { it.lastOpenedAt ?: Long.MAX_VALUE }.then(byTitle),
            )
        }

    private val byTitle = compareBy<BookEntity> { it.title.lowercase() }

    /**
     * True when the current results can be cleared back to the full list (user-approved UI
     * batch, item 2): a search query or any active filter. Drives the inline "no books match"
     * state and the back-to-clear behaviour.
     */
    fun hasActiveSearch(query: String, filters: BooksFilters): Boolean =
        query.isNotBlank() || filters.hasActive

    /**
     * Which "nothing matched" headline fits the active search/filters: the query wins, then the
     * first active toggle, then the shelf, then the tag. Callers only show the empty state when
     * [hasActiveSearch] holds, so the generic fallback is unreachable in practice.
     */
    fun emptyResultHeadlineRes(query: String, filters: BooksFilters): Int = when {
        query.isNotBlank() -> R.string.books_no_match_query
        filters.favorites -> R.string.books_no_match_favorites
        filters.unread -> R.string.books_no_match_unread
        filters.inProgress -> R.string.books_no_match_in_progress
        filters.missing -> R.string.books_no_match_missing
        filters.categoryId != null -> R.string.books_no_match_shelf
        filters.tagId != null -> R.string.books_no_match_tag
        else -> R.string.books_no_match
    }
}
