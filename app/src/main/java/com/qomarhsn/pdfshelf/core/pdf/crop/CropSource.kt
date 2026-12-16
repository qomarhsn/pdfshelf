package com.qomarhsn.pdfshelf.core.pdf.crop

/**
 * One page's grayscale pixels at analysis resolution (SPEC: long edge about
 * [ContentDetector.LONG_EDGE_TARGET]), row-major, 0 = black, 1 = white.
 */
class GrayPage(val data: FloatArray, val width: Int, val height: Int)

/**
 * Turns PDF pages into grayscale arrays for the analyzer. The production implementation
 * renders through a [com.qomarhsn.pdfshelf.core.pdf.PdfSession]; tests inject fakes.
 */
interface CropSource {

    /** Grayscale of [index] scaled to [longEdge] on the long edge, or null when it fails. */
    suspend fun gray(index: Int, longEdge: Int): GrayPage?
}