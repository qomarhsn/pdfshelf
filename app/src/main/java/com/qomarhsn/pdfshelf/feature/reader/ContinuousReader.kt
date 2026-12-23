package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.TileMath
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Gap below every page in the continuous list; items are page + gap layout pixels tall. */
private val PAGE_GAP = 8.dp

/** Zoom is "settled" (tiles render at this level) once it has not changed for this long. */
private const val ZOOM_SETTLE_MS = 150L

/**
 * Continuous reading (PRD F5, ARCHITECTURE Reader UI): a LazyColumn of pages inside a
 * pinch/pan container. Pages are laid out at their fit-width size and the whole list is scaled
 * by the zoom through a graphics layer, so a pinch never re-measures page items; the list's own
 * viewport shrinks by the zoom so it still composes exactly the pages on screen. The zoom is
 * screen-local while the gesture runs and reported up so rotation keeps it.
 *
 * [initialPosition] is where the list starts: the restored position on open and the current
 * position when the reading mode switches, so the first report is that page and the saved
 * resume is never replaced by page 1.
 *
 * Crop margins (M5): with [cropWindows] each item is the page's WINDOW (its crop box on a
 * book-wide width) instead of the whole page. Positions stay full-page fractions everywhere
 * outside this file; they convert through [ReaderGeometry.croppedOffset]/[ReaderGeometry.pageOffset]
 * at the list boundary only. Pages on screen keep their window while visible (the ViewModel
 * defers them), so late analysis results change items off screen and the list's own
 * first-visible-item anchoring keeps the reader still; when the anchor item's own window
 * changes (crop switched off) the reader re-anchors at the same full-page position.
 */
