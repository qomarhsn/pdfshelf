package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import kotlin.math.abs

/** Connected coverage for the crop UX fixes: hint actions, display-only padding, live toggle. */
@RunWith(AndroidJUnit4::class)
class ReaderCropTest {

    @get:Rule
    val rule = createComposeRule()

    private val sizes = List(6) { PdfPageSize(600, 800) }
    private val reported = Collections.synchronizedList(mutableListOf<ReaderPosition>())
    private val jumps = MutableStateFlow<ReaderJump?>(null)
    private val state = mutableStateOf(ReaderUiState())

    private fun res(id: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun density(): Float =
        InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density

    private fun cropWindows(): List<CropWindow> = List(sizes.size) { page ->
        val box = PageRect(0.15f, 0.1f, 0.75f, 0.9f)
        CropWindow(
            page = page,
            region = box,
            widthPt = 360,
            heightPt = 640,
            content = box,
            paper = 250,
        )
    }

    private fun showReader(initial: ReaderUiState) {
        state.value = initial
        rule.setContent {
            MaterialTheme {
                Box(Modifier.size(360.dp, 640.dp)) {
                    ReaderPages(
                        renderer = PageRenderer(CropStubSession(sizes), sizes, CropNoCache, CropNoCache),
                        state = state.value,
                        jumps = jumps,
                        onJumpConsumed = {},
                        onPosition = { position ->
                            reported += position
                            state.value = state.value.copy(position = position)
                        },
                        onZoomChanged = {},
                        onPageZoomChanged = { _, _ -> },
                        onTap = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    private fun ready(position: ReaderPosition, mode: ReadingMode) = ReaderUiState(
        phase = ReaderPhase.READY,
        pageCount = sizes.size,
        pageSizes = sizes,
        position = position,
        mode = mode,
    )

    private fun boundsOf(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun cropSuggestionBannerAnswersBothWays() {
        var turnOn = 0
        var dismiss = 0
        rule.setContent {
            MaterialTheme {
                CropSuggestionBanner(onTurnOn = { turnOn++ }, onDismiss = { dismiss++ })
            }
        }
        rule.onNodeWithText(res(R.string.reader_crop_suggestion)).assertExists()
        rule.onNodeWithText(res(R.string.reader_crop_suggestion_turn_on)).performClick()
        rule.onNodeWithText(res(R.string.reader_crop_suggestion_no_thanks)).performClick()
        rule.runOnIdle {
            assertEquals(1, turnOn)
            assertEquals(1, dismiss)
        }
    }

    @Test
    fun continuousCroppedPageHasSafePaddingAndKeepsPositionAcrossToggle() {
        showReader(ready(ReaderPosition(2, 0.25f), ReadingMode.CONTINUOUS))
        rule.waitUntil(timeoutMillis = 5_000) { reported.isNotEmpty() }
        rule.waitForIdle()
        val fullWidth = boundsOf("reader-page-2").width
        val containerPx = 360f * density()
        val padPx = 10f * density()
        assertTrue("uncropped page fills the width", abs(fullWidth - containerPx) <= 2f)

        rule.runOnIdle { state.value = state.value.copy(cropWindows = cropWindows()) }
        rule.waitUntil(timeoutMillis = 5_000) {
            boundsOf("reader-page-2").width < fullWidth - 10f
        }
        rule.waitForIdle()
        val cropped = boundsOf("reader-page-2")
        assertTrue("left safe padding is at least 10dp (left=${cropped.left})", cropped.left >= padPx - 1f)
        assertTrue(
            "right safe padding is at least 10dp (width=${cropped.width}, container=$containerPx)",
            cropped.width <= containerPx - 2 * padPx + 2f,
        )
        val afterOn = reported.last()
        assertEquals("crop on keeps the current page", 2, afterOn.page)
        assertTrue("crop on keeps the full-page offset", abs(afterOn.offset - 0.25f) < 0.06f)

        rule.runOnIdle { state.value = state.value.copy(cropWindows = emptyList()) }
        rule.waitUntil(timeoutMillis = 5_000) {
            boundsOf("reader-page-2").width >= fullWidth - 2f
        }
        rule.waitForIdle()
        val afterOff = reported.last()
        assertEquals("crop off keeps the current page", 2, afterOff.page)
        assertTrue("crop off keeps the full-page offset", abs(afterOff.offset - 0.25f) < 0.06f)
    }

    @Test
    fun pagedCroppedPageHasSafePaddingAndKeepsCurrentPageAcrossToggle() {
        showReader(ready(ReaderPosition(2, 0f), ReadingMode.PAGED))
        rule.waitUntil(timeoutMillis = 5_000) { reported.any { it.page == 2 } }
        rule.waitForIdle()
        val fullWidth = boundsOf("reader-page-2").width
        val containerPx = 360f * density()
        val padPx = 10f * density()

        rule.runOnIdle { state.value = state.value.copy(cropWindows = cropWindows()) }
        rule.waitUntil(timeoutMillis = 5_000) {
            boundsOf("reader-page-2").width < fullWidth - 10f
        }
        rule.waitForIdle()
        val cropped = boundsOf("reader-page-2")
        assertTrue("left safe padding is at least 10dp (left=${cropped.left})", cropped.left >= padPx - 1f)
        assertTrue(
            "right safe padding is at least 10dp (width=${cropped.width}, container=$containerPx)",
            cropped.width <= containerPx - 2 * padPx + 2f,
        )
        assertEquals("paged keeps its page when crop arrives", 2, reported.last().page)

        rule.runOnIdle { state.value = state.value.copy(cropWindows = emptyList()) }
        rule.waitUntil(timeoutMillis = 5_000) {
            boundsOf("reader-page-2").width >= fullWidth - 2f
        }
        assertEquals("paged keeps its page when crop clears", 2, reported.last().page)
    }
}

private class CropStubSession(private val sizes: List<PdfPageSize>) : PdfSession {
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

private object CropNoCache : BitmapCache {
    override fun peek(key: String): Bitmap? = null
    override suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap = render()
    override fun clear() = Unit
}
