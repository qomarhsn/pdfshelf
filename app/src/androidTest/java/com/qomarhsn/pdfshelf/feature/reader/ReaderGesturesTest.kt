package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The reader's gesture layer on a real device: a pinch must reach [Modifier.readerGestures]
 * (two fingers, consumed in the Initial pass) while taps and double-taps still arrive. adb can
 * only inject one pointer, so this is the automated proof that pinch zoom works.
 */
@RunWith(AndroidJUnit4::class)
class ReaderGesturesTest {

    @get:Rule
    val rule = createComposeRule()

    private val zoom = mutableFloatStateOf(1f)
    private val taps = mutableIntStateOf(0)
    private val doubleTaps = mutableIntStateOf(0)

    @Before
    fun setUp() {
        zoom.floatValue = 1f
        taps.intValue = 0
        doubleTaps.intValue = 0
        rule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(320.dp)
                        .testTag("page")
                        .readerGestures(
                            onTransform = { _, _, factor ->
                                zoom.floatValue = (zoom.floatValue * factor).coerceIn(1f, 5f)
                            },
                            onTap = { taps.intValue++ },
                            onDoubleTap = { doubleTaps.intValue++ },
                        ),
                ) {
                    Text("page")
                }
            }
        }
    }

    @Test
    fun pinchOutZoomsIn() {
        rule.onNodeWithTag("page").performTouchInput {
            down(0, center + Offset(-40f, -40f))
            down(1, center + Offset(40f, 40f))
            moveTo(0, center + Offset(-130f, -130f))
            moveTo(1, center + Offset(130f, 130f))
            up(0)
            up(1)
        }
        rule.waitForIdle()
        assertTrue("zoom was ${zoom.floatValue}", zoom.floatValue > 1.5f)
    }

    @Test
    fun pinchInZoomsOut() {
        zoom.floatValue = 3f
        rule.onNodeWithTag("page").performTouchInput {
            down(0, center + Offset(-130f, -130f))
            down(1, center + Offset(130f, 130f))
            moveTo(0, center + Offset(-40f, -40f))
            moveTo(1, center + Offset(40f, 40f))
            up(0)
            up(1)
        }
        rule.waitForIdle()
        assertTrue("zoom was ${zoom.floatValue}", zoom.floatValue < 2f)
    }

    @Test
    fun tapTogglesChrome() {
        rule.onNodeWithTag("page").performTouchInput { click() }
        // A tap is only settled once the second-tap window closes (double-tap detection).
        rule.waitUntil(timeoutMillis = 2_000) { taps.intValue == 1 }
        assertEquals(0, doubleTaps.intValue)
    }

    @Test
    fun doubleTapIsDeliveredOnce() {
        rule.onNodeWithTag("page").performTouchInput { doubleClick(center) }
        rule.waitUntil(timeoutMillis = 2_000) { doubleTaps.intValue == 1 }
        assertEquals(0, taps.intValue)
    }
}
