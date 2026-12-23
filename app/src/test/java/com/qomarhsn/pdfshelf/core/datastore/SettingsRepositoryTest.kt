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
        repository.setCropMarginsByDefault(true)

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
                cropMarginsByDefault = true,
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

    @Test
    fun `books filters round-trip with tag and category`() = runTest {
        val repository = newRepository()

        repository.setBooksFilters(
            BooksFilters(favorites = true, missing = true, tagId = "tag-1", categoryId = "cat-1"),
        )

        assertEquals(
            BooksFilters(favorites = true, missing = true, tagId = "tag-1", categoryId = "cat-1"),
            repository.settings.first().booksFilters,
        )
    }

    @Test
    fun `clearing books filters removes the stored tag and category`() = runTest {
        val repository = newRepository()
        repository.setBooksFilters(BooksFilters(unread = true, tagId = "tag-1"))

        repository.setBooksFilters(BooksFilters())

        assertEquals(BooksFilters(), repository.settings.first().booksFilters)
    }

    @Test
    fun `corrupt filter chips degrade to no chips`() = runTest {
        val dir = tmp.newFolder()
        val store = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "test.preferences_pb") },
        )
        store.edit {
            it[stringPreferencesKey("books_filter_chips")] = "favorites,bogus,in_progress"
            it[stringPreferencesKey("books_filter_tag")] = "tag-9"
        }
        val repository = SettingsRepository(store)

        assertEquals(
            BooksFilters(favorites = true, inProgress = true, tagId = "tag-9"),
            repository.settings.first().booksFilters,
        )
    }

    @Test
    fun `save writes every field it backs up`() = runTest {
        val repository = newRepository()
        val value = UserSettings(
            themeMode = ThemeMode.DARK,
            amoled = true,
            dynamicColor = false,
            libraryViewMode = LibraryViewMode.LIST,
            defaultReadingMode = ReadingMode.PAGED,
            librarySort = LibrarySort.TITLE_DESC,
            keepScreenOn = true,
            cropMarginsByDefault = true,
        )

        repository.save(value)

        assertEquals(value, repository.settings.first())
    }

    @Test
    fun `crop books default to an empty set`() = runTest {
        val repository = newRepository()

        assertEquals(emptySet<String>(), repository.cropBooks.first())
    }

    @Test
    fun `setCropEnabled adds and removes book ids`() = runTest {
        val repository = newRepository()

        repository.setCropEnabled("book-a", true)
        repository.setCropEnabled("book-b", true)
        assertEquals(setOf("book-a", "book-b"), repository.cropBooks.first())

        repository.setCropEnabled("book-a", false)
        assertEquals(setOf("book-b"), repository.cropBooks.first())

        // Disabling an id that is not in the set stays quiet.
        repository.setCropEnabled("book-a", false)
        assertEquals(setOf("book-b"), repository.cropBooks.first())
    }

    @Test
    fun `crop choice is explicit per book with prompted state`() = runTest {
        val repository = newRepository()

        repository.setCropEnabled("on-book", true)
        repository.setCropEnabled("off-book", false)
        repository.recordCropPrompt("seen-book")

        val prefs = repository.cropPreferences.first()
        assertEquals(setOf("on-book"), prefs.enabled)
        assertEquals(setOf("off-book"), prefs.disabled)
        assertEquals(setOf("seen-book"), prefs.prompted)
        assertEquals(1, prefs.promptCount("seen-book"))
        assertEquals(true, prefs.choice("on-book"))
        assertEquals(false, prefs.choice("off-book"))
        assertEquals(null, prefs.choice("new-book"))

        repository.setCropEnabled("off-book", true)
        repository.setCropEnabled("on-book", false)
        val flipped = repository.cropPreferences.first()
        assertEquals(setOf("off-book"), flipped.enabled)
        assertEquals(setOf("on-book"), flipped.disabled)
        assertEquals(setOf("seen-book"), flipped.prompted)

        repository.clearCropBook("off-book")
        repository.clearCropBook("seen-book")
        val cleared = repository.cropPreferences.first()
        assertEquals(emptySet<String>(), cleared.enabled)
        assertEquals(setOf("on-book"), cleared.disabled)
        assertEquals(emptySet<String>(), cleared.prompted)
    }

    @Test
    fun `crop prompt count increments per open and stops at three`() = runTest {
        val repository = newRepository()

        repository.recordCropPrompt("b1")
        repository.recordCropPrompt("b1")
        assertEquals(2, repository.cropPreferences.first().promptCount("b1"))

        repository.recordCropPrompt("b1")
        repository.recordCropPrompt("b1")
        repository.recordCropPrompt("b1")
        val prefs = repository.cropPreferences.first()
        assertEquals("never more than the 3-open limit", 3, prefs.promptCount("b1"))
        assertEquals(0, prefs.promptCount("other"))

        repository.clearCropBook("b1")
        assertEquals(0, repository.cropPreferences.first().promptCount("b1"))
    }

    @Test
    fun `crop margins are off by default`() = runTest {
        val repository = newRepository()

        assertEquals(false, repository.settings.first().cropMarginsByDefault)
    }
}
