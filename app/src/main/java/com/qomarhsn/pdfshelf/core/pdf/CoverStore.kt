package com.qomarhsn.pdfshelf.core.pdf

import android.graphics.Bitmap
import java.io.File

/**
 * Scale [bitmap] down so its longest edge fits [maxEdgePx]; the bitmap itself is returned
 * unchanged when it already fits (the shared rule of the cover and page-thumb caches).
 */
internal fun scaleToFit(bitmap: Bitmap, maxEdgePx: Int): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxEdgePx) return bitmap
    val scale = maxEdgePx.toFloat() / longest
    val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
    val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, width, height, true)
}

/**
 * Page-1 thumbnail cache (PRD F2: cover cached on add). Covers live in the app-private
 * files dir keyed by book id, so removing a book can remove its cover.
 */
interface CoverStore {
    /** Scale down, encode as JPEG and return the absolute path, or null on failure. */
    fun save(bookId: String, cover: Bitmap): String?

    /** Decode a cover for display, null when the file is gone or unreadable. */
    fun load(path: String): Bitmap?

    /** Best-effort delete of the cover file for [bookId]. */
    fun delete(bookId: String)
}

class FileCoverStore(
    private val directory: File,
    private val maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
    private val jpegQuality: Int = DEFAULT_JPEG_QUALITY,
) : CoverStore {

    override fun save(bookId: String, cover: Bitmap): String? {
        val file = fileFor(bookId)
        return try {
            directory.mkdirs()
            val scaled = scaleToFit(cover, maxEdgePx)
            file.outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            }
            if (scaled !== cover) scaled.recycle()
            file.absolutePath
        } catch (_: java.io.IOException) {
            file.delete()
            null
        } catch (_: IllegalArgumentException) {
            // Recycled bitmap or impossible scale; nothing cached.
            file.delete()
            null
        }
    }

    override fun load(path: String): Bitmap? = try {
        android.graphics.BitmapFactory.decodeFile(path)
    } catch (_: OutOfMemoryError) {
        null
    }

    override fun delete(bookId: String) {
        fileFor(bookId).delete()
    }

    private fun fileFor(bookId: String) = File(directory, "$bookId.jpg")

    companion object {
        const val DEFAULT_MAX_EDGE_PX = 512
        const val DEFAULT_JPEG_QUALITY = 85
    }
}
