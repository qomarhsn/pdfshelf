package com.qomarhsn.pdfshelf.core.datastore

/** Theme following the system, forced light, or forced dark. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Library grid of covers, or a dense list. */
enum class LibraryViewMode { GRID, LIST }

/** How the reader opens a book; per-book overrides are stored on the book row. */
enum class ReadingMode { CONTINUOUS, PAGED }

/** Sort applied to library and books lists; the Books screen (M3) may add more. */
enum class LibrarySort { ADDED_DESC, TITLE_ASC, TITLE_DESC, RECENTLY_OPENED }

/**
 * Everything persisted in Preferences DataStore (see .plan/ARCHITECTURE.md, Data).
 * `filters` is deferred to the Books screen milestone (M3) — the filter set is defined there.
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
    val keepScreenOn: Boolean = false,
)
