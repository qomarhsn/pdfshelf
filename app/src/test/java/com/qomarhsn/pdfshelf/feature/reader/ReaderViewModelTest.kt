package com.qomarhsn.pdfshelf.feature.reader

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.BookCategoryEntity
import com.qomarhsn.pdfshelf.core.database.FakeBookmarkDao
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeHighlightDao
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.HighlightRects
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PageThumbStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import com.qomarhsn.pdfshelf.core.pdf.crop.SyntheticPages
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import com.qomarhsn.pdfshelf.feature.library.LibraryRepository
import com.qomarhsn.pdfshelf.feature.library.RelinkNotice
import com.qomarhsn.pdfshelf.feature.library.RelinkUseCase
import com.qomarhsn.pdfshelf.feature.library.TestBitmaps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {

    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private lateinit var dispatcher: TestDispatcher
    private lateinit var db: FakeDb
    private lateinit var bookDao: FakeBookDao
    private lateinit var engine: FakePdfEngine
    private lateinit var appScope: CoroutineScope
    private lateinit var store: ViewModelStore
    private var now = 10_000L

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        db = FakeDb()
        bookDao = FakeBookDao(db)
        engine = FakePdfEngine()
        appScope = CoroutineScope(SupervisorJob() + dispatcher)
        store = ViewModelStore()
    }

    @After
    fun tearDown() {
        // Clearing first stops the collectors before Main goes away.
        store.clear()
        Dispatchers.resetMain()
    }

    /**
     * DataStore reads real files off the test scheduler, so state is awaited in real time
     * (a virtual-time withTimeout would fire the moment the scheduler is idle).
     */
    private suspend fun <T> awaitReal(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { withTimeout(10_000) { block() } }

    private suspend fun ReaderViewModel.awaitPhase(phase: ReaderPhase): ReaderUiState =
        awaitReal { state.first { it.phase == phase } }

    private suspend fun ReaderViewModel.awaitState(predicate: (ReaderUiState) -> Boolean): ReaderUiState =
        awaitReal { state.first { predicate(it) } }

    private suspend fun awaitTrue(condition: () -> Boolean) =
        awaitReal { while (!condition()) delay(10) }

    private fun book(id: String, lastPage: Int = 0, lastOffset: Float = 0f, readingMode: String? = null) {
        db.books[id] = db.newBook(id, pageCount = 20).copy(lastPage = lastPage, lastOffset = lastOffset, readingMode = readingMode)
    }

    private val saved: List<Pair<String, ReaderPosition>>
        get() = bookDao.positionWrites.map { (id, page, offset) -> id to ReaderPosition(page, offset) }

    private fun repository() = ReaderRepository(
        books = bookDao,
        bookmarks = FakeBookmarkDao(db),
        highlights = FakeHighlightDao(db),
        engine = engine,
        now = { now },
    )

    private fun settings(): SettingsRepository = SettingsRepository(
        PreferenceDataStoreFactory.create(produceFile = { File(tmp.newFolder(), "test.preferences_pb") }),
    )

    private fun viewModel(
        bookId: String?,
        uri: String? = null,
        relink: RelinkUseCase? = null,
        thumbs: PageThumbStore? = null,
        cropCache: com.qomarhsn.pdfshelf.core.pdf.crop.CropCache? = null,
        cropSource: com.qomarhsn.pdfshelf.core.pdf.crop.CropSource? = null,
    ): ReaderViewModel =
        ReaderViewModel(
            initialBookId = bookId,
            externalUri = uri,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            relinkUseCase = relink,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            pageThumbs = thumbs,
            cropCache = cropCache,
            cropSourceFactory = cropSource?.let { source ->
                { _ -> source }
            } ?: { _ -> NullCropSource },
        ).also { vm -> store.put(vm, vm) }

    /** A relink use case over the fakes, keyed by uri: the fingerprint a pick resolves to. */
    private fun relinkUseCase(fingerprints: Map<String, String?>): RelinkUseCase = RelinkUseCase(
        saf = ReaderRelinkSaf(),
        fingerprinter = ReaderRelinkFingerprints(fingerprints),
        pdf = ReaderRelinkPdf(),
        library = LibraryRepository(bookDao, FakeCategoryDao(db), FakeTagDao(db), ReaderRelinkCovers()),
        covers = ReaderRelinkCovers(),
    )

    @Test
    fun `opening a library book restores its saved position and marks it opened`() = runTest(dispatcher) {
        book("b1", lastPage = 3, lastOffset = 0.5f)
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }))
        val vm = viewModel("b1")
        val state = vm.awaitPhase(ReaderPhase.READY)
        assertEquals(20, state.pageCount)
        assertEquals(20, state.pageSizes.size)
        assertEquals(ReaderPosition(3, 0.5f), state.position)
        assertEquals("Title b1", state.title)
        assertTrue(state.inLibrary)
        assertEquals(now, db.books.getValue("b1").lastOpenedAt)
        // The restored position is handed to the UI as the first jump.
        assertEquals(ReaderJump(3, 0.5f), vm.jumps.value)
        assertEquals("no write for merely opening", 0, saved.size)
    }

    @Test
    fun `per-book reading mode overrides the default`() = runTest(dispatcher) {
        book("b1", readingMode = "PAGED")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        assertEquals(ReadingMode.PAGED, vm.state.value.mode)

        vm.setMode(ReadingMode.CONTINUOUS)
        awaitTrue { db.books.getValue("b1").readingMode == "CONTINUOUS" }
        assertEquals(ReadingMode.CONTINUOUS, vm.state.value.mode)
    }

    @Test
    fun `password prompt retries until the password is right and never stores it`() = runTest(dispatcher) {
        book("enc")
        engine.outcomes += OpenOutcome.PasswordRequired
        engine.outcomes += OpenOutcome.PasswordRequired
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("enc")
        vm.awaitPhase(ReaderPhase.PASSWORD)
        assertFalse(vm.state.value.wrongPassword)

        vm.submitPassword("nope")
        assertTrue(vm.awaitState { it.wrongPassword }.phase == ReaderPhase.PASSWORD)

        vm.submitPassword("test123")
        vm.awaitPhase(ReaderPhase.READY)
        assertEquals(ReaderPhase.READY, vm.state.value.phase)
        assertEquals(listOf(null, "nope", "test123"), engine.passwords)
    }

    @Test
    fun `missing and corrupt files map to their phases and can be retried`() = runTest(dispatcher) {
        book("gone")
        engine.outcomes += OpenOutcome.Missing
        engine.outcomes += OpenOutcome.Corrupt
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("gone")
        assertEquals(ReaderPhase.MISSING, vm.awaitPhase(ReaderPhase.MISSING).phase)

        vm.retryOpen()
        vm.awaitPhase(ReaderPhase.CORRUPT)

        vm.retryOpen()
        vm.awaitPhase(ReaderPhase.READY)
    }

    /**
     * PRD F11 relink from the reader's MISSING state (regression: the picked file once came
     * back as a standalone preview). The relink event rebinds the EXISTING row to the picked
     * uri, clears Missing, adds no new book, and the reader reopens the rebound file at the
     * saved position.
     */
    @Test
    fun `relink from the missing state rebinds the book, adds no new row, and reopens it`() = runTest(dispatcher) {
        db.books["b1"] = db.newBook(
            "b1",
            uri = "content://old/b1.pdf",
            fingerprint = "fp-b1",
            isMissing = true,
            pageCount = 5,
        ).copy(lastPage = 2, lastOffset = 0.25f)
        engine.outcomes += OpenOutcome.Missing
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(5) { PdfPageSize(200, 100) }))
        val fingerprints = mapOf("content://picked/relink-target.pdf" to "fp-b1")
        val vm = viewModel("b1", relink = relinkUseCase(fingerprints))
        assertEquals(ReaderPhase.MISSING, vm.awaitPhase(ReaderPhase.MISSING).phase)

        vm.relink("content://picked/relink-target.pdf")

        val state = vm.awaitPhase(ReaderPhase.READY)
        val relinked = db.books.getValue("b1")
        assertEquals("content://picked/relink-target.pdf", relinked.uri)
        assertFalse(relinked.isMissing)
        // The same row keeps its identity; nothing was added.
        assertEquals("fp-b1", relinked.fingerprint)
        assertEquals("no new book row", 1, db.books.size)
        assertTrue(state.inLibrary)
        assertEquals(RelinkNotice.RELINKED, vm.state.value.relinkNotice)
        // The reader reopened the rebound uri, at the position saved before the file vanished.
        assertEquals(
            listOf("content://old/b1.pdf", "content://picked/relink-target.pdf"),
            engine.urisOpen,
        )
        assertEquals(ReaderPosition(2, 0.25f), state.position)
        assertEquals(ReaderJump(2, 0.25f), vm.jumps.value)
    }

    @Test
    fun `unknown book and unknown uri end as missing`() = runTest(dispatcher) {
        val vm = viewModel("nobody")
        assertEquals(ReaderPhase.MISSING, vm.awaitPhase(ReaderPhase.MISSING).phase)
    }

    @Test
    fun `external documents open by uri and are not in the library`() = runTest(dispatcher) {
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel(bookId = null, uri = "content://external/doc.pdf")
        val state = vm.awaitPhase(ReaderPhase.READY)
        assertEquals(ReaderPhase.READY, state.phase)
        assertFalse(state.inLibrary)
        assertEquals("doc.pdf", state.title)
        assertEquals(ReaderPosition(0, 0f), state.position)
    }

    @Test
    fun `position updates are saved one second after the last change`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.jumpConsumed()

        vm.updatePosition(ReaderPosition(1, 0.1f))
        vm.updatePosition(ReaderPosition(2, 0.2f))
        vm.updatePosition(ReaderPosition(2, 0.6f))
        advanceTimeBy(500)
        runCurrent()
        assertEquals("nothing yet inside the debounce window", 0, saved.size)

        advanceTimeBy(600)
        runCurrent()
        assertEquals(listOf("b1" to ReaderPosition(2, 0.6f)), saved)
        assertEquals(ReaderPosition(2, 0.6f), db.books.getValue("b1").let { ReaderPosition(it.lastPage, it.lastOffset) })
    }

    @Test
    fun `the debounced position save refreshes the current page thumb`() = runTest(dispatcher) {
        book("b1", lastPage = 3)
        val session = FakePdfSession(sizeList = List(20) { PdfPageSize(600, 800) })
        engine.outcomes += OpenOutcome.Opened(session)
        val thumbs = FakePageThumbStore()
        val vm = viewModel("b1", thumbs = thumbs)
        vm.awaitPhase(ReaderPhase.READY)
        runCurrent()
        assertEquals("opening alone draws no thumb", 0, thumbs.saves.size)

        vm.updatePosition(ReaderPosition(7, 0f))
        advanceTimeBy(1_200)
        runCurrent()

        assertEquals(listOf("b1"), thumbs.saves)
        assertEquals("the saved page was rendered", listOf(7), session.renders)

        store.clear() // runs onCleared: the close-path render must not touch a closed session
        runCurrent()
        assertTrue("session closed", session.isClosed)
    }

    @Test
    fun `a reader without the thumb store skips the render`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession()
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1", thumbs = null)
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(5, 0f))
        advanceTimeBy(1_200)
        runCurrent()
        assertEquals("no store, no render", 0, session.renders.size)
    }

    @Test
    fun `flush writes the pending position immediately and skips unchanged values`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(7, 0.3f))
        runCurrent()
        vm.flush()
        runCurrent()
        assertEquals(listOf("b1" to ReaderPosition(7, 0.3f)), saved)

        vm.updatePosition(ReaderPosition(7, 0.3f))
        runCurrent()
        vm.flush()
        runCurrent()
        assertEquals("same position is not written twice", 1, saved.size)
    }

    @Test
    fun `external documents never write a position until they are adopted`() = runTest(dispatcher) {
        book("added-id")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel(bookId = null, uri = "content://external/doc.pdf")
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(4, 0f))
        advanceTimeBy(2_000)
        runCurrent()
        assertTrue(saved.isEmpty())

        vm.adoptLibraryBook("added-id")
        vm.updatePosition(ReaderPosition(5, 0f))
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf("added-id" to ReaderPosition(5, 0f)), saved)
        assertTrue(vm.state.value.inLibrary)
    }

    @Test
    fun `bookmark toggle adds and removes one bookmark per page`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(3, 0f))
        runCurrent()

        vm.toggleBookmark()
        vm.awaitState { it.bookmarks.isNotEmpty() }
        assertEquals(listOf(3L), db.bookmarks.value.map { it.page })
        assertTrue(vm.state.value.currentBookmarked)

        vm.toggleBookmark()
        vm.awaitState { it.bookmarks.isEmpty() }
        assertFalse(vm.state.value.currentBookmarked)
    }

    @Test
    fun `bookmark labels can be set and bookmarks deleted`() = runTest(dispatcher) {
        book("b1")
        db.bookmarks.value += BookmarkEntity("m1", "b1", page = 2, label = null, createdAt = 1)
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        assertEquals(1, vm.state.value.bookmarks.size)

        vm.setBookmarkLabel("m1", "Check this")
        assertEquals("Check this", vm.awaitState { it.bookmarks.singleOrNull()?.label == "Check this" }.bookmarks.single().label)

        vm.deleteBookmark("m1")
        vm.awaitState { it.bookmarks.isEmpty() }
    }

    @Test
    fun `outline loads with the document and jumps are queued for the ui`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession(outlineEntries = listOf(PdfOutlineEntry("One", 1, 0), PdfOutlineEntry("Two", 9, 0)))
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.jumpConsumed()
        assertEquals(listOf("One", "Two"), vm.state.value.outline.map { it.title })

        vm.jumpTo(9)
        assertEquals(ReaderJump(9, 0f), vm.jumps.value)
        vm.jumpConsumed()
        assertNull(vm.jumps.value)
        assertFalse(session.isClosed)
    }

    @Test
    fun `zoom and fit are plain state, night and keep-screen-on follow settings`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)

        vm.setZoom(3.2f)
        assertEquals(3.2f, vm.state.value.zoom)
        vm.setZoom(40f)
        assertEquals(ZoomMath.MAX, vm.state.value.zoom)

        vm.setFit(PageFit.PAGE)
        assertEquals(PageFit.PAGE, vm.state.value.fit)

        vm.setNight(true)
        assertTrue(vm.state.value.night)
        vm.setKeepScreenOn(true)
        assertTrue(vm.awaitState { it.keepScreenOn }.keepScreenOn)
    }

    // ---- M8: low memory ----------------------------------------------------------------

    /** The system asking for memory empties the page and tile caches; pages re-render on demand. */
    @Test
    fun `a memory trim clears the renderer caches`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val pages = FakeBitmapCache()
        val tiles = FakeBitmapCache()
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, pages, tiles) },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)
        val renderer = vm.renderer.value ?: error("no renderer")
        renderer.page(0, 720, 960)
        renderer.tile(0, 1440, 1920, com.qomarhsn.pdfshelf.core.pdf.PixelRegion(0, 0, 512, 512), "250")
        assertNotNull(pages.peek("0:720:960"))
        assertNotNull(tiles.peek("0:250:0,0 512x512"))

        com.qomarhsn.pdfshelf.core.common.MemoryPressure.publish(com.qomarhsn.pdfshelf.core.common.MemoryLevel.UI_HIDDEN)
        runCurrent()
        assertNull("pages evicted when the UI is hidden", pages.peek("0:720:960"))
        assertNull(tiles.peek("0:250:0,0 512x512"))

        renderer.page(1, 720, 960)
        assertNotNull(pages.peek("1:720:960"))
        com.qomarhsn.pdfshelf.core.common.MemoryPressure.publish(com.qomarhsn.pdfshelf.core.common.MemoryLevel.RUNNING_LOW)
        runCurrent()
        assertNull(pages.peek("1:720:960"))
    }

    // ---- M5: search (PRD F6) -------------------------------------------------------

    private fun hit(page: Int, start: Int = 0) = SearchHit(
        page = page,
        start = start,
        length = 3,
        rects = listOf(PageRect(0.1f, 0.4f, 0.4f, 0.45f)),
    )

    @Test
    fun `search streams hits, jumps past the current page and next prev wrap`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession(searchHits = listOf(hit(1), hit(4), hit(8)))
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.jumpConsumed()
        vm.updatePosition(ReaderPosition(4, 0f))
        runCurrent()

        vm.openSearch()
        vm.setSearchQuery("pdf")
        advanceTimeBy(ReaderViewModel.SEARCH_DEBOUNCE_MS + 1)
        runCurrent()

        val state = vm.awaitState { !it.search.running && it.search.count == 3 }
        assertEquals("first hit at or after the current page", 1, state.search.current)
        assertEquals(4, state.search.currentHit?.page)
        assertEquals(4, vm.jumps.value?.page)
        assertEquals(listOf("pdf" to false), session.searches)

        vm.searchNext()
        assertEquals(2, vm.state.value.search.current)
        assertEquals(8, vm.jumps.value?.page)
        vm.searchNext()
        assertEquals("next wraps to the first hit", 0, vm.state.value.search.current)
        vm.searchPrev()
        assertEquals("prev wraps back to the last hit", 2, vm.state.value.search.current)

        vm.setSearchMatchCase(true)
        advanceTimeBy(ReaderViewModel.SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        vm.awaitState { it.search.matchCase && !it.search.running }
        assertEquals(listOf("pdf" to false, "pdf" to true), session.searches)
    }

    /**
     * M8: a one-letter query over a huge document must not collect millions of hits (each one a
     * rect list copied into every state snapshot). The search stops at MAX_SEARCH_HITS and the bar
     * says so.
     */
    @Test
    fun `search stops at the hit cap and reports truncation`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession(searchHits = List(ReaderViewModel.MAX_SEARCH_HITS + 7_000) { hit(it % 12) })
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.jumpConsumed()
        vm.openSearch()
        vm.setSearchQuery("e")

        val state = vm.awaitState { !it.search.running }
        assertEquals(ReaderViewModel.MAX_SEARCH_HITS, state.search.count)
        assertTrue(state.search.truncated)
        // The collector let go right after the cap: takeWhile pulls the probe past the cap (and
        // the one after it) before it stops, never the remaining 7,000 hits of the flow.
        assertTrue("pulled ${session.collectedHits}", session.collectedHits in (ReaderViewModel.MAX_SEARCH_HITS + 1L)..(ReaderViewModel.MAX_SEARCH_HITS + 2L))
    }

    @Test
    fun `a search inside the cap is not marked truncated`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(searchHits = listOf(hit(1), hit(4))))
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.openSearch()
        vm.setSearchQuery("pdf")
        val state = vm.awaitState { !it.search.running }
        assertEquals(2, state.search.count)
        assertFalse(state.search.truncated)
    }

    @Test
    fun `selecting text closes the search field`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(selectableSession(searchHits = listOf(hit(0))))
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.openSearch()
        vm.setSearchQuery("foot")
        advanceTimeBy(ReaderViewModel.SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        vm.awaitState { it.search.count == 1 }

        vm.beginSelection(page = 0, x = 0.2f, y = 0.2f)
        val state = vm.awaitState { it.selection != null }
        assertFalse(state.search.open)
        assertEquals(0, state.search.count)
        assertEquals(-1, state.search.current)
    }

    @Test
    fun `search debounces typing and closing drops the results`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession(searchHits = listOf(hit(0)))
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)

        vm.openSearch()
        vm.setSearchQuery("p")
        vm.setSearchQuery("pd")
        vm.setSearchQuery("pdf")
        advanceTimeBy(ReaderViewModel.SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        vm.awaitState { !it.search.running && it.search.count == 1 }
        assertEquals("only the last query runs", listOf("pdf" to false), session.searches)

        vm.closeSearch()
        val closed = vm.state.value.search
        assertFalse(closed.open)
        assertEquals(0, closed.count)
        assertEquals(-1, closed.current)
        assertEquals("search field starts empty when reopened", "", closed.query)
    }

    @Test
    fun `a search with no hits past the current page wraps to the first hit at the end`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession(searchHits = listOf(hit(0), hit(2)))
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.jumpConsumed()
        vm.updatePosition(ReaderPosition(10, 0f))
        runCurrent()

        vm.openSearch()
        vm.setSearchQuery("pdf")
        advanceTimeBy(ReaderViewModel.SEARCH_DEBOUNCE_MS + 1)
        runCurrent()

        val state = vm.awaitState { !it.search.running && it.search.count == 2 }
        assertEquals("wrapped to the first hit", 0, state.search.current)
        assertEquals(0, vm.jumps.value?.page)
    }

    // ---- M5: selection and highlights (PRD F7) -------------------------------------

    private fun selectableSession(
        text: String = "The quick brown fox",
        searchHits: List<SearchHit> = emptyList(),
    ) = FakePdfSession(
        sizeList = listOf(PdfPageSize(200, 100)),
        pageTexts = listOf(text),
        searchHits = searchHits,
        selectionRects = { _, _, _ -> listOf(PageRect(0.1f, 0.2f, 0.5f, 0.25f)) },
        hitTest = { _, x, _ -> if (x < 0.5f) 6 else 18 },
    )

    @Test
    fun `long press selects a word and the handles extend it`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(selectableSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)

        vm.beginSelection(page = 0, x = 0.2f, y = 0.2f)
        val selection = vm.awaitState { it.selection != null }.selection ?: error("no selection")
        assertEquals("quick", selection.text)
        assertEquals(4..8, selection.range)
        assertEquals(0, selection.page)
        assertEquals(listOf(PageRect(0.1f, 0.2f, 0.5f, 0.25f)), selection.rects)
        assertTrue(vm.state.value.canHighlight)

        vm.dragSelectionEnd(0, x = 0.9f, y = 0.2f)
        val extended = vm.awaitState { it.selection?.focus == 18 }.selection ?: error("no selection")
        assertEquals("quick brown fox", extended.text)
        assertEquals(4..18, extended.range)

        vm.dragSelectionStart(0, x = 0.2f, y = 0.2f)
        val trimmed = vm.awaitState { it.selection?.anchor == 6 }.selection ?: error("no selection")
        assertEquals("ick brown fox", trimmed.text)
        assertEquals(6..18, trimmed.range)
        assertTrue(trimmed.rects.isNotEmpty())

        vm.clearSelection()
        assertNull(vm.state.value.selection)
        assertFalse(vm.state.value.canHighlight)
    }

    @Test
    fun `a word the engine cannot place on the page is not selectable`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(
            FakePdfSession(
                sizeList = listOf(PdfPageSize(200, 100)),
                pageTexts = listOf("The quick brown fox"),
                selectionRects = { _, _, _ -> emptyList() },
                hitTest = { _, _, _ -> 6 },
            ),
        )
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)

        vm.beginSelection(page = 0, x = 0.2f, y = 0.2f)
        advanceUntilIdle()

        assertNull("no tint means no selection and no dead highlight row", vm.state.value.selection)
        assertFalse(vm.state.value.canHighlight)
        assertTrue(vm.state.value.highlights.isEmpty())
    }

    @Test
    fun `a selection is stored with normalized rects and can be recolored, noted and deleted`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(selectableSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)

        vm.beginSelection(page = 0, x = 0.2f, y = 0.2f)
        vm.awaitState { it.selection != null }
        vm.dragSelectionEnd(0, x = 0.9f, y = 0.2f)
        vm.awaitState { it.selection?.text == "quick brown fox" }

        vm.addHighlight(colorIndex = 2)
        val stored = vm.awaitState { it.highlights.size == 1 }.highlights.single()
        assertEquals(0L, stored.page)
        assertEquals(2, stored.colorIndex)
        assertEquals("quick brown fox", stored.textSnippet)
        assertNull(stored.note)
        assertEquals(
            listOf(PageRect(0.1f, 0.2f, 0.5f, 0.25f)),
            HighlightRects.decode(stored.rectsJson),
        )
        assertNull("the selection is consumed by the highlight", vm.state.value.selection)

        vm.setHighlightColor(stored.id, 4)
        vm.setHighlightNote(stored.id, "  worth a reread  ")
        val edited = vm.awaitState {
            it.highlights.singleOrNull()?.let { row -> row.colorIndex == 4 && row.note == "worth a reread" } == true
        }.highlights.single()
        assertEquals(4, edited.colorIndex)
        assertEquals("notes are trimmed", "worth a reread", edited.note)

        vm.deleteHighlight(stored.id)
        vm.awaitState { it.highlights.isEmpty() }
    }

    @Test
    fun `adding a highlight with a note opens the editor on the new row`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(selectableSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)

        vm.beginSelection(page = 0, x = 0.2f, y = 0.2f)
        vm.awaitState { it.selection != null }
        vm.addHighlight(colorIndex = 3, thenEdit = true)
        val stored = vm.awaitState { it.highlights.size == 1 && it.editingHighlightId != null }
        val row = stored.highlights.single()
        assertEquals("the editor opens on the saved highlight", row.id, stored.editingHighlightId)
        assertEquals(3, row.colorIndex)

        vm.setHighlightNote(row.id, "check this")
        vm.closeHighlightEditor()
        val edited = vm.awaitState { it.highlights.single().note == "check this" }
        assertNull("the editor is closed", edited.editingHighlightId)
    }

    @Test
    fun `highlights are reloaded when the reader opens again`() = runTest(dispatcher) {
        book("b1")
        db.highlights.value += HighlightEntity(
            id = "h1",
            bookId = "b1",
            page = 4,
            colorIndex = 1,
            rectsJson = HighlightRects.encode(listOf(PageRect(0.2f, 0.4f, 0.6f, 0.45f))),
            textSnippet = "saved before the restart",
            note = null,
            createdAt = 5,
        )
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        val reloaded = vm.awaitState { it.highlights.size == 1 }
        assertEquals(4, reloaded.highlights.single().page.toInt())

        vm.jumpToHighlight(reloaded.highlights.single())
        val jump = vm.jumps.value ?: error("no jump")
        assertEquals(4, jump.page)
        assertEquals(0.3f, jump.offset, 0.001f)

        vm.openSheet(ReaderSheet.CONTENTS)
        assertEquals("no outline, so contents opens on bookmarks", ContentsTab.BOOKMARKS, vm.state.value.contentsTab)
        vm.setContentsTab(ContentsTab.HIGHLIGHTS)
        assertEquals(ContentsTab.HIGHLIGHTS, vm.state.value.contentsTab)
    }

    @Test
    fun `external documents cannot save highlights`() = runTest(dispatcher) {
        engine.outcomes += OpenOutcome.Opened(selectableSession())
        val vm = viewModel(bookId = null, uri = "content://external/doc.pdf")
        vm.awaitPhase(ReaderPhase.READY)

        vm.beginSelection(page = 0, x = 0.2f, y = 0.2f)
        vm.awaitState { it.selection != null }
        assertFalse(vm.state.value.canHighlight)
        vm.addHighlight(colorIndex = 0)
        advanceUntilIdle()
        assertTrue(vm.state.value.highlights.isEmpty())
        assertTrue("the selection stays so the user can copy it", vm.state.value.selection != null)
    }

    @Test
    fun `clearing the view model closes the session and flushes the position`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession()
        engine.outcomes += OpenOutcome.Opened(session)
        val vm = viewModel("b1")
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(7, 0.3f))
        runCurrent()

        store.clear()
        advanceUntilIdle()

        assertTrue(session.isClosed)
        assertEquals(listOf("b1" to ReaderPosition(7, 0.3f)), saved)
    }

    // ---- Prev/next book siblings (user-approved UI-5) -------------------------------

    /**
     * Shelf [id] holding books as (id, title) pairs, all added at the same instant — so the
     * Books screen sort (ADDED_DESC, title tiebreak) orders them alphabetically.
     */
    private fun shelf(id: String, titles: List<Pair<String, String>>) {
        db.categories[id] = db.newCategory(id)
        titles.forEach { (bookId, title) ->
            db.books[bookId] = db.newBook(bookId, title = title)
            db.bookCategories += BookCategoryEntity(bookId, id)
        }
    }

    /** Like [viewModel] but with shelf data wired and the route category passed. */
    private fun siblingViewModel(bookId: String, categoryId: String?): ReaderViewModel =
        ReaderViewModel(
            initialBookId = bookId,
            externalUri = null,
            repository = ReaderRepository(
                books = bookDao,
                bookmarks = FakeBookmarkDao(db),
                highlights = FakeHighlightDao(db),
                engine = engine,
                categories = FakeCategoryDao(db),
                now = { now },
            ),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes ->
                PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache())
            },
            initialCategoryId = categoryId,
        ).also { vm -> store.put(vm, vm) }

    @Test
    fun `the middle book of a shelf shows both neighbours`() = runTest(dispatcher) {
        shelf("x", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("b", categoryId = "x")
        vm.awaitPhase(ReaderPhase.READY)
        val state = vm.awaitState { it.prevBook != null && it.nextBook != null }
        assertEquals(SiblingBook("a", "Alpha"), state.prevBook)
        assertEquals(SiblingBook("c", "Gamma"), state.nextBook)
    }

    @Test
    fun `the first book of a shelf has no previous`() = runTest(dispatcher) {
        shelf("x", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("a", categoryId = "x")
        val state = vm.awaitState { it.nextBook != null }
        assertNull(state.prevBook)
        assertEquals(SiblingBook("b", "Beta"), state.nextBook)
    }

    @Test
    fun `the last book of a shelf has no next`() = runTest(dispatcher) {
        shelf("x", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("c", categoryId = "x")
        val state = vm.awaitState { it.prevBook != null }
        assertEquals(SiblingBook("b", "Beta"), state.prevBook)
        assertNull(state.nextBook)
    }

    @Test
    fun `a book without a shelf has no siblings`() = runTest(dispatcher) {
        book("solo")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("solo", categoryId = null)
        vm.awaitPhase(ReaderPhase.READY)
        advanceUntilIdle()
        assertNull(vm.state.value.prevBook)
        assertNull(vm.state.value.nextBook)
    }

    @Test
    fun `without a route shelf the first membership decides`() = runTest(dispatcher) {
        // "b" sits in two shelves; in "aaa" it has both neighbours, in "zzz" it is the first.
        shelf("aaa", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        shelf("zzz", listOf("b" to "Beta", "y" to "Yankee"))
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("b", categoryId = null)
        val state = vm.awaitState { it.nextBook != null }
        assertEquals("first membership in name order is aaa", SiblingBook("a", "Alpha"), state.prevBook)
        assertEquals(SiblingBook("c", "Gamma"), state.nextBook)
    }

    @Test
    fun `a route shelf the book still belongs to wins`() = runTest(dispatcher) {
        shelf("aaa", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        shelf("zzz", listOf("b" to "Beta", "y" to "Yankee"))
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("b", categoryId = "zzz")
        val state = vm.awaitState { it.nextBook != null }
        assertEquals(SiblingBook("y", "Yankee"), state.nextBook)
        assertNull(state.prevBook)
    }

    @Test
    fun `a route shelf the book has left falls back to the first membership`() = runTest(dispatcher) {
        shelf("aaa", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        shelf("zzz", listOf("b" to "Beta", "y" to "Yankee"))
        // The reader was opened from zzz, but the book was moved out of it since.
        db.bookCategories.remove(BookCategoryEntity("b", "zzz"))
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("b", categoryId = "zzz")
        val state = vm.awaitState { it.nextBook != null }
        assertEquals(SiblingBook("a", "Alpha"), state.prevBook)
        assertEquals(SiblingBook("c", "Gamma"), state.nextBook)
    }

    @Test
    fun `neighbours follow the user's Books sort, not the shelf insert order`() = runTest(dispatcher) {
        shelf("x", listOf("a" to "Alpha", "b" to "Beta", "c" to "Gamma"))
        // Alpha added earlier: ADDED_DESC shows Beta, Gamma, Alpha — so Beta is FIRST, and
        // the fake DAO's raw order (a, b, c) would wrongly hand back Alpha as previous.
        db.books["a"] = db.books.getValue("a").copy(addedAt = 500L)
        engine.outcomes += OpenOutcome.Opened(FakePdfSession())
        val vm = siblingViewModel("b", categoryId = "x")
        val state = vm.awaitState { it.nextBook != null }
        assertNull(state.prevBook)
        assertEquals(SiblingBook("c", "Gamma"), state.nextBook)
    }

    // ---- Crop margins (M4-T3) -------------------------------------------------------

    @Test
    fun `toggling crop persists per book, builds windows and clears them on off`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }))
        val source = SyntheticCropSource()
        val cache = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(tmp.newFolder())
        val settingsRepo = settings()
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settingsRepo,
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = cache,
            cropSourceFactory = { _ -> source },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)

        vm.setCropMargins(true)
        awaitTrue { vm.state.value.cropWindows.isNotEmpty() }
        assertTrue(vm.state.value.cropEnabled)
        assertEquals("every page gets a window", 20, vm.state.value.cropWindows.size)
        assertTrue("the switch persists per book", settingsRepo.cropBooks.first() == setOf("b1"))
        assertTrue("the analyzer rendered pages", source.renders.isNotEmpty())

        vm.setCropMargins(false)
        awaitTrue { vm.state.value.cropWindows.isEmpty() }
        assertFalse(vm.state.value.cropEnabled)
        awaitReal { while (settingsRepo.cropBooks.first().isNotEmpty()) delay(10) }
        assertTrue(settingsRepo.cropBooks.first().isEmpty())
    }

    @Test
    fun `cached results produce windows immediately and skip analysis`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }))
        val cache = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(tmp.newFolder())
        val settingsRepo = settings()
        settingsRepo.setCropEnabled("b1", true)
        cache.save(
            "b1",
            com.qomarhsn.pdfshelf.core.pdf.crop.CropBookDto(
                fingerprint = "fp-b1",
                version = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache.VERSION,
                w = 120f,
                pages = (0 until 20).map { page ->
                    com.qomarhsn.pdfshelf.core.pdf.crop.CropPageDto(
                        page = page,
                        box = com.qomarhsn.pdfshelf.core.pdf.crop.CropBoxDto(0.2f, 0.2f, 0.6f, 0.7f),
                        paper = 250,
                        confidence = "OK",
                        rejectedInk = 0f,
                    )
                },
            ),
        )
        val source = SyntheticCropSource()
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settingsRepo,
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = cache,
            cropSourceFactory = { _ -> source },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)

        awaitTrue { vm.state.value.cropWindows.isNotEmpty() }
        assertTrue(vm.state.value.cropEnabled)
        assertEquals("windows come from the cache", 0.2f, vm.state.value.cropWindows[0].content!!.left, 1e-3f)
        // A bounded advance: the analyzer's idle worker polls forever (delay 25), so
        // advanceUntilIdle would never run out of virtual time here.
        advanceTimeBy(300)
        runCurrent()
        assertEquals("cached pages are not re-analysed", 0, source.renders.size)
    }

    @Test
    fun `analysed pages are written to the crop cache`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }))
        val source = SyntheticCropSource()
        val cache = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(tmp.newFolder())
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = cache,
            cropSourceFactory = { _ -> source },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)

        vm.setCropMargins(true)
        awaitTrue { source.renders.toSet().size == 20 }
        advanceTimeBy(ReaderViewModel.CROP_SAVE_INTERVAL_MS + 100)
        runCurrent()
        awaitReal { while (cache.load("b1", "fp-b1")?.pages?.size != 20) delay(10) }

        val saved = cache.load("b1", "fp-b1") ?: error("not saved")
        assertEquals((0 until 20).toList(), saved.pages.map { it.page })
        assertEquals("book width is stored with the pages", true, saved.w != null)

        // Leave the analyzer stopped (see the deferral test below).
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    private fun cropViewModel(
        bookId: String,
        settingsRepo: SettingsRepository,
        session: FakePdfSession,
        source: com.qomarhsn.pdfshelf.core.pdf.crop.CropSource,
        bannerAutoHideMs: Long = Long.MAX_VALUE,
    ): ReaderViewModel {
        engine.outcomes += OpenOutcome.Opened(session)
        return ReaderViewModel(
            initialBookId = bookId,
            externalUri = null,
            repository = repository(),
            settings = settingsRepo,
            addBooks = null,
            appScope = appScope,
            rendererFactory = { s, sizes -> PageRenderer(s, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropBannerAutoHideMs = bannerAutoHideMs,
            cropSourceFactory = { _ -> source },
        ).also { created -> store.put(created, created) }
    }

    /** Waits for the banner without letting the virtual clock auto-advance its timer. */
    private fun TestScope.awaitBannerVisible(vm: ReaderViewModel) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!vm.state.value.cropSuggestionVisible && System.currentTimeMillis() < deadline) {
            runCurrent()
            Thread.sleep(5)
        }
        assertTrue("banner did not appear", vm.state.value.cropSuggestionVisible)
    }

    @Test
    fun `results for visible pages are deferred until they are hidden`() = runTest(dispatcher) {
        book("b1")
        val source = GatedPagesCropSource(blocked = setOf(6))
        val settingsRepo = settings()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            source,
        )
        vm.awaitPhase(ReaderPhase.READY)
        vm.setCropMargins(true)
        vm.setCropVisiblePages(setOf(0))
        awaitTrue { (vm.state.value.cropWindows.getOrNull(0)?.widthPt ?: 200) < 200 }
        awaitTrue { source.started.contains(6) }
        vm.setCropVisiblePages(setOf(6))
        source.release.complete(Unit)
        awaitTrue { source.finished.contains(6) }
        advanceTimeBy(300)
        runCurrent()

        assertEquals(
            "a page already visible keeps its prior window while a late result lands",
            200,
            vm.state.value.cropWindows[6].widthPt,
        )
        // Off screen: the real window applies (content 0.2..0.6 of 200pt < the whole page).
        vm.setCropVisiblePages(emptySet())
        awaitTrue { vm.state.value.cropWindows[6].widthPt != 200 }
        // Leave the analyzer stopped: its idle worker polls delay(25) forever, which would
        // wedge runTest's scheduler drain (seen as a 101%-CPU hang in the full suite).
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `turning crop on applies immediately to the current visible page`() = runTest(dispatcher) {
        book("b1")
        val settingsRepo = settings()
        val source = SyntheticCropSource()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            source,
        )
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(5, 0.4f))
        vm.setCropVisiblePages(setOf(5))
        runCurrent()

        vm.setCropMargins(true)

        awaitTrue { (vm.state.value.cropWindows.getOrNull(5)?.widthPt ?: 200) < 200 }
        assertEquals("still reading the same full-page position", ReaderPosition(5, 0.4f), vm.state.value.position)
        vm.setCropVisiblePages(emptySet())
        advanceTimeBy(300)
        runCurrent()
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `turning crop off clears windows immediately and keeps zoom highlights and search`() = runTest(dispatcher) {
        book("b1")
        db.highlights.value += HighlightEntity(
            id = "h1",
            bookId = "b1",
            page = 5,
            colorIndex = 1,
            rectsJson = HighlightRects.encode(listOf(PageRect(0.2f, 0.4f, 0.6f, 0.45f))),
            textSnippet = "kept",
            note = null,
            createdAt = 5,
        )
        val session = FakePdfSession(
            sizeList = List(20) { PdfPageSize(200, 100) },
            searchHits = listOf(hit(5)),
        )
        val vm = cropViewModel("b1", settings(), session, SyntheticCropSource())
        vm.awaitPhase(ReaderPhase.READY)
        vm.awaitState { it.highlights.size == 1 }
        vm.updatePosition(ReaderPosition(5, 0.3f))
        vm.setZoom(2.4f)
        vm.openSearch()
        vm.setSearchQuery("pdf")
        advanceTimeBy(ReaderViewModel.SEARCH_DEBOUNCE_MS + 1)
        runCurrent()
        vm.awaitState { !it.search.running && it.search.count == 1 }
        vm.jumpConsumed()
        vm.setCropMargins(true)
        awaitTrue { (vm.state.value.cropWindows.getOrNull(5)?.widthPt ?: 200) < 200 }

        vm.setCropMargins(false)

        val state = vm.state.value
        assertFalse(state.cropEnabled)
        assertTrue("windows disappear at once", state.cropWindows.isEmpty())
        assertEquals(ReaderPosition(5, 0.3f), state.position)
        assertEquals(2.4f, state.zoom)
        assertEquals(1, state.highlights.size)
        assertEquals("kept", state.highlights.single().textSnippet)
        assertEquals(1, state.search.count)
        assertEquals(0, state.search.current)
        assertEquals(ReaderJump(5, 0.3f), vm.jumps.value)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `first open of a scanned book offers crop once and remembers no thanks`() = runTest(dispatcher) {
        book("b1")
        val settingsRepo = settings()
        val source = SyntheticCropSource()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            source,
        )
        vm.awaitPhase(ReaderPhase.READY)
        awaitTrue { vm.state.value.cropSuggestionVisible }
        awaitReal { while ("b1" !in settingsRepo.cropPreferences.first().prompted) delay(10) }

        vm.answerCropSuggestion(false)

        assertFalse(vm.state.value.cropSuggestionVisible)
        assertFalse(vm.state.value.cropEnabled)
        awaitReal { while ("b1" !in settingsRepo.cropPreferences.first().disabled) delay(10) }

        val reopenedSource = SyntheticCropSource()
        val reopened = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            reopenedSource,
        )
        reopened.awaitPhase(ReaderPhase.READY)
        advanceTimeBy(300)
        runCurrent()
        assertFalse("the hint is shown only once per book", reopened.state.value.cropSuggestionVisible)
        assertTrue("no probe runs for an already answered book", reopenedSource.renders.isEmpty())
        assertFalse(reopened.state.value.cropEnabled)
    }

    @Test
    fun `turning on from the banner starts crop and remembers the choice`() = runTest(dispatcher) {
        book("b1")
        val settingsRepo = settings()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            SyntheticCropSource(),
        )
        vm.awaitPhase(ReaderPhase.READY)
        awaitTrue { vm.state.value.cropSuggestionVisible }

        vm.answerCropSuggestion(true)

        assertFalse(vm.state.value.cropSuggestionVisible)
        awaitTrue { vm.state.value.cropEnabled && vm.state.value.cropWindows.isNotEmpty() }
        awaitReal { while ("b1" !in settingsRepo.cropPreferences.first().enabled) delay(10) }
        assertTrue("Turn on is an explicit per-book choice", settingsRepo.cropPreferences.first().choice("b1") == true)
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `crop banner auto hides without becoming no thanks and stops after three opens`() = runTest(dispatcher) {
        book("b1")
        val settingsRepo = settings()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            SyntheticCropSource(),
            bannerAutoHideMs = ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS,
        )
        vm.awaitPhase(ReaderPhase.READY)
        awaitBannerVisible(vm)

        advanceTimeBy(ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS - 100)
        runCurrent()
        assertTrue("still visible just before the timeout", vm.state.value.cropSuggestionVisible)
        advanceTimeBy(200)
        runCurrent()
        assertFalse("the banner fades out untouched", vm.state.value.cropSuggestionVisible)
        assertFalse(vm.state.value.cropEnabled)
        awaitReal { while (settingsRepo.cropPreferences.first().promptCount("b1") != 1) delay(10) }
        val autoHidden = settingsRepo.cropPreferences.first()
        assertNull("auto-hide is not remembered as No thanks", autoHidden.choice("b1"))
        assertFalse("b1" in autoHidden.disabled)

        val vm2 = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            SyntheticCropSource(),
            bannerAutoHideMs = ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS,
        )
        vm2.awaitPhase(ReaderPhase.READY)
        awaitBannerVisible(vm2)
        advanceTimeBy(ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS + 200)
        runCurrent()
        assertFalse(vm2.state.value.cropSuggestionVisible)
        awaitReal { while (settingsRepo.cropPreferences.first().promptCount("b1") != 2) delay(10) }

        val vm3 = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            SyntheticCropSource(),
            bannerAutoHideMs = ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS,
        )
        vm3.awaitPhase(ReaderPhase.READY)
        awaitBannerVisible(vm3)
        advanceTimeBy(ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS + 200)
        runCurrent()
        assertFalse(vm3.state.value.cropSuggestionVisible)
        awaitReal { while (settingsRepo.cropPreferences.first().promptCount("b1") != 3) delay(10) }
        assertNull("none of the auto-hides became a choice", settingsRepo.cropPreferences.first().choice("b1"))

        val fourthSource = SyntheticCropSource()
        val vm4 = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            fourthSource,
        )
        vm4.awaitPhase(ReaderPhase.READY)
        advanceTimeBy(500)
        runCurrent()
        assertFalse("no hint on the fourth open", vm4.state.value.cropSuggestionVisible)
        assertTrue("no probe runs after the 3-open limit", fourthSource.renders.isEmpty())
    }

    @Test
    fun `crop banner auto hide timer pauses while touching and resumes`() = runTest(dispatcher) {
        book("b1")
        val settingsRepo = settings()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            SyntheticCropSource(),
            bannerAutoHideMs = ReaderViewModel.CROP_BANNER_AUTO_HIDE_MS,
        )
        vm.awaitPhase(ReaderPhase.READY)
        awaitBannerVisible(vm)

        advanceTimeBy(5_000)
        runCurrent()
        vm.setCropSuggestionInteracting(true)
        advanceTimeBy(20_000)
        runCurrent()
        assertTrue("timer is paused while touching/scrolling", vm.state.value.cropSuggestionVisible)

        vm.setCropSuggestionInteracting(false)
        advanceTimeBy(4_800)
        runCurrent()
        assertTrue("the remaining time resumes after release", vm.state.value.cropSuggestionVisible)
        advanceTimeBy(400)
        runCurrent()
        assertFalse("then the banner hides", vm.state.value.cropSuggestionVisible)
    }

    @Test
    fun `text based books never show the crop banner`() = runTest(dispatcher) {
        book("b1")
        val source = SyntheticCropSource()
        val session = FakePdfSession(
            sizeList = List(20) { PdfPageSize(200, 100) },
            pageTexts = List(20) { if (it == 0) "The quick brown fox" else "" },
        )
        val vm = cropViewModel("b1", settings(), session, source)
        vm.awaitPhase(ReaderPhase.READY)
        advanceTimeBy(500)
        runCurrent()

        assertFalse(vm.state.value.cropSuggestionVisible)
        assertTrue("a text PDF is never probed for scanned margins", source.renders.isEmpty())
    }

    @Test
    fun `global crop default opens new books cropped and per book choice wins`() = runTest(dispatcher) {
        val settingsRepo = settings()
        settingsRepo.setCropMarginsByDefault(true)
        book("b1")
        val source = SyntheticCropSource()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            source,
        )
        vm.awaitPhase(ReaderPhase.READY)
        awaitTrue { vm.state.value.cropEnabled && vm.state.value.cropWindows.isNotEmpty() }
        assertFalse("crop is already on, so no hint", vm.state.value.cropSuggestionVisible)

        vm.setCropMargins(false)
        awaitTrue { !vm.state.value.cropEnabled && vm.state.value.cropWindows.isEmpty() }
        awaitReal { while ("b1" !in settingsRepo.cropPreferences.first().disabled) delay(10) }
        advanceTimeBy(100)
        runCurrent()

        val reopenedSource = SyntheticCropSource()
        val reopened = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            reopenedSource,
        )
        reopened.awaitPhase(ReaderPhase.READY)
        advanceTimeBy(300)
        runCurrent()
        assertFalse("the book's own choice beats the global default", reopened.state.value.cropEnabled)
        assertTrue(reopened.state.value.cropWindows.isEmpty())
        assertFalse(reopened.state.value.cropSuggestionVisible)
        assertTrue("no probe for a book the user already turned off", reopenedSource.renders.isEmpty())

        book("b2")
        val vm2 = cropViewModel(
            "b2",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            SyntheticCropSource(),
        )
        vm2.awaitPhase(ReaderPhase.READY)
        awaitTrue { vm2.state.value.cropEnabled && vm2.state.value.cropWindows.isNotEmpty() }
        assertFalse(vm2.state.value.cropSuggestionVisible)
    }

    @Test
    fun `a per book crop choice on wins over the global default off`() = runTest(dispatcher) {
        val settingsRepo = settings()
        settingsRepo.setCropEnabled("b1", true)
        book("b1")
        val source = SyntheticCropSource()
        val vm = cropViewModel(
            "b1",
            settingsRepo,
            FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }),
            source,
        )
        vm.awaitPhase(ReaderPhase.READY)
        awaitTrue { vm.state.value.cropEnabled && vm.state.value.cropWindows.isNotEmpty() }
        assertFalse(vm.state.value.cropSuggestionVisible)
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `the pages on screen are pinned while analysis renders`() = runTest(dispatcher) {
        book("b1")
        val session = FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) })
        engine.outcomes += OpenOutcome.Opened(session)
        val source = SyntheticCropSource()
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { s, sizes -> PageRenderer(s, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(tmp.newFolder()),
            cropSourceFactory = { _ -> source },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)
        vm.setCropMargins(true)
        vm.setCropVisiblePages(setOf(3, 4))
        awaitTrue { source.renders.size >= 3 }

        assertEquals(
            "analysis pins exactly what the reader reports visible",
            true,
            session.pinCalls.any { it == setOf(3, 4) },
        )

        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `starting crop again stops the previous analyzer`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(6) { PdfPageSize(200, 100) }))
        val source = GatedCropSource()
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { s, sizes -> PageRenderer(s, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = null,
            cropSourceFactory = { _ -> source },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)

        vm.setCropMargins(true)
        awaitTrue { source.started.size >= 1 }
        vm.setCropMargins(true)
        awaitTrue { source.started.size >= 2 }
        source.gate.complete(Unit)
        awaitTrue { source.finished.size >= 6 }
        advanceTimeBy(300)
        runCurrent()

        assertEquals(
            "one analyzer is left: each page is analysed once",
            source.finished.toSet().size,
            source.finished.size,
        )
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }

    @Test
    fun `crop off emits a reanchor jump at the current position`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }))
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(tmp.newFolder()),
            cropSourceFactory = { _ -> SyntheticCropSource() },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)
        vm.updatePosition(ReaderPosition(7, 0.3f))

        vm.setCropMargins(false)

        assertEquals(ReaderJump(7, 0.3f), vm.jumps.value)
    }

    @Test
    fun `jumps stay full page fractions while crop is on`() = runTest(dispatcher) {
        book("b1")
        engine.outcomes += OpenOutcome.Opened(FakePdfSession(sizeList = List(20) { PdfPageSize(200, 100) }))
        val vm = ReaderViewModel(
            initialBookId = "b1",
            externalUri = null,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
            cropCache = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(tmp.newFolder()),
            cropSourceFactory = { _ -> SyntheticCropSource() },
        ).also { created -> store.put(created, created) }
        vm.awaitPhase(ReaderPhase.READY)
        vm.setCropMargins(true)
        awaitTrue { vm.state.value.cropWindows.isNotEmpty() }
        advanceTimeBy(300)
        runCurrent()
        vm.jumpConsumed()

        // The reader converts to item pixels at the list boundary (ContinuousLayout); the
        // ViewModel must hand out the stored fraction untouched, whatever the windows are.
        vm.jumpTo(9, 0.62f)
        assertEquals(ReaderJump(9, 0.62f), vm.jumps.value)

        vm.updatePosition(ReaderPosition(4, 0.8f))
        assertEquals(ReaderPosition(4, 0.8f), vm.state.value.position)

        // Leave the analyzer stopped (see the deferral test above).
        vm.setCropMargins(false)
        advanceTimeBy(100)
        runCurrent()
    }
}

