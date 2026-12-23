package com.qomarhsn.pdfshelf.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.qomarhsn.pdfshelf.PdfshelfApplication
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.HighlightRects
import com.qomarhsn.pdfshelf.core.common.MemoryLevel
import com.qomarhsn.pdfshelf.core.common.MemoryPressure
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PageThumbFiles
import com.qomarhsn.pdfshelf.core.pdf.PageThumbStore
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import com.qomarhsn.pdfshelf.feature.library.AddBooksUseCase
import com.qomarhsn.pdfshelf.feature.library.AddResult
import com.qomarhsn.pdfshelf.feature.books.BookQuery
import com.qomarhsn.pdfshelf.feature.library.RelinkFailure
import com.qomarhsn.pdfshelf.feature.library.RelinkNotice
import com.qomarhsn.pdfshelf.feature.library.RelinkResult
import com.qomarhsn.pdfshelf.feature.library.RelinkUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.withIndex
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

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
    private val relinkUseCase: RelinkUseCase? = null,
    private val rendererFactory: RendererFactory = RendererFactory.Default,
    private val saveDebounceMs: Long = SAVE_DEBOUNCE_MS,
    /** How long the crop suggestion banner waits untouched before auto-hiding. */
    private val cropBannerAutoHideMs: Long = CROP_BANNER_AUTO_HIDE_MS,
    /**
     * Shelf the reader was opened from (a Category screen passes its id), which pins the
     * prev/next book lookup; other origins fall back to the book's first membership.
     */
    private val initialCategoryId: String? = null,
    /** Current-page thumb cache (user-approved UI-6); null in tests that do not use it. */
    private val pageThumbs: PageThumbStore? = null,
    /** Crop-margin cache (M4); null in tests that do not use crop. */
    private val cropCache: com.qomarhsn.pdfshelf.core.pdf.crop.CropCache? = null,
    /** Where analysis pages come from; injectable so tests use synthetic pages. */
    private val cropSourceFactory: (PdfSession) -> com.qomarhsn.pdfshelf.core.pdf.crop.CropSource =
        { session -> com.qomarhsn.pdfshelf.core.pdf.crop.PdfiumCropSource(session) },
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
    private var searchJob: Job? = null

    /** Crop-margin analysis for the open book (M4); null while crop is off. */
    private var cropAnalyzer: com.qomarhsn.pdfshelf.core.pdf.crop.CropAnalyzer? = null
    private var cropJob: Job? = null
    private val cropResults = MutableStateFlow<Map<Int, com.qomarhsn.pdfshelf.core.pdf.crop.CropResult>>(emptyMap())
    private var cropVisiblePages: Set<Int> = emptySet()
    private var cropProbeJob: Job? = null
    private var cropBannerJob: Job? = null
    private var cropBannerRemainingMs = 0L
    private var cropBannerTouching = false
    /** An explicit toggle ON lets the next planned windows apply to pages already on screen. */
    private var applyCropToVisible = false

    /** Reattach a missing book to a picked file and open it again (PRD F3). */
    fun relink(uri: String) {
        val bookId = currentBookId.value ?: return
        val useCase = relinkUseCase ?: return
        viewModelScope.launch {
            val result = try {
                useCase.relink(bookId, uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RelinkResult.Rejected(RelinkFailure.UNREADABLE_FILE)
            }
            when (result) {
                RelinkResult.Relinked -> {
                    _state.update { it.copy(relinkNotice = RelinkNotice.RELINKED) }
                    openJob?.cancel()
                    openJob = viewModelScope.launch { load(password = null) }
                }
                is RelinkResult.Rejected -> _state.update {
                    it.copy(
                        relinkNotice = when (result.reason) {
                            RelinkFailure.UNREADABLE_FILE -> RelinkNotice.UNREADABLE_FILE
                            RelinkFailure.DIFFERENT_FILE -> RelinkNotice.DIFFERENT_FILE
                            RelinkFailure.ALREADY_IN_LIBRARY -> RelinkNotice.ALREADY_IN_LIBRARY
                            RelinkFailure.BOOK_MISSING -> RelinkNotice.BOOK_MISSING
                        },
                    )
                }
            }
        }
    }

    fun relinkNoticeShown() {
        _state.update { it.copy(relinkNotice = null) }
    }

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
            currentBookId
                .filterNotNull()
                .flatMapLatest { repository.observeHighlights(it) }
                .catch { emit(emptyList()) }
                .collect { list -> _state.update { it.copy(highlights = list) } }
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
        // Prev/next book (user-approved UI-5): the neighbours of the open book within its
        // category, ordered exactly like the Books screen (the user's current sort). The
        // category is the route's when the book is still a member of it, else the book's
        // first membership in the DAO's (name) order — the documented default.
        viewModelScope.launch {
            currentBookId
                .filterNotNull()
                .flatMapLatest { bookId ->
                    combine(
                        repository.observeCategoriesForBook(bookId),
                        settings.settings,
                    ) { memberships, user ->
                        val chosen = initialCategoryId
                            ?.takeIf { id -> memberships.any { it.id == id } }
                            ?: memberships.firstOrNull()?.id
                        // Only a category or sort change may restart the books flow, not an
                        // unrelated settings write.
                        user.librarySort to chosen
                    }
                        .distinctUntilChanged()
                        .flatMapLatest { (sort, chosen) ->
                            val books = chosen
                                ?.let { repository.observeBooksInCategory(it) }
                                ?: flowOf(emptyList())
                            books.map { BookQuery.sorted(it, sort) }
                        }
                        .combine(currentBookId) { ordered, current ->
                            ReaderSiblings.locate(current, ordered)
                        }
                }
                .catch { emit(null to null) }
                .collect { (prev, next) ->
                    _state.update { it.copy(prevBook = prev, nextBook = next) }
                }
        }
        // M8: when the system asks for memory (UI hidden, device running low) the page and tile
        // caches are dropped; visible pages keep their own bitmap references and re-render on
        // the next visit, so nothing the user is looking at blinks out.
        viewModelScope.launch {
            MemoryPressure.levels.collect { if (it != MemoryLevel.NONE) _renderer.value?.clear() }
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
                coverPath = book?.coverPath,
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
            OpenOutcome.TooLarge -> _state.update { it.copy(phase = ReaderPhase.TOO_LARGE) }
        }
    }

    private suspend fun adoptSession(opened: PdfSession, book: BookEntity?, uri: String) {
        val previous = session
        session = opened
        cropProbeJob?.cancel()
        cropProbeJob = null
        cancelCropBannerAutoHide()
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
                selection = null,
                search = SearchState(),
                editingHighlightId = null,
                cropWindows = emptyList(),
                cropSuggestionVisible = false,
            )
        }
        searchJob?.cancel()
        _jumps.value = ReaderJump(restored.page, restored.offset)
        if (book != null) {
            repository.touchOpened(book.id)
            lastSaved = restored
        }
        // Crop margins (M4): a per-book choice wins, otherwise the global default applies.
        // A hit seeds the analyzer from the cache so pages skip straight to their windows.
        val cropPrefs = settings.cropPreferences.first()
        val cropChoice = book?.let { cropPrefs.choice(it.id) }
        val cropWanted = book != null && (cropChoice ?: user.cropMarginsByDefault)
        _state.update { it.copy(cropEnabled = cropWanted) }
        if (cropWanted && book != null) {
            applyCropToVisible = true
            startCrop(book.id)
        } else if (
            book != null &&
            cropChoice == null &&
            !user.cropMarginsByDefault &&
            cropPrefs.promptCount(book.id) < com.qomarhsn.pdfshelf.core.datastore.CropBookPreferences.MAX_PROMPT_OPENS
        ) {
            cropProbeJob = viewModelScope.launch { probeCropSuggestion(book.id, opened, restored.page) }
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
        cropAnalyzer?.prioritize(position.page)
    }

    /** Writes the pending position right away (on stop and on clear); unchanged values are skipped. */
    fun flush() {
        val position = pendingSave.value ?: return
        if (position == lastSaved) return
        val bookId = currentBookId.value ?: return
        lastSaved = position
        appScope.launch { repository.savePosition(bookId, position) }
    }

    // ---- Page thumbnails (user-approved UI-6) ----------------------------------------

    private var thumbJob: Job? = null

    /**
     * Coalesced thumb refresh: a new render cancels the previous one, and the whole thing only
     * runs when a position is persisted (debounced), never per page flip. The card falls back
     * to the cover while the file is missing.
     */
    private fun scheduleThumbRender(bookId: String, position: ReaderPosition) {
        val store = pageThumbs ?: return
        val open = session ?: return
        thumbJob?.cancel()
        thumbJob = viewModelScope.launch {
            renderThumb(open, store, bookId, position)
        }
    }

    private suspend fun renderThumb(open: PdfSession, store: PageThumbStore, bookId: String, position: ReaderPosition) {
        try {
            val size = _state.value.pageSizes.getOrNull(position.page) ?: return
            val bounds = PageThumbFiles.scaledSize(size.widthPt, size.heightPt, store.maxEdgePx) ?: return
            val bitmap = open.render(position.page, bounds.first, bounds.second)
            store.save(bookId, bitmap)
            bitmap.recycle()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The thumb is decoration; the library card keeps showing the cover.
        }
    }

    private suspend fun saveNow(position: ReaderPosition) {
        val bookId = currentBookId.value ?: return
        lastSaved = position
        repository.savePosition(bookId, position)
        scheduleThumbRender(bookId, position)
    }

    fun jumpTo(page: Int) = jumpTo(page, 0f)

    /** Scrolls to [page] with [offset] (fraction of the page height) near the top. */
    fun jumpTo(page: Int, offset: Float) {
        _jumps.value = ReaderJump(
            page = page.coerceIn(0, (_state.value.pageCount - 1).coerceAtLeast(0)),
            offset = offset.coerceIn(0f, 1f),
        )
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

    // ---- Crop margins (M4) ----------------------------------------------------------

    /**
     * The Display-sheet switch (SPEC Reader integration): persists per book, starts or stops
     * the analysis, and on off re-anchors the reader at the current full-page position so
     * toggling keeps the same place in the book. Turning crop on applies to the current page
     * as soon as its window is planned instead of waiting for it to scroll off screen.
     * Library books only — a URI document has no book row to persist the choice.
     */
    fun setCropMargins(enabled: Boolean) {
        val bookId = currentBookId.value ?: return
        cropProbeJob?.cancel()
        cropProbeJob = null
        cancelCropBannerAutoHide()
        _state.update { it.copy(cropEnabled = enabled, cropSuggestionVisible = false) }
        viewModelScope.launch { settings.setCropEnabled(bookId, enabled) }
        if (enabled) {
            applyCropToVisible = true
            startCrop(bookId)
        } else {
            applyCropToVisible = false
            stopCrop(reanchor = true)
        }
    }

    /** Answer the first-open scanned-book hint; both answers become the book's own choice. */
    fun answerCropSuggestion(enable: Boolean) {
        cropProbeJob?.cancel()
        cropProbeJob = null
        cancelCropBannerAutoHide()
        _state.update { it.copy(cropSuggestionVisible = false) }
        setCropMargins(enable)
    }

    /**
     * Reports touches/scrolls on the reader: the banner's auto-hide timer pauses while the
     * user is interacting and resumes with the remaining time afterwards.
     */
    fun setCropSuggestionInteracting(interacting: Boolean) {
        if (!_state.value.cropSuggestionVisible || cropBannerTouching == interacting) return
        cropBannerTouching = interacting
        if (interacting) {
            cropBannerJob?.cancel()
            cropBannerJob = null
        } else {
            scheduleCropBannerAutoHide()
        }
    }

    private fun startCropBannerAutoHide() {
        cropBannerJob?.cancel()
        cropBannerJob = null
        cropBannerTouching = false
        cropBannerRemainingMs = cropBannerAutoHideMs
        scheduleCropBannerAutoHide()
    }

    private fun scheduleCropBannerAutoHide() {
        cropBannerJob?.cancel()
        if (
            !_state.value.cropSuggestionVisible ||
            cropBannerTouching ||
            cropBannerRemainingMs <= 0L
        ) {
            return
        }
        cropBannerJob = viewModelScope.launch {
            while (cropBannerRemainingMs > 0L && !cropBannerTouching) {
                val step = minOf(cropBannerRemainingMs, CROP_BANNER_TICK_MS)
                delay(step)
                cropBannerRemainingMs -= step
            }
            if (!cropBannerTouching && cropBannerRemainingMs <= 0L) {
                _state.update { it.copy(cropSuggestionVisible = false) }
                cropBannerJob = null
            }
        }
    }

    private fun cancelCropBannerAutoHide() {
        cropBannerJob?.cancel()
        cropBannerJob = null
        cropBannerTouching = false
        cropBannerRemainingMs = 0L
    }

    /** Shows the hint once for a scanned image-only library book with big margins. */
    private suspend fun probeCropSuggestion(bookId: String, open: PdfSession, currentPage: Int) {
        val hasText = try {
            hasTextLayer(open, currentPage)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return
        }
        if (hasText) return
        val source = cropSourceFactory(open)
        val gate = _renderer.value?.renderGate
        val gray = try {
            val render: suspend () -> com.qomarhsn.pdfshelf.core.pdf.crop.GrayPage? = {
                source.gray(currentPage, com.qomarhsn.pdfshelf.core.pdf.crop.ContentDetector.LONG_EDGE_TARGET)
            }
            if (gate != null) gate.visible { render() } else render()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return
        } catch (_: OutOfMemoryError) {
            return
        } ?: return
        val detection = try {
            com.qomarhsn.pdfshelf.core.pdf.crop.ContentDetector.detect(gray.data, gray.width, gray.height)
        } catch (_: OutOfMemoryError) {
            return
        } catch (_: Exception) {
            return
        }
        if (currentBookId.value != bookId) return
        val user = settings.settings.first()
        val prefs = settings.cropPreferences.first()
        val show = CropSuggestion.shouldShow(
            hasText = false,
            detection = detection,
            inLibrary = true,
            promptCount = prefs.promptCount(bookId),
            choice = prefs.choice(bookId),
            defaultEnabled = user.cropMarginsByDefault,
        ) && !_state.value.cropEnabled
        if (!show) return
        settings.recordCropPrompt(bookId)
        if (currentBookId.value == bookId && !_state.value.cropEnabled) {
            _state.update { it.copy(cropSuggestionVisible = true) }
            startCropBannerAutoHide()
        }
    }

    private suspend fun hasTextLayer(open: PdfSession, currentPage: Int): Boolean {
        val count = open.pageCount
        if (count <= 0) return false
        val samples = listOf(currentPage, 0, currentPage + 1, currentPage - 1)
            .map { it.coerceIn(0, count - 1) }
            .distinct()
        return samples.any { page ->
            try {
                open.text(page).isNotBlank()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }
    }

    /** The pages currently composed on screen (readers report them): they are pinned and
     *  their boxes never change while visible (SPEC: resolve before first draw). */
    fun setCropVisiblePages(pages: Set<Int>) {
        if (pages == cropVisiblePages) return
        cropVisiblePages = pages
        cropAnalyzer?.visiblePages(pages)
        rebuildCropWindows()
    }

    private fun startCrop(bookId: String) {
        val open = session ?: return
        val sizes = _state.value.pageSizes
        if (sizes.isEmpty()) return
        cropJob?.cancel()
        // The worker lives in viewModelScope, not in the job: a previous analyzer must be
        // stopped explicitly or it keeps rendering (possibly a closed session) beside this one.
        cropAnalyzer?.stop()
        cropAnalyzer = null
        cropResults.value = emptyMap()
        cropJob = viewModelScope.launch {
            val analyzer = com.qomarhsn.pdfshelf.core.pdf.crop.CropAnalyzer(
                source = cropSourceFactory(open),
                scope = viewModelScope,
                gate = _renderer.value?.renderGate ?: com.qomarhsn.pdfshelf.core.pdf.crop.RenderGate(),
                pin = { visible -> open.pinPages(visible) },
            )
            cropAnalyzer = analyzer
            // Pages reported before this coroutine ran would otherwise never be pinned.
            analyzer.visiblePages(cropVisiblePages)
            val cache = cropCache
            val fingerprint = if (cache != null) repository.book(bookId)?.fingerprint else null
            if (cache != null && fingerprint != null) {
                cache.load(bookId, fingerprint)?.let { cached ->
                    val seeded = cache.toResults(cached).associateBy { it.page }
                    // Seed BEFORE start: cached pages enter the analyzer's results, so
                    // its queue skips them and the windows come straight from the cache.
                    analyzer.seed(seeded)
                    cropResults.value = seeded
                    rebuildCropWindows()
                }
            }
            launch {
                analyzer.results.collect { results ->
                    cropResults.value = results
                    rebuildCropWindows()
                    // Planning is linear in the page count and runs here, on the main thread:
                    // results that land meanwhile conflate into the next pass instead of
                    // re-planning a 5000-page book for every single page.
                    delay(CROP_REPLAN_INTERVAL_MS)
                }
            }
            if (cache != null && fingerprint != null) {
                // Persist what has been analysed (SPEC "Cache"): without this every open
                // re-analysed the whole book. Written as results stream in (closing the book
                // mid-way keeps the pages done), at most every CROP_SAVE_INTERVAL_MS, and once
                // more at the end.
                launch {
                    var savedCount = analyzer.results.value.size
                    analyzer.results.collect { results ->
                        if (results.size != savedCount) {
                            savedCount = results.size
                            val list = results.values.sortedBy { it.page }
                            val width = com.qomarhsn.pdfshelf.core.pdf.crop.CropPlanner.bookWidth(list, sizes)
                            withContext(Dispatchers.IO) {
                                cache.save(bookId, cache.toDto(list, fingerprint, width))
                            }
                        }
                        // Results that land meanwhile conflate into the next write. No timer
                        // runs while analysis is idle.
                        delay(CROP_SAVE_INTERVAL_MS)
                    }
                }
            }
            analyzer.start(pageCount = sizes.size)
            analyzer.prioritize(_state.value.currentPage)
        }
    }

    private fun stopCrop(reanchor: Boolean) {
        applyCropToVisible = false
        cropJob?.cancel()
        cropJob = null
        cropAnalyzer?.stop()
        cropAnalyzer = null
        cropResults.value = emptyMap()
        rebuildCropWindows()
        if (reanchor) {
            val position = _state.value.position
            _jumps.value = ReaderJump(position.page, position.offset)
        }
    }

    /**
     * Windows from everything analysed so far. Pages the reader reports visible keep their
     * current window (or the whole-page fallback) until they leave the screen — a box never
     * changes under a drawn page (SPEC: never change a box that is already on screen, no
     * scroll jumps from late results).
     */
    private fun rebuildCropWindows() {
        val sizes = _state.value.pageSizes
        if (sizes.isEmpty()) return
        val previous = _state.value.cropWindows
        val windows = com.qomarhsn.pdfshelf.core.pdf.crop.CropPlanner
            .windows(cropResults.value.values.toList(), sizes)
            .toMutableList()
        val applyToVisible = applyCropToVisible && windows.isNotEmpty()
        if (applyToVisible) applyCropToVisible = false
        if (!applyToVisible) {
            for (page in cropVisiblePages) {
                if (page >= windows.size) continue
                windows[page] = previous.getOrNull(page) ?: CropWindow(
                    page = page,
                    region = com.qomarhsn.pdfshelf.core.pdf.PageRect(0f, 0f, 1f, 1f),
                    widthPt = sizes[page].widthPt,
                    heightPt = sizes[page].heightPt,
                    content = com.qomarhsn.pdfshelf.core.pdf.PageRect(0f, 0f, 1f, 1f),
                )
            }
        }
        _state.update { it.copy(cropWindows = windows) }
    }

    // ---- Chrome and sheets ----------------------------------------------------------

    fun toggleChrome() = _state.update { it.copy(chromeVisible = !it.chromeVisible) }

    fun setChrome(visible: Boolean) = _state.update { it.copy(chromeVisible = visible) }

    fun openSheet(sheet: ReaderSheet?) = _state.update {
        val tab = when (sheet) {
            ReaderSheet.BOOKMARKS -> ContentsTab.BOOKMARKS
            ReaderSheet.CONTENTS -> if (it.hasOutline) ContentsTab.CONTENTS else ContentsTab.BOOKMARKS
            else -> it.contentsTab
        }
        it.copy(sheet = sheet, contentsTab = tab)
    }

    fun setContentsTab(tab: ContentsTab) = _state.update { it.copy(contentsTab = tab) }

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

    // ---- Search (PRD F6) ------------------------------------------------------------

    fun openSearch() = _state.update {
        it.copy(search = it.search.copy(open = true), chromeVisible = true, sheet = null)
    }

    /** Closing the field drops the results and stops a running PDFium search. */
    fun closeSearch() {
        searchJob?.cancel()
        searchJob = null
        _state.update { it.copy(search = SearchState()) }
    }

    fun setSearchQuery(query: String) {
        _state.update {
            it.copy(search = it.search.copy(query = query, hits = emptyList(), current = -1, running = query.isNotBlank()))
        }
        restartSearch()
    }

    fun setSearchMatchCase(matchCase: Boolean) {
        _state.update { it.copy(search = it.search.copy(matchCase = matchCase)) }
        restartSearch()
    }

    fun searchNext() = stepSearch(1)

    fun searchPrev() = stepSearch(-1)

    private fun restartSearch() {
        searchJob?.cancel()
        searchJob = null
        val search = _state.value.search
        if (!search.open || search.query.isBlank()) return
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            runSearch(search.query, search.matchCase)
        }
    }

    /**
     * Streams the document's matches, appending them as they arrive. The first match on or
     * after the current page is shown right away; if the document has none after it, the first
     * match wraps into view when the search ends.
     *
     * M8: at most [MAX_SEARCH_HITS] matches are kept. A one-letter query over a 5,000-page
     * document otherwise collects millions of hits, each with its rect list, and every state
     * snapshot copies the whole list; the search now stops at the cap and reports
     * [SearchState.truncated]. State is pushed in batches so 5,000 hits do not mean 5,000
     * recompositions in a quarter of a second.
     */
    private suspend fun runSearch(query: String, matchCase: Boolean) {
        val open = session ?: return
        val startedOn = _state.value.currentPage
        val hits = ArrayList<SearchHit>()
        var jumped = false
        var truncated = false
        var reported = 0
        try {
            // Index MAX_SEARCH_HITS is the probe past the cap: it is seen, not kept.
            open.search(query, matchCase)
                .withIndex()
                .takeWhile { (index, _) -> index <= MAX_SEARCH_HITS }
                .collect { (index, hit) ->
                    if (index == MAX_SEARCH_HITS) {
                        truncated = true
                        return@collect
                    }
                    hits += hit
                    val justJumped = !jumped && hit.page >= startedOn
                    val current = if (justJumped) hits.lastIndex else _state.value.search.current
                    jumped = jumped || justJumped
                    val batchFull = hits.size - reported >= SEARCH_REPORT_BATCH
                    if (batchFull || justJumped) {
                        reported = hits.size
                        val kept = hits.toList()
                        _state.update { it.copy(search = it.search.copy(hits = kept, current = current)) }
                    }
                    if (justJumped) jumpToHit(hit)
                }
        } finally {
            _state.update {
                it.copy(search = it.search.copy(hits = hits.toList(), running = false, truncated = truncated))
            }
        }
        if (!jumped && hits.isNotEmpty()) {
            _state.update { it.copy(search = it.search.copy(current = 0)) }
            jumpToHit(hits.first())
        }
    }

    private fun stepSearch(delta: Int) {
        val search = _state.value.search
        val next = SelectionMath.cycle(search.current, search.count, delta)
        if (next < 0) return
        _state.update { it.copy(search = it.search.copy(current = next)) }
        search.hits.getOrNull(next)?.let(::jumpToHit)
    }

    private fun jumpToHit(hit: SearchHit) {
        val top = hit.rects.minOfOrNull { it.top } ?: 0f
        jumpTo(hit.page, (top - HIT_TOP_PADDING).coerceIn(0f, 1f))
    }

    // ---- Selection and highlights (PRD F7) -----------------------------------------

    /** Long press: selects the word under the finger, with handles at both ends. */
    fun beginSelection(page: Int, x: Float, y: Float) {
        val open = session ?: return
        viewModelScope.launch {
            val index = open.charIndexAt(page, x, y)
            if (index < 0) {
                clearSelection()
                return@launch
            }
            val text = open.text(page)
            val word = SelectionMath.wordAt(text, index)
            if (word.isEmpty()) {
                clearSelection()
                return@launch
            }
            val selection = selectionFor(open, page, word.first, word.last)
            closeSearch()
            _state.update { it.copy(selection = selection, editingHighlightId = null) }
        }
    }

    /** Drags the start handle: the anchor moves, the focus stays. */
    fun dragSelectionStart(page: Int, x: Float, y: Float) = extendSelection(page, anchorMoves = true, x = x, y = y)

    /** Drags the end handle: the focus moves, the anchor stays. */
    fun dragSelectionEnd(page: Int, x: Float, y: Float) = extendSelection(page, anchorMoves = false, x = x, y = y)

    private fun extendSelection(page: Int, anchorMoves: Boolean, x: Float, y: Float) {
        val open = session ?: return
        val selection = _state.value.selection ?: return
        if (selection.page != page) return
        viewModelScope.launch {
            val index = open.charIndexAt(page, x, y)
            if (index < 0) return@launch
            val anchor = if (anchorMoves) index else selection.anchor
            val focus = if (anchorMoves) selection.focus else index
            val updated = selectionFor(open, page, anchor, focus) ?: return@launch
            _state.update { it.copy(selection = updated) }
        }
    }

    private suspend fun selectionFor(open: PdfSession, page: Int, anchor: Int, focus: Int): TextSelection? {
        val text = open.text(page)
        val span = SelectionMath.span(anchor, focus, text.length)
        if (span.isEmpty()) return null
        val rects = open.rects(page, span.first, span.last - span.first + 1)
        // A selection with no on-page geometry could be saved but never drawn or found again.
        if (rects.isEmpty()) return null
        return TextSelection(
            page = page,
            anchor = span.first,
            focus = span.last,
            rects = rects,
            text = SelectionMath.snippet(text, span),
        )
    }

    fun clearSelection() = _state.update { it.copy(selection = null) }

    /**
     * Saves the current selection in [colorIndex] (PRD F7); library books only. With [thenEdit]
     * the note editor opens on the new highlight, so "add a note" saves and asks in one go.
     */
    fun addHighlight(colorIndex: Int, thenEdit: Boolean = false) {
        val selection = _state.value.selection ?: return
        val bookId = currentBookId.value ?: return
        viewModelScope.launch {
            val saved = repository.addHighlight(
                bookId = bookId,
                page = selection.page,
                colorIndex = colorIndex,
                rects = selection.rects,
                snippet = selection.text,
                note = null,
            )
            _state.update {
                it.copy(selection = null, editingHighlightId = if (thenEdit) saved.id else null)
            }
        }
    }

    fun openHighlightEditor(highlight: HighlightEntity) =
        _state.update { it.copy(editingHighlightId = highlight.id, selection = null) }

    fun closeHighlightEditor() = _state.update { it.copy(editingHighlightId = null) }

    fun setHighlightColor(id: String, colorIndex: Int) = viewModelScope.launch {
        repository.setHighlightColor(id, colorIndex)
    }

    fun setHighlightNote(id: String, note: String?) = viewModelScope.launch {
        repository.setHighlightNote(id, note)
    }

    fun deleteHighlight(id: String) = viewModelScope.launch { repository.deleteHighlight(id) }

    /** Scrolls to a saved highlight, with a little context above it. */
    fun jumpToHighlight(highlight: HighlightEntity) {
        val rects = HighlightRects.decode(highlight.rectsJson)
        val top = rects.minOfOrNull { it.top } ?: 0f
        jumpTo(highlight.page.toInt(), (top - HIT_TOP_PADDING).coerceIn(0f, 1f))
    }

    override fun onCleared() {
        flush()
        searchJob?.cancel()
        cropProbeJob?.cancel()
        cropProbeJob = null
        cancelCropBannerAutoHide()
        cropJob?.cancel()
        cropAnalyzer?.stop()
        cropAnalyzer = null
        val open = session
        session = null
        _renderer.value?.clear()
        _renderer.value = null
        if (open != null) {
            val bookId = currentBookId.value
            val position = pendingSave.value ?: lastSaved
            val store = pageThumbs
            appScope.launch {
                // The thumb renders before the close in the same coroutine, so it can never
                // touch a closed session; a failure just skips the refresh.
                try {
                    if (bookId != null && store != null && position != null) {
                        renderThumb(open, store, bookId, position)
                    }
                } finally {
                    withContext(NonCancellable) { open.close() }
                }
            }
        }
    }

    companion object {
        const val SAVE_DEBOUNCE_MS = 1_000L
        const val SEARCH_DEBOUNCE_MS = 250L

        /** The most often crop results are written to the cache while analysis streams in. */
        const val CROP_SAVE_INTERVAL_MS = 2_000L

        /** Minimum gap between two crop re-plans while analysis streams in. */
        const val CROP_REPLAN_INTERVAL_MS = 250L

        /** The crop suggestion banner auto-hides after this much untouched time. */
        const val CROP_BANNER_AUTO_HIDE_MS = 10_000L

        /** Granularity of the pausable auto-hide countdown. */
        const val CROP_BANNER_TICK_MS = 100L

        /** Matches kept per search; the search stops here and the bar reports the truncation. */
        const val MAX_SEARCH_HITS = 5_000

        /** Hits between two state pushes while a search streams in. */
        const val SEARCH_REPORT_BATCH = 50

        /** How much of the page stays above a jump target so the hit is not glued to the top. */
        private const val HIT_TOP_PADDING = 0.1f

        private fun String.toReadingMode(): ReadingMode? =
            ReadingMode.entries.firstOrNull { it.name == this }

        fun factory(bookId: String?, uri: String?, categoryId: String? = null): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PdfshelfApplication
                val container = app.container
                ReaderViewModel(
                    initialBookId = bookId,
                    externalUri = uri,
                    repository = ReaderRepository(
                        books = container.database.bookDao(),
                        bookmarks = container.database.bookmarkDao(),
                        highlights = container.database.highlightDao(),
                        engine = container.pdfEngine,
                        saf = container.safClient,
                        categories = container.database.categoryDao(),
                    ),
                    settings = container.settingsRepository,
                    addBooks = container.addBooks,
                    appScope = container.applicationScope,
                    relinkUseCase = container.relinkUseCase,
                    initialCategoryId = categoryId,
                    pageThumbs = container.pageThumbStore,
                    cropCache = container.cropCache,
                )
            }
        }
    }
}
