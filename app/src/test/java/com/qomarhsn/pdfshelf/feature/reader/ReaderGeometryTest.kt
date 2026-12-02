package com.qomarhsn.pdfshelf.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import androidx.compose.ui.unit.IntSize
import org.junit.Test

class ReaderGeometryTest {

    @Test
    fun currentPageIsTheItemUnderTheViewportCentre() {
        // Page 0 occupies -1000..0 (scrolled past), page 1 is 0..1000, page 2 follows.
        val items = listOf(VisibleItem(0, -1000, 1000), VisibleItem(1, 0, 1000), VisibleItem(2, 1000, 1000))
        assertEquals(1, ReaderGeometry.pageAtCentre(items, viewportHeight = 1200))
    }

    @Test
    fun centreFallsOnTheNextPageWhenItHasScrolledHalfway() {
        val items = listOf(VisibleItem(3, -900, 1000), VisibleItem(4, 100, 1000))
        assertEquals(4, ReaderGeometry.pageAtCentre(items, viewportHeight = 1200)) // centre at 600 -> page 4
    }

    @Test
    fun centreOnAnEarlierPageWhileTheNextPeeksIn() {
        val items = listOf(VisibleItem(7, -200, 1000), VisibleItem(8, 800, 1000))
        assertEquals(7, ReaderGeometry.pageAtCentre(items, viewportHeight = 1200)) // centre at 600 -> page 7
    }

    @Test
    fun noVisibleItemsMeansNoPage() {
        assertNull(ReaderGeometry.pageAtCentre(emptyList(), 1200))
    }

    @Test
    fun midListTheCurrentItemIsTheTopmostVisibleOne() {
        val items = listOf(VisibleItem(7, -200, 1000), VisibleItem(8, 800, 1000))
        assertEquals(items.first(), ReaderGeometry.currentItem(items, canScrollForward = true, canScrollBackward = true))
    }

    @Test
    fun atTheEndOfTheDocumentTheLastPageIsCurrent() {
        // A4-style pages at fit width are shorter than the viewport, so the maximally-scrolled
        // list shows the tail of page 4998 above the whole last page — the label must still say
        // page 4999 (zero-based), i.e. "5000 / 5000", not the peeking "4999 / 5000".
        val items = listOf(VisibleItem(4998, -900, 1018), VisibleItem(4999, 118, 1018))
        assertEquals(items.last(), ReaderGeometry.currentItem(items, canScrollForward = false, canScrollBackward = true))
        // Its restore recipe is "top of the page", which LazyColumn clamps to the same view.
        assertEquals(ReaderPosition(4999, 0f), ReaderGeometry.positionOf(items.last()))
    }

    @Test
    fun aDocumentThatFitsTheViewportWholeIsCurrentAtItsStart() {
        val items = listOf(VisibleItem(0, 0, 800), VisibleItem(1, 800, 800))
        assertEquals(items.first(), ReaderGeometry.currentItem(items, canScrollForward = false, canScrollBackward = false))
    }

    @Test
    fun noVisibleItemsMeansNoCurrentItem() {
        assertNull(ReaderGeometry.currentItem(emptyList(), canScrollForward = false, canScrollBackward = false))
    }

    @Test
    fun positionIsFirstVisibleItemPlusFractionOfItsHeight() {
        val position = ReaderGeometry.positionOf(VisibleItem(4, -250, 1000))
        assertEquals(ReaderPosition(page = 4, offset = 0.25f), position)
        // A page whose bottom pixel is still showing is nearly finished, not the next page.
        assertEquals(ReaderPosition(2, 0.998f), ReaderGeometry.positionOf(VisibleItem(2, -998, 1000)))
    }

    @Test
    fun positionClampsDegenerateItems() {
        assertEquals(ReaderPosition(1, 0f), ReaderGeometry.positionOf(VisibleItem(1, 10, 1000))) // not yet scrolled
        assertEquals(ReaderPosition(1, 0f), ReaderGeometry.positionOf(VisibleItem(1, -500, 0)))
    }

