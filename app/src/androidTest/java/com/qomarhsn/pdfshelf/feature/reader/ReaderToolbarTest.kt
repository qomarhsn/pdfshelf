package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two-row bottom panel (user-approved UI batch, item 4): page numbers around the scrubber
 * (row 1) open the "Go to page" dialog, and releasing a drag commits the jump.
 */
@RunWith(AndroidJUnit4::class)
class ReaderToolbarTest {

    @get:Rule
    val rule = createComposeRule()

    private val sheets = mutableListOf<ReaderSheet>()
    private val jumps = mutableListOf<Int>()

    private fun setState(page: Int, pageCount: Int) {
        rule.setContent {
            MaterialTheme {
                ReaderToolbar(
                    state = ReaderUiState(pageCount = pageCount, position = ReaderPosition(page, 0f)),
                    onOpenSheet = { sheet -> sheet?.let { sheets.add(it) } },
                    onJump = { jumps.add(it) },
                    bottomBand = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.testTag("toolbar"),
                )
            }
        }
    }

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
}
