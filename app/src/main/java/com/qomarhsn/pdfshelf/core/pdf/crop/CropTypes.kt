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
