package com.qomarhsn.pdfshelf.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page-bitmap cap that keeps long-screenshot and poster pages inside the heap budget (M8). */
class RenderCapTest {

    private val mb = 1024 * 1024

    @Test
    fun `a normal page keeps its size exactly`() {
        assertEquals(RenderSize(720, 1018), RenderCap.fit(720, 1018, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX))
        assertEquals(RenderSize(1600, 2263), RenderCap.fit(1600, 2263, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX))
    }

    @Test
    fun `a long page is bounded by bytes and by the longest edge`() {
        // 720 x 26666 (77 MB): the edge bound is the tighter one -> 8192 px tall, aspect kept.
        val long = RenderCap.fit(720, 26666, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX)
        assertEquals(8192, long.height)
        assertTrue("width ${long.width}", long.width in 220..223)
        assertTrue(long.width * 4L * long.height <= 16L * mb)

        // 4000 x 4000 (61 MiB) fits the edge bound but not the byte budget -> exactly the budget.
        val square = RenderCap.fit(4000, 4000, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX)
        assertEquals(RenderSize(2048, 2048), square)
        assertEquals(16L * mb, square.width * 4L * square.height)

        // A huge poster page (200 in) at a wide window: both bounds, bytes win.
        val poster = RenderCap.fit(3600, 3600, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX)
        assertTrue(poster.width * 4L * poster.height <= 16L * mb)
        assertEquals(poster.width, poster.height)
    }

    @Test
    fun `a degenerate size still yields at least one pixel`() {
        assertEquals(RenderSize(1, 1), RenderCap.fit(0, 0, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX))
        assertEquals(RenderSize(1, 8192), RenderCap.fit(1, 14400, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX))
    }

    @Test
    fun `the aspect ratio survives within a pixel`() {
        val capped = RenderCap.fit(720, 23040, maxBytes = 16 * mb, maxEdge = RenderCap.MAX_EDGE_PX)
        val expectedWidth = 720.0 * capped.height / 23040
        assertTrue("width ${capped.width} vs $expectedWidth", Math.abs(capped.width - expectedWidth) <= 1.0)
    }
}
