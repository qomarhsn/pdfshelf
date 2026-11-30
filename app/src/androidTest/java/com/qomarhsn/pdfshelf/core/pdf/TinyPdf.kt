package com.qomarhsn.pdfshelf.core.pdf

import java.io.ByteArrayOutputStream

/**
 * Deterministic one-page PDF built byte by byte with a correct xref table, so the inspector
 * tests do not depend on fixture files pushed to the device.
 */
object TinyPdf {

    /** A valid 1-page PDF with embedded title [title] and the text [text] drawn on the page. */
    fun bytes(title: String = "Pdfshelf Tiny", text: String = "Hello Pdfshelf"): ByteArray {
        val content = "BT /F1 12 Tf 20 50 Td ($text) Tj ET\n".toByteArray(Charsets.US_ASCII)
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 100] /Contents 4 0 R " +
                "/Resources << /Font << /F1 5 0 R >> >> >>",
            "<< /Length ${content.size} >>\nstream\n${content.toString(Charsets.US_ASCII)}endstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
            "<< /Title ($title) /Producer (pdfshelf-test) >>",
        )

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.US_ASCII))
        val offsets = mutableListOf<Int>()
        objects.forEachIndexed { index, dict ->
            offsets += out.size()
            out.write("${index + 1} 0 obj\n".toByteArray(Charsets.US_ASCII))
            out.write(dict.toByteArray(Charsets.US_ASCII))
            out.write("\nendobj\n".toByteArray(Charsets.US_ASCII))
        }
        val xrefOffset = out.size()
        out.write("xref\n0 ${objects.size + 1}\n".toByteArray(Charsets.US_ASCII))
        out.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        offsets.forEach { offset ->
            out.write("%010d 00000 n \n".format(offset).toByteArray(Charsets.US_ASCII))
        }
        out.write(
            ("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info 6 0 R >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n").toByteArray(Charsets.US_ASCII),
        )
        return out.toByteArray()
    }

    /** Bytes that no PDF parser accepts. */
    fun garbage(): ByteArray = "this is definitely not a pdf".toByteArray(Charsets.US_ASCII)
}
