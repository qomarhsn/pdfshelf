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

    // ---- M3-T2: windows ---------------------------------------------------------------

    private val small = List(10) { PdfPageSize(1000, 1400) }

    private fun allText(n: Int, left: Float = 0.1f, top: Float = 0.2f, width: Float = 0.4f) =
        (0 until n).map { result(it, left = left, top = top, width = width) }

    @Test
    fun windowWidthIsMaxOfBookWidthAndContentWidth() {
        val sixty = List(60) { PdfPageSize(1000, 1400) }
        // Content width 300pt everywhere -> W = 300 -> window 300 (page 34 is one of the 18
        // evenly spread samples).
        val results = allText(60, width = 0.3f)
        val windows = CropPlanner.windows(results, sixty)
        assertEquals(300, windows[34].widthPt)
        // One wide page (600pt content) that is NOT among the samples: its own window is
        // 600, the sampled neighbours stay 300 — text size is constant, the wide page shrinks.
        val withWide = results.toMutableList().also { it[30] = result(30, width = 0.6f) }
        val wide = CropPlanner.windows(withWide, sixty)
        assertEquals(600, wide[30].widthPt)
        assertEquals(300, wide[34].widthPt)
    }

    @Test
    fun windowHeightIsTheContentHeight() {
        val windows = CropPlanner.windows(allText(10, top = 0.2f, width = 0.4f), small)
        // height 0.6 x 1400 = 840pt
        assertEquals(840, windows[3].heightPt)
    }

    @Test
    fun placementFollowsSameParityMedianAndClampsInsideTheWindow() {
        // Odd pages sit further left; page 3 (odd) should follow the odd median, not page 2.
        val results = (0 until 10).map { page ->
            if (page % 2 == 1) result(page, left = 0.1f) else result(page, left = 0.2f)
        }
        val windows = CropPlanner.windows(results, small)
        // W = 400, content 400 -> window = content; median left 0.1x1000 = 100pt -> region.left = 0.1
        assertEquals(0.1f, windows[3].region.left, 1e-3f)
        // Even page: median left 0.2x1000 = 200pt
        assertEquals(0.2f, windows[2].region.left, 1e-3f)
    }

    @Test
    fun highRejectedInkUpgradesToLowAndUnionsWithNeighbourMedianBox() {
        // Page 3 rejected most of its ink: union with odd-neighbour median box only grows it.
        val results = allText(10).toMutableList()
        results[3] = result(3, left = 0.3f, top = 0.2f, width = 0.2f, height = 0.4f, rejectedInk = 0.9f)
        val windows = CropPlanner.windows(results, small)
        // median odd box: left 0.1, top 0.2, right 0.5, bottom 0.8; union keeps 0.1..0.5 x 0.2..0.8
        // (page 3's box 0.3..0.5 x 0.2..0.6 is inside it) -> content width = 0.4 -> 400pt window
        assertEquals(400, windows[3].widthPt)
        assertEquals(0.1f, windows[3].content!!.left, 1e-3f)
        assertEquals(0.8f, windows[3].content!!.bottom, 1e-3f)
    }

    @Test
    fun neighbourDriftUpgradesToLowAndUnions() {
        // Page 3's box sits 0.2 from the odd median left (0.1) -> drift > 0.12 -> LOW + union.
        val results = allText(10).toMutableList()
        results[3] = result(3, left = 0.3f, width = 0.4f)
        val windows = CropPlanner.windows(results, small)
        // union of (0.3..0.7) with median (0.1..0.5) = (0.1..0.7): width 0.6 -> window 600pt
        assertEquals(600, windows[3].widthPt)
        assertEquals(0.1f, windows[3].content!!.left, 1e-3f)
    }

    @Test
    fun picturePageWindowIsTheWholePage() {
        val results = allText(10).toMutableList()
        results[2] = result(2, confidence = CropConfidence.PICTURE)
        val windows = CropPlanner.windows(results, small)
        assertEquals(1000, windows[2].widthPt)
        assertEquals(1400, windows[2].heightPt)
        assertEquals(0f, windows[2].region.left, 1e-4f)
        assertEquals(1f, windows[2].region.right, 1e-4f)
    }

    @Test
    fun blankPageWindowBorrowsMedianNeighbourHeight() {
        val results = allText(10).toMutableList()
        results[3] = result(3, confidence = CropConfidence.BLANK)
        val windows = CropPlanner.windows(results, small)
        assertEquals(null, windows[3].content)
        // odd neighbours 1,5,7,9: height 0.6 x 1400 = 840pt
        assertEquals(840, windows[3].heightPt)
        // width: W = 400
        assertEquals(400, windows[3].widthPt)
    }

    @Test
    fun pageWithoutResultFallsBackToTheWholePage() {
        val results = allText(10).filter { it.page != 6 }
        val windows = CropPlanner.windows(results, small)
        assertEquals(1000, windows[6].widthPt)
        assertEquals(1400, windows[6].heightPt)
    }

    @Test
    fun speckPageGetsMedianNeighbourHeightWithCenteredContent() {
        val results = allText(10).toMutableList()
        // A lone catch-digit on page 3, close to the odd median box (no drift) but tiny:
        // 0.05 wide, 0.02 tall (28pt tall vs odd median 840pt).
        results[3] = result(3, left = 0.15f, top = 0.3f, width = 0.05f, height = 0.02f)
        val windows = CropPlanner.windows(results, small)
        assertEquals("speck borrows neighbour height", 840, windows[3].heightPt)
        assertEquals("content itself is kept", 0.05f, windows[3].content!!.width, 1e-4f)
        // Centered: top = 0.3x1400 - (840-28)/2 = 420 - 406 = 14 -> fraction 0.01
        assertEquals(14f / 1400f, windows[3].region.top, 1e-3f)
    }

    // ---- Review: results arrive in analysis order and partially ---------------------------

    @Test
    fun resultsInAnalysisOrderGiveTheSameBookWidthAsPageOrder() {
        // The analyzer starts at the reader's page: 40..99 first, then 0..39. Content width
        // grows with the page number, so looking samples up by list position instead of page
        // number gives a different W.
        val ordered = (0 until 100).map { page -> result(page, width = 0.2f + 0.004f * page) }
        val analysisOrder = ordered.drop(40) + ordered.take(40)
        assertEquals(
            CropPlanner.bookWidth(ordered, sizes)!!,
            CropPlanner.bookWidth(analysisOrder, sizes)!!,
            0.01f,
        )
    }

    @Test
    fun partialResultsCropTheAnalysedPagesAndKeepTheRestWhole() {
        // Pages 5..9 analysed of 10, nothing before them: they must get real windows, and the
        // pages with no result yet keep the whole page, with one window per page.
        val results = (5..9).map { result(it, width = 0.3f) }
        val windows = CropPlanner.windows(results, small)
        assertEquals(10, windows.size)
        assertEquals(PageRect(0f, 0f, 1f, 1f), windows[2].region)
        assertEquals(300, windows[7].widthPt)
        assertEquals(840, windows[7].heightPt)
    }

    @Test
    fun noResultsYetMeansNoWindows() {
        assertEquals(emptyList<CropWindow>(), CropPlanner.windows(emptyList(), small))
    }

    // ---- Review: a window always contains its page's content box ------------------------

    private fun assertContains(window: CropWindow, content: PageRect) {
        val region = window.region
        assertEquals("left edge", true, region.left <= content.left + 1e-3f)
        assertEquals("right edge", true, region.right >= content.right - 1e-3f)
        assertEquals("top edge", true, region.top <= content.top + 1e-3f)
        assertEquals("bottom edge", true, region.bottom >= content.bottom - 1e-3f)
    }

    @Test
    fun aPageWhoseMarginDiffersFromItsNeighboursIsNeverClipped() {
        // Every other odd page has its text at 0.1..0.5; page 5 sits at 0.2..0.6 (a drift
        // below the LOW threshold). Following the neighbours' median left edge alone would put
        // the window at 0.1..0.5 and cut 0.1 of the page off its right side.
        val results = (0 until 10).map { page ->
            if (page == 5) result(page, left = 0.2f, width = 0.4f) else result(page, left = 0.1f, width = 0.4f)
        }
        val windows = CropPlanner.windows(results, small)
        assertContains(windows[5], results[5].box)
    }

    @Test
    fun everyWindowContainsItsContentWhateverTheMarginsDo() {
        val random = java.util.Random(42)
        repeat(30) {
            val results = (0 until 12).map { page ->
                val width = 0.25f + random.nextFloat() * 0.45f
                val left = random.nextFloat() * (1f - width)
                val height = 0.3f + random.nextFloat() * 0.6f
                val top = random.nextFloat() * (1f - height)
                result(page, left = left, top = top, width = width, height = height)
            }
            val windows = CropPlanner.windows(results, List(12) { PdfPageSize(1000, 1400) })
            windows.forEachIndexed { page, window -> assertContains(window, results[page].box) }
        }
    }

    @Test
    fun marginsFarAwayInTheBookDoNotJudgeThisPage() {
        // A book whose margin changes half way (a new chapter, a different scan batch):
        // page 50's neighbours are the pages around it, not pages 300 leaves later.
        val big = List(400) { PdfPageSize(1000, 1400) }
        val results = (0 until 400).map { page ->
            result(page, left = if (page < 100) 0.1f else 0.3f)
        }

        val window = CropPlanner.windows(results, big)[50]

        assertEquals("not LOW: the box is left as detected", results[50].box, window.content)
    }

    @Test
    fun aBigBookPlansQuicklyWhileAnalysisStreamsIn() {
        // The view model re-plans on every analysed page, on the main thread; a whole-book
        // median per page made that seconds long at a few thousand pages (found on device).
        val big = List(5_000) { PdfPageSize(1000, 1400) }
        val results = (0 until 5_000).map { result(it) }

        val start = System.nanoTime()
        repeat(3) { CropPlanner.windows(results, big) }
        val millis = (System.nanoTime() - start) / 1_000_000 / 3

        assertEquals("one planning pass took ${millis}ms", true, millis < 150)
    }
}
