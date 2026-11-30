package com.qomarhsn.pdfshelf.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun itemOffsetMovesWithTheZoomRatio() {
        // A point 400px into an item sits at viewport y=100; at 2x the point is 800px in, so the item starts at -700.
        assertEquals(700, ZoomMath.anchoredItemOffset(anchorWithinItemPx = 400, anchorViewportY = 100, from = 1f, to = 2f))
        // Near the top of an item the offset cannot go negative.
        assertEquals(0, ZoomMath.anchoredItemOffset(20, 100, 1f, 2f))
    }
}
