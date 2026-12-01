package com.qomarhsn.pdfshelf.feature.backup

import com.qomarhsn.pdfshelf.core.backup.BackupBookCategory
import com.qomarhsn.pdfshelf.core.backup.BackupBookTag
import com.qomarhsn.pdfshelf.core.backup.BackupCodec
import com.qomarhsn.pdfshelf.core.backup.BackupDocument
import com.qomarhsn.pdfshelf.core.backup.ImportCounts
import com.qomarhsn.pdfshelf.core.backup.ImportMode
import com.qomarhsn.pdfshelf.core.backup.ImportPlan
import com.qomarhsn.pdfshelf.core.backup.ImportPlanner
import com.qomarhsn.pdfshelf.core.backup.LocalLibrary
import com.qomarhsn.pdfshelf.core.backup.toBackup
import com.qomarhsn.pdfshelf.core.backup.toUserSettings
import com.qomarhsn.pdfshelf.core.database.BookCategoryEntity
import com.qomarhsn.pdfshelf.core.database.BookDao
import com.qomarhsn.pdfshelf.core.database.BookTagEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkDao
import com.qomarhsn.pdfshelf.core.database.CategoryDao
import com.qomarhsn.pdfshelf.core.database.HighlightDao
import com.qomarhsn.pdfshelf.core.database.TagDao
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.pdf.CoverStore
import com.qomarhsn.pdfshelf.core.pdf.PdfInspector
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** Which part of a restore is running, for the progress line (UX screen 8). */
enum class RestorePhase { CHECKING_FILES, WRITING, COVERS }

data class RestoreProgress(val phase: RestorePhase, val done: Int, val total: Int)

data class RestoreSummary(
    val counts: ImportCounts,
    /** Books whose file could not be read here: placeholders with the Missing state and Relink. */
    val missingBooks: Int,
    val coversRestored: Int,
)

/**
 * Backup and restore (PRD F10). Export reads every table into a [BackupDocument]; restore
 * plans the whole change ([ImportPlanner]), checks that each imported file is readable on this
 * device, then writes everything in one transaction, so a corrupt or unsupported backup
 * cannot leave a half-restored library. PDF files themselves are never copied or deleted.
 */
class BackupRepository(
    private val books: BookDao,
    private val categories: CategoryDao,
    private val tags: TagDao,
    private val bookmarks: BookmarkDao,
    private val highlights: HighlightDao,
    private val settings: SettingsRepository,
    private val saf: SafGateway,
    private val inspector: PdfInspector,
    private val covers: CoverStore,
    private val inTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() },
    private val planner: ImportPlanner = ImportPlanner(),
    private val now: () -> Long = System::currentTimeMillis,
    private val coverWidthPx: Int = COVER_WIDTH_PX,
) {

    suspend fun export(): BackupDocument {
        val memberships = categories.observeAllMemberships().first()
        val bookTags = tags.observeAllBookTags().first()
        return BackupDocument(
            schemaVersion = BackupCodec.SCHEMA_VERSION,
            app = BackupCodec.APP_MARKER,
            exportedAt = now(),
            categories = categories.all().map { it.toBackup() },
            books = books.allBooks().map { it.toBackup() },
            bookCategories = memberships.map { BackupBookCategory(it.bookId, it.categoryId) },
            tags = tags.observeAll().first().map { it.toBackup() },
            bookTags = bookTags.map { BackupBookTag(it.bookId, it.tagId) },
            bookmarks = bookmarks.all().map { it.toBackup() },
            highlights = highlights.all().map { it.toBackup() },
            settings = settings.settings.first().toBackup(),
        )
    }

    suspend fun restore(
        document: BackupDocument,
        mode: ImportMode,
        onProgress: (RestoreProgress) -> Unit = {},
    ): RestoreSummary {
        val local = LocalLibrary(
            books = books.allBooks(),
            categories = categories.all(),
            tags = tags.observeAll().first(),
            bookmarks = bookmarks.all(),
            highlights = highlights.all(),
        )
        val plan = planner.plan(document, local, mode)

        // Probe before opening the write transaction: an unreadable file becomes a Missing
        // placeholder instead of a row that fails on first open (PRD F3/F10).
        val checks = plan.books.count { it.probeUri }
        var checked = 0
        onProgress(RestoreProgress(RestorePhase.CHECKING_FILES, 0, checks))
        val prepared = plan.books.map { planned ->
            currentCoroutineContext().ensureActive()
            val missing = if (planned.probeUri) {
                val readable = saf.isReadable(planned.book.uri)
                checked++
                onProgress(RestoreProgress(RestorePhase.CHECKING_FILES, checked, checks))
                !readable
            } else {
                planned.book.isMissing
            }
            planned.copy(book = planned.book.copy(isMissing = missing))
        }

        onProgress(RestoreProgress(RestorePhase.WRITING, 0, prepared.size))
        inTransaction { write(plan, prepared) }
        plan.settings?.let { settings.save(it) }

        val restored = backfillCovers(prepared, onProgress)
        return RestoreSummary(
            counts = plan.counts,
            missingBooks = prepared.count { it.book.isMissing },
            coversRestored = restored,
        )
    }

    private suspend fun write(
        plan: ImportPlan,
        prepared: List<com.qomarhsn.pdfshelf.core.backup.PlannedBook>,
    ) {
        if (plan.clearLibrary) {
            // Children first: join rows, notes, then books, then the tree.
            highlights.deleteAll()
            bookmarks.deleteAll()
            categories.deleteAllMemberships()
            tags.deleteAllBookTags()
            books.deleteAll()
            tags.deleteAll()
            categories.deleteAll()
        }
        categories.insertAll(plan.categories)
        tags.insertAll(plan.tags)
        // Matched books already have a row here (merge keeps the local one), so they must
        // not go through the plain insert again — Room would abort the whole transaction.
        books.insertAll(prepared.filter { !it.matched }.map { it.book })
        categories.addAllToCategories(
            prepared.flatMap { planned ->
                planned.categoryIds.map { BookCategoryEntity(planned.book.id, it) }
            },
        )
        tags.addAllToBooks(
            prepared.flatMap { planned ->
                planned.tagIds.map { BookTagEntity(planned.book.id, it) }
            },
        )
        bookmarks.insertAll(prepared.flatMap { it.bookmarks })
        highlights.insertAll(prepared.flatMap { it.highlights })
    }

    /** Covers are never in the backup (they are device-local cache); redraw what is readable. */
    private suspend fun backfillCovers(
        prepared: List<com.qomarhsn.pdfshelf.core.backup.PlannedBook>,
        onProgress: (RestoreProgress) -> Unit,
    ): Int {
        val candidates = prepared
            .filter { !it.book.isMissing && !it.book.isEncrypted && it.book.coverPath == null }
            .take(MAX_COVER_BACKFILL)
        var restored = 0
        candidates.forEachIndexed { index, planned ->
            currentCoroutineContext().ensureActive()
            onProgress(RestoreProgress(RestorePhase.COVERS, index, candidates.size))
            val bitmap = inspector.renderCover(planned.book.uri, coverWidthPx) ?: return@forEachIndexed
            val path = covers.save(planned.book.id, bitmap)
            if (path != null) {
                books.update(planned.book.copy(coverPath = path))
                restored++
            }
        }
        onProgress(RestoreProgress(RestorePhase.COVERS, candidates.size, candidates.size))
        return restored
    }

    companion object {
        const val COVER_WIDTH_PX = 480

        /** A restore should finish quickly; the rest generate their covers on the next open task. */
        const val MAX_COVER_BACKFILL = 200
    }
}
