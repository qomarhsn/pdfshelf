package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfEngine
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.core.pdf.SearchHit
import com.qomarhsn.pdfshelf.feature.library.TestBitmaps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flow

/**
 * Scripted engine for JVM tests: every open() pops the next outcome and records the password;
 * sessions hand out fixed sizes and never touch pdfium.
 */
class FakePdfEngine : PdfEngine {
    val outcomes = ArrayDeque<OpenOutcome>()
    val passwords = mutableListOf<String?>()
    val urisOpen = mutableListOf<String>()

    override suspend fun open(uri: String, password: String?): OpenOutcome {
        passwords += password
        urisOpen += uri
        return outcomes.removeFirstOrNull() ?: OpenOutcome.Missing
    }
}

class FakePdfSession(
    private val sizeList: List<PdfPageSize> = List(12) { PdfPageSize(600, 800) },
    private val outlineEntries: List<PdfOutlineEntry> = emptyList(),
    private val pageTexts: List<String> = sizeList.map { "" },
    val searchHits: List<SearchHit> = emptyList(),
    private val selectionRects: (page: Int, start: Int, length: Int) -> List<PageRect> = { _, _, _ -> emptyList() },
    private val hitTest: (page: Int, x: Float, y: Float) -> Int = { _, _, _ -> -1 },
) : PdfSession {
    override val pageCount: Int = sizeList.size
    var isClosed = false
        private set
    val renders = mutableListOf<Int>()
    /** Regions the renders asked for (M4 crop: the base bitmap renders the content box). */
    val regions = mutableListOf<PixelRegion?>()
    val searches = mutableListOf<Pair<String, Boolean>>()
    /** Pin calls the reader/analysis made, recorded for crop assertions (M3). */
    val pinCalls = mutableListOf<Set<Int>>()

    override suspend fun pinPages(indices: Set<Int>) {
        pinCalls += indices
    }

    override suspend fun pageSizes(): List<PdfPageSize> {
        check(!isClosed) { "session closed" }
        return sizeList
    }

    override suspend fun render(index: Int, widthPx: Int, heightPx: Int, region: PixelRegion?): Bitmap {
        check(!isClosed) { "session closed" }
        renders += index
        regions += region
        return TestBitmaps.anyCover
    }

    override suspend fun outline(): List<PdfOutlineEntry> = outlineEntries

    /** Hits the collector actually took: proves the reader stops at its cap instead of draining the flow. */
    var collectedHits: Long = 0
        private set

    override fun search(query: String, matchCase: Boolean): Flow<SearchHit> {
        searches += query to matchCase
        return flow {
            searchHits.forEach { collectedHits++; emit(it) }
        }
    }

    override suspend fun text(index: Int): String = pageTexts.getOrNull(index).orEmpty()

    override suspend fun rects(index: Int, start: Int, length: Int): List<PageRect> =
        selectionRects(index, start, length)

    override suspend fun charIndexAt(index: Int, x: Float, y: Float): Int = hitTest(index, x, y)

    override suspend fun close() {
        isClosed = true
    }
}

/** Unbounded map-backed cache for JVM tests (no android.util.LruCache on the stubbed JVM). */
class FakeBitmapCache : BitmapCache {
    private val map = HashMap<String, Bitmap>()
    override fun peek(key: String): Bitmap? = map[key]
    override suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap = map[key] ?: render().also { map[key] = it }
    override fun clear() = map.clear()
}
