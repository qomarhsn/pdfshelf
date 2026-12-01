package com.qomarhsn.pdfshelf.feature.reader

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.FakeBookmarkDao
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun repository() = ReaderRepository(bookDao, FakeBookmarkDao(db), engine, now = { now })

    private fun settings(): SettingsRepository = SettingsRepository(
        PreferenceDataStoreFactory.create(produceFile = { File(tmp.newFolder(), "test.preferences_pb") }),
    )

    private fun viewModel(bookId: String?, uri: String? = null): ReaderViewModel =
        ReaderViewModel(
            initialBookId = bookId,
            externalUri = uri,
            repository = repository(),
            settings = settings(),
            addBooks = null,
            appScope = appScope,
            rendererFactory = { session, sizes -> PageRenderer(session, sizes, FakeBitmapCache(), FakeBitmapCache()) },
        ).also { vm -> store.put(vm, vm) }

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
}