    @Test
    fun scrollOffsetRoundsTheFractionBackToPixels() {
        assertEquals(250, ReaderGeometry.scrollOffsetPx(ReaderPosition(4, 0.25f), itemHeightPx = 1000))
        assertEquals(0, ReaderGeometry.scrollOffsetPx(ReaderPosition(4, 0.25f), itemHeightPx = 0))
        assertEquals(999, ReaderGeometry.scrollOffsetPx(ReaderPosition(4, 0.999f), itemHeightPx = 1000))
    }

    @Test
    fun positionIsClampedToTheDocument() {
        assertEquals(ReaderPosition(0, 0f), ReaderPosition(5, 0f).clamped(pageCount = 0))
        assertEquals(ReaderPosition(9, 0.3f), ReaderPosition(42, 0.3f).clamped(pageCount = 10))
        assertEquals(ReaderPosition(3, 1f), ReaderPosition(3, 7f).clamped(pageCount = 10))
        assertEquals(ReaderPosition(0, 0.5f), ReaderPosition(-1, 0.5f).clamped(pageCount = 10))
    }
}

class VisibleRegionTest {

    @Test
    fun fullyVisiblePageReportsTheWholePage() {
        val region = visibleRegion(itemTop = 0, pageHeight = 1000, pageLeft = 0, pageWidth = 720, panX = 0, zoom = 1f, tileZoom = 1f, viewportW = 720, viewportH = 1600)
        assertEquals(com.qomarhsn.pdfshelf.core.pdf.PixelRegion(0, 0, 720, 1000), region)
    }

    @Test
    fun partiallyScrolledPageIsClippedToTheScreen() {
        // Item top 300 px above the viewport: the page shows from 300 down to its end (1000).
        val region = visibleRegion(itemTop = -300, pageHeight = 1000, pageLeft = 0, pageWidth = 720, panX = 0, zoom = 1f, tileZoom = 1f, viewportW = 720, viewportH = 1600)
        assertEquals(com.qomarhsn.pdfshelf.core.pdf.PixelRegion(0, 300, 720, 700), region)
        // A page that starts below the fold of a 1000 px viewport is cut at 600 px.
        val lower = visibleRegion(itemTop = 400, pageHeight = 1000, pageLeft = 0, pageWidth = 720, panX = 0, zoom = 1f, tileZoom = 1f, viewportW = 720, viewportH = 1000)
        assertEquals(com.qomarhsn.pdfshelf.core.pdf.PixelRegion(0, 0, 720, 600), lower)
    }

    @Test
    fun pageOutsideTheViewportIsNull() {
        assertNull(visibleRegion(itemTop = -1000, pageHeight = 1000, pageLeft = 0, pageWidth = 720, panX = 0, zoom = 1f, tileZoom = 1f, viewportW = 720, viewportH = 1600))
        assertNull(visibleRegion(itemTop = 1600, pageHeight = 1000, pageLeft = 0, pageWidth = 720, panX = 0, zoom = 1f, tileZoom = 1f, viewportW = 720, viewportH = 1600))
    }

    @Test
    fun zoomedAndPannedPageIsExpressedInZoomedPixels() {
        // Layout page 720x1000 at zoom 2 (screen 1440x2000); panned 400 screen px to the right.
        // Screen shows layout x 200..560 -> zoomed x 400..1120; layout y 0..800 -> zoomed y 0..1600.
        val region = visibleRegion(itemTop = 0, pageHeight = 1000, pageLeft = 0, pageWidth = 720, panX = 400, zoom = 2f, tileZoom = 2f, viewportW = 720, viewportH = 1600)
        assertEquals(com.qomarhsn.pdfshelf.core.pdf.PixelRegion(400, 0, 720, 1600), region)
    }

