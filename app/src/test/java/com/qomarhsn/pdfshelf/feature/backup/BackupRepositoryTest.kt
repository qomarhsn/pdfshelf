package com.qomarhsn.pdfshelf.feature.backup

import android.graphics.Bitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.qomarhsn.pdfshelf.core.backup.BackupCodec
import com.qomarhsn.pdfshelf.core.backup.BackupRead
import com.qomarhsn.pdfshelf.core.backup.ImportMode
import com.qomarhsn.pdfshelf.core.database.BookCategoryEntity
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookTagEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeBookmarkDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeHighlightDao
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.core.datastore.LibrarySort
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode
import com.qomarhsn.pdfshelf.core.datastore.UserSettings
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import com.qomarhsn.pdfshelf.feature.library.TestBitmaps
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class BackupSaf(
    val readable: MutableSet<String> = mutableSetOf(),
) : SafGateway {
    override fun persistPermission(uri: String) = Unit
    override suspend fun fileMeta(uri: String): SafFileMeta? = SafFileMeta(uri.substringAfterLast('/'), 8)
    override suspend fun isReadable(uri: String): Boolean = uri in readable
    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = null
}

private class BackupInspector : PdfInspector {
    val rendered = mutableListOf<String>()

    override suspend fun inspect(uri: String): PdfInspection = PdfInspection.Ok(1, null)

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap? {
        rendered += uri
        return TestBitmaps.anyCover
    }
}

