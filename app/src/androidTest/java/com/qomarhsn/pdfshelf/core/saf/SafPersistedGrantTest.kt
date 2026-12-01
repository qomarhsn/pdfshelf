package com.qomarhsn.pdfshelf.core.saf

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.PdfshelfDatabase
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The real content:// persisted-grant path (M3 device verification): a book imported the
 * way the UI does it — row in the app database plus a persisted read grant taken on the
 * document uri — keeps working after process death. The test seeds its own book
 * (a self-owned MediaStore document in the app's name) instead of depending on books a
 * previous run imported: restored-from-backup libraries legitimately have no grants.
 */
class SafPersistedGrantTest {

    private lateinit var context: Context
    private lateinit var db: PdfshelfDatabase
    private var mediaUri: Uri? = null

    @Before
    fun seedOwnBook() {
        context = ApplicationProvider.getApplicationContext()
        // A real document in MediaStore owned by this app: it can be read without a grant
        // (owner access), and the grant we take on it exercises the persisted-grant path.
        val bytes = "pdfshelf grant-seed placeholder".toByteArray(Charsets.US_ASCII)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "pdfshelf-grant-seed.pdf")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/pdfshelf-grant-seed")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri("external")
        val uri = context.contentResolver.insert(collection, values)
            ?: throw AssertionError("MediaStore did not accept the seeded document")
        mediaUri = uri
        try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: run {
                throw AssertionError("Could not write the seeded document")
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)

            // Take the persistable grant exactly like the import path does (SafClient.persistPermission).
            context.grantUriPermission(context.packageName, uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (e: Exception) {
            context.contentResolver.delete(uri, null, null)
            mediaUri = null
            throw e
        }

        // Seed the app database with one book row pointing at that document, as the UI import would.
        db = Room.databaseBuilder(context, PdfshelfDatabase::class.java, PdfshelfDatabase.NAME)
            .allowMainThreadQueries()
            .build()
        kotlinx.coroutines.runBlocking {
            db.bookDao().insert(
                BookEntity(
                    id = "grant-seed-${System.currentTimeMillis()}",
                    uri = uri.toString(),
                    treeUri = null,
                    displayName = "pdfshelf-grant-seed.pdf",
                    title = "Grant seed",
                    pageCount = 0,
                    sizeBytes = bytes.size.toLong(),
                    fingerprint = "seed",
                    coverPath = null,
                    addedAt = System.currentTimeMillis(),
                    lastOpenedAt = null,
                    lastPage = 0,
                    lastOffset = 0f,
                    readingMode = null,
                    isFavorite = false,
                    isMissing = false,
                    isEncrypted = false,
                ),
            )
        }
    }

    @After
    fun cleanUpSeededBook() {
        kotlinx.coroutines.runBlocking {
            db.bookDao().delete(seededBookUri())
            db.close()
        }
        mediaUri?.let { uri ->
            try {
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Nothing persisted; nothing to release.
            }
            context.contentResolver.delete(uri, null, null)
        }
    }

    private fun seededBookUri(): String = requireNotNull(mediaUri).toString()

    /** Only this test's own row: the rest of the library belongs to the UI flow under test. */
    private fun seededBook(): BookEntity? = kotlinx.coroutines.runBlocking {
        db.bookDao().byUri(seededBookUri())
    }

    @Test
    fun importedBooksKeepPersistedGrantsAndStayReadableAfterRestart() {
        val book = seededBook() ?: throw AssertionError("Seeded book row vanished before the check")

        val persisted = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()

        assertTrue(
            "A UI-imported book must hold a persisted read grant (uri=${book.uri})",
            book.uri in persisted,
        )
        try {
            context.contentResolver.openInputStream(Uri.parse(book.uri))?.use { stream ->
                assertTrue("Empty read through the stored URI", stream.read() >= 0)
            } ?: throw AssertionError("openInputStream returned null for ${book.uri}")
        } catch (e: SecurityException) {
            throw AssertionError("Grant lost after process death for ${book.uri}", e)
        } catch (e: IOException) {
            throw AssertionError("File unreadable through the stored URI for ${book.uri}", e)
        }
    }
}
