package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A keyed bitmap store; [get] renders on a miss and shares in-flight renders of one key. */
interface BitmapCache {
    fun peek(key: String): Bitmap?

    suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap

    fun clear()
}

/**
 * Byte-budgeted LRU for rendered pages and tiles (ARCHITECTURE: bitmap LRU sized from the
 * heap, renders cancelled for pages scrolled away). Evicted bitmaps are only dropped from the
 * cache, never recycled: a composable may still be drawing one until its next frame, and the
 * garbage collector frees the pixel memory once nobody references it.
 */
class PageBitmapCache(private val maxBytes: Int) : BitmapCache {

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val pending = HashMap<String, CompletableDeferred<Bitmap>>()
    private val lock = Mutex()

    val sizeBytes: Int get() = cache.size()

    val maxSizeBytes: Int get() = maxBytes

    override fun peek(key: String): Bitmap? = cache.get(key)

    /** Cached bitmap for [key], or the result of [render] (run once per concurrent caller set). */
    override suspend fun get(key: String, render: suspend () -> Bitmap): Bitmap {
        cache.get(key)?.let { return it }
        val (deferred, owner) = lock.withLock {
            val existing = pending[key]
            if (existing != null) {
                existing to false
            } else {
                CompletableDeferred<Bitmap>().also { pending[key] = it } to true
            }
        }
        if (!owner) {
            return try {
                deferred.await()
            } catch (cancelled: CancellationException) {
                // The rendering coroutine was cancelled (its tile scrolled away); take over.
                if (currentCoroutineContext().isActive) get(key, render) else throw cancelled
            }
        }
        try {
            val bitmap = render()
            cache.put(key, bitmap)
            deferred.complete(bitmap)
            return bitmap
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            lock.withLock { pending.remove(key) }
        }
    }

    override fun clear() {
        cache.evictAll()
    }

    companion object {
        const val MB = 1024 * 1024

        /** Heap share clamped to a sane range, so tiny and huge heaps both get a workable budget. */
        fun budget(heapFraction: Int, minBytes: Int, maxBytes: Int, maxMemory: Long = Runtime.getRuntime().maxMemory()): Int =
            (maxMemory / heapFraction).toInt().coerceIn(minBytes, maxBytes)

        /** Full-page bitmaps at the fit-width resolution: the bulk of the reader's pixels. */
        fun pagesBudget(maxMemory: Long = Runtime.getRuntime().maxMemory()): Int =
            budget(heapFraction = 6, minBytes = 16 * MB, maxBytes = 64 * MB, maxMemory = maxMemory)

        /** Zoomed tiles (512x512, 1 MB each): only the visible grid of a page or two. */
        fun tilesBudget(maxMemory: Long = Runtime.getRuntime().maxMemory()): Int =
            budget(heapFraction = 16, minBytes = 8 * MB, maxBytes = 32 * MB, maxMemory = maxMemory)
    }
}
