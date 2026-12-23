package com.qomarhsn.pdfshelf.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Reads and writes [UserSettings] in Preferences DataStore. One instance per process,
 * created by AppContainer; tests construct their own DataStore over a temp file.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(
        PreferenceDataStoreFactory.create(
            produceFile = { File(context.filesDir, "settings.preferences_pb") },
        ),
    )

    val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs.enum(EnumKey.THEME_MODE, ThemeMode.SYSTEM),
            amoled = prefs[Keys.amoled] ?: false,
            dynamicColor = prefs[Keys.dynamicColor] ?: true,
            libraryViewMode = prefs.enum(EnumKey.LIBRARY_VIEW_MODE, LibraryViewMode.GRID),
            defaultReadingMode = prefs.enum(EnumKey.DEFAULT_READING_MODE, ReadingMode.CONTINUOUS),
            librarySort = prefs.enum(EnumKey.LIBRARY_SORT, LibrarySort.ADDED_DESC),
            booksFilters = decodeBooksFilters(
                chips = prefs[Keys.booksFilterChips],
                tagId = prefs[Keys.booksFilterTag],
                categoryId = prefs[Keys.booksFilterCategory],
            ),
            keepScreenOn = prefs[Keys.keepScreenOn] ?: false,
            cropMarginsByDefault = prefs[Keys.cropMarginsByDefault] ?: false,
        )
    }

    suspend fun setThemeMode(value: ThemeMode) = setEnum(EnumKey.THEME_MODE, value)
    suspend fun setAmoled(value: Boolean) = set(Keys.amoled, value)
    suspend fun setDynamicColor(value: Boolean) = set(Keys.dynamicColor, value)
    suspend fun setLibraryViewMode(value: LibraryViewMode) = setEnum(EnumKey.LIBRARY_VIEW_MODE, value)
    suspend fun setDefaultReadingMode(value: ReadingMode) = setEnum(EnumKey.DEFAULT_READING_MODE, value)
    suspend fun setLibrarySort(value: LibrarySort) = setEnum(EnumKey.LIBRARY_SORT, value)
    suspend fun setBooksFilters(value: BooksFilters) {
        dataStore.edit { prefs ->
            prefs[Keys.booksFilterChips] = encodeBooksFilterChips(value)
            if (value.tagId != null) {
                prefs[Keys.booksFilterTag] = value.tagId
            } else {
                prefs.remove(Keys.booksFilterTag)
            }
            if (value.categoryId != null) {
                prefs[Keys.booksFilterCategory] = value.categoryId
            } else {
                prefs.remove(Keys.booksFilterCategory)
            }
        }
    }
    suspend fun setKeepScreenOn(value: Boolean) = set(Keys.keepScreenOn, value)
    suspend fun setCropMarginsByDefault(value: Boolean) = set(Keys.cropMarginsByDefault, value)

    /**
     * Per-book crop choices and whether the scanner hint was already shown. Separate from
     * [UserSettings]: device-local reading state like the books filters, never part of backup.
     */
    val cropPreferences: Flow<CropBookPreferences> = dataStore.data.map { prefs ->
        CropBookPreferences(
            enabled = prefs[Keys.cropBooks] ?: emptySet(),
            disabled = prefs[Keys.cropBooksDisabled] ?: emptySet(),
            promptCounts = decodeCropPromptCounts(
                prefs[Keys.cropBookPrompts],
                prefs[Keys.cropBooksPrompted],
            ),
        )
    }

    /** Books with "Crop margins" explicitly switched on. */
    val cropBooks: Flow<Set<String>> = dataStore.data.map { prefs -> prefs[Keys.cropBooks] ?: emptySet() }

    /** Records an explicit per-book choice; enabling and disabling stay mutually exclusive. */
    suspend fun setCropEnabled(bookId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val enabledNow = prefs[Keys.cropBooks] ?: emptySet()
            val disabledNow = prefs[Keys.cropBooksDisabled] ?: emptySet()
            if (enabled) {
                prefs[Keys.cropBooks] = enabledNow + bookId
                prefs[Keys.cropBooksDisabled] = disabledNow - bookId
            } else {
                prefs[Keys.cropBooks] = enabledNow - bookId
                prefs[Keys.cropBooksDisabled] = disabledNow + bookId
            }
        }
    }

    /** Counts one more first-open crop hint shown for [bookId], capped at the open limit. */
    suspend fun recordCropPrompt(bookId: String) {
        dataStore.edit { prefs ->
            val counts = decodeCropPromptCounts(
                prefs[Keys.cropBookPrompts],
                prefs[Keys.cropBooksPrompted],
            ).toMutableMap()
            counts[bookId] = ((counts[bookId] ?: 0) + 1).coerceAtMost(CropBookPreferences.MAX_PROMPT_OPENS)
            prefs[Keys.cropBookPrompts] = encodeCropPromptCounts(counts)
            prefs.remove(Keys.cropBooksPrompted)
        }
    }

    /** Drops every crop preference of a removed book. */
    suspend fun clearCropBook(bookId: String) {
        dataStore.edit { prefs ->
            prefs[Keys.cropBooks] = (prefs[Keys.cropBooks] ?: emptySet()) - bookId
            prefs[Keys.cropBooksDisabled] = (prefs[Keys.cropBooksDisabled] ?: emptySet()) - bookId
            val counts = decodeCropPromptCounts(
                prefs[Keys.cropBookPrompts],
                prefs[Keys.cropBooksPrompted],
            ).toMutableMap()
            counts.remove(bookId)
            prefs[Keys.cropBookPrompts] = encodeCropPromptCounts(counts)
            prefs.remove(Keys.cropBooksPrompted)
        }
    }

    /**
     * Writes a whole settings snapshot (backup restore, PRD F10). Book filters stay as they are:
     * they are UI state of this device and are not part of a backup.
     */
    suspend fun save(value: UserSettings) {
        dataStore.edit { prefs ->
            prefs[EnumKey.THEME_MODE] = value.themeMode.name
            prefs[EnumKey.LIBRARY_VIEW_MODE] = value.libraryViewMode.name
            prefs[EnumKey.DEFAULT_READING_MODE] = value.defaultReadingMode.name
            prefs[EnumKey.LIBRARY_SORT] = value.librarySort.name
            prefs[Keys.amoled] = value.amoled
            prefs[Keys.dynamicColor] = value.dynamicColor
            prefs[Keys.keepScreenOn] = value.keepScreenOn
            prefs[Keys.cropMarginsByDefault] = value.cropMarginsByDefault
        }
    }

    private suspend fun setEnum(key: Preferences.Key<String>, value: Enum<*>) {
        dataStore.edit { it[key] = value.name }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(
        key: Preferences.Key<String>,
        default: E,
    ): E = this[key]?.toEnumOrNull() ?: default

    private inline fun <reified E : Enum<E>> String.toEnumOrNull(): E? =
        enumValues<E>().firstOrNull { it.name == this }

    private object Keys {
        val amoled = booleanPreferencesKey("amoled")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val cropMarginsByDefault = booleanPreferencesKey("crop_margins_by_default")
        val booksFilterChips = stringPreferencesKey("books_filter_chips")
        val booksFilterTag = stringPreferencesKey("books_filter_tag")
        val booksFilterCategory = stringPreferencesKey("books_filter_category")
        val cropBooks = stringSetPreferencesKey("crop_books")
        val cropBooksDisabled = stringSetPreferencesKey("crop_books_disabled")
        val cropBooksPrompted = stringSetPreferencesKey("crop_books_prompted")
        val cropBookPrompts = stringSetPreferencesKey("crop_book_prompts")
    }

    private object EnumKey {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
        val DEFAULT_READING_MODE = stringPreferencesKey("default_reading_mode")
        val LIBRARY_SORT = stringPreferencesKey("library_sort")
    }

    private fun encodeBooksFilterChips(value: BooksFilters): String = buildList {
        if (value.favorites) add(CHIP_FAVORITES)
        if (value.unread) add(CHIP_UNREAD)
        if (value.inProgress) add(CHIP_IN_PROGRESS)
        if (value.missing) add(CHIP_MISSING)
    }.joinToString(",")

    /** Unknown tokens are ignored so older or newer builds degrade to plain chips. */
    private fun decodeBooksFilters(chips: String?, tagId: String?, categoryId: String?): BooksFilters {
        val active = chips?.splitToSequence(',')?.map { it.trim() }?.toSet() ?: emptySet()
        return BooksFilters(
            favorites = CHIP_FAVORITES in active,
            unread = CHIP_UNREAD in active,
            inProgress = CHIP_IN_PROGRESS in active,
            missing = CHIP_MISSING in active,
            tagId = tagId,
            categoryId = categoryId,
        )
    }
}

