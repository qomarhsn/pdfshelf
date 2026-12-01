package com.qomarhsn.pdfshelf.core.backup

import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Outcome of reading a backup file (PRD F10: corrupt files never half-restore). */
sealed interface BackupRead {
    data class Ok(val document: BackupDocument) : BackupRead

    /** Nothing usable in the file. */
    data object Empty : BackupRead

    /** Not valid JSON at all. */
    data object NotJson : BackupRead

    /** JSON, but not a PDFshelf backup (or missing required markers). */
    data object NotABackup : BackupRead

    /** Written by a newer app version; refuse rather than guess at its meaning. */
    data class NewerVersion(val version: Int) : BackupRead
}

/**
 * The on-disk backup format (PRD F10, .plan/ARCHITECTURE.md). Versioned and forward-tolerant:
 * unknown keys are ignored, a newer schema version is refused, and every reference is
 * sanitised before it reaches the database.
 */
object BackupCodec {

    const val SCHEMA_VERSION = 1

    /** Marker so an arbitrary JSON file is recognised as "not a backup". */
    const val APP_MARKER = "pdfshelf"

    /** Upper bound on a backup file read through SAF; a whole library is far smaller. */
    const val MAX_BYTES = 32 * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(document: BackupDocument): String = json.encodeToString(document)

    /**
     * Nesting a backup may use. The format is four levels deep (document, list, entry, object);
     * anything past this is not a PDFshelf file and must be refused before the JSON reader
     * recurses into it.
     */
    const val MAX_NESTING = 64

    fun decode(text: String): BackupRead {
        if (text.isBlank()) return BackupRead.Empty
        // The tree reader recurses per nesting level, so the depth is checked iteratively first.
        if (nestingDepth(text) > MAX_NESTING) return BackupRead.NotABackup
        val root = try {
            json.parseToJsonElement(text)
        } catch (_: IllegalArgumentException) {
            return BackupRead.NotJson
        }
        val obj: JsonObject = root as? JsonObject ?: return BackupRead.NotABackup
        // Required markers first, so a random JSON object gives a clear message.
        if (!obj.containsKey("schemaVersion") || !obj.containsKey("app")) return BackupRead.NotABackup
        val document = try {
            json.decodeFromJsonElement(BackupDocument.serializer(), obj)
        } catch (_: kotlinx.serialization.SerializationException) {
            return BackupRead.NotABackup
        } catch (_: IllegalArgumentException) {
            return BackupRead.NotABackup
        }
        if (document.app != APP_MARKER) return BackupRead.NotABackup
        if (document.schemaVersion < 1) return BackupRead.NotABackup
        if (document.schemaVersion > SCHEMA_VERSION) return BackupRead.NewerVersion(document.schemaVersion)
        return BackupRead.Ok(BackupSanitizer.sanitize(document))
    }

    /**
     * Deepest bracket nesting in [text], counting only outside string literals (a quote inside a
     * string is escaped with a backslash). Iterative and allocation-free, so it is safe on any
     * input up to [MAX_BYTES].
     */
    fun nestingDepth(text: String): Int {
        var depth = 0
        var deepest = 0
        var inString = false
        var escaped = false
        for (ch in text) {
            when {
                escaped -> escaped = false
                inString -> if (ch == '\\') escaped = true else if (ch == '"') inString = false
                ch == '"' -> inString = true
                ch == '{' || ch == '[' -> {
                    depth++
                    if (depth > deepest) deepest = depth
                }
                ch == '}' || ch == ']' -> if (depth > 0) depth--
            }
        }
        return deepest
    }
}

/**
 * Repairs a decoded backup so no dangling foreign key or category cycle can reach the
 * database: unknown references are dropped, duplicates collapse, and a cyclic parent chain
 * is cut at the node where it closes. Nothing is deleted that the user can see a reason for.
 */
object BackupSanitizer {

    fun sanitize(document: BackupDocument): BackupDocument {
        val categories = sanitizeCategories(document.categories)
        val tags = document.tags
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .distinctBy { it.id }
            .distinctBy { it.name.lowercase() }
        val books = document.books.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val bookIds = books.mapTo(HashSet()) { it.id }
        val categoryIds = categories.mapTo(HashSet()) { it.id }
        val tagIds = tags.mapTo(HashSet()) { it.id }

        return document.copy(
            categories = categories,
            tags = tags,
            books = books,
            bookCategories = document.bookCategories
                .filter { it.bookId in bookIds && it.categoryId in categoryIds }
                .distinct(),
            bookTags = document.bookTags
                .filter { it.bookId in bookIds && it.tagId in tagIds }
                .distinct(),
            bookmarks = document.bookmarks
                .filter { it.bookId in bookIds && it.page >= 0 }
                .distinctBy { it.id },
            highlights = document.highlights
                .filter { it.bookId in bookIds && it.page >= 0 }
                .distinctBy { it.id },
        )
    }

    /** Parents first, so a restore can insert straight down the list under foreign keys. */
    fun orderedForInsert(categories: List<BackupCategory>): List<BackupCategory> {
        val byId = categories.associateBy { it.id }
        return categories.sortedBy { depth(it, byId) }
    }

    /** Same ordering over entities, used by the import planner once rows are built. */
    fun orderedForInsertEntities(categories: List<CategoryEntity>): List<CategoryEntity> {
        val byId = categories.associateBy { it.id }
        return categories.sortedBy { depth(it.id, byId.mapValues { (_, row) -> row.parentId }) }
    }

    private fun depth(category: BackupCategory, byId: Map<String, BackupCategory>): Int =
        depth(category.id, byId.mapValues { (_, row) -> row.parentId })

    private fun depth(id: String, parents: Map<String, String?>): Int {
        var steps = 0
        var current = parents[id]
        val seen = HashSet<String>()
        while (current != null && seen.add(current) && steps < parents.size + 1) {
            steps++
            current = parents[current]
        }
        return steps
    }

    private fun sanitizeCategories(input: List<BackupCategory>): List<BackupCategory> {
        val rows = input
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .distinctBy { it.id }
            .associateByTo(LinkedHashMap()) { it.id }
        // Unknown parents become roots.
        rows.replaceAll { _, row ->
            row.copy(parentId = row.parentId?.takeIf { it in rows && it != row.id })
        }
        // Cut a cyclic chain at the node where the cycle closes.
        rows.keys.toList().forEach { id ->
            var walk = rows[id]?.parentId
            val seen = HashSet<String>()
            while (walk != null) {
                if (walk == id) {
                    rows[id] = rows.getValue(id).copy(parentId = null)
                    break
                }
                if (!seen.add(walk)) break
                walk = rows[walk]?.parentId
            }
        }
        return orderedForInsert(rows.values.toList())
    }
}
