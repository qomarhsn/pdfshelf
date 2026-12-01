package com.qomarhsn.pdfshelf

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.core.ui.theme.PdfshelfTheme

class MainActivity : ComponentActivity() {

    /** A PDF handed to us by another app (ACTION_VIEW, PRD F2); opened straight in the reader. */
    private var externalDocument by mutableStateOf<ExternalDocument?>(null)
    private var deliveries = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On a recreation (rotation, process death restore) the navigation state itself brings
        // the reader back; delivering the intent again would push a second reader on top.
        if (savedInstanceState == null) deliver(intent)
        setContent {
            val viewModel: MainViewModel = viewModel(factory = MainViewModel.Factory)
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            PdfshelfTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
                amoled = settings.amoled,
            ) {
                PdfshelfNavShell(externalDocument = externalDocument)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deliver(intent)
    }

    /** Recognises a borrowed PDF and hands it to the shell once. */
    private fun deliver(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val scheme = uri.scheme?.lowercase() ?: return
        if (scheme != "content" && scheme != "file") return
        externalDocument = ExternalDocument(uri.toString(), ++deliveries)
    }
}
