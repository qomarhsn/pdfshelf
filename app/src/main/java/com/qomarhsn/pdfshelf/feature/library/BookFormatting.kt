package com.qomarhsn.pdfshelf.feature.library

import androidx.annotation.PluralsRes
import com.qomarhsn.pdfshelf.R

/**
 * Display helpers for book metadata. Everything returns resource ids (or number+unit
 * pairs) so no user-visible text is hardcoded (AGENTS rule 4).
 */
object BookFormatting {

    @PluralsRes
    fun pageCountRes(pageCount: Int): Int = R.plurals.book_pages

    /** Data size plus the matching unit resource, e.g. `(1.2, R.string.unit_mb)`. */
    fun fileSize(bytes: Long): Pair<String, Int> = when {
        bytes >= 1_000_000_000L -> format(bytes / 1_000_000_000.0) to R.string.unit_gb
        bytes >= 1_000_000L -> format(bytes / 1_000_000.0) to R.string.unit_mb
        bytes >= 1_000L -> format(bytes / 1_000.0) to R.string.unit_kb
        else -> bytes.toString() to R.string.unit_bytes
    }

    /** 0..1 progress clamped; null when the book was never opened or has no pages. */
    fun progressFraction(book: com.qomarhsn.pdfshelf.core.database.BookEntity): Float? {
        if (book.lastOpenedAt == null || book.pageCount <= 0) return null
        val position = book.lastPage.coerceIn(0, book.pageCount - 1) + book.lastOffset
        return (position / book.pageCount).coerceIn(0f, 1f)
    }

    private fun format(value: Double): String =
        kotlin.math.round(value * 10.0).let { rounded ->
            val whole = (rounded / 10.0).toInt()
            val tenth = (rounded % 10).toInt()
            if (tenth == 0) "$whole" else "$whole.$tenth"
        }
}
