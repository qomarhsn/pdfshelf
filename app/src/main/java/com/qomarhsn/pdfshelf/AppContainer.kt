package com.qomarhsn.pdfshelf

import android.content.Context
import androidx.room.Room
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.database.PdfshelfDatabase

/**
 * Manual dependency container, created once in [PdfshelfApplication] (see .plan/ARCHITECTURE.md).
 * Lazy so the launch path only builds what it touches.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val database: PdfshelfDatabase by lazy {
        Room.databaseBuilder(appContext, PdfshelfDatabase::class.java, PdfshelfDatabase.NAME).build()
    }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }
}
