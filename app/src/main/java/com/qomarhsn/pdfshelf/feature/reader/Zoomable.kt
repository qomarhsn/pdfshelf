package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged

/**
 * Gesture plumbing for the page containers. Pinch (two pointers) is consumed in the Initial
 * pass, before the scrollable children see it, so a LazyColumn or pager stops scrolling the
 * moment a second finger lands; single-finger scrolls are left to the children unless
 * [onDrag] is given (paged pages pan themselves while zoomed in, or when the page is taller
 * than the screen). [onDrag] returns true when it handled the movement, so a horizontal swipe
 * can still reach the pager. Taps and double-taps follow.
 */
@Composable
fun Modifier.readerGestures(
    onTransform: (centroid: Offset, pan: Offset, zoom: Float) -> Unit,
    onTap: () -> Unit,
    onDoubleTap: (Offset) -> Unit,
    onDrag: ((pan: Offset) -> Boolean)? = null,
): Modifier {
    val dragHandler = rememberUpdatedState(onDrag)
    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                // The down must come first: returning from a gesture block with no pointers
                // down makes awaitEachGesture restart without ever suspending (a busy loop).
                val down = awaitFirstDown(requireUnconsumed = false)
                val handler = dragHandler.value ?: return@awaitEachGesture
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    if (event.changes.count { it.pressed } > 1) return@awaitEachGesture // pinch owns it
                    val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                    if (change.isConsumed || !change.pressed) return@awaitEachGesture
                    val delta = change.positionChange()
                    if (delta != Offset.Zero) {
                        if (handler(delta)) change.consume()
                    }
                }
            }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed >= 2) break
                    if (pressed == 0) return@awaitEachGesture
                }
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    if (zoom != 1f || pan != Offset.Zero) {
                        val centroid = event.calculateCentroid(useCurrent = true)
                        if (centroid.isSpecified) onTransform(centroid, pan, zoom)
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                    if (event.changes.none { it.pressed }) return@awaitEachGesture
                }
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onTap = { onTap() },
                onDoubleTap = onDoubleTap,
            )
        }
}
