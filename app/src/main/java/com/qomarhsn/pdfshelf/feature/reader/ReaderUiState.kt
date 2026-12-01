package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize

/** Lifecycle of an open attempt; the screen shows exactly one of these. */
enum class ReaderPhase { LOADING, PASSWORD, MISSING, CORRUPT, READY }

/** How pages are sized (PRD F5): fill the width, or fit the whole page on screen. */
enum class PageFit { WIDTH, PAGE }

/** Bottom sheets the reader can show one at a time. */
enum class ReaderSheet { CONTENTS, BOOKMARKS, DISPLAY, JUMP }

/** "Add to library" outcome for a document opened from outside the library (PRD F2). */
enum class LibraryAdd { NONE, ADDING, ADDED, FAILED }

/** A scroll request the UI must honour once: initial restore, outline/bookmark/jump/scrubber. */
data class ReaderJump(val page: Int, val offset: Float)

data class ReaderUiState(
    val phase: ReaderPhase = ReaderPhase.LOADING,
    val title: String = "",
    /** False for a document opened by URI until it is added (or found) in the library. */
    val inLibrary: Boolean = true,
    val libraryAdd: LibraryAdd = LibraryAdd.NONE,
    val pageCount: Int = 0,
    val pageSizes: List<PdfPageSize> = emptyList(),
    val position: ReaderPosition = ReaderPosition(0, 0f),
    val mode: ReadingMode = ReadingMode.CONTINUOUS,
    val fit: PageFit = PageFit.WIDTH,
    /** Continuous-mode zoom (1..5); paged mode keeps a zoom per page. */
    val zoom: Float = 1f,
    val pageZoom: Map<Int, Float> = emptyMap(),
    val night: Boolean = false,
    /** Night mode with true blacks (the AMOLED setting starts it; the panel can change it). */
    val trueBlack: Boolean = false,
    val keepScreenOn: Boolean = false,
    val outline: List<PdfOutlineEntry> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val chromeVisible: Boolean = true,
    val sheet: ReaderSheet? = null,
    /** Bookmark whose label dialog is open. */
    val editingBookmarkId: String? = null,
    val wrongPassword: Boolean = false,
) {
    val currentPage: Int get() = position.page

    val currentBookmarked: Boolean get() = bookmarks.any { it.page.toInt() == currentPage }

    val hasOutline: Boolean get() = outline.isNotEmpty()
}
