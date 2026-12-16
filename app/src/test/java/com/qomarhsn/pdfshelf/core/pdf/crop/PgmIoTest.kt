package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** IO round-trip for the fixture harness (plan M2-T1/T2). */
class PgmIoTest {

    @Test
    fun pgmRoundTrip() {
        val dir = Files.createTempDirectory("crop-harness").toFile()
        // Hand-written 4x3 P5, maxval 255: corner black, opposite corner 128.
        val file = File(dir, "tiny.pgm")
        file.writeBytes(
            "P5\n4 3\n255\n".toByteArray() +
                byteArrayOf(
                    0, -1, -1, -1, // -1 == 0xFF unsigned
                    -1, -1, -1, -1,
                    -1, -1, -1, 0x80.toByte(),
                ),
        )

        val img = readPgm(file)

        assertEquals(4, img.width)
        assertEquals(3, img.height)
        assertEquals(0f, img[0, 0], 1e-6f)
        assertEquals(1f, img[1, 0], 1e-6f)
        assertEquals(128f / 255f, img[3, 2], 1e-6f)
    }

    @Test
    fun ppmWithBoxHasHeaderAndBytes() {
        val dir = Files.createTempDirectory("crop-harness").toFile()
        val img = GrayImage(4, 3).also { it.fill(1f) }
        val out = File(dir, "tiny.ppm")

        writePpmWithBox(out, img, PageRect(0f, 0f, 1f, 1f), strokePx = 1)

        val bytes = out.readBytes()
        assertEquals("P6", bytes.copyOfRange(0, 2).decodeToString())
        assertEquals("P6\n4 3\n255\n".length + 4 * 3 * 3, bytes.size)
    }
}
