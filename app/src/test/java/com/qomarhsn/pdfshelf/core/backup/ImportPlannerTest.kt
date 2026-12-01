package com.qomarhsn.pdfshelf.core.backup

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPlannerTest {

    private fun document(
        books: List<BackupBook> = listOf(book("b1")),
        categories: List<BackupCategory> = listOf(BackupCategory("c1", "Shelf")),
        bookCategories: List<BackupBookCategory> = listOf(BackupBookCategory("b1", "c1")),
        tags: List<BackupTag> = listOf(BackupTag("t1", "read-again")),
        bookTags: List<BackupBookTag> = listOf(BackupBookTag("b1", "t1")),
        bookmarks: List<BackupBookmark> = listOf(BackupBookmark("m1", "b1", page = 4, label = "Here")),
        highlights: List<BackupHighlight> = listOf(
            BackupHighlight("h1", "b1", page = 4, colorIndex = 1, rectsJson = "[{\"l\":0.1}]", textSnippet = "fox"),
        ),
        settings: BackupSettings? = null,
    ) = BackupDocument(
        schemaVersion = BackupCodec.SCHEMA_VERSION,
        app = BackupCodec.APP_MARKER,
        exportedAt = 1,
        categories = categories,
        books = books,
        bookCategories = bookCategories,
        tags = tags,
        bookTags = bookTags,
        bookmarks = bookmarks,
        highlights = highlights,
        settings = settings,
    )

    private fun book(
        id: String,
        uri: String = "content://docs/$id.pdf",
        name: String = "$id.pdf",
        fingerprint: String = "8:$id",
        size: Long = 8,
        favorite: Boolean = false,
    ) = BackupBook(
        id = id,
        uri = uri,
        displayName = name,
        title = "Title $id",
        pageCount = 10,
        sizeBytes = size,
        fingerprint = fingerprint,
        addedAt = 100,
        lastPage = 2,
        lastOffset = 0.5f,
        isFavorite = favorite,
    )

    private fun localBook(
        id: String,
        uri: String = "content://local/$id.pdf",
        name: String = "$id.pdf",
        fingerprint: String = "8:$id",
        size: Long = 8,
        title: String = "Local $id",
    ) = BookEntity(
        id = id,
        uri = uri,
        treeUri = null,
        displayName = name,
        title = title,
        pageCount = 10,
        sizeBytes = size,
        fingerprint = fingerprint,
        coverPath = "/covers/$id.jpg",
        addedAt = 50,
        lastOpenedAt = null,
        lastPage = 3,
        lastOffset = 0.25f,
        readingMode = "PAGED",
        isFavorite = true,
        isMissing = false,
        isEncrypted = false,
    )

    /** Applies a plan the way the executor would, so a second plan can be checked for idempotence. */
    private fun LocalLibrary.applied(plan: ImportPlan): LocalLibrary {
        val books = if (plan.clearLibrary) emptyMap<String, BookEntity>() else books.associateBy { it.id }
        val categories = if (plan.clearLibrary) emptyMap<String, CategoryEntity>() else categories.associateBy { it.id }
        val tags = if (plan.clearLibrary) emptyMap<String, TagEntity>() else tags.associateBy { it.id }
        val bookmarks = if (plan.clearLibrary) emptyList() else bookmarks
        val highlights = if (plan.clearLibrary) emptyList() else highlights
        return LocalLibrary(
            books = (books + plan.books.associate { it.book.id to it.book }).values.toList(),
            categories = (categories + plan.categories.associateBy { it.id }).values.toList(),
            tags = (tags + plan.tags.associateBy { it.id }).values.toList(),
            bookmarks = bookmarks + plan.books.flatMap { it.bookmarks },
            highlights = highlights + plan.books.flatMap { it.highlights },
        )
    }

    @Test
    fun `replace rewrites everything from the backup`() {
        val local = LocalLibrary(books = listOf(localBook("old")), categories = listOf(CategoryEntity("keep", "Kept", null, 0, null, null, 1)))
        val plan = ImportPlanner().plan(
            document(settings = BackupSettings(themeMode = "DARK")),
            local,
            ImportMode.REPLACE,
        )

        assertTrue(plan.clearLibrary)
        assertEquals(listOf("b1"), plan.books.map { it.book.id })
        assertEquals(listOf("c1"), plan.categories.map { it.id })
        assertEquals(listOf("t1"), plan.tags.map { it.id })
        assertEquals(1, plan.books.single().bookmarks.size)
        assertEquals(1, plan.books.single().highlights.size)
        assertTrue("uri must be probed on this device", plan.books.single().probeUri)
        assertEquals(ThemeMode.DARK, plan.settings?.themeMode)
        assertEquals(1, plan.counts.booksAdded)
        assertEquals(1, plan.counts.highlightsAdded)
    }

    @Test
    fun `merge into an empty library plans everything once`() {
        val plan = ImportPlanner().plan(document(), LocalLibrary(), ImportMode.MERGE)

        assertFalse(plan.clearLibrary)
        assertNull("merge keeps local settings", plan.settings)
        assertEquals(1, plan.categories.size)
        assertEquals(1, plan.tags.size)
        val planned = plan.books.single()
        assertTrue(planned.probeUri)
        assertEquals(setOf("c1"), planned.categoryIds)
        assertEquals(setOf("t1"), planned.tagIds)
        assertEquals(1, planned.bookmarks.size)
        assertEquals(1, planned.highlights.size)
    }

    @Test
    fun `merge matches by fingerprint and keeps the local row`() {
        val local = LocalLibrary(
            books = listOf(localBook("same", fingerprint = "8:b1")),
            categories = emptyList(),
            tags = emptyList(),
        )
        val plan = ImportPlanner().plan(document(), local, ImportMode.MERGE)

        val planned = plan.books.single()
        assertTrue(planned.matched)
        assertFalse(planned.probeUri)
        assertEquals("same", planned.book.id)
        assertEquals("content://local/same.pdf", planned.book.uri)
        assertEquals("Local same", planned.book.title)
        assertEquals(0, plan.counts.booksAdded)
        assertEquals(1, plan.counts.booksMatched)
        // The shelf and tag from the backup are new, the notes are attached to the local book.
        assertEquals(1, plan.categories.size)
        assertEquals("same", planned.bookmarks.single().bookId)
        assertEquals("same", planned.highlights.single().bookId)
    }

    @Test
    fun `merge matches by file name and size when the fingerprint changed`() {
        val local = LocalLibrary(books = listOf(localBook("renamed", fingerprint = "9:changed")))
        val plan = ImportPlanner().plan(
            document(books = listOf(book("b1", name = "renamed.pdf", fingerprint = ""))),
            local,
            ImportMode.MERGE,
        )
        assertEquals("renamed", plan.books.single().book.id)
        assertEquals(1, plan.counts.booksMatched)
    }

    @Test
    fun `importing the same backup twice adds nothing the second time`() {
        val planner = ImportPlanner()
        val first = planner.plan(document(), LocalLibrary(), ImportMode.MERGE)
        val afterFirst = LocalLibrary().applied(first)
        val second = planner.plan(document(), afterFirst, ImportMode.MERGE)

        assertEquals(0, second.counts.booksAdded)
        assertEquals(0, second.counts.categoriesAdded)
        assertEquals(0, second.counts.tagsAdded)
        assertEquals(0, second.counts.bookmarksAdded)
        assertEquals(0, second.counts.highlightsAdded)
        assertEquals(1, second.counts.booksMatched)
        // Joins are still planned, because they are idempotent primary-key rows.
        assertEquals(first.books.single().book.id, second.books.single().book.id)
        assertEquals(1, second.books.single().categoryIds.size)
    }

    @Test
    fun `a shelf with the same name and parent is reused instead of duplicated`() {
        val local = LocalLibrary(categories = listOf(CategoryEntity("local-shelf", "Shelf", null, 0, null, null, 1)))
        val plan = ImportPlanner().plan(document(), local, ImportMode.MERGE)

        assertEquals(0, plan.categories.size)
        assertEquals(setOf("local-shelf"), plan.books.single().categoryIds)
    }

    @Test
    fun `a tag with the same name in another case is reused`() {
        val local = LocalLibrary(tags = listOf(TagEntity("local-tag", "READ-again")))
        val plan = ImportPlanner().plan(document(), local, ImportMode.MERGE)

        assertEquals(0, plan.tags.size)
        assertEquals(setOf("local-tag"), plan.books.single().tagIds)
    }

    @Test
    fun `a matching id is the same row even when the metadata differs`() {
        val local = LocalLibrary(
            books = listOf(localBook("b1", fingerprint = "9:other", name = "other.pdf", size = 99)),
            categories = listOf(CategoryEntity("c1", "Different shelf", null, 0, null, null, 1)),
            tags = listOf(TagEntity("t1", "unrelated")),
        )
        val plan = ImportPlanner().plan(document(), local, ImportMode.MERGE)

        assertEquals(1, plan.counts.booksMatched)
        assertEquals("b1", plan.books.single().book.id)
        assertEquals("other.pdf", plan.books.single().book.displayName)
        assertEquals(0, plan.categories.size)
        assertEquals(0, plan.tags.size)
        assertEquals(setOf("c1"), plan.books.single().categoryIds)
        assertEquals(setOf("t1"), plan.books.single().tagIds)
    }

    @Test
    fun `a blank uri becomes a missing placeholder that needs no probe`() {
        val plan = ImportPlanner().plan(
            document(books = listOf(book("b1", uri = ""))),
            LocalLibrary(),
            ImportMode.MERGE,
        )
        val planned = plan.books.single()
        assertTrue(planned.book.isMissing)
        assertFalse(planned.probeUri)
    }

    @Test
    fun `backup metadata never overwrites a local rename or position on merge`() {
        val local = LocalLibrary(books = listOf(localBook("same", fingerprint = "8:b1")))
        val plan = ImportPlanner().plan(document(), local, ImportMode.MERGE)
        val row = plan.books.single().book

        assertEquals("Local same", row.title)
        assertEquals(3, row.lastPage)
        assertEquals(0.25f, row.lastOffset, 0.0001f)
        assertEquals("PAGED", row.readingMode)
        assertEquals("/covers/same.jpg", row.coverPath)
    }

    @Test
    fun `replace drops local cover paths because they belong to this device`() {
        val plan = ImportPlanner().plan(document(), LocalLibrary(books = listOf(localBook("b1"))), ImportMode.REPLACE)
        assertNull(plan.books.single().book.coverPath)
        assertNotEquals("old", plan.books.single().book.uri)
    }

    @Test
    fun `notes with the same page and text are not duplicated on merge`() {
        val local = LocalLibrary(
            books = listOf(localBook("same", fingerprint = "8:b1")),
            bookmarks = listOf(BookmarkEntity("local-mark", "same", 4, "Here", 1)),
            highlights = listOf(HighlightEntity("local-mark", "same", 4, 1, "[{\"l\":0.1}]", "fox", null, 1)),
        )
        val plan = ImportPlanner().plan(document(), local, ImportMode.MERGE)

        assertEquals(0, plan.counts.bookmarksAdded)
        assertEquals(0, plan.counts.highlightsAdded)
    }
}
