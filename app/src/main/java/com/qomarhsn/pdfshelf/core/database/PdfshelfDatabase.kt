package com.qomarhsn.pdfshelf.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * The single Room database. Schema JSON is exported to app/schemas and committed;
 * migration tests arrive with M8 (see .plan/ARCHITECTURE.md).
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
    }
}
