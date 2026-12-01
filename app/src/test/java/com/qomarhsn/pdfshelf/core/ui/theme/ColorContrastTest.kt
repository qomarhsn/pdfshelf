package com.qomarhsn.pdfshelf.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * WCAG 2.1 AA contrast pins for the three static palettes (UX.md: AA contrast is a
 * requirement). Normal text needs 4.5:1; these test the pairs the app actually renders
 * text in: body text on the surface containers, secondary text (onSurfaceVariant), and
 * accent text (primary, as used by section headers and active labels). Dynamic colour
 * schemes are supplied by the system and cannot be pinned here.
 */
class ColorContrastTest {

    private fun luminance(c: Color): Double {
        fun channel(value: Float): Double {
            val v = value.toDouble()
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    private fun ratio(foreground: Color, background: Color): Double {
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun assertReadable(foreground: Color, background: Color, what: String) {
        val r = ratio(foreground, background)
        assertTrue("$what: contrast ${"%.2f".format(r)} must be >= 4.5", r >= 4.5)
    }

    private fun ColorScheme.textSurfaces(): List<Pair<Color, String>> = listOf(
        surface to "surface",
        background to "background",
        surfaceContainerLowest to "surfaceContainerLowest",
        surfaceContainerLow to "surfaceContainerLow",
        surfaceContainer to "surfaceContainer",
        surfaceContainerHigh to "surfaceContainerHigh",
        surfaceContainerHighest to "surfaceContainerHighest",
    )

    private fun assertBodyText(scheme: ColorScheme, name: String) {
        scheme.textSurfaces().forEach { (surfaceColor, surfaceName) ->
            assertReadable(scheme.onSurface, surfaceColor, "$name onSurface on $surfaceName")
            assertReadable(scheme.onSurfaceVariant, surfaceColor, "$name onSurfaceVariant on $surfaceName")
            assertReadable(scheme.onBackground, surfaceColor, "$name onBackground on $surfaceName")
        }
    }

    private fun assertAccent(scheme: ColorScheme, name: String) {
        assertReadable(scheme.primary, scheme.surface, "$name primary on surface")
        assertReadable(scheme.onPrimary, scheme.primary, "$name onPrimary on primary")
        assertReadable(scheme.onError, scheme.error, "$name onError on error")
    }

    @Test
    fun `light palette body text is AA readable on every surface`() {
        assertBodyText(LightColorScheme, "light")
    }

    @Test
    fun `dark palette body text is AA readable on every surface`() {
        assertBodyText(DarkColorScheme, "dark")
    }

    @Test
    fun `amoled palette body text is AA readable on every surface`() {
        assertBodyText(DarkAmoledColorScheme, "amoled")
    }

    @Test
    fun `accent and error pairs are AA readable in all palettes`() {
        assertAccent(LightColorScheme, "light")
        assertAccent(DarkColorScheme, "dark")
        assertAccent(DarkAmoledColorScheme, "amoled")
    }
}
