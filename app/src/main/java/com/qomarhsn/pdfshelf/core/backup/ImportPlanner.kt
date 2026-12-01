package com.qomarhsn.pdfshelf.core.backup

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.BookmarkEntity
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.database.HighlightEntity
import com.qomarhsn.pdfshelf.core.database.TagEntity
import com.qomarhsn.pdfshelf.core.datastore.UserSettings
import java.util.UUID

/** How an import treats what is already in the library (PRD F10). */
enum class ImportMode {
    /** Keep the local library and add what the backup has that it lacks. */
    MERGE,

    /** Drop the local library rows and rebuild from the backup. */
    REPLACE,
}

/** Everything the planner needs to know about the local library. */
data class LocalLibrary(
    val books: List<BookEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightEntity> = emptyList(),
)

/**
 * One book to write. [probeUri] is true when the row comes from the backup and its URI has to
 * be tested on this device: an unreadable one becomes a placeholder with the Missing state and
 * the Relink action instead of a broken row.
 */
data class PlannedBook(
    val book: BookEntity,
    val probeUri: Boolean,
    val categoryIds: Set<String>,
    val tagIds: Set<String>,
    val bookmarks: List<BookmarkEntity>,
    val highlights: List<HighlightEntity>,
    val matched: Boolean,
)

data class ImportCounts(
    val booksAdded: Int = 0,
    val booksMatched: Int = 0,
    val categoriesAdded: Int = 0,
    val tagsAdded: Int = 0,
    val bookmarksAdded: Int = 0,
    val highlightsAdded: Int = 0,
)

/**
 * What a restore will do, worked out before anything is written. The executor applies this in
 * one transaction, so a corrupt or unsupported file can never leave a half-restored library.
 */
data class ImportPlan(
    val mode: ImportMode,
    val clearLibrary: Boolean,
    val categories: List<CategoryEntity>,
    val tags: List<TagEntity>,
    val books: List<PlannedBook>,
    val settings: UserSettings?,
    val counts: ImportCounts,
)

/**
 * Pure merge/replace planning (PRD F10): books are matched by id, then fingerprint, then
 * file name + size; shelves by id, then name under the same parent; tags by id, then name
 * (case-insensitive). Merging never overwrites local metadata (a rename or a newer reading
 * position on this device wins) and never duplicates rows when the same backup is imported
 * twice. Matching happens against the library as it was, so two backup shelves with the same
 * name stay two shelves.
 */
