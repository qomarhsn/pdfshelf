package com.qomarhsn.pdfshelf.spike

import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import io.legere.pdfiumandroid.api.FindFlags
import io.legere.pdfiumandroid.api.PdfPasswordException
import io.legere.pdfiumandroid.suspend.PdfiumCoreKt
import io.legere.pdfiumandroid.suspend.PdfDocumentKt
import io.legere.pdfiumandroid.suspend.PdfPageKt
import io.legere.pdfiumandroid.suspend.PdfTextPageKt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.system.measureTimeMillis

/** One line of the spike report. [passed] is null for informational lines. */
data class SpikeLine(val passed: Boolean?, val text: String)

class SpikeReport {
    val lines = mutableListOf<SpikeLine>()
    var pageOneBitmap: Bitmap? = null
    var needsPassword = false

    fun pass(text: String) { lines += SpikeLine(true, text) }
    fun fail(text: String) { lines += SpikeLine(false, text) }
    fun info(text: String) { lines += SpikeLine(null, text) }
    fun check(cond: Boolean, text: String) = if (cond) pass(text) else fail(text)
}

/**
 * Throwaway M0 verification of PdfiumAndroidKt against the features the reader needs:
 * open via SAF fd, metadata, outline, render, text, search with hit rects, word rects, password.
 * Uses the library's suspend API on one single-thread dispatcher (all native calls serialized).
 */
