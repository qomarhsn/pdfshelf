package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Analyses a whole book for crop margins, one page at a time and only when the reader's
 * visible pages are idle (SPEC "Cache and performance"): current page first, then four
 * ahead and two behind, the rest afterwards; the pages on screen are pinned in the engine's
 * open-page cache so analysis can never evict them.
 *
 * Every failure is content-safe (SPEC fallback ladder): a render error, a null page or an
 * OutOfMemoryError produces a full-page PICTURE result, never a crash and never a wrong box.
 */
class CropAnalyzer(
    private val source: CropSource,
    private val scope: CoroutineScope,
    private val gate: RenderGate,
    private val pin: suspend (Set<Int>) -> Unit,
    private val detector: (GrayPage) -> Detection = { gray ->
        ContentDetector.detect(gray.data, gray.width, gray.height)
    },
) {

    private val _results = MutableStateFlow<Map<Int, CropResult>>(emptyMap())

    /** Analysed pages so far, keyed by page index. */
    val results: StateFlow<Map<Int, CropResult>> = _results.asStateFlow()

    private val pending = ArrayDeque<Int>()
    private var pageCount = 0
    private var anchor = 0
    private var currentVisible: Set<Int> = emptySet()
    private var worker: Job? = null

    /** Pages currently on screen: pinned before each analysis render (SPEC reconciliation #1). */
    fun visiblePages(pages: Set<Int>) {
        currentVisible = pages
    }

    /** Pre-populates results (a cache hit): seeded pages are skipped and never re-analysed. */
    fun seed(results: Map<Int, CropResult>) {
        _results.update { current -> current + results }
    }

    /** Re-orders the queue for a new reading position and keeps a worker running for it. */
    fun prioritize(currentPage: Int) {
        anchor = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        refill()
        ensureWorker()
    }

    /** Starts analysing; safe to call again (it keeps a live worker). */
    fun start(pageCount: Int) {
        this.pageCount = pageCount
        refill()
        ensureWorker()
    }

    /**
     * One worker at a time; it EXITS when the queue drains instead of polling — an infinite
     * idle loop would wedge any virtual-time scheduler the caller owns (found in M4: the
     * full suite hung at 101% CPU on it). A later [prioritize] starts a fresh worker.
     */
    private fun ensureWorker() {
        if (worker?.isActive == true) return
        worker = scope.launch {
            while (true) {
                val page = pending.removeFirstOrNull() ?: break
                if (page in _results.value) continue
                gate.awaitIdle(timeoutMs = 2_000)
                pin(currentVisible)
                val result = analyse(page)
                _results.update { it + (page to result) }
            }
        }
    }

    /** Cancels the worker; results already analysed stay. */
    fun stop() {
        worker?.cancel()
        worker = null
        pending.clear()
    }

    /** SPEC order: current, +4 ahead, 2 behind, then everything still missing in book order. */
    private fun refill() {
        if (pageCount <= 0) return
        val order = buildList {
            add(anchor)
            for (ahead in 1..4) add(anchor + ahead)
            for (behind in 1..2) add(anchor - behind)
            for (page in 0 until pageCount) add(page)
        }
        pending.clear()
        order
            .filter { it in 0 until pageCount && it !in _results.value }
            .distinct()
            .forEach { pending.add(it) }
    }

    private suspend fun analyse(page: Int): CropResult = try {
        val gray = source.gray(page, ContentDetector.LONG_EDGE_TARGET)
            ?: return fullPage(page)
        val detection = detector(gray)
        CropResult(
            page = page,
            box = detection.box,
            paper = detection.paper,
            confidence = detection.confidence,
            rejectedInk = detection.rejectedInk,
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: OutOfMemoryError) {
        fullPage(page)
    } catch (_: Exception) {
        fullPage(page)
    }

    /** SPEC ladder: render error and OOM show the whole page — in doubt, keep. */
    private fun fullPage(page: Int) = CropResult(
        page = page,
        box = PageRect(0f, 0f, 1f, 1f),
        paper = 255,
        confidence = CropConfidence.PICTURE,
        rejectedInk = 0f,
    )
}