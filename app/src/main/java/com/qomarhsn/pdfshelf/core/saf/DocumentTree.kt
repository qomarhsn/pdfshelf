package com.qomarhsn.pdfshelf.core.saf

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import androidx.core.net.toUri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.qomarhsn.pdfshelf.core.common.safProbe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One PDF found below a picked folder, with the folder names that lead to it. */
data class TreePdf(
    val uri: String,
    val displayName: String,
    /** Sub-folders below the picked folder, outermost first. Empty for a file at the root. */
    val folders: List<String>,
)

/**
 * A folder picked with `OpenDocumentTree` (PRD F11). The grant is on the tree, so every child
 * URI is readable while it lasts; books added from a scan remember the tree URI.
 */
interface DocumentTree {
    /** Take a persistable read grant on the folder; false when the provider refuses. */
    fun persistTreePermission(treeUri: String): Boolean

    /** The folder's own display name, null when the tree cannot be queried. */
    suspend fun rootName(treeUri: String): String?

    /** Every PDF below the tree, depth first. Unreadable folders are skipped, never fatal. */
    suspend fun listPdfs(treeUri: String): List<TreePdf>
}

/**
 * `DocumentsContract`-backed tree walk. All provider calls run on [ioDispatcher]. Every provider
 * call is a probe of "what is in this folder": any non-fatal provider failure (revoked grant,
 * a folder deleted mid-walk, a provider bug surfacing as IllegalStateException or a dead remote)
 * skips that folder instead of aborting the scan or crashing (M8; same policy as [safProbe]).
 */
class ResolverDocumentTree(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Runs one provider query; injectable so tests can stand in for a misbehaving provider. */
    private val query: (Uri, Array<String>) -> Cursor? = { uri, projection ->
        resolver.query(uri, projection, null, null, null)
    },
) : DocumentTree {

    override fun persistTreePermission(treeUri: String): Boolean = try {
        resolver.takePersistableUriPermission(
            treeUri.toUri(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION,
        )
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    override suspend fun rootName(treeUri: String): String? = withContext(ioDispatcher) {
        val rootDocument = try {
            val tree = treeUri.toUri()
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        } catch (_: IllegalArgumentException) {
            return@withContext null
        }
        safProbe(fallback = null) { nameOf(rootDocument) }
    }

    override suspend fun listPdfs(treeUri: String): List<TreePdf> = withContext(ioDispatcher) {
        val tree = try {
            treeUri.toUri()
        } catch (_: IllegalArgumentException) {
            return@withContext emptyList()
        }
        val rootId = try {
            DocumentsContract.getTreeDocumentId(tree)
        } catch (_: IllegalArgumentException) {
            return@withContext emptyList()
        }
        val found = mutableListOf<TreePdf>()
        val visited = HashSet<String>()
        walk(tree, rootId, emptyList(), found, visited)
        found
    }

    private suspend fun walk(
        tree: Uri,
        documentId: String,
        folders: List<String>,
        found: MutableList<TreePdf>,
        visited: MutableSet<String>,
    ) {
        currentCoroutineContext().ensureActive()
        if (!visited.add(documentId)) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
        )
        val children = safProbe(fallback = emptyList()) {
            val listed = mutableListOf<Triple<String, String, String>>()
            query(childrenUri, projection)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    listed += Triple(id, name, mime)
                }
            }
            listed
        }

        for ((id, name, mime) in children) {
            when {
                mime == Document.MIME_TYPE_DIR -> walk(tree, id, folders + name, found, visited)

                mime == PDF_MIME || name.endsWith(".pdf", ignoreCase = true) -> found += TreePdf(
                    uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                    displayName = name,
                    folders = folders,
                )
            }
        }
    }

    private fun nameOf(documentUri: Uri): String? =
        query(documentUri, arrayOf(Document.COLUMN_DISPLAY_NAME))
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    private companion object {
        const val PDF_MIME = "application/pdf"
    }
}
