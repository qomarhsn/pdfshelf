package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.crop.CropConfidence
import com.qomarhsn.pdfshelf.core.pdf.crop.Detection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CropSuggestionTest {

    private fun detection(
        box: PageRect = PageRect(0.15f, 0.1f, 0.85f, 0.9f),
        confidence: CropConfidence = CropConfidence.OK,
    ) = Detection(box = box, paper = 245, confidence = confidence, rejectedInk = 0f)

    @Test
    fun scannedPageWithBigMarginsIsSuggested() {
        assertTrue(CropSuggestion.looksLikeScannedTextPage(hasText = false, detection = detection()))
    }

    @Test
    fun textBasedPagesAreNeverSuggested() {
        assertFalse(CropSuggestion.looksLikeScannedTextPage(hasText = true, detection = detection()))
        assertFalse(
            CropSuggestion.shouldShow(
                hasText = true,
                detection = detection(),
                inLibrary = true,
                promptCount = 0,
                choice = null,
                defaultEnabled = false,
            ),
        )
    }

    @Test
    fun pictureBlankAndTightPagesAreNotSuggested() {
        assertFalse(
            CropSuggestion.looksLikeScannedTextPage(
                hasText = false,
                detection = detection(confidence = CropConfidence.PICTURE),
            ),
        )
        assertFalse(
            CropSuggestion.looksLikeScannedTextPage(
                hasText = false,
                detection = detection(confidence = CropConfidence.BLANK),
            ),
        )
        // Content nearly fills the page: no big margins to crop.
        assertFalse(
            CropSuggestion.looksLikeScannedTextPage(
                hasText = false,
                detection = detection(box = PageRect(0.02f, 0.02f, 0.98f, 0.98f)),
            ),
        )
        assertFalse(CropSuggestion.looksLikeScannedTextPage(hasText = false, detection = null))
    }

    @Test
    fun suggestionNeedsNoPriorChoicePromptOrDefault() {
        val scanned = detection()
        assertTrue(
            CropSuggestion.shouldShow(
                hasText = false,
                detection = scanned,
                inLibrary = true,
                promptCount = 0,
                choice = null,
                defaultEnabled = false,
            ),
        )
        assertFalse(
            CropSuggestion.shouldShow(
                hasText = false,
                detection = scanned,
                inLibrary = false,
                promptCount = 0,
                choice = null,
                defaultEnabled = false,
            ),
        )
        assertFalse(
            CropSuggestion.shouldShow(
                hasText = false,
                detection = scanned,
                inLibrary = true,
                promptCount = 3,
                choice = null,
                defaultEnabled = false,
            ),
        )
        assertFalse(
            CropSuggestion.shouldShow(
                hasText = false,
                detection = scanned,
                inLibrary = true,
                promptCount = 0,
                choice = false,
                defaultEnabled = false,
            ),
        )
        assertFalse(
            CropSuggestion.shouldShow(
                hasText = false,
                detection = scanned,
                inLibrary = true,
                promptCount = 0,
                choice = true,
                defaultEnabled = false,
            ),
        )
        assertFalse(
            CropSuggestion.shouldShow(
                hasText = false,
                detection = scanned,
                inLibrary = true,
                promptCount = 0,
                choice = null,
                defaultEnabled = true,
            ),
        )
    }

    @Test
    fun suggestionIsAllowedForTheFirstThreeOpensOnly() {
        val scanned = detection()
        assertTrue(
            CropSuggestion.shouldShow(false, scanned, true, promptCount = 0, choice = null, defaultEnabled = false),
        )
        assertTrue(
            CropSuggestion.shouldShow(false, scanned, true, promptCount = 1, choice = null, defaultEnabled = false),
        )
        assertTrue(
            CropSuggestion.shouldShow(false, scanned, true, promptCount = 2, choice = null, defaultEnabled = false),
        )
        assertFalse(
            CropSuggestion.shouldShow(false, scanned, true, promptCount = 3, choice = null, defaultEnabled = false),
        )
    }
}
