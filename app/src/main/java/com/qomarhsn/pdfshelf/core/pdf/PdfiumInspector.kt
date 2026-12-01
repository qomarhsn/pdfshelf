package com.qomarhsn.pdfshelf.core.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.api.PdfPasswordException
import io.legere.pdfiumandroid.suspend.PdfiumCoreKt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.qomarhsn.pdfshelf.core.common.safProbe
import java.io.IOException

/**
 * PdfiumAndroidKt implementation of [PdfInspector], per the M0 verdict (.plan/STATE.md).
 * All native calls are serialized on one single-thread dispatcher (see .plan/ARCHITECTURE.md, PdfEngine).
 */
class PdfiumInspector(
    resolver: ContentResolver,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * Opens [uri] for reading; any non-fatal failure is collapsed to null by the caller.
     * Injectable so device tests can stand in for a misbehaving DocumentsProvider (see
     * [PdfiumEngine] for why — every ContentResolver.open* is final on API 37).
     */
    private val openDescriptor: (Uri) -> ParcelFileDescriptor? = { resolver.openFileDescriptor(it, "r") },
) : PdfInspector {

    // One thread for every pdfium call, shared by import and (later) the reader engine.
    private val dispatcher: CoroutineDispatcher = ioDispatcher.limitedParallelism(1)
    private val core = PdfiumCoreKt(dispatcher)

    override suspend fun inspect(uri: String): PdfInspection = withContext(dispatcher) {
        val pfd = open(uri) ?: return@withContext PdfInspection.Unreadable
        val doc = try {
            core.newDocument(pfd, null)
        } catch (_: PdfPasswordException) {
            pfd.close()
            return@withContext PdfInspection.PasswordProtected
        } catch (_: IOException) {
            pfd.close()
            return@withContext PdfInspection.Unreadable
        }
        doc.use { document ->
            // The document owns and closes the pfd from here on (M0 spike finding).
            PdfInspection.Ok(
                pageCount = document.getPageCount(),
                metaTitle = document.getDocumentMeta().title?.takeIf { it.isNotBlank() },
            )
        }
    }

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap? = withContext(dispatcher) {
        val pfd = open(uri) ?: return@withContext null
        val doc = try {
            core.newDocument(pfd, null)
        } catch (_: PdfPasswordException) {
            pfd.close()
            return@withContext null
        } catch (_: IOException) {
            pfd.close()
            return@withContext null
        }
        doc.use { document ->
            val page = document.openPage(0) ?: return@withContext null
            page.use { p ->
                // Width in points at 72 dpi drives the scale; then ask pdfium for the pixel size.
                val widthPt = p.getPageWidthPoint()
                if (widthPt <= 0) return@withContext null
                val dpi = (72f * targetWidthPx / widthPt).coerceAtLeast(1f)
                val width = p.getPageWidth(dpi.toInt())
                val height = p.getPageHeight(dpi.toInt())
                if (width <= 0 || height <= 0) return@withContext null
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                    p.renderPageBitmap(it, 0, 0, width, height)
                }
            }
        }
    }

    /**
     * Null when the provider refuses or the document is gone. A vanished tree-scoped document
     * throws IllegalArgumentException over binder (not FileNotFound), so any non-fatal failure
     * collapses to "unreadable" via [safProbe]; cancellation and fatal VM errors still propagate.
     */
    private fun open(uri: String): ParcelFileDescriptor? = safProbe(fallback = null) {
        openDescriptor(Uri.parse(uri))
    }
}
