package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.runtime.Immutable
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.feature.library.RelinkNotice
import com.qomarhsn.pdfshelf.core.database.HighlightRects
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow

/** Lifecycle of an open attempt; the screen shows exactly one of these. */
enum class ReaderPhase { LOADING, PASSWORD, MISSING, CORRUPT, TOO_LARGE, READY }

/** How pages are sized (PRD F5): fill the width, or fit the whole page on screen. */
enum class PageFit { WIDTH, PAGE }

/** Bottom sheets the reader can show one at a time. */
enum class ReaderSheet { CONTENTS, BOOKMARKS, DISPLAY, JUMP }

/** Tabs of the contents sheet (UX screen 6): the outline, saved bookmarks, saved highlights. */
enum class ContentsTab { CONTENTS, BOOKMARKS, HIGHLIGHTS }

/**
 * A sibling book the toolbar's prev/next buttons switch to. Null in the state means the
 * button is disabled: no category, alone in it, or at either end of the list.
 */
data class SiblingBook(val bookId: String, val title: String)

/** "Add to library" outcome for a document opened from outside the library (PRD F2). */
enum class LibraryAdd { NONE, ADDING, ADDED, FAILED }

/** A scroll request the UI must honour once: initial restore, outline/bookmark/jump/scrubber. */
data class ReaderJump(val page: Int, val offset: Float)

/**
 * A text selection being made (PRD F7). [anchor] is where the long press landed and [focus]
 * follows the dragged handle; [rects] and [text] describe the span between them, in page
 * fractions of the shown page.
 */
@Immutable
data class TextSelection(
    val page: Int,
    val anchor: Int,
    val focus: Int,
    val rects: List<PageRect>,
    val text: String,
) {
    val range: IntRange get() = SelectionMath.span(anchor, focus, Int.MAX_VALUE)
}

/** In-PDF search state (PRD F6): the field, the query it ran, hits and which one is active. */
@Immutable
data class SearchState(
    val open: Boolean = false,
    val query: String = "",
    val matchCase: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    val current: Int = -1,
    val running: Boolean = false,
    /** The document has more matches than the reader keeps (M8); the bar says "first N". */
    val truncated: Boolean = false,
) {
    val count: Int get() = hits.size
    val currentHit: SearchHit? get() = hits.getOrNull(current)
}

data class ReaderUiState(
    val phase: ReaderPhase = ReaderPhase.LOADING,
    val title: String = "",
    /** Cover of the library book, shown as the loading placeholder (shared-element target). */
    val coverPath: String? = null,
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
    val highlights: List<HighlightEntity> = emptyList(),
    val chromeVisible: Boolean = true,
    val sheet: ReaderSheet? = null,
    val contentsTab: ContentsTab = ContentsTab.CONTENTS,
    /** Bookmark whose label dialog is open. */
    val editingBookmarkId: String? = null,
    /** Highlight whose color/note dialog is open. */
    val editingHighlightId: String? = null,
    val selection: TextSelection? = null,
    val search: SearchState = SearchState(),
    val wrongPassword: Boolean = false,
    /** Outcome of the last relink attempt, shown once as a snackbar (PRD F3). */
    val relinkNotice: RelinkNotice? = null,
    /** The book before this one in the category's list order; null disables the button. */
    val prevBook: SiblingBook? = null,
    /** The book after this one in the category's list order; null disables the button. */
    val nextBook: SiblingBook? = null,
    /** "Crop margins" is on for this book (M4); drives the Display-sheet switch. */
    val cropEnabled: Boolean = false,
    /** One window per page (planner output); empty = crop off. */
    val cropWindows: List<CropWindow> = emptyList(),
    /** First-open hint on a scanned book; answered or dismissed once per book. */
    val cropSuggestionVisible: Boolean = false,
) {
    val currentPage: Int get() = position.page

    val currentBookmarked: Boolean get() = bookmarks.any { it.page.toInt() == currentPage }

    val hasOutline: Boolean get() = outline.isNotEmpty()

    /** Highlights can only be saved for a library book, and only while a selection exists. */
    val canHighlight: Boolean get() = inLibrary && selection != null

    fun highlightsOn(page: Int): List<HighlightEntity> = highlights.filter { it.page == page.toLong() }

    /** Highlights of this book as overlay marks; the rect JSON is decoded here, once per state. */
    fun highlightMarks(): List<HighlightMark> = highlights.map { row ->
        HighlightMark(
            id = row.id,
            page = row.page.toInt(),
            colorIndex = row.colorIndex,
            rects = HighlightRects.decode(row.rectsJson),
            hasNote = !row.note.isNullOrBlank(),
        )
    }

    /** Search hits as overlay marks, with the match the reader is on emphasised. */
    fun searchMarks(): List<SearchMark> = search.hits.mapIndexed { index, hit ->
        SearchMark(page = hit.page, rects = hit.rects, active = index == search.current)
    }
}