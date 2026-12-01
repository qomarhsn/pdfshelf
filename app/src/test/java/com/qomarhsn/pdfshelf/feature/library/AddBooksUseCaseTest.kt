package com.qomarhsn.pdfshelf.feature.library

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.database.BookCategoryEntity
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTitlesTest {

    @Test
    fun `metadata title wins`() {
        assertEquals("Embedded Title", BookTitles.derive("Embedded Title", "file.pdf"))
    }

    @Test
    fun `blank metadata title falls back to the file name without extension`() {
        assertEquals("Annual Report", BookTitles.derive("   ", "Annual Report.pdf"))
        assertEquals("Annual Report", BookTitles.derive(null, "Annual Report.PDF"))
    }

    @Test
    fun `only the last extension is stripped`() {
        assertEquals("Report.final", BookTitles.derive(null, "Report.final.pdf"))
    }

    @Test
    fun `file name without extension is used as is`() {
        assertEquals("PlainName", BookTitles.derive(null, "PlainName"))
    }

    @Test
    fun `a dot only name does not collapse to empty`() {
        assertEquals(".pdf", BookTitles.derive(null, ".pdf"))
    }
}

/** Fake SAF world: uri string -> what the provider answers. */
private class FakeSaf(
    val meta: MutableMap<String, SafFileMeta?> = mutableMapOf(),
    val readable: MutableMap<String, Boolean> = mutableMapOf(),
) : SafGateway {
    val persisted = mutableListOf<String>()

    override fun persistPermission(uri: String) {
        persisted += uri
    }

    override suspend fun fileMeta(uri: String): SafFileMeta? = meta[uri]

    override suspend fun isReadable(uri: String): Boolean = readable[uri] ?: false

    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? =
        if (readable[uri] == true) ByteArray(16) { it.toByte() } else null
}

private class FakePdf(
    val inspections: MutableMap<String, PdfInspection> = mutableMapOf(),
    val covers: MutableMap<String, Bitmap?> = mutableMapOf(),
    /** URIs whose inspection throws the mapped error (M8: an engine failure must not abort a batch). */
    val throwing: MutableMap<String, Throwable> = mutableMapOf(),
) : PdfInspector {
    override suspend fun inspect(uri: String): PdfInspection {
        throwing[uri]?.let { throw it }
        return inspections[uri] ?: PdfInspection.Unreadable
    }

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap? = covers[uri]
}

private class FakeFingerprinter(
    private val values: MutableMap<String, String?>,
) : Fingerprinter {
    override suspend fun fingerprint(uri: String): String? = values[uri]
}

private class FakeCoverStore : CoverStore {
    val saved = mutableMapOf<String, String>()
    val deleted = mutableListOf<String>()

    override fun save(bookId: String, cover: Bitmap): String? {
        saved[bookId] = "/covers/$bookId.jpg"
        return saved[bookId]
    }

    override fun load(path: String): Bitmap? = null

    override fun delete(bookId: String) {
        deleted += bookId
    }
}

class AddBooksUseCaseTest {

    private val db = FakeDb()
    private val saf = FakeSaf()
    private val pdf = FakePdf()
    private val fingerprints = mutableMapOf<String, String?>()
    private val covers = FakeCoverStore()
    private var nextId = 0

    private val repository = LibraryRepository(
        FakeBookDao(db),
        FakeCategoryDao(db),
        FakeTagDao(db),
        covers,
    )

    private fun useCase() = AddBooksUseCase(
        saf = saf,
        pdf = pdf,
        fingerprinter = FakeFingerprinter(fingerprints),
        library = repository,
        covers = covers,
        newId = { "new-${nextId++}" },
        now = { 5_000L },
    )

    private fun uri(id: String) = "content://docs/$id.pdf"

    private fun primeOk(
        id: String,
        displayName: String = "$id.pdf",
        sizeBytes: Long = 1234L,
        inspection: PdfInspection = PdfInspection.Ok(pageCount = 7, metaTitle = null),
        cover: Bitmap? = null,
    ) {
        val key = uri(id)
        saf.meta[key] = SafFileMeta(displayName, sizeBytes)
        saf.readable[key] = true
        fingerprints[key] = "$sizeBytes:hash-$id"
        pdf.inspections[key] = inspection
        pdf.covers[key] = cover
    }

