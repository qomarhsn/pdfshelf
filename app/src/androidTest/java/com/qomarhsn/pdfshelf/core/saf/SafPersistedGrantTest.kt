package com.qomarhsn.pdfshelf.core.saf

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.PdfshelfDatabase
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * The real content:// persisted-grant path (M3 device verification): books the UI imported
 * through the SAF picker must still be (a) backed by a persisted read grant after process
 * death and (b) readable through the stored URI. Requires the device library to be
 * non-empty — run the UI import first (the lead's tester flow does).
 */
class SafPersistedGrantTest {

    private fun bookRows(): List<BookEntity> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // The app's own database, same file the UI uses; androidTest runs in the app sandbox.
        val db = Room.databaseBuilder(context, PdfshelfDatabase::class.java, PdfshelfDatabase.NAME)
            .allowMainThreadQueries()
            .build()
        return try {
            kotlinx.coroutines.runBlocking { db.bookDao().allBooks() }
        } finally {
            db.close()
        }
    }

    @Test
    fun importedBooksKeepPersistedGrantsAndStayReadableAfterRestart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val books = bookRows()
        org.junit.Assume.assumeTrue(
            "No books in the device library; import PDFs through the UI first",
            books.isNotEmpty(),
        )

        val persisted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()

        assertTrue("The library has books but no persisted read grants at all", persisted.isNotEmpty())

        books.forEach { book ->
            assertTrue(
                "Book ${book.displayName} has no persisted grant (uri=${book.uri})",
                book.uri in persisted,
            )
            try {
                context.contentResolver.openInputStream(android.net.Uri.parse(book.uri))?.use { stream ->
                    assertTrue("Empty read through the stored URI", stream.read() >= 0)
                } ?: throw AssertionError("openInputStream returned null for ${book.uri}")
            } catch (e: SecurityException) {
                throw AssertionError("Grant lost after process death for ${book.uri}", e)
            } catch (e: IOException) {
                throw AssertionError("File unreadable through the stored URI for ${book.uri}", e)
            }
        }
    }
}
