package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.pdf.PdfInspection
import com.qomarhsn.pdfshelf.core.saf.Fingerprinter
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.CancellationException

/** How a candidate matched something already in the library (PRD F2). */
enum class DuplicateMatch { URI, FINGERPRINT }

/** Why a file could not be added. */
enum class AddFailure {
    /** SAF cannot read the file (gone, revoked grant, no size reported). */
    UNREADABLE_FILE,
    /** Readable, but not a parseable PDF. */
    NOT_A_PDF,
}

sealed interface AddResult {
    data class Added(val book: BookEntity) : AddResult

    /** A near-identical book exists; the UI warns and can retry with force = true. */
    data class Duplicate(val existing: BookEntity, val match: DuplicateMatch) : AddResult

    data class Failed(val uri: String, val reason: AddFailure) : AddResult
}

/**
 * The SAF import pipeline (PRD F2, .plan/ARCHITECTURE.md): persist the grant, fingerprint,
 * duplicate check (URI + fingerprint, warn but allow), read metadata, cache the cover, link
 * (never copy) the file, and auto-assign the category the picker was opened from.
 * URIs arrive as the strings the UI gets from the SAF picker (and that are stored on the row).
 */
class AddBooksUseCase(
    private val saf: SafGateway,
    private val pdf: PdfInspector,
    private val fingerprinter: Fingerprinter,
    private val library: LibraryRepository,
    private val covers: CoverStore,
    private val newId: () -> String = DEFAULT_IDS,
    private val now: () -> Long = System::currentTimeMillis,
    private val coverWidthPx: Int = DEFAULT_COVER_WIDTH_PX,
) {

    /**
     * Adds every URI in order; one failure never stops the rest. That includes a failure that
     * arrives as an exception (an engine error on a malformed file, a heap that is too full for
     * the cover): it becomes that file's [AddResult.Failed] instead of aborting the batch and
     * leaving the import UI stuck. Cancellation still propagates.
     */
    suspend fun add(
        uris: List<String>,
        categoryId: String? = null,
        force: Boolean = false,
        treeUri: String? = null,
    ): List<AddResult> = uris.map { uri ->
        try {
            addOne(uri, categoryId, force, treeUri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            AddResult.Failed(uri, AddFailure.NOT_A_PDF)
        } catch (_: Exception) {
            AddResult.Failed(uri, AddFailure.NOT_A_PDF)
        }
    }

    private suspend fun addOne(
        uri: String,
        categoryId: String?,
        force: Boolean,
        treeUri: String?,
    ): AddResult {
        saf.persistPermission(uri)

        val meta = saf.fileMeta(uri) ?: return AddResult.Failed(uri, AddFailure.UNREADABLE_FILE)
        val fingerprint = fingerprinter.fingerprint(uri)
            ?: return AddResult.Failed(uri, AddFailure.UNREADABLE_FILE)

        if (!force) {
            library.byUri(uri)?.let { return AddResult.Duplicate(it, DuplicateMatch.URI) }
            library.byFingerprint(fingerprint)?.let { return AddResult.Duplicate(it, DuplicateMatch.FINGERPRINT) }
        }

        val inspection = pdf.inspect(uri)
        val pageCount: Int
        val metaTitle: String?
        val encrypted: Boolean
        when (inspection) {
            is PdfInspection.Ok -> {
                pageCount = inspection.pageCount
                metaTitle = inspection.metaTitle
                encrypted = false
            }
            PdfInspection.PasswordProtected -> {
                // Import anyway; the reader prompts for the password on open (PRD F5).
                pageCount = 0
                metaTitle = null
                encrypted = true
            }
            PdfInspection.Unreadable -> return AddResult.Failed(uri, AddFailure.NOT_A_PDF)
        }

        val bookId = newId()
        val displayName = meta.displayName ?: uri.substringAfterLast('/')
        val coverPath = if (encrypted) {
            null
        } else {
            pdf.renderCover(uri, coverWidthPx)?.let { covers.save(bookId, it) }
        }

        val book = BookEntity(
            id = bookId,
            uri = uri,
            treeUri = treeUri,
            displayName = displayName,
            title = BookTitles.derive(metaTitle, displayName),
            pageCount = pageCount,
            sizeBytes = meta.sizeBytes ?: 0L,
            fingerprint = fingerprint,
            coverPath = coverPath,
            addedAt = now(),
            lastOpenedAt = null,
            lastPage = 0,
            lastOffset = 0f,
            readingMode = null,
            isFavorite = false,
            isMissing = false,
            isEncrypted = encrypted,
        )
        library.insert(book)
        categoryId?.let { library.addToCategory(bookId, it) }
        return AddResult.Added(book)
    }

    companion object {
        const val DEFAULT_COVER_WIDTH_PX = 480
        val DEFAULT_IDS = { java.util.UUID.randomUUID().toString() }
    }
}
