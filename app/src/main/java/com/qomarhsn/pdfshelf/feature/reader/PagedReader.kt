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
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.TileMath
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
        val viewportW = constraints.maxWidth
        val viewportH = constraints.maxHeight
        val pageSizes = renderer.pageSizes
        val baseSizes = remember(pageSizes, viewportW, viewportH, fit) {
            pageSizes.map { ReaderGeometry.displaySize(it, viewportW, viewportH, fit, 1f) }
        }
        val pagerState = rememberPagerState(
            initialPage = initialPage.coerceIn(0, (pageSizes.size - 1).coerceAtLeast(0)),
        ) { pageSizes.size }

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
                baseWidth = baseSizes[page].width,
                baseHeight = baseSizes[page].height,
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
    baseWidth: Int,
    baseHeight: Int,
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
    val display = ReaderGeometry.displaySize(pageSize, viewportW, viewportH, fit, zoom)
    val settledZoom by produceState(initialValue = zoom, zoom) {
        snapshotFlow { zoom }.debounce(ZOOM_SETTLE_MS_PAGED).collect { value = it }
    }
    val centerX = (viewportW - display.width) / 2
    val centerY = (viewportH - display.height) / 2
    val maxX = ((display.width - viewportW) / 2).coerceAtLeast(0)
    val maxY = ((display.height - viewportH) / 2).coerceAtLeast(0)

    fun clampPan(value: Offset): Offset =
        Offset(value.x.coerceIn(-maxX.toFloat(), maxX.toFloat()), value.y.coerceIn(-maxY.toFloat(), maxY.toFloat()))

    fun zoomAround(centroid: Offset, newZoom: Float) {
        if (newZoom == zoom) return
        val topLeft = Offset(centerX + pan.x, centerY + pan.y)
        val scaled = Offset(
            centroid.x - (centroid.x - topLeft.x) * (newZoom / zoom),
            centroid.y - (centroid.y - topLeft.y) * (newZoom / zoom),
        )
        zoom = newZoom
        val newCenter = ReaderGeometry.displaySize(pageSize, viewportW, viewportH, fit, newZoom).let {
            Offset((viewportW - it.width) / 2f, (viewportH - it.height) / 2f)
        }
        pan = clampPan(scaled - newCenter)
    }

    val left = (centerX + pan.x).roundToInt()
    val top = (centerY + pan.y).roundToInt()
    val visibleLeft = (-left).coerceAtLeast(0)
    val visibleTop = (-top).coerceAtLeast(0)
    val visibleRight = (viewportW - left).coerceIn(0, display.width)
    val visibleBottom = (viewportH - top).coerceIn(0, display.height)
    val viewportZoomed = if (visibleRight > visibleLeft && visibleBottom > visibleTop) {
        PixelRegion(visibleLeft, visibleTop, visibleRight - visibleLeft, visibleBottom - visibleTop)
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
            layoutWidth = baseWidth,
            layoutHeight = baseHeight,
            baseWidth = baseWidth,
            baseHeight = baseHeight,
            viewportZoomed = viewportZoomed,
            tileZoom = settledZoom,
            showTiles = TileMath.usesTiles(zoom),
            night = night,
            trueBlack = trueBlack,
            highlights = highlights,
            hits = hits,
            selection = selection,
            onLongPress = onLongPress,
            onSelectionDrag = onSelectionDrag,
            modifier = Modifier
                .align(Alignment.Center)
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
