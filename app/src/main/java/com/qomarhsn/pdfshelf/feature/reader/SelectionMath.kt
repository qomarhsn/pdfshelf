package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.SearchHit

/**
 * Pure text-range and geometry math for selection, highlights and search (PRD F6, F7).
 * Kept free of Android types so the rules are unit-tested on the JVM: word expansion,
 * anchor/focus spans, snippets, normalized-to-pixel mapping and hit cycling.
 */
object SelectionMath {

    private val whitespace = Regex("\\s+")

    /** The word around [index]; taps in a gap take the next word, then the last one. */
    fun wordAt(text: String, index: Int): IntRange {
        if (text.isEmpty() || index !in text.indices) return IntRange.EMPTY
        if (text[index].isWordChar()) {
            var start = index
            while (start > 0 && text[start - 1].isWordChar()) start--
            var end = index
            while (end < text.lastIndex && text[end + 1].isWordChar()) end++
            return start..end
        }
        var right = index
        while (right <= text.lastIndex && !text[right].isWordChar()) right++
        if (right <= text.lastIndex) return wordAt(text, right)
        var left = index
        while (left >= 0 && !text[left].isWordChar()) left--
        return if (left >= 0) wordAt(text, left) else IntRange.EMPTY
    }

    /** Characters that count as part of a word; hyphens and apostrophes stay inside. */
    private fun Char.isWordChar(): Boolean = isLetterOrDigit() || this == '\'' || this == '’' || this == '-'

    /** The selection between a fixed [anchor] and the dragged [focus], clamped to [length]. */
    fun span(anchor: Int, focus: Int, length: Int): IntRange {
        if (length <= 0) return IntRange.EMPTY
        val a = anchor.coerceIn(0, length - 1)
        val f = focus.coerceIn(0, length - 1)
        return minOf(a, f)..maxOf(a, f)
    }

    /** One-line preview of [range]: whitespace collapsed, trimmed, cut at a word boundary. */
    fun snippet(text: String, range: IntRange, maxChars: Int = 160): String {
        if (range.isEmpty() || text.isEmpty()) return ""
        val end = (range.last + 1).coerceAtMost(text.length)
        if (range.first >= end) return ""
        val collapsed = text.substring(range.first, end).replace(whitespace, " ").trim()
        if (collapsed.length <= maxChars) return collapsed
        val cut = collapsed.lastIndexOf(' ', maxChars)
        return collapsed.substring(0, if (cut > maxChars / 2) cut else maxChars).trimEnd()
    }

    /** A normalized page rect placed on a canvas of [widthPx] x [heightPx]. */
    fun toPixels(rect: PageRect, widthPx: Float, heightPx: Float): PageRect = PageRect(
        left = rect.left * widthPx,
        top = rect.top * heightPx,
        right = rect.right * widthPx,
        bottom = rect.bottom * heightPx,
    )

    /**
     * Index of the first hit on or after [page] (document order), wrapping to the first hit
     * when the search has none left. -1 for an empty result.
     */
    fun startIndex(hits: List<SearchHit>, page: Int): Int {
        if (hits.isEmpty()) return -1
        val found = hits.indexOfFirst { it.page >= page }
        return if (found >= 0) found else 0
    }

    /** Next/previous hit index, wrapping at both ends. -1 when there are no hits. */
    fun cycle(current: Int, size: Int, delta: Int): Int {
        if (size <= 0) return -1
        // No active hit yet: "next" lands on the first, "previous" on the last.
        if (current !in 0 until size) return if (delta >= 0) 0 else size - 1
        return ((current + delta) % size + size) % size
    }
}