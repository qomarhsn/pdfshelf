package com.qomarhsn.pdfshelf.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * M2 additions to [BookDaoTest]: lookups used by import, duplicate detection and
 * missing scans, plus the favourite and title edits the library needs.
 */
class BookDaoLookupsTest {

    private lateinit var db: PdfshelfDatabase
    private val dao get() = db.bookDao()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PdfshelfDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun book(
        id: String,
        uri: String = "content://example/$id.pdf",
        fingerprint: String = "fp-$id",
        title: String = "Title $id",
    ) = BookEntity(
        id = id,
        uri = uri,
        treeUri = null,
        displayName = "$id.pdf",
        title = title,
        pageCount = 42,
        sizeBytes = 1_234L,
        fingerprint = fingerprint,
        coverPath = null,
        addedAt = 1_000L,
        lastOpenedAt = null,
        lastPage = 0,
        lastOffset = 0f,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = false,
    )

    @Test
    fun byUriFindsTheExactUriOnly() = runBlocking {
        dao.insert(book("b1", uri = "content://a/one.pdf"))
        dao.insert(book("b2", uri = "content://a/two.pdf"))

        assertEquals("b1", dao.byUri("content://a/one.pdf")?.id)
        assertNull(dao.byUri("content://a/missing.pdf"))
    }

    @Test
    fun byFingerprintReturnsTheFirstMatch() = runBlocking {
        dao.insert(book("b1", fingerprint = "123:abc"))
        dao.insert(book("b2", fingerprint = "123:abc"))

        assertEquals("b1", dao.byFingerprint("123:abc")?.id)
        assertNull(dao.byFingerprint("999:zzz"))
    }

    @Test
    fun allBooksReturnsEverythingWithoutOrderingAssumptions() = runBlocking {
        dao.insert(book("b1"))
        dao.insert(book("b2"))
        dao.insert(book("b3"))

        assertEquals(setOf("b1", "b2", "b3"), dao.allBooks().map { it.id }.toSet())
    }

    @Test
    fun setFavoriteFeedsObserveFavorites() = runBlocking {
        dao.insert(book("b1"))
        dao.insert(book("b2"))

        dao.setFavorite("b1", favorite = true)

        assertEquals(listOf("b1"), dao.observeFavorites().first().map { it.id })
        assertTrue(dao.byId("b1")!!.isFavorite)
        assertFalse(dao.byId("b2")!!.isFavorite)

        dao.setFavorite("b1", favorite = false)
        assertTrue(dao.observeFavorites().first().isEmpty())
    }

    @Test
    fun setTitleChangesOnlyTheTitle() = runBlocking {
        val original = book("b1")
        dao.insert(original)

        dao.setTitle("b1", "A Better Title")

        val stored = dao.byId("b1")!!
        assertEquals("A Better Title", stored.title)
        assertEquals(original.displayName, stored.displayName)
        assertEquals(original.fingerprint, stored.fingerprint)
    }

    @Test
    fun observeByIdEmitsUpdates() = runBlocking {
        dao.insert(book("b1"))

        assertEquals("Title b1", dao.observeById("b1").first()?.title)
        dao.setTitle("b1", "Renamed")
        assertEquals("Renamed", dao.observeById("b1").first()?.title)
    }
}
