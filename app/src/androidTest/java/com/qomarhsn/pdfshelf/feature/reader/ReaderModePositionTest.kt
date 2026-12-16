package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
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
import kotlin.math.abs

/**
 * PRD F5 regression: changing the reading mode must not move the reader to page 1 or overwrite
 * the saved resume position. The failure this pins: the continuous list started at item 0 on
 * every entry, reported page 0, and the debounced save then replaced the stored position.
 */
@RunWith(AndroidJUnit4::class)
class ReaderModePositionTest {

    @get:Rule
    val rule = createComposeRule()

    private val sizes = List(500) { PdfPageSize(600, 800) }
    private val reported = Collections.synchronizedList(mutableListOf<ReaderPosition>())
    private val jumps = MutableStateFlow<ReaderJump?>(null)
    private val state = mutableStateOf(ReaderUiState())

    private fun ready(position: ReaderPosition, mode: ReadingMode) = ReaderUiState(
        phase = ReaderPhase.READY,
        pageCount = sizes.size,
        pageSizes = sizes,
        position = position,
        mode = mode,
    )

    private fun showReader(initial: ReaderUiState) {
        state.value = initial
        rule.setContent {
            MaterialTheme {
                ReaderPages(
                    renderer = PageRenderer(StubSession(sizes), sizes, NoCache, NoCache),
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
                )
            }
        }
    }

    private fun switchMode(mode: ReadingMode, before: Int) {
        rule.runOnIdle { state.value = state.value.copy(mode = mode) }
        rule.waitUntil(timeoutMillis = 5_000) { reported.size > before }
        rule.waitForIdle()
    }

    @Test
    fun pagedToContinuousKeepsTheCurrentPage() {
        showReader(ready(ReaderPosition(99, 0f), ReadingMode.PAGED))
        rule.waitUntil(timeoutMillis = 5_000) { reported.isNotEmpty() }
        rule.runOnIdle { assertEquals("paged starts on the saved page", 99, reported.last().page) }

        val before = reported.size
        switchMode(ReadingMode.CONTINUOUS, before)

        val after = reported.toList().drop(before)
        assertTrue("continuous reported its position", after.isNotEmpty())
        assertEquals("continuous never falls back to page 1", 99, after.last().page)
        assertTrue("no page-1 report during the switch", after.all { it.page == 99 })
        rule.runOnIdle { assertEquals(99, state.value.position.page) }
    }

    @Test
    fun continuousToPagedKeepsTheCurrentPageAndOffset() {
        showReader(ready(ReaderPosition(99, 0.25f), ReadingMode.CONTINUOUS))
        rule.waitUntil(timeoutMillis = 5_000) { reported.isNotEmpty() }
        rule.runOnIdle {
            val first = reported.first()
            assertEquals("continuous opens on the saved page", 99, first.page)
            assertTrue("continuous restores the page offset (got ${first.offset})", abs(first.offset - 0.25f) < 0.05f)
        }

        val before = reported.size
        switchMode(ReadingMode.PAGED, before)

        val after = reported.toList().drop(before)
        assertTrue("paged reported its position", after.isNotEmpty())
        assertEquals("paged opens on the current page", 99, after.last().page)
        assertTrue("no page-1 report during the switch", after.all { it.page == 99 })
        rule.runOnIdle { assertEquals(99, state.value.position.page) }
    }
}

private class StubSession(private val sizes: List<PdfPageSize>) : PdfSession {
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

private object NoCache : BitmapCache {
    override fun peek(key: String): Bitmap? = null

    override suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap = render()

    override fun clear() = Unit
}
