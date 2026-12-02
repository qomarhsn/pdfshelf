package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.database.BookEntity

/**
 * Neighbours of the open book within one category's list, for the toolbar's prev/next book
 * buttons. The caller passes the category's books already in the order the user sees (the
 * Books screen sort, [com.qomarhsn.pdfshelf.feature.books.BookQuery.sorted]); this only finds
 * the neighbours, so the rule set stays pure and JVM-testable.
 */
object ReaderSiblings {

    /**
     * The books immediately before and after [bookId] in [orderedBooks]. Null means "no
     * sibling" and disables the button: no category ([orderedBooks] null), the book is alone
     * in it, sits at an end, or is no longer part of the list (e.g. removed from the shelf
     * while open).
     */
    fun locate(bookId: String?, orderedBooks: List<BookEntity>?): Pair<SiblingBook?, SiblingBook?> {
        if (bookId == null || orderedBooks == null) return null to null
        val index = orderedBooks.indexOfFirst { it.id == bookId }
        if (index < 0) return null to null
        val prev = orderedBooks.getOrNull(index - 1)?.let { SiblingBook(it.id, it.title) }
        val next = orderedBooks.getOrNull(index + 1)?.let { SiblingBook(it.id, it.title) }
        return prev to next
    }
}
