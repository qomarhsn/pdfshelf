package com.qomarhsn.pdfshelf.core.pdf

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.math.roundToInt

/**
 * PdfiumEngine on device (x86_64 Waydroid): open outcomes, rotated page sizes, outline mapping,
 * and the negative-offset tile render the reader's zoomed tiles rely on.
 */
class PdfiumEngineTest {

    private lateinit var engine: PdfiumEngine
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        engine = PdfiumEngine(context.contentResolver)
    }

    private fun writeTemp(name: String, bytes: ByteArray): File =
        File(context.cacheDir, name).apply { writeBytes(bytes) }

    private fun uriOf(file: File) = android.net.Uri.fromFile(file).toString()

    private fun assetUri(name: String): String {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("fixtures/$name").use { it.readBytes() }
        return uriOf(writeTemp(name, bytes))
    }

    private fun OpenOutcome.opened(): PdfSession = (this as? OpenOutcome.Opened)?.session
        ?: error("expected Opened, got $this")

    @Test
    fun openReportsPageCountAndRotatedSizes() = runBlocking {
        val uri = uriOf(
            writeTemp(
                "tiny-multi.pdf",
                TinyPdf.document(
                    pages = listOf(TinyPdf.Page(), TinyPdf.Page(rotate = 90), TinyPdf.Page(rotate = 270)),
                ),
            ),
        )

        val session = engine.open(uri).opened()
        try {
            assertEquals(3, session.pageCount)
            val sizes = session.pageSizes()
            assertEquals(3, sizes.size)
            assertEquals(PdfPageSize(200, 100), sizes[0])
            assertEquals("rotated 90 swaps the axes", PdfPageSize(100, 200), sizes[1])
            assertEquals(PdfPageSize(100, 200), sizes[2])
        } finally {
            session.close()
        }
    }

    @Test
    fun openGarbageIsCorruptAndMissingFileIsMissing() = runBlocking {
        assertEquals(OpenOutcome.Corrupt, engine.open(uriOf(writeTemp("tiny-bad.pdf", TinyPdf.garbage()))))
        assertEquals(
            OpenOutcome.Missing,
            engine.open(uriOf(File(context.cacheDir, "definitely-not-there.pdf"))),
        )
    }

    // ---- M6 round 2: a vanished document opens as Missing, never a crash ----------------

    /**
     * The exact failure Waydroid produced (M6, round 2): a folder-scanned book whose file was
     * deleted makes the provider's tree-containment check throw IllegalArgumentException over
     * binder — "Failed to determine if ... is child of ..." — not FileNotFound. Opening the
     * book must surface the reader's MISSING state, never crash. The open seam stands in for
     * the provider (API 37 made every ContentResolver.open* final and providers refuse access
     * without a grant, so a vanished tree document is not otherwise reachable in a test);
     * the real end-to-end repro is verified by hand on Waydroid (folder scan + rm + tap).
     */
    @Test
    fun aVanishedTreeDocumentOpensAsMissingNotACrash() = runBlocking {
        val vanishedDocument = IllegalArgumentException(
            "Failed to determine if primary:Download/pdfshelf-vanish/x.pdf is child of " +
                "primary:Download/pdfshelf-vanish: java.io.FileNotFoundException: Missing file",
        )
        val engine = PdfiumEngine(context.contentResolver, openDescriptor = { throw vanishedDocument })

        assertEquals(OpenOutcome.Missing, engine.open("content://any/tree/document/gone.pdf"))
    }

    /** Providers can also fail with bare runtime exceptions (DeadObjectException, ...). */
    @Test
    fun aProviderDeathWhileOpeningIsMissingNotACrash() = runBlocking {
        val dead = PdfiumEngine(
            context.contentResolver,
            openDescriptor = { throw IllegalStateException("provider died") },
        )

        assertEquals(OpenOutcome.Missing, dead.open("content://any/document/x.pdf"))
    }

    @Test
    fun cancellationWhileOpeningIsNeverSwallowed() = runBlocking {
        val cancelled = CancellationException("cancelled while opening")
        val engine = PdfiumEngine(context.contentResolver, openDescriptor = { throw cancelled })

        try {
            engine.open("content://any/document/x.pdf")
            fail("CancellationException was swallowed by open")
        } catch (expected: CancellationException) {
            assertSame(cancelled, expected)
        }
    }

    @Test
    fun encryptedDocumentNeedsThePasswordAndRetriesAfterAWrongOne() = runBlocking {
        val uri = assetUri("encrypted-rc4.pdf")

        assertEquals(OpenOutcome.PasswordRequired, engine.open(uri))
        assertEquals(OpenOutcome.PasswordRequired, engine.open(uri, password = "nope"))
        val session = engine.open(uri, password = "test123").opened()
        try {
            assertTrue(session.pageCount >= 1)
            val bitmap = session.render(0, 200, 280)
            assertEquals(200, bitmap.width)
            assertEquals(280, bitmap.height)
        } finally {
            session.close()
        }
    }

    @Test
    fun fullPageRenderIsOpaqueWhiteWithInk() = runBlocking {
        val session = engine.open(uriOf(writeTemp("tiny-render.pdf", TinyPdf.bytes(text = "Ink test")))).opened()
        try {
            val bitmap = session.render(0, 400, 200)
            assertEquals(Color.WHITE, bitmap.getPixel(2, 2))
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val inked = pixels.count { (it ushr 24) != 0 && (it and 0xFFFFFF) != 0xFFFFFF }
            assertTrue("expected drawn text pixels, got $inked", inked > 0)
        } finally {
            session.close()
        }
    }

    @Test
    fun regionRenderMatchesTheSameAreaOfAFullRender() = runBlocking {
        val session = engine.open(uriOf(writeTemp("tiny-tile.pdf", TinyPdf.bytes(text = "Tile test")))).opened()
        try {
            val full = session.render(0, 400, 200)
            val region = PixelRegion(left = 40, top = 40, width = 100, height = 100)
            val tile = session.render(0, 400, 200, region = region)

            assertEquals(100, tile.width)
            assertEquals(100, tile.height)
            val expected = IntArray(100 * 100)
            val actual = IntArray(100 * 100)
            full.getPixels(expected, 0, 100, region.left, region.top, 100, 100)
            tile.getPixels(actual, 0, 100, 0, 0, 100, 100)
            assertTrue(
                "tile must equal the same region of the full render",
                expected.contentEquals(actual),
            )
            // The region covers the text line, so the comparison is not just white on white.
            assertTrue(expected.any { (it and 0xFFFFFF) != 0xFFFFFF })
        } finally {
            session.close()
        }
    }

    @Test
    fun regionAtThePageEdgeIsClippedToTheRegion() = runBlocking {
        val session = engine.open(uriOf(writeTemp("tiny-tile2.pdf", TinyPdf.bytes(text = "Edge test")))).opened()
        try {
            val tile = session.render(0, 400, 200, region = PixelRegion(left = 300, top = 120, width = 150, height = 120))
            assertEquals(150, tile.width)
            assertEquals(120, tile.height)
            // Inside the page (x < 400, y < 200) is opaque; outside it stays opaque too (canvas color).
            assertEquals(0xFF, tile.getPixel(10, 10) ushr 24)
            assertEquals(0xFF, tile.getPixel(145, 115) ushr 24)
        } finally {
            session.close()
        }
    }

    @Test
    fun rotatedPageRendersInItsRotatedOrientation() = runBlocking {
        val uri = uriOf(writeTemp("tiny-rot.pdf", TinyPdf.document(pages = listOf(TinyPdf.Page(rotate = 90)))))
        val session = engine.open(uri).opened()
        try {
            val size = session.pageSizes()[0]
            val bitmap = session.render(0, 100, 200)
            assertEquals(100, bitmap.width)
            assertEquals(200, bitmap.height)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertTrue(pixels.any { (it and 0xFFFFFF) != 0xFFFFFF })
            assertEquals(size.widthPt, bitmap.width)
        } finally {
            session.close()
        }
    }

    @Test
    fun outlineMapsTitlesPagesAndNesting() = runBlocking {
        val outline = listOf(
            TinyPdf.Item(
                title = "Chapter 1",
                page = 0,
                children = listOf(TinyPdf.Item("Section 1.1", 0), TinyPdf.Item("Section 1.2", 1)),
            ),
            TinyPdf.Item("Chapter 2", 2),
        )
        val uri = uriOf(writeTemp("tiny-outline.pdf", TinyPdf.document(pages = List(3) { TinyPdf.Page() }, outline = outline)))
        val session = engine.open(uri).opened()
        try {
            val entries = session.outline()
            assertEquals(2, entries.size)
            assertEquals("Chapter 1", entries[0].title)
            assertEquals(0, entries[0].pageIndex)
            assertEquals(0, entries[0].level)
            assertEquals(listOf("Section 1.1", "Section 1.2"), entries[0].children.map { it.title })
            assertEquals(1, entries[0].children[1].pageIndex)
            assertEquals(1, entries[0].children[1].level)
            assertEquals("Chapter 2", entries[1].title)
            assertEquals(2, entries[1].pageIndex)
        } finally {
            session.close()
        }
    }

    @Test
    fun documentWithoutOutlineReturnsEmptyList() = runBlocking {
        val session = engine.open(uriOf(writeTemp("tiny-nooutline.pdf", TinyPdf.bytes()))).opened()
        try {
            assertTrue(session.outline().isEmpty())
        } finally {
            session.close()
        }
    }

    @Test
    fun realFixtureOutlineAndPages() = runBlocking {
        val uri = assetUri("small.pdf")
        val session = engine.open(uri).opened()
        try {
            assertEquals(5, session.pageCount)
            val outline = session.outline()
            assertTrue("small.pdf carries an outline", outline.isNotEmpty())
            assertTrue(outline.all { it.pageIndex in 0 until session.pageCount })
            val tile = session.render(0, 800, 1131, region = PixelRegion(left = 400, top = 500, width = 400, height = 631))
            assertEquals(400, tile.width)
            assertEquals(631, tile.height)
        } finally {
            session.close()
        }
    }

    @Test
    fun closeIsIdempotentAndSessionStopsWorking() = runBlocking {
        val session = engine.open(uriOf(writeTemp("tiny-close.pdf", TinyPdf.bytes()))).opened()
        session.close()
        session.close()
        val after = runCatching { session.render(0, 10, 5) }
        assertTrue("render after close must fail, not crash the process", after.isFailure)
    }

    @Test
    fun pagesRenderIndependently() = runBlocking {
        val uri = uriOf(writeTemp("tiny-2pages.pdf", TinyPdf.document(pages = listOf(TinyPdf.Page("First"), TinyPdf.Page("Second")))))
        val session = engine.open(uri).opened()
        try {
            val first = IntArray(200 * 100).also { session.render(0, 200, 100).getPixels(it, 0, 200, 0, 0, 200, 100) }
            val second = IntArray(200 * 100).also { session.render(1, 200, 100).getPixels(it, 0, 200, 0, 0, 200, 100) }
            assertFalse("different text must render differently", first.contentEquals(second))
        } finally {
            session.close()
        }
    }

    // ---- M5: text, search and selection geometry ---------------------------------------

    @Test
    fun searchFindsEveryPageAndCaseOptionWorks() = runBlocking {
        val uri = uriOf(writeTemp("tiny-search.pdf", TinyPdf.document(pages = List(3) { TinyPdf.Page("Hello Pdfshelf") })))
        val session = engine.open(uri).opened()
        try {
            val loose = session.search("pdfshelf", matchCase = false).toList()
            assertEquals("one hit per page", 3, loose.size)
            assertEquals(listOf(0, 1, 2), loose.map { it.page })
            assertTrue("hits are in page order", loose.all { it.length == "Pdfshelf".length })

            val exact = session.search("pdfshelf", matchCase = true).toList()
            assertTrue("match case rejects the other case", exact.isEmpty())
            assertEquals(3, session.search("Pdfshelf", matchCase = true).toList().size)
            assertTrue("empty query searches nothing", session.search("", matchCase = false).toList().isEmpty())
        } finally {
            session.close()
        }
    }

    @Test
    fun searchRectsCoverInkOnRotatedAndUnrotatedPages() = runBlocking {
        for (rotate in listOf(0, 90, 180, 270)) {
            val uri = uriOf(writeTemp("tiny-ink-$rotate.pdf", TinyPdf.document(pages = listOf(TinyPdf.Page("Hello Pdfshelf", rotate = rotate)))))
            val session = engine.open(uri).opened()
            try {
                val hit = session.search("Pdfshelf", matchCase = true).toList().single()
                val rect = hit.rects.firstOrNull() ?: error("rotated $rotate: no rect for the match")
                assertTrue("rotated $rotate: rect $rect must sit inside the page", rect.left >= 0f && rect.top >= 0f && rect.right <= 1f && rect.bottom <= 1f)
                assertTrue("rotated $rotate: rect is text-sized, not the page", rect.width * rect.height < 0.5f)

                val size = session.pageSizes().single()
                val scale = 4
                val bitmap = session.render(0, size.widthPt * scale, size.heightPt * scale)
                val ink = inkFraction(bitmap, rect)
                assertTrue("rotated $rotate: the match rect must contain ink, was $ink", ink > 0.02f)
            } finally {
                session.close()
            }
        }
    }

    @Test
    fun selectionRectsAndCharHitTestRoundTrip() = runBlocking {
        val uri = uriOf(writeTemp("tiny-select.pdf", TinyPdf.bytes(text = "Hello Pdfshelf")))
        val session = engine.open(uri).opened()
        try {
            val text = session.text(0)
            assertTrue("text is extracted, was '$text'", text.contains("Pdfshelf"))
            val start = text.indexOf("Pdfshelf")
            val rects = session.rects(0, start, "Pdfshelf".length)
            assertTrue("a word range has at least one rect", rects.isNotEmpty())
            assertTrue("rects stay normalized", rects.all { it.left in 0f..1f && it.right in 0f..1f })
            assertTrue("range rects are inside the page", rects.all { it.top >= 0f && it.bottom <= 1f })

            val centre = rects.first().let { PageRect(left = it.left, top = it.top, right = it.right, bottom = it.bottom) }
            val hit = session.charIndexAt(0, (centre.left + centre.right) / 2f, (centre.top + centre.bottom) / 2f)
            assertTrue("char hit test lands inside the word, was $hit", hit in start until start + "Pdfshelf".length)

            assertEquals("no text in the far corner", -1, session.charIndexAt(0, 0.98f, 0.02f))
            assertTrue("an out-of-range char range has no rects", session.rects(0, 10_000, 5).isEmpty())
        } finally {
            session.close()
        }
    }

    /** Share of dark pixels inside [rect] of [bitmap]; white paper is the rest. */
    private fun inkFraction(bitmap: android.graphics.Bitmap, rect: PageRect): Float {
        val left = (rect.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
        val right = (rect.right * bitmap.width).roundToInt().coerceIn(left + 1, bitmap.width)
        val top = (rect.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
        val bottom = (rect.bottom * bitmap.height).roundToInt().coerceIn(top + 1, bitmap.height)
        var ink = 0
        var total = 0
        for (y in top until bottom) {
            for (x in left until right) {
                val colour = bitmap.getPixel(x, y)
                total++
                if (Color.red(colour) + Color.green(colour) + Color.blue(colour) < 600) ink++
            }
        }
        return if (total == 0) 0f else ink.toFloat() / total
    }
}
