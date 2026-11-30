package com.qomarhsn.pdfshelf.feature.category

import com.qomarhsn.pdfshelf.core.database.CategoryEntity

/**
 * Pure category-tree rules (PRD F1): nesting to any depth, cycles impossible.
 * Kept side-effect free so the whole tree logic is unit-testable on the JVM.
 */
object CategoryRules {

    /**
     * True when placing [movingId] under [newParentId] would make the tree cyclic:
     * parenting a category to itself or to one of its own descendants. A null parent
     * (making it a root) can never cycle. A bounded walk so corrupt data with an
     * existing cycle cannot loop forever.
     */
    fun moveWouldCycle(all: List<CategoryEntity>, movingId: String, newParentId: String?): Boolean {
        if (newParentId == null) return false // becoming a root can never cycle
        if (newParentId == movingId) return true // self-parenting
        var cursor: String? = newParentId
        var steps = 0
        while (cursor != null && steps++ <= all.size) {
            if (cursor == movingId) return true
            cursor = all.firstOrNull { it.id == cursor }?.parentId
        }
        // Walking off the tree (dangling parent id) is not a cycle; the caller checks existence.
        return false
    }

    /** Children of [id] keep their place in the tree when [id] disappears: they move up one level. */
    fun replacementParentFor(deleted: CategoryEntity): String? = deleted.parentId
}
