package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Amber used for search hits: pale fills for the other matches, a stroke for the active one. */
private val HIT_COLOR = Color(0xFFFFA000)

/**
 * Where the FULL page sits inside a host that is larger or smaller than it: the crop window
 * item shows only part of the page, so marks and gestures work on the item and map through
 * this frame. A null frame means the host IS the page.
 */
internal data class PageFrame(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * Draws everything that sits on top of the page art: saved highlights, the current search
 * matches and the selection. All rects are page fractions, so the layer scales with the page
 * at any zoom without recomputing anything.
 */
@Composable
internal fun PageMarkLayer(
    highlights: List<HighlightMark>,
    hits: List<SearchMark>,
    selection: TextSelection?,
    modifier: Modifier = Modifier,
    frame: PageFrame? = null,
) {
    val handleColor = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.fillMaxSize()) {
        // The page rectangle in this canvas: the whole canvas uncropped, the frame under crop.
        val originX = frame?.left ?: 0f
        val originY = frame?.top ?: 0f
        val pageW = frame?.width ?: size.width
        val pageH = frame?.height ?: size.height
        fun drawFraction(rect: com.qomarhsn.pdfshelf.core.pdf.PageRect, color: Color) {
            drawRect(
                color = color,
                topLeft = Offset(originX + rect.left * pageW, originY + rect.top * pageH),
                size = Size(
                    (rect.right - rect.left) * pageW,
                    (rect.bottom - rect.top) * pageH,
                ),
            )
        }

        highlights.forEach { mark ->
            val color = Color(HighlightPalette.color(mark.colorIndex))
            mark.rects.forEach { drawFraction(it, color.copy(alpha = 0.55f)) }
        }
        hits.forEach { hit ->
            hit.rects.forEach { rect ->
                drawFraction(rect, HIT_COLOR.copy(alpha = if (hit.active) 0.34f else 0.18f))
                if (hit.active) {
                    drawRect(
                        color = HIT_COLOR,
                        topLeft = Offset(originX + rect.left * pageW, originY + rect.top * pageH),
                        size = Size(
                            (rect.right - rect.left) * pageW,
                            (rect.bottom - rect.top) * pageH,
                        ),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
        }
        if (selection != null) {
            selection.rects.forEach { drawFraction(it, handleColor.copy(alpha = 0.3f)) }
            val (start, end) = selectionHandles(selection, pageW, pageH)
            listOf(start, end).map { Offset(originX + it.x, originY + it.y) }.forEach { point ->
                drawCircle(color = Color.White, radius = 8.dp.toPx(), center = point)
                drawCircle(color = handleColor, radius = 5.5f.dp.toPx(), center = point)
            }
        }
    }
}

/** The start and end handle anchors, in page pixels: first line's left end, last line's right. */
fun selectionHandles(selection: TextSelection, width: Float, height: Float): Pair<Offset, Offset> {
    val first = selection.rects.minByOrNull { it.top } ?: return Offset.Zero to Offset.Zero
    val last = selection.rects.maxByOrNull { it.bottom } ?: return Offset.Zero to Offset.Zero
    return Offset(first.left * width, first.bottom * height) to Offset(last.right * width, last.bottom * height)
}

/**
 * Text gestures for one page: a long press starts a word selection, and dragging one of the
 * two handles extends it. Nothing is consumed until the gesture is recognised, so scrolling,
 * paging and pinching still work; once a handle is grabbed or a long press lands, the rest of
 * the gesture is consumed so it can't also scroll or count as a tap.
 */
@Composable
internal fun Modifier.pageTextGestures(
    selection: TextSelection?,
    onLongPress: ((x: Float, y: Float) -> Unit)?,
    onHandleDrag: ((start: Boolean, x: Float, y: Float) -> Unit)?,
    frame: PageFrame? = null,
): Modifier {
    if (onLongPress == null && onHandleDrag == null) return this
    val currentSelection = rememberUpdatedState(selection)
    val longPress = rememberUpdatedState(onLongPress)
    val handleDrag = rememberUpdatedState(onHandleDrag)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Page rectangle inside this node: all of it, or the crop frame; every position
            // reported upward is a fraction of the FULL page either way.
            val originX = frame?.left ?: 0f
            val originY = frame?.top ?: 0f
            val width = frame?.width ?: size.width.toFloat()
            val height = frame?.height ?: size.height.toFloat()
            if (width <= 0f || height <= 0f) return@awaitEachGesture

            val handleRadius = 30.dp.toPx()
            val current = currentSelection.value
            val handles = current?.let { selectionHandles(it, width, height) }
                ?.let { (a, b) -> Offset(originX + a.x, originY + a.y) to Offset(originX + b.x, originY + b.y) }
            if (handles != null && handleDrag.value != null) {
                val startDistance = (down.position - handles.first).getDistance()
                val endDistance = (down.position - handles.second).getDistance()
                if (startDistance <= handleRadius || endDistance <= handleRadius) {
                    val draggingStart = startDistance <= endDistance
                    down.consume()
                    handleDrag.value?.invoke(
                        draggingStart,
                        (down.position.x - originX) / width,
                        (down.position.y - originY) / height,
                    )
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val pressed = change.pressed
                        change.consume()
                        handleDrag.value?.invoke(
                            draggingStart,
                            (change.position.x - originX) / width,
                            (change.position.y - originY) / height,
                        )
                        if (!pressed) break
                    }
                    return@awaitEachGesture
                }
            }

            val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            long.consume()
            longPress.value?.invoke((long.position.x - originX) / width, (long.position.y - originY) / height)
            // Swallow the rest so the release is not read as a tap.
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val pressed = change.pressed
                change.consume()
                if (!pressed) break
            }
        }
    }
}
