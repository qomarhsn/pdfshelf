package com.qomarhsn.pdfshelf.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A named page marker inside a book. */
@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId")],
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val page: Long,
    val label: String?,
    val createdAt: Long,
)

/** A saved text selection: normalized rects of the unrotated page (0..1) plus context. */
@Entity(
    tableName = "highlights",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId")],
)
data class HighlightEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val page: Long,
    /** Index into the app's fixed highlight palette. */
    val colorIndex: Int,
    /** JSON array of {l,t,r,b} normalized rects (kotlinx.serialization). */
    val rectsJson: String,
    /** First words of the selection, for the highlights list. */
    val textSnippet: String,
    val note: String?,
    val createdAt: Long,
)