    @Test
    fun centeredNarrowPageAccountsForItsLeftOffset() {
        // Fit-page: 600 wide page centered in a 720 content width -> pageLeft 60, zoom 1.
        val region = visibleRegion(itemTop = 0, pageHeight = 800, pageLeft = 60, pageWidth = 600, panX = 0, zoom = 1f, tileZoom = 1f, viewportW = 720, viewportH = 1600)
        assertEquals(com.qomarhsn.pdfshelf.core.pdf.PixelRegion(0, 0, 600, 800), region)
    }
}

class DisplaySizeTest {

    private val portrait = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(600, 800) // 3:4
    private val landscape = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(800, 600)

    @Test
    fun fitWidthFillsTheViewportWidthAndScalesWithZoom() {
        assertEquals(IntSize(720, 960), ReaderGeometry.displaySize(portrait, 720, 1600, PageFit.WIDTH, 1f))
        assertEquals(IntSize(1440, 1920), ReaderGeometry.displaySize(portrait, 720, 1600, PageFit.WIDTH, 2f))
        assertEquals(IntSize(720, 540), ReaderGeometry.displaySize(landscape, 720, 1600, PageFit.WIDTH, 1f))
    }

    @Test
    fun fitPageShowsTheWholePageInsideTheViewport() {
        // Portrait page: height-limited (1600 tall viewport, 720 wide): width-limited here since 720 < 1200.
        assertEquals(IntSize(720, 960), ReaderGeometry.displaySize(portrait, 720, 1600, PageFit.PAGE, 1f))
        // A short viewport limits by height: 1000 tall -> 750 wide, but clamped to the 720 width.
        assertEquals(IntSize(720, 960), ReaderGeometry.displaySize(portrait, 720, 1000, PageFit.PAGE, 1f))
        assertEquals(IntSize(600, 800), ReaderGeometry.displaySize(portrait, 720, 800, PageFit.PAGE, 1f))
        // Landscape page in a portrait viewport: width-limited.
        assertEquals(IntSize(720, 540), ReaderGeometry.displaySize(landscape, 720, 1600, PageFit.PAGE, 1f))
        // Zoom multiplies the fitted size.
        assertEquals(IntSize(1200, 1600), ReaderGeometry.displaySize(portrait, 720, 800, PageFit.PAGE, 2f))
    }

    @Test
    fun fitWidthInALandscapeViewportStillFillsTheWidth() {
        assertEquals(IntSize(1600, 2133), ReaderGeometry.displaySize(portrait, 1600, 720, PageFit.WIDTH, 1f))
    }

    /**
     * M8: a pathological tall page (14 x 14400 pt, aspect 1:1000) at fit-width would lay out
     * 720 x 7.2 million px, past what Compose Constraints can even represent (262,143). Its
     * aspect is clamped to 1:[ReaderGeometry.MAX_TALL_ASPECT]; the page is squished, not crashed.
     */
    @Test
    fun aPathologicallyTallPageIsLaidOutAtMost32TimesTallerThanWide() {
        val sliver = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(14, 14400)
        assertEquals(IntSize(720, 23040), ReaderGeometry.displaySize(sliver, 720, 1600, PageFit.WIDTH, 1f))
        // A long screenshot (1080 x 40000 pt, 1:37) is just inside the clamp's reach -> squished to 1:32.
        val screenshot = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(1080, 40000)
        assertEquals(IntSize(720, 23040), ReaderGeometry.displaySize(screenshot, 720, 1600, PageFit.WIDTH, 1f))
        // 1:20 is realistic for a banner export and stays true.
        val banner = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(600, 12000)
        assertEquals(IntSize(720, 14400), ReaderGeometry.displaySize(banner, 720, 1600, PageFit.WIDTH, 1f))
        // Wide pages are harmless at fit-width and keep their true shape.
        val strip = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(14400, 14)
        assertEquals(IntSize(720, 1), ReaderGeometry.displaySize(strip, 720, 1600, PageFit.WIDTH, 1f))
        // One display shape per page: fit-page squishes the same way (bounded by the viewport height).
        assertEquals(IntSize(50, 1600), ReaderGeometry.displaySize(sliver, 720, 1600, PageFit.PAGE, 1f))
    }
}

