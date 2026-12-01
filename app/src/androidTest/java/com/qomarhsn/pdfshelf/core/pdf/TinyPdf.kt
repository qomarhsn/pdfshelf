package com.qomarhsn.pdfshelf.core.pdf

import java.io.ByteArrayOutputStream

/**
 * Deterministic PDF built byte by byte with a correct xref table, so engine tests do not
 * depend on fixture files pushed to the device. Pages are 200x100 pt (MediaBox) with one
 * line of Helvetica text; each page may carry a /Rotate value and its own MediaBox, and the
 * document may carry a nested outline or no pages at all.
 */
object TinyPdf {

    /** One outline entry: title, zero-based page index, optional children. */
    data class Item(val title: String, val page: Int, val children: List<Item> = emptyList())

    /**
     * [mediaBox] overrides the default 200x100 pt page (M8 edge cases: huge, long and degenerate
     * pages); the text line is drawn at 20,50 regardless, like a real-world odd-size export.
     */
    data class Page(
        val text: String = "Hello Pdfshelf",
        val rotate: Int = 0,
        val mediaBox: Pair<Int, Int>? = null,
    )

    /** Single page, no outline: the shape the inspector tests use. */
    fun bytes(title: String = "Pdfshelf Tiny", text: String = "Hello Pdfshelf"): ByteArray =
        document(pages = listOf(Page(text)), title = title)

    fun document(pages: List<Page>, title: String = "Pdfshelf Tiny", outline: List<Item> = emptyList()): ByteArray {
        // Object numbers: 1 catalog, 2 pages tree, then per page: page + content. Then font, outlines, items, info.
        val objects = mutableListOf<String>()
        fun add(dict: String): Int {
            objects += dict
            return objects.size // 1-based object number
        }
        val fontRef = 2 + pages.size * 2 + 1
        val outlineRootRef = fontRef + 1
        val firstItemRef = outlineRootRef + 1

        add("<< /Type /Catalog /Pages 2 0 R /Outlines $outlineRootRef 0 R >>") // 1
        val kids = pages.indices.joinToString(" ") { "${3 + it * 2} 0 R" }
        add("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>") // 2

        val pageRefs = mutableListOf<Int>()
        pages.forEachIndexed { index, page ->
            val pageRef = 3 + index * 2
            val contentRef = pageRef + 1
            val rotate = if (page.rotate != 0) " /Rotate ${page.rotate}" else ""
            val (boxWidth, boxHeight) = page.mediaBox ?: (200 to 100)
            add(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $boxWidth $boxHeight]$rotate /Contents $contentRef 0 R " +
                    "/Resources << /Font << /F1 $fontRef 0 R >> >> >>",
            )
            val content = "BT /F1 12 Tf 20 50 Td (${page.text}) Tj ET\n".toByteArray(Charsets.US_ASCII)
            add(
                "<< /Length ${content.size} >>\nstream\n${content.toString(Charsets.US_ASCII)}endstream",
            )
            pageRefs += pageRef
        }
        add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>") // fontRef

        // Flatten the outline tree: every item gets an object number in document order.
        val numbers = HashMap<Item, Int>()
        var next = firstItemRef
        fun assign(items: List<Item>, parent: Int) {
            items.forEachIndexed { i, item ->
                numbers[item] = next++
                assign(item.children, numbers.getValue(item))
            }
        }
        assign(outline, outlineRootRef)
        val infoRef = next

        fun itemDict(item: Item, parent: Int, siblings: List<Item>, index: Int): String {
            val prev = if (index > 0) " /Prev ${numbers.getValue(siblings[index - 1])} 0 R" else ""
            val nextLink = if (index < siblings.size - 1) " /Next ${numbers.getValue(siblings[index + 1])} 0 R" else ""
            val children = if (item.children.isNotEmpty()) {
                " /First ${numbers.getValue(item.children.first())} 0 R /Last ${numbers.getValue(item.children.last())} 0 R" +
                    " /Count ${item.children.size}"
            } else {
                ""
            }
            return "<< /Title (${item.title}) /Parent $parent 0 R$prev$nextLink$children " +
                "/Dest [${pageRefs[item.page]} 0 R /XYZ 0 100 0] >>"
        }

        val outlineRoot = if (outline.isEmpty()) {
            "<< /Type /Outlines /Count 0 >>"
        } else {
            "<< /Type /Outlines /First ${numbers.getValue(outline.first())} 0 R " +
                "/Last ${numbers.getValue(outline.last())} 0 R /Count ${outline.size} >>"
        }
        add(outlineRoot)
        fun emit(items: List<Item>, parent: Int) {
            items.forEachIndexed { i, item ->
                add(itemDict(item, parent, items, i))
                emit(item.children, numbers.getValue(item))
            }
        }
        emit(outline, outlineRootRef)
        check(infoRef == objects.size + 1) { "info numbering drifted: $infoRef vs ${objects.size + 1}" }
        add("<< /Title ($title) /Producer (pdfshelf-test) >>")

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
            ("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info $infoRef 0 R >>\n" +
                "startxref\n$xrefOffset\n%%EOF\n").toByteArray(Charsets.US_ASCII),
        )
        return out.toByteArray()
    }

    /** Bytes that no PDF parser accepts. */
    fun garbage(): ByteArray = "this is definitely not a pdf".toByteArray(Charsets.US_ASCII)
}
