package com.qomarhsn.pdfshelf.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NightFilterTest {

    private fun rgb(values: FloatArray, r: Int, g: Int, b: Int): List<Int> {
        val out = NightFilter.apply(values, r, g, b)
        return listOf((out shr 16) and 0xFF, (out shr 8) and 0xFF, out and 0xFF)
    }

    @Test
    fun whitePaperBecomesBlackAndInkBecomesWhite() {
        val m = NightFilter.values(amoled = false)
        assertEquals(listOf(0, 0, 0), rgb(m, 255, 255, 255))
        assertEquals(listOf(255, 255, 255), rgb(m, 0, 0, 0))
    }

    @Test
    fun offWhitePaperStaysNearlyBlack() {
        val m = NightFilter.values(amoled = false)
        val paper = rgb(m, 250, 248, 240)
        assertTrue("paper should invert to near black, got $paper", paper.all { it in 0..14 })
    }

    @Test
    fun huesArePreservedNotJustNegated() {
        val m = NightFilter.values(amoled = false)
        // A plain negative would turn red into cyan; the hue rotation keeps red the dominant channel.
        val red = rgb(m, 200, 20, 20)
        assertTrue("red stays reddish, got $red", red[0] > red[1] && red[0] > red[2])
        val blue = rgb(m, 20, 20, 200)
        assertTrue("blue stays bluish, got $blue", blue[2] > blue[0] && blue[2] > blue[1])
        val green = rgb(m, 20, 160, 20)
        assertTrue("green stays greenish, got $green", green[1] >= green[0] && green[1] >= green[2])
    }

    @Test
    fun midGrayStaysMidGray() {
        val m = NightFilter.values(amoled = false)
        val gray = rgb(m, 128, 128, 128)
        assertTrue(gray.all { it in 124..131 })
    }

    @Test
    fun amoledCrushesTheDarkestLevelsToTrueBlack() {
        val m = NightFilter.values(amoled = true)
        assertEquals(listOf(0, 0, 0), rgb(m, 255, 255, 255))
        assertEquals(listOf(0, 0, 0), rgb(m, 250, 248, 240))
        assertEquals(listOf(255, 255, 255), rgb(m, 0, 0, 0))
        // Midtones survive the levels step, only slightly darker.
        val gray = rgb(m, 128, 128, 128)
        assertTrue(gray.all { it in 110..125 })
    }

    @Test
    fun matrixKeepsAlphaOpaque() {
        val m = NightFilter.values(amoled = true)
        assertEquals(0xFF, NightFilter.apply(m, 10, 200, 30) ushr 24)
    }

    @Test
    fun multiplyAppliesTheRightOperandFirst() {
        val invert = NightFilter.invert()
        val hue = NightFilter.hueRotate180()
        val combined = NightFilter.multiply(hue, invert)
        val r = 250
        val g = 248
        val b = 240
        val step = NightFilter.apply(invert, r, g, b)
        val two = NightFilter.apply(hue, (step shr 16) and 0xFF, (step shr 8) and 0xFF, step and 0xFF)
        val one = NightFilter.apply(combined, r, g, b)
        // The two-step rounds between steps; allow one level of drift per channel.
        listOf(0, 8, 16).forEach { shift ->
            assertTrue(kotlin.math.abs(((one shr shift) and 0xFF) - ((two shr shift) and 0xFF)) <= 1)
        }
    }
}
