package com.qomarhsn.pdfshelf.feature.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** How far the add loop got, for the progress screen (UX screen 8). */
data class ScanProgress(val done: Int, val total: Int)

data class ScanState(
    /** Walking the folder tree; a large folder can take a moment. */
    val looking: Boolean = false,
    /** Found files waiting for the user's choices. */
    val preview: ScanPreview? = null,
    val running: ScanProgress? = null,
    val summary: ScanSummary? = null,
    /** The folder could not be read (revoked grant, provider error). */
    val failed: Boolean = false,
    /** The user stopped the scan; books already added stay in the library. */
    val wasCancelled: Boolean = false,
) {
    val busy: Boolean get() = looking || running != null
}

/**
 * The folder scan flow behind the library FAB (PRD F11): pick folder, preview what was found,
 * choose "skip known" and "one shelf per sub-folder", then add with progress and cancel.
 * Results are counts only; the screen composes them into sentences.
 */
class ScanController(
    private val scan: FolderScanUseCase,
    private val scope: CoroutineScope,
) {

    private val stateFlow = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = stateFlow.asStateFlow()

    private var job: Job? = null

    fun picked(treeUri: String, fallbackName: String) {
        if (stateFlow.value.busy) return
        job = scope.launch {
            stateFlow.value = ScanState(looking = true)
            val preview = try {
                scan.preview(treeUri, fallbackName)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            stateFlow.value = if (preview == null) {
                ScanState(failed = true)
            } else {
                ScanState(preview = preview)
            }
        }
    }

    fun start(perFolderShelves: Boolean, skipKnown: Boolean) {
        val preview = stateFlow.value.preview ?: return
        if (stateFlow.value.running != null) return
        job = scope.launch {
            stateFlow.value = stateFlow.value.copy(
                preview = null,
                running = ScanProgress(0, preview.pdfs.size),
                summary = null,
            )
            val summary = try {
                scan.run(preview, perFolderShelves, skipKnown) { done, total ->
                    stateFlow.value = stateFlow.value.copy(running = ScanProgress(done, total))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            stateFlow.value = ScanState(summary = summary)
        }
    }

    /** Closes the preview without scanning. */
    fun dismissPreview() {
        stateFlow.value = ScanState()
    }

    /** Stops the add loop; rows already written stay, the rest of the folder is skipped. */
    fun cancel() {
        val wasBusy = stateFlow.value.busy
        job?.cancel()
        job = null
        stateFlow.value = ScanState(wasCancelled = wasBusy)
    }

    fun dismissFailure() {
        stateFlow.value = ScanState()
    }

    fun summaryShown() {
        stateFlow.value = ScanState()
    }
}
