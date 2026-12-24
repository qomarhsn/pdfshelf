package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qomarhsn.pdfshelf.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The selection toolbar pins "Clear the selection" at the end of the bar so it stays fully
 * visible on a 360 dp phone (F-Droid review, 1.1.0) while the other actions scroll.
 */
@RunWith(AndroidJUnit4::class)
class ReaderSelectionBarTest {

    @get:Rule
    val rule = createComposeRule()

    private fun setBar(widthDp: Int, onDismiss: () -> Unit = {}) {
        rule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.width(widthDp.dp).testTag("bar-container")) {
                    ReaderSelectionBar(
                        canHighlight = true,
                        onCopy = {},
                        onColor = {},
                        onNote = {},
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }

    @Test
    fun dismissButtonStaysFullyVisibleAt360dpWidth() {
        setBar(widthDp = 360)

        val close = rule.onNodeWithContentDescription("Clear the selection")
        close.assertIsDisplayed()
        val container = rule.onNodeWithTag("bar-container").fetchSemanticsNode().boundsInRoot
        val closeBounds = close.fetchSemanticsNode().boundsInRoot
        // Reported bounds are clipped to the scroll viewport, so an offscreen button shows up as
        // a sliver: its width drops below its full 48 dp square touch target.
        assertTrue(
            "dismiss button must keep its full 48 dp touch target, got ${closeBounds.width}x${closeBounds.height}",
            closeBounds.width >= closeBounds.height - 0.5f,
        )
        assertTrue(
            "dismiss button right edge ${closeBounds.right} must stay inside ${container.right}",
            closeBounds.right <= container.right + 0.5f,
        )
        assertTrue(
            "dismiss button left edge ${closeBounds.left} must stay at or right of ${container.left}",
            closeBounds.left >= container.left - 0.5f,
        )
    }

    @Test
    fun dismissButtonStillClearsSelectionAt360dpWidth() {
        var dismissed = false
        setBar(widthDp = 360, onDismiss = { dismissed = true })

        rule.onNodeWithContentDescription("Clear the selection").performClick()
        rule.runOnIdle { assertTrue(dismissed) }
    }

    @Test
    fun colourSwatchesAndNoteRemainReachableAt360dpWidth() {
        setBar(widthDp = 360)

        val res = { id: Int ->
            InstrumentationRegistry.getInstrumentation().targetContext.getString(id)
        }
        rule.onNodeWithContentDescription(res(R.string.highlight_amber)).assertExists()
        rule.onNodeWithContentDescription(res(R.string.reader_selection_note)).assertExists()
        rule.onNodeWithContentDescription(res(R.string.reader_selection_copy)).assertExists()
    }
}
