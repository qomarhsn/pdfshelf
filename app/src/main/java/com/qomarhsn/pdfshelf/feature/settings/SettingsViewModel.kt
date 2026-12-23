package com.qomarhsn.pdfshelf.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.qomarhsn.pdfshelf.PdfshelfApplication
import com.qomarhsn.pdfshelf.core.datastore.LibraryViewMode
import com.qomarhsn.pdfshelf.core.datastore.ReadingMode
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode
import com.qomarhsn.pdfshelf.core.datastore.UserSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Settings screen state: the persisted [UserSettings] plus one writer per row (PRD F12).
 * The backup section keeps its own [BackupViewModel]; this ViewModel covers everything else.
 */
class SettingsViewModel(private val settingsRepository: SettingsRepository) : ViewModel() {

    val settings: StateFlow<UserSettings> = settingsRepository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserSettings(),
        )

    fun setThemeMode(value: ThemeMode) = launch { settingsRepository.setThemeMode(value) }

    fun setAmoled(value: Boolean) = launch { settingsRepository.setAmoled(value) }

    fun setDynamicColor(value: Boolean) = launch { settingsRepository.setDynamicColor(value) }

    fun setLibraryViewMode(value: LibraryViewMode) = launch {
        settingsRepository.setLibraryViewMode(value)
    }

    fun setDefaultReadingMode(value: ReadingMode) = launch {
        settingsRepository.setDefaultReadingMode(value)
    }

    fun setKeepScreenOn(value: Boolean) = launch { settingsRepository.setKeepScreenOn(value) }

    fun setCropMarginsByDefault(value: Boolean) = launch {
        settingsRepository.setCropMarginsByDefault(value)
    }

    private inline fun launch(crossinline block: suspend () -> Unit) = viewModelScope.launch {
        block()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as PdfshelfApplication
                SettingsViewModel(app.container.settingsRepository)
            }
        }
    }
}
