package com.qomarhsn.pdfshelf.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Direct book count of one category, for the shelf tiles (PRD F1). */
data class CategoryBookCount(val categoryId: String, val bookCount: Int)

/** One (category, cover) pair, newest book first within a category, for the fanned shelf tile. */
data class CategoryCoverRow(val categoryId: String, val bookId: String, val coverPath: String)

@Dao
interface BookDao {

    @Insert
    suspend fun insert(book: BookEntity)

    /** Backup restore inserts the whole library in one transaction (PRD F10). */
    @Insert
    suspend fun insertAll(books: List<BookEntity>)

    @Update
    suspend fun update(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: String)

    /** Replace-mode restore starts from an empty library (rows only, files are never touched). */
    @Query("DELETE FROM books")
    suspend fun deleteAll()

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun byId(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE id = :id")
    fun observeById(id: String): Flow<BookEntity?>

    @Query("SELECT * FROM books")
    suspend fun allBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE uri = :uri LIMIT 1")
    suspend fun byUri(uri: String): BookEntity?

    @Query("SELECT * FROM books WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun byFingerprint(fingerprint: String): BookEntity?

    @Query("SELECT * FROM books ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE isFavorite = 1 ORDER BY lastOpenedAt DESC")
    fun observeFavorites(): Flow<List<BookEntity>>

    @Query(
        "SELECT * FROM books WHERE lastOpenedAt IS NOT NULL " +
            "ORDER BY lastOpenedAt DESC LIMIT :limit",
    )
    fun observeRecentlyOpened(limit: Int): Flow<List<BookEntity>>

    @Query("UPDATE books SET lastPage = :page, lastOffset = :offset WHERE id = :id")
    suspend fun setReadingPosition(id: String, page: Int, offset: Float)

    @Query("UPDATE books SET lastOpenedAt = :at WHERE id = :id")
    suspend fun touchOpened(id: String, at: Long)

    @Query("UPDATE books SET readingMode = :mode WHERE id = :id")
    suspend fun setReadingMode(id: String, mode: String?)

    @Query("UPDATE books SET isMissing = :missing WHERE id = :id")
    suspend fun setMissing(id: String, missing: Boolean)

    @Query("UPDATE books SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE books SET title = :title WHERE id = :id")
    suspend fun setTitle(id: String, title: String)

    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE fingerprint = :fingerprint)")
    suspend fun existsWithFingerprint(fingerprint: String): Boolean
}

@Dao
interface CategoryDao {

    @Insert
    suspend fun insert(category: CategoryEntity)

