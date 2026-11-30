package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap

/** Page size in PDF points with the page's /Rotate applied: the shape the reader shows. */
data class PdfPageSize(val widthPt: Int, val heightPt: Int) {
    val aspectRatio: Float get() = if (heightPt > 0) widthPt.toFloat() / heightPt else 1f
}

/** One outline row. [level] is the nesting depth (0 = chapter), children stay nested. */
data class PdfOutlineEntry(
    val title: String,
    val pageIndex: Int,
    val level: Int,
    val children: List<PdfOutlineEntry> = emptyList(),
)

/** What an open attempt produced. Password and corrupt states let the UI react without exceptions. */
sealed interface OpenOutcome {
    data class Opened(val session: PdfSession) : OpenOutcome

    /** Encrypted and the password was absent or wrong; a retry with another password is allowed. */
    data object PasswordRequired : OpenOutcome

    /** The URI no longer resolves (file gone or grant revoked). */
    data object Missing : OpenOutcome

    /** The file is not a parseable PDF. */
    data object Corrupt : OpenOutcome
}

/**
 * Opens documents for reading (ARCHITECTURE, PdfEngine). One session per open document; every
 * session must be closed so the native document is released.
 */
interface PdfEngine {
    suspend fun open(uri: String, password: String? = null): OpenOutcome
}

/** A rectangle of the scaled page in pixels, used to render one tile of a zoomed page. */
data class PixelRegion(val left: Int, val top: Int, val width: Int, val height: Int)

interface PdfSession {
    val pageCount: Int

    /** Sizes of all pages; cheap even for hundreds of pages. */
    suspend fun pageSizes(): List<PdfPageSize>

    /**
     * Renders page [index] scaled to [widthPx] x [heightPx] into a fresh opaque ARGB_8888
     * bitmap. With [region] the bitmap is only that part of the scaled page (a tile); the
     * renderer draws the whole scaled page offset by the tile origin and clips to the bitmap,
     * so no full-size intermediate is ever allocated.
     */
    suspend fun render(index: Int, widthPx: Int, heightPx: Int, region: PixelRegion? = null): Bitmap

    suspend fun outline(): List<PdfOutlineEntry>

    suspend fun close()
}
