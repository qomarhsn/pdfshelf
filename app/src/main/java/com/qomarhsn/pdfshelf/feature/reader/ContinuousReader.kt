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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.TileMath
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

        val baseSizes = remember(pageSizes, viewportW, viewportH, fit) {
            pageSizes.map { ReaderGeometry.displaySize(it, viewportW, viewportH, fit, 1f) }
        }
        val contentWidth = baseSizes.maxOfOrNull { it.width } ?: viewportW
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
            initialFirstVisibleItemScrollOffset = ReaderGeometry.scrollOffsetPx(
                initialPosition,
                (baseSizes.getOrNull(startPage)?.height ?: 0) + gapPx,
            ),
        )

        // Report the exact restore recipe while scrolling (layout pixels, so zoom-independent).
        LaunchedEffect(listState) {
            snapshotFlow {
                val info = listState.layoutInfo.visibleItemsInfo.map { VisibleItem(it.index, it.offset, it.size) }
                // At the end of the document the last page is the current one (ReaderGeometry).
                ReaderGeometry.currentItem(info, listState.canScrollForward, listState.canScrollBackward)
            }.collect { anchor ->
                if (anchor != null) {
                    onPosition(ReaderGeometry.positionOf(anchor))
                }
            }
        }

        // Restores and jumps (outline, bookmarks, scrubber, page dialog). collectLatest keeps a
        // live scrubber drag smooth: while one scrollToItem is still settling, newer jumps
        // replace it instead of queueing, and the newest one always lands exactly.
        LaunchedEffect(jumps) {
            jumps.filterNotNull().collectLatest { jump ->
                val itemHeight = (baseSizes.getOrNull(jump.page)?.height ?: 0) + gapPx
                listState.scrollToItem(jump.page, ReaderGeometry.scrollOffsetPx(ReaderPosition(jump.page, jump.offset), itemHeight))
                onJumpConsumed()
            }
        }

        fun maxPan(z: Float): Int = (contentWidth * z - viewportW).roundToInt().coerceAtLeast(0)

        fun zoomAround(centroid: Offset, newZoom: Float) {
            val oldZoom = zoom
            if (newZoom == oldZoom) return
            val anchor = listState.layoutInfo.visibleItemsInfo.lastOrNull { it.offset <= centroid.y / oldZoom }
            val within = anchor?.let { (centroid.y / oldZoom - it.offset).roundToInt() } ?: 0
            val anchorIndex = anchor?.index ?: listState.firstVisibleItemIndex
            zoom = newZoom
            panX = ZoomMath.anchoredScroll(
                scroll = panX,
                viewport = viewportW,
                anchorViewport = centroid.x.roundToInt(),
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
                            viewportW = viewportW,
                            viewportH = viewportH,
                        )
                    }
                    Column(modifier = Modifier.width(with(density) { base.width.toDp() })) {
                        PageCanvas(
                            renderer = renderer,
                            page = index,
                            layoutWidth = base.width,
                            layoutHeight = base.height,
                            baseWidth = base.width,
                            baseHeight = base.height,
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
): PixelRegion? {
    val top = (-itemTop.toFloat()).coerceAtLeast(0f)
    val bottom = (viewportH / zoom - itemTop).coerceIn(0f, pageHeight.toFloat())
    val left = (panX / zoom - pageLeft).coerceAtLeast(0f)
    val right = ((viewportW + panX) / zoom - pageLeft).coerceIn(0f, pageWidth.toFloat())
    val region = PixelRegion(
        left = (left * tileZoom).roundToInt(),
        top = (top * tileZoom).roundToInt(),
        width = ((right - left) * tileZoom).roundToInt(),
        height = ((bottom - top) * tileZoom).roundToInt(),
    )
    return if (region.width <= 0 || region.height <= 0) null else region
}
