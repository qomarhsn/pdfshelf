package com.qomarhsn.pdfshelf.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryLevelTest {

    @Test
    fun `android trim levels map onto the bands`() {
        assertEquals(MemoryLevel.NONE, MemoryLevel.fromTrimLevel(0))
        assertEquals(MemoryLevel.NONE, MemoryLevel.fromTrimLevel(5)) // TRIM_MEMORY_RUNNING_MODERATE
        assertEquals(MemoryLevel.RUNNING_LOW, MemoryLevel.fromTrimLevel(10))
        assertEquals(MemoryLevel.RUNNING_CRITICAL, MemoryLevel.fromTrimLevel(15))
        assertEquals(MemoryLevel.UI_HIDDEN, MemoryLevel.fromTrimLevel(20))
        assertEquals(MemoryLevel.BACKGROUND, MemoryLevel.fromTrimLevel(40))
        assertEquals(MemoryLevel.BACKGROUND, MemoryLevel.fromTrimLevel(60)) // MODERATE band
        assertEquals(MemoryLevel.COMPLETE, MemoryLevel.fromTrimLevel(80))
        assertEquals(MemoryLevel.COMPLETE, MemoryLevel.fromTrimLevel(100))
    }
}