    /** Parents first, so the self-referencing foreign key holds during a restore. */
    @Insert
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Update
    suspend fun update(category: CategoryEntity)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun byId(id: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE parentId IS NULL ORDER BY sortOrder, name COLLATE NOCASE")
    fun observeRoots(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE parentId = :parentId ORDER BY sortOrder, name COLLATE NOCASE")
    fun observeChildren(parentId: String): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories")
    suspend fun all(): List<CategoryEntity>

    /** Flat list for pickers (move target, book sheet categories). */
    @Query("SELECT * FROM categories")
    fun observeAll(): Flow<List<CategoryEntity>>

    /** Direct book counts per category; categories without books are absent. */
    @Query("SELECT categoryId, COUNT(*) AS bookCount FROM book_category GROUP BY categoryId")
    fun observeBookCounts(): Flow<List<CategoryBookCount>>

    /** Newest-book-first cover rows per category; the UI keeps the first three per shelf. */
    @Query(
        "SELECT bc.categoryId AS categoryId, bc.bookId AS bookId, books.coverPath AS coverPath " +
            "FROM book_category AS bc JOIN books ON books.id = bc.bookId " +
            "WHERE books.coverPath IS NOT NULL " +
            "ORDER BY bc.categoryId, books.addedAt DESC",
    )
    fun observeCategoryCovers(): Flow<List<CategoryCoverRow>>

    @Query("SELECT * FROM categories WHERE parentId = :parentId")
    suspend fun childrenOf(parentId: String): List<CategoryEntity>

    /** `-1` when the parent has no children yet, so the first created sibling gets sortOrder 0. */
    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM categories WHERE parentId IS :parentId")
    suspend fun maxSiblingSortOrder(parentId: String?): Int

    /**
     * Delete semantics from PRD F1: the children of the deleted category move up one level,
     * adopting its parent (roots promote their children to roots). Run before [delete].
     */
    @Query(
        "UPDATE categories SET parentId = (SELECT parentId FROM categories WHERE id = :id) " +
            "WHERE parentId = :id",
    )
    suspend fun promoteChildrenOf(id: String)

    @Query("UPDATE categories SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("UPDATE categories SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: String, sortOrder: Int)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addToCategory(join: BookCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addAllToCategories(joins: List<BookCategoryEntity>)

    @Query("DELETE FROM book_category")
    suspend fun deleteAllMemberships()

    @Query("DELETE FROM book_category WHERE bookId = :bookId AND categoryId = :categoryId")
    suspend fun removeFromCategory(bookId: String, categoryId: String)

    @Query(
        "SELECT categories.* FROM categories " +
            "JOIN book_category ON categories.id = book_category.categoryId " +
            "WHERE book_category.bookId = :bookId ORDER BY categories.name COLLATE NOCASE",
    )
    fun observeCategoriesForBook(bookId: String): Flow<List<CategoryEntity>>

    @Query(
        "SELECT books.* FROM books " +
            "JOIN book_category ON books.id = book_category.bookId " +
            "WHERE book_category.categoryId = :categoryId ORDER BY books.addedAt DESC",
    )
    fun observeBooksInCategory(categoryId: String): Flow<List<BookEntity>>

    @Query("SELECT COUNT(*) FROM book_category WHERE categoryId = :categoryId")
    suspend fun countBooksIn(categoryId: String): Int

    /** All book-category join rows; the Books screen joins category names in memory for search. */
    @Query("SELECT * FROM book_category")
    fun observeAllMemberships(): Flow<List<BookCategoryEntity>>
}

@Dao
interface TagDao {

    /** IGNORE with the NOCASE unique index: -1 means "already tagged with this name". */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: TagEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(tags: List<TagEntity>)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM tags")
    suspend fun deleteAll()

    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun byName(name: String): TagEntity?

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<TagEntity>>

    /** All book-tag join rows; the Books screen joins tag names in memory for search. */
    @Query("SELECT * FROM book_tag")
    fun observeAllBookTags(): Flow<List<BookTagEntity>>

    @Query("UPDATE tags SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addToBook(join: BookTagEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addAllToBooks(joins: List<BookTagEntity>)

    @Query("DELETE FROM book_tag")
    suspend fun deleteAllBookTags()

    @Query("DELETE FROM book_tag WHERE bookId = :bookId AND tagId = :tagId")
    suspend fun removeFromBook(bookId: String, tagId: String)

    @Query(
        "SELECT tags.* FROM tags " +
            "JOIN book_tag ON tags.id = book_tag.tagId " +
            "WHERE book_tag.bookId = :bookId ORDER BY tags.name COLLATE NOCASE",
    )
    fun observeTagsForBook(bookId: String): Flow<List<TagEntity>>
}

@Dao
interface BookmarkDao {

    @Insert
    suspend fun insert(bookmark: BookmarkEntity)

    @Insert
    suspend fun insertAll(bookmarks: List<BookmarkEntity>)

    @Query("SELECT * FROM bookmarks")
    suspend fun all(): List<BookmarkEntity>

    @Query("DELETE FROM bookmarks")
    suspend fun deleteAll()

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY page ASC, createdAt ASC")
    fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    /** The bookmark on exactly [page], for the reader's toggle (one per page). */
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId AND page = :page LIMIT 1")
    suspend fun forPage(bookId: String, page: Long): BookmarkEntity?

    @Query("UPDATE bookmarks SET label = :label WHERE id = :id")
    suspend fun setLabel(id: String, label: String?)
}

@Dao
interface HighlightDao {

    @Insert
    suspend fun insert(highlight: HighlightEntity)

    @Insert
    suspend fun insertAll(highlights: List<HighlightEntity>)

    @Query("SELECT * FROM highlights")
    suspend fun all(): List<HighlightEntity>

    @Query("DELETE FROM highlights")
    suspend fun deleteAll()

    @Update
    suspend fun update(highlight: HighlightEntity)

    @Query("DELETE FROM highlights WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE highlights SET colorIndex = :colorIndex WHERE id = :id")
    suspend fun setColor(id: String, colorIndex: Int)

    @Query("UPDATE highlights SET note = :note WHERE id = :id")
    suspend fun setNote(id: String, note: String?)

    @Query("SELECT * FROM highlights WHERE bookId = :bookId ORDER BY page ASC, createdAt ASC")
    fun observeForBook(bookId: String): Flow<List<HighlightEntity>>
}
