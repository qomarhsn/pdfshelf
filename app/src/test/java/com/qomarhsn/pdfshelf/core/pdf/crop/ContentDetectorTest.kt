package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Detector unit tests on synthetic pages (plan Milestone 1). */
class ContentDetectorTest {

    /** Plan M1-T1: a plain text page's box covers the block plus the 1.5%-width pad. */
    @Test
    fun plainTextPageBoxCoversTheBlockPlusPad() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals(CropConfidence.OK, d.confidence)
        // Pad = 1.5% of page width = 15 px on every side (SPEC rule 9).
        assertEquals(185f / 1000f, d.box.left, 1e-3f)
        assertEquals(815f / 1000f, d.box.right, 1e-3f)
        assertEquals(285f / 1400f, d.box.top, 1e-3f)
        assertEquals(1115f / 1400f, d.box.bottom, 1e-3f)
        assertTrue("paper ${d.paper}", d.paper > 200 && d.paper <= 255)
        assertTrue("rejected ${d.rejectedInk}", d.rejectedInk < 0.05f)
    }

    /** Plan M1-T2: a black scanner border peels away; the box matches the borderless page. */
    @Test
    fun blackBorderPeelsAndBoxMatchesTheBorderlessPage() {
        val bordered = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(bordered, left = 200, top = 300, right = 800, bottom = 1100)
        SyntheticPages.blackBorder(bordered, thickness = 40)
        val plain = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(plain, left = 200, top = 300, right = 800, bottom = 1100)

        val d = ContentDetector.detect(bordered.data, bordered.width, bordered.height)
        val expected = ContentDetector.detect(plain.data, plain.width, plain.height)

        assertEquals(expected.box, d.box)
        assertEquals(CropConfidence.OK, d.confidence)
    }

    /** Plan M1-T3: isolated dust specks vanish; the text box is untouched. */
    @Test
    fun isolatedDustSpecksAreDroppedButBoxKeepsText() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        listOf(
            30 to 30, 940 to 30, 30 to 1370, 940 to 1370,
            500 to 30, 500 to 1370, 940 to 700, 30 to 700,
            150 to 150, 850 to 150, 150 to 1330, 850 to 1330,
        ).forEach { (x, y) -> SyntheticPages.speck(img, x, y) }

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals(185f / 1000f, d.box.left, 1e-3f)
        assertEquals(815f / 1000f, d.box.right, 1e-3f)
        assertEquals(285f / 1400f, d.box.top, 1e-3f)
        assertEquals(1115f / 1400f, d.box.bottom, 1e-3f)
        assertTrue("rejected ${d.rejectedInk}", d.rejectedInk > 0f && d.rejectedInk < 0.05f)
    }

    /** Plan M1-T3: an Arabic-style letter keeps its dot below it — never drop by size alone. */
    @Test
    fun arabicStyleDotUnderALetterIsKept() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        // A letter hanging below the block, its dot 10px further down, too far from the
        // block's glyphs to be saved by them: only the letter's own presence keeps the dot.
        SyntheticPages.glyph(img, 500, 1140)
        SyntheticPages.speck(img, 500, 1162)

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals(
            "dot must pull the bottom down past the letter",
            (1162 + 2 + 15) / 1400f,
            d.box.bottom,
            1e-3f,
        )
    }

    /** Plan M1-T3: punctuation-sized marks just outside the block stay in the box. */
    @Test
    fun punctuationSizedMarksNearLineEndsAreKept() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        SyntheticPages.speck(img, 183, 496) // left of the block, beside a line of glyphs
        SyntheticPages.speck(img, 815, 496) // right of the block, beside the same line

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals("left mark must widen the box", (183 - 15) / 1000f, d.box.left, 1e-3f)
        assertEquals("right mark must widen the box", (815 + 2 + 15) / 1000f, d.box.right, 1e-3f)
    }

    /** Plan M1-T4: a neighbour page's sliver, cut by the left edge, is dropped. */
    @Test
    fun neighbourSliverCutByTheEdgeIsDropped() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        // The neighbour page peeking in: thin vertical strokes flush with x=0, one per line.
        for (rowY in 300..488 step 26) SyntheticPages.rect(img, 0, rowY, 2, rowY + 11)

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals("sliver must not widen the box", 185f / 1000f, d.box.left, 1e-3f)
        assertEquals(CropConfidence.OK, d.confidence)
    }

    /** Plan M1-T4: the same cluster, NOT cut by the edge, is real content. */
    @Test
    fun edgeClusterNotCutByTheEdgeIsKept() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        for (rowY in 300..488 step 26) SyntheticPages.rect(img, 10, rowY, 12, rowY + 11)

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals("kept cluster must reach the page's left edge", 0f, d.box.left, 1e-3f)
    }

    /** Plan M1-T4: a long thin line on the page edge is junk; the same line mid-page stays. */
    @Test
    fun edgeHairlineIsDroppedButTheSameLineMidPageIsKept() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        // 351x3 hairline on the top edge — short enough that the peeler ignores it.
        SyntheticPages.rect(img, 100, 0, 450, 2)

        val d = ContentDetector.detect(img.data, img.width, img.height)
        assertEquals("edge hairline must not pull the top up", 285f / 1400f, d.box.top, 1e-3f)

        val kept = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(kept, left = 200, top = 300, right = 800, bottom = 1100)
        SyntheticPages.rect(kept, 300, 1150, 650, 1152) // same shape, touching no edge
        val d2 = ContentDetector.detect(kept.data, kept.width, kept.height)
        assertEquals("mid-page line is content", (1152 + 1 + 15) / 1400f, d2.box.bottom, 1e-3f)
    }

    /**
     * Plan M1-T5 (SPEC rule 9): margin notes, headers and page numbers are content — the
     * box must cover all of them, never just the main text block.
     */
    @Test
    fun marginNotesHeadersAndPageNumbersStayInTheBox() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100)
        // A vertical margin note (Qur'anic/kitab style) in the left margin, off the edge.
        SyntheticPages.textBlock(img, left = 40, top = 400, right = 80, bottom = 600)
        // A header line above the block and a page number below it.
        SyntheticPages.rect(img, 200, 60, 800, 63)
        SyntheticPages.textBlock(img, left = 480, top = 1330, right = 530, bottom = 1342)

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertTrue("margin note must set the left edge: ${d.box.left}", d.box.left <= 25f / 1000f)
        assertTrue("header must set the top edge: ${d.box.top}", d.box.top <= 45f / 1400f)
        assertTrue("page number must set the bottom: ${d.box.bottom}", d.box.bottom >= (1342 + 15) / 1400f)
        assertEquals("right edge unchanged", 815f / 1000f, d.box.right, 1e-3f)
        assertEquals(CropConfidence.OK, d.confidence)
    }

    /** Plan M1-T6 (SPEC rule: no ink anywhere = BLANK). */
    @Test
    fun blankPageIsBlankWithFullPageBox() {
        val img = SyntheticPages.blank(1000, 1400)
        val d = ContentDetector.detect(img.data, img.width, img.height)
        assertEquals(CropConfidence.BLANK, d.confidence)
        assertEquals(PageRect(0f, 0f, 1f, 1f), d.box)
    }

    /** Plan M1-T6 (SPEC: ink over 35% of the area is a picture — full page, never cropped). */
    @Test
    fun picturePageIsPictureWithFullPageBox() {
        val img = SyntheticPages.blank(1000, 1400)
        SyntheticPages.rect(img, 200, 300, 899, 1099) // 700x800 = 40% of the page

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals(CropConfidence.PICTURE, d.confidence)
        assertEquals(PageRect(0f, 0f, 1f, 1f), d.box)
    }

    /**
     * Plan M1-T6, corrected per SPEC step 1: a mostly-dark page whose LIGHT STROKES CLEARLY
     * FORM TEXT is inverted and detected normally — the crop is positionally identical, and
     * a dark box around white text would be wrong. (The plan's original expectation of
     * PICTURE here contradicted the SPEC; see the ledger ruling.)
     */
    @Test
    fun invertedTextScanIsDetectedOnTheInvertedImage() {
        val img = GrayImage(1000, 1400).also { it.fill(40f / 255f) } // dark paper
        // Light strokes forming text, same geometry as the plain page of M1-T1.
        SyntheticPages.textBlock(img, left = 200, top = 300, right = 800, bottom = 1100, value = 220f / 255f)

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals("light text strokes must be detected, not feared", CropConfidence.OK, d.confidence)
        assertEquals(185f / 1000f, d.box.left, 1e-3f)
        assertEquals(815f / 1000f, d.box.right, 1e-3f)
        assertEquals(285f / 1400f, d.box.top, 1e-3f)
        assertEquals(1115f / 1400f, d.box.bottom, 1e-3f)
    }

    /** Plan M1-T6 (SPEC step 1's "else"): dark page, light pixels form NO text → PICTURE. */
    @Test
    fun darkPageWithoutLightTextIsPicture() {
        val img = GrayImage(1000, 1400).also { it.fill(40f / 255f) } // dark paper
        SyntheticPages.rect(img, 400, 600, 599, 749, 220f / 255f) // one big light blob

        val d = ContentDetector.detect(img.data, img.width, img.height)

        assertEquals("never trust a crop a dark page did not earn", CropConfidence.PICTURE, d.confidence)
        assertEquals(PageRect(0f, 0f, 1f, 1f), d.box)
    }
}
