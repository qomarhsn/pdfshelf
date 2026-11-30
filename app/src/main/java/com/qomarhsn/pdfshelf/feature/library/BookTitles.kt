package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.BookEntity

/**
 * Display title rules (PRD F2/F3): the PDF's embedded metadata title wins; otherwise the
 * file name without its extension.
 */
object BookTitles {
    fun derive(metaTitle: String?, displayName: String): String {
        metaTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return displayName
            .substringBeforeLast('.', missingDelimiterValue = displayName)
            .trim()
            .ifEmpty { displayName.trim() }
    }

    /** Convenience for tests and callers that already hold a [BookEntity]. */
    fun of(book: BookEntity, metaTitle: String?): String = derive(metaTitle, book.displayName)
}
