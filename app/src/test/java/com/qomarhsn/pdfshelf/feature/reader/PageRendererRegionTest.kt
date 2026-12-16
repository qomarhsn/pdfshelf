package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Region-aware base rendering (plan M4-T2): the cache key contains the region, the region
 * reaches the session render, and a repeated region is served from the cache.
 */
class PageRendererRegionTest {

    private fun renderer(session: FakePdfSession) = PageRenderer(
        session = session,
        pageSizes = List(3) { PdfPageSize(600, 800) },
        pages = FakeBitmapCache(),
        tiles = FakeBitmapCache(),
    )

    @Test
    fun regionChangesTheCacheKeyAndReachesTheSession() = runTest {
        val session = FakePdfSession(sizeList = List(3) { PdfPageSize(600, 800) })
        val renderer = renderer(session)

        renderer.page(0, 600, 800)
        renderer.page(0, 600, 800)
        assertEquals("uncropped base is cached", 1, session.renders.size)
        assertEquals(null, session.regions.last())

        val box = PixelRegion(0, 0, 300, 400)
        renderer.page(0, 600, 800, box)
        assertEquals("region means a different cache entry", 2, session.renders.size)
        assertEquals("the region reaches the session render", box, session.regions.last())

        renderer.page(0, 600, 800, box)
        assertEquals("same region is cached", 2, session.renders.size)
    }

    @Test
    fun differentRegionsAreCachedSeparately() = runTest {
        val session = FakePdfSession(sizeList = List(3) { PdfPageSize(600, 800) })
        val renderer = renderer(session)

        renderer.page(0, 600, 800, PixelRegion(0, 0, 300, 400))
        renderer.page(0, 600, 800, PixelRegion(300, 0, 300, 400))

        assertEquals(2, session.renders.size)
        assertEquals(PixelRegion(300, 0, 300, 400), session.regions.last())
    }
}