package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two-row bottom panel (user-approved UI batch, item 4): page numbers around the scrubber
 * (row 1) open the "Go to page" dialog, and releasing a drag commits the jump. Row 2 pins the
 * prev/next BOOK buttons at its ends (UI-5) — visible but grey without a sibling, and a tap
 * lands the sibling's whole toolbar state (numbers, bookmark fill, enabled ends) — and keeps
 * the five tools between them: contents, search, display, reading mode and bookmark.
 */
@RunWith(AndroidJUnit4::class)
class ReaderToolbarTest {

    @get:Rule
    val rule = createComposeRule()

    private val sheets = mutableListOf<ReaderSheet>()
    private val jumps = mutableListOf<Int>()
    private val searches = mutableListOf<Unit>()
    private val bookmarks = mutableListOf<Int>()
    private val modes = mutableListOf<ReadingMode>()
    private val switched = mutableListOf<String>()

    private fun setState(page: Int, pageCount: Int, state: ReaderUiState = ReaderUiState()) {
        setToolbar(state.copy(pageCount = pageCount, position = ReaderPosition(page, 0f)))
    }

    private fun setToolbar(
        state: ReaderUiState,
        onPrev: (SiblingBook) -> Unit = { switched.add(it.bookId) },
        onNext: (SiblingBook) -> Unit = { switched.add(it.bookId) },
    ) {
        rule.setContent {
            MaterialTheme {
                ReaderToolbar(
                    state = state,
                    jumps = remember { MutableStateFlow<ReaderJump?>(null) },
                    onOpenSheet = { sheet -> sheet?.let { sheets.add(it) } },
                    onJump = { jumps.add(it) },
                    onSearch = { searches.add(Unit) },
                    onBookmark = { bookmarks.add(state.currentPage) },
                    onMode = { modes.add(it) },
                    onPrevBook = onPrev,
                    onNextBook = onNext,
                    bottomBand = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.testTag("toolbar"),
                )
            }
        }
    }

