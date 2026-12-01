package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.qomarhsn.pdfshelf.R

/** Copy for each relink outcome (PRD F3); one snackbar per attempt. */
@Composable
fun RelinkNotice.message(): String = when (this) {
    RelinkNotice.RELINKED -> stringResource(R.string.relink_done)
    RelinkNotice.UNREADABLE_FILE -> stringResource(R.string.relink_unreadable)
    RelinkNotice.DIFFERENT_FILE -> stringResource(R.string.relink_different)
    RelinkNotice.ALREADY_IN_LIBRARY -> stringResource(R.string.relink_already)
    RelinkNotice.BOOK_MISSING -> stringResource(R.string.relink_missing)
}

@Composable
fun RelinkSnackbarEffect(
    state: RelinkState,
    snackbar: SnackbarHostState,
    onShown: () -> Unit,
) {
    val notice = state.notice ?: return
    val message = notice.message()
    LaunchedEffect(notice) {
        snackbar.showSnackbar(message)
        onShown()
    }
}
