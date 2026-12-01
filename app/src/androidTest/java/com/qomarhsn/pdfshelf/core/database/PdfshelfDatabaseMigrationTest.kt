package com.qomarhsn.pdfshelf.core.database

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Room schema and migration infrastructure on device (M8, ARCHITECTURE Data: "migration tests from
 * v1 onward"). The database is at version 1, so there is no migration to run yet; what is pinned
 * here is everything a v2 migration test will rely on:
 *
 *  - the exported schema `app/schemas/.../1.json` is complete enough for [MigrationTestHelper] to
 *    build a v1 database that the current entities open without an identity-hash complaint;
 *  - the one thing that JSON cannot carry: `tags.name` is `COLLATE NOCASE` in the entity, which
 *    Room's export omits (M1 finding). A migration that recreates `tags` must add the collation by
 *    hand, and [assertTagNamesCaseInsensitive] is the assertion to run on the migrated database.
 */
@RunWith(AndroidJUnit4::class)
class PdfshelfDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PdfshelfDatabase::class.java,
    )

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun theExportedSchemaBuildsADatabaseTheCurrentEntitiesOpen() = runBlocking {
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL(
                "INSERT INTO books (id, uri, treeUri, displayName, title, pageCount, sizeBytes, fingerprint, coverPath, " +
                    "addedAt, lastOpenedAt, lastPage, lastOffset, readingMode, isFavorite, isMissing, isEncrypted) " +
                    "VALUES ('b1', 'content://x/1.pdf', NULL, 'one.pdf', 'One', 3, 100, '100:abc', NULL, 1, NULL, 0, 0.0, " +
                    "NULL, 0, 0, 0)",
            )
            execSQL("INSERT INTO tags (id, name) VALUES ('t1', 'classic')")
            execSQL("INSERT INTO book_tag (bookId, tagId) VALUES ('b1', 't1')")
            close()
        }

        // Opening with Room validates the identity hash the helper wrote from the JSON against the
        // hash of the current entities; a stale or hand-edited schema file fails right here.
        val db = Room
            .databaseBuilder(context, PdfshelfDatabase::class.java, TEST_DB)
            .addMigrations(*PdfshelfDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("One", db.bookDao().byId("b1")?.title)
            assertEquals("classic", db.tagDao().byName("classic")?.name)
            assertEquals("classic", db.tagDao().byName("CLASSIC")?.name)
        } finally {
            db.close()
        }
    }

    @Test
    fun theRuntimeSchemaKeepsTagNamesCaseInsensitive() {
        val db = Room.inMemoryDatabaseBuilder(context, PdfshelfDatabase::class.java).allowMainThreadQueries().build()
        try {
            val sql = tagsDdl(db.openHelper.readableDatabase)
            assertTrue("tags DDL: $sql", sql.contains("COLLATE NOCASE"))
            assertTagNamesCaseInsensitive(db.openHelper.writableDatabase)
        } finally {
            db.close()
        }
    }

    /**
     * The documented gap (STATE.md, M1 decision): a v1 database built from the exported JSON has a
     * case-SENSITIVE tags index, so a migration that re-creates `tags` from that JSON's createSql
     * would silently lose the NOCASE uniqueness the app relies on. When this test fails, Room has
     * started exporting collations and the hand-written rule can go.
     */
    @Test
    fun theExportedJsonOmitsTheTagCollationSoMigrationsMustCarryItByHand() {
        val jsonCreated = helper.createDatabase(TEST_DB, 1)
        try {
            val sql = tagsDdl(jsonCreated)
            assertFalse("Room now exports collations ($sql): retire the hand-written NOCASE rule", sql.contains("NOCASE"))
            jsonCreated.execSQL("INSERT INTO tags (id, name) VALUES ('t1', 'classic')")
            // Accepted here only because the JSON-built index is case-sensitive; the runtime schema rejects this.
            jsonCreated.execSQL("INSERT INTO tags (id, name) VALUES ('t2', 'Classic')")
            jsonCreated.query("SELECT COUNT(*) FROM tags").use { it.moveToFirst(); assertEquals(2, it.getInt(0)) }
        } finally {
            jsonCreated.close()
        }
    }

    /** The assertion every future migration test runs on the migrated database. */
    private fun assertTagNamesCaseInsensitive(db: SupportSQLiteDatabase) {
        db.execSQL("DELETE FROM tags")
        db.execSQL("INSERT INTO tags (id, name) VALUES ('n1', 'classic')")
        try {
            db.execSQL("INSERT INTO tags (id, name) VALUES ('n2', 'CLASSIC')")
            fail("tags.name must be unique case-insensitively")
        } catch (expected: SQLiteConstraintException) {
            // the NOCASE unique index did its job
        }
    }

    private fun tagsDdl(db: SupportSQLiteDatabase): String =
        db.query("SELECT sql FROM sqlite_master WHERE name = 'tags'").use { cursor ->
            assertTrue("tags table missing", cursor.moveToFirst())
            cursor.getString(0)
        }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}
