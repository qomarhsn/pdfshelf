package com.qomarhsn.pdfshelf.feature.reader

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.pdf.PageRect

/**
 * The five highlight colours (PRD F7). The index is what the database stores, so the order
 * must never change: new colours go at the end. Soft, paper-friendly tones that still read
 * against an inverted night page.
 */
object HighlightPalette {
    val colors = listOf(
        0xFFFFD54F.toInt(), // amber
        0xFFA5D6A7.toInt(), // sage
        0xFF90CAF9.toInt(), // sky
        0xFFF48FB1.toInt(), // rose
        0xFFFFAB91.toInt(), // peach
    )

    val size: Int get() = colors.size

    fun color(index: Int): Int = colors[index.coerceIn(0, colors.lastIndex)]

    @StringRes
    fun label(index: Int): Int = when (index.coerceIn(0, colors.lastIndex)) {
        0 -> R.string.highlight_amber
        1 -> R.string.highlight_sage
        2 -> R.string.highlight_sky
        3 -> R.string.highlight_rose
        else -> R.string.highlight_peach
    }
}

/** A saved highlight as drawn on its page. */
@Immutable
data class HighlightMark(
    val id: String,
    val page: Int,
    val colorIndex: Int,
    val rects: List<PageRect>,
    val hasNote: Boolean = false,
)

/** One search match as drawn on its page; [active] is the match the reader is on. */
@Immutable
data class SearchMark(val page: Int, val rects: List<PageRect>, val active: Boolean)
