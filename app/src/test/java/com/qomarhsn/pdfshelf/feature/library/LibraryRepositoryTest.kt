package com.qomarhsn.pdfshelf.feature.library

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.database.BookDao
import com.qomarhsn.pdfshelf.core.database.FakeBookDao
import com.qomarhsn.pdfshelf.core.database.FakeCategoryDao
import com.qomarhsn.pdfshelf.core.database.FakeDb
import com.qomarhsn.pdfshelf.core.database.FakeTagDao
import com.qomarhsn.pdfshelf.core.saf.SafFileMeta
import com.qomarhsn.pdfshelf.core.saf.SafGateway
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class ProbeSaf : SafGateway {
    val readableNow = mutableMapOf<String, Boolean>()

    override fun persistPermission(uri: String) = Unit

    override suspend fun fileMeta(uri: String): SafFileMeta? = null

    override suspend fun isReadable(uri: String): Boolean = readableNow[uri] ?: false

    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = null
}

/** Spy around the fake DAO that records missing-flag writes without applying them. */
private class MissingWriteRecorder(db: FakeDb) : BookDao by FakeBookDao(db) {
    val setMissingCalls = mutableListOf<Pair<String, Boolean>>()

    override suspend fun setMissing(id: String, missing: Boolean) {
        setMissingCalls += id to missing
    }
}

class MissingScannerTest {

    private val db = FakeDb()
    private val saf = ProbeSaf()

    private fun repository(booksDao: BookDao = FakeBookDao(db)) = LibraryRepository(
        booksDao,
        FakeCategoryDao(db),
        FakeTagDao(db),
        NoopCoverStore,
    )

    private fun book(id: String, uri: String, isMissing: Boolean = false) =
        db.newBook(id, uri = uri, isMissing = isMissing).also { db.books[id] = it }

    @Test
    fun `unreadable book is flagged missing`() = runTest {
        val stored = book("a", "content://x/a.pdf")
        saf.readableNow[stored.uri] = false

        val nowMissing = MissingScanner(saf, repository()).check(stored)

        assertTrue(nowMissing)
        assertTrue(db.books.getValue("a").isMissing)
    }

    @Test
    fun `readable book stays present`() = runTest {
        val stored = book("a", "content://x/a.pdf")
        saf.readableNow[stored.uri] = true

        val nowMissing = MissingScanner(saf, repository()).check(stored)

        assertFalse(nowMissing)
        assertFalse(db.books.getValue("a").isMissing)
    }

    @Test
    fun `a missing book that came back is restored`() = runTest {
        val stored = book("a", "content://x/a.pdf", isMissing = true)
        saf.readableNow[stored.uri] = true

        val nowMissing = MissingScanner(saf, repository()).check(stored)

        assertFalse(nowMissing)
        assertFalse(db.books.getValue("a").isMissing)
    }

    @Test
    fun `no write happens when the state did not change`() = runTest {
        val stored = book("a", "content://x/a.pdf", isMissing = true)
        saf.readableNow[stored.uri] = false
        val recorder = MissingWriteRecorder(db)

        val nowMissing = MissingScanner(saf, repository(recorder)).check(stored)

        assertTrue(nowMissing)
        assertTrue(recorder.setMissingCalls.isEmpty())
        assertTrue(db.books.getValue("a").isMissing) // untouched
    }

    @Test
    fun `unresolvable uri counts as missing`() = runTest {
        val stored = book("a", "content://x/vanished.pdf")

        val nowMissing = MissingScanner(saf, repository()).check(stored)

        assertTrue(nowMissing)
    }

    @Test
    fun `scanAll counts marked and restored books`() = runTest {
        book("gone", "content://x/gone.pdf")
        book("back", "content://x/back.pdf", isMissing = true)
        book("stable", "content://x/stable.pdf")
        saf.readableNow["content://x/gone.pdf"] = false
        saf.readableNow["content://x/back.pdf"] = true
        saf.readableNow["content://x/stable.pdf"] = true

        val summary = MissingScanner(saf, repository()).scanAll()

        assertEquals(MissingScanSummary(checked = 3, markedMissing = 1, restored = 1), summary)
        assertTrue(db.books.getValue("gone").isMissing)
        assertFalse(db.books.getValue("back").isMissing)
        assertFalse(db.books.getValue("stable").isMissing)
    }

    @Test
    fun `an empty library scans to zeros`() = runTest {
        assertEquals(MissingScanSummary(0, 0, 0), MissingScanner(saf, repository()).scanAll())
    }
}