/** SAF gateway fake for the reader relink test: always readable, grants are recorded. */
private class ReaderRelinkSaf : SafGateway {
    override fun persistPermission(uri: String) = Unit

    override suspend fun fileMeta(uri: String): SafFileMeta = SafFileMeta(uri.substringAfterLast('/'), 8)

    override suspend fun isReadable(uri: String): Boolean = true

    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray = ByteArray(8)
}

private class ReaderRelinkFingerprints(private val values: Map<String, String?>) : Fingerprinter {
    override suspend fun fingerprint(uri: String): String? = values[uri]
}

private class ReaderRelinkPdf : PdfInspector {
    override suspend fun inspect(uri: String): PdfInspection = PdfInspection.Ok(5, null)

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap = TestBitmaps.anyCover
}

private class ReaderRelinkCovers : CoverStore {
    override fun save(bookId: String, cover: Bitmap): String? = "covers/$bookId.jpg"

    override fun load(path: String): Bitmap? = null

    override fun delete(bookId: String) = Unit
}

/** Records thumb writes without touching bitmap pixels (the stubbed jar has none). */
private class FakePageThumbStore : PageThumbStore {
    override val maxEdgePx: Int = 480

    val saves = mutableListOf<String>()
    val deleted = mutableListOf<String>()

