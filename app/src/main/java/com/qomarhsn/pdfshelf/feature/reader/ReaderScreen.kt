package com.qomarhsn.pdfshelf.feature.reader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Toc
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.NightFilter
import com.qomarhsn.pdfshelf.core.ui.CoverImage
import com.qomarhsn.pdfshelf.core.ui.ErrorState
import com.qomarhsn.pdfshelf.core.ui.coverSharedElement
import com.qomarhsn.pdfshelf.core.ui.rememberDocumentPick
import com.qomarhsn.pdfshelf.core.ui.rememberReducedMotion
import com.qomarhsn.pdfshelf.feature.library.message
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Reader screen (PRD F5, F8, F9; UX screen 5): a page with quiet floating chrome that a tap
 * toggles, a scrubber with the page label, page jump, contents/bookmarks and display settings.
 * Opening states are plain: a paper placeholder while loading, a password dialog, or a specific
 * error with retry. The system bars stay visible (decision of Dec 2026: UX.md's "full-bleed,
 * hidden bars" reading is overridden); the page area is padded so it never sits under the status
 * bar, a shown toolbar, the search field or the bottom gesture band, while the reader background
 * still draws edge-to-edge around everything.
 */
@Composable
fun ReaderScreen(
    bookId: String?,
    uri: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    coverKey: String? = null,
    /** Shelf the reader was opened from, pinning the prev/next book lookup. */
    categoryId: String? = null,
    /** Replaces this reader with the sibling book ([ReaderRoute] is swapped, not stacked). */
    onSwitchBook: (String) -> Unit = {},
) {
    val viewModel: ReaderViewModel = viewModel(
        key = "reader:$bookId:$uri",
        factory = ReaderViewModel.factory(bookId, uri, categoryId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val renderer by viewModel.renderer.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.reader_selection_copied)
    val pickRelink = rememberDocumentPick { uri ->
        if (uri != null) viewModel.relink(uri.toString())
    }
    val relinkNotice = state.relinkNotice
    if (relinkNotice != null) {
        val relinkMessage = relinkNotice.message()
        LaunchedEffect(relinkNotice) {
            snackbar.showSnackbar(relinkMessage)
            viewModel.relinkNoticeShown()
        }
    }
    // The page area starts below the search field, so a hit jump is never hidden by it.
    var searchHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    LaunchedEffect(state.search.open) {
        if (!state.search.open) searchHeight = 0
    }

    KeepScreenOn(state.keepScreenOn)
    val ready = state.phase == ReaderPhase.READY
    val reducedMotion = rememberReducedMotion()

    // Measured chrome geometry: the page is never under the status bar (always on), a shown
    // toolbar, the search field or the bottom gesture band — see ReaderGeometry.pageViewportInsets.
    val statusBarPx = WindowInsets.statusBars.getTop(density)
    val bottomBandPx = maxOf(
        WindowInsets.navigationBars.getBottom(density),
        WindowInsets.systemGestures.getBottom(density),
    )
    val bottomBand = WindowInsets(0, 0, 0, bottomBandPx)
    var topBarPx by remember { mutableIntStateOf(0) }
    var bottomBarPx by remember { mutableIntStateOf(0) }
    val viewport = ReaderGeometry.pageViewportInsets(
        statusBarPx = statusBarPx,
        topBarPx = topBarPx,
        topBarVisible = state.chromeVisible && !state.search.open,
        searchBarPx = searchHeight,
        searchOpen = state.search.open,
        bottomBandPx = bottomBandPx,
        bottomBarPx = bottomBarPx,
        bottomBarVisible = state.chromeVisible,
    )
    // Gap between the screen bottom edge overlays (selection bar, snackbar) and the toolbar card
    // itself: the toolbar's measured height minus the band it pads itself with.
    val bottomBarGap = with(density) { (bottomBarPx - bottomBandPx).coerceAtLeast(0).toDp() }
    val bannerShown = ready && state.cropSuggestionVisible
    val bannerHeightPx = remember { mutableIntStateOf(0) }
    val bannerTouchActive = remember { mutableStateOf(false) }
    val bannerGapPx = with(density) { CROP_BANNER_GAP_DP.dp.roundToPx() }
    LaunchedEffect(bannerShown) {
        if (bannerShown) {
            if (bannerTouchActive.value) viewModel.setCropSuggestionInteracting(true)
        } else {
            delay(CROP_BANNER_FADE_MS)
            bannerHeightPx.intValue = 0
        }
    }
    val bannerLayout = ReaderGeometry.cropBannerLayout(
        viewportBottomPx = viewport.bottom,
        bottomBarPx = bottomBarPx,
        bottomBandPx = bottomBandPx,
        toolbarVisible = state.chromeVisible,
        bannerHeightPx = bannerHeightPx.intValue,
        bannerShown = bannerShown || bannerHeightPx.intValue > 0,
        gapPx = bannerGapPx,
    )

    // Saved debounced while reading, and right away when the screen stops or goes away.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) viewModel.flush() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flush()
        }
    }
    BackHandler(
        enabled = state.sheet != null || state.selection != null || state.search.open || (ready && !state.chromeVisible),
    ) {
        when {
            state.sheet != null -> viewModel.openSheet(null)
            state.selection != null -> viewModel.clearSelection()
            state.search.open -> viewModel.closeSearch()
            else -> viewModel.setChrome(true)
        }
    }

    val addedMessage = stringResource(R.string.reader_added_to_library)
    val addFailedMessage = stringResource(R.string.reader_add_failed)
    LaunchedEffect(viewModel, snackbar) {
        var lastReported: LibraryAdd = LibraryAdd.NONE
        viewModel.state.collect { current ->
            if (current.libraryAdd != lastReported) {
                lastReported = current.libraryAdd
                when (current.libraryAdd) {
                    LibraryAdd.ADDED -> snackbar.showSnackbar(addedMessage)
                    LibraryAdd.FAILED -> snackbar.showSnackbar(addFailedMessage)
                    else -> Unit
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.any { it.pressed }
                        if (pressed != bannerTouchActive.value) {
                            bannerTouchActive.value = pressed
                            viewModel.setCropSuggestionInteracting(pressed)
                        }
                    }
                }
            }
            .background(readerBackground(state.night, state.trueBlack)),
    ) {
        // Crossfade softens the swap from the loading cover to the first rendered page;
        // with reduced motion the phases change without animation.
        Crossfade(
            targetState = state.phase,
            animationSpec = if (reducedMotion) snap() else tween(220),
            label = "reader-phase",
        ) { phase ->
            when (phase) {
                ReaderPhase.LOADING -> ReaderPlaceholder(state, coverKey)
                ReaderPhase.READY -> renderer?.let { open ->
                    ReaderPages(
                        renderer = open,
                        state = state,
                        jumps = viewModel.jumps,
                        onJumpConsumed = viewModel::jumpConsumed,
                        onPosition = viewModel::updatePosition,
                        onZoomChanged = viewModel::setZoom,
                        onPageZoomChanged = viewModel::setPageZoom,
                        onCropVisiblePages = viewModel::setCropVisiblePages,
                        onLongPress = viewModel::beginSelection,
                        onSelectionDrag = { start, page, x, y ->
                            if (start) viewModel.dragSelectionStart(page, x, y) else viewModel.dragSelectionEnd(page, x, y)
                        },
                        onTap = {
                            if (state.selection != null) viewModel.clearSelection() else viewModel.toggleChrome()
                        },
                        modifier = Modifier.padding(
                            top = with(density) { viewport.top.toDp() },
                            bottom = with(density) { bannerLayout.pageBottomInsetPx.toDp() },
                        ),
                    )
                }
                ReaderPhase.PASSWORD, ReaderPhase.MISSING, ReaderPhase.CORRUPT, ReaderPhase.TOO_LARGE -> Unit
            }
        }

        // The chrome also frames the error states so the title and back stay in reach.
        ReaderChrome(
            state = state,
            jumps = viewModel.jumps,
            snackbar = snackbar,
            onBack = onBack,
            onBookmark = viewModel::toggleBookmark,
            onOpenSheet = viewModel::openSheet,
            onJump = viewModel::jumpTo,
            onAddToLibrary = viewModel::addToLibrary,
            onSearch = viewModel::openSearch,
            onMode = viewModel::setMode,
            onPrevBook = { sibling -> onSwitchBook(sibling.bookId) },
            onNextBook = { sibling -> onSwitchBook(sibling.bookId) },
            onTopBarMeasured = { topBarPx = it },
            onBottomBarMeasured = { bottomBarPx = it },
            bottomBarGap = bottomBarGap,
            bottomBand = bottomBand,
        )

        if (state.search.open) {
            ReaderSearchBar(
                search = state.search,
                onQuery = viewModel::setSearchQuery,
                onMatchCase = viewModel::setSearchMatchCase,
                onPrev = viewModel::searchPrev,
                onNext = viewModel::searchNext,
                onClose = viewModel::closeSearch,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .onSizeChanged { searchHeight = it.height },
            )
        }

        AnimatedVisibility(
            visible = bannerShown,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = with(density) { bannerLayout.bottomOffsetPx.toDp() })
                .padding(horizontal = 12.dp)
                .widthIn(max = 480.dp),
        ) {
            CropSuggestionBanner(
                onTurnOn = { viewModel.answerCropSuggestion(true) },
                onDismiss = { viewModel.answerCropSuggestion(false) },
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { bannerHeightPx.intValue = it.height },
            )
        }

        val selection = state.selection
        if (ready && selection != null) {
            ReaderSelectionBar(
                canHighlight = state.canHighlight,
                onCopy = {
                    val clip = context.getSystemService(ClipboardManager::class.java)
                    clip?.setPrimaryClip(ClipData.newPlainText("PDFshelf", selection.text))
                    scope.launch { snackbar.showSnackbar(copiedMessage) }
                },
                onColor = viewModel::addHighlight,
                onNote = { viewModel.addHighlight(colorIndex = 0, thenEdit = true) },
                onDismiss = viewModel::clearSelection,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(bottomBand)
                    .padding(bottom = if (state.chromeVisible) bottomBarGap else 20.dp),
            )
        }

        when (state.phase) {
            ReaderPhase.PASSWORD -> PasswordDialog(
                wrong = state.wrongPassword,
                onSubmit = viewModel::submitPassword,
                onDismiss = onBack,
            )
            ReaderPhase.MISSING -> Box(Modifier.fillMaxSize().padding(top = 96.dp)) {
                ErrorState(
                    message = stringResource(R.string.reader_missing),
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = viewModel::retryOpen,
                    secondaryLabel = stringResource(R.string.book_action_relink),
                    onSecondary = { pickRelink() },
                )
            }
            ReaderPhase.CORRUPT, ReaderPhase.TOO_LARGE -> Box(Modifier.fillMaxSize().padding(top = 96.dp)) {
                ErrorState(
                    message = stringResource(
                        if (state.phase == ReaderPhase.CORRUPT) R.string.reader_corrupt else R.string.reader_too_large,
                    ),
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = viewModel::retryOpen,
                )
            }
            else -> Unit
        }

        when (state.sheet) {
            ReaderSheet.CONTENTS, ReaderSheet.BOOKMARKS -> ContentsSheet(
                outline = state.outline,
                bookmarks = state.bookmarks,
                highlights = state.highlights,
                currentPage = state.currentPage,
                canBookmark = state.inLibrary,
                tab = state.contentsTab,
                onTab = viewModel::setContentsTab,
                onJump = { page ->
                    viewModel.openSheet(null)
                    viewModel.jumpTo(page)
                },
                onEditLabel = viewModel::openBookmarkEditor,
                onJumpHighlight = { highlight ->
                    viewModel.openSheet(null)
                    viewModel.jumpToHighlight(highlight)
                },
                onEditHighlight = viewModel::openHighlightEditor,
                onDismiss = { viewModel.openSheet(null) },
            )
            ReaderSheet.DISPLAY -> DisplaySheet(
                mode = state.mode,
                fit = state.fit,
                night = state.night,
                trueBlack = state.trueBlack,
                keepScreenOn = state.keepScreenOn,
                cropMargins = state.cropEnabled,
                cropSupported = state.inLibrary,
                onMode = viewModel::setMode,
                onFit = viewModel::setFit,
                onNight = viewModel::setNight,
                onTrueBlack = viewModel::setTrueBlack,
                onKeepScreenOn = viewModel::setKeepScreenOn,
                onCropMargins = viewModel::setCropMargins,
                onDismiss = { viewModel.openSheet(null) },
            )
            ReaderSheet.JUMP -> PageJumpDialog(
                pageCount = state.pageCount,
                onGo = { page ->
                    viewModel.openSheet(null)
                    viewModel.jumpTo(page - 1)
                },
                onDismiss = { viewModel.openSheet(null) },
            )
            null -> Unit
        }
        state.highlights.firstOrNull { it.id == state.editingHighlightId }?.let { highlight ->
            HighlightDialog(
                highlight = highlight,
                onColor = { index -> viewModel.setHighlightColor(highlight.id, index) },
                onSaveNote = { note ->
                    viewModel.setHighlightNote(highlight.id, note)
                    viewModel.closeHighlightEditor()
                },
                onDelete = {
                    viewModel.deleteHighlight(highlight.id)
                    viewModel.closeHighlightEditor()
                },
                onDismiss = viewModel::closeHighlightEditor,
            )
        }
        state.bookmarks.firstOrNull { it.id == state.editingBookmarkId }?.let { bookmark ->
            BookmarkLabelDialog(
                bookmark = bookmark,
                onSave = { label ->
                    viewModel.setBookmarkLabel(bookmark.id, label)
                    viewModel.closeBookmarkEditor()
                },
                onDelete = {
                    viewModel.deleteBookmark(bookmark.id)
                    viewModel.closeBookmarkEditor()
                },
                onDismiss = viewModel::closeBookmarkEditor,
            )
        }
    }
}

