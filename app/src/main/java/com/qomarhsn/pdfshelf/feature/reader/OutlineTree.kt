package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry

/** Table of contents helpers (PRD F9): a flat, indented list plus the current section. */
object OutlineTree {

    /** Depth-first in document order; [PdfOutlineEntry.level] carries the indentation. */
    fun flatten(entries: List<PdfOutlineEntry>): List<PdfOutlineEntry> {
        val out = ArrayList<PdfOutlineEntry>()
        fun walk(items: List<PdfOutlineEntry>, level: Int) {
            items.forEach { item ->
                out += item.copy(level = level, children = emptyList())
                walk(item.children, level + 1)
            }
        }
        walk(entries, 0)
        return out
    }

    /**
     * Index in a flattened outline of the entry the reader is in: the last entry (in document
     * order) whose page has started. Entries without a destination (-1) never count, so a
     * destination-less part heading still resolves to the chapter below it. -1 when none.
     */
    fun currentIndex(flat: List<PdfOutlineEntry>, page: Int): Int {
        var current = -1
        flat.forEachIndexed { index, entry ->
            if (entry.pageIndex in 0..page) current = index
        }
        return current
    }
}
