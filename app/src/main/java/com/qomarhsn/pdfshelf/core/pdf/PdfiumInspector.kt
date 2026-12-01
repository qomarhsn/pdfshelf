package com.qomarhsn.pdfshelf.core.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.suspend.PdfiumCoreKt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.qomarhsn.pdfshelf.core.common.safProbe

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
        when (val load = core.loadDocument(pfd, null)) {
            is DocumentLoad.Loaded -> load.document.use { document ->
                val pageCount = document.getPageCount()
                // A page-less document parses but is nothing the library can open (M8).
                if (pageCount <= 0) return@withContext PdfInspection.Unreadable
                PdfInspection.Ok(
                    pageCount = pageCount,
                    metaTitle = document.getDocumentMeta().title?.takeIf { it.isNotBlank() },
                )
            }

            DocumentLoad.Password -> PdfInspection.PasswordProtected
            DocumentLoad.TooLarge, DocumentLoad.Unreadable -> PdfInspection.Unreadable
        }
    }

    override suspend fun renderCover(uri: String, targetWidthPx: Int): Bitmap? = withContext(dispatcher) {
        val pfd = open(uri) ?: return@withContext null
        when (val load = core.loadDocument(pfd, null)) {
            is DocumentLoad.Loaded -> load.document.use { document ->
                val page = document.openPage(0) ?: return@withContext null
                page.use { p ->
                    // Width in points at 72 dpi drives the scale; then ask pdfium for the pixel size.
                    val widthPt = p.getPageWidthPoint()
                    val heightPt = p.getPageHeightPoint()
                    if (widthPt <= 0 || heightPt <= 0) return@withContext null
                    // Fit inside targetWidth x COVER_MAX_EDGE_PX. A long-screenshot page
                    // (1080 x 40000 pt) used to render 17,000 px tall (34 MB, or an
                    // OutOfMemoryError on a 1 x 14400 pt page) only to be scaled down to 512 px
                    // when saved; the cover is a thumbnail, so render it at thumbnail size.
                    val dpi = minOf(
                        72f * targetWidthPx / widthPt,
                        72f * COVER_MAX_EDGE_PX / heightPt,
                    ).coerceAtLeast(1f)
                    val width = p.getPageWidth(dpi.toInt())
                    val height = p.getPageHeight(dpi.toInt())
                    if (width <= 0 || height <= 0) return@withContext null
                    try {
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                            p.renderPageBitmap(it, 0, 0, width, height)
                        }
                    } catch (_: OutOfMemoryError) {
                        null
                    } catch (_: RuntimeException) {
                        null
                    }
                }
            }

            // Encrypted, corrupt or too large: no cover, the tile shows the placeholder glyph.
            DocumentLoad.Password, DocumentLoad.TooLarge, DocumentLoad.Unreadable -> null
        }
    }

    /** Longest edge a cover is ever rendered at; FileCoverStore stores at most 512 px. */
    companion object {
        const val COVER_MAX_EDGE_PX = 1024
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
