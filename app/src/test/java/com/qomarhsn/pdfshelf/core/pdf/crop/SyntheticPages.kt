package com.qomarhsn.pdfshelf.core.pdf.crop

/**
 * Small grayscale image for detector tests: row-major, 0 = black, 1 = white.
 * Sizes mirror the analyzer's input (long edge around [ContentDetector.LONG_EDGE_TARGET]).
 */
class GrayImage(val width: Int, val height: Int, val data: FloatArray = FloatArray(width * height)) {
    operator fun get(x: Int, y: Int): Float = data[y * width + x]
    operator fun set(x: Int, y: Int, value: Float) {
        data[y * width + x] = value
    }

    fun fill(value: Float) {
        java.util.Arrays.fill(data, value)
    }
}

/** Builders for synthetic scanned pages (detector unit tests, plan M1). */
object SyntheticPages {

    private const val GLYPH_W = 3
    private const val GLYPH_H = 12
    private const val STEP_X = 11
    private const val STEP_Y = 26

    fun blank(width: Int, height: Int): GrayImage = GrayImage(width, height).also { it.fill(1f) }

    /**
     * Draws a block of glyph-sized dark strokes on a regular grid, strictly inside
     * [left, top]..[right, bottom], with the first/last column and row pinned to the given
     * edges, so the ink bounding box is exactly that rect.
     */
    fun textBlock(img: GrayImage, left: Int, top: Int, right: Int, bottom: Int, value: Float = 0f) {
        val rows = buildList {
            var y = top
            while (y + GLYPH_H <= bottom) {
                add(y)
                y += STEP_Y
            }
            add(bottom - GLYPH_H)
        }
        val cols = buildList {
            var x = left
            while (x + GLYPH_W <= right) {
                add(x)
                x += STEP_X
            }
            add(right - GLYPH_W)
        }
        for (rowY in rows) {
            for (colX in cols) {
                glyph(img, colX, rowY, value)
            }
        }
    }

    fun glyph(img: GrayImage, x: Int, y: Int, value: Float = 0f) {
        rect(img, x, y, x + GLYPH_W - 1, y + GLYPH_H - 1, value)
    }

    /** Solid dark border frame [thickness] px wide around the page. */
    fun blackBorder(img: GrayImage, thickness: Int) {
        val w = img.width
        val h = img.height
        rect(img, 0, 0, w - 1, thickness - 1)
        rect(img, 0, h - thickness, w - 1, h - 1)
        rect(img, 0, 0, thickness - 1, h - 1)
        rect(img, w - thickness, 0, w - 1, h - 1)
    }

    /** One small square dust speck, [size] px on a side. */
    fun speck(img: GrayImage, x: Int, y: Int, size: Int = 2) {
        rect(img, x, y, x + size - 1, y + size - 1)
    }

    /** Fills the closed rect [x1, y1]..[x2, y2] with [value]. */
    fun rect(img: GrayImage, x1: Int, y1: Int, x2: Int, y2: Int, value: Float = 0f) {
        for (y in y1..y2) {
            for (x in x1..x2) {
                img[x, y] = value
            }
        }
    }
}
