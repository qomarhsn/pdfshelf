package com.qomarhsn.pdfshelf.feature.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelStore
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode
import com.qomarhsn.pdfshelf.core.datastore.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The settings screen only writes through SettingsRepository; these tests pin that the
 * ViewModel's writes persist and that the state a reader of the flow sees matches the store.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private lateinit var dispatcher: TestDispatcher
    private lateinit var repository: SettingsRepository
    private lateinit var store: ViewModelStore

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        repository = SettingsRepository(
            PreferenceDataStoreFactory.create(
                produceFile = { File(tmp.newFolder(), "test.preferences_pb") },
            ),
        )
        store = ViewModelStore()
    }

    @After
    fun tearDown() {
        // Cancel the ViewModel's scope while the test Main dispatcher still exists.
        store.clear()
        Dispatchers.resetMain()
    }

    /** DataStore writes run on real IO, so waits must be real-time, not virtual-time idle. */
    private suspend fun awaitState(condition: (UserSettings) -> Boolean): UserSettings =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { repository.settings.first(condition) }
        }

    @Test
    fun `choosing a theme persists it`() = runTest(dispatcher) {
        val viewModel = SettingsViewModel(repository)
        store.put(viewModel, viewModel)

        viewModel.setThemeMode(ThemeMode.DARK)

        assertEquals(ThemeMode.DARK, awaitState { it.themeMode == ThemeMode.DARK }.themeMode)
    }

    @Test
    fun `toggles persist`() = runTest(dispatcher) {
        val viewModel = SettingsViewModel(repository)
        store.put(viewModel, viewModel)

        viewModel.setAmoled(true)
        viewModel.setDynamicColor(false)
        viewModel.setKeepScreenOn(true)

        val settings = awaitState { it.amoled && !it.dynamicColor && it.keepScreenOn }
        assertEquals(true, settings.amoled)
        assertEquals(false, settings.dynamicColor)
        assertEquals(true, settings.keepScreenOn)
    }

    @Test
    fun `reading and library defaults persist`() = runTest(dispatcher) {
        val viewModel = SettingsViewModel(repository)
        store.put(viewModel, viewModel)

        viewModel.setDefaultReadingMode(ReadingMode.PAGED)
        viewModel.setLibraryViewMode(LibraryViewMode.LIST)

        val settings = awaitState {
            it.defaultReadingMode == ReadingMode.PAGED && it.libraryViewMode == LibraryViewMode.LIST
        }
        assertEquals(ReadingMode.PAGED, settings.defaultReadingMode)
        assertEquals(LibraryViewMode.LIST, settings.libraryViewMode)
    }

    @Test
    fun `crop margins by default persists`() = runTest(dispatcher) {
        val viewModel = SettingsViewModel(repository)
        store.put(viewModel, viewModel)

        viewModel.setCropMarginsByDefault(true)

        assertEquals(true, awaitState { it.cropMarginsByDefault }.cropMarginsByDefault)
    }
}
