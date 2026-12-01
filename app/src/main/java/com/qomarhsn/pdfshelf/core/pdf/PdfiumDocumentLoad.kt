package com.qomarhsn.pdfshelf.core.pdf

import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.api.PdfPasswordException
import io.legere.pdfiumandroid.suspend.PdfDocumentKt
import io.legere.pdfiumandroid.suspend.PdfiumCoreKt
import kotlinx.coroutines.CancellationException

/** What loading a document through Pdfium produced, with every failure already collapsed (M8). */
internal sealed interface DocumentLoad {
    class Loaded(val document: PdfDocumentKt) : DocumentLoad

    /** Encrypted and the password was absent or wrong; a retry with another password is allowed. */
    data object Password : DocumentLoad

    /** Not a PDF, corrupt, or rejected by the engine for any other reason. */
    data object Unreadable : DocumentLoad

    /** Loading exhausted the Java heap (a decompression bomb, or a low-memory moment). */
    data object TooLarge : DocumentLoad
}

/**
 * `newDocument` with the failure policy the reader and the import share: the engine throws
 * IOException/PdfPasswordException for the documented cases and RuntimeException,
 * IllegalStateException or IllegalArgumentException straight from JNI for malformed files (the
 * exception classes named in libpdfiumandroid.so). A file the user can hand us through a picker
 * or "open with" must therefore never escape as an exception: password → [DocumentLoad.Password],
 * heap exhaustion → [DocumentLoad.TooLarge], anything else → [DocumentLoad.Unreadable].
 * Cancellation and the other fatal VM errors still propagate. On failure the caller's descriptor
 * is closed here; on success the document owns it and closes it with itself (M0 finding).
 */
internal suspend fun PdfiumCoreKt.loadDocument(pfd: ParcelFileDescriptor, password: String?): DocumentLoad =
    try {
        DocumentLoad.Loaded(newDocument(pfd, password))
    } catch (cancelled: CancellationException) {
        pfd.close()
        throw cancelled
    } catch (_: PdfPasswordException) {
        pfd.close()
        DocumentLoad.Password
    } catch (_: OutOfMemoryError) {
        pfd.close()
        DocumentLoad.TooLarge
    } catch (fatal: VirtualMachineError) {
        pfd.close()
        throw fatal
    } catch (linkage: LinkageError) {
        pfd.close()
        throw linkage
    } catch (_: Throwable) {
        pfd.close()
        DocumentLoad.Unreadable
    }
