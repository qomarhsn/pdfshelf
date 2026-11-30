package com.qomarhsn.pdfshelf.feature.category

import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Depth-first ordering for pickers and ancestor walks for breadcrumbs (PRD F1). */
class CategoryTreeTest {

    private fun category(id: String, parentId: String?, sortOrder: Int = 0, name: String = id) = CategoryEntity(
        id = id,
        name = name,
        parentId = parentId,
        sortOrder = sortOrder,
        colorArgb = null,
        icon = null,
        createdAt = 1_000L,
    )

    @Test
    fun `ordered lists parents before children with depths`() {
        val all = listOf(
            category("root-b", null, sortOrder = 2),
            category("child-b1", "root-b"),
            category("root-a", null, sortOrder = 1),
            category("grandchild", "child-b1"),
        )

        val result = CategoryTree.orderedWithDepth(all)

        assertEquals(
            listOf(
                "root-a" to 0,
                "root-b" to 0,
                "child-b1" to 1,
                "grandchild" to 2,
            ),
            result.map { it.first.id to it.second },
        )
    }

    @Test
    fun `siblings sort by sortOrder then name`() {
        val all = listOf(
            category("z", null, sortOrder = 0, name = "Zeta"),
            category("b", null, sortOrder = 1, name = "beta"),
            category("a", null, sortOrder = 1, name = "Alpha"),
        )

        assertEquals(
            listOf("z", "a", "b"),
            CategoryTree.orderedWithDepth(all).map { it.first.id },
        )
    }

    @Test
    fun `orphans with unknown parents still appear at depth zero`() {
        val all = listOf(category("root", null), category("orphan", "ghost-parent"))

        val result = CategoryTree.orderedWithDepth(all)

        assertEquals(listOf("root", "orphan"), result.map { it.first.id })
        assertEquals(listOf(0, 0), result.map { it.second })
    }

    @Test
    fun `cycle members do not disappear from pickers`() {
        val all = listOf(
            category("a", "b"),
            category("b", "a"),
            category("root", null),
        )

        val result = CategoryTree.orderedWithDepth(all).map { it.first.id }.toSet()

        assertEquals(setOf("a", "b", "root"), result)
    }

    @Test
    fun `breadcrumbs walk from the root down to the category`() {
        val all = listOf(
            category("root", null),
            category("mid", "root"),
            category("leaf", "mid"),
        )

        assertEquals(
            listOf("root", "mid", "leaf"),
            CategoryTree.breadcrumbs(category("leaf", "mid"), all).map { it.id },
        )
    }

    @Test
    fun `breadcrumbs of a root are just the root`() {
        val all = listOf(category("root", null))

        assertEquals(listOf("root"), CategoryTree.breadcrumbs(category("root", null), all).map { it.id })
    }
}
