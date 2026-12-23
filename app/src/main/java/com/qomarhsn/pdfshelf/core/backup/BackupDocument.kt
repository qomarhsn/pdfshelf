package com.qomarhsn.pdfshelf.core.backup

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import kotlinx.serialization.Serializable

/**
 * The JSON backup document (.plan/ARCHITECTURE.md, Backup JSON). Device-local data is left
 * out on purpose: the cached cover path and the transient missing flag are recomputed on
 * import, so a backup made on one device restores on another.
 */
@Serializable
data class BackupDocument(
    val schemaVersion: Int,
    val app: String,
    val exportedAt: Long = 0L,
    val categories: List<BackupCategory> = emptyList(),
    val books: List<BackupBook> = emptyList(),
    val bookCategories: List<BackupBookCategory> = emptyList(),
    val tags: List<BackupTag> = emptyList(),
    val bookTags: List<BackupBookTag> = emptyList(),
    val bookmarks: List<BackupBookmark> = emptyList(),
    val highlights: List<BackupHighlight> = emptyList(),
    val settings: BackupSettings? = null,
)

@Serializable
data class BackupCategory(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val sortOrder: Int = 0,
    val colorArgb: Int? = null,
    val icon: String? = null,
    val createdAt: Long = 0L,
) {
    fun toEntity() = CategoryEntity(
        id = id,
        name = name,
        parentId = parentId,
        sortOrder = sortOrder,
        colorArgb = colorArgb,
        icon = icon,
        createdAt = createdAt,
    )
}

@Serializable
data class BackupBook(
    val id: String,
    val uri: String,
    val treeUri: String? = null,
    val displayName: String,
    val title: String,
    val pageCount: Int = 0,
    val sizeBytes: Long = 0L,
    val fingerprint: String = "",
    val addedAt: Long = 0L,
    val lastOpenedAt: Long? = null,
    val lastPage: Int = 0,
    val lastOffset: Float = 0f,
    val readingMode: String? = null,
    val isFavorite: Boolean = false,
    val isEncrypted: Boolean = false,
) {
    /** [coverPath] and [isMissing] are local state: no cover file travels in the backup. */
    fun toEntity(coverPath: String? = null, isMissing: Boolean = false) = BookEntity(
        id = id,
        uri = uri,
        treeUri = treeUri,
        displayName = displayName,
        title = title,
        pageCount = pageCount,
        sizeBytes = sizeBytes,
        fingerprint = fingerprint,
        coverPath = coverPath,
        addedAt = addedAt,
        lastOpenedAt = lastOpenedAt,
        lastPage = lastPage,
        lastOffset = lastOffset,
        readingMode = readingMode,
        isFavorite = isFavorite,
        isMissing = isMissing,
        isEncrypted = isEncrypted,
    )
}

@Serializable
data class BackupBookCategory(val bookId: String, val categoryId: String)

@Serializable
data class BackupTag(val id: String, val name: String) {
    fun toEntity() = TagEntity(id = id, name = name)
}

@Serializable
data class BackupBookTag(val bookId: String, val tagId: String)

@Serializable
data class BackupBookmark(
    val id: String,
    val bookId: String,
    val page: Long,
    val label: String? = null,
    val createdAt: Long = 0L,
) {
    fun toEntity() = BookmarkEntity(
        id = id,
        bookId = bookId,
        page = page,
        label = label,
        createdAt = createdAt,
    )
}

@Serializable
data class BackupHighlight(
    val id: String,
    val bookId: String,
    val page: Long,
    val colorIndex: Int,
    val rectsJson: String,
    val textSnippet: String,
    val note: String? = null,
    val createdAt: Long = 0L,
) {
    fun toEntity() = HighlightEntity(
        id = id,
        bookId = bookId,
        page = page,
        colorIndex = colorIndex,
        rectsJson = rectsJson,
        textSnippet = textSnippet,
        note = note,
        createdAt = createdAt,
    )
}

/** Settings travel as enum names so a newer or older build can fall back to its defaults. */
@Serializable
data class BackupSettings(
    val themeMode: String = "SYSTEM",
    val amoled: Boolean = false,
    val dynamicColor: Boolean = true,
    val libraryViewMode: String = "GRID",
    val defaultReadingMode: String = "CONTINUOUS",
    val librarySort: String = "ADDED_DESC",
    val keepScreenOn: Boolean = false,
    val cropMarginsByDefault: Boolean = false,
)

/** Entity to backup row: shared by export and the round-trip tests. */
fun BookEntity.toBackup() = BackupBook(
    id = id,
    uri = uri,
    treeUri = treeUri,
    displayName = displayName,
    title = title,
    pageCount = pageCount,
    sizeBytes = sizeBytes,
    fingerprint = fingerprint,
    addedAt = addedAt,
    lastOpenedAt = lastOpenedAt,
    lastPage = lastPage,
    lastOffset = lastOffset,
    readingMode = readingMode,
    isFavorite = isFavorite,
    isEncrypted = isEncrypted,
)

fun CategoryEntity.toBackup() = BackupCategory(
    id = id,
    name = name,
    parentId = parentId,
    sortOrder = sortOrder,
    colorArgb = colorArgb,
    icon = icon,
    createdAt = createdAt,
)

fun TagEntity.toBackup() = BackupTag(id = id, name = name)

fun BookmarkEntity.toBackup() = BackupBookmark(
    id = id,
    bookId = bookId,
    page = page,
    label = label,
    createdAt = createdAt,
)

fun HighlightEntity.toBackup() = BackupHighlight(
    id = id,
    bookId = bookId,
    page = page,
    colorIndex = colorIndex,
    rectsJson = rectsJson,
    textSnippet = textSnippet,
    note = note,
    createdAt = createdAt,
)
