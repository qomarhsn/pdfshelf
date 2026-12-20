package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntOffset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression: the gesture host inside [PageCanvas] sat in an empty Box with no size, so on an
 * uncropped page without marks it measured 0x0 and a long press never started a selection.
 * [PageTextGestureTest] cannot see that (it builds its own sized box); this goes through the
 * real composable, uncropped and cropped, and checks the reported position is a page fraction.
 */
@RunWith(AndroidJUnit4::class)
class PageCanvasGestureTest {

    @get:Rule
    val rule = createComposeRule()

    private val longPresses = mutableStateListOf<Offset>()
    private val sizes = listOf(PdfPageSize(600, 800))

    private fun show(crop: CropPlacement?, layoutWidth: Int, layoutHeight: Int) {
        rule.setContent {
            MaterialTheme {
                PageCanvas(
                    renderer = PageRenderer(CanvasStubSession(sizes), sizes, CanvasNoCache, CanvasNoCache),
                    page = 0,
                    layoutWidth = layoutWidth,
                    layoutHeight = layoutHeight,
                    baseWidth = layoutWidth,
                    baseHeight = layoutHeight,
                    viewportZoomed = null,
                    tileZoom = 1f,
                    showTiles = false,
                    night = false,
                    trueBlack = false,
                    modifier = Modifier.testTag("canvas"),
                    crop = crop,
                    onLongPress = { x, y -> longPresses += Offset(x, y) },
                    onSelectionDrag = { _, _, _ -> },
                )
            }
        }
    }

    @Test
    fun longPressOnAnUncroppedPageWithoutMarksReportsAPageFraction() {
        show(crop = null, layoutWidth = 600, layoutHeight = 800)
        rule.onNodeWithTag("canvas").performTouchInput { longClick(center) }
        rule.waitForIdle()
        assertEquals("one long press", 1, longPresses.size)
        assertEquals(0.5f, longPresses.single().x, 0.05f)
        assertEquals(0.5f, longPresses.single().y, 0.05f)
    }

    @Test
    fun longPressOnACroppedPageReportsFullPageFractions() {
        // Window item 400 x 500 showing the full 800 x 1000 page shifted left/up by 200/100:
        // the window centre is page point (400, 350) = fractions (0.5, 0.35).
        val crop = CropPlacement(
            pageWidth = 800,
            pageHeight = 1000,
            offset = IntOffset(-200, -100),
            box = PageRect(0.25f, 0.1f, 0.75f, 0.6f),
            paperGray = 240,
        )
        show(crop = crop, layoutWidth = 400, layoutHeight = 500)
        rule.onNodeWithTag("canvas").performTouchInput { longClick(center) }
        rule.waitForIdle()
        assertEquals("one long press", 1, longPresses.size)
        assertEquals(0.5f, longPresses.single().x, 0.05f)
        assertEquals(0.35f, longPresses.single().y, 0.05f)
    }
}

private class CanvasStubSession(private val sizes: List<PdfPageSize>) : PdfSession {
    override val pageCount: Int = sizes.size

    override suspend fun pinPages(indices: Set<Int>) = Unit

    override suspend fun pageSizes(): List<PdfPageSize> = sizes

    override suspend fun render(index: Int, widthPx: Int, heightPx: Int, region: PixelRegion?): Bitmap =
        throw UnsupportedOperationException("this test never renders a page")

    override suspend fun outline(): List<PdfOutlineEntry> = emptyList()

    override fun search(query: String, matchCase: Boolean): Flow<SearchHit> = emptyFlow()

    override suspend fun text(index: Int): String = ""

    override suspend fun rects(index: Int, start: Int, length: Int): List<PageRect> = emptyList()

    override suspend fun charIndexAt(index: Int, x: Float, y: Float): Int = -1

    override suspend fun close() = Unit
}

private object CanvasNoCache : BitmapCache {
    override fun peek(key: String): Bitmap? = null

    override suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap = render()

    override fun clear() = Unit
}
