package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.qomarhsn.pdfshelf.core.pdf.LayoutTile
import com.qomarhsn.pdfshelf.core.pdf.NightFilter
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.TileMath
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/**
 * One page. Always draws the base bitmap scaled to the layout size, and once zoomed past the
 * tile threshold lays 1:1 tiles of the visible region over it: the base keeps the page readable
 * during a pinch, the tiles sharpen it when the gesture settles. Night mode is a ColorMatrix at
 * draw time, never a re-render. [layoutWidth]/[layoutHeight] are the page's size in its parent's
 * pixel space; tiles are rendered at base x [tileZoom] and mapped back into that space.
 */
@Composable
fun PageCanvas(
    renderer: PageRenderer,
    page: Int,
    layoutWidth: Int,
    layoutHeight: Int,
    baseWidth: Int,
    baseHeight: Int,
    viewportZoomed: PixelRegion?,
    tileZoom: Float,
    showTiles: Boolean,
    night: Boolean,
    trueBlack: Boolean,
    modifier: Modifier = Modifier,
    highlights: List<HighlightMark> = emptyList(),
    hits: List<SearchMark> = emptyList(),
    selection: TextSelection? = null,
    onLongPress: ((x: Float, y: Float) -> Unit)? = null,
    onSelectionDrag: ((start: Boolean, x: Float, y: Float) -> Unit)? = null,
) {
    val base by produceState<Bitmap?>(initialValue = null, page, baseWidth, baseHeight) {
        // A page that cannot be rendered (engine failure, or the heap too full right now) shows
        // its paper colour; cancellation must still reach the producer, and an OutOfMemoryError
        // is the one error a renderer can run into on a crowded heap.
        value = try {
            renderer.page(page, baseWidth, baseHeight)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
    val filter = if (night) {
        remember(trueBlack) { ColorFilter.colorMatrix(ColorMatrix(NightFilter.values(trueBlack))) }
    } else {
        null
    }
    // Paper colour before the first render: white by day, its night-mode equivalent after dark.
    val paper = if (night) Color(NightFilter.apply(NightFilter.values(trueBlack), 255, 255, 255)) else Color.White

    val zoomedW = (baseWidth * tileZoom).roundToInt()
    val zoomedH = (baseHeight * tileZoom).roundToInt()
    // A page whose base bitmap had to be rendered below its layout size (long screenshots,
    // posters; see RenderCap) gets 1:1 tiles even at zoom 1, so it is only blurry for the
    // moment before the tiles land.
    val tilesNeeded = showTiles || renderer.isDownscaled(baseWidth, baseHeight)
    val tiles = if (tilesNeeded && viewportZoomed != null) {
        remember(zoomedW, zoomedH, viewportZoomed, layoutWidth, tileZoom) {
            TileMath.layoutTiles(zoomedW, zoomedH, viewportZoomed, zoom = zoomedW.toFloat() / layoutWidth)
        }
    } else {
        emptyList()
    }
    val zoomTag = remember(tileZoom) { (tileZoom * 100).roundToInt().toString() }
    val tileBitmaps = remember { mutableStateMapOf<LayoutTile, Bitmap>() }
    LaunchedEffect(tiles) { tileBitmaps.keys.retainAll(tiles.toSet()) }

    Box(
        modifier = modifier
            .exactSize(layoutWidth, layoutHeight)
            .background(paper)
            .pageTextGestures(selection = selection, onLongPress = onLongPress, onHandleDrag = onSelectionDrag),
    ) {
        base?.let { bitmap ->
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
                colorFilter = filter,
                filterQuality = FilterQuality.Medium,
            )
        }
        tiles.forEach { tile ->
            key(tile) {
                TileProducer(renderer, page, zoomedW, zoomedH, tile, zoomTag) { tileBitmaps[tile] = it }
            }
        }
        if (tileBitmaps.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                tileBitmaps.forEach { (tile, bitmap) ->
                    drawImage(
                        image = bitmap.asImageBitmap(),
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bitmap.width, bitmap.height),
                        dstOffset = IntOffset(tile.layout.left, tile.layout.top),
                        dstSize = IntSize(tile.layout.width, tile.layout.height),
                        filterQuality = FilterQuality.Medium,
                        colorFilter = filter,
                    )
                }
            }
        }
        if (highlights.isNotEmpty() || hits.isNotEmpty() || selection != null) {
            PageMarkLayer(highlights = highlights, hits = hits, selection = selection)
        }
    }
}

/** Renders one tile off the composition and publishes it; cancelled when the tile leaves view. */
@Composable
private fun TileProducer(
    renderer: PageRenderer,
    page: Int,
    drawWidth: Int,
    drawHeight: Int,
    tile: LayoutTile,
    zoomTag: String,
    onBitmap: (Bitmap) -> Unit,
) {
    LaunchedEffect(page, drawWidth, drawHeight, tile, zoomTag) {
        val bitmap = try {
            renderer.tile(page, drawWidth, drawHeight, tile.region, zoomTag)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (bitmap != null) onBitmap(bitmap)
    }
}

/** Sizes a composable to exact pixel dimensions (page and tile sizes are computed in pixels). */
private fun Modifier.exactSize(width: Int, height: Int): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { placeable.place(0, 0) }
}
