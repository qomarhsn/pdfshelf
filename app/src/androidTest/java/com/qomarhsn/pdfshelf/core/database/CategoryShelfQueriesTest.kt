package com.qomarhsn.pdfshelf.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The shelf-tile queries the Library home is built on (M3): direct book counts and
 * newest-first cover rows per category.
 */
class CategoryShelfQueriesTest {

    private lateinit var db: PdfshelfDatabase
    private val categoryDao get() = db.categoryDao()
    private val bookDao get() = db.bookDao()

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

    private fun book(id: String, addedAt: Long, coverPath: String? = "/covers/$id.jpg") = BookEntity(
        id = id,
        uri = "content://example/$id.pdf",
        treeUri = null,
        displayName = "$id.pdf",
        title = id,
        pageCount = 1,
        sizeBytes = 10L,
        fingerprint = "fp-$id",
        coverPath = coverPath,
        addedAt = addedAt,
        lastOpenedAt = null,
        lastPage = 0,
        lastOffset = 0f,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = false,
    )

    private fun category(id: String, parentId: String? = null) = CategoryEntity(
        id = id,
        name = "Category $id",
        parentId = parentId,
        sortOrder = 0,
        colorArgb = null,
        icon = null,
        createdAt = 1_000L,
    )

    @Test
    fun bookCountsAreDirectPerCategory() = runBlocking {
        bookDao.insert(book("b1", addedAt = 1))
        bookDao.insert(book("b2", addedAt = 2))
        bookDao.insert(book("b3", addedAt = 3))
        categoryDao.insert(category("c1"))
        categoryDao.insert(category("c2"))
        // b1 sits on two shelves; c3 stays empty and must not appear at all.
        categoryDao.addToCategory(BookCategoryEntity("b1", "c1"))
        categoryDao.addToCategory(BookCategoryEntity("b1", "c2"))
        categoryDao.addToCategory(BookCategoryEntity("b2", "c1"))
        categoryDao.insert(category("c3"))

        val counts = categoryDao.observeBookCounts().first().associate { it.categoryId to it.bookCount }

        assertEquals(2, counts["c1"])
        assertEquals(1, counts["c2"])
        assertEquals(null, counts["c3"])
    }

    @Test
    fun coverRowsAreNewestFirstWithinCategoryAndSkipCoverlessBooks() = runBlocking {
        bookDao.insert(book("old", addedAt = 1))
        bookDao.insert(book("new", addedAt = 2))
        bookDao.insert(book("coverless", addedAt = 3, coverPath = null))
        categoryDao.insert(category("c1"))
        categoryDao.addToCategory(BookCategoryEntity("old", "c1"))
        categoryDao.addToCategory(BookCategoryEntity("new", "c1"))
        categoryDao.addToCategory(BookCategoryEntity("coverless", "c1"))

        val rows = categoryDao.observeCategoryCovers().first()

        assertEquals(listOf("new", "old"), rows.map { it.bookId })
        assertEquals(listOf("c1", "c1"), rows.map { it.categoryId })
    }

    @Test
    fun membershipAndTagJoinQueriesReturnAllRows() = runBlocking {
        val book = book("b1", addedAt = 1)
        bookDao.insert(book)
        categoryDao.insert(category("c1"))
        categoryDao.addToCategory(BookCategoryEntity("b1", "c1"))
        db.tagDao().insert(TagEntity(id = "t1", name = "essays"))
        db.tagDao().addToBook(BookTagEntity("b1", "t1"))

        assertEquals(1, categoryDao.observeAllMemberships().first().size)
        assertEquals(1, db.tagDao().observeAllBookTags().first().size)
        assertEquals(listOf("c1"), categoryDao.observeAll().first().map { it.id })
    }
}
