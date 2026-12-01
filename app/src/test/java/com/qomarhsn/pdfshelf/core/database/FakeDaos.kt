package com.qomarhsn.pdfshelf.core.database

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * In-memory DAO fakes for JVM unit tests of repositories and use cases.
 * Query reactivity is covered by the on-device Room tests; these fakes snapshot at call time.
 */
class FakeDb {
    val books = LinkedHashMap<String, BookEntity>()
    val categories = LinkedHashMap<String, CategoryEntity>()
    val tags = LinkedHashMap<String, TagEntity>()
    val bookCategories = LinkedHashSet<BookCategoryEntity>()
    val bookTags = LinkedHashSet<BookTagEntity>()

    /** Bookmarks as a hot flow so observers see later changes, like a Room flow would. */
    val bookmarks = MutableStateFlow<List<BookmarkEntity>>(emptyList())

    /** Highlights, same hot-flow behaviour as bookmarks. */
    val highlights = MutableStateFlow<List<HighlightEntity>>(emptyList())

    fun newBook(
        id: String,
        uri: String = "content://example/$id.pdf",
        fingerprint: String = "fp-$id",
        title: String = "Title $id",
        isFavorite: Boolean = false,
        isMissing: Boolean = false,
        pageCount: Int = 42,
    ) = BookEntity(
        id = id,
        uri = uri,
        treeUri = null,
        displayName = "$id.pdf",
        title = title,
        pageCount = pageCount,
        sizeBytes = 1_234L,
        fingerprint = fingerprint,
        coverPath = null,
        addedAt = 1_000L,
        lastOpenedAt = null,
        lastPage = 0,
        lastOffset = 0f,
        readingMode = null,
        isFavorite = isFavorite,
        isMissing = isMissing,
        isEncrypted = false,
    )

    fun newCategory(id: String, name: String = "Category $id", parentId: String? = null, sortOrder: Int = 0) =
        CategoryEntity(
            id = id,
            name = name,
            parentId = parentId,
            sortOrder = sortOrder,
            colorArgb = null,
            icon = null,
            createdAt = 1_000L,
        )

    fun newTag(id: String, name: String) = TagEntity(id = id, name = name)
}

class FakeBookDao(private val db: FakeDb) : BookDao {
    override suspend fun insert(book: BookEntity) {
        check(book.id !in db.books) { "book ${book.id} already exists (Room @Insert aborts)" }
        db.books[book.id] = book
    }

    override suspend fun insertAll(books: List<BookEntity>) {
        books.forEach { check(it.id !in db.books) { "book ${it.id} already exists (Room @Insert aborts)" } }
        books.forEach { db.books[it.id] = it }
    }

    override suspend fun deleteAll() {
        db.books.clear()
        db.bookCategories.clear()
        db.bookTags.clear()
        db.bookmarks.value = emptyList()
        db.highlights.value = emptyList()
    }

    override suspend fun update(book: BookEntity) {
        require(db.books.containsKey(book.id)) { "unknown book ${book.id}" }
        db.books[book.id] = book
    }

    override suspend fun delete(id: String) {
        db.books.remove(id)
        db.bookCategories.removeAll { it.bookId == id }
        db.bookTags.removeAll { it.bookId == id }
    }

    override suspend fun byId(id: String): BookEntity? = db.books[id]

    override fun observeById(id: String): Flow<BookEntity?> = flowOf(db.books[id])

    override suspend fun allBooks(): List<BookEntity> = db.books.values.toList()

    override suspend fun byUri(uri: String): BookEntity? = db.books.values.firstOrNull { it.uri == uri }

    override suspend fun byFingerprint(fingerprint: String): BookEntity? =
        db.books.values.firstOrNull { it.fingerprint == fingerprint }

    override fun observeAll(): Flow<List<BookEntity>> =
        flowOf(db.books.values.sortedByDescending { it.addedAt })

    override fun observeFavorites(): Flow<List<BookEntity>> = flowOf(
        db.books.values.filter { it.isFavorite }.sortedByDescending { it.lastOpenedAt ?: Long.MIN_VALUE },
    )

    override fun observeRecentlyOpened(limit: Int): Flow<List<BookEntity>> = flowOf(
        db.books.values.filter { it.lastOpenedAt != null }.sortedByDescending { it.lastOpenedAt }.take(limit),
    )

    /** Every position write as (bookId, page, offset), so debounce behaviour is observable. */
    val positionWrites = mutableListOf<Triple<String, Int, Float>>()

    override suspend fun setReadingPosition(id: String, page: Int, offset: Float) {
        positionWrites += Triple(id, page, offset)
        db.books[id] = db.books.getValue(id).copy(lastPage = page, lastOffset = offset)
    }

    override suspend fun setReadingMode(id: String, mode: String?) {
        db.books[id] = db.books.getValue(id).copy(readingMode = mode)
    }

