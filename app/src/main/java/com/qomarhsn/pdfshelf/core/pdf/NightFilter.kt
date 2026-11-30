package com.qomarhsn.pdfshelf.core.pdf

/**
 * Night mode for rendered pages (PRD F5, UX night mode): a hue-preserving inversion applied
 * with a ColorMatrix at draw time, never a re-render. White paper becomes black while colored
 * images keep their hue instead of turning into a raw negative. The AMOLED variant adds a
 * levels step that crushes the darkest levels to true black.
 *
 * Matrices use the android.graphics.ColorMatrix layout: 20 floats, row-major, 4x5, offsets in
 * 0..255 units. The math is plain Kotlin so it is unit-testable on the JVM.
 */
object NightFilter {

    /** Darkest output levels forced to black by the AMOLED variant. */
    private const val AMOLED_CRUSH = 12f

    fun values(amoled: Boolean): FloatArray {
        val base = multiply(hueRotate180(), invert())
        return if (amoled) multiply(levels(AMOLED_CRUSH), base) else base
    }

    /** Plain negative: lightness inverted, hues shifted to their complement. */
    fun invert(): FloatArray = floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    )

    /**
     * Hue rotation by 180 degrees around the gray axis (SVG feColorMatrix hueRotate formula).
     * Applied after [invert] it puts every hue back where it was while keeping the inverted lightness.
     */
    fun hueRotate180(): FloatArray = floatArrayOf(
        -0.574f, 1.430f, 0.144f, 0f, 0f,
        0.426f, 0.430f, 0.144f, 0f, 0f,
        0.426f, 1.430f, -0.856f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Linear levels: input [crush] maps to 0, 255 stays 255. */
    private fun levels(crush: Float): FloatArray {
        val scale = 255f / (255f - crush)
        val offset = -crush * scale
        return floatArrayOf(
            scale, 0f, 0f, 0f, offset,
            0f, scale, 0f, 0f, offset,
            0f, 0f, scale, 0f, offset,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Matrix applying [b] first and then [a]. */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0 until 4) {
            for (column in 0 until 5) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += a[row * 5 + k] * b[k * 5 + column]
                }
                if (column == 4) sum += a[row * 5 + 4]
                out[row * 5 + column] = sum
            }
        }
        return out
    }

    /** Applies a ColorMatrix to an opaque color; result is packed 0xAARRGGBB. */
    fun apply(values: FloatArray, r: Int, g: Int, b: Int): Int {
        fun channel(row: Int): Int {
            val v = values[row * 5] * r + values[row * 5 + 1] * g + values[row * 5 + 2] * b +
                values[row * 5 + 3] * 255f + values[row * 5 + 4]
            return v.coerceIn(0f, 255f).toInt()
        }
        return (channel(0) shl 16) or (channel(1) shl 8) or channel(2) or (0xFF shl 24)
    }
}
