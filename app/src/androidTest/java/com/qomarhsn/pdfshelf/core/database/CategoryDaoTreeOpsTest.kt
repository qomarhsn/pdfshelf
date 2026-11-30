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
 * M2 tree operations behind the repository: one-shot reads for the cycle check,
 * sibling sort order, and the promote-children-one-level delete semantics (PRD F1).
 */
class CategoryDaoTreeOpsTest {

    private lateinit var db: PdfshelfDatabase
    private val dao get() = db.categoryDao()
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
    fun allReturnsEveryCategoryIncludingNested() = runBlocking {
        dao.insert(category("root"))
        dao.insert(category("mid", parentId = "root"))
        dao.insert(category("leaf", parentId = "mid"))

        assertEquals(setOf("root", "mid", "leaf"), dao.all().map { it.id }.toSet())
    }

    @Test
    fun childrenOfReturnsDirectChildrenOnly() = runBlocking {
        dao.insert(category("root"))
        dao.insert(category("childA", parentId = "root", sortOrder = 2))
        dao.insert(category("childB", parentId = "root", sortOrder = 1))
        dao.insert(category("grandchild", parentId = "childA"))

        // One-shot lookup for tree checks: membership matters, not order.
        assertEquals(setOf("childA", "childB"), dao.childrenOf("root").map { it.id }.toSet())
        assertEquals(listOf("grandchild"), dao.childrenOf("childA").map { it.id })
    }

    @Test
    fun maxSiblingSortOrderHandlesRootsAndChildrenIndependently() = runBlocking {
        dao.insert(category("rootA", sortOrder = 4))
        dao.insert(category("rootB", parentId = null, sortOrder = 2))
        dao.insert(category("child", parentId = "rootA", sortOrder = 7))

        assertEquals(4, dao.maxSiblingSortOrder(null))
        assertEquals(7, dao.maxSiblingSortOrder("rootA"))
        assertEquals(-1, dao.maxSiblingSortOrder("empty-parent"))
    }

    @Test
    fun promoteChildrenOfMovesChildrenUpOneLevel() = runBlocking {
        dao.insert(category("grand"))
        dao.insert(category("mid", parentId = "grand"))
        dao.insert(category("leafA", parentId = "mid", sortOrder = 1))
        dao.insert(category("leafB", parentId = "mid", sortOrder = 2))

        dao.promoteChildrenOf("mid")

        assertEquals("grand", dao.byId("leafA")!!.parentId)
        assertEquals("grand", dao.byId("leafB")!!.parentId)
    }

    @Test
    fun promoteChildrenOfARootPromotesThemToRoots() = runBlocking {
        dao.insert(category("root"))
        dao.insert(category("child", parentId = "root"))

        dao.promoteChildrenOf("root")

        assertNullParent("child")
    }

    private suspend fun assertNullParent(id: String) {
        assertEquals(null, dao.byId(id)!!.parentId)
    }

    @Test
    fun promoteThenDeleteKeepsBooksReachableThroughOtherCategories() = runBlocking {
        bookDao.insert(book("bk"))
        dao.insert(category("cat"))
        dao.insert(category("other"))
        dao.insert(category("child", parentId = "cat"))
        dao.addToCategory(BookCategoryEntity("bk", "child"))
        dao.addToCategory(BookCategoryEntity("bk", "other"))

        dao.promoteChildrenOf("cat")
        dao.delete("cat")

        // Book stays; the deleted category's membership cascades away, but the promoted child
        // (still alive, now a root) and "other" both keep their memberships.
        assertEquals("bk", bookDao.byId("bk")!!.id)
        assertEquals(setOf("child", "other"), dao.observeCategoriesForBook("bk").first().map { it.id }.toSet())
        assertTrue(dao.observeBooksInCategory("other").first().any { it.id == "bk" })
        assertTrue(dao.observeBooksInCategory("child").first().any { it.id == "bk" })
    }

    @Test
    fun bookInTwoCategoriesRemovingOneKeepsTheOther() = runBlocking {
        bookDao.insert(book("bk"))
        dao.insert(category("one"))
        dao.insert(category("two"))
        dao.addToCategory(BookCategoryEntity("bk", "one"))
        dao.addToCategory(BookCategoryEntity("bk", "two"))

        dao.removeFromCategory("bk", "one")

        assertEquals(listOf("two"), dao.observeCategoriesForBook("bk").first().map { it.id })
        assertEquals(1, dao.countBooksIn("two"))
    }
}
