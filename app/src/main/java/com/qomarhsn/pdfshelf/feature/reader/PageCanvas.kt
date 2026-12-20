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
import androidx.compose.ui.draw.clipToBounds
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
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.RenderSize
import com.qomarhsn.pdfshelf.core.pdf.TileMath
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/**
 * One page. Always draws the base bitmap scaled to the layout size, and once zoomed past the
 * tile threshold lays 1:1 tiles of the visible region over it: the base keeps the page readable
 * during a pinch, the tiles sharpen it when the gesture settles. Night mode is a ColorMatrix at
 * draw time, never a re-render. [layoutWidth]/[layoutHeight] are the page's size in its parent's
 * pixel space; tiles are rendered at base x [tileZoom] and mapped back into that space.
 *
 * Crop margins (M4): with [crop] the composable sizes itself to the WINDOW item, places the
 * full page at [CropPlacement.offset] inside it (clipped), renders only the content box
 * ([CropPlacement.box]) as the base bitmap, fills the rest with the page's detected paper
 * gray, and keeps gestures and the mark layer in FULL-PAGE coordinates — highlights, search
 * hits, selection and positions never leave full-page fractions. Null [crop] is the
 * byte-for-byte uncropped path.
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
    crop: CropPlacement? = null,
    highlights: List<HighlightMark> = emptyList(),
    hits: List<SearchMark> = emptyList(),
    selection: TextSelection? = null,
    onLongPress: ((x: Float, y: Float) -> Unit)? = null,
    onSelectionDrag: ((start: Boolean, x: Float, y: Float) -> Unit)? = null,
) {
    // The base render covers the full page at the window's fit scale; with crop only the
    // content box region is actually rendered and cached (keyed on the crop placement).
    val baseKey = BaseKey(page, baseWidth, baseHeight, crop)
    val base by produceState<Bitmap?>(initialValue = null, baseKey) {
        // A page that cannot be rendered (engine failure, or the heap too full right now) shows
        // its paper colour; cancellation must still reach the producer, and an OutOfMemoryError
        // is the one error a renderer can run into on a crowded heap.
        value = try {
            val key = baseKey
            val region = key.crop?.box?.let { box ->
                val capped = renderer.renderSize(key.crop.pageWidth, key.crop.pageHeight)
                regionOf(box, capped)
            }
            val fullWidth = key.crop?.pageWidth ?: key.baseWidth
            val fullHeight = key.crop?.pageHeight ?: key.baseHeight
            renderer.page(page, fullWidth, fullHeight, region)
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
    // Paper colour: the page's detected gray when known (night-filtered after dark), the
    // old white otherwise — before the first render and for the window fill around the box.
    val gray = crop?.paperGray
    val paper = if (night) {
        val shade = gray ?: 255
        Color(NightFilter.apply(NightFilter.values(trueBlack), shade, shade, shade))
    } else {
        gray?.let { Color((0xFF shl 24) or (it shl 16) or (it shl 8) or it) } ?: Color.White
    }

    val zoomedW = (baseWidth * tileZoom).roundToInt()
    val zoomedH = (baseHeight * tileZoom).roundToInt()
    // A page whose base bitmap had to be rendered below its layout size (long screenshots,
    // posters; see RenderCap) gets 1:1 tiles even at zoom 1, so it is only blurry for the
    // moment before the tiles land.
    val tilesNeeded = showTiles || renderer.isDownscaled(baseWidth, baseHeight)
    // The tile grid lives in zoomed FULL-PAGE pixels; under crop the full page is
    // [crop.pageWidth] wide in item px, uncropped it is the layout width.
    val tileRatio = if (crop != null) zoomedW.toFloat() / crop.pageWidth else zoomedW.toFloat() / layoutWidth
    val tiles = if (tilesNeeded && viewportZoomed != null) {
        remember(zoomedW, zoomedH, viewportZoomed, tileRatio) {
            TileMath.layoutTiles(zoomedW, zoomedH, viewportZoomed, zoom = tileRatio)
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
            .clipToBounds()
            .background(paper),
    ) {
        base?.let { bitmap ->
            val dst = crop?.let { placement ->
                placement.box?.let { box ->
                    val capped = renderer.renderSize(placement.pageWidth, placement.pageHeight)
                    val left = placement.offset.x + (box.left * capped.width).roundToInt()
                    val top = placement.offset.y + (box.top * capped.height).roundToInt()
                    IntSizePair(
                        offset = IntOffset(left, top),
                        width = (box.width * capped.width).roundToInt().coerceAtLeast(1),
                        height = (box.height * capped.height).roundToInt().coerceAtLeast(1),
                    )
                }
            }
            if (dst == null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                    colorFilter = filter,
                    filterQuality = FilterQuality.Medium,
                )
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawImage(
                        image = bitmap.asImageBitmap(),
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bitmap.width, bitmap.height),
                        dstOffset = dst.offset,
                        dstSize = IntSize(dst.width, dst.height),
                        filterQuality = FilterQuality.Medium,
                        colorFilter = filter,
                    )
                }
            }
        }
        tiles.forEach { tile ->
            key(tile) {
                TileProducer(renderer, page, zoomedW, zoomedH, tile, zoomTag) { tileBitmaps[tile] = it }
            }
        }
        if (tileBitmaps.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cropOffset = crop?.offset ?: IntOffset.Zero
                tileBitmaps.forEach { (tile, bitmap) ->
                    drawImage(
                        image = bitmap.asImageBitmap(),
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bitmap.width, bitmap.height),
                        dstOffset = IntOffset(tile.layout.left + cropOffset.x, tile.layout.top + cropOffset.y),
                        dstSize = IntSize(tile.layout.width, tile.layout.height),
                        filterQuality = FilterQuality.Medium,
                        colorFilter = filter,
                    )
                }
            }
        }
        // Gestures and marks work on the item itself (it always has a real size, so a long
        // press lands even on a page without marks) and map through the full-page frame under
        // crop: their coordinates stay full-page fractions whatever the window shows.
        val frame = crop?.let {
            PageFrame(it.offset.x.toFloat(), it.offset.y.toFloat(), it.pageWidth.toFloat(), it.pageHeight.toFloat())
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pageTextGestures(
                    selection = selection,
                    onLongPress = onLongPress,
                    onHandleDrag = onSelectionDrag,
                    frame = frame,
                ),
        ) {
            if (highlights.isNotEmpty() || hits.isNotEmpty() || selection != null) {
                PageMarkLayer(highlights = highlights, hits = hits, selection = selection, frame = frame)
            }
        }
    }
}

/** Produce-state key: a page's base bitmap depends on its render size and its crop placement. */
private data class BaseKey(
    val page: Int,
    val baseWidth: Int,
    val baseHeight: Int,
    val crop: CropPlacement?,
)

private data class IntSizePair(val offset: IntOffset, val width: Int, val height: Int)

/** The content box as a pixel region of the capped base bitmap. */
private fun regionOf(box: PageRect, size: RenderSize): PixelRegion = PixelRegion(
    left = (box.left * size.width).roundToInt(),
    top = (box.top * size.height).roundToInt(),
    width = (box.width * size.width).roundToInt(),
    height = (box.height * size.height).roundToInt(),
)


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