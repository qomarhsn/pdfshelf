package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the content box of a scanned page from a grayscale array (SPEC "Detector"). Pure
 * Kotlin on a row-major array with 0 = black, 1 = white — no android.* imports, so the JVM
 * tests drive every rule. The analyzer renders at [LONG_EDGE_TARGET] on the long edge before
 * handing a page here.
 *
 * Every number below is a SPEC starting value kept as a named constant; they are tuned on
 * the real fixtures in `.plan/fixtures/crop` (plan Milestone 2). Cutting real content is
 * worse than leaving white space: in doubt, keep.
 */
object ContentDetector {

    /** dark = gray < [DARK_PAPER_RATIO] * paper (SPEC step 1). */
    const val DARK_PAPER_RATIO = 0.45f

    /** The paper gray: the 80th percentile of the page's gray (SPEC step 1). */
    const val PAPER_PERCENTILE = 0.80f

    /** A border row/column peels while more than this fraction of it is dark (SPEC step 2). */
    const val PEEL_DARK_MAJORITY = 0.50f

    /** At most this fraction of each side's length may peel away (SPEC step 2). */
    const val PEEL_MAX_FRACTION = 0.20f

    /** Ink needs gray < [INK_LOCAL_MEAN] * local mean (SPEC step 3). */
    const val INK_LOCAL_MEAN = 0.85f

    /** ... and gray < [INK_PAPER] * paper (SPEC step 3). */
    const val INK_PAPER = 0.80f

    /** Local mean window is the page width divided by this (SPEC step 3). */
    const val LOCAL_WINDOW_DIVISOR = 16

    /** The content box pads by this fraction of the page WIDTH on every side (SPEC rule 9). */
    const val PAD_FRACTION = 0.015f

    /**
     * Detects the content box of one page.
     *
     * @param gray row-major grayscale, 0 = black, 1 = white, exactly `width * height` long
     */
    fun detect(gray: FloatArray, width: Int, height: Int): Detection {
        require(width > 0 && height > 0) { "empty page" }
        require(gray.size == width * height) { "gray must hold width*height values" }

        val paper = percentile(gray, PAPER_PERCENTILE)
        val darkThreshold = DARK_PAPER_RATIO * paper

        // SPEC step 2: peel black scanner borders, at most 20% per side.
        val bounds = peelBorders(gray, width, height, darkThreshold)

        // SPEC step 3: ink = dark, or locally darker than both the neighbourhood and the paper.
        val ink = inkMask(gray, width, bounds, paper, darkThreshold)

        // SPEC step 4: connected components over the ink.
        val components = findComponents(ink, bounds.width(), bounds.height())

        val keptBox = if (components.isEmpty()) {
            // No ink anywhere: a blank page shows an empty window (full-page box placeholder).
            return Detection(PageRect(0f, 0f, 1f, 1f), paperOf(paper), CropConfidence.BLANK, 0f)
        } else {
            unionBox(components)
        }

        // SPEC rule 9: pad by 1.5% of the page width, clamped to the page.
        val pad = (PAD_FRACTION * width).roundToInt()
        val left = max(0, bounds.left + keptBox.left - pad)
        val top = max(0, bounds.top + keptBox.top - pad)
        val right = min(width, bounds.left + keptBox.right + pad)
        val bottom = min(height, bounds.top + keptBox.bottom + pad)
        val box = PageRect(
            left = left.toFloat() / width,
            top = top.toFloat() / height,
            right = right.toFloat() / width,
            bottom = bottom.toFloat() / height,
        ).normalized()
        return Detection(box, paperOf(paper), CropConfidence.OK, rejectedInk = 0f)
    }

    // ---- Steps -----------------------------------------------------------------------

    private fun paperOf(paper: Float): Int = (paper * 255f).roundToInt().coerceIn(0, 255)

    /** Percentile of a 0..1 grayscale array via a 256-level histogram (input came from 8-bit). */
    private fun percentile(gray: FloatArray, q: Float): Float {
        val bins = IntArray(256)
        for (v in gray) bins[(v.coerceIn(0f, 1f) * 255f).roundToInt()]++
        val target = (q * gray.size).roundToInt().coerceAtLeast(1)
        var acc = 0
        for (level in 0 until 256) {
            acc += bins[level]
            if (acc >= target) return level / 255f
        }
        return 1f
    }