    @Test
    fun `fresh add stores the linked book with metadata`() = runTest {
        primeOk("a", displayName = "Thesis.pdf", inspection = PdfInspection.Ok(7, "My Thesis"))
        val case = useCase()

        val results = case.add(listOf(uri("a")))

        results.first().let {
            assertTrue(it is AddResult.Added)
            it as AddResult.Added
            val book = it.book
            assertEquals("My Thesis", book.title)
            assertEquals("Thesis.pdf", book.displayName)
            assertEquals(7, book.pageCount)
            assertEquals(1234L, book.sizeBytes)
            assertEquals("1234:hash-a", book.fingerprint)
            assertEquals("content://docs/a.pdf", book.uri)
            assertNull(book.treeUri)
            assertFalse(book.isEncrypted)
            assertFalse(book.isMissing)
            assertEquals(5_000L, book.addedAt)
            assertNull(book.lastOpenedAt)
            assertEquals(0, book.lastPage)
            // Grant taken so the link survives reboots.
            assertTrue(saf.persisted.contains(book.uri))
        }
    }

    @Test
    fun `title falls back to the display name when metadata is missing`() = runTest {
        primeOk("b", displayName = "Notes.pdf")
        val results = useCase().add(listOf(uri("b")))

        assertEquals("Notes", (results.first() as AddResult.Added).book.title)
    }

    @Test
    fun `cover is cached through the cover store`() = runTest {
        primeOk("c", cover = TestBitmaps.anyCover)
        val results = useCase().add(listOf(uri("c")))
        val book = (results.first() as AddResult.Added).book

        assertEquals("/covers/${book.id}.jpg", book.coverPath)
        assertEquals(book.id, covers.saved.keys.single())
    }

    @Test
    fun `missing cover render is tolerated`() = runTest {
        primeOk("d")
        val results = useCase().add(listOf(uri("d")))

        val book = (results.first() as AddResult.Added).book
        assertNull(book.coverPath)
        assertTrue(covers.saved.isEmpty())
    }

    @Test
    fun `adding from inside a category assigns the membership`() = runTest {
        db.categories["cat1"] = db.newCategory("cat1")
        primeOk("e")
        val results = useCase().add(listOf(uri("e")), categoryId = "cat1")

        val book = (results.first() as AddResult.Added).book
        assertTrue(db.bookCategories.contains(BookCategoryEntity(book.id, "cat1")))
    }

    @Test
    fun `same uri is a duplicate and nothing is stored`() = runTest {
        primeOk("a")
        useCase().add(listOf(uri("a")))

        val second = useCase().add(listOf(uri("a")))

        val result = second.single()
        assertTrue(result is AddResult.Duplicate)
        result as AddResult.Duplicate
        assertEquals(DuplicateMatch.URI, result.match)
        assertEquals(1, db.books.size)
    }

    @Test
    fun `same fingerprint with a different uri is a duplicate`() = runTest {
        primeOk("a")
        useCase().add(listOf(uri("a")))
        // Same bytes (fingerprint), new provider row (different URI and name).
        primeOk("copy", displayName = "copy.pdf")
        fingerprints[uri("copy")] = "1234:hash-a"

        val result = useCase().add(listOf(uri("copy"))).single()

        assertTrue(result is AddResult.Duplicate)
        result as AddResult.Duplicate
        assertEquals(DuplicateMatch.FINGERPRINT, result.match)
        assertEquals(uri("a"), result.existing.uri) // points at the already-stored original
        assertEquals(1, db.books.size)
    }

    @Test
    fun `force adds a duplicate anyway`() = runTest {
        primeOk("a")
        useCase().add(listOf(uri("a")))
        primeOk("copy")
        fingerprints[uri("copy")] = "1234:hash-a"

        val results = useCase().add(listOf(uri("copy")), force = true)

        assertTrue(results.single() is AddResult.Added)
        assertEquals(2, db.books.size)
    }

    @Test
    fun `duplicate check is skipped when forcing`() = runTest {
        primeOk("a")
        val first = useCase().add(listOf(uri("a"))).single() as AddResult.Added

        val second = useCase().add(listOf(uri("a")), force = true).single()

        assertTrue(second is AddResult.Added)
        assertTrue((second as AddResult.Added).book.id != first.book.id)
        assertEquals(2, db.books.size)
    }

