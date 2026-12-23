package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure crop geometry (plan M4-T1): the full-page ⇄ cropped-item fraction mapping the
 * readers use for position save/restore and jumps, and the placement of the full page
 * inside a window item that PageCanvas draws.
 */
class CropGeometryTest {

    private val page = PdfPageSize(1000, 1400)

    /** Window = page pt 100..600 x 70..490 (region 0.1..0.6 x 0.05..0.35), content inside it. */
    private val window = CropWindow(
        page = 3,
        region = PageRect(0.1f, 0.05f, 0.6f, 0.35f),
        widthPt = 500,
        heightPt = 420,
        content = PageRect(0.15f, 0.1f, 0.55f, 0.3f),
        paper = 250,
    )

    @Test
    fun croppedOffsetMapsFullPageYIntoTheWindow() {
        // window spans y 0.05..0.35 of the page: y=0.2 is halfway down the item.
        assertEquals(0.5f, ReaderGeometry.croppedOffset(0.2f, window.region), 1e-4f)
        assertEquals(0f, ReaderGeometry.croppedOffset(0.05f, window.region), 1e-4f)
        assertEquals(1f, ReaderGeometry.croppedOffset(0.35f, window.region), 1e-4f)
    }

    @Test
    fun pageOffsetIsTheInverseMappingInsideTheWindow() {
        // y fractions across the window (0.05..0.35) round-trip exactly.
        for (i in 50..350) {
            val y = i / 1000f
            val roundTrip = ReaderGeometry.pageOffset(ReaderGeometry.croppedOffset(y, window.region), window.region)
            assertEquals("y=$y", y, roundTrip, 1e-4f)
        }
    }

    @Test
    fun croppedOffsetClampsToTheItem() {
        // Above/below the window folds onto the window edges — in doubt, keep on screen.
        assertEquals(0f, ReaderGeometry.croppedOffset(0.01f, window.region), 1e-4f)
        assertEquals(1f, ReaderGeometry.croppedOffset(0.9f, window.region), 1e-4f)
    }

    @Test
    fun nullRegionIsTheIdentityMapping() {
        assertEquals(0.37f, ReaderGeometry.croppedOffset(0.37f, null), 1e-6f)
        assertEquals(0.37f, ReaderGeometry.pageOffset(0.37f, null), 1e-6f)
    }

    @Test
    fun placementScalesThePageIntoTheItem() {
        // Item width 1000 px over a 500 pt window of a 1000 pt page -> the whole page is
        // 2000 x 2800 px inside the item, offset so the window's top-left sits at 0,0.
        val placement = ReaderGeometry.cropPlacement(window, page, itemWidth = 1000)!!

        assertEquals(2000, placement.pageWidth)
        assertEquals(2800, placement.pageHeight)
        assertEquals(-200, placement.offset.x)
        assertEquals(-140, placement.offset.y)
        assertEquals(window.content, placement.box)
        assertEquals(250, placement.paperGray)
    }

    @Test
    fun nullWindowMeansNoPlacement() {
        assertNull(ReaderGeometry.cropPlacement(null, page, itemWidth = 1000))
    }

    @Test
    fun pictureWindowPlacementIsTheWholePage() {
        val whole = window.copy(
            region = PageRect(0f, 0f, 1f, 1f),
            widthPt = 1000,
            heightPt = 1400,
            content = PageRect(0f, 0f, 1f, 1f),
        )
        val placement = ReaderGeometry.cropPlacement(whole, page, itemWidth = 1000)!!

        assertEquals(1000, placement.pageWidth)
        assertEquals(1400, placement.pageHeight)
        assertEquals(0, placement.offset.x)
        assertEquals(0, placement.offset.y)
    }

    @Test
    fun blankWindowPlacementCarriesNoBox() {
        val placement = ReaderGeometry.cropPlacement(window.copy(content = null), page, itemWidth = 1000)!!
        assertNull(placement.box)
    }

    @Test
    fun safePaddingShrinksTheDisplayedPageOnBothSides() {
        val unpadded = ReaderGeometry.displaySize(page, 1000, 1400, PageFit.WIDTH, 1f)
        val padded = ReaderGeometry.displaySize(page, 1000, 1400, PageFit.WIDTH, 1f, safePaddingPx = 10)

        assertEquals(1000, unpadded.width)
        assertEquals(980, padded.width)
        assertEquals(1372, padded.height)
    }

    @Test
    fun safePaddingNeverCollapsesATinyViewport() {
        val padded = ReaderGeometry.displaySize(page, 10, 10, PageFit.PAGE, 1f, safePaddingPx = 20)
        assertEquals(true, padded.width >= 1)
        assertEquals(true, padded.height >= 1)
    }

    @Test
    fun cropBannerSitsAboveTheToolbarAndShiftsPageContentUp() {
        val layout = ReaderGeometry.cropBannerLayout(
            viewportBottomPx = 240,
            bottomBarPx = 240,
            bottomBandPx = 40,
            toolbarVisible = true,
            bannerHeightPx = 110,
            bannerShown = true,
            gapPx = 8,
        )
        assertEquals("banner clears the toolbar and its gap", 248, layout.bottomOffsetPx)
        assertEquals("page inset clears the whole banner plus gap", 366, layout.pageBottomInsetPx)
        assertEquals(true, layout.pageBottomInsetPx > layout.bottomOffsetPx + 110)
    }

    @Test
    fun cropBannerWithoutToolbarClearsTheGestureBand() {
        val layout = ReaderGeometry.cropBannerLayout(
            viewportBottomPx = 40,
            bottomBarPx = 240,
            bottomBandPx = 40,
            toolbarVisible = false,
            bannerHeightPx = 110,
            bannerShown = true,
            gapPx = 8,
        )
        assertEquals(48, layout.bottomOffsetPx)
        assertEquals(166, layout.pageBottomInsetPx)
    }

    @Test
    fun hiddenCropBannerLeavesPageInsetUnchanged() {
        val layout = ReaderGeometry.cropBannerLayout(
            viewportBottomPx = 240,
            bottomBarPx = 240,
            bottomBandPx = 40,
            toolbarVisible = true,
            bannerHeightPx = 110,
            bannerShown = false,
            gapPx = 8,
        )
        assertEquals(0, layout.bottomOffsetPx)
        assertEquals(240, layout.pageBottomInsetPx)
    }
}