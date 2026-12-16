package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections

/**
 * Fix round 2 (real-finger report): while the row-1 scrubber is dragged, the thumb tracks the
 * finger AND the page content follows it live — in both reading modes, with the exact production
 * wiring (toolbar -> jump flow -> readers). Releasing still lands the pager on the page the
 * thumb sits on.
 */
@RunWith(AndroidJUnit4::class)
class ReaderScrubFollowTest {

    @get:Rule
    val rule = createComposeRule()

    private val sizes = List(500) { PdfPageSize(600, 800) }
    private val reported = Collections.synchronizedList(mutableListOf<ReaderPosition>())
    private val jumps = MutableStateFlow<ReaderJump?>(null)
    private val state = mutableStateOf(ReaderUiState())

    private fun showReader(mode: ReadingMode) {
        state.value = ReaderUiState(
            phase = ReaderPhase.READY,
            pageCount = sizes.size,
            pageSizes = sizes,
            position = ReaderPosition(10, 0f),
            mode = mode,
        )
        rule.setContent {
            MaterialTheme {
                // Production layout: the readers fill the screen and the toolbar overlays it
                // (a Column here would collapse the toolbar to zero height and the injected
                // drag would land on the pager instead of the slider).
                Box {
                    ReaderPages(
                        renderer = PageRenderer(ScrubStubSession(sizes), sizes, ScrubNoCache, ScrubNoCache),
                        state = state.value,
                        jumps = jumps,
                        onJumpConsumed = { jumps.value = null },
                        onPosition = { position ->
                            reported += position
                            state.value = state.value.copy(position = position)
                        },
                        onZoomChanged = {},
                        onPageZoomChanged = { _, _ -> },
                        onTap = {},
                    )
                    ReaderToolbar(
                        state = state.value,
                        jumps = jumps,
                        onOpenSheet = {},
                        onJump = { page -> jumps.value = ReaderJump(page, 0f) },
                        onSearch = {},
                        onBookmark = {},
                        onMode = {},
                        onPrevBook = {},
                        onNextBook = {},
                        bottomBand = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        rule.waitUntil(timeoutMillis = 5_000) { reported.isNotEmpty() }
    }

    /** Drags the scrubber to the right end and holds it there (no release yet). */
    private fun dragToRightEndAndHold() {
        reported.clear()
        rule.onNodeWithTag("reader-scrubber").performTouchInput {
            down(center)
            moveTo(centerRight - Offset(1f, 0f))
        }
        rule.waitForIdle()
    }

    @Test
    fun continuousModePagerFollowsTheDragBeforeRelease() {
        showReader(ReadingMode.CONTINUOUS)

        dragToRightEndAndHold()
        // The finger is still down: the pager must already have left page 10 and be at (or near)
        // the dragged target — content follows the thumb live, not only after release.
        assertTrue(
            "continuous pager followed the drag mid-gesture (last ${reported.lastOrNull()})",
            (reported.lastOrNull()?.page ?: -1) >= 250,
        )

        rule.onNodeWithTag("reader-scrubber").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("release lands on the page under the thumb", 499, reported.last().page)
    }

    @Test
    fun pagedModePagerFollowsTheDragBeforeRelease() {
        showReader(ReadingMode.PAGED)

        dragToRightEndAndHold()
        assertTrue(
            "paged pager followed the drag mid-gesture (last ${reported.lastOrNull()})",
            (reported.lastOrNull()?.page ?: -1) >= 250,
        )

        rule.onNodeWithTag("reader-scrubber").performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("release lands on the page under the thumb", 499, reported.last().page)
    }
}

private class ScrubStubSession(private val sizes: List<PdfPageSize>) : PdfSession {
    override val pageCount: Int = sizes.size

    override suspend fun pinPages(indices: Set<Int>) = Unit

    override suspend fun pageSizes(): List<PdfPageSize> = sizes

    override suspend fun render(index: Int, widthPx: Int, heightPx: Int, region: PixelRegion?): Bitmap =
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    override suspend fun outline(): List<PdfOutlineEntry> = emptyList()

    override fun search(query: String, matchCase: Boolean): Flow<SearchHit> = emptyFlow()

    override suspend fun text(index: Int): String = ""

    override suspend fun rects(index: Int, start: Int, length: Int): List<PageRect> = emptyList()

    override suspend fun charIndexAt(index: Int, x: Float, y: Float): Int = -1

    override suspend fun close() = Unit
}

private object ScrubNoCache : BitmapCache {
    override fun peek(key: String): Bitmap? = null

    override suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap = render()

    override fun clear() = Unit
}
