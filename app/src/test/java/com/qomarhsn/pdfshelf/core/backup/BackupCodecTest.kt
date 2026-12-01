package com.qomarhsn.pdfshelf.core.backup

import com.qomarhsn.pdfshelf.core.database.BookEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    private fun sampleBook(id: String = "b1", fingerprint: String = "8:abc") = BackupBook(
        id = id,
        uri = "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fa.pdf",
        displayName = "a.pdf",
        title = "A",
        pageCount = 12,
        sizeBytes = 8,
        fingerprint = fingerprint,
        addedAt = 100,
        lastOpenedAt = 200,
        lastPage = 3,
        lastOffset = 0.4f,
        isFavorite = true,
    )

    private fun sample() = BackupDocument(
        schemaVersion = BackupCodec.SCHEMA_VERSION,
        app = BackupCodec.APP_MARKER,
        exportedAt = 1_000,
        categories = listOf(
            BackupCategory(id = "c-root", name = "Root"),
            BackupCategory(id = "c-child", name = "Child", parentId = "c-root", sortOrder = 2),
        ),
        books = listOf(sampleBook()),
        bookCategories = listOf(BackupBookCategory("b1", "c-child")),
        tags = listOf(BackupTag("t1", "read-again")),
        bookTags = listOf(BackupBookTag("b1", "t1")),
        bookmarks = listOf(BackupBookmark("m1", "b1", page = 5, label = "Start", createdAt = 50)),
        highlights = listOf(
            BackupHighlight(
                id = "h1",
                bookId = "b1",
                page = 5,
                colorIndex = 2,
                rectsJson = """[{"l":0.1,"t":0.2,"r":0.3,"b":0.4}]""",
                textSnippet = "the quick",
                note = "keep",
                createdAt = 60,
            ),
        ),
        settings = BackupSettings(themeMode = "DARK", amoled = true, keepScreenOn = true),
    )

    @Test
    fun `a backup round trips through json`() {
        val original = sample()
        val read = BackupCodec.decode(BackupCodec.encode(original))
        assertTrue("expected Ok, got $read", read is BackupRead.Ok)
        assertEquals(original, (read as BackupRead.Ok).document)
    }

    @Test
    fun `unknown keys from a newer build are ignored`() {
        val text = BackupCodec.encode(sample())
            .replaceFirst("{\"schemaVersion\"", "{\"somethingNew\":{\"a\":1},\"schemaVersion\"")
        val read = BackupCodec.decode(text)
        assertTrue(read is BackupRead.Ok)
    }

    @Test
    fun `corrupt text is not json`() {
        assertEquals(BackupRead.NotJson, BackupCodec.decode("not json at all {"))
        assertEquals(BackupRead.Empty, BackupCodec.decode("   "))
    }

    /**
     * M8: a hand-crafted backup with absurd nesting must be refused as a file, never overflow the
     * stack inside the JSON tree reader. The backup format is four levels deep; anything past
     * [BackupCodec.MAX_NESTING] is not ours.
     */
    @Test
    fun `absurdly nested json is refused without a stack overflow`() {
        val deep = """{"schemaVersion":1,"app":"pdfshelf","books":[""" + "[".repeat(200_000) + "]".repeat(200_000) + "]}"
        assertEquals(BackupRead.NotABackup, BackupCodec.decode(deep))
        val deepUnknown = """{"schemaVersion":1,"app":"pdfshelf","x":${"[".repeat(5_000)}${"]".repeat(5_000)}}"""
        assertEquals(BackupRead.NotABackup, BackupCodec.decode(deepUnknown))
        // A normal backup is nowhere near the limit.
        assertTrue(BackupCodec.decode(BackupCodec.encode(sample())) is BackupRead.Ok)
    }

    @Test
    fun `nesting depth is counted outside strings and escaped quotes`() {
        assertEquals(0, BackupCodec.nestingDepth(""))
        assertEquals(2, BackupCodec.nestingDepth("""{"a":{"b":1}}"""))
        assertEquals(1, BackupCodec.nestingDepth("""{"a":"[[[[["}"""))
        assertEquals(2, BackupCodec.nestingDepth("""{"a":"x\"[","b":{"c":"}}"}}"""))
    }

    @Test
    fun `a json document that is not a backup is refused`() {
        assertEquals(BackupRead.NotABackup, BackupCodec.decode("""{"hello":"world"}"""))
        assertEquals(BackupRead.NotABackup, BackupCodec.decode("""[1,2,3]"""))
        assertEquals(
            BackupRead.NotABackup,
            BackupCodec.decode("""{"schemaVersion":1,"app":"other-app"}"""),
        )
    }

    @Test
    fun `a newer schema version is refused instead of guessed at`() {
        val text = BackupCodec.encode(sample()).replaceFirst("\"schemaVersion\":1", "\"schemaVersion\":99")
        assertEquals(BackupRead.NewerVersion(99), BackupCodec.decode(text))
    }

    @Test
    fun `dangling references are dropped and duplicates collapse`() {
        val messy = sample().copy(
            bookCategories = listOf(
                BackupBookCategory("b1", "c-child"),
                BackupBookCategory("b1", "c-child"),
                BackupBookCategory("b1", "missing-category"),
                BackupBookCategory("missing-book", "c-root"),
            ),
            bookTags = listOf(BackupBookTag("b1", "t1"), BackupBookTag("b1", "nope")),
            bookmarks = listOf(
                BackupBookmark("m1", "b1", page = 5),
                BackupBookmark("m1", "b1", page = 5),
                BackupBookmark("m2", "ghost", page = 1),
                BackupBookmark("m3", "b1", page = -4),
            ),
            highlights = listOf(
                BackupHighlight("h1", "b1", 1, 0, "[]", "x"),
                BackupHighlight("h2", "ghost", 1, 0, "[]", "y"),
            ),
            categories = listOf(
                BackupCategory("c-root", "Root"),
                BackupCategory("c-child", "Child", parentId = "c-root"),
                BackupCategory("c-orphan", "Orphan", parentId = "deleted"),
                BackupCategory("c-root", "Duplicate root"),
            ),
            tags = listOf(BackupTag("t1", "read-again"), BackupTag("t2", "READ-Again")),
        )
        val read = BackupCodec.decode(BackupCodec.encode(messy)) as BackupRead.Ok
        val doc = read.document

        // Parents come first so a restore can insert down the list under foreign keys.
        assertEquals(setOf("c-root", "c-child", "c-orphan"), doc.categories.map { it.id }.toSet())
        assertEquals("c-root", doc.categories.first().id)
        assertNull("unknown parent becomes a root", doc.categories.first { it.id == "c-orphan" }.parentId)
        assertEquals(1, doc.bookCategories.size)
        assertEquals(1, doc.bookTags.size)
        assertEquals(listOf("m1"), doc.bookmarks.map { it.id })
        assertEquals(listOf("h1"), doc.highlights.map { it.id })
        assertEquals(1, doc.tags.size)
    }

    @Test
    fun `a category cycle is cut so the tree can be inserted`() {
        val cyclic = sample().copy(
            categories = listOf(
                BackupCategory("a", "A", parentId = "b"),
                BackupCategory("b", "B", parentId = "a"),
                BackupCategory("c", "C", parentId = "a"),
            ),
        )
        val doc = (BackupCodec.decode(BackupCodec.encode(cyclic)) as BackupRead.Ok).document
        val parentById = doc.categories.associate { it.id to it.parentId }
        // No node may reach itself by walking parents.
        parentById.keys.forEach { start ->
            var walk = parentById[start]
            val seen = mutableSetOf(start)
            while (walk != null) {
                assertTrue("cycle through $start", seen.add(walk))
                walk = parentById[walk]
            }
        }
        assertEquals(listOf("a", "b", "c"), doc.categories.map { it.id }.sorted())
        // Whatever node closes the cycle becomes a root, so it comes first.
        assertEquals("a", doc.categories.first().id)
    }

    @Test
    fun `settings enum names fall back instead of failing`() {
        val doc = sample().copy(settings = BackupSettings(themeMode = "SOLAR", libraryViewMode = "TRIPTYCH"))
        val read = BackupCodec.decode(BackupCodec.encode(doc)) as BackupRead.Ok
        assertEquals("SOLAR", read.document.settings?.themeMode)
    }

    @Test
    fun `a book keeps its identity fields but never a cover path`() {
        val entity: BookEntity = sampleBook().toEntity()
        assertEquals(null, entity.coverPath)
        assertEquals(false, entity.isMissing)
        assertEquals("b1", entity.id)
        assertEquals(0.4f, entity.lastOffset, 0.0001f)
    }
}
