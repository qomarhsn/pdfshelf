package com.qomarhsn.pdfshelf.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Reader annotations live and die with their book: cascade deletes and page ordering.
 */
class BookmarkHighlightDaoTest {

    private lateinit var db: PdfshelfDatabase
    private val bookDao get() = db.bookDao()
    private val bookmarkDao get() = db.bookmarkDao()
    private val highlightDao get() = db.highlightDao()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PdfshelfDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun book(id: String) = BookEntity(
        id = id,
        uri = "content://example/$id.pdf",
        treeUri = null,
        displayName = "$id.pdf",
        title = id,
        pageCount = 10,
        sizeBytes = 10L,
        fingerprint = "fp-$id",
        coverPath = null,
        addedAt = 1L,
        lastOpenedAt = null,
        lastPage = 0,
        lastOffset = 0f,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = false,
    )

    private fun bookmark(id: String, bookId: String, page: Long, createdAt: Long = page) =
        BookmarkEntity(id = id, bookId = bookId, page = page, label = "p$page", createdAt = createdAt)

    private fun highlight(id: String, bookId: String, page: Long, createdAt: Long = page) =
        HighlightEntity(
            id = id,
            bookId = bookId,
            page = page,
            colorIndex = 1,
            rectsJson = """[{"l":0.1,"t":0.2,"r":0.9,"b":0.3}]""",
            textSnippet = "something worth keeping",
            note = null,
            createdAt = createdAt,
        )

    @Test
    fun bookmarksAreReturnedInPageOrder() = runBlocking {
        bookDao.insert(book("bk"))
        bookmarkDao.insert(bookmark("m3", "bk", page = 3))
        bookmarkDao.insert(bookmark("m1", "bk", page = 1))
        bookmarkDao.insert(bookmark("m2", "bk", page = 2))

        val ids = bookmarkDao.observeForBook("bk").first().map { it.id }

        assertEquals(listOf("m1", "m2", "m3"), ids)
    }

    @Test
    fun highlightsAreReturnedInPageOrder() = runBlocking {
        bookDao.insert(book("bk"))
        highlightDao.insert(highlight("h2", "bk", page = 9))
        highlightDao.insert(highlight("h1", "bk", page = 4))

        val ids = highlightDao.observeForBook("bk").first().map { it.id }

        assertEquals(listOf("h1", "h2"), ids)
    }

    @Test
    fun highlightUpdateChangesNoteAndColor() = runBlocking {
        bookDao.insert(book("bk"))
        highlightDao.insert(highlight("h1", "bk", page = 1))

        val stored = highlightDao.observeForBook("bk").first().single()
        highlightDao.update(stored.copy(note = "looked this up", colorIndex = 3))

        val updated = highlightDao.observeForBook("bk").first().single()
        assertEquals("looked this up", updated.note)
        assertEquals(3, updated.colorIndex)
    }

    @Test
    fun deletingSingleAnnotationKeepsTheOthers() = runBlocking {
        bookDao.insert(book("bk"))
        bookmarkDao.insert(bookmark("m1", "bk", page = 1))
        bookmarkDao.insert(bookmark("m2", "bk", page = 2))

        bookmarkDao.delete("m1")

        assertEquals(listOf("m2"), bookmarkDao.observeForBook("bk").first().map { it.id })
    }

    @Test
    fun deletingBookCascadesToBookmarksAndHighlights() = runBlocking {
        bookDao.insert(book("bk"))
        bookmarkDao.insert(bookmark("m1", "bk", page = 1))
        highlightDao.insert(highlight("h1", "bk", page = 1))

        bookDao.delete("bk")

        assertTrue(bookmarkDao.observeForBook("bk").first().isEmpty())
        assertTrue(highlightDao.observeForBook("bk").first().isEmpty())
    }

    @Test
    fun annotationsOfOtherBooksSurviveACascade() = runBlocking {
        bookDao.insert(book("bk1"))
        bookDao.insert(book("bk2"))
        bookmarkDao.insert(bookmark("m1", "bk1", page = 1))
        bookmarkDao.insert(bookmark("m2", "bk2", page = 1))

        bookDao.delete("bk1")

        assertEquals(listOf("m2"), bookmarkDao.observeForBook("bk2").first().map { it.id })
    }

    @Test
    fun forPageFindsOnlyTheBookmarkOnThatPage() = runBlocking {
        bookDao.insert(book("bk"))
        bookmarkDao.insert(bookmark("m1", "bk", page = 1))
        bookmarkDao.insert(bookmark("m2", "bk", page = 2))

        assertEquals("m1", bookmarkDao.forPage("bk", page = 1)?.id)
        assertEquals(null, bookmarkDao.forPage("bk", page = 3))
        assertEquals(null, bookmarkDao.forPage("other", page = 1))
    }

    @Test
    fun setLabelChangesTheLabelAndCanClearIt() = runBlocking {
        bookDao.insert(book("bk"))
        bookmarkDao.insert(bookmark("m1", "bk", page = 1))

        bookmarkDao.setLabel("m1", "Where I stopped")
        assertEquals("Where I stopped", bookmarkDao.forPage("bk", page = 1)?.label)

        bookmarkDao.setLabel("m1", null)
        assertEquals(null, bookmarkDao.forPage("bk", page = 1)?.label)
    }
}
