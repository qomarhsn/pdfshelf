package com.qomarhsn.pdfshelf.feature.library

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pure half of the card progress border (user-approved UI-6): clamped drawn fraction. */
class ProgressStrokeTest {

    @Test
    fun `null means track only`() {
        assertEquals(0f, ProgressStroke.drawnFraction(null))
    }

    @Test
    fun `zero means track only`() {
        assertEquals(0f, ProgressStroke.drawnFraction(0f))
    }

    @Test
    fun `mid progress passes through`() {
        assertEquals(0.3f, ProgressStroke.drawnFraction(0.3f))
        assertEquals(0.7f, ProgressStroke.drawnFraction(0.7f))
    }

    @Test
    fun `past the end clamps to full`() {
        assertEquals(1f, ProgressStroke.drawnFraction(1.4f))
    }

    @Test
    fun `negative clamps to track only`() {
        assertEquals(0f, ProgressStroke.drawnFraction(-0.2f))
    }
}
