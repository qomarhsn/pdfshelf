package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineTreeTest {

    private fun entry(title: String, page: Int, vararg children: PdfOutlineEntry) =
        PdfOutlineEntry(title = title, pageIndex = page, level = 0, children = children.toList())

    private val outline = listOf(
        entry(
            "Chapter 1",
            0,
            entry("Section 1.1", 0),
            entry("Section 1.2", 1, entry("Sub 1.2.1", 1)),
        ),
        entry("Chapter 2", 2),
        entry("Part II", -1, entry("Chapter 3", 3)),
    )

    @Test
    fun flattenKeepsDocumentOrderAndRecordsDepth() {
        val flat = OutlineTree.flatten(outline)
        assertEquals(
            listOf("Chapter 1", "Section 1.1", "Section 1.2", "Sub 1.2.1", "Chapter 2", "Part II", "Chapter 3"),
            flat.map { it.title },
        )
        assertEquals(listOf(0, 1, 1, 2, 0, 0, 1), flat.map { it.level })
        assertTrue(flat.all { it.children.isEmpty() })
    }

    @Test
    fun currentEntryIsTheDeepestOneWhosePageHasStarted() {
        val flat = OutlineTree.flatten(outline)
        assertEquals(-1, OutlineTree.currentIndex(flat, page = -5)) // before anything
        assertEquals(1, OutlineTree.currentIndex(flat, page = 0)) // Section 1.1 starts on page 0
        assertEquals(3, OutlineTree.currentIndex(flat, page = 1)) // Sub 1.2.1 on page 1
        assertEquals(4, OutlineTree.currentIndex(flat, page = 2)) // Chapter 2
        assertEquals(6, OutlineTree.currentIndex(flat, page = 3)) // Chapter 3 under the destination-less Part II
        assertEquals(6, OutlineTree.currentIndex(flat, page = 40))
    }

    @Test
    fun entriesWithoutDestinationNeverBecomeCurrent() {
        val flat = OutlineTree.flatten(listOf(entry("Part I", -1), entry("Part II", -1)))
        assertEquals(-1, OutlineTree.currentIndex(flat, page = 4))
    }

    @Test
    fun emptyOutlineHasNoCurrentEntry() {
        assertEquals(-1, OutlineTree.currentIndex(emptyList(), page = 3))
    }
}
