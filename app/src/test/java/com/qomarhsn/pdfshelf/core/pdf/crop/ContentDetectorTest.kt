package com.qomarhsn.pdfshelf.core.pdf.crop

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
}
