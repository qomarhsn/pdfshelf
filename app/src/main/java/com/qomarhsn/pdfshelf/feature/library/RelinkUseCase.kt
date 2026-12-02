package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PageThumbStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafGateway

/** Why a relink was refused. */
enum class RelinkFailure {
    /** The picked file cannot be read (revoked grant, gone). */
    UNREADABLE_FILE,

    /** A different file was picked: its fingerprint does not match this book. */
    DIFFERENT_FILE,

    /** This exact file is already another book in the library. */
    ALREADY_IN_LIBRARY,

    /** The book row is gone (removed while the picker was open). */
    BOOK_MISSING,
}

sealed interface RelinkResult {
    data object Relinked : RelinkResult

    data class Rejected(val reason: RelinkFailure) : RelinkResult
}

/**
 * Reattach a missing book to its file (PRD F3): the fingerprint of the picked file must match
 * the one stored on the book, so a wrong pick cannot silently swap one PDF for another. The
 * grant is persisted and the record keeps every shelf, tag, position, bookmark and highlight;
 * a cover is drawn again only when the local cache has none. A cached current-page thumb
 * belongs to the old file, so it is dropped and the card falls back to the cover until the
 * next read (user-approved UI-6).
 */
class RelinkUseCase(
    private val saf: SafGateway,
    private val fingerprinter: Fingerprinter,
    private val pdf: PdfInspector,
    private val library: LibraryRepository,
    private val covers: CoverStore,
    private val coverWidthPx: Int = 480,
    private val pageThumbs: PageThumbStore? = null,
) {

    fun needsRelink(book: com.qomarhsn.pdfshelf.core.database.BookEntity): Boolean =
        book.isMissing || book.fingerprint.isBlank()

    suspend fun relink(bookId: String, uri: String): RelinkResult {
        val book = library.byId(bookId) ?: return RelinkResult.Rejected(RelinkFailure.BOOK_MISSING)
        saf.persistPermission(uri)
        val fingerprint = fingerprinter.fingerprint(uri)
            ?: return RelinkResult.Rejected(RelinkFailure.UNREADABLE_FILE)
        if (book.fingerprint.isNotBlank() && fingerprint != book.fingerprint) {
            return RelinkResult.Rejected(RelinkFailure.DIFFERENT_FILE)
        }
        val owner = library.byUri(uri)
        if (owner != null && owner.id != bookId) {
            return RelinkResult.Rejected(RelinkFailure.ALREADY_IN_LIBRARY)
        }
        val coverPath = book.coverPath ?: pdf.renderCover(uri, coverWidthPx)?.let { covers.save(bookId, it) }
        pageThumbs?.delete(bookId)
        library.update(book.copy(uri = uri, treeUri = null, isMissing = false, coverPath = coverPath))
        return RelinkResult.Relinked
    }
}
