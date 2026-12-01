package com.qomarhsn.pdfshelf.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * M8 hardening on device (x86_64 Waydroid): the PDF shapes a user can hand the app through a
 * picker or "open with" — empty, random, truncated, page-less, huge, long, degenerate and very
 * long documents — and the SAF shapes: a directory, a document URI whose grant is gone. Every
 * one must land in an [OpenOutcome]/[PdfInspection] state, never in an exception.
 */
class PdfEngineEdgeCasesTest {

    private lateinit var engine: PdfiumEngine
    private lateinit var inspector: PdfiumInspector
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        engine = PdfiumEngine(context.contentResolver)
        inspector = PdfiumInspector(context.contentResolver)
    }

    private fun writeTemp(name: String, bytes: ByteArray): File =
        File(context.cacheDir, name).apply { writeBytes(bytes) }

    private fun uriOf(file: File) = android.net.Uri.fromFile(file).toString()

    private fun tiny(name: String, pages: List<TinyPdf.Page>, outline: List<TinyPdf.Item> = emptyList()) =
        uriOf(writeTemp(name, TinyPdf.document(pages = pages, outline = outline)))

    private fun assetEncrypted(): String {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("fixtures/encrypted-rc4.pdf").use { it.readBytes() }
        return uriOf(writeTemp("edge-encrypted.pdf", bytes))
    }

    private fun OpenOutcome.opened(): PdfSession = (this as? OpenOutcome.Opened)?.session
        ?: error("expected Opened, got $this")

    /** Share of pixels that are not paper white. */
    private fun ink(bitmap: Bitmap): Double {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        var inked = 0
        for (pixel in pixels) if (pixel != Color.WHITE && pixel != 0) inked++
        return inked.toDouble() / pixels.size
    }

    // ---- corrupt family: every non-PDF shape collapses to Corrupt, never an exception ------

    @Test
    fun emptyRandomHeaderOnlyAndTruncatedFilesAreCorrupt() = runBlocking {
        val random = Random(8).let { r -> ByteArray(64 * 1024).also { r.nextBytes(it) } }
        val truncated = TinyPdf.bytes().copyOf(120)
        val names = mapOf(
            "edge-empty.pdf" to ByteArray(0),
            "edge-random.pdf" to random,
            "edge-header.pdf" to "%PDF-1.7\n".toByteArray(),
            "edge-truncated.pdf" to truncated,
            "edge-xml.pdf" to "<?xml version='1.0'?><x/>".toByteArray(),
        )
        names.forEach { (name, bytes) ->
            assertEquals(name, OpenOutcome.Corrupt, engine.open(uriOf(writeTemp(name, bytes))))
        }
    }

    /** A page-less document parses but has nothing to read: the reader shows its corrupt state. */
    @Test
    fun aDocumentWithNoPagesIsCorrupt() = runBlocking {
        assertEquals(OpenOutcome.Corrupt, engine.open(tiny("edge-nopages.pdf", pages = emptyList())))
    }

    // ---- SAF shapes: a directory and a document URI without its grant are Missing ------------

    @Test
    fun aDirectoryAndAnUnguardedDocumentUriNeverThrow() = runBlocking {
        // A directory opens as a descriptor but reads as EISDIR: pdfium reports an unreadable document.
        assertEquals(OpenOutcome.Corrupt, engine.open(uriOf(context.cacheDir)))

        // A real DocumentsProvider URI the test process holds no grant for: what a library row
        // looks like after the user revoked its permission (or after a restore on a new device).
        val ungranted = "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fpdfshelf-fixtures%2Fsmall.pdf"
        assertEquals(OpenOutcome.Missing, engine.open(ungranted))
        assertEquals(PdfInspection.Unreadable, inspector.inspect(ungranted))
        assertNull(inspector.renderCover(ungranted, 480))
    }

    // ---- huge, long and degenerate pages -------------------------------------------------------

    /** 200 x 200 inch (the PDF maximum) opens; rendering at a small size needs no huge bitmap. */
    @Test
    fun aHugePageOpensAndRendersAtTheRequestedSize() = runBlocking {
        val session = engine.open(tiny("edge-huge.pdf", pages = listOf(TinyPdf.Page(mediaBox = 14400 to 14400)))).opened()
        try {
            assertEquals(listOf(PdfPageSize(14400, 14400)), session.pageSizes())
            val bitmap = session.render(0, 300, 300)
            assertEquals(300, bitmap.width)
            assertEquals(300, bitmap.height)
            assertTrue("the text at 20,50 pt is a fraction of a pixel at this scale: ${ink(bitmap)}", ink(bitmap) > 0.0)
            // 1:1 tile of the page's bottom-left corner, where TinyPdf draws its text line
            // (PDF user space has y up, the bitmap y down, so the corner is at the bottom).
            val tile = session.render(0, 14400, 14400, PixelRegion(0, 14400 - 512, 512, 512))
            assertEquals(512, tile.width)
            assertEquals(512, tile.height)
            assertTrue("tile ink ${ink(tile)}", ink(tile) > 0.001)
        } finally {
            session.close()
        }
    }

    /** A long-screenshot style page (1080 x 40000 pt): tiles of it render at 1:1 without a 60 MB page bitmap. */
    @Test
    fun aLongPageOpensAndRendersTiles() = runBlocking {
        val session = engine.open(tiny("edge-long.pdf", pages = listOf(TinyPdf.Page(mediaBox = 1080 to 40000)))).opened()
        try {
            assertEquals(listOf(PdfPageSize(1080, 40000)), session.pageSizes())
            val tile = session.render(0, 1080, 40000, PixelRegion(0, 40000 - 512, 512, 512))
            assertEquals(512, tile.width)
            assertEquals(512, tile.height)
            assertTrue("tile ink ${ink(tile)}", ink(tile) > 0.001)
            // A fit-width page bitmap at 720 px wide would be 720 x 26666 (77 MB): the renderer
            // caps what it asks for (see PageRendererTest); the engine itself only draws what it is told.
            val small = session.render(0, 108, 4000)
            assertEquals(4000, small.height)
        } finally {
            session.close()
        }
    }

    /** A 0 x 0 MediaBox is replaced by Pdfium's default letter page; it is a plain page to the app. */
    @Test
    fun aZeroSizePageBecomesADefaultPage() = runBlocking {
        val session = engine.open(tiny("edge-zerosize.pdf", pages = listOf(TinyPdf.Page(mediaBox = 0 to 0)))).opened()
        try {
            assertEquals(listOf(PdfPageSize(612, 792)), session.pageSizes())
            val bitmap = session.render(0, 200, 100)
            assertEquals(200, bitmap.width)
            assertEquals(100, bitmap.height)
        } finally {
            session.close()
        }
    }

    // ---- very long documents ---------------------------------------------------------------------

    @Test
    fun fiveThousandPagesOpenTheLastPageRendersAndSearchCancels() = runBlocking {
        val pages = List(5_000) { TinyPdf.Page(text = "Page $it of five thousand") }
        val started = System.currentTimeMillis()
        val session = engine.open(tiny("edge-many.pdf", pages = pages)).opened()
        try {
            assertTrue("open took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 10_000)
            assertEquals(5_000, session.pageCount)
            assertEquals(5_000, session.pageSizes().size)
            assertTrue(session.outline().isEmpty())
            assertTrue(session.text(4_999).contains("4999"))
            val last = session.render(4_999, 200, 100)
            assertTrue(ink(last) > 0.01)

            // Search streams page by page and stops the native work the moment the collector cancels.
            val searching = async(start = CoroutineStart.UNDISPATCHED) { session.search("Page", false).first() }
            assertNotNull(searching.await())
            val cancelled = async(start = CoroutineStart.UNDISPATCHED) {
                var seen = 0
                try {
                    session.search("Page", false).collect { if (++seen == 3) throw CancellationException("enough") }
                    false
                } catch (expected: CancellationException) {
                    true
                }
            }
            assertTrue(cancelled.await())
        } finally {
            session.close()
        }
    }

    /**
     * PdfiumAndroidKt flattens outlines at 15 levels (probed on device), so the Kotlin-side tree
     * can never recurse deeper than that no matter what the file contains; the levels beyond are
     * promoted to siblings of the deepest entry.
     */
    @Test
    fun aDeepOutlineMapsToEntriesWithinTheLibraryCap() = runBlocking {
        fun nest(depth: Int): TinyPdf.Item =
            TinyPdf.Item(title = "Level $depth", page = 0, children = if (depth == 0) emptyList() else listOf(nest(depth - 1)))
        val session = engine.open(tiny("edge-deep.pdf", pages = listOf(TinyPdf.Page()), outline = listOf(nest(300)))).opened()
        try {
            var entry = session.outline().single()
            var depth = 0
            while (entry.children.isNotEmpty()) {
                entry = entry.children.single()
                depth++
            }
            assertEquals(15, depth)
            assertEquals("Level 285", entry.title)
        } finally {
            session.close()
        }
    }

    // ---- the import-time inspector -------------------------------------------------------------

    @Test
    fun inspectorTreatsDegenerateAndCorruptFilesAsUnreadable() = runBlocking {
        assertEquals(PdfInspection.Unreadable, inspector.inspect(uriOf(writeTemp("edge-i-empty.pdf", ByteArray(0)))))
        assertEquals(PdfInspection.Unreadable, inspector.inspect(uriOf(writeTemp("edge-i-random.pdf", TinyPdf.garbage()))))
        assertEquals(PdfInspection.Unreadable, inspector.inspect(tiny("edge-i-nopages.pdf", pages = emptyList())))
        assertNull(inspector.renderCover(tiny("edge-c-nopages.pdf", pages = emptyList()), 480))
        assertEquals(PdfInspection.PasswordProtected, inspector.inspect(assetEncrypted()))
    }

    /** The cover is stored at 512 px longest edge; a long page must not be rendered 17,000 px tall first. */
    @Test
    fun coverOfALongPageStaysSmall() = runBlocking {
        val cover = inspector.renderCover(tiny("edge-cover-long.pdf", pages = listOf(TinyPdf.Page(mediaBox = 1080 to 40000))), 480)
        assertNotNull("a readable page has a cover", cover)
        assertTrue("cover is ${cover!!.width}x${cover.height}", cover.height <= 1024)
        assertTrue(cover.width in 1..480)
    }

    @Test
    fun coverOfAHugePageIsSquareAndReadable() = runBlocking {
        val cover = inspector.renderCover(tiny("edge-cover-huge.pdf", pages = listOf(TinyPdf.Page(mediaBox = 14400 to 14400))), 480)
        assertNotNull(cover)
        assertTrue(cover!!.width in 1..480)
        assertEquals(cover.width, cover.height)
    }

    /** The 1 x 14400 pt page that used to exhaust the heap in renderCover (probed: OutOfMemoryError). */
    @Test
    fun coverOfAnExtremelyTallPageStaysSmallOrNull() = runBlocking {
        val cover = inspector.renderCover(tiny("edge-cover-tall.pdf", pages = listOf(TinyPdf.Page(mediaBox = 1 to 14400))), 480)
        assertTrue("cover is ${cover?.width}x${cover?.height}", cover == null || (cover.height <= 1024 && cover.width in 1..480))
    }

    @Test
    fun aNormalCoverStillTargetsTheRequestedWidth() = runBlocking {
        val cover = inspector.renderCover(tiny("edge-cover-normal.pdf", pages = listOf(TinyPdf.Page())), 480)
        assertNotNull(cover)
        // 200x100 pt at 480 px wide -> 480x240; pdfium floors dpi so a pixel may be lost.
        assertTrue("cover is ${cover!!.width}x${cover.height}", cover.width in 470..480 && cover.height in 235..240)
        assertFalse(cover.width > 1024 || cover.height > 1024)
    }
}
