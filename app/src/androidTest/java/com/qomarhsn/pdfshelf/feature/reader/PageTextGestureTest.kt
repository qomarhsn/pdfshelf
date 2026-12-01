package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Text selection gestures on a real device: a long press must start a selection without also
 * counting as a tap, a plain tap must still toggle the chrome, and dragging a handle must
 * report fractional positions instead of scrolling the page.
 */
@RunWith(AndroidJUnit4::class)
class PageTextGestureTest {

    @get:Rule
    val rule = createComposeRule()

    private val longPresses = mutableListOf<Offset>()
    private val drags = mutableListOf<Triple<Boolean, Float, Float>>()
    private val taps = mutableIntStateOf(0)
    private val selection = mutableStateOf<TextSelection?>(null)

    private fun setPage() {
        rule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(300.dp)
                        .testTag("page")
                        .readerGestures(
                            onTransform = { _, _, _ -> },
                            onTap = { taps.intValue++ },
                            onDoubleTap = { },
                        )
                        .pageTextGestures(
                            selection = selection.value,
                            onLongPress = { x, y -> longPresses += Offset(x, y) },
                            onHandleDrag = { start, x, y -> drags += Triple(start, x, y) },
                        ),
                )
            }
        }
    }

    @Test
    fun longPressSelectsWithoutTogglingChrome() {
        setPage()
        rule.onNodeWithTag("page").performTouchInput { longClick(center) }
        rule.waitForIdle()
        assertEquals("one long press", 1, longPresses.size)
        assertEquals(0.5f, longPresses.single().x, 0.05f)
        assertEquals(0.5f, longPresses.single().y, 0.05f)
        assertEquals("the release is not a tap", 0, taps.intValue)
    }

    @Test
    fun tapStillTogglesChrome() {
        setPage()
        rule.onNodeWithTag("page").performTouchInput { click(center) }
        // A tap settles only once the double-tap window closes.
        rule.waitUntil(timeoutMillis = 2_000) { taps.intValue == 1 }
        assertTrue("a tap is not a long press", longPresses.isEmpty())
    }

    @Test
    fun draggingTheEndHandleReportsFractionsWithoutTapping() {
        selection.value = TextSelection(
            page = 0,
            anchor = 0,
            focus = 4,
            rects = listOf(PageRect(0.1f, 0.2f, 0.5f, 0.3f)),
            text = "word",
        )
        setPage()
        val node = rule.onNodeWithTag("page").fetchSemanticsNode()
        val width = node.size.width.toFloat()
        val height = node.size.height.toFloat()
        val end = Offset(0.5f * width, 0.3f * height)
        val target = Offset(0.85f * width, 0.3f * height)

        rule.onNodeWithTag("page").performTouchInput {
            down(end)
            moveTo(end + Offset(24f, 0f))
            moveTo(target)
            up()
        }
        rule.waitForIdle()

        assertTrue("handle drag reported", drags.isNotEmpty())
        assertFalse("the end handle was grabbed", drags.first().first)
        assertTrue("the drag followed the finger to ${drags.last()}", drags.last().second > 0.7f)
        assertEquals("a handle drag is not a tap", 0, taps.intValue)
        assertTrue("no selection was started", longPresses.isEmpty())
    }
}
