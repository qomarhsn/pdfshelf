package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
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
 * the page count and would draw track only, and both gestures still work.
 */
@RunWith(AndroidJUnit4::class)
class BookCardTest {

    @get:Rule
    val rule = createComposeRule()

    private fun book(lastPage: Int, lastOffset: Float = 0f, opened: Boolean = true) = BookEntity(
        id = "b1",
        uri = "content://x",
        treeUri = null,
        displayName = "t.pdf",
        title = "Attention",
        pageCount = 20,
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
        isEncrypted = false,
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
}
