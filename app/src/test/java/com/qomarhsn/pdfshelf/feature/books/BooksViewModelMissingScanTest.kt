package com.qomarhsn.pdfshelf.feature.books

import android.graphics.Bitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import com.qomarhsn.pdfshelf.feature.library.AddBooksUseCase
import com.qomarhsn.pdfshelf.feature.library.BookOperations
import com.qomarhsn.pdfshelf.feature.library.ImportController
import com.qomarhsn.pdfshelf.feature.library.LibraryRepository
import com.qomarhsn.pdfshelf.feature.library.MissingScanner
import com.qomarhsn.pdfshelf.feature.library.RelinkUseCase
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * M6 device regression: open Books after the scanned folder's files were deleted. The
 * missing scan that BooksViewModel runs on open used to crash the whole app because the
 * SAF probe let IllegalArgumentException ("Failed to determine if ... is child of ...")
 * escape; Books must scan, flag Missing and stay alive.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BooksViewModelMissingScanTest {

    /**
     * SAF world after the fix: SafClient (pinned by SafProbeTest) collapses the device's
     * provider failure — IllegalArgumentException "Failed to determine if ... is child of
     * ...: FileNotFoundException: Missing file" — into an "unreadable" answer, so the
     * gateway reports every vanished tree-scoped document as not readable.
     */
    private class AllFilesVanishedSaf : SafGateway {
        override fun persistPermission(uri: String) = Unit
        override suspend fun fileMeta(uri: String): SafFileMeta? = null
        override suspend fun isReadable(uri: String): Boolean = false
        override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = null
    }

    private class NoInspector : PdfInspector {
        override suspend fun inspect(uri: String): PdfInspection = PdfInspection.Unreadable
        override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap? = null
    }

    private class NoCovers : CoverStore {
        override fun save(bookId: String, cover: Bitmap): String? = null
        override fun load(path: String): Bitmap? = null
        override fun delete(bookId: String) = Unit
    }

    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private lateinit var dispatcher: TestDispatcher
    private lateinit var db: FakeDb
    private lateinit var store: ViewModelStore

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        db = FakeDb()
        store = ViewModelStore()
    }

    @After
    fun tearDown() {
        // Clear first so the ViewModel's scope (and its collectors) are cancelled while
        // the test Main dispatcher still exists; a collector resuming after resetMain
        // throws on the missing dispatcher and poisons the next runTest in the suite.
        store.clear()
        Dispatchers.resetMain()
    }

    private fun viewModelWithEveryFileVanished(): BooksViewModel {
        val saf = AllFilesVanishedSaf()
        val library = LibraryRepository(FakeBookDao(db), FakeCategoryDao(db), FakeTagDao(db), NoCovers())
        val categories = com.qomarhsn.pdfshelf.feature.category.CategoryRepository(FakeCategoryDao(db))
        val fingerprinter = Fingerprinter { null }
        val pdf = NoInspector()
        val settings = SettingsRepository(
            PreferenceDataStoreFactory.create(produceFile = { File(tmp.newFolder(), "test.preferences_pb") }),
        )
        return BooksViewModel(
            library = library,
            categories = categories,
            settings = settings,
            bookOps = BookOperations(library, categories),
            relinkUseCase = RelinkUseCase(saf, fingerprinter, pdf, library, NoCovers()),
            importFactory = { scope -> ImportController(AddBooksUseCase(saf, pdf, fingerprinter, library, NoCovers()), scope) },
            missingScanner = MissingScanner(saf, library),
        )
    }

    @Test
    fun `opening Books after the files vanished flags Missing instead of crashing`() = runTest(dispatcher) {
        db.books["w1"] = db.newBook("w1")
        db.books["w2"] = db.newBook("w2")

        val viewModel = viewModelWithEveryFileVanished()
        store.put(viewModel, viewModel)
        advanceUntilIdle()

        // The scan ran to completion inside the ViewModel scope: both books are flagged.
        assertTrue(db.books.getValue("w1").isMissing)
        assertTrue(db.books.getValue("w2").isMissing)
        // The screen itself stays usable: no failure state.
        assertTrue(!viewModel.state.value.loadFailed)
    }
}
