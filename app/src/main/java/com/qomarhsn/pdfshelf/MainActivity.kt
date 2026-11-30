package com.qomarhsn.pdfshelf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.core.ui.theme.PdfshelfTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel(factory = MainViewModel.Factory)
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            PdfshelfTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                amoled = settings.amoled,
            ) {
                PdfshelfNavShell()
            }
        }
    }
}
