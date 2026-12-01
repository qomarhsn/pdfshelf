package com.qomarhsn.pdfshelf

import android.app.Application
import com.qomarhsn.pdfshelf.core.common.MemoryLevel
import com.qomarhsn.pdfshelf.core.common.MemoryPressure
import com.qomarhsn.pdfshelf.core.ui.CoverBitmapCache

class PdfshelfApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /**
     * Pixel caches are the app's whole memory appetite (M8): the cover cache is dropped here and
     * the reader's page and tile caches listen on [MemoryPressure]. Everything re-renders on demand.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val band = MemoryLevel.fromTrimLevel(level)
        if (band != MemoryLevel.NONE) CoverBitmapCache.clear()
        MemoryPressure.publish(band)
    }
}
