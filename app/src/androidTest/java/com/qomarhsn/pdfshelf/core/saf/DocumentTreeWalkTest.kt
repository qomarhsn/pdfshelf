package com.qomarhsn.pdfshelf.core.saf

import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.DeadObjectException
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * M8 on device: a DocumentsProvider that fails mid-walk (a folder deleted since the scan started,
 * a revoked grant, a provider bug, a dead remote) loses that folder only; the scan still lists
 * every readable PDF below the picked tree.
 */
@RunWith(AndroidJUnit4::class)
class DocumentTreeWalkTest {

    private val tree: Uri = Uri.parse("content://test.tree/tree/root")

    /** Virtual provider: folders "ok", "empty", "boom" (IllegalStateException), "gone" (SecurityException), "ioe", "dead". */
    private val query: (Uri, Array<String>) -> Cursor? = query@{ uri, projection ->
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
        if (uri.pathSegments.contains("document") && !uri.pathSegments.contains("children")) {
            // A document lookup (rootName).
            return@query MatrixCursor(projection).apply { if (id == "root") addRow(arrayOf("Scan root")) }
        }
        when (id) {
            "root" -> MatrixCursor(projection).apply {
                addRow(arrayOf("ok", "Papers", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("empty", "Empty", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("boom", "Boom", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("gone", "Gone", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("ioe", "Ioe", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("dead", "Dead", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("top-pdf", "top.pdf", "application/pdf"))
                addRow(arrayOf("no-mime", "notes.PDF", ""))
                addRow(arrayOf("image", "photo.png", "image/png"))
            }

            "ok" -> MatrixCursor(projection).apply {
                addRow(arrayOf("sub", "Sub", DocumentsContract.Document.MIME_TYPE_DIR))
                addRow(arrayOf("a-pdf", "a.pdf", "application/pdf"))
            }

            "sub" -> MatrixCursor(projection).apply {
                addRow(arrayOf("b-pdf", "b.pdf", "application/pdf"))
            }

            "empty" -> MatrixCursor(projection)

            "boom" -> throw IllegalStateException("provider bug: cursor window full")
            "gone" -> throw SecurityException("no persistable grant for content://test.tree/tree/root/document/gone")
            "ioe" -> throw IOException("I/O error")
            "dead" -> throw DeadObjectException("provider died")

            else -> null
        }
    }

    private val documentTree = ResolverDocumentTree(ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver, query = query)

    @Test
    fun unreadableFoldersAreSkippedAndNeverAbortTheWalk() = runBlocking {
        val pdfs = documentTree.listPdfs(tree.toString())

        // Depth first, in provider order: the folder tree comes before the root's own files.
        assertEquals(
            listOf("b.pdf", "a.pdf", "top.pdf", "notes.PDF"),
            pdfs.map { it.displayName },
        )
        assertEquals(listOf("Papers", "Sub"), pdfs[0].folders)
        assertEquals(listOf("Papers"), pdfs[1].folders)
        assertEquals(listOf<String>(), pdfs[2].folders)
        assertEquals(
            "content://test.tree/tree/root/document/b-pdf",
            pdfs[0].uri,
        )
        Unit
    }

    @Test
    fun rootNameComesFromTheProviderAndIsNullWhenItRefuses() = runBlocking {
        assertEquals("Scan root", documentTree.rootName(tree.toString()))
        val refusing = ResolverDocumentTree(ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver, query = { _, _ -> throw IllegalStateException("boom") })
        assertNull(refusing.rootName(tree.toString()))
        assertNull(documentTree.rootName("not a tree uri"))
        assertEquals(emptyList<TreePdf>(), documentTree.listPdfs("content://x/document/y"))
        Unit
    }
}
