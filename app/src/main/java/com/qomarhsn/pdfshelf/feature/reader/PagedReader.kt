package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.TileMath
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Paged reading (PRD F5): one page per HorizontalPager page (RTL aware through the pager), each
 * with its own zoom and pan. While a page is zoomed in it pans itself and the pager waits; at
 * zoom 1 swipes turn pages as usual. The page's zoom is screen-local and reported up.
 */
@Composable
fun PagedReader(
    renderer: PageRenderer,
    initialPage: Int,
    fit: PageFit,
    pageZoom: Map<Int, Float>,
    night: Boolean,
    trueBlack: Boolean,
    highlights: List<HighlightMark>,
    searchMarks: List<SearchMark>,
    selection: TextSelection?,
    cropWindows: List<CropWindow>,
    onCropVisiblePages: (Set<Int>) -> Unit,
    onLongPress: (page: Int, x: Float, y: Float) -> Unit,
    onSelectionDrag: (start: Boolean, page: Int, x: Float, y: Float) -> Unit,
    jumps: StateFlow<ReaderJump?>,
    onJumpConsumed: () -> Unit,
    onPosition: (ReaderPosition) -> Unit,
    onZoomChanged: (page: Int, zoom: Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val viewportW = constraints.maxWidth
        val viewportH = constraints.maxHeight
        val pageSizes = renderer.pageSizes
        val hasCrop = cropWindows.isNotEmpty()
        val safePadPx = with(density) { ReaderGeometry.CROP_SAFE_PADDING_DP.dp.roundToPx() }
        // Crop on: the window replaces the page in layout (SPEC "item and fit sizes come
        // from the window"), with a display-only safe pad; crop off: today's page-fit sizes.
        val baseSizes = remember(pageSizes, viewportW, viewportH, fit, cropWindows, safePadPx) {
            pageSizes.mapIndexed { index, size ->
                val window = cropWindows.getOrNull(index)
                if (window != null) {
                    ReaderGeometry.displaySize(window.pageSize, viewportW, viewportH, fit, 1f, safePadPx)
                } else {
                    ReaderGeometry.displaySize(size, viewportW, viewportH, fit, 1f)
                }
            }
        }
        // The pages actually on screen (one when settled, two mid-swipe): the ViewModel keeps
        // their crop boxes unchanged while shown. Off-screen neighbours the pager pre-composes
        // are NOT on screen, so they take their final box before the swipe reaches them.
        val pagerState = rememberPagerState(
            initialPage = initialPage.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0)),
        ) { pageSizes.size }
        LaunchedEffect(hasCrop) {
            snapshotFlow { pagerState.layoutInfo.visiblePagesInfo.map { it.index }.toSet() }.collect { shown ->
                onCropVisiblePages(if (hasCrop) shown else emptySet())
            }
        }

        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }.collect { onPosition(ReaderPosition(it, 0f)) }
        }
        // Restores and jumps (outline, bookmarks, scrubber, page dialog). collectLatest keeps a
        // live scrubber drag smooth: newer jumps replace one still settling, and the newest one
        // always lands exactly.
        LaunchedEffect(jumps) {
            jumps.filterNotNull().collectLatest { jump ->
                pagerState.scrollToPage(jump.page)
                onJumpConsumed()
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            key = { it },
        ) { page ->
            PagedPage(
                renderer = renderer,
                page = page,
                pageSize = pageSizes[page],
                window = cropWindows.getOrNull(page),
                baseWidth = baseSizes[page].width,
                baseHeight = baseSizes[page].height,
                safePaddingPx = if (cropWindows.getOrNull(page) != null) safePadPx else 0,
                initialZoom = pageZoom[page] ?: 1f,
                fit = fit,
                viewportW = viewportW,
                viewportH = viewportH,
                night = night,
                trueBlack = trueBlack,
                highlights = highlights.filter { it.page == page },
                hits = searchMarks.filter { it.page == page },
                selection = selection?.takeIf { it.page == page },
                onLongPress = { x, y -> onLongPress(page, x, y) },
                onSelectionDrag = { start, x, y -> onSelectionDrag(start, page, x, y) },
                onTap = onTap,
                onZoomChanged = { onZoomChanged(page, it) },
            )
        }
    }
}

