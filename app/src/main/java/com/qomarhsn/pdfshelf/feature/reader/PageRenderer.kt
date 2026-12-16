package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PageBitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.RenderCap
import com.qomarhsn.pdfshelf.core.pdf.RenderSize

/**
 * The rendering face of an open document for the composables: full-page bitmaps at the
 * fit-width resolution and 1:1 tiles for zoomed pages, each behind a byte-budgeted cache.
 * Keys carry the render size so a viewport change never serves a stale resolution.
 *
 * M8: a page bitmap never exceeds [maxPageBytes] or [RenderCap.MAX_EDGE_PX] on its longest edge
 * (see [RenderCap]); the view scales such a bitmap up to the layout size, and the tile layer
 * covers it with 1:1 tiles even at zoom 1 ([isDownscaled]).
 */
class PageRenderer(
    val session: PdfSession,
    val pageSizes: List<PdfPageSize>,
    private val pages: BitmapCache,
    private val tiles: BitmapCache,
    /** ARGB bytes one page bitmap may take; half of the page cache budget by default. */
    private val maxPageBytes: Int = defaultMaxPageBytes(PageBitmapCache.pagesBudget()),
    /** Counts visible renders so crop analysis can yield to them (M3). */
    val renderGate: com.qomarhsn.pdfshelf.core.pdf.crop.RenderGate =
        com.qomarhsn.pdfshelf.core.pdf.crop.RenderGate(),
) {

    /** Pixel size page is rendered at for a layout of [widthPx] x [heightPx]: capped, aspect kept. */
    fun renderSize(widthPx: Int, heightPx: Int): RenderSize =
        RenderCap.fit(widthPx, heightPx, maxPageBytes, RenderCap.MAX_EDGE_PX)

    /** True when the base bitmap is smaller than its layout box, so tiles are what keeps it sharp. */
    fun isDownscaled(widthPx: Int, heightPx: Int): Boolean {
        val size = renderSize(widthPx, heightPx)
        return size.width != widthPx || size.height != heightPx
    }

    /**
     * The base bitmap of [index] at fit resolution, or only the [region] of it when crop
     * margins are on (M4: the content box renders, the rest of the window is paper). The
     * region is part of the cache key, so a cropped page and its full-page neighbour never
     * share an entry.
     */
    suspend fun page(index: Int, baseWidthPx: Int, baseHeightPx: Int, region: PixelRegion? = null): Bitmap {
        val size = renderSize(baseWidthPx, baseHeightPx)
        // The uncropped key keeps its historical form; the region only appears when set.
        val key = buildString {
            append(index).append(':').append(size.width).append(':').append(size.height)
            if (region != null) {
                append(":r").append(region.left).append(',').append(region.top)
                    .append(',').append(region.width).append(',').append(region.height)
            }
        }
        return pages.get(key) {
            renderGate.visible { session.render(index, size.width, size.height, region) }
        }
    }

    /** One tile ([region] of the zoomed page) of page [index]; [zoomTag] keys the zoom level. */
    suspend fun tile(index: Int, drawWidthPx: Int, drawHeightPx: Int, region: PixelRegion, zoomTag: String): Bitmap =
        tiles.get("$index:$zoomTag:${region.left},${region.top} ${region.width}x${region.height}") {
            renderGate.visible { session.render(index, drawWidthPx, drawHeightPx, region) }
        }

    fun clear() {
        pages.clear()
        tiles.clear()
    }

    companion object {
        /** Half of the page cache: one page can never crowd out every other page on screen. */
        fun defaultMaxPageBytes(pagesBudget: Int): Int = (pagesBudget / 2).coerceAtLeast(PageBitmapCache.MB)
    }
}

/** Creates a renderer with heap-budgeted caches; tests plug in their own caches. */
fun interface RendererFactory {
    fun create(session: PdfSession, pageSizes: List<PdfPageSize>): PageRenderer

    companion object {
        val Default: RendererFactory = RendererFactory { session, pageSizes ->
            val pagesBudget = PageBitmapCache.pagesBudget()
            PageRenderer(
                session = session,
                pageSizes = pageSizes,
                pages = PageBitmapCache(pagesBudget),
                tiles = PageBitmapCache(PageBitmapCache.tilesBudget()),
                maxPageBytes = PageRenderer.defaultMaxPageBytes(pagesBudget),
            )
        }
    }
}
