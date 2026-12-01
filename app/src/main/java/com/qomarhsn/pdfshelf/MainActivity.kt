package com.qomarhsn.pdfshelf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qomarhsn.pdfshelf.core.ui.DocumentPickTracker
import com.qomarhsn.pdfshelf.core.ui.theme.PdfshelfTheme

class MainActivity : ComponentActivity(), DocumentPickTracker {

    /** A PDF handed to us by another app (ACTION_VIEW, PRD F2); opened straight in the reader. */
    private var externalDocument by mutableStateOf<ExternalDocument?>(null)
    private var deliveries = 0L

    override fun onDocumentPickStarted() {
        pendingPicks += 1
    }

    override fun onDocumentPickFinished() {
        pendingPicks = (pendingPicks - 1).coerceAtLeast(0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // On a recreation (rotation, process death restore) the navigation state itself brings
        // the reader back; delivering the intent again would push a second reader on top.
        if (savedInstanceState == null && deliver(intent) == Delivery.DROPPED_PENDING_PICK) {
            // This instance was started by a misdelivered pick tap (see [deliver]): there is
            // nothing to show here, and the pending pick is still authoritative in the instance
            // that launched it. Finish instead of parking a Library screen on top of the picker,
            // which hid the reader that reopens with the relink result.
            finish()
            return
        }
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

    /** What [deliver] did with an intent. */
    private enum class Delivery { IGNORED, OPENED, DROPPED_PENDING_PICK }

    /** Recognises a borrowed PDF and hands it to the shell once. */
    private fun deliver(intent: Intent?): Delivery {
        if (intent?.action != Intent.ACTION_VIEW) return Delivery.IGNORED
        val uri = intent.data ?: return Delivery.IGNORED
        val scheme = uri.scheme?.lowercase() ?: return Delivery.IGNORED
        if (scheme != "content" && scheme != "file") return Delivery.IGNORED
        if (pendingPicks > 0) {
            // Waydroid's DocumentsUI delivers a tap on a file inside an open pick dialog
            // as ACTION_VIEW instead of a selection (PRD F11 relink). Dropping it keeps
            // the pending pick authoritative instead of pushing a standalone preview of
            // the tapped file; real "open with" deliveries have no pick pending.
            return Delivery.DROPPED_PENDING_PICK
        }
        persistReadGrant(intent, uri)
        externalDocument = ExternalDocument(uri.toString(), ++deliveries)
        return Delivery.OPENED
    }

    /**
     * Keep the borrowed file readable after the reader is reopened (PRD F2). Providers that
     * offer a persistable grant accept this; the rest simply lose access at process death,
     * which is why an imported book can still be marked missing and relinked.
     */
    private fun persistReadGrant(intent: Intent, uri: Uri) {
        if (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION == 0) return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Not a persistable grant; the transient permission lasts for this delivery.
        }
    }

    companion object {
        /**
         * SAF document picks in flight, process-wide: the Waydroid DocumentsUI delivers a tap
         * on a file inside an open pick dialog as ACTION_VIEW instead of a selection (PRD F11
         * relink), and that delivery can start a fresh MainActivity instance in the picker's
         * task — so the flag cannot live on one instance. Dropping such a delivery keeps the
         * pending pick (relink, imports) authoritative instead of pushing a standalone
         * preview of the tapped file; real "open with" deliveries have no pick pending.
         */
        @Volatile
        var pendingPicks = 0
    }
}
