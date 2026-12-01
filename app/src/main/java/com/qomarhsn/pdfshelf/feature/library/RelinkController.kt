package com.qomarhsn.pdfshelf.feature.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the screen tells the user after a relink attempt (copy lives in the screen). */
enum class RelinkNotice {
    RELINKED,
    UNREADABLE_FILE,
    DIFFERENT_FILE,
    ALREADY_IN_LIBRARY,
    BOOK_MISSING,
}

data class RelinkState(
    val busy: Boolean = false,
    val notice: RelinkNotice? = null,
)

/**
 * Relink flow shared by the book sheet screens (PRD F3): one attempt at a time, a snackbar
 * notice afterwards. The sheet closes itself once the file is reattached.
 */
class RelinkController(
    private val relink: RelinkUseCase,
    private val scope: CoroutineScope,
) {

    private val stateFlow = MutableStateFlow(RelinkState())
    val state: StateFlow<RelinkState> = stateFlow.asStateFlow()

    fun relink(bookId: String, uri: String) {
        if (stateFlow.value.busy) return
        stateFlow.value = RelinkState(busy = true)
        scope.launch {
            val result = try {
                relink.relink(bookId, uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RelinkResult.Rejected(RelinkFailure.UNREADABLE_FILE)
            }
            stateFlow.value = RelinkState(notice = result.notice())
        }
    }

    fun noticeShown() {
        stateFlow.value = RelinkState()
    }

    private fun RelinkResult.notice(): RelinkNotice = when (this) {
        RelinkResult.Relinked -> RelinkNotice.RELINKED
        is RelinkResult.Rejected -> when (reason) {
            RelinkFailure.UNREADABLE_FILE -> RelinkNotice.UNREADABLE_FILE
            RelinkFailure.DIFFERENT_FILE -> RelinkNotice.DIFFERENT_FILE
            RelinkFailure.ALREADY_IN_LIBRARY -> RelinkNotice.ALREADY_IN_LIBRARY
            RelinkFailure.BOOK_MISSING -> RelinkNotice.BOOK_MISSING
        }
    }
}
