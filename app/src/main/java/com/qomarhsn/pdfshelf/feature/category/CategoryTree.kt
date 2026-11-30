package com.qomarhsn.pdfshelf.feature.category

import com.qomarhsn.pdfshelf.core.database.CategoryEntity

/**
 * Tree helpers for pickers and breadcrumbs: one stable, depth-first order
 * (sortOrder, then name, matching the DAO ORDER BY) and ancestor walks.
 * A visited guard keeps corrupted data (cycles) from hanging the walk.
 */
object CategoryTree {

    /** Depth-first list with [depth] per row, parents before children everywhere. */
    fun orderedWithDepth(all: List<CategoryEntity>): List<Pair<CategoryEntity, Int>> {
        val childrenOf = all.groupBy { it.parentId }
        val knownIds = all.mapTo(HashSet()) { it.id }
        val visited = HashSet<String>(all.size)
        val result = ArrayList<Pair<CategoryEntity, Int>>(all.size)

        fun visit(category: CategoryEntity, depth: Int) {
            if (!visited.add(category.id)) return
            result += category to depth
            childrenOf[category.id].orEmpty().sortedWith(order).forEach { visit(it, depth + 1) }
        }

        childrenOf[null].orEmpty().sortedWith(order).forEach { visit(it, 0) }
        // Orphans (parent id not among the rows) still show, at depth zero.
        all.filter { it.parentId != null && it.parentId !in knownIds }
            .sortedWith(order)
            .forEach { visit(it, 0) }
        // Whatever a cycle kept unreachable from a root is appended, never dropped.
        all.filter { it.id !in visited }.sortedWith(order).forEach { visit(it, 0) }
        return result
    }

    /** Chain from the root down to [category], [] when the id is unknown. */
    fun breadcrumbs(category: CategoryEntity, all: List<CategoryEntity>): List<CategoryEntity> {
        val byId = all.associateBy { it.id }
        val chain = ArrayList<CategoryEntity>()
        var current: CategoryEntity? = category
        val visited = HashSet<String>(all.size)
        while (current != null && visited.add(current.id)) {
            chain += current
            current = current.parentId?.let { byId[it] }
        }
        chain.reverse()
        return chain
    }

    private val order = compareBy<CategoryEntity>({ it.sortOrder }, { it.name.lowercase() })
}