    override fun pathFor(bookId: String): String = "page-thumbs/$bookId.jpg"

    override fun save(bookId: String, thumb: Bitmap): String? {
        saves += bookId
        return pathFor(bookId)
    }

    override fun delete(bookId: String) {
        deleted += bookId
    }
}

/**
 * Crop source over synthetic pages (M4-T3): each page is a text-block scan whose box the
 * real detector finds deterministically.
 */
private class SyntheticCropSource : com.qomarhsn.pdfshelf.core.pdf.crop.CropSource {
    val renders = mutableListOf<Int>()

    override suspend fun gray(index: Int, longEdge: Int): com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage? {
        renders += index
        val img = com.qomarhsn.pdfshelf.core.pdf.crop.GrayImage(200, 300).also { it.fill(1f) }
        SyntheticPages.textBlock(img, left = 40, top = 60, right = 120, bottom = 210)
        return com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage(img.data, img.width, img.height)
    }
}

/** Crop source that never yields a page: keeps non-crop tests free of probe renders. */
private object NullCropSource : com.qomarhsn.pdfshelf.core.pdf.crop.CropSource {
    override suspend fun gray(index: Int, longEdge: Int): com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage? = null
}

/** Lets selected pages past immediately and holds the rest until [release] completes. */
private class GatedPagesCropSource(private val blocked: Set<Int>) : com.qomarhsn.pdfshelf.core.pdf.crop.CropSource {
    val release = kotlinx.coroutines.CompletableDeferred<Unit>()
    val started = java.util.Collections.synchronizedList(mutableListOf<Int>())
    val finished = java.util.Collections.synchronizedList(mutableListOf<Int>())

    override suspend fun gray(index: Int, longEdge: Int): com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage? {
        started += index
        if (index in blocked) release.await()
        finished += index
        val img = com.qomarhsn.pdfshelf.core.pdf.crop.GrayImage(200, 300).also { it.fill(1f) }
        SyntheticPages.textBlock(img, left = 40, top = 60, right = 120, bottom = 210)
        return com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage(img.data, img.width, img.height)
    }
}

/** Holds every analysis render on [gate] so a test decides when the analyzers may proceed. */
private class GatedCropSource : com.qomarhsn.pdfshelf.core.pdf.crop.CropSource {
    val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
    val started = java.util.Collections.synchronizedList(mutableListOf<Int>())
    val finished = java.util.Collections.synchronizedList(mutableListOf<Int>())

    override suspend fun gray(index: Int, longEdge: Int): com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage? {
        started += index
        gate.await()
        finished += index
        val img = com.qomarhsn.pdfshelf.core.pdf.crop.GrayImage(200, 300).also { it.fill(1f) }
        SyntheticPages.textBlock(img, left = 40, top = 60, right = 120, bottom = 210)
        return com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage(img.data, img.width, img.height)
    }
}
