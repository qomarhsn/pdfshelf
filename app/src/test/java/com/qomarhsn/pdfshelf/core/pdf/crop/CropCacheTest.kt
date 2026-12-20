package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Crop cache tests (plan M3-T3): versioned JSON per book under filesDir/crops. */
class CropCacheTest {

    private fun tempDir(): File = Files.createTempDirectory("crop-cache").toFile()

    private fun book(fingerprint: String = "fp1") = CropBookDto(
        fingerprint = fingerprint,
        version = CropCache.VERSION,
        w = 412f,
        pages = listOf(
            CropPageDto(0, null, 250, "BLANK", 0f),
            CropPageDto(
                1,
                CropBoxDto(0.1f, 0.2f, 0.5f, 0.8f),
                254,
                "OK",
                0.01f,
            ),
        ),
    )

    @Test
    fun saveThenLoadRoundTrips() {
        val dir = tempDir()
        val cache = CropCache(dir)
        cache.save("book-1", book())

        val loaded = cache.load("book-1", "fp1")!!
        assertEquals("fp1", loaded.fingerprint)
        assertEquals(CropCache.VERSION, loaded.version)
        assertEquals(412f, loaded.w!!, 1e-4f)
        assertEquals(2, loaded.pages.size)
        assertNull(loaded.pages[0].box)
        assertEquals("BLANK", loaded.pages[0].confidence)
        assertEquals(0.1f, loaded.pages[1].box!!.left, 1e-6f)
        assertEquals(0.8f, loaded.pages[1].box!!.bottom, 1e-6f)
    }

    @Test
    fun fingerprintMismatchGivesNull() {
        val dir = tempDir()
        CropCache(dir).save("book-1", book())
        assertNull(CropCache(dir).load("book-1", "changed-file"))
    }

    @Test
    fun versionMismatchGivesNull() {
        val dir = tempDir()
        val cache = CropCache(dir)
        cache.save("book-1", book())
        // Simulate an older algorithm version on disk.
        val file = File(dir, "book-1.json")
        file.writeText(file.readText().replace("\"version\":${CropCache.VERSION}", "\"version\":0"))
        assertNull(CropCache(dir).load("book-1", "fp1"))
    }

    @Test
    fun corruptJsonGivesNull() {
        val dir = tempDir()
        dir.mkdirs()
        File(dir, "book-1.json").writeText("{ not json")
        assertNull(CropCache(dir).load("book-1", "fp1"))
    }

    @Test
    fun deleteRemovesTheFile() {
        val dir = tempDir()
        val cache = CropCache(dir)
        cache.save("book-1", book())
        cache.delete("book-1")
        assertNull(cache.load("book-1", "fp1"))
    }

    @Test
    fun toResultsRoundTripsBoxesExactly() {
        val dir = tempDir()
        val cache = CropCache(dir)
        val saved = book()
        cache.save("book-1", saved)
        val results = cache.toResults(cache.load("book-1", "fp1")!!)
        assertEquals(2, results.size)
        assertEquals(0, results[0].page)
        assertEquals(CropConfidence.BLANK, results[0].confidence)
        assertEquals(1, results[1].page)
        assertEquals(CropConfidence.OK, results[1].confidence)
        assertEquals(0.1f, results[1].box.left, 1e-6f)
        assertEquals(254, results[1].paper)
        assertEquals(0.01f, results[1].rejectedInk, 1e-6f)
    }

    @Test
    fun anUnwritableDirectoryIsSwallowedNotThrown() {
        // The "directory" is a regular file: mkdirs and the tmp write both fail, like a full
        // or read-only disk. The cache is best-effort and must never crash the reader.
        val blocker = File(tempDir(), "crops").also { it.writeText("not a directory") }
        val cache = CropCache(blocker)

        cache.save("book-1", book())

        assertNull(cache.load("book-1", "fp1"))
    }
}
