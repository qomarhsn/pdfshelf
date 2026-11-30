package com.qomarhsn.pdfshelf.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Tag uniqueness is case-insensitive (COLLATE NOCASE); deleting a book cascades
 * its book_tag rows but never the tags themselves.
 */
class TagDaoTest {

    private lateinit var db: PdfshelfDatabase
    private val tagDao get() = db.tagDao()
    private val bookDao get() = db.bookDao()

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

    private fun tag(id: String, name: String) = TagEntity(id = id, name = name)

    private fun book(id: String) = BookEntity(
        id = id,
        uri = "content://example/$id.pdf",
        treeUri = null,
        displayName = "$id.pdf",
        title = id,
        pageCount = 1,
        sizeBytes = 10L,
        fingerprint = "fp-$id",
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

    @Test
    fun insertingDifferentCaseDuplicatesIsRejected() = runBlocking {
        assertEquals(1, tagDao.insert(tag("t1", "Fiction")))

        assertEquals(-1, tagDao.insert(tag("t2", "fiction")))

        assertEquals(1, tagDao.observeAll().first().size)
    }

    @Test
    fun byNameMatchesCaseInsensitively() = runBlocking {
        tagDao.insert(tag("t1", "Fiction"))

        assertEquals("t1", tagDao.byName("FICTION")?.id)
        assertNull(tagDao.byName("Nonfiction"))
    }

    @Test
    fun observeAllIsSortedCaseInsensitively() = runBlocking {
        tagDao.insert(tag("t1", "zeta"))
        tagDao.insert(tag("t2", "Alpha"))
        tagDao.insert(tag("t3", "mid"))

        val names = tagDao.observeAll().first().map { it.name }

        assertEquals(listOf("Alpha", "mid", "zeta"), names)
    }

    @Test
    fun deletingBookCascadesJoinButKeepsTag() = runBlocking {
        bookDao.insert(book("bk"))
        tagDao.insert(tag("t1", "Fiction"))
        tagDao.addToBook(BookTagEntity(bookId = "bk", tagId = "t1"))

        bookDao.delete("bk")

        assertEquals(0, tagDao.observeTagsForBook("bk").first().size)
        assertNotNull(tagDao.byName("Fiction"))
    }

    @Test
    fun removeFromBookDropsTheSinglePair() = runBlocking {
        bookDao.insert(book("bk"))
        tagDao.insert(tag("t1", "Fiction"))
        tagDao.insert(tag("t2", "Essays"))
        tagDao.addToBook(BookTagEntity("bk", "t1"))
        tagDao.addToBook(BookTagEntity("bk", "t2"))

        tagDao.removeFromBook("bk", "t1")

        assertEquals(listOf("Essays"), tagDao.observeTagsForBook("bk").first().map { it.name })
    }

    @Test
    fun renameChangesDisplayName() = runBlocking {
        tagDao.insert(tag("t1", "Old"))

        tagDao.rename("t1", "New")

        assertEquals("New", tagDao.byName("new")!!.name)
    }
}
