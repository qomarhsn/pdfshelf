package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

    /** Ink over this fraction of the page area means the page is a picture (SPEC fallback). */
    const val PICTURE_INK_AREA = 0.35f

    /** Median gray below this marks the page as a mostly dark, likely inverted scan. */
    const val MOSTLY_DARK_MEDIAN = 0.5f

    /** Percentile used for the "mostly dark" test. */
    const val MEDIAN_PERCENTILE = 0.5f

    /** Long edge the analyzer renders a page at before handing it here (SPEC: about 1000 px). */
    const val LONG_EDGE_TARGET = 1000

    /** Edge-touching components with aspect above this are junk lines (SPEC rule 6). */
    const val EDGE_JUNK_ASPECT = 20f

    /** A solid edge blob: at least this fill ratio ... */
    const val EDGE_JUNK_BLOB_FILL = 0.6f

    /** ... and at least this square of the text height in area (SPEC rule 6, "large"). */
    const val EDGE_JUNK_BLOB_SIZE_OF_H = 1.5f

    /** Left/right edge clusters narrower than this fraction of the page width may be slivers (SPEC rule 7). */
    const val SLIVER_MAX_WIDTH_FRACTION = 0.08f

    /** A sliver must sit this far (fraction of page width) from the main content (SPEC rule 7). */
    const val SLIVER_MIN_GAP_FRACTION = 0.01f

    /** At least this fraction of a sliver's components must be cut by the edge (SPEC rule 7). */
    const val SLIVER_CUT_RATIO = 0.5f

    /**
     * Dust is smaller than this square of the text height (SPEC rule 8). Never dropped by
     * size alone: Arabic dots and harakat, Bangla marks and punctuation are tiny too.
     */
    const val DUST_SIZE_OF_H = 0.25f

    /** ... AND farther than this multiple of the text height from every text-like component. */
    const val DUST_ISOLATION_OF_H = 1.5f

    /** A component this tall or taller may count as a text glyph (specks do not). */
    const val TEXT_LIKE_MIN_HEIGHT_PX = 4

    /** A component taller than this fraction of the page is a blob, not a glyph. */
    const val TEXT_LIKE_MAX_HEIGHT_FRACTION = 0.05f

    /**
     * Detects the content box of one page.
     *
     * @param gray row-major grayscale, 0 = black, 1 = white, exactly `width * height` long
     */
    fun detect(gray: FloatArray, width: Int, height: Int): Detection {
        require(width > 0 && height > 0) { "empty page" }
        require(gray.size == width * height) { "gray must hold width*height values" }

        // SPEC step 1: a mostly dark page is an inverted scan. Trust it only when its light
        // strokes clearly form text — the crop is positionally identical either way, and a
        // dark box around white text would cut the page. Otherwise: picture, whole page.
        val median = percentile(gray, MEDIAN_PERCENTILE)
        val result = if (median < MOSTLY_DARK_MEDIAN) {
            val inverted = FloatArray(gray.size) { 1f - gray[it] }
            val onInverted = analyze(inverted, width, height)
            if (onInverted.confidence == CropConfidence.OK && onInverted.textLikeCount > 0) {
                onInverted
            } else {
                Analysis(PageRect(0f, 0f, 1f, 1f), paperOf(1f - median), CropConfidence.PICTURE, 0f, 0)
            }
        } else {
            analyze(gray, width, height)
        }
        return Detection(result.box, result.paper, result.confidence, result.rejectedInk)
    }

    /** Internal detection outcome: a [Detection] plus what the inverted-scan gate needs. */
    private class Analysis(
        val box: PageRect,
        val paper: Int,
        val confidence: CropConfidence,
        val rejectedInk: Float,
        val textLikeCount: Int,
    )

    private fun analyze(gray: FloatArray, width: Int, height: Int): Analysis {
        val paper = percentile(gray, PAPER_PERCENTILE)
        val darkThreshold = DARK_PAPER_RATIO * paper

        // SPEC step 2: peel black scanner borders, at most 20% per side.
        val bounds = peelBorders(gray, width, height, darkThreshold)

        // SPEC step 3: ink = dark, or locally darker than both the neighbourhood and the paper.
        val ink = inkMask(gray, width, bounds, paper, darkThreshold)

        // SPEC fallback: ink over 35% of the page area is a picture — never cropped.
        val inkPixels = ink.mask.count { it }
        if (inkPixels > PICTURE_INK_AREA * width * height) {
            return Analysis(PageRect(0f, 0f, 1f, 1f), paperOf(paper), CropConfidence.PICTURE, 0f, 0)
        }

        // SPEC step 4: connected components over the ink.
        val components = findComponents(ink, bounds.width(), bounds.height())
        val textLikeCount = components.count {
            it.heightPx >= TEXT_LIKE_MIN_HEIGHT_PX &&
                it.heightPx <= TEXT_LIKE_MAX_HEIGHT_FRACTION * bounds.height()
        }

        // SPEC rules 6, 7, 8 in order: edge junk, neighbour slivers, isolated dust.
        var kept = components
        var droppedPixels = 0
        if (kept.isNotEmpty()) {
            val (junkKept, junkDropped) = dropEdgeJunk(kept, bounds.width(), bounds.height())
            kept = junkKept
            droppedPixels += junkDropped
            val (sliverKept, sliverDropped) = dropSliver(kept, bounds.width(), width)
            kept = sliverKept
            droppedPixels += sliverDropped
            val (dustKept, dustDropped) = dropDust(kept, bounds.height())
            kept = dustKept
            droppedPixels += dustDropped
        }

        if (kept.isEmpty()) {
            // Nothing content-like remains: a blank page shows an empty window.
            return Analysis(PageRect(0f, 0f, 1f, 1f), paperOf(paper), CropConfidence.BLANK, 1f, textLikeCount)
        }
        val keptBox = unionBox(kept)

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
        val rejected = droppedPixels.toFloat() / unionInkPixels(kept).coerceAtLeast(1)
        return Analysis(box, paperOf(paper), CropConfidence.OK, rejected, textLikeCount)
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

        val heightPx: Int get() = bottom - top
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

    /**
     * SPEC rule 6: components touching a peeled edge that are long thin lines (aspect above
     * [EDGE_JUNK_ASPECT]) or large solid blobs are scanner junk, not content. Content away
     * from the edges is never touched.
     */
    private fun dropEdgeJunk(
        components: List<Component>,
        interiorWidth: Int,
        interiorHeight: Int,
    ): Pair<List<Component>, Int> {
        val textHeight = medianHeight(
            components.filter {
                it.heightPx >= TEXT_LIKE_MIN_HEIGHT_PX &&
                    it.heightPx <= TEXT_LIKE_MAX_HEIGHT_FRACTION * interiorHeight
            },
        )
        val blobArea = textHeight?.let { h -> EDGE_JUNK_BLOB_SIZE_OF_H * h * EDGE_JUNK_BLOB_SIZE_OF_H * h }
        var dropped = 0
        val kept = components.filter { c ->
            val touchesEdge =
                c.left == 0 || c.top == 0 || c.right == interiorWidth || c.bottom == interiorHeight
            if (!touchesEdge) return@filter true
            val w = (c.right - c.left).toFloat()
            val h = c.heightPx.toFloat()
            val aspect = max(w, h) / min(w, h).coerceAtLeast(1f)
            val thinLine = aspect > EDGE_JUNK_ASPECT
            val solidBlob = blobArea != null &&
                c.pixels >= blobArea &&
                c.pixels / (w * h).coerceAtLeast(1f) >= EDGE_JUNK_BLOB_FILL
            val junk = thinLine || solidBlob
            if (junk) dropped += c.pixels
            !junk
        }
        return kept to dropped
    }

    /**
     * SPEC rule 7: a narrow cluster along the left or right edge, separated from the main
     * content by a gap, with at least [SLIVER_CUT_RATIO] of its components cut by the edge,
     * is the neighbouring page peeking in. A cluster that is never cut by the edge stays:
     * margin content flush to the trim may be real.
     */
    private fun dropSliver(
        components: List<Component>,
        interiorWidth: Int,
        pageWidth: Int,
    ): Pair<List<Component>, Int> {
        var kept = components
        var dropped = 0
        for (side in 0..1) {
            val fromLeft = side == 0
            val maxWidth = (SLIVER_MAX_WIDTH_FRACTION * pageWidth).toInt()
            val nearEdge = kept.filter {
                if (fromLeft) it.left < maxWidth else it.right > interiorWidth - maxWidth
            }
            if (nearEdge.isEmpty()) continue
            val cut = nearEdge.count { if (fromLeft) it.left == 0 else it.right == interiorWidth }
            if (cut < nearEdge.size * SLIVER_CUT_RATIO) continue
            val extent = if (fromLeft) nearEdge.maxOf { it.right } else nearEdge.minOf { it.left }
            val clusterWidth = if (fromLeft) extent else interiorWidth - extent
            if (clusterWidth > maxWidth) continue
            val rest = kept.filterNot {
                if (fromLeft) it.left < maxWidth else it.right > interiorWidth - maxWidth
            }
            if (rest.isEmpty()) continue
            val gap = if (fromLeft) rest.minOf { it.left } - extent else extent - rest.maxOf { it.right }
            if (gap < SLIVER_MIN_GAP_FRACTION * pageWidth) continue
            kept = rest
            dropped += nearEdge.sumOf { it.pixels }
        }
        return kept to dropped
    }

    /**
     * SPEC rule 8: drop dust — area below (DUST_SIZE_OF_H·h)² AND no text-like component
     * within DUST_ISOLATION_OF_H·h. Never size alone: the isolation check is what keeps
     * Arabic dots, harakat, Bangla marks and punctuation that sit beside real glyphs.
     * Returns the kept components and how many ink pixels were thrown away.
     */
    private fun dropDust(components: List<Component>, interiorHeight: Int): Pair<List<Component>, Int> {
        val textLike = components.filter {
            it.heightPx >= TEXT_LIKE_MIN_HEIGHT_PX &&
                it.heightPx <= TEXT_LIKE_MAX_HEIGHT_FRACTION * interiorHeight
        }
        val h = medianHeight(textLike) ?: return components to 0
        val dustArea = (DUST_SIZE_OF_H * h).let { size -> size * size }
        var dropped = 0
        val kept = components.filter { c ->
            val isolated = textLike.all { t -> t === c || bboxDistance(c, t) > DUST_ISOLATION_OF_H * h }
            val isDust = c.pixels < dustArea && isolated
            if (isDust) dropped += c.pixels
            !isDust
        }
        return kept to dropped
    }

    /** Median component height of the text-like components; null when there are none. */
    private fun medianHeight(textLike: List<Component>): Float? {
        if (textLike.isEmpty()) return null
        val heights = textLike.map { it.heightPx }.sorted()
        val middle = heights.size / 2
        return if (heights.size % 2 == 1) {
            heights[middle].toFloat()
        } else {
            (heights[middle - 1] + heights[middle]) / 2f
        }
    }

    /** Euclidean distance between the closest points of two component boxes; 0 when they overlap. */
    private fun bboxDistance(a: Component, b: Component): Float {
        val dx = max(0, max(a.left - b.right, b.left - a.right))
        val dy = max(0, max(a.top - b.bottom, b.top - a.bottom))
        return sqrt((dx * dx + dy * dy).toFloat())
    }

    private fun unionInkPixels(components: List<Component>): Int = components.sumOf { it.pixels }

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
