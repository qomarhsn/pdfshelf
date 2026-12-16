package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap
import kotlinx.coroutines.flow.Flow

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

    /** Parseable, but opening it exhausted the heap (a decompression bomb, or a very low-memory moment). */
    data object TooLarge : OpenOutcome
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

/**
 * A text area of the page as the reader shows it: fractions (0..1) of the page's display
 * size with the page's own rotation applied, origin top-left. Normalized rects survive zoom,
 * rotation and a different render size, which is why highlights are stored this way.
 */
data class PageRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    /** Swapped edges put right-side-up; every rect the overlays draw goes through here. */
    fun normalized(): PageRect = PageRect(
        left = minOf(left, right).coerceIn(0f, 1f),
        top = minOf(top, bottom).coerceIn(0f, 1f),
        right = maxOf(left, right).coerceIn(0f, 1f),
        bottom = maxOf(top, bottom).coerceIn(0f, 1f),
    )

    fun union(other: PageRect): PageRect = PageRect(
        left = minOf(left, other.left),
        top = minOf(top, other.top),
        right = maxOf(right, other.right),
        bottom = maxOf(bottom, other.bottom),
    )
}

/** One search match (PRD F6): page, char range in the page text and the area to highlight. */
data class SearchHit(
    val page: Int,
    val start: Int,
    val length: Int,
    val rects: List<PageRect>,
)

interface PdfSession {
    val pageCount: Int

    /**
     * Pages the crop analysis must not evict from the open-page cache: the pages on screen.
     * REPLACES the pinned set (empty set releases all pins); callers pin exactly the visible
     * pages, re-pinning as the visible set changes.
     */
    suspend fun pinPages(indices: Set<Int>)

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

    /**
     * Every match of [query] in the document, page by page in document order, emitted as it is
     * found so a long search fills the hit count progressively (PRD F6). Cancelling the
     * collection stops the search.
     */
    fun search(query: String, matchCase: Boolean): Flow<SearchHit>

    /** The text PDFium extracts for page [index]; empty when the page has no text layer. */
    suspend fun text(index: Int): String

    /** Display rects (normalized, rotation applied) of the char range [start, start + length). */
    suspend fun rects(index: Int, start: Int, length: Int): List<PageRect>

    /**
     * Char index at a normalized display point (0..1 from the top-left of the shown page), or
     * -1 when no character is close enough. Selection starts and handle drags hit-test with it.
     */
    suspend fun charIndexAt(index: Int, x: Float, y: Float): Int

    suspend fun close()
}
