package com.qomarhsn.pdfshelf.feature.library

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.saf.DocumentTree
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import com.qomarhsn.pdfshelf.core.saf.TreePdf
import com.qomarhsn.pdfshelf.feature.category.CategoryRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderShelfPlannerTest {

    private fun category(id: String, name: String, parentId: String? = null) =
        CategoryEntity(id, name, parentId, 0, null, null, 1)

    @Test
    fun `the picked folder becomes a shelf and sub-folders nest under it`() {
        val plan = planFolderShelves(
            rootName = "Books",
            folderPaths = listOf(listOf("2024"), listOf("2024", "January")),
            existing = emptyList(),
        )

        assertEquals(listOf("Books"), plan.shelves[0].path)
        assertEquals(listOf("Books", "2024"), plan.shelves[1].path)
        assertEquals(listOf("Books", "2024", "January"), plan.shelves[2].path)
        assertNull(plan.shelves[0].parentPath)
        assertEquals(listOf("Books", "2024"), plan.shelves[2].parentPath)
        assertTrue(plan.shelves.all { it.existingId == null })
    }

    @Test
    fun `an existing shelf with the same name and parent is reused`() {
        val plan = planFolderShelves(
            rootName = "Books",
            folderPaths = listOf(listOf("2024")),
            existing = listOf(
                category("root-id", "books"),
                category("child-id", "2024", parentId = "root-id"),
            ),
        )

        assertEquals("root-id", plan.shelves[0].existingId)
        assertEquals("child-id", plan.shelves[1].existingId)
    }

    @Test
    fun `a same-named shelf under another parent is not reused`() {
        val plan = planFolderShelves(
            rootName = "Books",
            folderPaths = listOf(listOf("2024")),
            existing = listOf(category("other", "2024", parentId = "elsewhere")),
        )

        assertNull(plan.shelves[1].existingId)
    }

    @Test
    fun `every folder appears once however many files it holds`() {
        val plan = planFolderShelves(
            rootName = "Books",
            folderPaths = listOf(listOf("A"), listOf("A"), listOf("B")),
            existing = emptyList(),
        )

        assertEquals(listOf("Books", "Books/A", "Books/B"), plan.shelves.map { it.path.joinToString("/") })
    }
}

private class FakeTree(
    var root: String? = "Books",
    var granted: Boolean = true,
    var pdfs: List<TreePdf> = emptyList(),
) : DocumentTree {
    val persisted = mutableListOf<String>()

    override fun persistTreePermission(treeUri: String): Boolean {
        persisted += treeUri
        return granted
    }

    override suspend fun rootName(treeUri: String): String? = root

    override suspend fun listPdfs(treeUri: String): List<TreePdf> = pdfs
}

private class ScanSaf : SafGateway {
    val persisted = mutableListOf<String>()

    override fun persistPermission(uri: String) {
        persisted += uri
    }

    override suspend fun fileMeta(uri: String): SafFileMeta? = SafFileMeta(uri.substringAfterLast('/'), 8)

    override suspend fun isReadable(uri: String): Boolean = true

    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = ByteArray(8)
}

private class ScanInspector : PdfInspector {
    override suspend fun inspect(uri: String): PdfInspection = PdfInspection.Ok(3, null)

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap? = null
}

private class ScanCovers : CoverStore {
    override fun save(bookId: String, cover: Bitmap): String? = null
    override fun load(path: String): Bitmap? = null
    override fun delete(bookId: String) = Unit
}

class FolderScanUseCaseTest {

    private val db = FakeDb()
    private val tree = FakeTree()
    private val covers = ScanCovers()
    private var nextId = 0

    private val books = FakeBookDao(db)
    private val library = LibraryRepository(books, FakeCategoryDao(db), FakeTagDao(db), covers)
    private val categories = CategoryRepository(FakeCategoryDao(db), { block -> block() }, { "cat-${nextId++}" })

    private fun pdf(name: String, folders: List<String> = emptyList()) =
        TreePdf(uri = "content://tree/$name", displayName = name, folders = folders)

    private fun useCase(): FolderScanUseCase {
        val addBooks = AddBooksUseCase(
            saf = ScanSaf(),
            pdf = ScanInspector(),
            fingerprinter = Fingerprinter { uri -> "8:$uri" },
            library = library,
            covers = covers,
            newId = { "book-${nextId++}" },
            now = { 1L },
        )
        return FolderScanUseCase(tree, addBooks, categories)
    }

    @Test
    fun `preview persists the folder grant and lists the pdfs`() = runTest {
        tree.pdfs = listOf(pdf("a.pdf"), pdf("b.pdf", listOf("2024")))

        val preview = useCase().preview("content://tree-root", fallbackName = "Scanned folder")

        assertEquals("Books", preview?.rootName)
        assertEquals(2, preview?.pdfs?.size)
        assertEquals(listOf("content://tree-root"), tree.persisted)
    }

    @Test
    fun `an unreadable folder with no files returns no preview`() = runTest {
        tree.granted = false
        tree.pdfs = emptyList()

        assertNull(useCase().preview("content://tree-root", fallbackName = "Scanned folder"))
    }

