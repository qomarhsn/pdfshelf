package com.qomarhsn.pdfshelf.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Category tree and membership rules: roots vs children, SET NULL promotion,
 * cascade on the join table only.
 */
class CategoryDaoTest {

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

    private fun category(id: String, parentId: String? = null, sortOrder: Int = 0) =
        CategoryEntity(
            id = id,
            name = "Category $id",
            parentId = parentId,
            sortOrder = sortOrder,
            colorArgb = null,
            icon = null,
            createdAt = 1_000L,
        )

    private fun book(id: String) = BookEntity(
        id = id,
        uri = "content://example/$id.pdf",
        treeUri = null,
        displayName = "$id.pdf",
        title = id,
        pageCount = 1,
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

    @Test
    fun observeRootsExcludesChildren() = runBlocking {
        categoryDao.insert(category("root"))
        categoryDao.insert(category("child", parentId = "root"))

        val rootIds = categoryDao.observeRoots().first().map { it.id }

        assertEquals(listOf("root"), rootIds)
    }

    @Test
    fun observeChildrenReturnsOnlyThatParentsChildren() = runBlocking {
        categoryDao.insert(category("a"))
        categoryDao.insert(category("a1", parentId = "a"))
        categoryDao.insert(category("a2", parentId = "a"))
        categoryDao.insert(category("b"))
        categoryDao.insert(category("b1", parentId = "b"))

        val ids = categoryDao.observeChildren("a").first().map { it.id }

        assertEquals(setOf("a1", "a2"), ids.toSet())
    }

    @Test
    fun childrenAreOrderedBySortOrderThenName() = runBlocking {
        categoryDao.insert(category("c-late", sortOrder = 10))
        categoryDao.insert(category("c-early", sortOrder = 1))
        categoryDao.insert(category("c-same-1", sortOrder = 5))

        val ids = categoryDao.observeRoots().first().map { it.id }

        assertEquals(listOf("c-early", "c-same-1", "c-late"), ids)
    }

    @Test
    fun deletingParentPromotesChildrenToRoots() = runBlocking {
        categoryDao.insert(category("root"))
        categoryDao.insert(category("child", parentId = "root"))

        categoryDao.delete("root")

        assertNull(categoryDao.byId("root"))
        assertEquals(listOf("child"), categoryDao.observeRoots().first().map { it.id })
    }

    @Test
    fun deletingCategoryCascadesJoinsButKeepsBooks() = runBlocking {
        bookDao.insert(book("bk"))
        categoryDao.insert(category("cat"))
        categoryDao.insert(category("other"))
        categoryDao.addToCategory(BookCategoryEntity(bookId = "bk", categoryId = "cat"))
        categoryDao.addToCategory(BookCategoryEntity(bookId = "bk", categoryId = "other"))

        categoryDao.delete("cat")

        assertEquals(listOf("other"), categoryDao.observeCategoriesForBook("bk").first().map { it.id })
        assertEquals("bk", bookDao.byId("bk")!!.id)
    }

    @Test
    fun observeBooksInCategoryJoinsBooks() = runBlocking {
        bookDao.insert(book("bk1"))
        bookDao.insert(book("bk2"))
        categoryDao.insert(category("cat"))
        categoryDao.addToCategory(BookCategoryEntity("bk1", "cat"))
        categoryDao.addToCategory(BookCategoryEntity("bk2", "cat"))

        val ids = categoryDao.observeBooksInCategory("cat").first().map { it.id }

        assertEquals(setOf("bk1", "bk2"), ids.toSet())
    }

    @Test
    fun removeFromCategoryDropsTheSingleMembership() = runBlocking {
        bookDao.insert(book("bk"))
        categoryDao.insert(category("cat"))
        categoryDao.insert(category("other"))
        categoryDao.addToCategory(BookCategoryEntity("bk", "cat"))
        categoryDao.addToCategory(BookCategoryEntity("bk", "other"))

        categoryDao.removeFromCategory("bk", "cat")

        assertEquals(listOf("other"), categoryDao.observeCategoriesForBook("bk").first().map { it.id })
    }

    @Test
    fun addingSameMembershipTwiceIsIdempotent() = runBlocking {
        bookDao.insert(book("bk"))
        categoryDao.insert(category("cat"))

        categoryDao.addToCategory(BookCategoryEntity("bk", "cat"))
        categoryDao.addToCategory(BookCategoryEntity("bk", "cat"))

        assertEquals(1, categoryDao.observeCategoriesForBook("bk").first().size)
    }

    @Test
    fun renameAndSetSortOrderUpdateTheRow() = runBlocking {
        categoryDao.insert(category("cat"))

        categoryDao.rename("cat", "Renamed")
        categoryDao.setSortOrder("cat", 9)

        val stored = categoryDao.byId("cat")!!
        assertEquals("Renamed", stored.name)
        assertEquals(9, stored.sortOrder)
    }

    @Test
    fun countBooksInCountsMemberships() = runBlocking {
        bookDao.insert(book("bk1"))
        bookDao.insert(book("bk2"))
        categoryDao.insert(category("cat"))
        categoryDao.addToCategory(BookCategoryEntity("bk1", "cat"))
        categoryDao.addToCategory(BookCategoryEntity("bk2", "cat"))

        assertEquals(2, categoryDao.countBooksIn("cat"))
    }
}