    private fun res(res: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(res)

    private fun res(res: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(res, *args)

    @Test
    fun currentAndTotalPagesSitOnTheScrubberRow() {
        setState(page = 11, pageCount = 250)

        rule.onNodeWithText("12").assertExists()
        rule.onNodeWithText("250").assertExists()
    }

    @Test
    fun tappingAPageNumberOpensTheJumpDialog() {
        setState(page = 0, pageCount = 250)

        rule.onNodeWithText("1").performClick()
        rule.runOnIdle { assertEquals(listOf(ReaderSheet.JUMP), sheets) }
    }

    @Test
    fun releasingADragCommitsTheJump() {
        setState(page = 5, pageCount = 250)

        val slider = rule.onNodeWithTag("reader-scrubber")
        slider.performTouchInput {
            down(center)
            moveTo(centerRight - Offset(1f, 0f))
        }
        rule.waitForIdle()
        // While the finger is down, the thumb must already track it (user decision, fix round 2):
        // the dot is the thing being dragged, not a decoration that waits for release, and the
        // number beside it names the page the pager is being driven to.
        val track = slider.fetchSemanticsNode().boundsInRoot
        val thumb = rule.onNodeWithTag("reader-thumb", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "thumb follows the finger mid-drag (x=${thumb.center.x} of track ${track.width})",
            thumb.center.x > track.center.x,
        )
        assertTrue("the drag feeds the pager before release", jumps.isNotEmpty())
        rule.onNodeWithContentDescription(res(R.string.reader_page_current_cd, 250, 250)).assertExists()

        slider.performTouchInput { up() }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(
                "release commits the page where the thumb sits (right end of 250 pages)",
                249,
                jumps.last(),
            )
        }
    }

    @Test
    fun singlePageDocumentsCannotScrub() {
        setState(page = 0, pageCount = 1)

        rule.onNodeWithTag("reader-scrubber").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.runOnIdle { assertEquals("no jump on a one-page document", 0, jumps.size) }
    }

    @Test
    fun rowTwoOpensContentsDisplayAndSearch() {
        setState(page = 3, pageCount = 250)

        rule.onNodeWithContentDescription(res(R.string.cd_reader_contents)).performClick()
        rule.onNodeWithContentDescription(res(R.string.reader_search_open)).performClick()
        rule.onNodeWithContentDescription(res(R.string.cd_reader_display)).performClick()
        rule.runOnIdle {
            assertEquals(listOf(ReaderSheet.CONTENTS, ReaderSheet.DISPLAY), sheets)
            assertEquals("search opens the reader search", 1, searches.size)
        }
    }

    @Test
    fun modeIconOffersPagedWhileContinuous() {
        setState(page = 0, pageCount = 250, state = ReaderUiState(mode = ReadingMode.CONTINUOUS))

        rule.onNodeWithContentDescription(res(R.string.reader_mode_paged)).performClick()
        rule.runOnIdle {
            assertEquals(listOf(ReadingMode.PAGED), modes)
            assertEquals("display panel stays closed; the icon toggles directly", 0, sheets.size)
        }
    }

    @Test
    fun modeIconOffersContinuousWhilePaged() {
        setState(page = 0, pageCount = 250, state = ReaderUiState(mode = ReadingMode.PAGED))

        rule.onNodeWithContentDescription(res(R.string.reader_mode_continuous)).performClick()
        rule.runOnIdle { assertEquals(listOf(ReadingMode.CONTINUOUS), modes) }
    }

    @Test
    fun bookmarkIconReflectsABookmarkedPage() {
        val marked = ReaderUiState(
            bookmarks = listOf(BookmarkEntity("m1", "b1", page = 3, label = null, createdAt = 0)),
        )
        setState(page = 3, pageCount = 250, state = marked)

        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_remove)).assertExists()
        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).assertDoesNotExist()
    }

    @Test
    fun unmarkedPagesOfferBookmarkAndTheTapFires() {
        setState(page = 0, pageCount = 250)

        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).performClick()
        rule.runOnIdle { assertEquals(listOf(0), bookmarks) }
    }

    @Test
    fun bookmarkIsDisabledForOutsideDocuments() {
        setState(page = 0, pageCount = 250, state = ReaderUiState(inLibrary = false))

        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).assertIsNotEnabled()
    }

    // ---- Prev/next book (user-approved UI-5) -----------------------------------------

    @Test
    fun prevAndNextStayVisibleButGreyWithoutSiblings() {
        setState(page = 3, pageCount = 250)

        rule.onNodeWithContentDescription(res(R.string.cd_reader_prev_book)).assertIsNotEnabled()
        rule.onNodeWithContentDescription(res(R.string.cd_reader_next_book)).assertIsNotEnabled()
    }

    @Test
    fun prevAndNextFireWithTheirSiblingBook() {
        setToolbar(
            ReaderUiState(
                prevBook = SiblingBook("b0", "Earlier"),
                nextBook = SiblingBook("b2", "Later"),
            ),
        )

        rule.onNodeWithContentDescription(res(R.string.cd_reader_next_book)).performClick()
        rule.onNodeWithContentDescription(res(R.string.cd_reader_prev_book)).performClick()
        rule.runOnIdle { assertEquals(listOf("b2", "b0"), switched) }
    }

    @Test
    fun switchingLandsOnTheSiblingBookWithItsWholeToolbarState() {
        // Harness for the navigation replace: the shell swaps the reader destination, so a
        // fresh ViewModel state arrives. Every toolbar signal must be the sibling's — page
        // numbers, bookmark fill and which ends are grey — not a leftover of the old book.
        val open = ReaderUiState(
            title = "Book one",
            pageCount = 250,
            pageSizes = List(250) { PdfPageSize(600, 800) },
            position = ReaderPosition(5, 0f),
            bookmarks = listOf(BookmarkEntity("m1", "b1", page = 5, label = null, createdAt = 0)),
            nextBook = SiblingBook("b2", "Book two"),
        )
        val sibling = ReaderUiState(
            title = "Book two",
            pageCount = 20,
            pageSizes = List(20) { PdfPageSize(600, 800) },
            position = ReaderPosition(2, 0f),
            prevBook = SiblingBook("b1", "Book one"),
        )
        val state = mutableStateOf(open)
        rule.setContent {
            MaterialTheme {
                ReaderToolbar(
                    state = state.value,
                    jumps = remember { MutableStateFlow<ReaderJump?>(null) },
                    onOpenSheet = {},
                    onJump = {},
                    onSearch = {},
                    onBookmark = {},
                    onMode = {},
                    onPrevBook = {},
                    onNextBook = { state.value = sibling },
                    bottomBand = WindowInsets(0, 0, 0, 0),
                )
            }
        }
        rule.onNodeWithText("6").assertExists()
        rule.onNodeWithText("250").assertExists()
        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_remove)).assertExists()
        rule.onNodeWithContentDescription(res(R.string.cd_reader_prev_book)).assertIsNotEnabled()

        rule.onNodeWithContentDescription(res(R.string.cd_reader_next_book)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("3").assertExists()
        rule.onNodeWithText("20").assertExists()
        rule.onNodeWithText("250").assertDoesNotExist()
        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).assertExists()
        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_remove)).assertDoesNotExist()
        rule.onNodeWithContentDescription(res(R.string.cd_reader_prev_book)).assertIsEnabled()
        rule.onNodeWithContentDescription(res(R.string.cd_reader_next_book)).assertIsNotEnabled()
    }
}
