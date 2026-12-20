package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Continuous-mode crop (M5): tile viewport clamp and the full-page <-> item conversions. */
class ContinuousRegionTest {

    // A 1200 x 1600 full page drawn in a 720 x 1000 window item: the page sits at (-200, -100)
    // and the detected content is 0.2..0.7 x 0.1..0.9 of it (240..840 x 160..1440 page px).
    private val placement = CropPlacement(
        pageWidth = 1200,
        pageHeight = 1600,
        offset = IntOffset(-200, -100),
        box = PageRect(0.2f, 0.1f, 0.7f, 0.9f),
        paperGray = null,
    )

    private fun region(
        itemTop: Int = 0,
        zoom: Float = 1f,
        tileZoom: Float = 1f,
        panX: Int = 0,
        crop: CropPlacement? = placement,
        viewportH: Int = 1600,
    ) = visibleRegion(
        itemTop = itemTop,
        pageHeight = 1000,
        pageLeft = 0,
        pageWidth = 720,
        panX = panX,
        zoom = zoom,
        tileZoom = tileZoom,
        viewportW = 720,
        viewportH = viewportH,
        crop = crop,
    )

    @Test
    fun withoutCropTheRegionIsTodaysItemRegion() {
        assertEquals(PixelRegion(0, 0, 720, 1000), region(crop = null))
    }

    @Test
    fun theRegionIsCutToTheContentBoxInFullPagePixels() {
        // Item 0..720 x 0..1000 is page 200..920 x 100..1100; the box starts at 240 / 160 and
        // reaches 840 horizontally, so only 240..840 x 160..1100 needs tiles.
        assertEquals(PixelRegion(240, 160, 600, 940), region())
    }

    @Test
    fun tileZoomScalesTheCroppedRegion() {
        assertEquals(PixelRegion(480, 320, 1200, 1880), region(tileZoom = 2f))
    }

    @Test
    fun aScrolledItemStillMapsThroughTheOffset() {
        // 300 px of the item are above the viewport: page rows 400..1100, inside the box.
        assertEquals(PixelRegion(240, 400, 600, 700), region(itemTop = -300))
    }

    @Test
    fun aBlankWindowHasNoBoxAndNoTiles() {
        assertNull(region(crop = placement.copy(box = null)))
    }

    @Test
    fun aWindowOutsideTheViewportHasNoRegion() {
        assertNull(region(itemTop = 1600))
    }

    // ---- ContinuousLayout / ReAnchor -----------------------------------------------------

    private fun window(page: Int, top: Float, bottom: Float) = CropWindow(
        page = page,
        region = PageRect(0f, top, 1f, bottom),
        widthPt = 100,
        heightPt = 100,
        content = PageRect(0f, top, 1f, bottom),
    )

    private val cropped = ContinuousLayout(
        windows = listOf(window(0, 0f, 1f), window(1, 0.25f, 0.75f)),
        sizes = listOf(IntSize(720, 1000), IntSize(720, 500)),
        gapPx = 8,
    )
    private val plain = ContinuousLayout(
        windows = emptyList(),
        sizes = listOf(IntSize(720, 1000), IntSize(720, 1400)),
        gapPx = 8,
    )

    @Test
    fun aFullPagePositionBecomesAnItemScrollOffset() {
        // Half way down the window (full-page 0.5) of a 500 + 8 px item.
        assertEquals(254, cropped.scrollOffsetPx(ReaderPosition(1, 0.5f)))
        // Uncropped it is today's fraction of the item.
        assertEquals(704, plain.scrollOffsetPx(ReaderPosition(1, 0.5f)))
    }

    @Test
    fun anItemFractionBecomesAFullPagePosition() {
        assertEquals(ReaderPosition(1, 0.45f), cropped.fullPagePosition(ReaderPosition(1, 0.4f)))
        assertEquals(ReaderPosition(1, 0.4f), plain.fullPagePosition(ReaderPosition(1, 0.4f)))
    }

    @Test
    fun theReaderKeepsItsFullPagePlaceWhenTheAnchorWindowChanges() {
        val anchoring = ReAnchor(cropped)
        // The anchor is page 1, 100 px above the item top: item fraction 0.2 -> full page 0.35.
        anchoring.observe(plain) { _ -> VisibleItem(1, -100, 500) }
        val place = anchoring.consume()
        assertEquals(1, place?.page)
        assertEquals(0.35f, place?.offset ?: -1f, 1e-5f)
        // After crop off that place is 0.35 of the 1400 + 8 px item.
        assertEquals(493, plain.scrollOffsetPx(place!!))
        assertNull(anchoring.consume())
    }

    @Test
    fun anUnchangedAnchorWindowNeedsNoReanchor() {
        val anchoring = ReAnchor(cropped)
        // Only page 0 differs between the layouts; the reader is on page 1.
        val next = ContinuousLayout(
            windows = listOf(window(0, 0.1f, 0.9f), window(1, 0.25f, 0.75f)),
            sizes = listOf(IntSize(720, 800), IntSize(720, 500)),
            gapPx = 8,
        )
        anchoring.observe(next) { _ -> VisibleItem(1, -100, 500) }
        assertNull(anchoring.consume())
    }

    @Test
    fun theSameLayoutIsNotObservedTwice() {
        val anchoring = ReAnchor(cropped)
        anchoring.observe(cropped) { _ -> error("must not read the list for an unchanged layout") }
        assertNull(anchoring.consume())
    }

    @Test
    fun aListThatHasNotMeasuredYetAnchorsAtItsRequestedPosition() {
        // A cached book reopens: the list was asked for page 1 at 254 px (full-page 0.5 of the
        // cropped item) before any item was measured, and the windows go away.
        val anchoring = ReAnchor(cropped)
        anchoring.observe(plain) { previous -> previous.anchorAt(index = 1, scrollOffsetPx = 254) }
        val place = anchoring.consume()
        assertEquals(1, place?.page)
        assertEquals(0.5f, place?.offset ?: -1f, 1e-3f)
    }
}