    override suspend fun touchOpened(id: String, at: Long) {
        db.books[id] = db.books.getValue(id).copy(lastOpenedAt = at)
    }

    override suspend fun setMissing(id: String, missing: Boolean) {
        db.books[id] = db.books.getValue(id).copy(isMissing = missing)
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) {
        db.books[id] = db.books.getValue(id).copy(isFavorite = favorite)
    }

    override suspend fun setTitle(id: String, title: String) {
        db.books[id] = db.books.getValue(id).copy(title = title)
    }

    override suspend fun existsWithFingerprint(fingerprint: String): Boolean =
        db.books.values.any { it.fingerprint == fingerprint }
}

class FakeCategoryDao(private val db: FakeDb) : CategoryDao {
    override suspend fun insert(category: CategoryEntity) {
        db.categories[category.id] = category
    }

    override suspend fun insertAll(categories: List<CategoryEntity>) {
        categories.forEach { db.categories[it.id] = it }
    }

    override suspend fun deleteAll() {
        db.categories.clear()
        db.bookCategories.clear()
    }

    override suspend fun update(category: CategoryEntity) {
        require(db.categories.containsKey(category.id)) { "unknown category ${category.id}" }
        db.categories[category.id] = category
    }

    override suspend fun delete(id: String) {
        db.categories.remove(id)
        db.bookCategories.removeAll { it.categoryId == id }
    }

    override suspend fun byId(id: String): CategoryEntity? = db.categories[id]

    override fun observeRoots(): Flow<List<CategoryEntity>> = flowOf(
        db.categories.values.filter { it.parentId == null }
            .sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })),
    )

    override fun observeChildren(parentId: String): Flow<List<CategoryEntity>> = flowOf(
        db.categories.values.filter { it.parentId == parentId }
            .sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })),
    )

    override suspend fun all(): List<CategoryEntity> = db.categories.values.toList()

    override suspend fun childrenOf(parentId: String): List<CategoryEntity> =
        db.categories.values.filter { it.parentId == parentId }

    override suspend fun maxSiblingSortOrder(parentId: String?): Int =
        db.categories.values.filter { it.parentId == parentId }.maxOfOrNull { it.sortOrder } ?: -1

    override suspend fun promoteChildrenOf(id: String) {
        val parent = db.categories[id]?.parentId
        db.categories.values
            .filter { it.parentId == id }
            .forEach { db.categories[it.id] = it.copy(parentId = parent) }
    }

    override suspend fun rename(id: String, name: String) {
        db.categories[id] = db.categories.getValue(id).copy(name = name)
    }

    override suspend fun setSortOrder(id: String, sortOrder: Int) {
        db.categories[id] = db.categories.getValue(id).copy(sortOrder = sortOrder)
    }

    override suspend fun addToCategory(join: BookCategoryEntity) {
        db.bookCategories += join
    }

    override suspend fun addAllToCategories(joins: List<BookCategoryEntity>) {
        db.bookCategories += joins
    }

    override suspend fun deleteAllMemberships() {
        db.bookCategories.clear()
    }

    override suspend fun removeFromCategory(bookId: String, categoryId: String) {
        db.bookCategories.remove(BookCategoryEntity(bookId, categoryId))
    }

    override fun observeCategoriesForBook(bookId: String): Flow<List<CategoryEntity>> = flowOf(
        db.bookCategories.filter { it.bookId == bookId }
            .mapNotNull { db.categories[it.categoryId] }
            .sortedBy { it.name.lowercase() },
    )

    override fun observeBooksInCategory(categoryId: String): Flow<List<BookEntity>> = flowOf(
        db.bookCategories.filter { it.categoryId == categoryId }
            .mapNotNull { db.books[it.bookId] }
            .sortedByDescending { it.addedAt },
    )

    override suspend fun countBooksIn(categoryId: String): Int =
        db.bookCategories.count { it.categoryId == categoryId }

    override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(
        db.categories.values.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })),
    )

    override fun observeBookCounts(): Flow<List<CategoryBookCount>> = flowOf(
        db.bookCategories
            .groupBy { it.categoryId }
            .map { (categoryId, joins) -> CategoryBookCount(categoryId, joins.size) },
    )

    override fun observeCategoryCovers(): Flow<List<CategoryCoverRow>> = flowOf(
        db.bookCategories
            .mapNotNull { join -> db.books[join.bookId]?.let { join to it } }
            .filter { (_, book) -> book.coverPath != null }
            .groupBy { (join, _) -> join.categoryId }
            .flatMap { (_, pairs) ->
                pairs.sortedByDescending { (_, book) -> book.addedAt }.map { (join, book) ->
                    CategoryCoverRow(join.categoryId, join.bookId, book.coverPath!!)
                }
            }
            .sortedBy { it.categoryId },
    )

    override fun observeAllMemberships(): Flow<List<BookCategoryEntity>> =
        flowOf(db.bookCategories.toList())
}

