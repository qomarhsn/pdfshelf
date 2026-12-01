package com.qomarhsn.pdfshelf.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.qomarhsn.pdfshelf.PdfshelfApplication
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.feature.library.AddBooksUseCase
import com.qomarhsn.pdfshelf.feature.library.AddResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Reader screen state (PRD F5, F8, F9). Owns the open [PdfSession] and its renderer, restores
 * and saves the reading position (debounced, plus on stop and on clear), keeps zoom/fit/night
 * across rotation, and drives bookmarks. State flows down, events up; no business logic in
 * composables. Passwords live only in [lastPassword] for the lifetime of the screen.
 */
class ReaderViewModel(
    private val initialBookId: String?,
    private val externalUri: String?,
    private val repository: ReaderRepository,
    private val settings: SettingsRepository,
    private val addBooks: AddBooksUseCase?,
    private val appScope: CoroutineScope,
    private val rendererFactory: RendererFactory = RendererFactory.Default,
    private val saveDebounceMs: Long = SAVE_DEBOUNCE_MS,
) : ViewModel() {

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val _renderer = MutableStateFlow<PageRenderer?>(null)
    val renderer: StateFlow<PageRenderer?> = _renderer.asStateFlow()

    private val _jumps = MutableStateFlow<ReaderJump?>(null)
    val jumps: StateFlow<ReaderJump?> = _jumps.asStateFlow()

    /** The library row positions are saved to; null until an external document is adopted. */
    private val currentBookId = MutableStateFlow(initialBookId)
    private val pendingSave = MutableStateFlow<ReaderPosition?>(null)
    private var lastSaved: ReaderPosition? = null
    private var session: PdfSession? = null
    private var openJob: Job? = null
    private var lastPassword: String? = null
    private var trueBlackSeeded = false

    init {
        openJob = viewModelScope.launch { load(password = null) }
        viewModelScope.launch {
            currentBookId
                .filterNotNull()
                .flatMapLatest { repository.observeBookmarks(it) }
                .catch { emit(emptyList()) }
                .collect { list -> _state.update { it.copy(bookmarks = list) } }
        }
        viewModelScope.launch {
            settings.settings.collect { user ->
                // AMOLED seeds the true-black toggle once; afterwards the panel owns it.
                val seedBlack = user.amoled && !trueBlackSeeded
                trueBlackSeeded = true
                _state.update {
                    it.copy(keepScreenOn = user.keepScreenOn, trueBlack = it.trueBlack || seedBlack)
                }
            }
        }
        viewModelScope.launch {
            pendingSave
                .filterNotNull()
                .distinctUntilChanged()
                .debounce(saveDebounceMs)
                .collect { saveNow(it) }
        }
    }

    private suspend fun load(password: String?) {
        val book = currentBookId.value?.let { repository.book(it) }
        val uri = book?.uri ?: externalUri
        if (uri == null) {
            _state.update { it.copy(phase = ReaderPhase.MISSING, title = book?.title.orEmpty()) }
            return
        }
        _state.update {
            it.copy(
                phase = if (password == null && it.phase != ReaderPhase.PASSWORD) ReaderPhase.LOADING else ReaderPhase.PASSWORD,
                wrongPassword = false,
                title = book?.title ?: it.title.ifEmpty { repository.displayName(uri) },
            )
        }
        when (val outcome = repository.open(uri, password)) {
            is OpenOutcome.Opened -> {
                lastPassword = password
                adoptSession(outcome.session, book, uri)
            }
            OpenOutcome.PasswordRequired -> _state.update {
                it.copy(phase = ReaderPhase.PASSWORD, wrongPassword = password != null)
            }
            OpenOutcome.Missing -> _state.update { it.copy(phase = ReaderPhase.MISSING) }
            OpenOutcome.Corrupt -> _state.update { it.copy(phase = ReaderPhase.CORRUPT) }
        }
    }

    private suspend fun adoptSession(opened: PdfSession, book: BookEntity?, uri: String) {
        val previous = session
        session = opened
        val sizes = opened.pageSizes()
        val outline = opened.outline()
        val user = settings.settings.first()
        val restored = book?.let { ReaderPosition(it.lastPage, it.lastOffset).clamped(opened.pageCount) }
            ?: ReaderPosition(0, 0f)
        _renderer.value?.clear()
        val renderer = rendererFactory.create(opened, sizes)
        _renderer.value = renderer
        trueBlackSeeded = true
        _state.update {
            it.copy(
                phase = ReaderPhase.READY,
                title = book?.title ?: repository.displayName(uri),
                inLibrary = book != null,
                pageCount = opened.pageCount,
                pageSizes = sizes,
                outline = outline,
                position = restored,
                mode = book?.readingMode?.toReadingMode() ?: user.defaultReadingMode,
                zoom = 1f,
                pageZoom = emptyMap(),
                trueBlack = user.amoled,
                wrongPassword = false,
            )
        }
        _jumps.value = ReaderJump(restored.page, restored.offset)
        if (book != null) {
            repository.touchOpened(book.id)
            lastSaved = restored
        }
        previous?.let { old -> appScope.launch { old.close() } }
    }

    // ---- Opening -----------------------------------------------------------------

    fun submitPassword(password: String) {
        openJob?.cancel()
        openJob = viewModelScope.launch { load(password) }
    }

    fun retryOpen() {
        openJob?.cancel()
        openJob = viewModelScope.launch { load(lastPassword) }
    }

    /** Adds the external document to the library (or adopts the existing row for it). */
    fun addToLibrary() {
        val uri = externalUri ?: return
        val useCase = addBooks ?: return
        if (_state.value.inLibrary || _state.value.libraryAdd == LibraryAdd.ADDING) return
        _state.update { it.copy(libraryAdd = LibraryAdd.ADDING) }
        viewModelScope.launch {
            val adoptedId = when (val result = useCase.add(listOf(uri), categoryId = null).firstOrNull()) {
                is AddResult.Added -> result.book.id
                is AddResult.Duplicate -> result.existing.id
                is AddResult.Failed -> null
                null -> null
            }
            if (adoptedId == null) {
                _state.update { it.copy(libraryAdd = LibraryAdd.FAILED) }
            } else {
                adoptLibraryBook(adoptedId)
                _state.update { it.copy(libraryAdd = LibraryAdd.ADDED) }
            }
        }
    }

    /** Switches position saves and bookmarks to a library row (after add, or in tests). */
    fun adoptLibraryBook(bookId: String) {
        currentBookId.value = bookId
        lastSaved = null
        _state.update { it.copy(inLibrary = true) }
    }

    // ---- Position (PRD F5) --------------------------------------------------------

    fun updatePosition(position: ReaderPosition) {
        _state.update { it.copy(position = position) }
        pendingSave.value = position
    }

    /** Writes the pending position right away (on stop and on clear); unchanged values are skipped. */
    fun flush() {
        val position = pendingSave.value ?: return
        if (position == lastSaved) return
        val bookId = currentBookId.value ?: return
        lastSaved = position
        appScope.launch { repository.savePosition(bookId, position) }
    }

    private suspend fun saveNow(position: ReaderPosition) {
        val bookId = currentBookId.value ?: return
        lastSaved = position
        repository.savePosition(bookId, position)
    }

    fun jumpTo(page: Int) {
        _jumps.value = ReaderJump(page.coerceIn(0, (_state.value.pageCount - 1).coerceAtLeast(0)), 0f)
    }

    fun jumpConsumed() {
        _jumps.value = null
    }

    // ---- Display (PRD F5) ----------------------------------------------------------

    /** Continuous-mode zoom (1..5). */
    fun setZoom(zoom: Float) = _state.update { it.copy(zoom = ZoomMath.clamp(zoom)) }

    /** Paged mode keeps a zoom per page so neighbours are not dragged along. */
    fun setPageZoom(page: Int, zoom: Float) =
        _state.update { it.copy(pageZoom = it.pageZoom + (page to ZoomMath.clamp(zoom))) }

    fun setMode(mode: ReadingMode) {
        _state.update { it.copy(mode = mode) }
        currentBookId.value?.let { id -> viewModelScope.launch { repository.setReadingMode(id, mode) } }
    }

    fun setFit(fit: PageFit) = _state.update { it.copy(fit = fit) }

    fun setNight(enabled: Boolean) = _state.update { it.copy(night = enabled) }

    fun setTrueBlack(enabled: Boolean) = _state.update { it.copy(trueBlack = enabled) }

    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { settings.setKeepScreenOn(enabled) }

    // ---- Chrome and sheets ----------------------------------------------------------

    fun toggleChrome() = _state.update { it.copy(chromeVisible = !it.chromeVisible) }

    fun setChrome(visible: Boolean) = _state.update { it.copy(chromeVisible = visible) }

    fun openSheet(sheet: ReaderSheet?) = _state.update { it.copy(sheet = sheet) }

    // ---- Bookmarks (PRD F8) ----------------------------------------------------------

    fun toggleBookmark() {
        val bookId = currentBookId.value ?: return
        val page = _state.value.currentPage
        viewModelScope.launch { repository.toggleBookmark(bookId, page) }
    }

    fun setBookmarkLabel(id: String, label: String?) = viewModelScope.launch { repository.setBookmarkLabel(id, label) }

    fun deleteBookmark(id: String) = viewModelScope.launch { repository.deleteBookmark(id) }

    fun openBookmarkEditor(bookmark: com.qomarhsn.pdfshelf.core.database.BookmarkEntity) =
        _state.update { it.copy(editingBookmarkId = bookmark.id) }

    fun closeBookmarkEditor() = _state.update { it.copy(editingBookmarkId = null) }

    override fun onCleared() {
        flush()
        val open = session
        session = null
        _renderer.value?.clear()
        _renderer.value = null
        if (open != null) {
            appScope.launch { open.close() }
        }
    }

    companion object {
        const val SAVE_DEBOUNCE_MS = 1_000L

        private fun String.toReadingMode(): ReadingMode? =
            ReadingMode.entries.firstOrNull { it.name == this }

        fun factory(bookId: String?, uri: String?): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PdfshelfApplication
                val container = app.container
                ReaderViewModel(
                    initialBookId = bookId,
                    externalUri = uri,
                    repository = ReaderRepository(
                        books = container.database.bookDao(),
                        bookmarks = container.database.bookmarkDao(),
                        engine = container.pdfEngine,
                        saf = container.safClient,
                    ),
                    settings = container.settingsRepository,
                    addBooks = container.addBooks,
                    appScope = container.applicationScope,
                )
            }
        }
    }
}
