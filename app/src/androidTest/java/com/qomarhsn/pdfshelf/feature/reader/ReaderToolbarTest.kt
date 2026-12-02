package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotEnabled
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two-row bottom panel (user-approved UI batch, item 4): page numbers around the scrubber
 * (row 1) open the "Go to page" dialog, and releasing a drag commits the jump. Row 2 holds all
 * five tools — contents, search, display, reading mode and bookmark — so every tool lives at the
 * bottom edge one-handed (the top bar keeps only back + title).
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

    private fun setState(page: Int, pageCount: Int, state: ReaderUiState = ReaderUiState()) {
        rule.setContent {
            MaterialTheme {
                ReaderToolbar(
                    state = state.copy(pageCount = pageCount, position = ReaderPosition(page, 0f)),
                    onOpenSheet = { sheet -> sheet?.let { sheets.add(it) } },
                    onJump = { jumps.add(it) },
                    onSearch = { searches.add(Unit) },
                    onBookmark = { bookmarks.add(page) },
                    onMode = { modes.add(it) },
                    bottomBand = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.testTag("toolbar"),
                )
            }
        }
    }

    private fun res(res: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(res)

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

        rule.onNodeWithTag("reader-scrubber").performTouchInput {
            down(center)
            moveTo(centerRight - Offset(1f, 0f))
            up()
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals("one committed jump", 1, jumps.size)
            assertTrue("jump inside the document (got ${jumps.first()})", jumps.first() in 0..249)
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
    fun readingModeIconTargetsTheOtherMode() {
        setState(page = 0, pageCount = 250, state = ReaderUiState(mode = ReadingMode.CONTINUOUS))

        rule.onNodeWithContentDescription(res(R.string.reader_mode_paged)).performClick()
        rule.runOnIdle {
            assertEquals(listOf(ReadingMode.PAGED), modes)
            assertEquals("display panel stays closed; the icon toggles directly", 0, sheets.size)
        }

        sheets.clear(); modes.clear()
        setState(page = 0, pageCount = 250, state = ReaderUiState(mode = ReadingMode.PAGED))
        rule.onNodeWithContentDescription(res(R.string.reader_mode_continuous)).performClick()
        rule.runOnIdle { assertEquals(listOf(ReadingMode.CONTINUOUS), modes) }
    }

    @Test
    fun bookmarkIconReflectsThePageState() {
        val marked = ReaderUiState(
            bookmarks = listOf(BookmarkEntity("m1", "b1", page = 4, label = null, createdAt = 0)),
        )
        setState(page = 3, pageCount = 250, state = marked)

        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_remove)).assertExists()
        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).assertDoesNotExist()

        setState(page = 0, pageCount = 250, state = marked)
        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).assertExists()

        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).performClick()
        rule.runOnIdle { assertEquals(listOf(0), bookmarks) }
    }

    @Test
    fun bookmarkIsDisabledForOutsideDocuments() {
        setState(page = 0, pageCount = 250, state = ReaderUiState(inLibrary = false))

        rule.onNodeWithContentDescription(res(R.string.cd_bookmark_add)).assertIsNotEnabled()
    }
}
