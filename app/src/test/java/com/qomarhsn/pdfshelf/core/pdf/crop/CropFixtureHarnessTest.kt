package com.qomarhsn.pdfshelf.core.pdf.crop

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The fixture harness (plan M2): runs the detector over every PGM in `.plan/fixtures/crop`,
 * writes red-boxed PPM copies and per-book PNG contact sheets to `.plan/crop-debug/harness`, and
 * prints/writes a report. AMENDED at plan approval: a skipped run is not a pass — missing
 * fixtures FAIL this test; it never self-skips. The real gate is the human eye on the
 * contact sheets; the assertion at the end is the tuning target, not the product.
 */
class CropFixtureHarnessTest {

    /** The repo's `.plan/fixtures/crop`, found from the module dir Gradle runs tests in. */
    private val fixtures = findDir(".plan/fixtures/crop")

    /**
     * `.plan/crop-debug/harness` beside the fixtures' `.plan` folder. The harness owns only
     * this subfolder: it is wiped on every run, and the rest of `crop-debug` (device
     * screenshots, notes) must survive a test run.
     */
    private val out = File(File(fixtures.parentFile.parentFile, "crop-debug"), "harness")

    private fun findDir(relative: String): File {
        var dir = File(System.getProperty("user.dir"))
        repeat(4) {
            val candidate = File(dir, relative)
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile ?: return@repeat
        }
        return File(relative) // missing on purpose — the harness check reports it
    }

    /** Box edge within this distance of the page edge counts as "touching an edge". */
    private val edgeEpsilon = 0.01f

    @Test
    fun runAllFixtures() {
        check(fixtures.isDirectory) { "fixtures missing — see .plan/crop-margins.md step 1" }
        val pgms = fixtures.listFiles { f -> f.extension == "pgm" }!!.sortedBy { it.name }
        check(pgms.isNotEmpty()) { "no PGM pages in ${fixtures.path}" }
        out.deleteRecursively()
        out.mkdirs()

        class Stat(var ok: Int = 0, var low: Int = 0, var blank: Int = 0, var picture: Int = 0)
        val perBook = LinkedHashMap<String, Stat>()
        val sheets = LinkedHashMap<String, MutableList<SheetCell>>()
        val suspicious = mutableListOf<String>()
        val lines = mutableListOf<String>()
        var totalMs = 0L

        fun emit(line: String) {
            lines += line
            println(line)
        }

        emit("%-26s %-8s %-38s %6s %8s".format("page", "conf", "box", "ms", "reject"))
        for (f in pgms) {
            val img = readPgm(f)
            val t0 = System.nanoTime()
            val d = ContentDetector.detect(img.data, img.width, img.height)
            val ms = (System.nanoTime() - t0) / 1_000_000
            totalMs += ms

            val book = f.name.substringBeforeLast('-')
            perBook.getOrPut(book) { Stat() }.let { stat ->
                when (d.confidence) {
                    CropConfidence.OK -> stat.ok++
                    CropConfidence.LOW -> stat.low++
                    CropConfidence.BLANK -> stat.blank++
                    CropConfidence.PICTURE -> stat.picture++
                }
            }
            writePpmWithBox(File(out, f.nameWithoutExtension + ".ppm"), img, d.box)
            val tag = if (d.confidence == CropConfidence.OK) "" else " ${d.confidence}"
            sheets.getOrPut(book) { mutableListOf() }
                .add(SheetCell(f.nameWithoutExtension, img, d.box, tag))

            emit(
                "%-26s %-8s %-38s %6d %8.3f".format(
                    f.name,
                    d.confidence,
                    fmt(d.box),
                    ms,
                    d.rejectedInk,
                ),
            )

            val touchesEdge = d.confidence != CropConfidence.BLANK &&
                d.confidence != CropConfidence.PICTURE &&
                (d.box.left < edgeEpsilon || d.box.top < edgeEpsilon ||
                    d.box.right > 1f - edgeEpsilon || d.box.bottom > 1f - edgeEpsilon)
            if (d.confidence != CropConfidence.OK || touchesEdge) {
                val why = buildList {
                    if (d.confidence != CropConfidence.OK) add(d.confidence.name)
                    if (touchesEdge) add("box touches edge")
                }.joinToString(", ")
                suspicious += "${f.name}: $why box=${fmt(d.box)}"
            }

            // Loose-ink audit: dark pixels outside the detected box are potential clipped
            // content (peeled borders and dropped dust show up here on purpose — each one
            // is eyeballed). Absolute clip census, unlike the thumbnail eye check.
            val darkT = 0.45f * d.paper / 255f
            var outside = 0
            var outsideMinX = Int.MAX_VALUE
            var outsideMaxX = Int.MIN_VALUE
            var outsideMinY = Int.MAX_VALUE
            var outsideMaxY = Int.MIN_VALUE
            for (y in 0 until img.height) {
                for (x in 0 until img.width) {
                    if (img.data[y * img.width + x] >= darkT) continue
                    val inBox = x >= d.box.left * img.width && x <= d.box.right * img.width &&
                        y >= d.box.top * img.height && y <= d.box.bottom * img.height
                    if (!inBox) {
                        outside++
                        if (x < outsideMinX) outsideMinX = x
                        if (x > outsideMaxX) outsideMaxX = x
                        if (y < outsideMinY) outsideMinY = y
                        if (y > outsideMaxY) outsideMaxY = y
                    }
                }
            }
            if (outside > 0) {
                val region = "x ${outsideMinX / img.width.toFloat()}..${outsideMaxX / img.width.toFloat()}" +
                    " y ${outsideMinY / img.height.toFloat()}..${outsideMaxY / img.height.toFloat()}"
                emit(
                    "%-26s AUDIT    dark ink outside box: %5d px at %s".format(f.name, outside, region),
                )
            }
        }

        sheets.forEach { (book, cells) -> writeContactSheet(File(out, "$book-sheet.png"), cells) }

        emit("")
        perBook.forEach { (book, s) ->
            emit("$book: OK=${s.ok} LOW=${s.low} BLANK=${s.blank} PICTURE=${s.picture}")
        }
        emit("")
        val low = perBook.values.sumOf { it.low }
        emit("PROCESSED=${pgms.size} totalMs=$totalMs avgMs=${totalMs / pgms.size} LOW=$low")
        emit("SUSPICIOUS (${suspicious.size}):")
        suspicious.forEach { emit("  $it") }

        File(out, "report.txt").writeText(lines.joinToString("\n") + "\n")

        // Tuning gate from the plan; the eye check is the real verdict.
        assertEquals("LOW pages found — see .plan/crop-debug/harness/report.txt", 0, low)
    }

    private fun fmt(box: com.qomarhsn.pdfshelf.core.pdf.PageRect): String =
        "(l=%.3f t=%.3f r=%.3f b=%.3f)".format(box.left, box.top, box.right, box.bottom)
}
