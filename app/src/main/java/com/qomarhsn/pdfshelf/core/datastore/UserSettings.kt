package com.qomarhsn.pdfshelf.core.datastore

/** Theme following the system, forced light, or forced dark. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Library grid of covers, or a dense list. */
enum class LibraryViewMode { GRID, LIST }

/** How the reader opens a book; per-book overrides are stored on the book row. */
enum class ReadingMode { CONTINUOUS, PAGED }

/** Sort applied to library and books lists (PRD F4: title, date added, last read, asc/desc). */
enum class LibrarySort {
    ADDED_DESC, ADDED_ASC, TITLE_ASC, TITLE_DESC, RECENTLY_OPENED, RECENTLY_OPENED_ASC,
}

/**
 * Filter chips on the Books screen (PRD F4). Unread = never opened; in progress = opened at
 * least once. Tag and category filters pick one shelf/tag each; the choice is remembered.
 */
data class BooksFilters(
    val favorites: Boolean = false,
    val unread: Boolean = false,
    val inProgress: Boolean = false,
    val missing: Boolean = false,
    val tagId: String? = null,
    val categoryId: String? = null,
) {
    val hasActive: Boolean get() =
        favorites || unread || inProgress || missing || tagId != null || categoryId != null
}

/**
 * Everything persisted in Preferences DataStore (see .plan/ARCHITECTURE.md, Data).
 * Books filters are remembered per PRD F4.
 */
data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** AMOLED: true black surfaces on top of the dark theme. */
    val amoled: Boolean = false,
    /** Dynamic color from wallpaper on Android 12+; on by default (see .plan/UX.md). */
    val dynamicColor: Boolean = true,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.GRID,
    val defaultReadingMode: ReadingMode = ReadingMode.CONTINUOUS,
    val librarySort: LibrarySort = LibrarySort.ADDED_DESC,
    val booksFilters: BooksFilters = BooksFilters(),
    val keepScreenOn: Boolean = false,
    /** New books start with "Crop margins" on unless the user chose otherwise for that book. */
    val cropMarginsByDefault: Boolean = false,
)
