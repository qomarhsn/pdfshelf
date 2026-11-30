package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PageBitmapCacheTest {

    private fun bitmap(bytes: Int): Bitmap {
        val side = 512 // 512x512 ARGB_8888 = 1 MB
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also {
            assertEquals(bytes, it.byteCount)
        }
    }

    @Test
    fun evictsTheOldestEntryWhenTheByteBudgetIsExceeded() = runBlocking {
        val cache = PageBitmapCache(maxBytes = 2 * PageBitmapCache.MB)
        val a = cache.get("a") { bitmap(PageBitmapCache.MB) }
        cache.get("b") { bitmap(PageBitmapCache.MB) }
        cache.get("c") { bitmap(PageBitmapCache.MB) }

        assertNull("a must be evicted", cache.peek("a"))
        assertNotNull(cache.peek("b"))
        assertNotNull(cache.peek("c"))
        assertTrue(cache.sizeBytes <= cache.maxSizeBytes)
        // The dropped bitmap stays usable: it is only unreferenced, never recycled.
        assertEquals(PageBitmapCache.MB, a.byteCount)
    }

    @Test
    fun cachedBitmapIsReturnedWithoutRendering() = runBlocking {
        val cache = PageBitmapCache(maxBytes = 4 * PageBitmapCache.MB)
        val first = cache.get("p0") { bitmap(PageBitmapCache.MB) }
        val second = cache.get("p0") { error("must not render twice") }
        assertSame(first, second)
    }

    @Test
    fun concurrentRequestsForOneKeyShareASingleRender() = runBlocking {
        val cache = PageBitmapCache(maxBytes = 4 * PageBitmapCache.MB)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var renders = 0
        val render: suspend () -> Bitmap = {
            renders++
            entered.complete(Unit)
            release.await()
            bitmap(PageBitmapCache.MB)
        }

        val owner = async(start = CoroutineStart.UNDISPATCHED) { cache.get("p0", render) }
        entered.await()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { cache.get("p0", render) }
        release.complete(Unit)

        assertSame(owner.await(), waiter.await())
        assertEquals(1, renders)
    }

    @Test
    fun failedRenderLeavesTheKeyFreeForTheNextAttempt() = runBlocking {
        val cache = PageBitmapCache(maxBytes = 4 * PageBitmapCache.MB)
        val failed = runCatching { cache.get("p0") { error("renderer down") } }
        assertTrue(failed.isFailure)
        assertNull(cache.peek("p0"))

        val retry = cache.get("p0") { bitmap(PageBitmapCache.MB) }
        assertNotNull(retry)
    }

    @Test
    fun waiterTakesOverWhenTheOwningRenderIsCancelled() = runBlocking {
        val cache = PageBitmapCache(maxBytes = 4 * PageBitmapCache.MB)
        val entered = CompletableDeferred<Unit>()
        val owner = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.get("p0") {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        entered.await()
        var waiterRenders = 0
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { cache.get("p0") { waiterRenders++; bitmap(PageBitmapCache.MB) } }
        owner.cancel()
        releaseYield()

        assertNotNull(waiter.await())
        assertEquals(1, waiterRenders)
    }

    private suspend fun releaseYield() {
        // Let the cancellation propagate through the pending deferred before the waiter retries.
        kotlinx.coroutines.yield()
        kotlinx.coroutines.delay(50)
    }

    @Test
    fun budgetsFollowTheHeapWithSaneClamps() {
        assertEquals(16 * PageBitmapCache.MB, PageBitmapCache.pagesBudget(maxMemory = 32L * PageBitmapCache.MB))
        assertEquals(32 * PageBitmapCache.MB, PageBitmapCache.pagesBudget(maxMemory = 192L * PageBitmapCache.MB))
        assertEquals(64 * PageBitmapCache.MB, PageBitmapCache.pagesBudget(maxMemory = 1024L * PageBitmapCache.MB))
        assertEquals(12 * PageBitmapCache.MB, PageBitmapCache.tilesBudget(maxMemory = 192L * PageBitmapCache.MB))
        assertEquals(8 * PageBitmapCache.MB, PageBitmapCache.tilesBudget(maxMemory = 64L * PageBitmapCache.MB))
    }

    private suspend fun awaitCancellation(): Nothing = kotlinx.coroutines.suspendCancellableCoroutine { }
}
