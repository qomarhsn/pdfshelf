package com.qomarhsn.pdfshelf.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.qomarhsn.pdfshelf.PdfshelfApplication
import com.qomarhsn.pdfshelf.core.backup.BackupCodec
import com.qomarhsn.pdfshelf.core.backup.BackupDocument
import com.qomarhsn.pdfshelf.core.backup.BackupRead
import com.qomarhsn.pdfshelf.core.backup.ImportMode
import com.qomarhsn.pdfshelf.core.saf.SafDocumentIo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The task in flight, for the progress line (UX screen 8). */
enum class BackupTask { EXPORTING, READING, RESTORING }

/** One-shot result shown in a snackbar; strings are resolved during composition. */
sealed interface BackupNotice {
    data object Exported : BackupNotice

    data object ExportFailed : BackupNotice

    data object ReadFailed : BackupNotice

    data object ImportFailed : BackupNotice

    /** A file that is not a usable backup, with the reason the codec reported. */
    data class UnusableFile(val reason: BackupRead) : BackupNotice

    data class Restored(val summary: RestoreSummary) : BackupNotice
}

/** What the restore dialog shows before anything is written. */
data class BackupPreview(
    val books: Int,
    val categories: Int,
    val bookmarks: Int,
    val highlights: Int,
)

data class BackupUiState(
    val task: BackupTask? = null,
    val progress: RestoreProgress? = null,
    /** A decoded backup waiting for the merge-or-replace choice. */
    val pending: BackupDocument? = null,
    val notice: BackupNotice? = null,
) {
    val busy: Boolean get() = task != null

    val preview: BackupPreview? get() = pending?.let {
        BackupPreview(
            books = it.books.size,
            categories = it.categories.size,
            bookmarks = it.bookmarks.size,
            highlights = it.highlights.size,
        )
    }
}

/**
 * Backup and restore behind Settings (PRD F10): export to a SAF document, read a picked
 * backup, ask merge or replace, then restore with progress and cancel. State flows down.
 */
class BackupViewModel(
    private val backups: BackupRepository,
    private val documents: SafDocumentIo,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private var job: Job? = null

    fun export(uri: String) {
        if (_state.value.busy) return
        _state.update { it.copy(task = BackupTask.EXPORTING, notice = null) }
        job = viewModelScope.launch {
            val ok = try {
                val bytes = BackupCodec.encode(backups.export()).toByteArray()
                documents.writeBytes(uri, bytes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            _state.update {
                it.copy(
                    task = null,
                    notice = if (ok) BackupNotice.Exported else BackupNotice.ExportFailed,
                )
            }
        }
    }

    fun readBackup(uri: String) {
        if (_state.value.busy) return
        _state.update { it.copy(task = BackupTask.READING, notice = null) }
        job = viewModelScope.launch {
            val bytes = try {
                documents.readBytes(uri, BackupCodec.MAX_BYTES)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val read = bytes?.let { BackupCodec.decode(it.decodeToString()) }
            _state.update { current ->
                when (read) {
                    null -> current.copy(task = null, notice = BackupNotice.ReadFailed)
                    is BackupRead.Ok -> current.copy(task = null, pending = read.document)
                    else -> current.copy(task = null, notice = BackupNotice.UnusableFile(read))
                }
            }
        }
    }

    fun restore(mode: ImportMode) {
        val document = _state.value.pending ?: return
        if (_state.value.busy) return
        _state.update {
            it.copy(
                task = BackupTask.RESTORING,
                progress = null,
                pending = null,
                notice = null,
            )
        }
        job = viewModelScope.launch {
            val summary = try {
                backups.restore(document, mode) { progress ->
                    _state.update { it.copy(progress = progress) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            _state.update {
                it.copy(
                    task = null,
                    progress = null,
                    notice = summary?.let(BackupNotice::Restored) ?: BackupNotice.ImportFailed,
                )
            }
        }
    }

    /** Abandons the choice dialog without writing anything. */
    fun cancelPending() {
        _state.update { it.copy(pending = null) }
    }

    /** Stops an export or restore; a restore that has not committed rolls back. */
    fun cancelTask() {
        job?.cancel()
        job = null
        _state.update { it.copy(task = null, progress = null) }
    }

    fun noticeShown() {
        _state.update { it.copy(notice = null) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as PdfshelfApplication
                BackupViewModel(
                    backups = app.container.backupRepository,
                    documents = app.container.documentIo,
                )
            }
        }
    }
}