class PageViewportInsetsTest {

    /**
     * The reader's measured chrome math (bug fix: the pager used to fill the whole screen and let
     * the system bars, toolbars and gesture band cover the page). The page must clear the status
     * bar always, the toolbars while shown, and the bottom gesture/navigation band always.
     * Measured bar heights are AS LAID OUT: they already contain the system inset the bar pads
     * itself with, so the math must not count that inset twice.
     */

    @Test
    fun chromeVisibleKeepsThePageBelowBothToolbarsAndTheBand() {
        // Status 28, toolbar as laid out 90 (28 of it is its own status padding); bottom toolbar
        // 170 (32 of it the band), band 32.
        val insets = ReaderGeometry.pageViewportInsets(
            statusBarPx = 28, topBarPx = 90, topBarVisible = true,
            searchBarPx = 0, searchOpen = false,
            bottomBandPx = 32, bottomBarPx = 170, bottomBarVisible = true,
        )
        assertEquals(90, insets.top)   // status 28 + bar content 62, counted once
        assertEquals(170, insets.bottom) // band 32 + toolbar content 138, counted once
    }

    @Test
    fun chromeHiddenStillClearsTheStatusBarAndTheGestureBand() {
        val insets = ReaderGeometry.pageViewportInsets(
            statusBarPx = 28, topBarPx = 90, topBarVisible = false,
            searchBarPx = 0, searchOpen = false,
            bottomBandPx = 32, bottomBarPx = 170, bottomBarVisible = false,
        )
        assertEquals(28, insets.top)
        assertEquals(32, insets.bottom)
    }

    @Test
    fun theSearchFieldReplacesTheTopBarWithoutCountingTheStatusBarTwice() {
        // Search open: the title bar is gone, the search field (measured 140, status included)
        // takes its place; the bottom toolbar stays.
        val insets = ReaderGeometry.pageViewportInsets(
            statusBarPx = 28, topBarPx = 90, topBarVisible = false,
            searchBarPx = 140, searchOpen = true,
            bottomBandPx = 32, bottomBarPx = 170, bottomBarVisible = true,
        )
        assertEquals(140, insets.top)
        assertEquals(170, insets.bottom)
    }

    @Test
    fun landscapeWithoutAnyInsetsKeepsOnlyTheToolbars() {
        val insets = ReaderGeometry.pageViewportInsets(
            statusBarPx = 0, topBarPx = 56, topBarVisible = true,
            searchBarPx = 0, searchOpen = false,
            bottomBandPx = 0, bottomBarPx = 112, bottomBarVisible = true,
        )
        assertEquals(56, insets.top)
        assertEquals(112, insets.bottom)
    }

    @Test
    fun aBarMeasuredBeforeItsLayoutOrSmallerThanItsInsetNeverShrinksTheClearance() {
        // First frame: bars not measured yet -> the page clears only the system insets.
        val unmeasured = ReaderGeometry.pageViewportInsets(
            statusBarPx = 28, topBarPx = 0, topBarVisible = true,
            searchBarPx = 0, searchOpen = false,
            bottomBandPx = 32, bottomBarPx = 0, bottomBarVisible = true,
        )
        assertEquals(28, unmeasured.top)
        assertEquals(32, unmeasured.bottom)
        // A mid-animation measurement smaller than the inset it sits in must not pull the page
        // under the bar; the inset alone is the floor.
        val shrunken = ReaderGeometry.pageViewportInsets(
            statusBarPx = 28, topBarPx = 10, topBarVisible = true,
            searchBarPx = 0, searchOpen = false,
            bottomBandPx = 32, bottomBarPx = 20, bottomBarVisible = true,
        )
        assertEquals(28, shrunken.top)
        assertEquals(32, shrunken.bottom)
    }
}

