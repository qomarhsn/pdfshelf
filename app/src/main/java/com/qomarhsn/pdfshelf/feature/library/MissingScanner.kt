package com.qomarhsn.pdfshelf.feature.library

import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.saf.SafGateway

/** Result counters of one full missing scan. */
data class MissingScanSummary(val checked: Int, val markedMissing: Int, val restored: Int)

/**
 * Missing-file detection (PRD F3): the linked URI no longer resolves. Books keep their
 * metadata and get the muted "Missing" state with Relink (the relink flow itself arrives
 * with M6). Never deletes anything.
 */
class MissingScanner(
    private val saf: SafGateway,
    private val library: LibraryRepository,
) {

    /** Re-checks one book, updates the flag only when it changed, and returns the new state. */
    suspend fun check(book: BookEntity): Boolean {
        val nowMissing = !saf.isReadable(book.uri)
        if (nowMissing != book.isMissing) {
            library.setMissing(book.id, nowMissing)
        }
        return nowMissing
    }

    /** Lightweight whole-library check; cheap probe per book, writes only on change. */
    suspend fun scanAll(): MissingScanSummary {
        var markedMissing = 0
        var restored = 0
        val all = library.allBooks()
        all.forEach { book ->
            val nowMissing = !saf.isReadable(book.uri)
            if (nowMissing != book.isMissing) {
                library.setMissing(book.id, nowMissing)
                if (nowMissing) markedMissing++ else restored++
            }
        }
        return MissingScanSummary(checked = all.size, markedMissing = markedMissing, restored = restored)
    }
}