class PdfiumSpike(private val open: (Uri) -> ParcelFileDescriptor) {
    private val dispatcher: CoroutineDispatcher =
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "pdfium-spike") }
            .asCoroutineDispatcher()
    private val core = PdfiumCoreKt(dispatcher)

    fun shutdown() {
        (dispatcher as? java.io.Closeable)?.close()
    }

    suspend fun run(uri: Uri, password: String?, query: String): SpikeReport {
        val report = SpikeReport()
        withContext(dispatcher) {
            report.info("== ${uri.lastPathSegment} | password=${if (password == null) "none" else "given"} | query=\"$query\"")
            val pfd = open(uri)
            val doc = try {
                val t = SystemClock.elapsedRealtimeNanos()
                val d = core.newDocument(pfd, password)
                report.pass("open: ${ms(t)} (pageCount=${d.getPageCount()})")
                d
            } catch (e: PdfPasswordException) {
                pfd.close()
                report.info("open: PdfPasswordException -> ${e.message}")
                report.needsPassword = true
                return@withContext
            } catch (e: IOException) {
                pfd.close()
                report.fail("open failed: ${e.javaClass.simpleName}: ${e.message}")
                return@withContext
            }
            doc.use { inspect(doc, query, report) }
            report.pass("close: all pages, text pages and document closed")
        }
        return report
    }

    private suspend fun inspect(doc: PdfDocumentKt, query: String, report: SpikeReport) {
        val meta = doc.getDocumentMeta()
        report.info("meta: title=\"${meta.title}\" author=\"${meta.author}\" producer=\"${meta.producer}\"")
        val toc = doc.getTableOfContents()
        report.check(
            toc.isNotEmpty(),
            "outline: ${toc.size} top-level entries, e.g. " + toc.take(3).joinToString { "${it.title}->p${it.pageIdx + 1}" },
        )
        val sizes = doc.getPageSizes(72)
        report.info("page sizes: ${sizes.size} pages @72dpi, page1=${sizes[0]}")

        val page = doc.openPage(0) ?: return report.fail("openPage(0) returned null")
        page.use {
            val dpi = 96
            val w = page.getPageWidth(dpi)
            val h = page.getPageHeight(dpi)
            val rot = page.getPageRotation()
            report.info("page1: ${w}x${h}px@$dpi rotation=$rot mediaBox=${page.getPageMediaBox()}")

            val tp = page.openTextPage()
            tp.use {
                textAndSearch(tp, page, w, h, rot, query, report)
            }
        }
        val links = doc.openPage(0)?.use { it.getPageLinks().size } ?: -1
        report.info("links(page1)=$links")
    }

    private suspend fun textAndSearch(
        tp: PdfTextPageKt,
        page: PdfPageKt,
        w: Int,
        h: Int,
        rot: Int,
        query: String,
        report: SpikeReport,
    ) {
        // Text extraction
        val chars = tp.textPageCountChars()
        val tText = SystemClock.elapsedRealtimeNanos()
        val text = tp.textPageGetText(0, chars).orEmpty()
        report.pass("text: $chars chars in ${ms(tText)}ms; starts: ${text.take(48).replace('\n', ' ')}")

        // Render page 1 to a bitmap
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val renderMs = measureTimeMillis { page.renderPageBitmap(bmp, 0, 0, w, h) }
        val ink = countInk(bmp)
        report.check(
            ink > 0,
            "render: ${bmp.width}x${bmp.height} in ${renderMs}ms; ink pixels=$ink (${ink * 100L / (w * h)}%)",
        )
        report.pageOneBitmap = bmp

        // Search with hit rects; verify the text under each hit equals the query
        val find = tp.findStart(query, emptySet<FindFlags>(), 0)
        if (find == null) {
            report.fail("search: findStart returned null")
        } else {
            find.use { fr ->
                val hits = mutableListOf<Int>()
                val schBefore = fr.getSchCount()
                var schAfterFirst = -1
                val searchMs = measureTimeMillis {
                    while (fr.findNext()) {
                        hits += fr.getSchResultIndex()
                        if (schAfterFirst < 0) schAfterFirst = fr.getSchCount()
                    }
                }
                val count = fr.getSchCount()
                var rectOk = 0
                var textOk = 0
                val firstRects = mutableListOf<String>()
                hits.take(50).forEach { idx ->
                    val n = tp.textPageCountRects(idx, query.length)
                    if (n > 0) rectOk++
                    if (idx == hits.first()) {
                        for (i in 0 until minOf(n, 4)) {
                            val r = tp.textPageGetRect(i) ?: continue
                            firstRects += "(${r.left.toInt()},${r.top.toInt()},${r.right.toInt()},${r.bottom.toInt()})"
                        }
                    }
                    if (tp.textPageGetText(idx, query.length)?.equals(query, ignoreCase = true) == true) textOk++
                }
                report.info("getSchCount before=$schBefore afterFirst=$schAfterFirst afterLoop=$count (hits by findNext loop=${hits.size})")
                report.check(
                    rectOk == hits.size && textOk == hits.size && hits.isNotEmpty(),
                    "search \"$query\": ${hits.size} hits (schCount=$count) in ${searchMs}ms; " +
                        "rects for $rectOk, text matches $textOk; first hit rects=$firstRects",
                )
                // Map the first hit rect to device pixels of the render above (overlay math)
                val r0 = tp.textPageGetRect(0)
                if (hits.isNotEmpty() && r0 != null) {
                    val dev = page.mapRectToDevice(0, 0, w, h, rot, r0)
                    report.check(
                        dev.width() > 0 && dev.height() > 0 && dev.centerX() in 0..w && dev.centerY() in 0..h,
                        "hit->device: $r0 => $dev",
                    )
                }
            }
        }

        // Word rects: ranges -> rects -> text round trip; char box; hit test
        val words = tokenize(text).take(6)
        val ranges = words.flatMap { listOf(it.start, it.length) }.toIntArray()
        val rects = tp.textPageGetRectsForRanges(ranges).orEmpty()
        var roundTrip = 0
        rects.forEach { wr -> if (tp.textPageGetText(wr.rangeStart, wr.rangeLength)?.isNotBlank() == true) roundTrip++ }
        report.check(
            rects.size == words.size && roundTrip == words.size,
            "word rects: ${rects.size} rects for ${words.size} words, text ok=$roundTrip; first=${rects.firstOrNull()?.rect}",
        )
        val cb = tp.textPageGetCharBox(0)
        val firstRect = rects.firstOrNull()?.rect
        val hitIdx = firstRect?.let { tp.textPageGetCharIndexAtPos(it.centerX().toDouble(), it.centerY().toDouble(), 2.0, 2.0) }
        report.check(
            cb != null && cb.width() > 0 && hitIdx != null && hitIdx >= 0,
            "charbox[0]=$cb; charIndexAt(first word centre)=$hitIdx",
        )
        report.info("fontSize[0]=%.1fpt".format(tp.getFontSize(0)))
    }

    /** Bulk timing on a long document: open, search every page, render a few pages. */
    suspend fun runBulk(uri: Uri, query: String, renderPages: IntArray): SpikeReport {
        val report = SpikeReport()
        withContext(dispatcher) {
            report.info("== bulk ${uri.lastPathSegment}")
            val pfd = open(uri)
            val t0 = SystemClock.elapsedRealtimeNanos()
            val doc = try {
                core.newDocument(pfd, null)
            } catch (e: IOException) {
                pfd.close()
                report.fail("bulk open failed: ${e.javaClass.simpleName}: ${e.message}")
                return@withContext
            }
            doc.use {
                val pages = doc.getPageCount()
                report.pass("open: ${ms(t0)} (pageCount=$pages)")
                var hits = 0
                var pagesWithHits = 0
                val tSearch = SystemClock.elapsedRealtimeNanos()
                for (i in 0 until pages) {
                    val p = doc.openPage(i) ?: continue
                    p.use {
                        val tp = p.openTextPage()
                        tp.use {
                            val fr = tp.findStart(query, emptySet<FindFlags>(), 0) ?: return@use
                            fr.use { f ->
                                var c = 0
                                while (f.findNext()) c++
                                hits += c
                                if (c > 0) pagesWithHits++
                            }
                        }
                    }
                }
                report.pass("search all pages: $hits hits on $pagesWithHits/$pages pages in ${ms(tSearch)}ms (${ms(tSearch) / pages}ms/page)")
                for (i in renderPages) {
                    val p = doc.openPage(i) ?: continue
                    p.use {
                        val w = p.getPageWidth(96)
                        val h = p.getPageHeight(96)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        val t = SystemClock.elapsedRealtimeNanos()
                        p.renderPageBitmap(bmp, 0, 0, w, h)
                        report.info("render p${i + 1}: ${w}x${h} in ${ms(t)}ms")
                        bmp.recycle()
                    }
                }
            }
            report.pass("bulk close ok, total ${ms(t0)}ms")
        }
        return report
    }

    private fun ms(sinceNanos: Long): Long = (SystemClock.elapsedRealtimeNanos() - sinceNanos) / 1_000_000

    private fun countInk(b: Bitmap): Int {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return px.count { (it ushr 24) != 0 && (it and 0xFFFFFF) != 0xFFFFFF }
    }

    private data class Word(val start: Int, val length: Int)

    private fun tokenize(s: String): List<Word> {
        val out = mutableListOf<Word>()
        var i = 0
        while (i < s.length) {
            if (s[i].isLetterOrDigit()) {
                val st = i
                while (i < s.length && s[i].isLetterOrDigit()) i++
                out += Word(st, i - st)
            } else {
                i++
            }
        }
        return out
    }
}