    @Test
    fun `the folder display name falls back when the provider has none`() = runTest {
        tree.root = null
        tree.pdfs = listOf(pdf("a.pdf"))

        val preview = useCase().preview("content://tree-root", fallbackName = "Scanned folder")

        assertEquals("Scanned folder", preview?.rootName)
    }

    @Test
    fun `each sub-folder gets its own shelf and books remember the tree`() = runTest {
        tree.pdfs = listOf(
            pdf("root.pdf"),
            pdf("jan.pdf", listOf("2024")),
            pdf("feb.pdf", listOf("2024")),
            pdf("other.pdf", listOf("Other")),
        )
        val case = useCase()
        val preview = case.preview("content://tree-root", fallbackName = "Scanned folder")!!

        val summary = case.run(preview, perFolderShelves = true, skipKnown = true)

        assertEquals(4, summary.added)
        assertEquals(0, summary.skipped)
        assertEquals(0, summary.failed)
        assertEquals(3, summary.shelvesCreated)
        assertEquals(listOf("Books", "2024", "Other"), db.categories.values.map { it.name })
        val rootShelf = db.categories.values.first { it.name == "Books" }
        val yearShelf = db.categories.values.first { it.name == "2024" }
        assertEquals(rootShelf.id, yearShelf.parentId)
        val jan = db.books.values.first { it.displayName == "jan.pdf" }
        assertEquals("content://tree-root", jan.treeUri)
        assertEquals("2024", db.categories.getValue(db.bookCategories.first { it.bookId == jan.id }.categoryId).name)
        val rootBook = db.books.values.first { it.displayName == "root.pdf" }
        assertEquals("Books", db.categories.getValue(db.bookCategories.first { it.bookId == rootBook.id }.categoryId).name)
    }

    @Test
    fun `without per-folder shelves everything lands in the folder shelf`() = runTest {
        tree.pdfs = listOf(pdf("jan.pdf", listOf("2024")))
        val case = useCase()
        val preview = case.preview("content://tree-root", fallbackName = "Scanned folder")!!

        val summary = case.run(preview, perFolderShelves = false, skipKnown = true)

        assertEquals(1, summary.added)
        assertEquals(1, summary.shelvesCreated)
        assertEquals(listOf("Books"), db.categories.values.map { it.name })
        assertEquals("Books", db.categories.getValue(db.bookCategories.single().categoryId).name)
    }

    @Test
    fun `files already in the library are skipped unless known ones should be added`() = runTest {
        tree.pdfs = listOf(pdf("a.pdf"))
        val case = useCase()
        val preview = case.preview("content://tree-root", fallbackName = "Scanned folder")!!

        case.run(preview, perFolderShelves = false, skipKnown = true)
        val second = case.run(preview, perFolderShelves = false, skipKnown = true)

        assertEquals(0, second.added)
        assertEquals(1, second.skipped)
        assertEquals(0, second.shelvesCreated)

        val forced = case.run(preview, perFolderShelves = false, skipKnown = false)
        assertEquals(1, forced.added)
    }

    @Test
    fun `files that cannot be read are reported, never fatal`() = runTest {
        tree.pdfs = listOf(pdf("broken.pdf"))
        val addBooks = AddBooksUseCase(
            saf = object : SafGateway {
                override fun persistPermission(uri: String) = Unit
                override suspend fun fileMeta(uri: String): SafFileMeta? = null
                override suspend fun isReadable(uri: String) = false
                override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = null
            },
            pdf = ScanInspector(),
            fingerprinter = Fingerprinter { null },
            library = library,
            covers = covers,
            newId = { "book-x" },
            now = { 1L },
        )
        val case = FolderScanUseCase(tree, addBooks, categories)
        val preview = case.preview("content://tree-root", fallbackName = "Scanned folder")!!

        val summary = case.run(preview, perFolderShelves = false, skipKnown = true)

        assertEquals(0, summary.added)
        assertEquals(1, summary.failedUnreadable)
        assertTrue(db.books.isEmpty())
    }

    @Test
    fun `progress is reported once per file`() = runTest {
        tree.pdfs = listOf(pdf("a.pdf"), pdf("b.pdf"))
        val case = useCase()
        val preview = case.preview("content://tree-root", fallbackName = "Scanned folder")!!
        val seen = mutableListOf<Pair<Int, Int>>()

        case.run(preview, perFolderShelves = false, skipKnown = true) { done, total ->
            seen += done to total
        }

        assertEquals(listOf(1 to 2, 2 to 2), seen)
    }

    @Test
    fun `scanning the same folder twice does not duplicate shelves`() = runTest {
        tree.pdfs = listOf(pdf("jan.pdf", listOf("2024")), pdf("feb.pdf", listOf("2025")))
        val case = useCase()
        val preview = case.preview("content://tree-root", fallbackName = "Scanned folder")!!
        case.run(preview, perFolderShelves = true, skipKnown = true)

        val second = case.run(preview, perFolderShelves = true, skipKnown = true)

        assertEquals(0, second.shelvesCreated)
        assertEquals(3, db.categories.size)
        assertFalse(db.books.isEmpty())
    }
}
