package com.qomarhsn.pdfshelf.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * The single Room database. Schema JSON is exported to app/schemas and committed; migration
 * tests build old databases from it (PdfshelfDatabaseMigrationTest, see .plan/ARCHITECTURE.md).
 *
 * GOTCHA for every schema change: Room's exported JSON omits column collations, and `tags.name`
 * is `COLLATE NOCASE`. A migration that re-creates `tags` must write the collation by hand and
 * the migration test must run the case-insensitive uniqueness assertion (STATE.md, M1 decision).
 */
@Database(
    entities = [
        BookEntity::class,
        CategoryEntity::class,
        BookCategoryEntity::class,
        TagEntity::class,
        BookTagEntity::class,
        BookmarkEntity::class,
        HighlightEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class PdfshelfDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun categoryDao(): CategoryDao
    abstract fun tagDao(): TagDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightDao(): HighlightDao

    companion object {
        const val NAME = "pdfshelf.db"

        /**
         * Every migration, oldest first. The container opens the database with exactly this list,
         * and so does the migration test: a migration missing here would never run in production.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()
    }
}
