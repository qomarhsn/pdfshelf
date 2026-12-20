package com.qomarhsn.pdfshelf.core.pdf.crop

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** RenderGate tests (plan M3-T4): analysis yields to visible-page renders. */
class RenderGateTest {

    @Test
    fun visibleWrapsAndCounts() = runTest {
        val gate = RenderGate()
        assertEquals(0, gate.active.value)
        var inside = 0
        gate.visible {
            inside = gate.active.value
        }
        assertEquals("active while rendering", 1, inside)
        assertEquals("idle again", 0, gate.active.value)
    }

    @Test
    fun awaitIdleReturnsFalseWhileARenderRuns() = runTest {
        val gate = RenderGate()
        val job = launch {
            gate.visible {
                delay(500)
            }
        }
        // Give the render a moment to start, then ask for idle with a short budget.
        delay(50)
        val idle = gate.awaitIdle(timeoutMs = 100)
        assertFalse("a running render blocks idle", idle)
        job.join()
        assertTrue(gate.awaitIdle(timeoutMs = 100))
    }

    @Test
    fun awaitIdleWaitsForConcurrentRenders() = runTest {
        val gate = RenderGate()
        val jobs = (1..3).map {
            launch {
                gate.visible { delay(100) }
            }
        }
        delay(20)
        withTimeout(2_000) {
            gate.awaitIdle(timeoutMs = 2_000)
            assertEquals(0, gate.active.first())
        }
        jobs.forEach { it.join() }
    }

    @Test
    fun parallelRendersOnManyThreadsNeverLoseACount() {
        val gate = RenderGate()
        kotlinx.coroutines.runBlocking {
            (1..8).map {
                launch(kotlinx.coroutines.Dispatchers.Default) {
                    repeat(20_000) { gate.visible { } }
                }
            }.forEach { it.join() }
        }
        assertEquals("every enter is matched by an exit", 0, gate.active.value)
    }
}
