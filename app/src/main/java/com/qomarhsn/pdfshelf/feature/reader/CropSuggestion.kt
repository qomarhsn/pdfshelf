package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.datastore.CropBookPreferences
import com.qomarhsn.pdfshelf.core.pdf.crop.CropConfidence
import com.qomarhsn.pdfshelf.core.pdf.crop.Detection

/**
 * Decides whether a first-open scanned book should hint at Crop margins (UX fix). Pure so the
 * rules are JVM-tested: only library books, only when the user has made no choice for the book,
 * only when the global default would leave crop off, and only when the current page looks
 * like an image-only text page with substantial margins.
 */
object CropSuggestion {

    /** Content box below this fraction of the page counts as "big margins" (in doubt, keep quiet). */
    const val MAX_CONTENT_AREA = 0.85f

    fun looksLikeScannedTextPage(hasText: Boolean, detection: Detection?): Boolean {
        if (hasText || detection == null) return false
        if (detection.confidence != CropConfidence.OK && detection.confidence != CropConfidence.LOW) return false
        val area = detection.box.width * detection.box.height
        return area in 0f..MAX_CONTENT_AREA
    }

    fun shouldShow(
        hasText: Boolean,
        detection: Detection?,
        inLibrary: Boolean,
        promptCount: Int,
        choice: Boolean?,
        defaultEnabled: Boolean,
    ): Boolean = inLibrary &&
        promptCount < CropBookPreferences.MAX_PROMPT_OPENS &&
        choice == null &&
        !defaultEnabled &&
        looksLikeScannedTextPage(hasText, detection)
}
