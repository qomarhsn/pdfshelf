package com.qomarhsn.pdfshelf.feature.category

import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.FakeDb
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Category tree rules (PRD F1): any depth of nesting, cycles impossible. */
class CategoryRulesTest {

    private val db = FakeDb()

    private fun cat(id: String, parentId: String?) = db.newCategory(id, parentId = parentId).also {
        db.categories[id] = it
    }

    private fun all(): List<CategoryEntity> = db.categories.values.toList()

    @Test
    fun `moving a root under another tree is allowed`() {
        cat("a", parentId = null)
        cat("b", parentId = null)
        cat("b1", parentId = "b")

        assertEquals(false, CategoryRules.moveWouldCycle(all(), "a", "b"))
    }

    @Test
    fun `moving under a null parent is always allowed`() {
        cat("a", parentId = null)
        cat("a1", parentId = "a")

        assertEquals(false, CategoryRules.moveWouldCycle(all(), "a1", null))
    }

    @Test
    fun `self parenting is refused`() {
        cat("a", parentId = null)

        assertEquals(true, CategoryRules.moveWouldCycle(all(), "a", "a"))
    }

    @Test
    fun `moving a parent under its direct child is refused`() {
        cat("a", parentId = null)
        cat("a1", parentId = "a")

        assertEquals(true, CategoryRules.moveWouldCycle(all(), "a", "a1"))
    }

    @Test
    fun `moving a parent under its deep descendant is refused`() {
        cat("a", parentId = null)
        cat("a1", parentId = "a")
        cat("a2", parentId = "a1")
        cat("a3", parentId = "a2")

        assertEquals(true, CategoryRules.moveWouldCycle(all(), "a", "a3"))
    }

    @Test
    fun `moving a child under its own ancestor is fine`() {
        cat("a", parentId = null)
        cat("a1", parentId = "a")
        cat("a2", parentId = "a1")

        assertEquals(false, CategoryRules.moveWouldCycle(all(), "a2", "a"))
    }

    @Test
    fun `siblings cannot cycle each other`() {
        cat("root", parentId = null)
        cat("x", parentId = "root")
        cat("y", parentId = "root")
        cat("x1", parentId = "x")

        assertEquals(false, CategoryRules.moveWouldCycle(all(), "x1", "y")) // cousin move, fine
        assertEquals(false, CategoryRules.moveWouldCycle(all(), "y", "x1")) // childless y, fine
        assertEquals(true, CategoryRules.moveWouldCycle(all(), "x", "x1")) // x into its own child
    }

    @Test
    fun `an existing corrupt cycle terminates instead of hanging`() {
        // Data corruption produced a 2-cycle; the check must return without looping forever.
        cat("p", parentId = null)
        cat("q", parentId = null)
        db.categories["p"] = db.categories.getValue("p").copy(parentId = "q")
        db.categories["q"] = db.categories.getValue("q").copy(parentId = "p")

        assertEquals(false, CategoryRules.moveWouldCycle(all(), "p", null))
        assertEquals(true, CategoryRules.moveWouldCycle(all(), "p", "q"))
    }

    @Test
    fun `dangling parent id is not a cycle`() {
        cat("a", parentId = null)

        assertEquals(false, CategoryRules.moveWouldCycle(all(), "a", "ghost"))
    }

    @Test
    fun `deleted category hands its parent down to its children`() {
        val deleted = db.newCategory("mid", parentId = "grand")

        assertEquals("grand", CategoryRules.replacementParentFor(deleted))
        assertNull(CategoryRules.replacementParentFor(db.newCategory("root")))
    }
}