class FakeTagDao(private val db: FakeDb) : TagDao {
    override suspend fun insert(tag: TagEntity): Long {
        // Mirrors the NOCASE unique index: IGNORE on a case-insensitive duplicate returns -1.
        if (db.tags.values.any { it.name.equals(tag.name, ignoreCase = true) }) return -1L
        db.tags[tag.id] = tag
        return 1L
    }

    override suspend fun insertAll(tags: List<TagEntity>) {
        tags.forEach { insert(it) }
    }

    override suspend fun deleteAll() {
        db.tags.clear()
        db.bookTags.clear()
    }

    override suspend fun delete(id: String) {
        db.tags.remove(id)
        db.bookTags.removeAll { it.tagId == id }
    }

    override suspend fun byName(name: String): TagEntity? =
        db.tags.values.firstOrNull { it.name.equals(name, ignoreCase = true) }

    override fun observeAll(): Flow<List<TagEntity>> = flowOf(
        db.tags.values.sortedBy { it.name.lowercase() },
    )

    override suspend fun rename(id: String, name: String) {
        db.tags[id] = db.tags.getValue(id).copy(name = name)
    }

    override suspend fun addToBook(join: BookTagEntity) {
        db.bookTags += join
    }

    override suspend fun addAllToBooks(joins: List<BookTagEntity>) {
        db.bookTags += joins
    }

    override suspend fun deleteAllBookTags() {
        db.bookTags.clear()
    }

    override suspend fun removeFromBook(bookId: String, tagId: String) {
        db.bookTags.remove(BookTagEntity(bookId, tagId))
    }

    override fun observeTagsForBook(bookId: String): Flow<List<TagEntity>> = flowOf(
        db.bookTags.filter { it.bookId == bookId }
            .mapNotNull { db.tags[it.tagId] }
            .sortedBy { it.name.lowercase() },
    )

    override fun observeAllBookTags(): Flow<List<BookTagEntity>> = flowOf(db.bookTags.toList())
}

class FakeBookmarkDao(private val db: FakeDb) : BookmarkDao {
    override suspend fun insert(bookmark: BookmarkEntity) {
        db.bookmarks.value = db.bookmarks.value.filterNot { it.id == bookmark.id } + bookmark
    }

    override suspend fun insertAll(bookmarks: List<BookmarkEntity>) {
        db.bookmarks.value = db.bookmarks.value.filterNot { row -> bookmarks.any { it.id == row.id } } + bookmarks
    }

    override suspend fun all(): List<BookmarkEntity> = db.bookmarks.value

    override suspend fun deleteAll() {
        db.bookmarks.value = emptyList()
    }

    override suspend fun delete(id: String) {
        db.bookmarks.value = db.bookmarks.value.filterNot { it.id == id }
    }

    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> = db.bookmarks.map { all ->
        all.filter { it.bookId == bookId }.sortedWith(compareBy({ it.page }, { it.createdAt }))
    }

    override suspend fun forPage(bookId: String, page: Long): BookmarkEntity? =
        db.bookmarks.value.firstOrNull { it.bookId == bookId && it.page == page }

    override suspend fun setLabel(id: String, label: String?) {
        db.bookmarks.value = db.bookmarks.value.map { if (it.id == id) it.copy(label = label) else it }
    }
}

class FakeHighlightDao(private val db: FakeDb) : HighlightDao {
    override suspend fun insert(highlight: HighlightEntity) {
        db.highlights.value = db.highlights.value.filterNot { it.id == highlight.id } + highlight
    }

    override suspend fun insertAll(highlights: List<HighlightEntity>) {
        db.highlights.value = db.highlights.value.filterNot { row -> highlights.any { it.id == row.id } } + highlights
    }

    override suspend fun all(): List<HighlightEntity> = db.highlights.value

    override suspend fun deleteAll() {
        db.highlights.value = emptyList()
    }

    override suspend fun update(highlight: HighlightEntity) {
        db.highlights.value = db.highlights.value.map { if (it.id == highlight.id) highlight else it }
    }

    override suspend fun delete(id: String) {
        db.highlights.value = db.highlights.value.filterNot { it.id == id }
    }

    override suspend fun setColor(id: String, colorIndex: Int) {
        db.highlights.value = db.highlights.value.map { if (it.id == id) it.copy(colorIndex = colorIndex) else it }
    }

    override suspend fun setNote(id: String, note: String?) {
        db.highlights.value = db.highlights.value.map { if (it.id == id) it.copy(note = note) else it }
    }

    override fun observeForBook(bookId: String): Flow<List<HighlightEntity>> = db.highlights.map { all ->
        all.filter { it.bookId == bookId }.sortedWith(compareBy({ it.page }, { it.createdAt }))
    }
}
