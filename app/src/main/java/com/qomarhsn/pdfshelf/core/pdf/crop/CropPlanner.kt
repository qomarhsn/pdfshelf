package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Turns per-page detector results into the book's crop geometry (SPEC "Book layout" +
 * "Fallback ladder"). Pure math, JVM-tested; the analyzer and view model feed it results and
 * the readers consume its windows.
 *
 * W, the book's frozen content width, is the 90th percentile width of evenly spread sample
 * pages, skipping covers and BLANK/PICTURE pages. Each page's window is at least W wide, so
 * text size is constant across consecutive pages and a wide page shrinks instead of being
 * cut. Horizontal placement follows the median of same-parity neighbours (odd/even margins
 * line up), clamped so the window stays on the page. In doubt, keep: the ladder only ever
 * EXPANDS a box.
 */
object CropPlanner {

    /** Pages sampled through the book for W (SPEC: 15 to 20). */
    const val SAMPLE_COUNT = 18

    /** Pages 0..1 are covers and never sampled for W. */
    const val COVER_PAGES = 2

    /** W is this percentile of the sampled content widths (SPEC). */
    const val WIDTH_PERCENTILE = 0.90f

    /** Fewer qualifying samples than this means no trustworthy W. */
    const val MIN_SAMPLES_FOR_WIDTH = 3

    /** A page whose rejected ink exceeds this ratio of its kept ink is LOW (SPEC ladder). */
    const val LOW_REJECTED_RATIO = 0.35f

    /** A box whose left edge strays this far (page-width fraction) from same-parity median is LOW. */
    const val LOW_NEIGHBOUR_DRIFT = 0.12f

    /**
     * Content shorter than this ratio of the same-parity median height is a speck page
     * (a catch-digit, a bismillah on a flyleaf): it gets its neighbours' height instead of
     * an absurdly flat window (user-approved addition, M3).
     */
    const val SPECK_HEIGHT_RATIO = 0.25f

    /**
     * How many same-parity leaves each side of a page count as its neighbours. A book's
     * margins drift (chapters, scan batches), so the neighbours are the pages around it, not
     * the whole book — which would also make planning quadratic: the view model re-plans on
     * every analysed page, on the main thread.
     */
    const val NEIGHBOUR_REACH = 8

    private val wholePage = PageRect(0f, 0f, 1f, 1f)

