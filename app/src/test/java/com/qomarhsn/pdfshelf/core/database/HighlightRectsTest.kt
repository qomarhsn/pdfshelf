package com.qomarhsn.pdfshelf.core.database

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rects JSON in [HighlightEntity] round-trips and never crashes on a bad row. */
class HighlightRectsTest {

    @Test
    fun `rects round trip in order`() {
        val rects = listOf(
            PageRect(0.1f, 0.2f, 0.5f, 0.25f),
            PageRect(0.1f, 0.3f, 0.4f, 0.35f),
        )
        val decoded = HighlightRects.decode(HighlightRects.encode(rects))
        assertEquals(rects, decoded)
    }

    @Test
    fun `swapped edges come back normalized`() {
        val raw = HighlightRects.encode(listOf(PageRect(0.5f, 0.4f, 0.1f, 0.2f)))
        val decoded = HighlightRects.decode(raw)
        assertEquals(listOf(PageRect(0.1f, 0.2f, 0.5f, 0.4f)), decoded)
    }

    @Test
    fun `degenerate rects are dropped`() {
        val raw = HighlightRects.encode(listOf(PageRect(0.2f, 0.2f, 0.2f, 0.4f), PageRect(0f, 0f, 1f, 1f)))
        assertEquals(listOf(PageRect(0f, 0f, 1f, 1f)), HighlightRects.decode(raw))
    }

    @Test
    fun `bad input decodes to an empty list`() {
        assertTrue(HighlightRects.decode(null).isEmpty())
        assertTrue(HighlightRects.decode("").isEmpty())
        assertTrue(HighlightRects.decode("not json").isEmpty())
        assertTrue(HighlightRects.decode("[{\"l\":1,\"t\":2}]").isEmpty())
    }

    @Test
    fun `encoding is compact and forward tolerant`() {
        val raw = HighlightRects.encode(listOf(PageRect(0.25f, 0.5f, 0.75f, 0.6f)))
        assertTrue("no whitespace", raw.none { it.isWhitespace() })
        val withExtra = raw.replace("]}", ",\"x\":1}]")
        assertEquals(1, HighlightRects.decode(withExtra).size)
    }
}