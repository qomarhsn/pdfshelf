package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Selection and search math (PRD F6, F7) without Android: words, spans, snippets, pixels. */
class SelectionMathTest {

    @Test
    fun `long press inside a word selects the whole word`() {
        val text = "The quick brown fox"
        assertEquals(4..8, SelectionMath.wordAt(text, 6))
        assertEquals("word start", 4..8, SelectionMath.wordAt(text, 4))
        assertEquals("word end", 4..8, SelectionMath.wordAt(text, 8))
        assertEquals(16..18, SelectionMath.wordAt(text, 18))
    }

    @Test
    fun `long press in a gap picks the next word, or the previous one at the end`() {
        val text = "The quick brown fox"
        assertEquals("space before quick", 4..8, SelectionMath.wordAt(text, 3))
        assertEquals("space before brown", 10..14, SelectionMath.wordAt(text, 9))
        assertEquals("nothing after the last word", 16..18, SelectionMath.wordAt("$text ", 19))
        assertEquals("trailing punctuation falls back", 0..4, SelectionMath.wordAt("Hello !", 6))
    }

    @Test
    fun `out of range indexes select nothing`() {
        assertEquals(IntRange.EMPTY, SelectionMath.wordAt("Hello", -1))
        assertEquals(IntRange.EMPTY, SelectionMath.wordAt("Hello", 5))
        assertEquals(IntRange.EMPTY, SelectionMath.wordAt("", 0))
    }

    @Test
    fun `hyphens and apostrophes stay inside a word`() {
        assertEquals(0..9, SelectionMath.wordAt("well-known tests", 6))
        assertEquals(8..12, SelectionMath.wordAt("because don't stop", 11))
        assertEquals(8..12, SelectionMath.wordAt("because don’t stop", 11))
    }

    @Test
    fun `span clamps anchor and focus to the text and orders them`() {
        assertEquals(4..8, SelectionMath.span(8, 4, 19))
        assertEquals("clamped to the text", 0..18, SelectionMath.span(-5, 100, 19))
        assertEquals(IntRange.EMPTY, SelectionMath.span(3, 5, 0))
        assertEquals("a caret has no length", 7..7, SelectionMath.span(7, 7, 19))
    }

    @Test
    fun `snippet collapses whitespace and cuts at a word boundary`() {
        assertEquals("Hello world again", SelectionMath.snippet("Hello\n  world   again", 0..20))
        val long = SelectionMath.snippet("alpha beta gamma delta epsilon", 0..30, maxChars = 16)
        assertEquals("alpha beta gamma", long)
        assertTrue(long.length <= 16)
        assertEquals("leading whitespace is trimmed", "quick", SelectionMath.snippet("  quick  ", 0..8, maxChars = 20))
    }

    @Test
    fun `normalized rects map to canvas pixels`() {
        val pixels = SelectionMath.toPixels(PageRect(0.1f, 0.2f, 0.25f, 0.4f), widthPx = 200f, heightPx = 100f)
        assertEquals(PageRect(20f, 20f, 50f, 40f), pixels)
        assertEquals(PageRect(0f, 0f, 0f, 0f), SelectionMath.toPixels(PageRect(0f, 0f, 0f, 0f), 200f, 100f))
    }

    @Test
    fun `search starts at the hit on or after the current page and wraps`() {
        val hits = listOf(hit(0), hit(5), hit(9))
        assertEquals(0, SelectionMath.startIndex(hits, 0))
        assertEquals(1, SelectionMath.startIndex(hits, 4))
        assertEquals(2, SelectionMath.startIndex(hits, 9))
        assertEquals("past the last hit wraps to the start", 0, SelectionMath.startIndex(hits, 20))
        assertEquals(-1, SelectionMath.startIndex(emptyList(), 4))
    }

    @Test
    fun `next and previous cycle through hits`() {
        assertEquals(1, SelectionMath.cycle(0, 3, 1))
        assertEquals(0, SelectionMath.cycle(2, 3, 1))
        assertEquals(2, SelectionMath.cycle(0, 3, -1))
        assertEquals(0, SelectionMath.cycle(-1, 3, 1))
        assertEquals(2, SelectionMath.cycle(-1, 3, -1))
        assertEquals(-1, SelectionMath.cycle(0, 0, 1))
        assertEquals(0, SelectionMath.cycle(0, 1, 1))
    }

    private fun hit(page: Int) = SearchHit(page = page, start = 0, length = 3, rects = emptyList())
}