package com.qomarhsn.pdfshelf.core.pdf

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The pixel size a page is rendered at. The layout size of a page item is decided elsewhere
 * (ReaderGeometry); this is what the renderer asks the engine for, capped by [RenderCap].
 */
data class RenderSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
}

/**
 * Caps the pixel size a page is rendered at (M8 hardening). A long-screenshot page (1080 x 40000 pt)
 * at fit-width is 720 x 26666 px — 77 MB of ARGB, above what the reader's bitmap cache may hold and
 * past the largest texture most GPUs upload (HWUI then silently draws nothing). Such a page is
 * rendered smaller and scaled up by the view; zoomed tiles still render 1:1, so text sharpens
 * the moment the user zooms or as soon as the tile layer covers the page (see [PageRenderer.isDownscaled]).
 * Two bounds, both in render pixels: total bytes ([maxBytes], ARGB_8888) and the longest edge
 * ([maxEdge]). A page already inside them keeps its size exactly.
 */
object RenderCap {

    fun fit(width: Int, height: Int, maxBytes: Int, maxEdge: Int): RenderSize {
        if (width <= 0 || height <= 0) return RenderSize(max(width, 1), max(height, 1))
        val bytes = width.toLong() * height * BYTES_PER_PIXEL
        val scale = minOf(
            1.0,
            sqrt(maxBytes.toDouble() / bytes),
            maxEdge.toDouble() / maxOf(width, height),
        )
        if (scale >= 1.0) return RenderSize(width, height)
        return RenderSize(max((width * scale).roundToInt(), 1), max((height * scale).roundToInt(), 1))
    }

    /** ARGB_8888, the only config the engine renders. */
    const val BYTES_PER_PIXEL = 4L

    /** Longest edge any page bitmap may have: below the 8192 limit of the smallest GPUs still in use. */
    const val MAX_EDGE_PX = 8192
}
