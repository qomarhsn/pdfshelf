package com.qomarhsn.pdfshelf.core.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Small in-memory cache for decoded cover bitmaps (files are cached JPEGs, max edge 512).
 * Sized to ~1/16 of the VM heap so a large library never pins its whole shelf of pixels;
 * misses decode on [Dispatchers.IO].
 */
object CoverBitmapCache {

    private val cache = object : LruCache<String, Bitmap>(maxOf(4, (runtimeMaxMemory() / 16 / 1024).toInt())) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private fun runtimeMaxMemory(): Long =
        (Runtime.getRuntime().maxMemory()).coerceAtLeast(16L * 1024 * 1024)

    /** Decodes [path], or null when the file is gone or not an image. */
    suspend fun bitmap(path: String): Bitmap? {
        cache.get(path)?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                BitmapFactory.decodeFile(path)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: OutOfMemoryError) {
                null
            }
        }?.also { cache.put(path, it) }
    }

    /** Drops every decoded cover; a composable still drawing one keeps its own reference (M8). */
    fun clear() {
        cache.evictAll()
    }
}
