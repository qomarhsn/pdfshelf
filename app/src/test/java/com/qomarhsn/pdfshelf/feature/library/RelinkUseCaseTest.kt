package com.qomarhsn.pdfshelf.feature.library

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class RelinkSaf : SafGateway {
    val persisted = mutableListOf<String>()

    override fun persistPermission(uri: String) {
        persisted += uri
    }

    override suspend fun fileMeta(uri: String): SafFileMeta? = SafFileMeta(uri.substringAfterLast('/'), 8)

    override suspend fun isReadable(uri: String): Boolean = true

    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = ByteArray(8)
}

private class RelinkFingerprinter(private val values: Map<String, String?>) : Fingerprinter {
    override suspend fun fingerprint(uri: String): String? = values[uri]
}

private class RelinkPdf : PdfInspector {
    val rendered = mutableListOf<String>()

    override suspend fun inspect(uri: String): PdfInspection = PdfInspection.Ok(3, null)

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap {
        rendered += uri
        return TestBitmaps.anyCover
    }
}

private class RelinkCovers : CoverStore {
    val saved = mutableMapOf<String, String>()

    override fun save(bookId: String, cover: Bitmap): String? {
        saved[bookId] = "covers/$bookId.jpg"
        return saved[bookId]
    }

    override fun load(path: String): Bitmap? = null
    override fun delete(bookId: String) = Unit
}

class RelinkUseCaseTest {

    private val db = FakeDb()
    private val saf = RelinkSaf()
    private val covers = RelinkCovers()
    private val fingerprints = mutableMapOf<String, String?>()
    private lateinit var pdf: RelinkPdf

    private val library = LibraryRepository(
        FakeBookDao(db),
        FakeCategoryDao(db),
        FakeTagDao(db),
        covers,
    )

    private fun useCase() = RelinkUseCase(
        saf = saf,
        fingerprinter = RelinkFingerprinter(fingerprints),
        pdf = RelinkPdf().also { pdf = it },
        library = library,
        covers = covers,
    )

    private fun missingBook(id: String = "b1", fingerprint: String = "8:abc") {
        db.books[id] = db.newBook(id, uri = "content://old/$id.pdf", fingerprint = fingerprint, isMissing = true)
    }

    @Test
    fun `a matching file reattaches the book and keeps its identity`() = runTest {
        missingBook()
        fingerprints["content://new/b1.pdf"] = "8:abc"

        val result = useCase().relink("b1", "content://new/b1.pdf")

        assertEquals(RelinkResult.Relinked, result)
        val book = db.books.getValue("b1")
        assertEquals("content://new/b1.pdf", book.uri)
        assertNull(book.treeUri)
        assertFalse(book.isMissing)
        assertEquals(listOf("content://new/b1.pdf"), saf.persisted)
    }

    @Test
    fun `the grant is persisted before the book is touched`() = runTest {
        missingBook()
        fingerprints["content://new/b1.pdf"] = "8:abc"

        useCase().relink("b1", "content://new/b1.pdf")

        assertEquals("content://new/b1.pdf", saf.persisted.single())
    }

    @Test
    fun `a different file is refused and the row is unchanged`() = runTest {
        missingBook()
        fingerprints["content://new/other.pdf"] = "8:different"

        val result = useCase().relink("b1", "content://new/other.pdf")

        assertEquals(RelinkResult.Rejected(RelinkFailure.DIFFERENT_FILE), result)
        assertEquals("content://old/b1.pdf", db.books.getValue("b1").uri)
        assertTrue(db.books.getValue("b1").isMissing)
    }

    @Test
    fun `an unreadable file is refused`() = runTest {
        missingBook()
        fingerprints["content://new/gone.pdf"] = null

        val result = useCase().relink("b1", "content://new/gone.pdf")

        assertEquals(RelinkResult.Rejected(RelinkFailure.UNREADABLE_FILE), result)
        assertTrue(db.books.getValue("b1").isMissing)
    }

    @Test
    fun `a book without a stored fingerprint accepts any readable file`() = runTest {
        missingBook(fingerprint = "")
        fingerprints["content://new/any.pdf"] = "8:whatever"

        val result = useCase().relink("b1", "content://new/any.pdf")

        assertEquals(RelinkResult.Relinked, result)
        assertFalse(db.books.getValue("b1").isMissing)
    }

    @Test
    fun `a file already linked to another book is refused`() = runTest {
        missingBook()
        db.books["b2"] = db.newBook("b2", uri = "content://new/b1.pdf", fingerprint = "8:abc")
        fingerprints["content://new/b1.pdf"] = "8:abc"

        val result = useCase().relink("b1", "content://new/b1.pdf")

        assertEquals(RelinkResult.Rejected(RelinkFailure.ALREADY_IN_LIBRARY), result)
        assertTrue(db.books.getValue("b1").isMissing)
    }

    @Test
    fun `a removed book is reported, not recreated`() = runTest {
        val result = useCase().relink("gone", "content://new/gone.pdf")

        assertEquals(RelinkResult.Rejected(RelinkFailure.BOOK_MISSING), result)
        assertTrue(db.books.isEmpty())
    }

    @Test
    fun `a cover is only drawn when the book has none`() = runTest {
        missingBook()
        fingerprints["content://new/b1.pdf"] = "8:abc"

        useCase().relink("b1", "content://new/b1.pdf")

        assertEquals("covers/b1.jpg", db.books.getValue("b1").coverPath)
        assertEquals(listOf("content://new/b1.pdf"), pdf.rendered)
    }

    @Test
    fun `an existing cover is left alone`() = runTest {
        val book = db.newBook("b1", uri = "content://old/b1.pdf", fingerprint = "8:abc", isMissing = true)
        db.books["b1"] = book.copy(coverPath = "covers/kept.jpg")
        fingerprints["content://new/b1.pdf"] = "8:abc"

        useCase().relink("b1", "content://new/b1.pdf")

        assertEquals("covers/kept.jpg", db.books.getValue("b1").coverPath)
        assertTrue(covers.saved.isEmpty())
    }

    @Test
    fun `needsRelink covers missing books and books without a fingerprint`() {
        val case = useCase()

        assertTrue(case.needsRelink(db.newBook("a", isMissing = true)))
        assertTrue(case.needsRelink(db.newBook("b", fingerprint = "")))
        assertFalse(case.needsRelink(db.newBook("c", isMissing = false, fingerprint = "8:abc")))
    }
}
