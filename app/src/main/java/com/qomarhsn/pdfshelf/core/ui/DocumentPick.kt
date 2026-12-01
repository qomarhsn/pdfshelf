package com.qomarhsn.pdfshelf.core.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Tells the host activity that a SAF document pick is in flight (PRD F11). On Waydroid's
 * DocumentsUI build a tap on a file inside an open pick dialog can be delivered to the app
 * as ACTION_VIEW instead of returning a selection; the host drops such deliveries while a
 * pick is pending, so relinking a missing book is not hijacked into a standalone preview
 * of the tapped file.
 */
interface DocumentPickTracker {

    /** A document picker was launched; ACTION_VIEW deliveries are now suspect. */
    fun onDocumentPickStarted()

    /** The picker returned (a uri or a cancel); ACTION_VIEW is an outside document again. */
    fun onDocumentPickFinished()
}

/**
 * An ACTION_OPEN_DOCUMENT launcher for PDF picks that brackets the attempt with
 * [DocumentPickTracker] calls on the hosting activity when there is one (real app);
 * without a tracker (previews, tests) it behaves like the plain launcher. The callback
 * receives the picked uri, or null when the picker was cancelled.
 */
@Composable
fun rememberDocumentPick(onPicked: (Uri?) -> Unit): () -> Unit {
    val tracker = LocalContext.current as? DocumentPickTracker
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        tracker?.onDocumentPickFinished()
        onPicked(uri)
    }
    return {
        tracker?.onDocumentPickStarted()
        launcher.launch(arrayOf("application/pdf"))
    }
}
