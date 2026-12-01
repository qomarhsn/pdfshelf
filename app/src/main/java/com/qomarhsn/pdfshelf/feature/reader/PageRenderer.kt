package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PageBitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion

/**
 * The rendering face of an open document for the composables: full-page bitmaps at the
 * fit-width resolution and 1:1 tiles for zoomed pages, each behind a byte-budgeted cache.
 * Keys carry the size so a viewport change never serves a stale resolution.
 */
class PageRenderer(
    val session: PdfSession,
    val pageSizes: List<PdfPageSize>,
    private val pages: BitmapCache,
    private val tiles: BitmapCache,
) {

    suspend fun page(index: Int, baseWidthPx: Int, baseHeightPx: Int): Bitmap =
        pages.get("$index:$baseWidthPx:$baseHeightPx") { session.render(index, baseWidthPx, baseHeightPx) }

    /** One tile ([region] of the zoomed page) of page [index]; [zoomTag] keys the zoom level. */
    suspend fun tile(index: Int, drawWidthPx: Int, drawHeightPx: Int, region: PixelRegion, zoomTag: String): Bitmap =
        tiles.get("$index:$zoomTag:${region.left},${region.top} ${region.width}x${region.height}") {
            session.render(index, drawWidthPx, drawHeightPx, region)
        }

    fun clear() {
        pages.clear()
        tiles.clear()
    }
}

/** Creates a renderer with heap-budgeted caches; tests plug in their own caches. */
fun interface RendererFactory {
    fun create(session: PdfSession, pageSizes: List<PdfPageSize>): PageRenderer

    companion object {
        val Default: RendererFactory = RendererFactory { session, pageSizes ->
            PageRenderer(
                session = session,
                pageSizes = pageSizes,
                pages = PageBitmapCache(PageBitmapCache.pagesBudget()),
                tiles = PageBitmapCache(PageBitmapCache.tilesBudget()),
            )
        }
    }
}