/** Cover store that records nothing; scanner tests never touch covers. */
private object NoopCoverStore : com.qomarhsn.pdfshelf.core.pdf.CoverStore {
    override fun save(bookId: String, cover: Bitmap): String? = null
    override fun load(path: String): Bitmap? = null
    override fun delete(bookId: String) = Unit
}

class LibraryRepositoryTagTest {

    private val db = FakeDb()
    private val repo = LibraryRepository(
        FakeBookDao(db),
        FakeCategoryDao(db),
        FakeTagDao(db),
        NoopCoverStore,
    )

    @Test
    fun `addTag creates the tag once and links it`() = runTest {
        db.books["bk"] = db.newBook("bk")

        val tag = repo.addTag("bk", " Philosophy ")
        repo.addTag("bk", "philosophy") // same name, different case

        assertEquals(1, db.tags.size)
        assertEquals(tag?.name, db.tags.values.single().name)
        assertEquals(1, db.bookTags.size)
    }

    @Test
    fun `blank tag names are ignored`() = runTest {
        db.books["bk"] = db.newBook("bk")

        assertNull(repo.addTag("bk", "   "))

        assertTrue(db.tags.isEmpty())
        assertTrue(db.bookTags.isEmpty())
    }

    @Test
    fun `removeTag drops only that link`() = runTest {
        db.books["bk"] = db.newBook("bk")
        val tag1 = repo.addTag("bk", "one")!!
        val tag2 = repo.addTag("bk", "two")!!

        repo.removeTag("bk", tag1.id)

        assertTrue(db.bookTags.contains(com.qomarhsn.pdfshelf.core.database.BookTagEntity("bk", tag2.id)))
        assertFalse(db.bookTags.contains(com.qomarhsn.pdfshelf.core.database.BookTagEntity("bk", tag1.id)))
        assertTrue(db.tags.containsKey(tag1.id)) // the tag itself survives for other books
    }

    @Test
    fun `renameTag trims the name`() = runTest {
        db.books["bk"] = db.newBook("bk")
        val tag = repo.addTag("bk", "old")!!

        repo.renameTag(tag.id, "  new  ")

        assertEquals("new", db.tags.getValue(tag.id).name)
    }

    @Test
    fun `remove deletes the book row and its cached cover`() = runTest {
        val covers = RecordingCoverStore()
        val repoWithCovers = LibraryRepository(
            FakeBookDao(db),
            FakeCategoryDao(db),
            FakeTagDao(db),
            covers,
        )
        db.books["bk"] = db.newBook("bk")
        db.categories["c"] = db.newCategory("c")
        repoWithCovers.addToCategory("bk", "c")

        repoWithCovers.remove("bk")

        assertNull(db.books["bk"])
        assertTrue(db.bookCategories.none { it.bookId == "bk" })
        assertEquals(listOf("bk"), covers.deleted)
    }

    @Test
    fun `remove deletes the crop cache and clears the enabled flag`() = runTest {
        val crops = com.qomarhsn.pdfshelf.core.pdf.crop.CropCache(
            java.nio.file.Files.createTempDirectory("crop-cleanup").toFile(),
        )
        val settings = com.qomarhsn.pdfshelf.core.datastore.SettingsRepository(
            androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                produceFile = {
                    java.io.File(
                        java.nio.file.Files.createTempDirectory("crop-set").toFile(),
                        "t.preferences_pb",
                    )
                },
            ),
        )
        val repoWithCrops = LibraryRepository(
            FakeBookDao(db),
            FakeCategoryDao(db),
            FakeTagDao(db),
            NoopCoverStore,
            crops = crops,
            settings = settings,
        )
        db.books["bk"] = db.newBook("bk")
        crops.save("bk", com.qomarhsn.pdfshelf.core.pdf.crop.CropBookDto("fp", 1, null, emptyList()))
        settings.setCropEnabled("bk", true)

        repoWithCrops.remove("bk")

        assertNull(crops.load("bk", "fp"))
        assertTrue(settings.cropBooks.first().isEmpty())
    }

    @Test
    fun `setTitle trims and favorite toggles`() = runTest {
        db.books["bk"] = db.newBook("bk")

        repo.setTitle("bk", "  Renamed  ")
        repo.setFavorite("bk", true)

        assertEquals("Renamed", db.books.getValue("bk").title)
        assertTrue(db.books.getValue("bk").isFavorite)
    }
}

private class RecordingCoverStore : com.qomarhsn.pdfshelf.core.pdf.CoverStore {
    val deleted = mutableListOf<String>()
    override fun save(bookId: String, cover: Bitmap): String? = null
    override fun load(path: String): Bitmap? = null
    override fun delete(bookId: String) {
        deleted += bookId
    }
}
