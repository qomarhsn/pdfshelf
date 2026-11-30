package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap

/** What could be learned from a PDF file before it is added to the library. */
sealed interface PdfInspection {
    /** Parseable document. [metaTitle] is the embedded metadata title, when present and non-blank. */
    data class Ok(val pageCount: Int, val metaTitle: String?) : PdfInspection

    /** Parseable but password protected; page count is unknown until the reader prompts. */
    data object PasswordProtected : PdfInspection

    /** Not a PDF, corrupt, or unreadable through SAF. */
    data object Unreadable : PdfInspection
}

/**
 * Read-only look at a picked file: metadata, page count, encryption state and a page-1 cover.
 * URIs are the strings stored on the book row, so the import pipeline is unit-testable on the
 * JVM; parsing happens inside the Android-only implementation.
 * Full reading (render/search/outline) arrives with the M4 engine; import only needs this slice.
 */
interface PdfInspector {
    suspend fun inspect(uri: String): PdfInspection

    /** Page 1 rendered at least [targetWidthPx] wide, null when the document cannot be drawn. */
    suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap?
}