@Composable
fun ContinuousReader(
    renderer: PageRenderer,
    initialPosition: ReaderPosition,
    initialZoom: Float,
    fit: PageFit,
    night: Boolean,
    trueBlack: Boolean,
    highlights: List<HighlightMark>,
    searchMarks: List<SearchMark>,
    selection: TextSelection?,
    onLongPress: (page: Int, x: Float, y: Float) -> Unit,
    onSelectionDrag: (start: Boolean, page: Int, x: Float, y: Float) -> Unit,
    jumps: StateFlow<ReaderJump?>,
    onJumpConsumed: () -> Unit,
    onPosition: (ReaderPosition) -> Unit,
    onZoomChanged: (Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    cropWindows: List<CropWindow> = emptyList(),
    onCropVisiblePages: (Set<Int>) -> Unit = {},
) {
    var zoom by rememberSaveable { mutableFloatStateOf(initialZoom) }
    LaunchedEffect(zoom) { onZoomChanged(zoom) }
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val viewportW = constraints.maxWidth
        val viewportH = constraints.maxHeight
        val gapPx = with(density) { PAGE_GAP.roundToPx() }
        val pageSizes = renderer.pageSizes
        val cropActive = cropWindows.isNotEmpty()
        val safePadPx = with(density) { ReaderGeometry.CROP_SAFE_PADDING_DP.dp.roundToPx() }

        // Crop on: the window replaces the page in layout, with a display-only safe pad on
        // each side; a page without a window (and the whole list with crop off) keeps today's
        // page-fit size.
        val baseSizes = remember(pageSizes, viewportW, viewportH, fit, cropWindows, safePadPx) {
            pageSizes.mapIndexed { index, size ->
                val window = cropWindows.getOrNull(index)
                ReaderGeometry.displaySize(
                    page = window?.pageSize ?: size,
                    viewportWidth = viewportW,
                    viewportHeight = viewportH,
                    fit = fit,
                    zoom = 1f,
                    safePaddingPx = if (window != null) safePadPx else 0,
                )
            }
        }
        // Windows and item heights always travel together: a jump or re-anchor converts with
        // exactly the pair the list was laid out from. A new object only when either changes.
        val layout = remember(cropWindows, baseSizes, gapPx) { ContinuousLayout(cropWindows, baseSizes, gapPx) }
        val latest = rememberUpdatedState(layout)
        val anchoring = remember { ReAnchor(layout) }
        val contentWidth = if (cropActive) {
            (viewportW - 2 * safePadPx).coerceAtLeast(1)
        } else {
            baseSizes.maxOfOrNull { it.width } ?: viewportW
        }
        var panX by rememberSaveable { mutableIntStateOf(0) }

        // Tiles render at the zoom level the gesture settled on, not at every intermediate tick.
        val settledZoom by produceState(initialValue = zoom, zoom) {
            snapshotFlow { zoom }.debounce(ZOOM_SETTLE_MS).collect { value = it }
        }

        // Start on the current position (mode switch, rotation, first open): the list first
        // lays out item 0 otherwise and reports page 0, which would clobber the saved position.
        val startPage = initialPosition.page.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0))
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = startPage,
            initialFirstVisibleItemScrollOffset = layout.scrollOffsetPx(
                ReaderPosition(startPage, initialPosition.offset),
            ),
        )

        // The anchor item's window changed under the list (crop switched off): the list keeps
        // its pixel offset, which now means another spot of the page, so put the reader back
        // at the full-page position it was at. [anchoring] captured it from the previous
        // layout during THIS composition, before the new heights were measured.
        anchoring.observe(layout) { previous ->
            val info = listState.layoutInfo.visibleItemsInfo
            if (info.isNotEmpty()) {
                ReaderGeometry.currentItem(
                    info.map { VisibleItem(it.index, it.offset, it.size) },
                    listState.canScrollForward,
                    listState.canScrollBackward,
                )
            } else {
                // Windows can land before the list has measured at all (a cached book
                // reopening): the requested restore position is the anchor then.
                previous.anchorAt(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            }
        }
        LaunchedEffect(cropWindows) {
            anchoring.consume()?.let { position ->
                listState.scrollToItem(position.page, layout.scrollOffsetPx(position))
            }
        }

        // Pages on screen keep their crop window while they are shown.
        LaunchedEffect(listState, cropWindows.isNotEmpty()) {
            val crop = cropWindows.isNotEmpty()
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index }.toSet() }.collect { shown ->
                onCropVisiblePages(if (crop) shown else emptySet())
            }
        }

        // Report the exact restore recipe while scrolling (layout pixels, so zoom-independent).
        LaunchedEffect(listState) {
            snapshotFlow {
                val info = listState.layoutInfo.visibleItemsInfo.map { VisibleItem(it.index, it.offset, it.size) }
                // At the end of the document the last page is the current one (ReaderGeometry).
                ReaderGeometry.currentItem(info, listState.canScrollForward, listState.canScrollBackward)
            }.collect { anchor ->
                if (anchor != null) {
                    // Stored positions are full-page fractions whatever the item shows.
                    onPosition(latest.value.fullPagePosition(ReaderGeometry.positionOf(anchor)))
                }
            }
        }

        // Restores and jumps (outline, bookmarks, scrubber, page dialog). collectLatest keeps a
        // live scrubber drag smooth: while one scrollToItem is still settling, newer jumps
        // replace it instead of queueing, and the newest one always lands exactly.
        LaunchedEffect(jumps) {
            jumps.filterNotNull().collectLatest { jump ->
                // A jump is a full-page position; the list scrolls in item pixels.
                listState.scrollToItem(jump.page, latest.value.scrollOffsetPx(ReaderPosition(jump.page, jump.offset)))
                onJumpConsumed()
            }
        }

        fun maxPan(z: Float): Int = if (cropActive) {
            (contentWidth * z - contentWidth).roundToInt().coerceAtLeast(0)
        } else {
            (contentWidth * z - viewportW).roundToInt().coerceAtLeast(0)
        }

        fun zoomAround(centroid: Offset, newZoom: Float) {
            val oldZoom = zoom
            if (newZoom == oldZoom) return
            val anchor = listState.layoutInfo.visibleItemsInfo.lastOrNull { it.offset <= centroid.y / oldZoom }
            val within = anchor?.let { (centroid.y / oldZoom - it.offset).roundToInt() } ?: 0
            val anchorIndex = anchor?.index ?: listState.firstVisibleItemIndex
            zoom = newZoom
            val listLeft = if (cropActive) (viewportW - contentWidth) / 2f else 0f
            panX = ZoomMath.anchoredScroll(
                scroll = panX,
                viewport = if (cropActive) contentWidth else viewportW,
                anchorViewport = if (cropActive) (centroid.x - listLeft).roundToInt() else centroid.x.roundToInt(),
                from = oldZoom,
                to = newZoom,
                contentWidth = { z -> (contentWidth * z).roundToInt() },
            )
            val itemOffset = ZoomMath.anchoredItemOffset(within, centroid.y.roundToInt(), newZoom)
            scope.launch { listState.scrollToItem(anchorIndex, itemOffset) }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .readerGestures(
                    onTransform = { centroid, pan, zoomChange ->
                        zoomAround(centroid, ZoomMath.clamp(zoom * zoomChange))
                        if (pan != Offset.Zero) {
                            panX = (panX - pan.x.roundToInt()).coerceIn(0, maxPan(zoom))
                            scope.launch { listState.scrollBy(-pan.y / zoom) }
                        }
                    },
                    onTap = onTap,
                    onDoubleTap = { tap -> zoomAround(tap, if (zoom > 1f) 1f else ZoomMath.DOUBLE_TAP) },
                    // Zoomed pages pan sideways with one finger; vertical drags stay with the list.
                    onDrag = if (zoom > 1f) {
                        { delta ->
                            panX = (panX - delta.x.roundToInt()).coerceIn(0, maxPan(zoom))
                            abs(delta.x) >= abs(delta.y)
                        }
                    } else {
                        null
                    },
                ),
            contentAlignment = if (cropActive) Alignment.TopCenter else Alignment.TopStart,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .width(with(density) { contentWidth.toDp() })
                    .height(with(density) { (viewportH / zoom).roundToInt().toDp() })
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = -panX.toFloat()
                        transformOrigin = TransformOrigin(0f, 0f)
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                itemsIndexed(pageSizes, key = { index, _ -> index }) { index, _ ->
                    val base = baseSizes[index]
                    val window = cropWindows.getOrNull(index)
                    val placement = remember(window, pageSizes[index], base.width) {
                        ReaderGeometry.cropPlacement(window, pageSizes[index], itemWidth = base.width)
                    }
                    val pageLeft = (contentWidth - base.width) / 2
                    val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                    val viewport = if (info == null) {
                        null
                    } else {
                        visibleRegion(
                            itemTop = info.offset,
                            pageHeight = base.height,
                            pageLeft = pageLeft,
                            pageWidth = base.width,
                            panX = panX,
                            zoom = zoom,
                            tileZoom = settledZoom,
                            viewportW = if (cropActive) contentWidth else viewportW,
                            viewportH = viewportH,
                            crop = placement,
                        )
                    }
                    Column(modifier = Modifier.width(with(density) { base.width.toDp() })) {
                        PageCanvas(
                            renderer = renderer,
                            page = index,
                            layoutWidth = base.width,
                            layoutHeight = base.height,
                            baseWidth = placement?.pageWidth ?: base.width,
                            baseHeight = placement?.pageHeight ?: base.height,
                            crop = placement,
                            viewportZoomed = viewport,
                            tileZoom = settledZoom,
                            showTiles = TileMath.usesTiles(zoom),
                            night = night,
                            trueBlack = trueBlack,
                            highlights = highlights.filter { it.page == index },
                            hits = searchMarks.filter { it.page == index },
                            selection = selection?.takeIf { it.page == index },
                            onLongPress = { x, y -> onLongPress(index, x, y) },
                            onSelectionDrag = { start, x, y -> onSelectionDrag(start, index, x, y) },
                            modifier = Modifier.testTag("reader-page-$index"),
                        )
                        Spacer(modifier = Modifier.height(PAGE_GAP))
                    }
                }
            }
        }
    }
}