/** Explicit per-book crop choices plus how many first-open hints were shown per book. */
data class CropBookPreferences(
    val enabled: Set<String> = emptySet(),
    val disabled: Set<String> = emptySet(),
    val promptCounts: Map<String, Int> = emptyMap(),
) {
    /** Books whose first-open hint was shown at least once. */
    val prompted: Set<String> get() = promptCounts.keys

    /** The user's explicit choice for [bookId], or null when the global default applies. */
    fun choice(bookId: String): Boolean? = when (bookId) {
        in enabled -> true
        in disabled -> false
        else -> null
    }

    /** Opens on which the first-open hint was shown for [bookId]. */
    fun promptCount(bookId: String): Int = promptCounts[bookId] ?: 0

    companion object {
        /** The hint is shown on at most this many opens; auto-hide is not a user choice. */
        const val MAX_PROMPT_OPENS = 3
    }
}

private fun decodeCropPromptCounts(encoded: Set<String>?, legacy: Set<String>?): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    // Old builds stored a plain set of prompted ids; each counts as one shown open.
    legacy?.forEach { result[it] = maxOf(result[it] ?: 0, 1) }
    encoded?.forEach { token ->
        val separator = token.lastIndexOf('=')
        if (separator <= 0) return@forEach
        val id = token.substring(0, separator)
        val count = token.substring(separator + 1).toIntOrNull() ?: return@forEach
        if (id.isNotEmpty() && count > 0) {
            result[id] = maxOf(result[id] ?: 0, count.coerceAtMost(CropBookPreferences.MAX_PROMPT_OPENS))
        }
    }
    return result
}

private fun encodeCropPromptCounts(counts: Map<String, Int>): Set<String> =
    counts.mapTo(mutableSetOf()) { (id, count) -> "$id=$count" }

private const val CHIP_FAVORITES = "favorites"
private const val CHIP_UNREAD = "unread"
private const val CHIP_IN_PROGRESS = "in_progress"
private const val CHIP_MISSING = "missing"
