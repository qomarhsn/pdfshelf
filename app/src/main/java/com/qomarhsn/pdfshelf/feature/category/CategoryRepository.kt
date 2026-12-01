package com.qomarhsn.pdfshelf.feature.category

import com.qomarhsn.pdfshelf.core.database.BookCategoryEntity
import com.qomarhsn.pdfshelf.core.database.CategoryBookCount
import com.qomarhsn.pdfshelf.core.database.CategoryCoverRow
import com.qomarhsn.pdfshelf.core.database.CategoryDao
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import kotlinx.coroutines.flow.Flow

/** Why [CategoryRepository.move] refused a move. */
enum class MoveRejection { TARGET_MISSING, WOULD_CYCLE }

sealed interface MoveResult {
    data object Moved : MoveResult
    data class Rejected(val reason: MoveRejection) : MoveResult
}

/**
 * Category tree operations (PRD F1): create/rename/recolor, cycle-proof moves, delete with
 * children moving up one level, and book membership. SQL specifics live in [CategoryDao];
 * this class owns the semantics and wraps multi-statement changes in a transaction.
 */
class CategoryRepository(
    private val categories: CategoryDao,
    private val inTransaction: suspend (block: suspend () -> Unit) -> Unit = { it() },
    private val newId: () -> String = { java.util.UUID.randomUUID().toString() },
    private val now: () -> Long = System::currentTimeMillis,
) {

    fun observeRoots(): Flow<List<CategoryEntity>> = categories.observeRoots()

    fun observeChildren(id: String): Flow<List<CategoryEntity>> = categories.observeChildren(id)

    /** Flat list for pickers (move target, book sheet categories, search joins). */
    fun observeAll(): Flow<List<CategoryEntity>> = categories.observeAll()

    /** Direct book counts per category, for the shelf tiles. */
    fun observeBookCounts(): Flow<List<CategoryBookCount>> = categories.observeBookCounts()

    /** Newest-book-first cover rows per category, for the fanned shelf tile. */
    fun observeCategoryCovers(): Flow<List<CategoryCoverRow>> = categories.observeCategoryCovers()

    /** All join rows; the Books screen joins category names in memory for search. */
    fun observeAllMemberships(): Flow<List<BookCategoryEntity>> = categories.observeAllMemberships()

    fun observeCategoriesForBook(bookId: String): Flow<List<CategoryEntity>> =
        categories.observeCategoriesForBook(bookId)

    fun observeBooksInCategory(categoryId: String): Flow<List<com.qomarhsn.pdfshelf.core.database.BookEntity>> =
        categories.observeBooksInCategory(categoryId)

    suspend fun byId(id: String): CategoryEntity? = categories.byId(id)

    /** Flat snapshot, for planners that must not race the tree they are about to extend. */
    suspend fun all(): List<CategoryEntity> = categories.all()

    /** New siblings sort after the current maximum of their level. */
    suspend fun create(
        name: String,
        parentId: String?,
        colorArgb: Int? = null,
        icon: String? = null,
    ): CategoryEntity {
        val sortOrder = categories.maxSiblingSortOrder(parentId) + 1
        val category = CategoryEntity(
            id = newId(),
            name = name.trim(),
            parentId = parentId,
            sortOrder = sortOrder,
            colorArgb = colorArgb,
            icon = icon,
            createdAt = now(),
        )
        categories.insert(category)
        return category
    }

    suspend fun rename(id: String, name: String) = categories.rename(id, name.trim())

    suspend fun setAppearance(id: String, colorArgb: Int?, icon: String?) {
        val current = categories.byId(id) ?: return
        categories.update(current.copy(colorArgb = colorArgb, icon = icon))
    }

    /**
     * Re-parent a category. Refuses to parent to itself or into its own subtree;
     * the new parent must exist when not null.
     */
    suspend fun move(id: String, newParentId: String?): MoveResult {
        if (newParentId != null && categories.byId(newParentId) == null) {
            return MoveResult.Rejected(MoveRejection.TARGET_MISSING)
        }
        val all = categories.all()
        if (CategoryRules.moveWouldCycle(all, id, newParentId)) {
            return MoveResult.Rejected(MoveRejection.WOULD_CYCLE)
        }
        val current = categories.byId(id) ?: return MoveResult.Rejected(MoveRejection.TARGET_MISSING)
        categories.update(current.copy(parentId = newParentId))
        return MoveResult.Moved
    }

    /**
     * Delete semantics from PRD F1: books and files are never touched; the deleted category's
     * children move up one level (a root's children become roots); the category's own
     * memberships cascade away in Room.
     */
    suspend fun delete(id: String) = inTransaction {
        categories.promoteChildrenOf(id)
        categories.delete(id)
    }

    /** A book can sit on several shelves (PRD F3); the join is idempotent. */
    suspend fun addBook(bookId: String, categoryId: String) =
        categories.addToCategory(BookCategoryEntity(bookId, categoryId))

    suspend fun removeBook(bookId: String, categoryId: String) =
        categories.removeFromCategory(bookId, categoryId)

    suspend fun countBooksIn(categoryId: String): Int = categories.countBooksIn(categoryId)
}
