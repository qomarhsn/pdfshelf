package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap
import java.io.File

/**
 * Current-page thumbnail cache (user-approved UI-6): the continue-reading cards show the page
 * the reader last stopped on, not the cover. One file per book, overwritten in place, so the
 * cache never grows with reading history; a book without a file falls back to its cover.
 */
interface PageThumbStore {
    /** Longest edge a thumb is ever stored at (cover-like size). */
    val maxEdgePx: Int

    /** Absolute path of [bookId]'s thumb, existing or not (the UI builds paths from it). */
    fun pathFor(bookId: String): String

    /** Scale down, encode as JPEG and overwrite [bookId]'s thumb; null on failure. */
    fun save(bookId: String, thumb: Bitmap): String?

    /** Best-effort delete of the thumb file for [bookId]. */
    fun delete(bookId: String)
}

class FilePageThumbStore(
    private val directory: File,
    override val maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
    private val jpegQuality: Int = DEFAULT_JPEG_QUALITY,
) : PageThumbStore {

    override fun pathFor(bookId: String): String = PageThumbFiles.fileFor(directory, bookId).absolutePath

    override fun save(bookId: String, thumb: Bitmap): String? {
        val file = PageThumbFiles.fileFor(directory, bookId)
        val tmp = File(directory, file.name + TMP_SUFFIX)
        return try {
            directory.mkdirs()
            val size = PageThumbFiles.scaledSize(thumb.width, thumb.height, maxEdgePx)
            val scaled = if (size != null && (thumb.width != size.first || thumb.height != size.second)) {
                Bitmap.createScaledBitmap(thumb, size.first, size.second, true)
            } else {
                thumb
            }
            tmp.outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            }
            if (scaled !== thumb) scaled.recycle()
            // Rename over the old file: a reader that dies mid-write can never leave a
            // half-encoded thumb, and two concurrent saves cannot corrupt each other.
            if (!tmp.renameTo(file)) {
                file.delete()
                check(tmp.renameTo(file)) { "Could not replace ${file.name}" }
            }
            file.absolutePath
        } catch (_: java.io.IOException) {
            tmp.delete()
            null
        } catch (_: IllegalArgumentException) {
            // Recycled bitmap or impossible scale; nothing cached.
            tmp.delete()
            null
        } catch (_: IllegalStateException) {
            tmp.delete()
            null
        }
    }

    override fun delete(bookId: String) {
        PageThumbFiles.fileFor(directory, bookId).delete()
    }

    companion object {
        const val DEFAULT_MAX_EDGE_PX = 480
        const val DEFAULT_JPEG_QUALITY = 85

        private const val TMP_SUFFIX = ".tmp"
    }
}

/** Pure path and size rules of the thumb cache, shared by the store and the UI. */
object PageThumbFiles {

    /** One JPEG per book id, directly inside the cache directory. */
    fun fileFor(directory: File, bookId: String): File = File(directory, "$bookId.jpg")

    /**
     * Fit inside [maxEdgePx] on the longest edge, never below 1px; null for non-positive
     * sizes (an empty bitmap has nothing to cache).
     */
    fun scaledSize(widthPx: Int, heightPx: Int, maxEdgePx: Int): Pair<Int, Int>? {
        if (widthPx <= 0 || heightPx <= 0 || maxEdgePx <= 0) return null
        val longest = maxOf(widthPx, heightPx)
        if (longest <= maxEdgePx) return widthPx to heightPx
        val scale = maxEdgePx.toFloat() / longest
        return (widthPx * scale).toInt().coerceAtLeast(1) to (heightPx * scale).toInt().coerceAtLeast(1)
    }
}