@Composable
private fun PagedPage(
    renderer: PageRenderer,
    page: Int,
    pageSize: PdfPageSize,
    window: CropWindow?,
    baseWidth: Int,
    baseHeight: Int,
    safePaddingPx: Int,
    initialZoom: Float,
    fit: PageFit,
    viewportW: Int,
    viewportH: Int,
    night: Boolean,
    trueBlack: Boolean,
    highlights: List<HighlightMark>,
    hits: List<SearchMark>,
    selection: TextSelection?,
    onLongPress: (x: Float, y: Float) -> Unit,
    onSelectionDrag: (start: Boolean, x: Float, y: Float) -> Unit,
    onTap: () -> Unit,
    onZoomChanged: (Float) -> Unit,
) {
    var zoom by remember(page) { mutableFloatStateOf(initialZoom) }
    // Page top-left on screen relative to its centred rest position.
    var pan by remember(page) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(zoom) { onZoomChanged(zoom) }
    // Crop on: the item shows the window; crop off: the page itself (identical shapes then).
    val pad = if (window != null) safePaddingPx else 0
    val usableW = (viewportW - 2 * pad).coerceAtLeast(1)
    val usableH = (viewportH - 2 * pad).coerceAtLeast(1)
    val layoutSize = window?.let { windowSize ->
        ReaderGeometry.displaySize(windowSize.pageSize, viewportW, viewportH, fit, zoom, pad)
    } ?: ReaderGeometry.displaySize(pageSize, viewportW, viewportH, fit, zoom)
    val placement = remember(window, pageSize, baseWidth, fit, viewportW, viewportH) {
        ReaderGeometry.cropPlacement(window, pageSize, itemWidth = baseWidth)
    }
    val settledZoom by produceState(initialValue = zoom, zoom) {
        snapshotFlow { zoom }.debounce(ZOOM_SETTLE_MS_PAGED).collect { value = it }
    }
    val centerX = pad + (usableW - layoutSize.width) / 2
    val centerY = pad + (usableH - layoutSize.height) / 2
    val maxX = ((layoutSize.width - usableW) / 2f).coerceAtLeast(0f)
    val maxY = ((layoutSize.height - usableH) / 2f).coerceAtLeast(0f)

    fun clampPan(value: Offset): Offset =
        Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))

    fun zoomAround(centroid: Offset, newZoom: Float) {
        if (newZoom == zoom) return
        val topLeft = Offset(centerX + pan.x, centerY + pan.y)
        val scaled = Offset(
            centroid.x - (centroid.x - topLeft.x) * (newZoom / zoom),
            centroid.y - (centroid.y - topLeft.y) * (newZoom / zoom),
        )
        zoom = newZoom
        val shownSize = window?.let { windowSize ->
            ReaderGeometry.displaySize(windowSize.pageSize, viewportW, viewportH, fit, newZoom, pad)
        } ?: ReaderGeometry.displaySize(pageSize, viewportW, viewportH, fit, newZoom)
        val newCenter = Offset(
            pad + (usableW - shownSize.width) / 2f,
            pad + (usableH - shownSize.height) / 2f,
        )
        pan = clampPan(scaled - newCenter)
    }

    val left = (centerX + pan.x).roundToInt()
    val top = (centerY + pan.y).roundToInt()
    val visibleLeft = (-left).coerceAtLeast(0)
    val visibleTop = (-top).coerceAtLeast(0)
    val visibleRight = (viewportW - left).coerceIn(0, layoutSize.width)
    val visibleBottom = (viewportH - top).coerceIn(0, layoutSize.height)

    // The tile viewport in zoomed FULL-PAGE pixels (SPEC: the intersection of screen and
    // content box). Uncropped, item pixels are page pixels and this is today's region.
    val viewportZoomed = if (visibleRight > visibleLeft && visibleBottom > visibleTop) {
        val full = placement?.takeIf { it.box != null }
        if (full == null) {
            PixelRegion(visibleLeft, visibleTop, visibleRight - visibleLeft, visibleBottom - visibleTop)
        } else {
            val box = full.box!!
            // Item pixels at [zoom] -> page pixels at 1 (the page sits at [offset]) ->
            // clamp to the content box -> tile pixels (page px x [settledZoom]).
            fun toPagePx(v: Int, axisOffset: Int): Float = (v - axisOffset * zoom) / zoom
            fun low(v: Int, axisOffset: Int, edge: Float): Int =
                (toPagePx(v, axisOffset).coerceAtLeast(edge) * settledZoom).roundToInt()
            fun high(v: Int, axisOffset: Int, edge: Float): Int =
                (toPagePx(v, axisOffset).coerceAtMost(edge) * settledZoom).roundToInt()
            val l = low(visibleLeft, full.offset.x, box.left * full.pageWidth)
            val t = low(visibleTop, full.offset.y, box.top * full.pageHeight)
            val r = high(visibleRight, full.offset.x, box.right * full.pageWidth)
            val b = high(visibleBottom, full.offset.y, box.bottom * full.pageHeight)
            if (r > l && b > t) PixelRegion(l, t, r - l, b - t) else null
        }
    } else {
        null
    }

    // A zoomed page pans freely; a fit-width page taller than the screen pans vertically
    // only, so horizontal swipes still reach the pager.
    val dragHandler: ((Offset) -> Boolean)? = when {
        zoom > 1f -> ({ delta ->
            pan = clampPan(pan + delta)
            true
        })
        maxY > 0 -> ({ delta ->
            pan = clampPan(pan + Offset(0f, delta.y))
            abs(delta.y) >= abs(delta.x)
        })
        else -> null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .readerGestures(
                onTransform = { centroid, delta, zoomChange ->
                    zoomAround(centroid, ZoomMath.clamp(zoom * zoomChange))
                    pan = clampPan(pan + delta)
                },
                onTap = onTap,
                onDoubleTap = { tap -> zoomAround(tap, if (zoom > 1f) 1f else ZoomMath.DOUBLE_TAP) },
                onDrag = dragHandler,
            ),
    ) {
        PageCanvas(
            renderer = renderer,
            page = page,
            // The item is laid out at its zoom-1 size; the graphics layer below applies the
            // zoom ([layoutSize] is the zoomed size, for pan limits and tile maths only).
            layoutWidth = baseWidth,
            layoutHeight = baseHeight,
            baseWidth = placement?.pageWidth ?: baseWidth,
            baseHeight = placement?.pageHeight ?: baseHeight,
            viewportZoomed = viewportZoomed,
            tileZoom = settledZoom,
            showTiles = TileMath.usesTiles(zoom),
            night = night,
            trueBlack = trueBlack,
            crop = placement,
            highlights = highlights,
            hits = hits,
            selection = selection,
            onLongPress = onLongPress,
            onSelectionDrag = onSelectionDrag,
            modifier = Modifier
                .align(Alignment.Center)
                .testTag("reader-page-$page")
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                    transformOrigin = TransformOrigin.Center
                },
        )
    }
}

private const val ZOOM_SETTLE_MS_PAGED = 150L