@Composable
internal fun ReaderPages(
    renderer: PageRenderer,
    state: ReaderUiState,
    jumps: StateFlow<ReaderJump?>,
    onJumpConsumed: () -> Unit,
    onPosition: (ReaderPosition) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onPageZoomChanged: (Int, Float) -> Unit,
    onTap: () -> Unit,
    onCropVisiblePages: (Set<Int>) -> Unit = {},
    modifier: Modifier = Modifier,
    onLongPress: (Int, Float, Float) -> Unit = { _, _, _ -> },
    onSelectionDrag: (Boolean, Int, Float, Float) -> Unit = { _, _, _, _ -> },
) {
    val marks = remember(state.highlights) { state.highlightMarks() }
    val searchMarks = remember(state.search.hits, state.search.current) { state.searchMarks() }
    when (state.mode) {
        ReadingMode.CONTINUOUS -> ContinuousReader(
            renderer = renderer,
            initialPosition = state.position,
            initialZoom = state.zoom,
            fit = state.fit,
            night = state.night,
            trueBlack = state.trueBlack,
            highlights = marks,
            searchMarks = searchMarks,
            selection = state.selection,
            onLongPress = onLongPress,
            onSelectionDrag = onSelectionDrag,
            jumps = jumps,
            onJumpConsumed = onJumpConsumed,
            onPosition = onPosition,
            onZoomChanged = onZoomChanged,
            onTap = onTap,
            modifier = modifier,
            cropWindows = state.cropWindows,
            onCropVisiblePages = onCropVisiblePages,
        )
        ReadingMode.PAGED -> PagedReader(
            renderer = renderer,
            initialPage = state.position.page,
            fit = state.fit,
            pageZoom = state.pageZoom,
            night = state.night,
            trueBlack = state.trueBlack,
            highlights = marks,
            searchMarks = searchMarks,
            selection = state.selection,
            cropWindows = state.cropWindows,
            onCropVisiblePages = onCropVisiblePages,
            onLongPress = onLongPress,
            onSelectionDrag = onSelectionDrag,
            jumps = jumps,
            onJumpConsumed = onJumpConsumed,
            onPosition = onPosition,
            onZoomChanged = onPageZoomChanged,
            onTap = onTap,
            modifier = modifier,
        )
    }
}

