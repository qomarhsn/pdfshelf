package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Planner unit tests (plan M3-T1/T2): book width percentile and per-page windows. */
class CropPlannerTest {

    private val sizes = List(100) { PdfPageSize(1000, 1400) }

    private fun result(
        page: Int,
        left: Float = 0.1f,
        top: Float = 0.2f,
        width: Float = 0.4f,
        height: Float = 0.6f,
        confidence: CropConfidence = CropConfidence.OK,
        rejectedInk: Float = 0f,
    ) = CropResult(
        page = page,
        box = PageRect(left, top, (left + width).coerceAtMost(1f), (top + height).coerceAtMost(1f)),
        paper = 255,
        confidence = confidence,
        rejectedInk = rejectedInk,
    )

    // ---- M3-T1: bookWidth -----------------------------------------------------------

    @Test
    fun bookWidthIsThePercentileOfSampledContentWidths() {
        val results = (0 until 100).map { result(it) } // every page: 0.4 x 1000pt = 400pt
        assertEquals(400f, CropPlanner.bookWidth(results, sizes)!!, 0.5f)
    }

    @Test
    fun coversAreNeverSampled() {
        val results = (0 until 100).map { page ->
            if (page < 2) result(page, width = 0.9f) else result(page)
        }
        assertEquals(400f, CropPlanner.bookWidth(results, sizes)!!, 0.5f)
    }

    @Test
    fun blankPagesAreSkippedAndTooFewQualifyingPagesGiveNull() {
        // Pages 2..91 blank: the evenly spread samples land on 2,7,...,95 — only 95
        // qualifies, which is under the 3-page floor.
        val results = (0 until 100).map { page ->
            if (page in 2..91) result(page, confidence = CropConfidence.BLANK) else result(page)
        }
        assertNull(CropPlanner.bookWidth(results, sizes))
    }

    @Test
    fun picturePagesAreSkipped() {
        val results = (0 until 100).map { page ->
            if (page % 2 == 0 && page >= 2) {
                // Every other non-cover page is a picture; the samples still hit >= 3 text pages.
                result(page, confidence = CropConfidence.PICTURE)
            } else {
                result(page)
            }
        }
        assertEquals(400f, CropPlanner.bookWidth(results, sizes)!!, 0.5f)
    }

    @Test
    fun lowPagesCountTowardTheWidth() {
        val results = (0 until 100).map { page ->
            if (page % 2 == 1) result(page, confidence = CropConfidence.LOW) else result(page)
        }
        assertEquals(400f, CropPlanner.bookWidth(results, sizes)!!, 0.5f)
    }

    @Test
    fun tinyBookWithTooFewTextPagesGivesNull() {
        val five = List(5) { PdfPageSize(1000, 1400) }
        val results = (0 until 5).map { page ->
            if (page in 2..3) result(page, confidence = CropConfidence.BLANK) else result(page)
        }
        assertNull(CropPlanner.bookWidth(results, five))
    }

    @Test
    fun widthIsExpressedInPdfPoints() {
        val a4 = List(30) { PdfPageSize(595, 842) }
        val results = (0 until 30).map { result(it) } // 0.4 x 595 = 238pt
        assertEquals(238f, CropPlanner.bookWidth(results, a4)!!, 0.5f)
    }
}