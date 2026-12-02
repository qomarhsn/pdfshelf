package com.qomarhsn.pdfshelf.feature.reader

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.FakeDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The toolbar's prev/next book buttons (user-approved UI-5): the neighbours of the open book
 * within the category's list, in the order the Books screen shows. The rule set is pure —
 * the ViewModel only feeds it the already-sorted shelf list.
 */
class ReaderSiblingsTest {

    private fun book(id: String, title: String = "Title $id"): BookEntity = FakeDb().newBook(id, title = title)

    private val ordered = listOf(book("a"), book("b"), book("c"))

    @Test
    fun middleBookHasBothNeighbours() {
        val (prev, next) = ReaderSiblings.locate("b", ordered)
        assertEquals(SiblingBook("a", "Title a"), prev)
        assertEquals(SiblingBook("c", "Title c"), next)
    }

    @Test
    fun firstBookHasNoPrevious() {
        val (prev, next) = ReaderSiblings.locate("a", ordered)
        assertNull(prev)
        assertEquals(SiblingBook("b", "Title b"), next)
    }

    @Test
    fun lastBookHasNoNext() {
        val (prev, next) = ReaderSiblings.locate("c", ordered)
        assertEquals(SiblingBook("b", "Title b"), prev)
        assertNull(next)
    }

    @Test
    fun loneBookHasNeither() {
        val (prev, next) = ReaderSiblings.locate("a", listOf(book("a")))
        assertNull(prev)
        assertNull(next)
    }

    @Test
    fun noCategoryListDisablesBoth() {
        val (prev, next) = ReaderSiblings.locate("a", null)
        assertNull(prev)
        assertNull(next)
    }

    @Test
    fun anOutsideDocumentHasNoSiblings() {
        val (prev, next) = ReaderSiblings.locate(null, ordered)
        assertNull(prev)
        assertNull(next)
    }

    @Test
    fun aBookRemovedFromTheShelfWhileOpenHasNeither() {
        val (prev, next) = ReaderSiblings.locate("x", ordered)
        assertNull(prev)
        assertNull(next)
    }
}
