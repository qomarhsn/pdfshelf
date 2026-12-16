package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * PGM/PPM IO for the fixture harness (test sources only — never shipped). Reads the P5 pages
 * of `.plan/fixtures/crop`, writes red-boxed P6 copies and PNG contact sheets to
 * `.plan/crop-debug`. Plain JVM imaging; nothing here runs on a device.
 */

/** Reads a binary P5 PGM (maxval 255, comments allowed) as 0..1 grayscale. */
fun readPgm(file: File): GrayImage {
    RandomAccessFile(file, "r").use { raf ->
        val magic = readToken(raf)
        check(magic == "P5") { "${file.name}: not a binary PGM (got $magic)" }
        val width = readToken(raf).toInt()
        val height = readToken(raf).toInt()
        val maxval = readToken(raf).toInt()
        check(maxval == 255) { "${file.name}: only maxval 255 is supported (got $maxval)" }
        val data = FloatArray(width * height)
        val bytes = ByteArray(width * height)
        raf.readFully(bytes)
        for (i in bytes.indices) data[i] = (bytes[i].toInt() and 0xFF) / 255f
        return GrayImage(width, height, data)
    }
}

/** One whitespace-delimited PNM header token, skipping `#` comments. */
private fun readToken(raf: RandomAccessFile): String {
    val sb = StringBuilder()
    while (true) {
        val c = raf.read()
        if (c == -1) break
        if (c == '#'.code) {
            while (true) {
                val eol = raf.read()
                if (eol == -1 || eol == '\n'.code) break
            }
            continue
        }
        if (Character.isWhitespace(c)) {
            if (sb.isNotEmpty()) break
            continue
        }
        sb.append(c.toChar())
    }
    return sb.toString()
}

/** Writes a P6 copy of [img] with the crop box stroked in red. */
fun writePpmWithBox(file: File, img: GrayImage, box: PageRect, strokePx: Int = 3) {
    val w = img.width
    val h = img.height
    val rgb = ByteArray(w * h * 3)
    for (i in 0 until w * h) {
        val g = (img.data[i].coerceIn(0f, 1f) * 255f).roundToInt().toByte()
        rgb[i * 3] = g
        rgb[i * 3 + 1] = g
        rgb[i * 3 + 2] = g
    }
    strokeBox(rgb, w, h, box, strokePx)
    file.parentFile?.mkdirs()
    file.writeBytes("P6\n$w $h\n255\n".toByteArray() + rgb)
}

/** Paints a red rectangle border for [box] (page fractions) onto an RGB byte buffer. */
private fun strokeBox(rgb: ByteArray, w: Int, h: Int, box: PageRect, strokePx: Int) {
    val left = (box.left * w).roundToInt().coerceIn(0, w - 1)
    val top = (box.top * h).roundToInt().coerceIn(0, h - 1)
    val right = (box.right * w).roundToInt().coerceIn(0, w - 1)
    val bottom = (box.bottom * h).roundToInt().coerceIn(0, h - 1)
    val stroke = max(1, strokePx)
    fun paint(x: Int, y: Int) {
        if (x < 0 || y < 0 || x >= w || y >= h) return
        val i = (y * w + x) * 3
        rgb[i] = 255.toByte() // red channel; P6 bytes are unsigned when read back
        rgb[i + 1] = 0
        rgb[i + 2] = 0
    }
    // Horizontal strokes of the border.
    for (y in top until min(top + stroke, bottom + 1)) for (x in left..right) paint(x, y)
    for (y in max(bottom - stroke + 1, top)..bottom) for (x in left..right) paint(x, y)
    // Vertical strokes of the border.
    for (x in left until min(left + stroke, right + 1)) for (y in top..bottom) paint(x, y)
    for (x in max(right - stroke + 1, left)..right) for (y in top..bottom) paint(x, y)
}

/** One contact-sheet cell: a page thumbnail, its box and its name. */
class SheetCell(val name: String, val img: GrayImage, val box: PageRect, val tag: String = "")

/**
 * Writes a PNG grid of [cells] (a book's pages, in order), each with its red box and its
 * name underneath — the user's eye-check surface for "0 clipped pages". Plain AWT imaging.
 */
fun writeContactSheet(file: File, cells: List<SheetCell>, columns: Int = 6, cellWidth: Int = 180) {
    require(cells.isNotEmpty()) { "empty contact sheet" }
    val rows = (cells.size + columns - 1) / columns
    val pad = 6
    val labelH = 18
    val scaled = cells.map { c ->
        Triple(c, cellWidth, (c.img.height * cellWidth.toFloat() / c.img.width).roundToInt())
    }
    val rowHeights = (0 until rows).map { r ->
        scaled.subList(r * columns, minOf(cells.size, (r + 1) * columns)).maxOf { it.third }
    }
    val sheetW = columns * (cellWidth + pad) + pad
    val sheetH = rows * (labelH + pad) + rowHeights.sum() + pad
    val sheet = java.awt.image.BufferedImage(sheetW, sheetH, java.awt.image.BufferedImage.TYPE_INT_RGB)
    val g = sheet.createGraphics()
    g.color = java.awt.Color.WHITE
    g.fillRect(0, 0, sheetW, sheetH)
    g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 11)

    var y = pad
    for (r in 0 until rows) {
        val rowCells = scaled.subList(r * columns, minOf(cells.size, (r + 1) * columns))
        for ((i, entry) in rowCells.withIndex()) {
            val (c, w, h) = entry
            val x = pad + i * (cellWidth + pad)
            val thumb = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
            for (py in 0 until h) {
                val sy = min(c.img.height - 1, py * c.img.height / h)
                for (px in 0 until w) {
                    val sx = min(c.img.width - 1, px * c.img.width / w)
                    val v = (c.img.data[sy * c.img.width + sx].coerceIn(0f, 1f) * 255f).roundToInt()
                    thumb.setRGB(px, py, (v shl 16) or (v shl 8) or v)
                }
            }
            val tg = thumb.createGraphics()
            tg.color = java.awt.Color.RED
            tg.stroke = java.awt.BasicStroke(2f)
            val left = (c.box.left * w).roundToInt()
            val top = (c.box.top * h).roundToInt()
            tg.drawRect(
                left,
                top,
                ((c.box.right - c.box.left) * w).roundToInt().coerceAtLeast(1),
                ((c.box.bottom - c.box.top) * h).roundToInt().coerceAtLeast(1),
            )
            tg.dispose()
            g.drawImage(thumb, x, y, null)
            g.color = java.awt.Color.BLACK
            g.drawString(c.name + c.tag, x, y + h + 13)
        }
        y += rowHeights[r] + labelH + pad
    }
    g.dispose()
    file.parentFile?.mkdirs()
    javax.imageio.ImageIO.write(sheet, "png", file)
}