/**
 * The part of a page that is on screen, in zoomed page pixels (the space tiles are rendered
 * in), or null when the page is fully outside the viewport. Items are laid out at base size;
 * [itemTop] is the item's top in layout pixels relative to the list viewport; [panX] is the
 * horizontal pan in screen pixels; [zoom] maps layout to screen and [tileZoom] to tile pixels.
 *
 * Under [crop] the item shows only a window of the page: the visible item rectangle is moved
 * into full-page pixels and cut to the content box, so tiles are never rendered for paper
 * the base bitmap does not carry (SPEC: tile viewport = screen intersect content box). A
 * blank window has no box and no tiles.
 */
internal fun visibleRegion(
    itemTop: Int,
    pageHeight: Int,
    pageLeft: Int,
    pageWidth: Int,
    panX: Int,
    zoom: Float,
    tileZoom: Float,
    viewportW: Int,
    viewportH: Int,
    crop: CropPlacement? = null,
): PixelRegion? {
    var top = (-itemTop.toFloat()).coerceAtLeast(0f)
    var bottom = (viewportH / zoom - itemTop).coerceIn(0f, pageHeight.toFloat())
    var left = (panX / zoom - pageLeft).coerceAtLeast(0f)
    var right = ((viewportW + panX) / zoom - pageLeft).coerceIn(0f, pageWidth.toFloat())
    if (crop != null) {
        val box = crop.box ?: return null
        left = (left - crop.offset.x).coerceAtLeast(box.left * crop.pageWidth)
        right = (right - crop.offset.x).coerceAtMost(box.right * crop.pageWidth)
        top = (top - crop.offset.y).coerceAtLeast(box.top * crop.pageHeight)
        bottom = (bottom - crop.offset.y).coerceAtMost(box.bottom * crop.pageHeight)
    }
    val region = PixelRegion(
        left = (left * tileZoom).roundToInt(),
        top = (top * tileZoom).roundToInt(),
        width = ((right - left) * tileZoom).roundToInt(),
        height = ((bottom - top) * tileZoom).roundToInt(),
    )
    return if (region.width <= 0 || region.height <= 0) null else region
}

