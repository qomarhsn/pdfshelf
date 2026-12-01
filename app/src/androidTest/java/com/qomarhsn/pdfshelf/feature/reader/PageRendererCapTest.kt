package com.qomarhsn.pdfshelf.feature.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PageBitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.PdfiumEngine
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.RenderCap
import com.qomarhsn.pdfshelf.core.pdf.TileMath
import com.qomarhsn.pdfshelf.core.pdf.TinyPdf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * M8 on device: the renderer never asks the engine for a page bitmap above [RenderCap]'s bounds,
 * so a long-screenshot page (1080 x 40000 pt) reads without a 77 MB allocation, and its 1:1 tiles
 * still render the page sharply.
 */
class PageRendererCapTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun open(name: String, page: TinyPdf.Page): PdfSession {
        val file = File(context.cacheDir, name).apply { writeBytes(TinyPdf.document(pages = listOf(page))) }
        val outcome = runBlocking { PdfiumEngine(context.contentResolver).open(android.net.Uri.fromFile(file).toString()) }
        return (outcome as OpenOutcome.Opened).session
    }

    private fun ink(bitmap: Bitmap): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.count { it != Color.WHITE && it != 0 }
    }

    @Test
    fun aLongPageIsLaidOutClampedRenderedWithinTheCapAndTiledAtOneToOne() = runBlocking {
        val session = open("cap-long.pdf", TinyPdf.Page(mediaBox = 1080 to 40000))
        try {
            val sizes = session.pageSizes()
            assertEquals(listOf(PdfPageSize(1080, 40000)), sizes)
            val renderer = RendererFactory.Default.create(session, sizes)

            val layout = ReaderGeometry.displaySize(sizes[0], viewportWidth = 720, viewportHeight = 1600, fit = PageFit.WIDTH, zoom = 1f)
            assertEquals(IntSize(720, 23040), layout)
            assertTrue("a 720 x 23040 layout must be capped", renderer.isDownscaled(layout.width, layout.height))

            val budget = PageRenderer.defaultMaxPageBytes(PageBitmapCache.pagesBudget())
            val rendered = renderer.renderSize(layout.width, layout.height)
            assertTrue("rendered ${rendered.width}x${rendered.height}", rendered.height <= RenderCap.MAX_EDGE_PX)
            assertTrue(rendered.width * 4L * rendered.height <= budget)

            val base = renderer.page(0, layout.width, layout.height)
            assertEquals(rendered.width, base.width)
            assertEquals(rendered.height, base.height)

            // The bottom-left corner of the page (PDF y is up) at 1:1 of the layout, as PageCanvas asks for it.
            val tiles = TileMath.layoutTiles(layout.width, layout.height, PixelRegion(0, layout.height - 1600, 720, 1600), zoom = 1f)
            val bottom = tiles.first { it.region.top + it.region.height == layout.height && it.region.left == 0 }
            val tile = renderer.tile(0, layout.width, layout.height, bottom.region, "100")
            assertEquals(512, tile.width)
            assertEquals(512, tile.height)
            assertTrue("tile ink ${ink(tile)}", ink(tile) > 100)
        } finally {
            session.close()
        }
    }

    @Test
    fun aNormalPageIsNeverDownscaled() = runBlocking {
        val session = open("cap-normal.pdf", TinyPdf.Page())
        try {
            val sizes = session.pageSizes()
            val renderer = RendererFactory.Default.create(session, sizes)
            val layout = ReaderGeometry.displaySize(sizes[0], 720, 1600, PageFit.WIDTH, 1f)
            assertEquals(IntSize(720, 360), layout)
            assertFalse(renderer.isDownscaled(layout.width, layout.height))
            val base = renderer.page(0, layout.width, layout.height)
            assertEquals(720, base.width)
            assertEquals(360, base.height)
        } finally {
            session.close()
        }
    }
}