    @Test
    fun `unreadable file fails with UNREADABLE_FILE`() = runTest {
        val key = uri("gone")
        saf.meta[key] = null

        val result = useCase().add(listOf(key)).single()

        assertEquals(AddResult.Failed(key, AddFailure.UNREADABLE_FILE), result)
        assertTrue(db.books.isEmpty())
    }

    @Test
    fun `missing fingerprint fails as unreadable`() = runTest {
        val key = uri("nosize")
        saf.meta[key] = SafFileMeta("nosize.pdf", null)
        saf.readable[key] = true
        fingerprints[key] = null

        val result = useCase().add(listOf(key)).single()

        assertEquals(AddResult.Failed(key, AddFailure.UNREADABLE_FILE), result)
    }

    @Test
    fun `unparseable file fails with NOT_A_PDF`() = runTest {
        val key = uri("junk")
        saf.meta[key] = SafFileMeta("junk.pdf", 10L)
        saf.readable[key] = true
        fingerprints[key] = "10:hash-junk"
        pdf.inspections[key] = PdfInspection.Unreadable

        val result = useCase().add(listOf(key)).single()

        assertEquals(AddResult.Failed(key, AddFailure.NOT_A_PDF), result)
    }

    @Test
    fun `password protected pdf is imported flagged and without a cover`() = runTest {
        val key = uri("locked")
        saf.meta[key] = SafFileMeta("locked.pdf", 99L)
        saf.readable[key] = true
        fingerprints[key] = "99:hash-locked"
        pdf.inspections[key] = PdfInspection.PasswordProtected
        pdf.covers[key] = TestBitmaps.anyCover

        val result = useCase().add(listOf(key)).single()

        assertTrue(result is AddResult.Added)
        val book = (result as AddResult.Added).book
        assertTrue(book.isEncrypted)
        assertEquals(0, book.pageCount)
        assertNull(book.coverPath)
        assertEquals("locked", book.title)
        assertTrue(covers.saved.isEmpty())
    }

    @Test
    fun `a failed file does not stop the rest of the batch`() = runTest {
        primeOk("ok1")
        val bad = uri("bad")
        saf.meta[bad] = null
        primeOk("ok2")

        val results = useCase().add(listOf(uri("ok1"), bad, uri("ok2")))

        assertEquals(3, results.size)
        assertTrue(results[0] is AddResult.Added)
        assertTrue(results[1] is AddResult.Failed)
        assertTrue(results[2] is AddResult.Added)
        assertEquals(2, db.books.size)
    }

    /** M8: an exception out of the engine for one file is that file's failure, not the batch's. */
    @Test
    fun `an engine exception for one file fails that file only`() = runTest {
        primeOk("ok1")
        primeOk("exploding", inspection = PdfInspection.Ok(3, null))
        pdf.throwing[uri("exploding")] = IllegalStateException("engine exploded on a malformed file")
        primeOk("ooming", inspection = PdfInspection.Ok(3, null))
        pdf.throwing[uri("ooming")] = OutOfMemoryError("heap exhausted")
        primeOk("ok2")

        val results = useCase().add(listOf(uri("ok1"), uri("exploding"), uri("ooming"), uri("ok2")))

        assertEquals(4, results.size)
        assertTrue(results[0] is AddResult.Added)
        assertEquals(AddResult.Failed(uri("exploding"), AddFailure.NOT_A_PDF), results[1])
        assertEquals(AddResult.Failed(uri("ooming"), AddFailure.NOT_A_PDF), results[2])
        assertTrue(results[3] is AddResult.Added)
        assertEquals(2, db.books.size)
    }

    @Test
    fun `cancellation still stops a batch`() = runTest {
        primeOk("ok1")
        primeOk("cancelled")
        pdf.throwing[uri("cancelled")] = CancellationException("user left")
        primeOk("ok2")

        val results: List<AddResult>? = try {
            useCase().add(listOf(uri("ok1"), uri("cancelled"), uri("ok2")))
            emptyList()
        } catch (expected: CancellationException) {
            null
        }
        assertNull(results)
        assertEquals(1, db.books.size)
    }

    @Test
    fun `display name falls back to the uri segment`() = runTest {
        val key = uri("noname")
        saf.meta[key] = SafFileMeta(null, 5L)
        saf.readable[key] = true
        fingerprints[key] = "5:hash-x"
        pdf.inspections[key] = PdfInspection.Ok(1, null)

        val book = (useCase().add(listOf(key)).single() as AddResult.Added).book

        assertEquals("noname.pdf", book.displayName)
    }
}
