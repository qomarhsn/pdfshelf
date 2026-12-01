package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import com.qomarhsn.pdfshelf.core.saf.DocumentTree
import com.qomarhsn.pdfshelf.core.saf.TreePdf
import com.qomarhsn.pdfshelf.feature.category.CategoryRepository
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One shelf a folder scan needs, parents before children. */
data class PlannedShelf(
    /** Folder names from the picked folder, root folder name first. */
    val path: List<String>,
    val name: String,
    val parentPath: List<String>?,
    /** Set when a shelf with the same name under the same parent already exists. */
    val existingId: String?,
)

data class FolderShelfPlan(val shelves: List<PlannedShelf>)

/**
 * Works out which shelves a scan creates, without touching the database (PRD F11, "one category
 * per sub-folder"). The picked folder becomes a shelf; every sub-folder that contains PDFs gets a
 * shelf under it, mirroring the folder path. A shelf with the same name and parent is reused, so
 * scanning the same folder twice never duplicates the tree.
 */
fun planFolderShelves(
    rootName: String,
    folderPaths: List<List<String>>,
    existing: List<CategoryEntity>,
): FolderShelfPlan {
    val root = rootName.trim()
    val planned = LinkedHashMap<List<String>, PlannedShelf>()

    fun resolve(path: List<String>): PlannedShelf {
        planned[path]?.let { return it }
        val parentPath = if (path.size <= 1) null else path.dropLast(1)
        val parent = parentPath?.let(::resolve)
        val parentId = parent?.existingId
        val name = path.last()
        val reuse = when {
            parentPath == null -> existing.firstOrNull {
                it.parentId == null && it.name.equals(name, ignoreCase = true)
            }
            parentId != null -> existing.firstOrNull {
                it.parentId == parentId && it.name.equals(name, ignoreCase = true)
            }
            else -> null
        }
        val shelf = PlannedShelf(
            path = path,
            name = name,
            parentPath = parentPath,
            existingId = reuse?.id,
        )
        planned[path] = shelf
        return shelf
    }

    resolve(listOf(root))
    folderPaths.forEach { folders -> resolve(listOf(root) + folders) }
    return FolderShelfPlan(planned.values.toList())
}

/** A picked folder with everything found below it, before anything is added (PRD F11). */
data class ScanPreview(
    val treeUri: String,
    val rootName: String,
    val pdfs: List<TreePdf>,
) {
    /** Distinct sub-folder paths that contain PDFs, for the per-folder shelf plan. */
    val folderPaths: List<List<String>> get() = pdfs.map { it.folders }.distinct()

    val folderCount: Int get() = folderPaths.count { it.isNotEmpty() }
}

/** Result of a scan, for the summary screen (UX screen 8: added, skipped, failed + reasons). */
data class ScanSummary(
    val added: Int = 0,
    val skipped: Int = 0,
    val failedUnreadable: Int = 0,
    val failedNotPdf: Int = 0,
    val shelvesCreated: Int = 0,
) {
    val failed: Int get() = failedUnreadable + failedNotPdf
}

/**
 * Recursive folder scan (PRD F11): preview what a picked folder holds, then add each PDF through
 * the normal import pipeline so duplicates, covers and metadata behave exactly like "Add PDFs".
 * Books remember the tree URI; the grant is persisted once for the whole folder.
 */
class FolderScanUseCase(
    private val tree: DocumentTree,
    private val addBooks: AddBooksUseCase,
    private val shelves: CategoryRepository,
) {

    /**
     * Persists the folder grant and lists the PDFs. Null when the folder cannot be read at all.
     * [fallbackName] names the shelf when the provider reports no display name for the folder.
     */
    suspend fun preview(treeUri: String, fallbackName: String): ScanPreview? {
        val granted = tree.persistTreePermission(treeUri)
        val pdfs = tree.listPdfs(treeUri)
        if (!granted && pdfs.isEmpty()) return null
        val rootName = (tree.rootName(treeUri) ?: fallbackName)
            .trim()
            .ifBlank { fallbackName }
        return ScanPreview(treeUri = treeUri, rootName = rootName, pdfs = pdfs)
    }

    /**
     * Adds every PDF in [preview], reporting progress per file and stopping when the caller's
     * coroutine is cancelled. With [perFolderShelves] each sub-folder gets its own shelf; without
     * it every book goes into one shelf named after the picked folder.
     */
    suspend fun run(
        preview: ScanPreview,
        perFolderShelves: Boolean,
        skipKnown: Boolean,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ScanSummary {
        if (preview.pdfs.isEmpty()) return ScanSummary()

        val rootName = preview.rootName
        val plan = planFolderShelves(
            rootName = rootName,
            folderPaths = if (perFolderShelves) preview.folderPaths else emptyList(),
            existing = shelves.all(),
        )
        val shelfIdByPath = HashMap<List<String>, String>()
        var created = 0
        for (shelf in plan.shelves) {
            val id = shelf.existingId ?: run {
                created++
                shelves.create(shelf.name, shelf.parentPath?.let(shelfIdByPath::get)).id
            }
            shelfIdByPath[shelf.path] = id
        }
        val rootId = shelfIdByPath[listOf(rootName)]

        var added = 0
        var skipped = 0
        var unreadable = 0
        var notPdf = 0
        preview.pdfs.forEachIndexed { index, pdf ->
            currentCoroutineContext().ensureActive()
            val categoryId = if (perFolderShelves) {
                shelfIdByPath[listOf(rootName) + pdf.folders]
            } else {
                rootId
            }
            val result = addBooks
                .add(
                    uris = listOf(pdf.uri),
                    categoryId = categoryId,
                    force = !skipKnown,
                    treeUri = preview.treeUri,
                )
                .firstOrNull()
            when (result) {
                is AddResult.Added -> added++
                is AddResult.Duplicate -> skipped++
                is AddResult.Failed -> when (result.reason) {
                    AddFailure.UNREADABLE_FILE -> unreadable++
                    AddFailure.NOT_A_PDF -> notPdf++
                }
                null -> unreadable++
            }
            onProgress(index + 1, preview.pdfs.size)
        }
        return ScanSummary(
            added = added,
            skipped = skipped,
            failedUnreadable = unreadable,
            failedNotPdf = notPdf,
            shelvesCreated = created,
        )
    }

}