/**
 * The list's item sizes with the windows they came from, plus the per-item gap: the one place
 * that converts between full-page positions (stored, jumped to) and item scroll pixels.
 */
internal class ContinuousLayout(
    val windows: List<CropWindow>,
    val sizes: List<IntSize>,
    private val gapPx: Int,
) {
    private fun itemHeight(page: Int): Int = (sizes.getOrNull(page)?.height ?: 0) + gapPx

    /** The list's requested first item as an anchor, for when nothing has been measured yet. */
    fun anchorAt(index: Int, scrollOffsetPx: Int): VisibleItem =
        VisibleItem(index, -scrollOffsetPx, itemHeight(index))

    /** Scroll offset inside the position's item for a FULL-PAGE position. */
    fun scrollOffsetPx(position: ReaderPosition): Int {
        val inItem = ReaderGeometry.croppedOffset(position.offset, windows.getOrNull(position.page)?.region)
        return ReaderGeometry.scrollOffsetPx(ReaderPosition(position.page, inItem), itemHeight(position.page))
    }

    /** A position expressed in item fractions (what the list reports) as a full-page position. */
    fun fullPagePosition(inItem: ReaderPosition): ReaderPosition =
        ReaderPosition(inItem.page, ReaderGeometry.pageOffset(inItem.offset, windows.getOrNull(inItem.page)?.region))
}

/**
 * Remembers the full-page position of the anchor item across a window change. Compose
 * composes before it measures, so during the composition that brings new windows the list
 * state still describes the OLD layout: [observe] reads it there (without subscribing the
 * composition to scrolling) and keeps the position only when the anchor's own window changed.
 */
internal class ReAnchor(private var layout: ContinuousLayout) {
    private var pending: ReaderPosition? = null

    fun observe(next: ContinuousLayout, anchorItem: (previous: ContinuousLayout) -> VisibleItem?) {
        if (next === layout) return
        val previous = layout
        layout = next
        val item = Snapshot.withoutReadObservation { anchorItem(previous) } ?: return
        val before = previous.windows.getOrNull(item.index)?.region
        val after = next.windows.getOrNull(item.index)?.region
        if (before == after) return
        pending = previous.fullPagePosition(ReaderGeometry.positionOf(item))
    }

    fun consume(): ReaderPosition? = pending.also { pending = null }
}
