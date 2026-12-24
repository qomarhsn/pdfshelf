package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.database.BookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shared tonal book card with the progress border (user-approved UI-6): grid and continue
 * cards carry the reading progress (border + text/state description), never-opened books show
 * the page count and would draw track only, and both gestures still work. The fixed slots
 * (user-approved UI-7) pin every card of a row to one height.
 */
@RunWith(AndroidJUnit4::class)
class BookCardTest {

    @get:Rule
    val rule = createComposeRule()

    private fun book(
        lastPage: Int,
        lastOffset: Float = 0f,
        opened: Boolean = true,
        title: String = "Attention",
        pageCount: Int = 20,
        encrypted: Boolean = false,
    ) = BookEntity(
        id = "b1",
        uri = "content://x",
        treeUri = null,
        displayName = "t.pdf",
        title = title,
        pageCount = pageCount,
        sizeBytes = 1L,
        fingerprint = "f",
        coverPath = null,
        addedAt = 0L,
        lastOpenedAt = if (opened) 1_000L else null,
        lastPage = lastPage,
        lastOffset = lastOffset,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = encrypted,
    )

    @Test
    fun gridCardShowsPercentForAnOpenBook() {
        // Page 7 of 20 = 35%.
        rule.setContent { MaterialTheme { BookGridCard(book(7), onClick = {}, onLongClick = {}) } }

        rule.onNodeWithText("Attention").assertExists()
        rule.onNodeWithText("35% read").assertExists()
    }

    @Test
    fun gridCardShowsPageCountForANeverOpenedBook() {
        rule.setContent { MaterialTheme { BookGridCard(book(0, opened = false), onClick = {}, onLongClick = {}) } }

        // Track-only border; the meta line stays the page count, not a percent.
        rule.onNodeWithText("20 pages").assertExists()
        rule.onNodeWithText("0% read").assertDoesNotExist()
    }

    @Test
    fun gridCardShowsLockedForAProtectedBook() {
        rule.setContent {
            MaterialTheme {
                BookGridCard(
                    book(0, opened = false, pageCount = 0, encrypted = true),
                    onClick = {},
                    onLongClick = {},
                )
            }
        }

        rule.onNodeWithText("Locked").assertExists()
        rule.onNodeWithText("0 pages").assertDoesNotExist()
    }

    @Test
    fun listRowShowsLockedForAProtectedBook() {
        rule.setContent {
            MaterialTheme {
                BookListRow(
                    book(0, opened = false, pageCount = 0, encrypted = true),
                    onClick = {},
                    onLongClick = {},
                )
            }
        }

        rule.onNodeWithText("Locked").assertExists()
        rule.onNodeWithText("0 pages").assertDoesNotExist()
    }

    @Test
    fun gridCardClickAndLongPressStillFire() {
        var clicked = false
        var longPressed = false
        rule.setContent {
            MaterialTheme {
                BookGridCard(
                    book(0, opened = false),
                    onClick = { clicked = true },
                    onLongClick = { longPressed = true },
                )
            }
        }

        rule.onNodeWithText("Attention").performClick()
        rule.runOnIdle { assertTrue(clicked) }
        rule.onNodeWithText("Attention").performTouchInput { longClick() }
        rule.runOnIdle { assertTrue(longPressed) }
    }

    @Test
    fun continueCardStatesItsProgressForTalkBack() {
        // Page 12 of 20 = 60%.
        rule.setContent { MaterialTheme { ContinueCard(book(12), pageThumbPath = null, onClick = {}) } }

        rule.onNodeWithText("Attention").assertExists()
        // The fixed footer states the progress in text too; TalkBack gets it as state description.
        rule.onNodeWithText("60% read").assertExists()
        rule.onNode(
            SemanticsMatcher("state description") { node ->
                node.config.getOrNull(SemanticsProperties.StateDescription) == "60% read"
            },
        ).assertExists()
    }

    @Test
    fun continueCardOpensTheBook() {
        var opened = ""
        rule.setContent { MaterialTheme { ContinueCard(book(12), pageThumbPath = null, onClick = { opened = "reader" }) } }

        rule.onNodeWithText("Attention").performClick()
        rule.runOnIdle { assertEquals("reader", opened) }
    }

    @Test
    fun cardsWithOneAndTwoLineTitlesHaveEqualHeights() {
        val longTitle = "Attention Is All You Need and Other Collected Papers on Attention Mechanisms"
        rule.setContent {
            MaterialTheme {
                Row(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                    Box(modifier = Modifier.weight(1f).testTag("card-one-line")) {
                        BookGridCard(book(7, title = "Attention"), onClick = {}, onLongClick = {})
                    }
                    Box(modifier = Modifier.weight(1f).testTag("card-two-line")) {
                        BookGridCard(book(7, title = longTitle), onClick = {}, onLongClick = {})
                    }
                }
            }
        }

        val oneLine = rule.onNodeWithTag("card-one-line").fetchSemanticsNode().boundsInRoot.height
        val twoLine = rule.onNodeWithTag("card-two-line").fetchSemanticsNode().boundsInRoot.height
        assertTrue("2-line title must actually wrap for this test", twoLine > 0)
        assertEquals(oneLine.toFloat(), twoLine.toFloat(), 0.5f)
    }
}
