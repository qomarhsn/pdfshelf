package com.qomarhsn.pdfshelf.feature.reader

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.pdf.BitmapCache
import com.qomarhsn.pdfshelf.core.pdf.OpenOutcome
import com.qomarhsn.pdfshelf.core.pdf.PdfEngine
import com.qomarhsn.pdfshelf.core.pdf.PdfOutlineEntry
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.PixelRegion
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import com.qomarhsn.pdfshelf.feature.library.TestBitmaps

/**
 * Scripted engine for JVM tests: every open() pops the next outcome and records the password;
 * sessions hand out fixed sizes and never touch pdfium.
 */
class FakePdfEngine : PdfEngine {
    val outcomes = ArrayDeque<OpenOutcome>()
    val passwords = mutableListOf<String?>()

    override suspend fun open(uri: String, password: String?): OpenOutcome {
        passwords += password
        return outcomes.removeFirstOrNull() ?: OpenOutcome.Missing
    }
}

class FakePdfSession(
    private val sizeList: List<PdfPageSize> = List(12) { PdfPageSize(600, 800) },
    private val outlineEntries: List<PdfOutlineEntry> = emptyList(),
) : PdfSession {
    override val pageCount: Int = sizeList.size
    var isClosed = false
        private set
    val renders = mutableListOf<Int>()

    override suspend fun pageSizes(): List<PdfPageSize> {
        check(!isClosed) { "session closed" }
        return sizeList
    }

    override suspend fun render(index: Int, widthPx: Int, heightPx: Int, region: PixelRegion?): Bitmap {
        check(!isClosed) { "session closed" }
        renders += index
        return TestBitmaps.anyCover
    }

    override suspend fun outline(): List<PdfOutlineEntry> = outlineEntries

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
