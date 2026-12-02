package com.qomarhsn.pdfshelf.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Path and invalidate rules of the current-page thumb cache (user-approved UI-6): one stable
 * file per book id, overwritten in place, deleted with the book; and the fit-inside-max-edge
 * size math the reader uses to render at thumbnail size.
 */
class PageThumbStoreTest {

    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()

    private lateinit var directory: File

    private val store get() = FilePageThumbStore(directory)

    @Test
    fun `path is one jpg per book id inside the directory`() {
        directory = tmp.newFolder()
        assertEquals(File(directory, "book-1.jpg").absolutePath, store.pathFor("book-1"))
        assertEquals(directory, File(store.pathFor("book-1")).parentFile)
    }

    @Test
    fun `path is stable across calls so saving never grows the cache`() {
        directory = tmp.newFolder()
        assertEquals(store.pathFor("b"), store.pathFor("b"))
        assertEquals(PageThumbFiles.fileFor(directory, "b"), PageThumbFiles.fileFor(directory, "b"))
    }

    @Test
    fun `delete removes the thumb and tolerates a missing one`() {
        directory = tmp.newFolder()
        val file = PageThumbFiles.fileFor(directory, "b")
        file.writeText("jpeg")
        store.delete("b")
        assertFalse(file.exists())
        store.delete("never-existed")
    }

    @Test
    fun `scaledSize keeps small pages unchanged`() {
        assertEquals(300 to 400, PageThumbFiles.scaledSize(300, 400, 480))
    }

    @Test
    fun `scaledSize fits the longest edge into the max`() {
        assertEquals(360 to 480, PageThumbFiles.scaledSize(3000, 4000, 480))
        assertEquals(480 to 360, PageThumbFiles.scaledSize(4000, 3000, 480))
    }

    @Test
    fun `scaledSize never returns zero`() {
        val (width, height) = PageThumbFiles.scaledSize(1, 20_000, 480)!!
        assertTrue(width >= 1 && height >= 1)
        assertEquals(480, maxOf(width, height))
    }

    @Test
    fun `scaledSize rejects non-positive sizes`() {
        assertNull(PageThumbFiles.scaledSize(0, 400, 480))
        assertNull(PageThumbFiles.scaledSize(300, -1, 480))
        assertNull(PageThumbFiles.scaledSize(300, 400, 0))
    }
}
