package com.qomarhsn.pdfshelf.core.saf

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.common.Fingerprint
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.PdfshelfDatabase
import com.qomarhsn.pdfshelf.core.pdf.FileCoverStore
import com.qomarhsn.pdfshelf.feature.library.LibraryRepository
import com.qomarhsn.pdfshelf.feature.library.MissingScanner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * M8 on device, through the real ContentResolver: a library row whose SAF grant is gone (revoked
 * in Settings, or restored on another device) and a row whose file was deleted are both flagged
 * Missing by the scan, a readable file is left alone, and nothing throws.
 */
@RunWith(AndroidJUnit4::class)
class RevokedGrantTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val saf = SafClient(context.contentResolver)

    /** A real DocumentsProvider URI this process holds no grant for. */
    private val ungranted = "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fpdfshelf-fixtures%2Fsmall.pdf"

    @Test
    fun safProbesOfAnUnguardedDocumentAreUnreadableNotExceptions() = runBlocking {
        assertFalse(saf.isReadable(ungranted))
        assertNull(saf.fileMeta(ungranted))
        assertNull(saf.readPrefix(ungranted, 64))
        assertNull(SafFingerprinter(saf).fingerprint(ungranted))
        // Taking a persistable grant on it is refused, not thrown.
        saf.persistPermission(ungranted)
        Unit
    }

    @Test
    fun theMissingScanFlagsRevokedAndDeletedRowsAndRestoresReappearingOnes() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PdfshelfDatabase::class.java).allowMainThreadQueries().build()
        try {
            val library = LibraryRepository(db.bookDao(), db.categoryDao(), db.tagDao(), FileCoverStore(File(context.cacheDir, "revoked-grant-covers")))
            val scanner = MissingScanner(saf, library)
            val present = File(context.cacheDir, "revoked-grant-present.pdf").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val presentUri = Uri.fromFile(present).toString()

            db.bookDao().insert(book("present", presentUri, Fingerprint.of(3, byteArrayOf(1, 2, 3))))
            db.bookDao().insert(book("revoked", ungranted, "0:none"))

            val first = scanner.scanAll()
            assertEquals(2, first.checked)
            assertEquals(1, first.markedMissing)
            assertEquals(0, first.restored)
            assertFalse(db.bookDao().byId("present")?.isMissing ?: true)
            assertTrue(db.bookDao().byId("revoked")?.isMissing ?: false)

            // The readable file vanishes (moved, deleted, or its folder grant revoked): flagged too.
            assertTrue(present.delete())
            val second = scanner.scanAll()
            assertEquals(1, second.markedMissing)
            assertEquals(0, second.restored)
            assertTrue(db.bookDao().byId("present")?.isMissing ?: false)
            // An unchanged row is not written again (counts stay at zero).
            val third = scanner.scanAll()
            assertEquals(0, third.markedMissing)
            assertEquals(0, third.restored)

            // The file comes back at the same URI: the badge clears.
            present.writeBytes(byteArrayOf(1, 2, 3))
            val fourth = scanner.scanAll()
            assertEquals(1, fourth.restored)
            assertFalse(db.bookDao().byId("present")?.isMissing ?: true)
            present.delete()
        } finally {
            db.close()
        }
        Unit
    }

    private fun book(id: String, uri: String, fingerprint: String) = BookEntity(
        id = id,
        uri = uri,
        treeUri = null,
        displayName = "$id.pdf",
        title = id,
        pageCount = 1,
        sizeBytes = 3,
        fingerprint = fingerprint,
        coverPath = null,
        addedAt = 1L,
        lastOpenedAt = null,
        lastPage = 0,
        lastOffset = 0f,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = false,
    )
}
