package com.qomarhsn.pdfshelf.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pinned page cache tests (plan M3-T5, amended at approval): analysis must never evict a
 * pinned (visible) page, and pins are replaced, never accumulated.
 */
class PinnedPageCacheTest {

    @Test
    fun evictsTheEldestPastCapacity() {
        val evicted = mutableListOf<Int>()
        val cache = PinnedPageCache<Int>(capacity = 3, onEvict = { evicted += it })
        for (page in 1..4) cache[page] = page

        assertEquals(listOf(1), evicted)
        assertEquals(null, cache[1])
        assertEquals(2, cache[2])
        assertEquals(4, cache[4])
    }

    @Test
    fun pinnedPageSurvivesFloodsOfOpens() {
        val evicted = mutableListOf<Int>()
        val cache = PinnedPageCache<Int>(capacity = 3, onEvict = { evicted += it })
        for (page in 1..3) cache[page] = page
        cache.pin(setOf(2))

        for (page in 4..20) cache[page] = page

        assertTrue("pinned page 2 must survive", cache[2] != null)
        assertFalse("onEvict must never see the pinned page", 2 in evicted)
    }

    @Test
    fun pinReplacesThePreviousSet() {
        val evicted = mutableListOf<Int>()
        val cache = PinnedPageCache<Int>(capacity = 3, onEvict = { evicted += it })
        for (page in 1..3) cache[page] = page
        cache.pin(setOf(2))
        cache.pin(setOf(3)) // replaces: 2 is evictable again, 3 is not

        cache[4] = 4 // evicts 1 (eldest unpinned)
        assertEquals(listOf(1), evicted)
        cache[5] = 5 // evicts 2 (no longer pinned)
        assertEquals(listOf(1, 2), evicted)
        assertTrue(cache[3] != null)
    }

    @Test
    fun emptyPinReleasesEverything() {
        val evicted = mutableListOf<Int>()
        val cache = PinnedPageCache<Int>(capacity = 3, onEvict = { evicted += it })
        for (page in 1..3) cache[page] = page
        cache.pin(setOf(1, 2, 3))
        cache.pin(emptySet())

        cache[4] = 4
        assertEquals(listOf(1), evicted)
    }

    @Test
    fun allPinnedGrowsInsteadOfEvicting() {
        val evicted = mutableListOf<Int>()
        val cache = PinnedPageCache<Int>(capacity = 2, onEvict = { evicted += it })
        cache[1] = 1
        cache[2] = 2
        cache.pin(setOf(1, 2))
        cache[3] = 3

        assertEquals("pinned entries all survive", 1, cache[1])
        assertEquals(2, cache[2])
        assertEquals("the newcomer stays: its own insert never evicts it", 3, cache[3])
        assertTrue(evicted.isEmpty())
    }
}