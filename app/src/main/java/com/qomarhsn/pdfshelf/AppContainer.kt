package com.qomarhsn.pdfshelf

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.qomarhsn.pdfshelf.core.datastore.SettingsRepository
import com.qomarhsn.pdfshelf.core.database.PdfshelfDatabase
import com.qomarhsn.pdfshelf.core.pdf.FileCoverStore
import com.qomarhsn.pdfshelf.core.pdf.FilePageThumbStore
import com.qomarhsn.pdfshelf.core.pdf.PdfEngine
import com.qomarhsn.pdfshelf.core.pdf.PdfiumInspector
import com.qomarhsn.pdfshelf.core.pdf.PdfiumEngine
import com.qomarhsn.pdfshelf.core.saf.ContentResolverDocumentIo
import com.qomarhsn.pdfshelf.core.saf.ResolverDocumentTree
import com.qomarhsn.pdfshelf.core.saf.SafClient
import com.qomarhsn.pdfshelf.core.saf.SafDocumentIo
import com.qomarhsn.pdfshelf.core.saf.SafFingerprinter
import com.qomarhsn.pdfshelf.feature.backup.BackupRepository
import com.qomarhsn.pdfshelf.feature.category.CategoryRepository
import com.qomarhsn.pdfshelf.feature.library.AddBooksUseCase
import com.qomarhsn.pdfshelf.feature.library.BookOperations
import com.qomarhsn.pdfshelf.feature.library.FolderScanUseCase
import com.qomarhsn.pdfshelf.feature.library.LibraryRepository
import com.qomarhsn.pdfshelf.feature.library.MissingScanner
import com.qomarhsn.pdfshelf.feature.library.RelinkUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * Manual dependency container, created once in [PdfshelfApplication] (see .plan/ARCHITECTURE.md).
 * Lazy so the launch path only builds what it touches.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val database: PdfshelfDatabase by lazy {
        Room.databaseBuilder(appContext, PdfshelfDatabase::class.java, PdfshelfDatabase.NAME)
            .addMigrations(*PdfshelfDatabase.MIGRATIONS)
            .build()
    }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }

    // ---- M2: library data + import -------------------------------------

    val coverStore: FileCoverStore by lazy {
        FileCoverStore(File(appContext.filesDir, "covers"))
    }

    /** Current-page thumbs beside the cover cache (user-approved UI-6). */
    val pageThumbStore: FilePageThumbStore by lazy {
        FilePageThumbStore(File(appContext.filesDir, "page-thumbs"))
    }

    val safClient: SafClient by lazy { SafClient(appContext.contentResolver) }

    val pdfInspector: PdfiumInspector by lazy { PdfiumInspector(appContext.contentResolver) }

    val fingerprinter: SafFingerprinter by lazy { SafFingerprinter(safClient) }

    // ---- M3: crop margins ---------------------------------------------------

    /** Crop-margin cache: filesDir/crops/<bookId>.json, deleted with the book. */
    val cropCache: com.qomarhsn.pdfshelf.core.pdf.crop.CropCache by lazy {
        com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(File(appContext.filesDir, com.qomarhsn.pdfshelf.core.pdf.crop.CropCache.DIR))
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(database.bookDao(), database.categoryDao(), database.tagDao(), coverStore, pageThumbStore, cropCache, settingsRepository)
    }

    val categoryRepository: CategoryRepository by lazy {
        val db = database
        CategoryRepository(
            categories = db.categoryDao(),
            inTransaction = { block -> db.withTransaction { block() } },
        )
    }

    val addBooks: AddBooksUseCase by lazy {
        AddBooksUseCase(safClient, pdfInspector, fingerprinter, libraryRepository, coverStore)
    }

    val missingScanner: MissingScanner by lazy { MissingScanner(safClient, libraryRepository) }

    val folderScan: FolderScanUseCase by lazy {
        FolderScanUseCase(
            tree = ResolverDocumentTree(appContext.contentResolver),
            addBooks = addBooks,
            shelves = categoryRepository,
        )
    }

    // ---- M6: backup, scan, relink --------------------------------------------

    /** Whole-file SAF reads and writes, used only by the backup file (PRD F10). */
    val documentIo: SafDocumentIo by lazy { ContentResolverDocumentIo(appContext.contentResolver) }

    val relinkUseCase: RelinkUseCase by lazy {
        RelinkUseCase(
            saf = safClient,
            fingerprinter = fingerprinter,
            pdf = pdfInspector,
            library = libraryRepository,
            covers = coverStore,
            pageThumbs = pageThumbStore,
        )
    }

    val backupRepository: BackupRepository by lazy {
        val db = database
        BackupRepository(
            books = db.bookDao(),
            categories = db.categoryDao(),
            tags = db.tagDao(),
            bookmarks = db.bookmarkDao(),
            highlights = db.highlightDao(),
            settings = settingsRepository,
            saf = safClient,
            inspector = pdfInspector,
            covers = coverStore,
            inTransaction = { block -> db.withTransaction { block() } },
        )
    }

    // ---- M4: reader ----------------------------------------------------------

    /** Outlives any screen: closing a document and flushing a position after a ViewModel is cleared. */
    val applicationScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    /** Reader engine; every native call of a session runs on one single-thread dispatcher inside. */
    val pdfEngine: PdfEngine by lazy { PdfiumEngine(appContext.contentResolver) }

    // ---- M3: library UI ---------------------------------------------------

    val bookOperations: BookOperations by lazy {
        BookOperations(libraryRepository, categoryRepository)
    }
}
