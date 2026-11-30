package com.qomarhsn.pdfshelf.feature.reader

import kotlin.math.roundToInt

/** Saved reading position (PRD F5): a zero-based page plus the scrolled fraction of that page. */
data class ReaderPosition(val page: Int, val offset: Float) {
    fun clamped(pageCount: Int): ReaderPosition {
        if (pageCount <= 0) return ReaderPosition(0, 0f)
        return ReaderPosition(page.coerceIn(0, pageCount - 1), offset.coerceIn(0f, 1f))
    }
}

/** One item of the continuous list as laid out: index, top in viewport pixels (may be negative), height. */
data class VisibleItem(val index: Int, val offset: Int, val size: Int)

/**
 * Pure geometry for the continuous reader: which page counts as current, how the first
 * visible item maps to a saved position and back. The composable only feeds layout numbers in.
 */
object ReaderGeometry {

    /** The item containing the viewport's vertical centre, or null when nothing is visible. */
    fun pageAtCentre(items: List<VisibleItem>, viewportHeight: Int): Int? {
        val centre = viewportHeight / 2f
        return items.lastOrNull { it.offset <= centre && it.offset + it.size > centre }?.index
            ?: items.lastOrNull()?.index
    }

    /** Exact restore recipe: first visible item plus how far it has scrolled (fraction of its height). */
    fun positionOf(first: VisibleItem): ReaderPosition {
        if (first.size <= 0 || first.offset >= 0) return ReaderPosition(first.index, 0f)
        return ReaderPosition(first.index, (-first.offset).toFloat() / first.size)
    }

    /** Scroll offset (pixels) that puts [position] back, given the item's laid-out height. */
    fun scrollOffsetPx(position: ReaderPosition, itemHeightPx: Int): Int =
        if (itemHeightPx <= 0) 0 else (position.offset * itemHeightPx).roundToInt()
}

/** Zoom range and anchoring math for the pinch/double-tap container. */
object ZoomMath {

    const val MIN = 1f
    const val MAX = 5f
    const val DOUBLE_TAP = 2.5f

    fun clamp(zoom: Float): Float = zoom.coerceIn(MIN, MAX)

    /**
     * Horizontal scroll so the content point under [anchorViewport] (viewport pixels) stays
     * there when zoom changes [from] -> [to]; [contentWidth] gives the content width at a zoom.
     */
    fun anchoredScroll(
        scroll: Int,
        viewport: Int,
        anchorViewport: Int,
        from: Float,
        to: Float,
        contentWidth: (zoom: Float) -> Int,
    ): Int {
        val anchorContent = scroll + anchorViewport
        val target = anchorContent * (to / from) - anchorViewport
        val maxScroll = (contentWidth(to) - viewport).coerceAtLeast(0)
        return target.roundToInt().coerceIn(0, maxScroll)
    }

    /**
     * Scroll offset inside the anchor item after a zoom: the anchor point keeps its viewport
     * y. Never negative (an anchor near the item top may drift a little instead).
     */
    fun anchoredItemOffset(anchorWithinItemPx: Int, anchorViewportY: Int, from: Float, to: Float): Int =
        (anchorWithinItemPx * (to / from) - anchorViewportY).roundToInt().coerceAtLeast(0)
}
