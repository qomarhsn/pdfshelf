package com.qomarhsn.pdfshelf.core.pdf.crop

import android.graphics.Bitmap
import com.qomarhsn.pdfshelf.core.pdf.PdfSession
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders pages for crop analysis through a [PdfSession] (SPEC: long edge about
 * [ContentDetector.LONG_EDGE_TARGET]). Analysis bitmaps are transient — rendered fresh,
 * greyed, recycled; nothing enters the reader's caches, so analysis cannot crowd out the
 * pages on screen. Any render failure (engine error, heap too full right now) is a null
 * page, which the analyzer turns into a full-page PICTURE result.
 */
class PdfiumCropSource(private val session: PdfSession) : CropSource {

    override suspend fun gray(index: Int, longEdge: Int): GrayPage? {
        val size = session.pageSizes().getOrNull(index) ?: return null
        if (size.widthPt <= 0 || size.heightPt <= 0) return null
        val scale = longEdge.toFloat() / max(size.widthPt, size.heightPt).toFloat()
        val width = (size.widthPt * scale).toInt().coerceAtLeast(1)
        val height = (size.heightPt * scale).toInt().coerceAtLeast(1)
        val bitmap = try {
            session.render(index, width, height)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        } catch (_: OutOfMemoryError) {
            return null
        }
        try {
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val gray = FloatArray(pixels.size)
            for (i in pixels.indices) {
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                // Rec. 601 luminance: the detector reasons in perceptual grays.
                gray[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            }
            return GrayPage(gray, width, height)
        } finally {
            bitmap.recycle()
        }
    }
}