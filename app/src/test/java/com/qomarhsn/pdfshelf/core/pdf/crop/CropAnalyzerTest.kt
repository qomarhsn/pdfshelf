package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Analyzer tests (plan M3-T5): priority order, one render at a time, pause while visible
 * pages render, and the render-error/OOM fallbacks to a full PICTURE page.
 */
class CropAnalyzerTest {

    /** Deterministic fake page: a small dark rect whose position encodes the page number. */
    private class FakeSource(
        private val pageCount: Int,
        private val failPages: Set<Int> = emptySet(),
        private val oomPages: Set<Int> = emptySet(),
        private val nullPages: Set<Int> = emptySet(),
    ) : CropSource {
        val rendered = mutableListOf<Int>()
        private var rendering = false
        var onRender: (suspend (Int) -> Unit)? = null

        override suspend fun gray(index: Int, longEdge: Int): GrayPage? {
            check(!rendering) { "overlapping render: one render at a time" }
            rendering = true
            try {
                rendered += index
                onRender?.invoke(index)
                when (index) {
                    in failPages -> throw java.io.IOException("render failed")
                    in oomPages -> throw OutOfMemoryError("boom")
                    in nullPages -> return null
                }
                val w = 40
                val h = 60
                val data = FloatArray(w * h) { 1f }
                val x = (index * 3) % w
                for (dy in 10 until 20) for (dx in x until (x + 3).coerceAtMost(w)) data[dy * w + dx] = 0f
                return GrayPage(data, w, h)
            } finally {
                rendering = false
            }
        }
    }

    /** Detector stub: box depends on the page so results are distinguishable. */
    private val fakeDetector: (GrayPage) -> Detection = { _ ->
        Detection(PageRect(0.1f, 0.2f, 0.5f, 0.8f), 255, CropConfidence.OK, 0f)
    }

    private fun analyzer(
        scope: TestScope,
        source: CropSource,
        pins: MutableList<Set<Int>>,
    ): CropAnalyzer = CropAnalyzer(
        source = source,
        scope = scope.backgroundScope,
        gate = RenderGate(),
        pin = { pins += it },
        detector = fakeDetector,
    )

    @Test
    fun analysesCurrentPageFirstThenAheadThenBehindThenRest() = runTest {
        val source = FakeSource(pageCount = 40)
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        analyzer.start(pageCount = 40)
        analyzer.prioritize(currentPage = 10)
        runCurrent()

        assertTrue("all 40 analysed", source.rendered.size == 40)
        val head = source.rendered.take(8)
        // current, then +4 ahead, then 2 behind; the rest follows in document order.
        assertEquals(listOf(10, 11, 12, 13, 14, 9, 8, 0), head)
        assertEquals("ends at the last page", 39, source.rendered.last())
    }

    @Test
    fun rendersOnePageAtATime() = runTest {
        val source = FakeSource(pageCount = 8)
        source.onRender = { delay(10) }
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        analyzer.start(8)
        // 8 renders x 10 ms; explicit jumps (advanceUntilIdle stalls on the worker's
        // delayed continuations in backgroundScope).
        advanceTimeBy(500)
        runCurrent()
        assertEquals(8, source.rendered.size)
    }

    @Test
    fun waitsWhileVisiblePagesRender() = runTest {
        val source = FakeSource(pageCount = 4)
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        val gate = RenderGate()
        val holding = launch { gate.visible { delay(1_000) } }
        val blocking = CropAnalyzer(
            source = source,
            scope = backgroundScope,
            gate = gate,
            pin = { pins += it },
            detector = fakeDetector,
        )
        blocking.start(4)
        advanceTimeBy(500)
        runCurrent()
        assertTrue("analysis paused while a visible render runs", source.rendered.isEmpty())
        advanceTimeBy(600)
        runCurrent()
        assertEquals("analysis resumes when idle", 4, source.rendered.size)
        holding.join()
    }

    @Test
    fun renderErrorOomAndNullAllFallBackToFullPicturePage() = runTest {
        val source = FakeSource(
            pageCount = 6,
            failPages = setOf(1),
            oomPages = setOf(2),
            nullPages = setOf(3),
        )
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        analyzer.start(6)
        runCurrent()

        val results = analyzer.results.value
        assertEquals(CropConfidence.PICTURE, results[1]!!.confidence)
        assertEquals(PageRect(0f, 0f, 1f, 1f), results[1]!!.box)
        assertEquals(CropConfidence.PICTURE, results[2]!!.confidence)
        assertEquals(CropConfidence.PICTURE, results[3]!!.confidence)
        assertEquals(CropConfidence.OK, results[4]!!.confidence)
    }

    @Test
    fun pinsTheVisibleSetBeforeEachRender() = runTest {
        val source = FakeSource(pageCount = 4)
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        analyzer.visiblePages(setOf(2, 3))
        analyzer.start(4)
        runCurrent()

        assertTrue(pins.isNotEmpty())
        assertTrue(pins.all { it == setOf(2, 3) })
    }

    @Test
    fun stopCancelsTheWorker() = runTest {
        val source = FakeSource(pageCount = 8)
        source.onRender = { delay(10) }
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        analyzer.start(8)
        advanceTimeBy(50)
        analyzer.stop()
        val done = source.rendered.size
        advanceTimeBy(500)
        runCurrent()
        assertEquals("no renders after stop", done, source.rendered.size)
    }

    @Test
    fun seededPagesAreSkippedAndKeptInTheResults() = runTest {
        val source = FakeSource(pageCount = 4)
        val pins = mutableListOf<Set<Int>>()
        val analyzer = analyzer(this, source, pins)
        // A cache hit: page 2 is already analysed, so neither a render nor a re-detect happens.
        analyzer.seed(mapOf(2 to CropResult(2, PageRect(0.3f, 0.3f, 0.6f, 0.6f), 240, CropConfidence.OK, 0f)))
        analyzer.start(4)
        advanceTimeBy(500)
        runCurrent()

        assertFalse(source.rendered.contains(2))
        assertEquals("seeded result survives", 0.3f, analyzer.results.value.getValue(2).box.left, 1e-4f)
        assertEquals(3, source.rendered.size)
    }
}