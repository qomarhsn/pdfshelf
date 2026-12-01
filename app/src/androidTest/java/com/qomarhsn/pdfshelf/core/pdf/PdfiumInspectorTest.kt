package com.qomarhsn.pdfshelf.core.pdf

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** PdfiumAndroidKt import path verified on device (x86_64 Waydroid), extending the M0 spike. */
class PdfiumInspectorTest {

    private lateinit var inspector: PdfiumInspector

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        inspector = PdfiumInspector(context.contentResolver)
    }

    private fun writeTemp(name: String, bytes: ByteArray): File {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return File(context.cacheDir, name).apply {
            writeBytes(bytes)
        }
    }

    private fun uriOf(file: File) = android.net.Uri.fromFile(file).toString()

    @Test
    fun inspectReturnsPageCountAndMetaTitle() = runBlocking {
        val file = writeTemp("tiny-ok.pdf", TinyPdf.bytes(title = "Pdfshelf Tiny"))

        val result = inspector.inspect(uriOf(file))

        assertTrue(result is PdfInspection.Ok)
        result as PdfInspection.Ok
        assertEquals(1, result.pageCount)
        assertEquals("Pdfshelf Tiny", result.metaTitle)
    }

    @Test
    fun inspectBlankMetaTitleComesBackNull() = runBlocking {
        val file = writeTemp("tiny-notitle.pdf", TinyPdf.bytes(title = "   "))

        val result = inspector.inspect(uriOf(file))

        assertTrue(result is PdfInspection.Ok)
        assertNull((result as PdfInspection.Ok).metaTitle)
    }

    @Test
    fun inspectGarbageIsUnreadable() = runBlocking {
        val file = writeTemp("tiny-bad.pdf", TinyPdf.garbage())

        assertEquals(PdfInspection.Unreadable, inspector.inspect(uriOf(file)))
    }

    @Test
    fun inspectMissingFileIsUnreadable() = runBlocking {
        assertEquals(
            PdfInspection.Unreadable,
            inspector.inspect(uriOf(File("/data/local/tmp/definitely-not-there.pdf"))),
        )
    }

    /**
     * M6 round 2: the import/cover open path must collapse a provider failure the same way the
     * reader does. The open seam stands in for the provider throwing the exact device failure
     * (a vanished tree-scoped document throws IllegalArgumentException over binder, not
     * FileNotFound); before the safProbe wrap this crashed the import pipeline.
     */
    @Test
    fun inspectAndCoverCollapseAnyProviderFailureToUnreadable() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vanishedDocument = IllegalArgumentException(
            "Failed to determine if primary:Download/pdfshelf-vanish/x.pdf is child of " +
                "primary:Download/pdfshelf-vanish: java.io.FileNotFoundException: Missing file",
        )
        val failing = PdfiumInspector(
            context.contentResolver,
            openDescriptor = { throw vanishedDocument },
        )

        assertEquals(PdfInspection.Unreadable, failing.inspect("content://any/tree/document/gone.pdf"))
        assertNull(failing.renderCover("content://any/tree/document/gone.pdf", targetWidthPx = 200))

        val deadProvider = PdfiumInspector(
            context.contentResolver,
            openDescriptor = { throw IllegalStateException("provider died") },
        )
        assertEquals(PdfInspection.Unreadable, deadProvider.inspect("content://any/document/x.pdf"))
        assertNull(deadProvider.renderCover("content://any/document/x.pdf", targetWidthPx = 200))
    }

    @Test
    fun renderCoverProducesAScaledBitmapWithInk() = runBlocking {
        val file = writeTemp("tiny-cover.pdf", TinyPdf.bytes(text = "Cover ink test"))

        val cover = inspector.renderCover(uriOf(file), targetWidthPx = 400)

        assertNotNull(cover)
        cover!!
        // MediaBox is 200x100pt; 400px wide => 144 dpi => 400x200px.
        assertEquals(400, cover.width)
        assertEquals(200, cover.height)
        val pixels = IntArray(cover.width * cover.height)
        cover.getPixels(pixels, 0, cover.width, 0, 0, cover.width, cover.height)
        val inked = pixels.count { (it ushr 24) != 0 && (it and 0xFFFFFF) != 0xFFFFFF }
        assertTrue("expected drawn text pixels, got $inked", inked > 0)
    }

    @Test
    fun renderCoverOfGarbageIsNull() = runBlocking {
        val file = writeTemp("tiny-cover-bad.pdf", TinyPdf.garbage())

        assertNull(inspector.renderCover(uriOf(file), targetWidthPx = 400))
    }

    @Test
    fun coverStoreRoundTripWithDownscale() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = FileCoverStore(File(context.cacheDir, "covers-test"))

        val big = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        big.eraseColor(0xFF335577.toInt())
        val path = store.save("book-1", big)
        assertNotNull(path)

        val loaded = store.load(path!!)
        assertNotNull(loaded)
        assertEquals(512, loaded!!.width)
        assertEquals(256, loaded.height)

        store.delete("book-1")
        assertNull(store.load(path))
    }

    @Test
    fun coverStoreDeleteIsSafeWhenNothingWasSaved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = FileCoverStore(File(context.cacheDir, "covers-test"))
        store.delete("never-saved") // must not throw
    }
}