class ZoomMathTest {

    @Test
    fun zoomIsClampedToTheReaderRange() {
        assertEquals(1f, ZoomMath.clamp(0.2f))
        assertEquals(ZoomMath.MAX, ZoomMath.clamp(40f))
        assertEquals(2.5f, ZoomMath.clamp(2.5f))
    }

    @Test
    fun anchoringKeepsThePointUnderTheFingersFixed() {
        // Content 720 wide at 1x, 1440 at 2x; viewport 720; anchor at 360 (centre).
        val newScroll = ZoomMath.anchoredScroll(scroll = 0, viewport = 720, anchorViewport = 360, from = 1f, to = 2f) { zoom -> (720 * zoom).toInt() }
        assertEquals(360, newScroll)
        // Anchor at the left edge: nothing to scroll left of it.
        assertEquals(0, ZoomMath.anchoredScroll(0, 720, 0, 1f, 2f) { (720 * it).toInt() })
        // Anchor at the right edge: the new content extends 720 beyond, exactly scrollable.
        assertEquals(720, ZoomMath.anchoredScroll(0, 720, 720, 1f, 2f) { (720 * it).toInt() })
    }

    @Test
    fun anchoringClampsToTheScrollableRangeWhenZoomingOut() {
        // Scrolled 300 into a 1440-wide content, zooming back to 1x: content shrinks to 720, scroll must go to 0.
        val newScroll = ZoomMath.anchoredScroll(scroll = 300, viewport = 720, anchorViewport = 100, from = 2f, to = 1f) { zoom -> (720 * zoom).toInt() }
        assertEquals(0, newScroll)
    }

    @Test
    fun itemOffsetKeepsTheAnchorPointWhereItWas() {
        // Items are laid out at base size (layout px); the screen shows them scaled by the zoom.
        // A point 400 layout px into the item sits under screen y=100. At zoom 2 that screen
        // row is layout row 50, so the item must start 350 layout px above the viewport top.
        assertEquals(350, ZoomMath.anchoredItemOffset(anchorWithinItemPx = 400, anchorViewportY = 100, to = 2f))
        // Near the top of an item the offset cannot go negative.
        assertEquals(0, ZoomMath.anchoredItemOffset(20, 100, 2f))
        assertEquals(300, ZoomMath.anchoredItemOffset(400, 100, to = 1f))
    }

    @Test
    fun scrubberOnlyMakesSenseWithMoreThanOnePage() {
        assertEquals(false, ReaderToolbarModel.canScrub(0))
        assertEquals(false, ReaderToolbarModel.canScrub(1))
        assertEquals(true, ReaderToolbarModel.canScrub(2))
    }

    @Test
    fun scrubPageRoundsAndClampsIntoTheDocument() {
        assertEquals(0, ReaderToolbarModel.scrubPage(-3.4f, pageCount = 500))
        assertEquals(124, ReaderToolbarModel.scrubPage(124.4f, pageCount = 500))
        assertEquals(125, ReaderToolbarModel.scrubPage(124.6f, pageCount = 500))
        assertEquals(499, ReaderToolbarModel.scrubPage(600f, pageCount = 500))
        // Degenerate documents never leave page 0.
        assertEquals(0, ReaderToolbarModel.scrubPage(0.7f, pageCount = 1))
        assertEquals(0, ReaderToolbarModel.scrubPage(5f, pageCount = 0))
    }

    @Test
    fun sliderValueIsTheClampedCurrentPage() {
        assertEquals(11f, ReaderToolbarModel.sliderValue(11, pageCount = 500))
        assertEquals(0f, ReaderToolbarModel.sliderValue(-1, pageCount = 500))
        assertEquals(499f, ReaderToolbarModel.sliderValue(700, pageCount = 500))
        assertEquals(0f, ReaderToolbarModel.sliderValue(0, pageCount = 1))
    }
}
