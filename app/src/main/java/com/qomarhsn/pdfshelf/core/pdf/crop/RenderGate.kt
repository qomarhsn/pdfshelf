package com.qomarhsn.pdfshelf.core.pdf.crop

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout

/**
 * Counts renders of on-screen pages so crop analysis can yield to them (SPEC: "pause while
 * visible pages are rendering"). The reader's renders wrap their work in [visible]; the
 * analyzer calls [awaitIdle] before each of its own renders, on the shared Pdfium thread
 * they never interleave, they only queue.
 */
class RenderGate {

    private val _active = MutableStateFlow(0)

    /** Renders currently in flight. */
    val active: StateFlow<Int> = _active.asStateFlow()

    /** Runs one visible-page render, counting it. */
    suspend fun <T> visible(block: suspend () -> T): T {
        _active.update { it + 1 }
        try {
            return block()
        } finally {
            _active.update { it - 1 }
        }
    }

    /**
     * Suspends until no visible render is running, or [timeoutMs] passes. Returns true when
     * idle was reached; the analyzer proceeds anyway after a timeout — an analysis render
     * queued behind a visible one only delays it, never starves it.
     */
    suspend fun awaitIdle(timeoutMs: Long): Boolean = try {
        withTimeout(timeoutMs) {
            _active.first { it == 0 }
        }
        true
    } catch (_: TimeoutCancellationException) {
        false
    }
}