/** Paper on the desk: a quiet page shape while the document opens. */
@Composable
private fun ReaderPlaceholder(state: ReaderUiState, coverKey: String?) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val placeholderModifier = Modifier
            .padding(top = 24.dp)
            .fillMaxWidth(0.86f)
            .aspectRatio(0.72f)
        if (state.coverPath != null) {
            // The shared element into the grid cover; the page render replaces it.
            CoverImage(
                coverPath = state.coverPath,
                modifier = placeholderModifier.coverSharedElement(coverKey),
                contentDescription = stringResource(R.string.cd_cover_placeholder),
            )
        } else {
            Box(
                modifier = placeholderModifier.background(paperColor(state.night, state.trueBlack)),
            )
        }
    }
}

@Composable
internal fun paperColor(night: Boolean, trueBlack: Boolean): Color =
    if (night) Color(NightFilter.apply(NightFilter.values(trueBlack), 255, 255, 255)) else Color.White

/**
 * Floating chrome: a quiet top bar with back and the title (plus "Add to library" for outside
 * documents), and a bottom toolbar that holds every reading tool — page label, scrubber, then
 * contents, search, display, reading mode and bookmark on its second row. Both report their
 * laid-out height up ([onTopBarMeasured]/[onBottomBarMeasured]) so the page area can pad itself
 * out from under them; [bottomBarGap] is that toolbar height without the band.
 */