    /**
     * W in PDF points: the [WIDTH_PERCENTILE] of content widths over evenly spread OK/LOW
     * pages, covers and BLANK/PICTURE pages skipped (SPEC). Null when fewer than
     * [MIN_SAMPLES_FOR_WIDTH] pages qualify — the caller then falls back to per-page widths.
     */
    fun bookWidth(results: List<CropResult>, pageSizes: List<PdfPageSize>): Float? {
        val count = pageSizes.size
        if (count <= COVER_PAGES) return null
        // Results arrive in analysis order (current page first), never in page order, and
        // only part of the book has one while it is being analysed: look pages up by number.
        val byPage = results.associateBy { it.page }
        val span = count - COVER_PAGES
        val widths = ArrayList<Float>()
        val sampledPages = HashSet<Int>()
        for (i in 0 until SAMPLE_COUNT) {
            val index = COVER_PAGES + i * span / SAMPLE_COUNT
            val result = byPage[index] ?: continue
            if (!isText(result)) continue
            widths += result.box.width * pageSizes[index].widthPt
            sampledPages += index
        }
        if (sampledPages.size < MIN_SAMPLES_FOR_WIDTH) return null
        val sorted = widths.toFloatArray().also { it.sort() }
        val rank = ceil(WIDTH_PERCENTILE * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    /**
     * Builds a window for every page from the results so far (SPEC "Fallback ladder" +
     * "Book layout"). Pages without a result get the whole page — the reader resolves them
     * again the moment analysis lands.
     */
    fun windows(results: List<CropResult>, pageSizes: List<PdfPageSize>): List<CropWindow> {
        // Every page gets a window even while only part of the book is analysed (the rest
        // keep the whole page until their result lands); no results at all means crop has
        // nothing to show yet.
        val count = pageSizes.size
        if (results.isEmpty() || count == 0) return emptyList()
        val w = bookWidth(results, pageSizes)
        val byPage = results.associateBy { it.page }
        return (0 until count).map { page ->
            val size = pageSizes[page]
            val result = byPage[page]
            if (result == null || result.confidence == CropConfidence.PICTURE) {
                // The whole page needs no neighbours (and most pages have no result yet).
                return@map wholePageWindow(page, size)
            }
            val neighbours = sameParity(byPage, count, page)
                .map { (other, neighbour) -> Neighbour(other, neighbour, pageSizes[other]) }
            if (result.confidence == CropConfidence.BLANK) {
                blankWindow(page, size, neighbours, w)
            } else {
                textWindow(page, result, size, neighbours, w)
            }
        }
    }

    /** A same-parity neighbour and its page size (box fractions alone hide the page's own size). */
    private data class Neighbour(val page: Int, val result: CropResult, val size: PdfPageSize)

    // ---- Windows ---------------------------------------------------------------------

    private fun wholePageWindow(page: Int, size: PdfPageSize) = CropWindow(
        page = page,
        region = wholePage,
        widthPt = size.widthPt,
        heightPt = size.heightPt,
        content = wholePage,
    )

    /**
     * SPEC ladder: "BLANK: empty window, median neighbour height". The window borrows the
     * same-parity median width (W when known) and height, so a blank leaf looks like the
     * pages around it instead of collapsing.
     */
    private fun blankWindow(
        page: Int,
        size: PdfPageSize,
        neighbours: List<Neighbour>,
        w: Float?,
    ): CropWindow {
        val height = median(neighbours.map { it.result.box.height * it.size.heightPt })
            ?: size.heightPt.toFloat()
        val width = w
            ?: median(neighbours.map { it.result.box.width * it.size.widthPt })
            ?: size.widthPt.toFloat()
        return CropWindow(
            page = page,
            region = PageRect(0f, 0f, 1f, (height / size.heightPt).coerceAtMost(1f)).normalized(),
            widthPt = minOf(width.toInt(), size.widthPt).coerceAtLeast(1),
            heightPt = height.toInt().coerceAtLeast(1),
            content = null,
        )
    }

    private fun textWindow(
        page: Int,
        result: CropResult,
        size: PdfPageSize,
        neighbours: List<Neighbour>,
        w: Float?,
    ): CropWindow {
        val medianBox = medianBox(neighbours)

        // SPEC ladder: LOW when the detector said so, when rejected ink dwarfs kept ink, or
        // when the box strays from same-parity neighbours. The union only ever expands.
        val drifted = medianBox != null && abs(result.box.left - medianBox.left) > LOW_NEIGHBOUR_DRIFT
        val low = result.confidence == CropConfidence.LOW ||
            result.rejectedInk > LOW_REJECTED_RATIO ||
            drifted
        val box = if (low && medianBox != null) result.box.union(medianBox) else result.box

        val contentWidthPt = box.width * size.widthPt
        val contentHeightPt = box.height * size.heightPt

        // Window width: at least W, at most the page itself (a narrow page cannot show more).
        val windowWidthPt = minOf(maxOf(w ?: 0f, contentWidthPt), size.widthPt.toFloat())

        // Vertical: the content's own height — unless this is a speck page (a lone catch-
        // digit), which gets its neighbours' height with the content centered in it.
        val medianHeightPt = median(neighbours.map { it.result.box.height * it.size.heightPt })
        val speck = medianHeightPt != null && contentHeightPt < SPECK_HEIGHT_RATIO * medianHeightPt
        val windowHeightPt = when {
            speck && medianHeightPt != null -> minOf(medianHeightPt, size.heightPt.toFloat())
            else -> contentHeightPt
        }

        // Horizontal placement: follow the same-parity median so odd/even margins line up,
        // but never at the price of content: the window must stay on the page AND contain
        // the whole content box (cutting content is worse than white space). Without
        // neighbours the content is centered in its window.
        val contentLeftPt = box.left * size.widthPt
        val medianLeftPt = median(neighbours.map { it.result.box.left * it.size.widthPt })
            ?: (contentLeftPt - (windowWidthPt - contentWidthPt) / 2f)
        val minLeftPt = maxOf(0f, box.right * size.widthPt - windowWidthPt)
        val maxLeftPt = maxOf(minLeftPt, minOf(contentLeftPt, size.widthPt - windowWidthPt))
        val leftPt = medianLeftPt.coerceIn(minLeftPt, maxLeftPt)

        val maxTopPt = maxOf(0f, size.heightPt - windowHeightPt)
        val topPt = if (speck) {
            // Center the tiny content vertically in its borrowed window.
            box.top * size.heightPt - (windowHeightPt - contentHeightPt) / 2f
        } else {
            box.top * size.heightPt
        }.coerceIn(0f, maxTopPt)

        val region = PageRect(
            left = leftPt / size.widthPt,
            top = topPt / size.heightPt,
            right = (leftPt + windowWidthPt) / size.widthPt,
            bottom = (topPt + windowHeightPt) / size.heightPt,
        ).normalized()
        return CropWindow(
            page = page,
            region = region,
            widthPt = windowWidthPt.toInt().coerceAtLeast(1),
            heightPt = windowHeightPt.toInt().coerceAtLeast(1),
            content = box,
            paper = result.paper,
        )
    }

    // ---- Helpers ---------------------------------------------------------------------

    private fun isText(result: CropResult): Boolean =
        result.confidence == CropConfidence.OK || result.confidence == CropConfidence.LOW

    /** Nearby pages of the same parity with OK/LOW results (SPEC: same-parity neighbours). */
    private fun sameParity(
        byPage: Map<Int, CropResult>,
        count: Int,
        page: Int,
    ): List<Pair<Int, CropResult>> = buildList {
        val from = maxOf(page % 2, page - 2 * NEIGHBOUR_REACH)
        val to = minOf(count - 1, page + 2 * NEIGHBOUR_REACH)
        // `from` keeps the page's parity: page - 2k and page % 2 both do.
        for (other in from..to step 2) {
            if (other == page) continue
            byPage[other]?.takeIf { isText(it) }?.let { this += other to it }
        }
    }

    /** Componentwise median of the neighbour boxes, or null with no neighbours. */
    private fun medianBox(neighbours: List<Neighbour>): PageRect? {
        if (neighbours.isEmpty()) return null
        fun med(pick: (CropResult) -> Float): Float {
            val values = neighbours.map { pick(it.result) }.sorted()
            return values[values.size / 2]
        }
        return PageRect(
            left = med { it.box.left },
            top = med { it.box.top },
            right = med { it.box.right },
            bottom = med { it.box.bottom },
        )
    }

    private fun median(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }
}
