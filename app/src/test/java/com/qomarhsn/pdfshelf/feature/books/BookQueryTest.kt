package com.qomarhsn.pdfshelf.feature.books

import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.datastore.BooksFilters
import com.qomarhsn.pdfshelf.core.datastore.LibrarySort
import com.qomarhsn.pdfshelf.core.database.FakeDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search across title/tags/categories, filter chips and the six sort orders (PRD F4). */
class BookQueryTest {

    private val db = FakeDb()

    private fun book(
        id: String,
        title: String = "Title $id",
        isFavorite: Boolean = false,
        isMissing: Boolean = false,
        lastOpenedAt: Long? = null,
        addedAt: Long = 1_000L,
    ) = db.newBook(
        id = id,
        title = title,
        isFavorite = isFavorite,
        isMissing = isMissing,
    ).copy(lastOpenedAt = lastOpenedAt, addedAt = addedAt)

    private val relations = mapOf(
        "b1" to BookRelations(
            tagIds = setOf("t-folk"),
            tagNames = listOf("folklore"),
            categoryIds = setOf("c-essay"),
            categoryNames = listOf("Essays"),
        ),
        "b2" to BookRelations(
            tagIds = setOf("t-poem"),
            tagNames = listOf("poetry"),
            categoryIds = emptySet(),
            categoryNames = emptyList(),
        ),
    )

    private fun matches(
        id: String = "b1",
        query: String = "",
        filters: BooksFilters = BooksFilters(),
    ): Boolean = BookQuery.matches(book(id), query, filters, relations)

    @Test
    fun `search matches title case-insensitively`() {
        assertTrue(matches(query = "title"))
        assertTrue(matches(query = "TITLE B1"))
        assertFalse(matches(query = "poetry"))
    }

    @Test
    fun `search matches tag names`() {
        assertTrue(matches(query = "folk"))
        assertTrue(matches(id = "b2", query = "poetry"))
    }

    @Test
    fun `search matches category names`() {
        assertTrue(matches(query = "essays"))
        assertFalse(matches(id = "b2", query = "essays"))
    }

    @Test
    fun `blank query matches everything`() {
        assertTrue(matches(query = ""))
        assertTrue(matches(query = "   "))
    }

    @Test
    fun `favorites filter keeps only favorites`() {
        val favorite = book("b1", isFavorite = true)
        val plain = book("b2")

        assertTrue(BookQuery.matches(favorite, "", BooksFilters(favorites = true), relations))
        assertFalse(BookQuery.matches(plain, "", BooksFilters(favorites = true), relations))
    }

    @Test
    fun `unread means never opened and in progress means opened`() {
        val opened = book("b1", lastOpenedAt = 5_000L)
        val fresh = book("b2")

        assertTrue(BookQuery.matches(fresh, "", BooksFilters(unread = true), relations))
        assertFalse(BookQuery.matches(opened, "", BooksFilters(unread = true), relations))

        assertTrue(BookQuery.matches(opened, "", BooksFilters(inProgress = true), relations))
        assertFalse(BookQuery.matches(fresh, "", BooksFilters(inProgress = true), relations))
    }

    @Test
    fun `missing filter keeps only missing books`() {
        val missing = book("b1", isMissing = true)

        assertTrue(BookQuery.matches(missing, "", BooksFilters(missing = true), relations))
        assertFalse(BookQuery.matches(book("b2"), "", BooksFilters(missing = true), relations))
    }

    @Test
    fun `tag and category filters check ids a book carries`() {
        assertTrue(BookQuery.matches(book("b1"), "", BooksFilters(tagId = "t-folk"), relations))
        assertFalse(BookQuery.matches(book("b2"), "", BooksFilters(tagId = "t-folk"), relations))

        assertTrue(BookQuery.matches(book("b1"), "", BooksFilters(categoryId = "c-essay"), relations))
        assertFalse(BookQuery.matches(book("b2"), "", BooksFilters(categoryId = "c-essay"), relations))
    }