@Composable
private fun ReaderChrome(
    state: ReaderUiState,
    jumps: StateFlow<ReaderJump?>,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onOpenSheet: (ReaderSheet?) -> Unit,
    onJump: (Int) -> Unit,
    onAddToLibrary: () -> Unit,
    onSearch: () -> Unit,
    onMode: (ReadingMode) -> Unit,
    onPrevBook: (SiblingBook) -> Unit,
    onNextBook: (SiblingBook) -> Unit,
    onTopBarMeasured: (Int) -> Unit,
    onBottomBarMeasured: (Int) -> Unit,
    bottomBarGap: Dp,
    bottomBand: WindowInsets,
) {
    val ready = state.phase == ReaderPhase.READY
    val showChrome = !ready || state.chromeVisible
    val reducedMotion = rememberReducedMotion()
    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = showChrome && !state.search.open,
            enter = if (reducedMotion) fadeIn() else fadeIn() + slideInVertically { -it },
            exit = if (reducedMotion) fadeOut() else fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            TopAppBar(
                modifier = Modifier.onSizeChanged { onTopBarMeasured(it.height) },
                title = { Text(text = state.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    if (ready && !state.inLibrary) {
                        Text(
                            text = stringResource(R.string.reader_action_add_to_library),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable(enabled = state.libraryAdd != LibraryAdd.ADDING, onClick = onAddToLibrary)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        }

        AnimatedVisibility(
            visible = showChrome && ready,
            enter = if (reducedMotion) fadeIn() else fadeIn() + slideInVertically { it },
            exit = if (reducedMotion) fadeOut() else fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ReaderToolbar(
                state = state,
                jumps = jumps,
                onOpenSheet = onOpenSheet,
                onJump = onJump,
                onSearch = onSearch,
                onBookmark = onBookmark,
                onMode = onMode,
                onPrevBook = onPrevBook,
                onNextBook = onNextBook,
                bottomBand = bottomBand,
                modifier = Modifier.onSizeChanged { onBottomBarMeasured(it.height) },
            )
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(bottomBand)
                .padding(bottom = if (showChrome && ready) bottomBarGap else 16.dp),
        )
    }
}

/**
 * The bottom panel (user-approved UI batch, item 4): two compact rows hugging the screen bottom
 * with only the gesture/navigation band below them. Row 1 is the scrubber — current page left
 * (live while dragging), a small dot thumb between, total right; both numbers open the
 * "Go to page" dialog. Row 2 pins the prev/next BOOK buttons at its very ends (user-approved
 * UI-5: they swap the reader for the neighbouring book of the same shelf, following the Books
 * list order) and keeps the five tools evenly spaced between them: contents, search, display
 * settings, reading mode (a direct continuous <-> paged toggle that shares [onMode] with the
 * display panel — one source of truth) and the page bookmark (the icon fills and tints while
 * the page is bookmarked). The prev/next buttons stay visible and go grey when there is no
 * sibling (no shelf, alone in it, or at either end). The whole panel slides as one unit on
 * chrome toggle (reduced motion: plain fade) and is capped at 600dp on wide screens.
 */
@Composable
internal fun ReaderToolbar(
    state: ReaderUiState,
    jumps: StateFlow<ReaderJump?>,
    onOpenSheet: (ReaderSheet?) -> Unit,
    onJump: (Int) -> Unit,
    onSearch: () -> Unit,
    onBookmark: () -> Unit,
    onMode: (ReadingMode) -> Unit,
    onPrevBook: (SiblingBook) -> Unit,
    onNextBook: (SiblingBook) -> Unit,
    bottomBand: WindowInsets,
    modifier: Modifier = Modifier,
) {
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    val canScrub = ReaderToolbarModel.canScrub(state.pageCount)
    val jumping by jumps.collectAsStateWithLifecycle()
    val shown = ReaderToolbarModel.scrubPage(
        scrubbing ?: jumping?.page?.toFloat() ?: state.currentPage.toFloat(),
        state.pageCount,
    )
    val lastPage = (state.pageCount - 1).coerceAtLeast(0)
    val scrubberLabel = stringResource(R.string.cd_reader_scrubber)
    val sliderState = remember(state.pageCount) {
        SliderState(
            value = ReaderToolbarModel.sliderValue(state.currentPage, state.pageCount),
            trackRange = 0f..lastPage.toFloat(),
        )
    }
    var pushedPage by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state.currentPage, scrubbing, jumping) {
        // Follow the reported page only when nothing else speaks for the thumb: mid-drag the
        // finger owns the value, and while a jump is still in flight the pager has not landed
        // yet, so syncing from the reported page would flicker the thumb (and label) back
        // before the jump settles.
        if (scrubbing == null && jumping == null) {
            sliderState.value = ReaderToolbarModel.sliderValue(state.currentPage, state.pageCount)
        }
    }
    val commitScrub: () -> Unit = {
        if (scrubbing != null) {
            val page = ReaderToolbarModel.scrubPage(sliderState.value, state.pageCount)
            sliderState.value = page.toFloat()
            pushedPage = page
            onJump(page)
            scrubbing = null
        }
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .windowInsetsPadding(bottomBand),
    ) {
        Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PageNumberButton(
                    text = (shown + 1).toString(),
                    contentDescription = stringResource(R.string.reader_page_current_cd, shown + 1, state.pageCount),
                    emphasized = true,
                    onOpenSheet = onOpenSheet,
                )
                Slider(
                    state = sliderState,
                    enabled = canScrub,
                    onValueChange = { value ->
                        // The 1.5 state-based Slider is controlled: when onValueChange is set,
                        // it calls the callback INSTEAD of writing state.value, so this
                        // write-back is what makes the thumb track the finger.
                        sliderState.value = value
                        scrubbing = value
                        // The page follows the thumb live: one pager jump per page step keeps a
                        // 5,000-page drag smooth (Pdfium renders 2-3 ms/page and the render cap
                        // keeps bitmaps bounded) while the label and content stay in agreement.
                        val page = ReaderToolbarModel.scrubPage(value, state.pageCount)
                        if (page != pushedPage) {
                            pushedPage = page
                            onJump(page)
                        }
                    },
                    onValueChangeFinished = commitScrub,
                    thumb = {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .testTag("reader-thumb")
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reader-scrubber")
                        .semantics { contentDescription = scrubberLabel },
                )
                PageNumberButton(
                    text = state.pageCount.toString(),
                    contentDescription = stringResource(R.string.reader_page_total_cd, state.pageCount),
                    emphasized = false,
                    onOpenSheet = onOpenSheet,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val prev = state.prevBook
                val next = state.nextBook
                IconButton(onClick = { prev?.let(onPrevBook) }, enabled = prev != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.cd_reader_prev_book),
                    )
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onOpenSheet(ReaderSheet.CONTENTS) }) {
                        Icon(Icons.Outlined.Toc, contentDescription = stringResource(R.string.cd_reader_contents))
                    }
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.reader_search_open))
                    }
                    IconButton(onClick = { onOpenSheet(ReaderSheet.DISPLAY) }) {
                        Icon(Icons.Outlined.FormatSize, contentDescription = stringResource(R.string.cd_reader_display))
                    }
                    val toMode = if (state.mode == ReadingMode.PAGED) ReadingMode.CONTINUOUS else ReadingMode.PAGED
                    IconButton(onClick = { onMode(toMode) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                            contentDescription = stringResource(
                                if (toMode == ReadingMode.PAGED) R.string.reader_mode_paged else R.string.reader_mode_continuous,
                            ),
                        )
                    }
                    val bookmarked = state.currentBookmarked && state.inLibrary
                    IconButton(onClick = onBookmark, enabled = state.inLibrary) {
                        Icon(
                            imageVector = if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = stringResource(
                                if (bookmarked) R.string.cd_bookmark_remove else R.string.cd_bookmark_add,
                            ),
                            tint = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                }
                IconButton(onClick = { next?.let(onNextBook) }, enabled = next != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.cd_reader_next_book),
                    )
                }
            }
        }
    }
}

/**
 * One of the two page numbers around the scrubber (user-approved UI batch, item 4); tapping
 * either opens the existing "Go to page" dialog. Tabular figures so the number does not wiggle
 * while dragging; 48dp touch target around a quiet text label.
 */
@Composable
private fun PageNumberButton(
    text: String,
    contentDescription: String,
    emphasized: Boolean,
    onOpenSheet: (ReaderSheet?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.cd_reader_jump)) { onOpenSheet(ReaderSheet.JUMP) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = if (emphasized) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .semantics { this.contentDescription = contentDescription }
                .padding(horizontal = 8.dp),
        )
    }
}

/** Desk colour around the pages: warm paper by day, deep ink at night, true black when asked. */
@Composable
private fun readerBackground(night: Boolean, trueBlack: Boolean): Color = when {
    night && trueBlack -> Color.Black
    night -> Color(0xFF121212)
    else -> MaterialTheme.colorScheme.surfaceContainerHigh
}

@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = view.context.findActivity().window
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

private const val CROP_BANNER_GAP_DP = 8
private const val CROP_BANNER_FADE_MS = 220L

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("No activity in context chain")
}
