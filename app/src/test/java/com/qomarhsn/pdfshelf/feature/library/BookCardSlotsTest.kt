package com.qomarhsn.pdfshelf.feature.library

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToInt

/**
 * The fixed slot math that keeps book cards equal-height (user-approved UI-7): a slot holds
 * exactly its lines' worth of line height, scaled by the user's font scale — so 200% text
 * grows the slot instead of clipping the title.
 */
class BookCardSlotsTest {

    @Test
    fun titleSlotHoldsTwoLinesAtDefaultScale() {
        // Material3 titleSmall lineHeight = 20sp -> a 2-line slot is 40dp at font scale 1.
        assertEquals(40f, BookCardSlots.slotHeightDp(20f, BookCardSlots.TITLE_LINES, 1f), 0f)
    }

    @Test
    fun slotGrowsWithTheUserFontScale() {
        assertEquals(80f, BookCardSlots.slotHeightDp(20f, BookCardSlots.TITLE_LINES, 2f), 0f)
    }

    @Test
    fun footerSlotHoldsOneLine() {
        // Material3 bodySmall lineHeight = 16sp -> a 1-line slot is 16dp.
        assertEquals(16f, BookCardSlots.slotHeightDp(16f, BookCardSlots.META_LINES, 1f), 0f)
    }

    @Test
    fun imageSlotIsThreeOverFour() {
        assertEquals(0.75f, BookCardSlots.IMAGE_ASPECT, 1e-6f)
        assertEquals(4, (1f / BookCardSlots.IMAGE_ASPECT * 3).roundToInt())
    }
}
