package com.qomarhsn.pdfshelf.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
            keepScreenOn = prefs[Keys.keepScreenOn] ?: false,
        )
    }

    suspend fun setThemeMode(value: ThemeMode) = setEnum(EnumKey.THEME_MODE, value)
    suspend fun setAmoled(value: Boolean) = set(Keys.amoled, value)
    suspend fun setDynamicColor(value: Boolean) = set(Keys.dynamicColor, value)
    suspend fun setLibraryViewMode(value: LibraryViewMode) = setEnum(EnumKey.LIBRARY_VIEW_MODE, value)
    suspend fun setDefaultReadingMode(value: ReadingMode) = setEnum(EnumKey.DEFAULT_READING_MODE, value)
    suspend fun setLibrarySort(value: LibrarySort) = setEnum(EnumKey.LIBRARY_SORT, value)
    suspend fun setKeepScreenOn(value: Boolean) = set(Keys.keepScreenOn, value)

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
    }

    private object EnumKey {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LIBRARY_VIEW_MODE = stringPreferencesKey("library_view_mode")
        val DEFAULT_READING_MODE = stringPreferencesKey("default_reading_mode")
        val LIBRARY_SORT = stringPreferencesKey("library_sort")
    }
}
