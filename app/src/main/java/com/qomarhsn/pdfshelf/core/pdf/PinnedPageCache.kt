package com.qomarhsn.pdfshelf.core.pdf

/**
 * Ordered LRU over the open page handles (ARCHITECTURE: 6 open pages per session), with one
 * SPEC guarantee the plain LinkedHashMap could not give: pages pinned for crop analysis are
 * NEVER evicted — analysis walking the book must not throw away the pages on screen. [pin]
 * REPLACES the pinned set (empty set releases all pins); callers pin exactly the visible
 * pages and nothing more, re-pinning as the visible set changes. Evicted handles go to
 * [onEvict], which closes them.
 */
class PinnedPageCache<T : Any>(private val capacity: Int, private val onEvict: (T) -> Unit) {

    private val map = LinkedHashMap<Int, T>(capacity * 2, 0.75f, true)
    private var pinned: Set<Int> = emptySet()

    operator fun get(index: Int): T? = map[index]

    /**
     * Inserts a page and evicts eldest unpinned entries past capacity. The just-added page
     * is never evicted by its own insert: with every older page pinned, the cache grows by
     * one transient slot (at most [capacity] + pinned entries) instead of handing back a
     * closed handle.
     */
    operator fun set(index: Int, value: T) {
        map[index] = value
        evict(skip = index)
    }

    /** Replaces the pinned set (SPEC reconciliation #1, amended at plan approval). */
    fun pin(indices: Set<Int>) {
        pinned = indices
    }

    /** The pinned page indices, for assertions and diagnostics. */
    fun pinnedPages(): Set<Int> = pinned

    fun values(): Collection<T> = map.values

    fun keys(): Set<Int> = map.keys

    /** Drops every entry WITHOUT closing them; the caller closes via [values] first. */
    fun clear() {
        map.clear()
    }

    private fun evict(skip: Int) {
        while (map.size > capacity) {
            val victim = map.entries.firstOrNull { it.key !in pinned && it.key != skip } ?: return
            onEvict(victim.value)
            map.remove(victim.key)
        }
    }
}