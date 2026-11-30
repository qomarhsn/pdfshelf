package com.qomarhsn.pdfshelf

import android.app.Application

class PdfshelfApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
