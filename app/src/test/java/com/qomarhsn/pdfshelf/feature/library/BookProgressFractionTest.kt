package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.BookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The progress fraction the card borders draw (user-approved UI-6): page+offset over page
 * count, clamped, and null for a book that was never opened or has no pages.
 */
class BookProgressFractionTest {

    private fun book(
        lastPage: Int = 0,
        lastOffset: Float = 0f,
        pageCount: Int = 20,
        lastOpenedAt: Long? = 1_000L,
    ) = BookEntity(
        id = "b",
        uri = "content://x",
        treeUri = null,
        displayName = "t.pdf",
        title = "T",
        pageCount = pageCount,
        sizeBytes = 1L,
        fingerprint = "f",
        coverPath = null,
        addedAt = 0L,
        lastOpenedAt = lastOpenedAt,
        lastPage = lastPage,
        lastOffset = lastOffset,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = false,
    )

    @Test
    fun `a never opened book has no progress`() {
        assertNull(BookFormatting.progressFraction(book(lastOpenedAt = null)))
    }

    @Test
    fun `a pageless book has no progress`() {
        assertNull(BookFormatting.progressFraction(book(pageCount = 0)))
    }

    @Test
    fun `the first page of an opened book is zero progress`() {
        assertEquals(0f, BookFormatting.progressFraction(book(lastPage = 0))!!, 1e-6f)
    }

    @Test
    fun `page and offset combine into one fraction`() {
        // lastPage 4 + offset 0.5 = position 4.5 of 20 pages.
        assertEquals(0.225f, BookFormatting.progressFraction(book(lastPage = 4, lastOffset = 0.5f))!!, 1e-6f)
    }

    @Test
    fun `a position past the end clamps to the last page`() {
        // Page position clamps to pageCount-1, so the last page start is (n-1)/n, not 1.
        assertEquals(0.95f, BookFormatting.progressFraction(book(lastPage = 500))!!, 1e-6f)
    }

    @Test
    fun `the very end of the last page is full progress`() {
        assertEquals(1f, BookFormatting.progressFraction(book(lastPage = 19, lastOffset = 1f))!!, 1e-6f)
    }
}
