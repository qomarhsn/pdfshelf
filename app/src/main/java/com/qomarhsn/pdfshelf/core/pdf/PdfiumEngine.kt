package com.qomarhsn.pdfshelf.core.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import io.legere.pdfiumandroid.api.Bookmark
import io.legere.pdfiumandroid.api.PdfPasswordException
import io.legere.pdfiumandroid.suspend.PdfDocumentKt
import io.legere.pdfiumandroid.suspend.PdfPageKt
import io.legere.pdfiumandroid.suspend.PdfiumCoreKt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

/**
 * PdfiumAndroidKt implementation of [PdfEngine] (M0 verdict, .plan/STATE.md). Every native call of
 * every session runs on one single-thread dispatcher, as ARCHITECTURE prescribes, so page handles
 * below are only ever touched from one thread. The document owns its file descriptor from a
 * successful open on and closes it with itself (M0 spike finding).
 */
class PdfiumEngine(
    private val resolver: ContentResolver,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PdfEngine {

    private val dispatcher: CoroutineDispatcher = ioDispatcher.limitedParallelism(1)
    private val core = PdfiumCoreKt(dispatcher)

    override suspend fun open(uri: String, password: String?): OpenOutcome = withContext(dispatcher) {
        val pfd = try {
            resolver.openFileDescriptor(Uri.parse(uri), "r")
        } catch (_: SecurityException) {
            return@withContext OpenOutcome.Missing
        } catch (_: FileNotFoundException) {
            return@withContext OpenOutcome.Missing
        } catch (_: IOException) {
            return@withContext OpenOutcome.Missing
        } ?: return@withContext OpenOutcome.Missing

        val document = try {
            core.newDocument(pfd, password)
        } catch (_: PdfPasswordException) {
            pfd.close()
            return@withContext OpenOutcome.PasswordRequired
        } catch (_: IOException) {
            pfd.close()
            return@withContext OpenOutcome.Corrupt
        }
        val pageCount = document.getPageCount()
        if (pageCount <= 0) {
            document.close()
            return@withContext OpenOutcome.Corrupt
        }
        OpenOutcome.Opened(PdfiumSession(document, pageCount, dispatcher))
    }

    private class PdfiumSession(
        private val document: PdfDocumentKt,
        override val pageCount: Int,
        private val dispatcher: CoroutineDispatcher,
    ) : PdfSession {

        // Parsed pages stay open while nearby pages render; the eldest closes on eviction.
        private val pages = object : LinkedHashMap<Int, PdfPageKt>(OPEN_PAGES * 2, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PdfPageKt>): Boolean {
                if (size <= OPEN_PAGES) return false
                eldest.value.safeClose()
                return true
            }
        }

        private var closed = false

        override suspend fun pageSizes(): List<PdfPageSize> = withContext(dispatcher) {
            ensureOpen()
            document.getPageSizes(72).map { PdfPageSize(it.width, it.height) }
        }

        override suspend fun render(index: Int, widthPx: Int, heightPx: Int, region: PixelRegion?): Bitmap =
            withContext(dispatcher) {
                ensureOpen()
                val page = openPage(index) ?: throw IOException("Page $index could not be opened")
                val bitmap = Bitmap.createBitmap(region?.width ?: widthPx, region?.height ?: heightPx, Bitmap.Config.ARGB_8888)
                page.renderPageBitmap(
                    bitmap = bitmap,
                    startX = -(region?.left ?: 0),
                    startY = -(region?.top ?: 0),
                    drawSizeX = widthPx,
                    drawSizeY = heightPx,
                    renderAnnot = true,
                    textMask = false,
                    canvasColor = Color.WHITE,
                    pageBackgroundColor = Color.WHITE,
                )
                bitmap
            }

        override suspend fun outline(): List<PdfOutlineEntry> = withContext(dispatcher) {
            ensureOpen()
            document.getTableOfContents().map { it.toEntry(level = 0) }
        }

        override suspend fun close() = withContext(dispatcher) {
            if (closed) return@withContext
            closed = true
            pages.values.forEach { it.safeClose() }
            pages.clear()
            document.close()
        }

        private fun ensureOpen() {
            if (closed) throw IOException("Document is closed")
        }

        private suspend fun openPage(index: Int): PdfPageKt? {
            if (index !in 0 until pageCount) return null
            pages[index]?.let { return it }
            val page = document.openPage(index) ?: return null
            pages[index] = page
            return page
        }

        private fun Bookmark.toEntry(level: Int): PdfOutlineEntry = PdfOutlineEntry(
            title = title.orEmpty().trim(),
            pageIndex = pageIdx.toInt(),
            level = level,
            children = children.map { it.toEntry(level + 1) },
        )
    }

    private companion object {
        /** Open page handles kept per session; a page holds its parsed content objects. */
        const val OPEN_PAGES = 6
    }
}