class ImportPlanner(
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {

    fun plan(backup: BackupDocument, local: LocalLibrary, mode: ImportMode): ImportPlan {
        // Decoding sanitises too; sanitise again so a plan built from a hand-made document is safe.
        val document = BackupSanitizer.sanitize(backup)
        return when (mode) {
            ImportMode.REPLACE -> replace(document)
            ImportMode.MERGE -> merge(document, local)
        }
    }

    private fun replace(document: BackupDocument): ImportPlan {
        val categoryIds = document.categories.mapTo(HashSet()) { it.id }
        val tagIds = document.tags.mapTo(HashSet()) { it.id }
        val bookCategories = document.bookCategories.groupBy { it.bookId }
        val bookTags = document.bookTags.groupBy { it.bookId }
        val bookmarks = document.bookmarks.groupBy { it.bookId }
        val highlights = document.highlights.groupBy { it.bookId }

        val books = document.books.map { row ->
            PlannedBook(
                book = row.toEntity(coverPath = null, isMissing = row.uri.isBlank()),
                probeUri = row.uri.isNotBlank(),
                categoryIds = bookCategories[row.id].orEmpty()
                    .mapNotNull { it.categoryId.takeIf(categoryIds::contains) }
                    .toSet(),
                tagIds = bookTags[row.id].orEmpty()
                    .mapNotNull { it.tagId.takeIf(tagIds::contains) }
                    .toSet(),
                bookmarks = bookmarks[row.id].orEmpty().map { it.toEntity() },
                highlights = highlights[row.id].orEmpty().map { it.toEntity() },
                matched = false,
            )
        }
        return ImportPlan(
            mode = ImportMode.REPLACE,
            clearLibrary = true,
            categories = document.categories.map { it.toEntity() },
            tags = document.tags.map { it.toEntity() },
            books = books,
            settings = document.settings?.toUserSettings(),
            counts = ImportCounts(
                booksAdded = books.size,
                categoriesAdded = document.categories.size,
                tagsAdded = document.tags.size,
                bookmarksAdded = books.sumOf { it.bookmarks.size },
                highlightsAdded = books.sumOf { it.highlights.size },
            ),
        )
    }

    private fun merge(document: BackupDocument, local: LocalLibrary): ImportPlan {
        val usedCategoryIds = local.categories.mapTo(HashSet()) { it.id }
        val localCategoryById = local.categories.associateBy { it.id }
        val categoryMapping = HashMap<String, String>()
        val newCategories = mutableListOf<CategoryEntity>()
        document.categories.forEach { row ->
            val byId = localCategoryById[row.id]
            if (byId != null) {
                categoryMapping[row.id] = byId.id
                return@forEach
            }
            val parentLocal = row.parentId?.let(categoryMapping::get)
            val byName = local.categories.firstOrNull {
                it.parentId == parentLocal && it.name.equals(row.name, ignoreCase = true)
            }
            if (byName != null) {
                categoryMapping[row.id] = byName.id
                return@forEach
            }
            val id = if (row.id !in usedCategoryIds) row.id else newId()
            usedCategoryIds += id
            categoryMapping[row.id] = id
            newCategories += row.copy(id = id, parentId = parentLocal).toEntity()
        }

        val usedTagIds = local.tags.mapTo(HashSet()) { it.id }
        val localTagById = local.tags.associateBy { it.id }
        val localTagByName = local.tags.associateBy { it.name.lowercase() }
        val tagMapping = HashMap<String, String>()
        val newTags = mutableListOf<TagEntity>()
        document.tags.forEach { row ->
            val byId = localTagById[row.id]
            if (byId != null) {
                tagMapping[row.id] = byId.id
                return@forEach
            }
            val byName = localTagByName[row.name.lowercase()]
            if (byName != null) {
                tagMapping[row.id] = byName.id
                return@forEach
            }
            val id = if (row.id !in usedTagIds) row.id else newId()
            usedTagIds += id
            tagMapping[row.id] = id
            newTags += TagEntity(id = id, name = row.name)
        }

        val usedBookIds = local.books.mapTo(HashSet()) { it.id }
        val localBookById = local.books.associateBy { it.id }
        val localBookByFingerprint = buildMap {
            local.books.forEach { if (it.fingerprint.isNotBlank()) putIfAbsent(it.fingerprint, it) }
        }
        val localBookByNameSize = buildMap {
            local.books.forEach { putIfAbsent(it.displayName.lowercase() to it.sizeBytes, it) }
        }
        val usedBookmarkIds = local.bookmarks.mapTo(HashSet()) { it.id }
        val usedHighlightIds = local.highlights.mapTo(HashSet()) { it.id }
        val bookmarkKeysByBook = local.bookmarks.groupBy { it.bookId }
            .mapValues { (_, rows) -> rows.mapTo(HashSet()) { it.page to it.label?.trim() } }
        val highlightKeysByBook = local.highlights.groupBy { it.bookId }
            .mapValues { (_, rows) -> rows.mapTo(HashSet()) { it.page to it.rectsJson } }

        val bookCategories = document.bookCategories.groupBy { it.bookId }
        val bookTags = document.bookTags.groupBy { it.bookId }
        val bookmarks = document.bookmarks.groupBy { it.bookId }
        val highlights = document.highlights.groupBy { it.bookId }

        val planned = document.books.map { row ->
            val existing = localBookById[row.id]
                ?: row.fingerprint.takeIf { it.isNotBlank() }?.let(localBookByFingerprint::get)
                ?: localBookByNameSize[row.displayName.lowercase() to row.sizeBytes]
            val categoryIds = bookCategories[row.id].orEmpty()
                .mapNotNull { categoryMapping[it.categoryId] }
                .toSet()
            val tagIds = bookTags[row.id].orEmpty()
                .mapNotNull { tagMapping[it.tagId] }
                .toSet()
            val targetId = existing?.id ?: run {
                val id = if (row.id !in usedBookIds) row.id else newId()
                usedBookIds += id
                id
            }

            val knownBookmarkKeys = bookmarkKeysByBook[targetId].orEmpty()
            val plannedBookmarks = bookmarks[row.id].orEmpty().mapNotNull { mark ->
                val key = mark.page to mark.label?.trim()
                if (mark.id in usedBookmarkIds || key in knownBookmarkKeys) return@mapNotNull null
                usedBookmarkIds += mark.id
                mark.copy(bookId = targetId).toEntity()
            }
            val knownHighlightKeys = highlightKeysByBook[targetId].orEmpty()
            val plannedHighlights = highlights[row.id].orEmpty().mapNotNull { mark ->
                val key = mark.page to mark.rectsJson
                if (mark.id in usedHighlightIds || key in knownHighlightKeys) return@mapNotNull null
                usedHighlightIds += mark.id
                mark.copy(bookId = targetId).toEntity()
            }

            PlannedBook(
                book = existing ?: row.toEntity(coverPath = null, isMissing = row.uri.isBlank()).copy(id = targetId),
                probeUri = existing == null && row.uri.isNotBlank(),
                categoryIds = categoryIds,
                tagIds = tagIds,
                bookmarks = plannedBookmarks,
                highlights = plannedHighlights,
                matched = existing != null,
            )
        }

        return ImportPlan(
            mode = ImportMode.MERGE,
            clearLibrary = false,
            categories = newCategories,
            tags = newTags,
            books = planned,
            settings = null,
            counts = ImportCounts(
                booksAdded = planned.count { !it.matched },
                booksMatched = planned.count { it.matched },
                categoriesAdded = newCategories.size,
                tagsAdded = newTags.size,
                bookmarksAdded = planned.sumOf { it.bookmarks.size },
                highlightsAdded = planned.sumOf { it.highlights.size },
            ),
        )
    }
}
