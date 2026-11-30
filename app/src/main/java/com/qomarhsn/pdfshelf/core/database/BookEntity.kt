package com.qomarhsn.pdfshelf.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A linked (never copied) PDF known to the library. IDs are UUID strings so a
 * backup/restore can merge across devices (see .plan/ARCHITECTURE.md, Data).
 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    /** SAF content URI of the PDF file itself. */
    val uri: String,
    /** Tree URI when the book arrived via a folder scan; relink target for folder imports. */
    val treeUri: String?,
    /** File name as picked. */
    val displayName: String,
    /** Metadata title, falls back to [displayName]. */
    val title: String,
    val pageCount: Int,
    val sizeBytes: Long,
    /** Size + SHA-256 of the first 64 KB; stable across moves, used for duplicate and relink checks. */
    val fingerprint: String,
    /** Path of the cached cover bitmap, null until generated. */
    val coverPath: String?,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val lastPage: Int,
    /** Scroll offset within [lastPage] (0..1) for the continuous reader. */
    val lastOffset: Float,
    /** Per-book override of the default reading mode ("CONTINUOUS" | "PAGED"), null = use default. */
    val readingMode: String?,
    val isFavorite: Boolean,
    /** The SAF URI no longer resolves; show muted cover + Relink. */
    val isMissing: Boolean,
    val isEncrypted: Boolean,
)
