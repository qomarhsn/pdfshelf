package com.qomarhsn.pdfshelf.feature.category

import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Repository semantics on top of the pure rules: ordering, delete reparenting, membership. */
class CategoryRepositoryTest {

    private val db = FakeDb()
    private val dao = FakeCategoryDao(db)
    private var transactionRan = 0

    private fun repository() = CategoryRepository(
        categories = dao,
        inTransaction = { block ->
            transactionRan++
            block()
        },
        newId = { "id-${db.categories.size + 1}" },
        now = { 1_000L },
    )

    @Test
    fun `create trims the name and sorts after the current maximum`() = runTest {
        val repo = repository()
        db.categories["s1"] = db.newCategory("s1", sortOrder = 4)

        val root = repo.create(" Fiction ", parentId = null)
        val child = repo.create("Poetry", parentId = root.id)

        assertEquals("Fiction", root.name)
        assertEquals(5, root.sortOrder) // max of the root level + 1
        assertEquals(0, child.sortOrder) // empty sibling set -> -1 + 1
        assertEquals(root.id, child.parentId)
        assertEquals(1_000L, root.createdAt)
    }

    @Test
    fun `rename trims whitespace`() = runTest {
        val repo = repository()
        val created = repo.create("Nonfiction", parentId = null)

        repo.rename(created.id, "  Essays  ")

        assertEquals("Essays", dao.byId(created.id)?.name)
    }

    @Test
    fun `setAppearance changes color and icon in place`() = runTest {
        val repo = repository()
        val created = repo.create("Maps", parentId = null)

        repo.setAppearance(created.id, colorArgb = 0xFF0088FF.toInt(), icon = "map")

        val stored = dao.byId(created.id)!!
        assertEquals(0xFF0088FF.toInt(), stored.colorArgb)
        assertEquals("map", stored.icon)
    }

    @Test
    fun `move to a new parent succeeds`() = runTest {
        val repo = repository()
        val parent = repo.create("Shelves", parentId = null)
        val child = repo.create("Loose", parentId = null)

        val result = repo.move(child.id, parent.id)

        assertEquals(MoveResult.Moved, result)
        assertEquals(parent.id, dao.byId(child.id)?.parentId)
    }

    @Test
    fun `move to a missing target is refused`() = runTest {
        val repo = repository()
        val child = repo.create("Loose", parentId = null)

        val result = repo.move(child.id, "ghost")

        assertEquals(MoveResult.Rejected(MoveRejection.TARGET_MISSING), result)
        assertNull(dao.byId(child.id)?.parentId)
    }

    @Test
    fun `move into the own subtree is refused and changes nothing`() = runTest {
        val repo = repository()
        val root = repo.create("Root", parentId = null)
        val mid = repo.create("Mid", parentId = root.id)
        repo.create("Leaf", parentId = mid.id)

        val result = repo.move(root.id, mid.id)

        assertEquals(MoveResult.Rejected(MoveRejection.WOULD_CYCLE), result)
        assertNull(dao.byId(root.id)?.parentId)
    }

    @Test
    fun `move of a missing category is refused`() = runTest {
        val repo = repository()

        assertEquals(MoveResult.Rejected(MoveRejection.TARGET_MISSING), repo.move("ghost", null))
    }

    @Test
    fun `delete promotes children one level up inside a transaction`() = runTest {
        val repo = repository()
        val grand = repo.create("Grand", parentId = null)
        val mid = repo.create("Mid", parentId = grand.id)
        val leaf = repo.create("Leaf", parentId = mid.id)

        repo.delete(mid.id)

        assertNull(dao.byId(mid.id))
        assertEquals(grand.id, dao.byId(leaf.id)?.parentId)
        assertEquals(1, transactionRan) // promote + delete are atomic
    }

    @Test
    fun `deleting a root promotes its children to roots`() = runTest {
        val repo = repository()
        val root = repo.create("Root", parentId = null)
        val child = repo.create("Child", parentId = root.id)

        repo.delete(root.id)

        assertNull(dao.byId(child.id)?.parentId)
    }

    @Test
    fun `deleting a category keeps the books`() = runTest {
        val repo = repository()
        val cat = repo.create("Gone", parentId = null)
        db.books["bk"] = db.newBook("bk")
        repo.addBook("bk", cat.id)

        repo.delete(cat.id)

        assertEquals("bk", db.books["bk"]?.id)
        assertEquals(false, db.bookCategories.any { it.bookId == "bk" && it.categoryId == cat.id })
    }

    @Test
    fun `membership is additive across several categories and removable`() = runTest {
        val repo = repository()
        val one = repo.create("One", parentId = null)
        val two = repo.create("Two", parentId = null)
        db.books["bk"] = db.newBook("bk")

        repo.addBook("bk", one.id)
        repo.addBook("bk", two.id)
        repo.addBook("bk", one.id) // idempotent

        assertEquals(1, repo.countBooksIn(one.id))
        assertEquals(1, repo.countBooksIn(two.id))

        repo.removeBook("bk", one.id)

        assertEquals(0, repo.countBooksIn(one.id))
        assertEquals(1, repo.countBooksIn(two.id))
    }

    @Test
    fun `countBooksIn is zero for an unknown category`() = runTest {
        assertTrue(repository().countBooksIn("ghost") == 0)
    }
}