    /** Interior bounds after border peeling, in page pixels ([Bounds.right]/[Bounds.bottom] exclusive). */
    private class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun width(): Int = right - left
        fun height(): Int = bottom - top
    }

    private fun peelBorders(gray: FloatArray, width: Int, height: Int, darkThreshold: Float): Bounds {
        var left = 0
        var top = 0
        var right = width
        var bottom = height
        val maxHorizontal = (PEEL_MAX_FRACTION * width).toInt()
        val maxVertical = (PEEL_MAX_FRACTION * height).toInt()
        var peeled = 0
        while (peeled < maxVertical && rowDarkFraction(gray, width, top, left, right, darkThreshold) > PEEL_DARK_MAJORITY) {
            top++; peeled++
        }
        peeled = 0
        while (peeled < maxVertical && rowDarkFraction(gray, width, bottom - 1, left, right, darkThreshold) > PEEL_DARK_MAJORITY) {
            bottom--; peeled++
        }
        peeled = 0
        while (peeled < maxHorizontal && columnDarkFraction(gray, width, left, top, bottom, darkThreshold) > PEEL_DARK_MAJORITY) {
            left++; peeled++
        }
        peeled = 0
        while (peeled < maxHorizontal && columnDarkFraction(gray, width, right - 1, top, bottom, darkThreshold) > PEEL_DARK_MAJORITY) {
            right--; peeled++
        }
        return Bounds(left, top, max(left + 1, right), max(top + 1, bottom))
    }

    private fun rowDarkFraction(
        gray: FloatArray,
        width: Int,
        y: Int,
        from: Int,
        to: Int,
        darkThreshold: Float,
    ): Float {
        if (to <= from) return 0f
        var dark = 0
        val offset = y * width
        for (x in from until to) {
            if (gray[offset + x] < darkThreshold) dark++
        }
        return dark.toFloat() / (to - from)
    }

    private fun columnDarkFraction(
        gray: FloatArray,
        width: Int,
        x: Int,
        from: Int,
        to: Int,
        darkThreshold: Float,
    ): Float {
        if (to <= from) return 0f
        var dark = 0
        for (y in from until to) {
            if (gray[y * width + x] < darkThreshold) dark++
        }
        return dark.toFloat() / (to - from)
    }

    private class Ink(val mask: BooleanArray, val interiorWidth: Int, val interiorHeight: Int)

    private fun inkMask(
        gray: FloatArray,
        width: Int,
        bounds: Bounds,
        paper: Float,
        darkThreshold: Float,
    ): Ink {
        val iw = bounds.width()
        val ih = bounds.height()
        val mask = BooleanArray(iw * ih)
        val radius = max(1, width / LOCAL_WINDOW_DIVISOR / 2)
        val mean = localMean(gray, width, bounds, radius)

        val localLimit = INK_LOCAL_MEAN
        val paperLimit = INK_PAPER * paper
        for (y in 0 until ih) {
            val rowOffset = y * iw
            val pageRow = bounds.top + y
            for (x in 0 until iw) {
                val g = gray[pageRow * width + bounds.left + x]
                val m = mean[rowOffset + x]
                mask[rowOffset + x] =
                    (g < localLimit * m && g < paperLimit) || g < darkThreshold
            }
        }
        return Ink(mask, iw, ih)
    }

    /** Box mean over a square window of [radius], exact counts at the interior edges. */
    private fun localMean(gray: FloatArray, width: Int, bounds: Bounds, radius: Int): FloatArray {
        val iw = bounds.width()
        val ih = bounds.height()
        // Horizontal pass: per row, windowed sums of the interior's gray.
        val rowSum = FloatArray(iw * ih)
        val rowWidth = IntArray(iw)
        val prefix = FloatArray(iw + 1)
        for (y in 0 until ih) {
            val pageRow = (bounds.top + y) * width
            for (x in 0 until iw) prefix[x + 1] = prefix[x] + gray[pageRow + bounds.left + x]
            for (x in 0 until iw) {
                val a = max(0, x - radius)
                val b = min(iw, x + radius + 1)
                rowSum[y * iw + x] = prefix[b] - prefix[a]
                rowWidth[x] = b - a
            }
        }
        // Vertical pass: windowed sums over the horizontal sums, divided by the exact area.
        val out = FloatArray(iw * ih)
        val vPrefix = FloatArray(ih + 1)
        for (x in 0 until iw) {
            for (y in 0 until ih) vPrefix[y + 1] = vPrefix[y] + rowSum[y * iw + x]
            for (y in 0 until ih) {
                val a = max(0, y - radius)
                val b = min(ih, y + radius + 1)
                val area = rowWidth[x] * (b - a)
                out[y * iw + x] = (vPrefix[b] - vPrefix[a]) / area
            }
        }
        return out
    }

    /** One connected ink component: bounds in interior coordinates (right/bottom exclusive). */
    private class Component {
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var bottom = Int.MIN_VALUE
        var pixels = 0
    }

    /** Run-length encoding + union-find over rows (SPEC step 4). */
    private fun findComponents(ink: Ink, interiorWidth: Int, interiorHeight: Int): List<Component> {
        class Run(val start: Int, val end: Int, val y: Int, val id: Int, var parent: Int)

        val runs = ArrayList<Run>()
        var prev = ArrayList<Run>()
        var curr = ArrayList<Run>()

        fun find(id: Int): Int {
            var root = id
            while (runs[root].parent != root) root = runs[root].parent
            var node = id
            while (runs[node].parent != node) {
                val next = runs[node].parent
                runs[node].parent = root
                node = next
            }
            return root
        }

        for (y in 0 until interiorHeight) {
            val offset = y * interiorWidth
            var x = 0
            while (x < interiorWidth) {
                if (!ink.mask[offset + x]) {
                    x++
                    continue
                }
                val start = x
                while (x < interiorWidth && ink.mask[offset + x]) x++
                val id = runs.size
                runs.add(Run(start, x, y, id, id))
                for (p in prev) {
                    if (p.start < x && p.end > start) {
                        val a = find(id)
                        val b = find(p.id)
                        if (a != b) runs[a].parent = b
                    }
                }
                curr.add(runs[id])
            }
            val swap = prev
            swap.clear()
            prev = curr
            curr = swap
        }

        val merged = HashMap<Int, Component>()
        for (run in runs) {
            val root = find(run.id)
            val c = merged.getOrPut(root) { Component() }
            c.left = min(c.left, run.start)
            c.right = max(c.right, run.end)
            c.top = min(c.top, run.y)
            c.bottom = max(c.bottom, run.y + 1)
            c.pixels += run.end - run.start
        }
        return merged.values.toList()
    }

    private fun unionBox(components: List<Component>): Component {
        val box = Component()
        for (c in components) {
            box.left = min(box.left, c.left)
            box.top = min(box.top, c.top)
            box.right = max(box.right, c.right)
            box.bottom = max(box.bottom, c.bottom)
            box.pixels += c.pixels
        }
        return box
    }
}
