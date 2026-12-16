package com.qomarhsn.pdfshelf.core.pdf

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.api.Bookmark
import io.legere.pdfiumandroid.api.FindFlags
import io.legere.pdfiumandroid.suspend.FindResultKt
import io.legere.pdfiumandroid.suspend.PdfDocumentKt
import io.legere.pdfiumandroid.suspend.PdfPageKt
import io.legere.pdfiumandroid.suspend.PdfTextPageKt
import io.legere.pdfiumandroid.suspend.PdfiumCoreKt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import com.qomarhsn.pdfshelf.core.common.safProbe
import java.io.IOException
import kotlin.math.roundToInt

/**
 * PdfiumAndroidKt implementation of [PdfEngine] (M0 verdict, .plan/STATE.md). Every native call of
 * every session runs on one single-thread dispatcher, as ARCHITECTURE prescribes, so page handles
 * below are only ever touched from one thread. The document owns its file descriptor from a
 * successful open on and closes it with itself (M0 spike finding).
 */
class PdfiumEngine(
    resolver: ContentResolver,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * Opens [uri] for reading; any non-fatal failure is collapsed to Missing by the caller.
     * Injectable so device tests can stand in for a misbehaving DocumentsProvider — API 37
     * made every ContentResolver.open* final, and providers refuse access without a grant,
     * so a vanished tree-scoped document is not otherwise reachable in a test.
     */
    private val openDescriptor: (Uri) -> ParcelFileDescriptor? = { resolver.openFileDescriptor(it, "r") },
) : PdfEngine {

    private val dispatcher: CoroutineDispatcher = ioDispatcher.limitedParallelism(1)
    private val core = PdfiumCoreKt(dispatcher)

    override suspend fun open(uri: String, password: String?): OpenOutcome = withContext(dispatcher) {
        // Any non-fatal provider failure means the file cannot be read right now — a vanished
        // folder-scanned document makes the tree-containment check throw IllegalArgumentException
        // over binder, not the documented FileNotFound — so surface the reader's MISSING state
        // instead of crashing (M6 device crash, round 2). Cancellation and fatal VM errors
        // still propagate through safProbe.
        val pfd = safProbe(fallback = null) {
            openDescriptor(Uri.parse(uri))
        } ?: return@withContext OpenOutcome.Missing

        // Password, corrupt and heap exhaustion come back as states, never exceptions (M8).
        when (val load = core.loadDocument(pfd, password)) {
            is DocumentLoad.Loaded -> {
                val document = load.document
                val pageCount = try {
                    document.getPageCount()
                } catch (_: RuntimeException) {
                    document.close()
                    return@withContext OpenOutcome.Corrupt
                }
                if (pageCount <= 0) {
                    document.close()
                    return@withContext OpenOutcome.Corrupt
                }
                OpenOutcome.Opened(PdfiumSession(document, pageCount, dispatcher))
            }

            DocumentLoad.Password -> OpenOutcome.PasswordRequired
            DocumentLoad.TooLarge -> OpenOutcome.TooLarge
            DocumentLoad.Unreadable -> OpenOutcome.Corrupt
        }
    }

    private class PdfiumSession(
        private val document: PdfDocumentKt,
        override val pageCount: Int,
        private val dispatcher: CoroutineDispatcher,
    ) : PdfSession {

        // Parsed pages stay open while nearby pages render; the eldest closes on eviction,
        // but pages pinned for crop analysis (the ones on screen) are never evicted (M3).
        private val pages = PinnedPageCache<PdfPageKt>(OPEN_PAGES) { it.safeClose() }

        private var closed = false
        private var sizes: List<PdfPageSize>? = null

        // Text pages are opened per call for search and are not kept: one text page alive is
        // enough for the interactions that need it and keeps native memory flat.

        override suspend fun pageSizes(): List<PdfPageSize> = withContext(dispatcher) {
            ensureOpen()
            cachedSizes()
        }

        private suspend fun cachedSizes(): List<PdfPageSize> {
            sizes?.let { return it }
            val list = document.getPageSizes(72).map { PdfPageSize(it.width, it.height) }
            sizes = list
            return list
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

        override fun search(query: String, matchCase: Boolean): Flow<SearchHit> = flow {
            if (query.isEmpty()) return@flow
            val flags = if (matchCase) setOf(FindFlags.MatchCase) else emptySet()
            for (page in 0 until pageCount) {
                currentCoroutineContext().ensureActive()
                val hits = withContext(dispatcher) { searchPage(page, query, flags) }
                hits.forEach { emit(it) }
            }
        }

        override suspend fun text(index: Int): String = withContext(dispatcher) {
            ensureOpen()
            val page = openPage(index) ?: return@withContext ""
            val textPage = page.openTextPage() ?: return@withContext ""
            try {
                val count: Int = textPage.textPageCountChars() ?: 0
                if (count <= 0) "" else textPage.textPageGetText(0, count).orEmpty()
            } finally {
                textPage.safeClose()
            }
        }

        override suspend fun rects(index: Int, start: Int, length: Int): List<PageRect> =
            withContext(dispatcher) {
                ensureOpen()
                if (length <= 0) return@withContext emptyList()
                val page = openPage(index) ?: return@withContext emptyList()
                val textPage = page.openTextPage() ?: return@withContext emptyList()
                try {
                    rangeRects(index, page, textPage, start, length)
                } finally {
                    textPage.safeClose()
                }
            }

        override suspend fun charIndexAt(index: Int, x: Float, y: Float): Int = withContext(dispatcher) {
            ensureOpen()
            val page = openPage(index) ?: return@withContext -1
            val size = cachedSizes().getOrNull(index) ?: return@withContext -1
            if (size.widthPt <= 0 || size.heightPt <= 0) return@withContext -1
            val textPage = page.openTextPage() ?: return@withContext -1
            try {
                val deviceX = (x.coerceIn(0f, 1f) * size.widthPt).roundToInt()
                val deviceY = (y.coerceIn(0f, 1f) * size.heightPt).roundToInt()
                val point = page.mapDeviceCoordsToPage(
                    startX = 0,
                    startY = 0,
                    sizeX = size.widthPt,
                    sizeY = size.heightPt,
                    rotate = 0,
                    deviceX = deviceX,
                    deviceY = deviceY,
                ) ?: return@withContext -1
                // A finger is wider than a glyph, and line gaps are wider still at small zoom:
                // a precise tap wins, a tap between lines finds the nearest line.
                suspend fun at(xTolerance: Double, yTolerance: Double): Int? =
                    textPage.textPageGetCharIndexAtPos(point.x.toDouble(), point.y.toDouble(), xTolerance, yTolerance)
                        ?.takeIf { it >= 0 }

                at(3.0, 3.0) ?: nearestChar(textPage, point.x.toDouble(), point.y.toDouble())
            } finally {
                textPage.safeClose()
            }
        }

        override suspend fun close() = withContext(dispatcher) {
            if (closed) return@withContext
            closed = true
            pages.values().forEach { it.safeClose() }
            pages.clear()
            document.close()
        }

        /** Pin/unpin the visible pages so analysis can never evict them (SPEC). */
        override suspend fun pinPages(indices: Set<Int>) = withContext(dispatcher) {
            pages.pin(indices)
        }

        /**
         * Finds [query] on one page. [getSchCount] is not the total (M0 finding), so hits are
         * collected with the findNext loop; each hit's rects come from the text page too.
         */
        private suspend fun searchPage(index: Int, query: String, flags: Set<FindFlags>): List<SearchHit> {
            ensureOpen()
            val page = openPage(index) ?: return emptyList()
            val textPage = page.openTextPage() ?: return emptyList()
            try {
                val result = textPage.findStart(query, flags, 0) ?: return emptyList()
                try {
                    val hits = mutableListOf<SearchHit>()
                    // findStart only prepares the search handle; the first call to findNext
                    // positions on the first match.
                    while (result.findNext()) {
                        val start: Int = result.getSchResultIndex()
                        hits += SearchHit(index, start, query.length, rangeRects(index, page, textPage, start, query.length))
                    }
                    return hits
                } finally {
                    result.closeFind()
                }
            } finally {
                textPage.safeClose()
            }
        }

        /** Text rects of a char range mapped to the displayed (rotated) page and normalized. */
        private suspend fun rangeRects(
            index: Int,
            page: PdfPageKt,
            textPage: PdfTextPageKt,
            start: Int,
            length: Int,
        ): List<PageRect> {
            if (length <= 0) return emptyList()
            val size = cachedSizes().getOrNull(index) ?: return emptyList()
            if (size.widthPt <= 0 || size.heightPt <= 0) return emptyList()
            val count: Int = textPage.textPageCountRects(start, length) ?: 0
            if (count <= 0) return emptyList()
            val rects = ArrayList<PageRect>(count)
            for (i in 0 until count) {
                val rect = textPage.textPageGetRect(i) ?: continue
                val device = page.mapRectToDevice(
                    startX = 0,
                    startY = 0,
                    sizeX = size.widthPt,
                    sizeY = size.heightPt,
                    rotate = 0,
                    coords = rect,
                ) ?: continue
                rects += PageRect(
                    left = device.left.toFloat() / size.widthPt,
                    top = device.top.toFloat() / size.heightPt,
                    right = device.right.toFloat() / size.widthPt,
                    bottom = device.bottom.toFloat() / size.heightPt,
                ).normalized()
            }
            return rects
        }

        /**
         * The closest character within a finger's reach of a tap that landed between lines:
         * the wide lookup alone would also snap from far away, so the box distance is checked.
         */
        private suspend fun nearestChar(textPage: PdfTextPageKt, x: Double, y: Double): Int {
            val candidate = textPage.textPageGetCharIndexAtPos(x, y, 6.0, 24.0) ?: return -1
            if (candidate < 0) return -1
            val box = textPage.textPageGetCharBox(candidate) ?: return -1
            val dx = maxOf(box.left - x, 0.0, x - box.right)
            val dy = maxOf(box.bottom - y, 0.0, y - box.top)
            return if (dx <= 6.0 && dy <= 12.0) candidate else -1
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
