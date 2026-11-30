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
 * Book DAO behaviour against an in-memory database on the device.
 */
class BookDaoTest {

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
        title: String = "Title $id",
        addedAt: Long = 1_000L,
        lastOpenedAt: Long? = null,
        fingerprint: String = "fp-$id",
    ) = BookEntity(
        id = id,
        uri = "content://example/$id.pdf",
        treeUri = null,
        displayName = "$id.pdf",
        title = title,
        pageCount = 42,
        sizeBytes = 1_234L,
        fingerprint = fingerprint,
        coverPath = null,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        lastPage = 0,
        lastOffset = 0f,
        readingMode = null,
        isFavorite = false,
        isMissing = false,
        isEncrypted = false,
    )

    @Test
    fun insertThenByIdRoundTripsEveryField() = runBlocking {
        val b = book("b1", lastOpenedAt = 5_000L).copy(
            treeUri = "content://tree",
            coverPath = "/covers/b1.png",
            lastPage = 7,
            lastOffset = 0.25f,
            readingMode = "PAGED",
            isFavorite = true,
            isMissing = true,
            isEncrypted = true,
        )

        dao.insert(b)

        assertEquals(b, dao.byId("b1"))
    }

    @Test
    fun byIdReturnsNullForUnknownId() = runBlocking {
        assertNull(dao.byId("missing"))
    }

    @Test
    fun observeAllOrdersByAddedAtDescending() = runBlocking {
        dao.insert(book("old", addedAt = 100L))
        dao.insert(book("new", addedAt = 900L))
        dao.insert(book("mid", addedAt = 500L))

        val ids = dao.observeAll().first().map { it.id }

        assertEquals(listOf("new", "mid", "old"), ids)
    }

    @Test
    fun setReadingPositionUpdatesOnlyPositionColumns() = runBlocking {
        val b = book("b1")
        dao.insert(b)

        dao.setReadingPosition("b1", page = 12, offset = 0.5f)

        val stored = dao.byId("b1")!!
        assertEquals(12, stored.lastPage)
        assertEquals(0.5f, stored.lastOffset)
        // untouched columns
        assertEquals(b.title, stored.title)
        assertEquals(b.addedAt, stored.addedAt)
    }

    @Test
    fun touchOpenedSetsLastOpenedAt() = runBlocking {
        dao.insert(book("b1"))

        dao.touchOpened("b1", at = 7_777L)

        assertEquals(7_777L, dao.byId("b1")!!.lastOpenedAt)
    }

    @Test
    fun observeRecentlyOpenedFiltersAndLimits() = runBlocking {
        dao.insert(book("a", lastOpenedAt = 10L))
        dao.insert(book("b", lastOpenedAt = 30L))
        dao.insert(book("c", lastOpenedAt = 20L))
        dao.insert(book("never", lastOpenedAt = null))

        val ids = dao.observeRecentlyOpened(limit = 2).first().map { it.id }

        assertEquals(listOf("b", "c"), ids)
    }

    @Test
    fun setMissingTogglesFlag() = runBlocking {
        dao.insert(book("b1"))

        dao.setMissing("b1", missing = true)
        assertTrue(dao.byId("b1")!!.isMissing)

        dao.setMissing("b1", missing = false)
        assertFalse(dao.byId("b1")!!.isMissing)
    }

    @Test
    fun existsWithFingerprintDetectsDuplicates() = runBlocking {
        dao.insert(book("b1", fingerprint = "sha-x"))

        assertTrue(dao.existsWithFingerprint("sha-x"))
        assertFalse(dao.existsWithFingerprint("sha-other"))
    }

    @Test
    fun deleteRemovesTheRow() = runBlocking {
        dao.insert(book("b1"))

        dao.delete("b1")

        assertNull(dao.byId("b1"))
    }
}