    @Test
    fun `book without relations passes when query is blank`() {
        val stranger = book("stranger")
        assertTrue(BookQuery.matches(stranger, "", BooksFilters(), relations))
        assertFalse(BookQuery.matches(stranger, "folk", BooksFilters(), relations))
    }

    @Test
    fun `query and filters combine`() {
        val favoriteOpened = book("b1", isFavorite = true, lastOpenedAt = 5L)
        val favoriteFresh = book("b2", isFavorite = true)
        val filters = BooksFilters(favorites = true, unread = true)

        assertTrue(BookQuery.matches(favoriteFresh, "", filters, relations))
        assertFalse(BookQuery.matches(favoriteOpened, "", filters, relations))
    }

    @Test
    fun `sort by title is case-insensitive with deterministic ties`() {
        val books = listOf(
            book("c", title = "banana", addedAt = 1),
            book("a", title = "Apple", addedAt = 3),
            book("b", title = "apple", addedAt = 2),
        )

        assertEquals(
            listOf("a", "b", "c"),
            BookQuery.sorted(books, LibrarySort.TITLE_ASC).map { it.id },
        )
        assertEquals(
            listOf("c", "a", "b"),
            BookQuery.sorted(books, LibrarySort.TITLE_DESC).map { it.id },
        )
    }

    @Test
    fun `sort by date added runs both ways`() {
        val books = listOf(
            book("old", addedAt = 1),
            book("new", addedAt = 2),
        )

        assertEquals(listOf("new", "old"), BookQuery.sorted(books, LibrarySort.ADDED_DESC).map { it.id })
        assertEquals(listOf("old", "new"), BookQuery.sorted(books, LibrarySort.ADDED_ASC).map { it.id })
    }

    @Test
    fun `sort by last read keeps never-opened books at the end`() {
        val books = listOf(
            book("fresh", lastOpenedAt = null),
            book("late", lastOpenedAt = 9_000L),
            book("early", lastOpenedAt = 1_000L),
        )

        assertEquals(
            listOf("late", "early", "fresh"),
            BookQuery.sorted(books, LibrarySort.RECENTLY_OPENED).map { it.id },
        )
        assertEquals(
            listOf("early", "late", "fresh"),
            BookQuery.sorted(books, LibrarySort.RECENTLY_OPENED_ASC).map { it.id },
        )
    }

    @Test
    fun `empty result headline follows the query first`() {
        assertEquals(
            R.string.books_no_match_query,
            BookQuery.emptyResultHeadlineRes("kotlin", BooksFilters(favorites = true)),
        )
    }

    @Test
    fun `empty result headline names the first active filter`() {
        assertEquals(R.string.books_no_match_favorites, BookQuery.emptyResultHeadlineRes("", BooksFilters(favorites = true)))
        assertEquals(R.string.books_no_match_unread, BookQuery.emptyResultHeadlineRes("", BooksFilters(unread = true)))
        assertEquals(
            R.string.books_no_match_in_progress,
            BookQuery.emptyResultHeadlineRes("", BooksFilters(inProgress = true, missing = true)),
        )
        assertEquals(R.string.books_no_match_missing, BookQuery.emptyResultHeadlineRes("", BooksFilters(missing = true)))
        assertEquals(
            R.string.books_no_match_shelf,
            BookQuery.emptyResultHeadlineRes("", BooksFilters(categoryId = "c-essay")),
        )
        assertEquals(R.string.books_no_match_tag, BookQuery.emptyResultHeadlineRes("", BooksFilters(tagId = "t-folk")))
        assertEquals(R.string.books_no_match, BookQuery.emptyResultHeadlineRes("", BooksFilters()))
    }

    @Test
    fun `blank queries and whitespace-only queries still clear`() {
        assertTrue(BookQuery.hasActiveSearch("kotlin", BooksFilters()))
        assertFalse(BookQuery.hasActiveSearch("", BooksFilters()))
        assertFalse(BookQuery.hasActiveSearch("   ", BooksFilters()))
        assertTrue(BookQuery.hasActiveSearch("", BooksFilters(unread = true)))
    }
}
