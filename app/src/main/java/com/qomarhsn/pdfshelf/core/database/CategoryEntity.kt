package com.qomarhsn.pdfshelf.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A shelf. Categories nest through [parentId]; deleting a parent promotes its children
 * to roots (SET NULL), so no book ever becomes unreachable from the tree.
 */
@Entity(
    tableName = "categories",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("parentId")],
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String?,
    val sortOrder: Int,
    /** ARGB color for the shelf tile, null = theme default. */
    val colorArgb: Int?,
    /** Material Symbol name, null = none. */
    val icon: String?,
    val createdAt: Long,
)

/** Many-to-many: a book can sit on several shelves. */
@Entity(
    tableName = "book_category",
    primaryKeys = ["bookId", "categoryId"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("categoryId")],
)
data class BookCategoryEntity(
    val bookId: String,
    val categoryId: String,
)

/** A tag with case-insensitive unique name. */
@Entity(
    tableName = "tags",
    indices = [Index(value = ["name"], unique = true)],
)
data class TagEntity(
    @PrimaryKey val id: String,
    @androidx.room.ColumnInfo(name = "name", collate = androidx.room.ColumnInfo.NOCASE)
    val name: String,
)

/** Many-to-many: books and tags. */
@Entity(
    tableName = "book_tag",
    primaryKeys = ["bookId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tagId")],
)
data class BookTagEntity(
    val bookId: String,
    val tagId: String,
)
