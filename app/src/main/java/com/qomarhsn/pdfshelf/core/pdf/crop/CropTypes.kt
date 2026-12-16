package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect

/** Detector confidence for one page (SPEC). LOW upgrades come from the planner too. */
enum class CropConfidence { OK, LOW, BLANK, PICTURE }

/**
 * Raw detector output for one page (SPEC "Detector"): the content box as fractions of the
 * FULL page, the paper gray it found, how sure it is, and how much ink it threw away
 * relative to what it kept (the planner's LOW signal). Fractions survive any render size,
 * which is why nothing here is stored in pixels.
 */
data class Detection(
    val box: PageRect,
    val paper: Int,
    val confidence: CropConfidence,
    val rejectedInk: Float,
)

/** One page's detector outcome as stored in state and the crop cache. */
data class CropResult(
    val page: Int,
    val box: PageRect,
    val paper: Int,
    val confidence: CropConfidence,
    val rejectedInk: Float,
)

/**
 * The window that replaces the page in the reader (SPEC "Book layout"). [region] is the
 * part of the page the item shows, as full-page fractions — highlights, positions and
 * search jumps map through it, and the content box sits inside it. [paper] is the page's
 * detected paper gray; the window fill uses it (night filter at draw time). PICTURE and
 * not-yet-analysed pages: region = the whole page, content = the full box. BLANK pages:
 * content = null (an empty paper window sized like its neighbours).
 */
data class CropWindow(
    val page: Int,
    val region: PageRect,
    val widthPt: Int,
    val heightPt: Int,
    val content: PageRect?,
    val paper: Int? = null,
) {
    /** Feeds straight into the existing [ReaderGeometry.displaySize]. */
    val pageSize: com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
        get() = com.qomarhsn.pdfshelf.core.pdf.PdfPageSize(widthPt, heightPt)
}
