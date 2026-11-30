package com.qomarhsn.pdfshelf.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {

    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private fun newRepository(dir: File = tmp.newFolder()): SettingsRepository {
        val store = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "test.preferences_pb") },
        )
        return SettingsRepository(store)
    }

    @Test
    fun `defaults are returned when nothing was stored`() = runTest {
        val repository = newRepository()

        assertEquals(UserSettings(), repository.settings.first())
    }

    @Test
    fun `setThemeMode is observed`() = runTest {
        val repository = newRepository()

        repository.setThemeMode(ThemeMode.DARK)

        assertEquals(ThemeMode.DARK, repository.settings.first().themeMode)
    }

    @Test
    fun `every setter round-trips`() = runTest {
        val repository = newRepository()

        repository.setThemeMode(ThemeMode.LIGHT)
        repository.setAmoled(true)
        repository.setDynamicColor(false)
        repository.setLibraryViewMode(LibraryViewMode.LIST)
        repository.setDefaultReadingMode(ReadingMode.PAGED)
        repository.setLibrarySort(LibrarySort.TITLE_ASC)
        repository.setKeepScreenOn(true)

        val settings = repository.settings.first()
        assertEquals(
            UserSettings(
                themeMode = ThemeMode.LIGHT,
                amoled = true,
                dynamicColor = false,
                libraryViewMode = LibraryViewMode.LIST,
                defaultReadingMode = ReadingMode.PAGED,
                librarySort = LibrarySort.TITLE_ASC,
                keepScreenOn = true,
            ),
            settings,
        )
    }

    @Test
    fun `unknown stored enum name falls back to the default`() = runTest {
        val dir = tmp.newFolder()
        val store = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "test.preferences_pb") },
        )
        store.edit { it[stringPreferencesKey("theme_mode")] = "not-a-mode" }
        val repository = SettingsRepository(store)

        assertEquals(ThemeMode.SYSTEM, repository.settings.first().themeMode)
    }
}