private class BackupCovers : CoverStore {
    override fun save(bookId: String, cover: Bitmap): String? = "/covers/$bookId.jpg"
    override fun load(path: String): Bitmap? = null
    override fun delete(bookId: String) = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class BackupRepositoryTest {

    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private val db = FakeDb()
    private val bookDao = FakeBookDao(db)
    private val categoryDao = FakeCategoryDao(db)
    private val tagDao = FakeTagDao(db)
    private val bookmarkDao = FakeBookmarkDao(db)
    private val highlightDao = FakeHighlightDao(db)
    private val saf = BackupSaf()
    private val inspector = BackupInspector()
    private val covers = BackupCovers()

    private var transactions = 0

    private suspend fun settings(): SettingsRepository {
        val dir = tmp.newFolder()
        return SettingsRepository(
            PreferenceDataStoreFactory.create(produceFile = { File(dir, "test.preferences_pb") }),
        )
    }

    private suspend fun repository(settings: SettingsRepository) = BackupRepository(
        books = bookDao,
        categories = categoryDao,
        tags = tagDao,
        bookmarks = bookmarkDao,
        highlights = highlightDao,
        settings = settings,
        saf = saf,
        inspector = inspector,
        covers = covers,
        inTransaction = { block ->
            transactions++
            block()
        },
        now = { 42_000L },
    )

    private fun populate() {
        db.categories["c-root"] = CategoryEntity("c-root", "Papers", null, 0, null, null, 10)
        db.categories["c-child"] = CategoryEntity("c-child", "2024", "c-root", 1, 0xFF00FF00.toInt(), "folder", 11)
        db.books["b1"] = BookEntity(
            id = "b1",
            uri = "content://docs/b1.pdf",
            treeUri = null,
            displayName = "b1.pdf",
            title = "B1",
            pageCount = 20,
            sizeBytes = 8,
            fingerprint = "8:b1",
            coverPath = "/covers/b1.jpg",
            addedAt = 100,
            lastOpenedAt = 200,
            lastPage = 4,
            lastOffset = 0.5f,
            readingMode = "PAGED",
            isFavorite = true,
            isMissing = false,
            isEncrypted = false,
        )
        db.bookCategories += BookCategoryEntity("b1", "c-child")
        db.tags["t1"] = TagEntity("t1", "read-again")
        db.bookTags += BookTagEntity("b1", "t1")
        db.bookmarks.value = listOf(BookmarkEntity("m1", "b1", 4, "Here", 300))
        db.highlights.value = listOf(
            HighlightEntity("h1", "b1", 4, 2, """[{"l":0.1,"t":0.1,"r":0.2,"b":0.2}]""", "the fox", "note", 400),
        )
    }

    @Test
    fun `export then restore replaces everything and keeps notes and positions`() = runTest {
        populate()
        val settings = settings()
        settings.save(
            UserSettings(
                themeMode = ThemeMode.DARK,
                amoled = true,
                defaultReadingMode = ReadingMode.PAGED,
                libraryViewMode = LibraryViewMode.LIST,
                librarySort = LibrarySort.TITLE_ASC,
                keepScreenOn = true,
            ),
        )
        val repository = repository(settings)
        val document = repository.export()
        val json = BackupCodec.encode(document)

        // Wipe the library the way "app data cleared" would (rows only; files stay).
        db.books.clear()
        db.categories.clear()
        db.tags.clear()
        db.bookCategories.clear()
        db.bookTags.clear()
        db.bookmarks.value = emptyList()
        db.highlights.value = emptyList()
        settings.save(UserSettings())
        saf.readable += "content://docs/b1.pdf"

        val restored = BackupCodec.decode(json) as BackupRead.Ok
        val summary = repository.restore(restored.document, ImportMode.REPLACE)

        assertEquals(1, summary.counts.booksAdded)
        assertEquals(2, summary.counts.categoriesAdded)
        assertEquals(1, summary.counts.bookmarksAdded)
        assertEquals(1, summary.counts.highlightsAdded)
        assertEquals(0, summary.missingBooks)
        assertEquals(1, summary.coversRestored)
        assertEquals(1, transactions)

        val book = db.books.getValue("b1")
        assertEquals("B1", book.title)
        assertEquals(4, book.lastPage)
        assertEquals(0.5f, book.lastOffset, 0.0001f)
        assertEquals("PAGED", book.readingMode)
        assertTrue(book.isFavorite)
        assertFalse(book.isMissing)
        assertEquals("/covers/b1.jpg", book.coverPath)
        assertEquals(setOf(BookCategoryEntity("b1", "c-child")), db.bookCategories)
        assertEquals(setOf(BookTagEntity("b1", "t1")), db.bookTags)
        assertEquals("Here", db.bookmarks.value.single().label)
        assertEquals("note", db.highlights.value.single().note)
        assertEquals("2024", db.categories.getValue("c-child").name)
        assertEquals("c-root", db.categories.getValue("c-child").parentId)
        // Settings travel with the backup.
        val saved = settings.settings.first()
        assertEquals(ThemeMode.DARK, saved.themeMode)
        assertTrue(saved.amoled)
        assertEquals(ReadingMode.PAGED, saved.defaultReadingMode)
        assertTrue(saved.keepScreenOn)
    }

    @Test
    fun `a backup book whose file cannot be read becomes a relinkable placeholder`() = runTest {
        populate()
        val settings = settings()
        val repository = repository(settings)
        val document = repository.export()

        db.books.clear()
        db.bookCategories.clear()
        db.bookTags.clear()
        db.bookmarks.value = emptyList()
        db.highlights.value = emptyList()
        db.categories.clear()
        db.tags.clear()
        saf.readable.clear()

        val summary = repository.restore(document, ImportMode.REPLACE)

        assertEquals(1, summary.missingBooks)
        val book = db.books.getValue("b1")
        assertTrue(book.isMissing)
        assertEquals("content://docs/b1.pdf", book.uri)
        // Metadata and notes survive so the book can be relinked and read again.
        assertEquals(4, book.lastPage)
        assertEquals(1, db.highlights.value.size)
        assertEquals(0, inspector.rendered.size)
    }

    @Test
    fun `merge keeps the local library and adds only what is missing`() = runTest {
        populate()
        val settings = settings()
        val repository = repository(settings)
        val document = repository.export()

        // Local: same book, renamed, with a newer position, plus a local-only shelf.
        db.books["b1"] = db.books.getValue("b1").copy(title = "Renamed", lastPage = 9, coverPath = null)
        db.categories["c-local"] = CategoryEntity("c-local", "Local", null, 5, null, null, 1)
        db.bookmarks.value = emptyList()
        db.highlights.value = emptyList()
        saf.readable += "content://docs/b1.pdf"

        val summary = repository.restore(document, ImportMode.MERGE)

        assertEquals(0, summary.counts.booksAdded)
        assertEquals(1, summary.counts.booksMatched)
        assertEquals("Renamed", db.books.getValue("b1").title)
        assertEquals(9, db.books.getValue("b1").lastPage)
        assertNotNull(db.categories["c-local"])
        // The backup's notes are back, attached to the local row.
        assertEquals("b1", db.bookmarks.value.single().bookId)
        assertEquals("b1", db.highlights.value.single().bookId)
        // The merge-only path never cleared the local tree.
        assertEquals("c-root", db.categories.getValue("c-child").parentId)
    }

    @Test
    fun `restoring the same backup twice changes nothing the second time`() = runTest {
        populate()
        val settings = settings()
        val repository = repository(settings)
        val document = repository.export()
        saf.readable += "content://docs/b1.pdf"

        repository.restore(document, ImportMode.MERGE)
        val before = db.books.size to db.bookmarks.value.size
        val second = repository.restore(document, ImportMode.MERGE)

        assertEquals(before, db.books.size to db.bookmarks.value.size)
        assertEquals(0, second.counts.booksAdded)
        assertEquals(0, second.counts.bookmarksAdded)
    }

    @Test
    fun `an empty library exports a document with no rows`() = runTest {
        val repository = repository(settings())
        val document = repository.export()

        assertTrue(document.books.isEmpty())
        assertTrue(document.categories.isEmpty())
        assertTrue(document.highlights.isEmpty())
        assertEquals(42_000L, document.exportedAt)
    }

    @Test
    fun `replace drops rows the backup does not know about`() = runTest {
        populate()
        val settings = settings()
        val repository = repository(settings)
        val document = repository.export()
        db.books["b-local"] = db.books.getValue("b1").copy(id = "b-local", uri = "content://docs/local.pdf")

        repository.restore(document, ImportMode.REPLACE)

        assertNull(db.books["b-local"])
        assertNotNull(db.books["b1"])
    }

    @Test
    fun `a missing imported file is reported and keeps its notes for relinking`() = runTest {
        saf.readable.clear()
        val settings = settings()
        val repository = repository(settings)
        val document = BackupCodec.decode(
            """{"schemaVersion":1,"app":"pdfshelf","books":[{"id":"b9","uri":"content://gone.pdf",
               "displayName":"gone.pdf","title":"Gone"}],"highlights":[{"id":"h9","bookId":"b9","page":1,
               "colorIndex":0,"rectsJson":"[]","textSnippet":"x"}]}""",
        ) as BackupRead.Ok

        val summary = repository.restore(document.document, ImportMode.MERGE)

        assertEquals(1, summary.missingBooks)
        assertTrue(db.books.getValue("b9").isMissing)
        assertEquals(1, db.highlights.value.size)
        assertEquals(0, summary.coversRestored)
    }
}
