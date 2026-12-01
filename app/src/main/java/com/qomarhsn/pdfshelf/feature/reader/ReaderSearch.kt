package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qomarhsn.pdfshelf.R

/**
 * The in-PDF search field (PRD F6): query, how far through the matches you are, match case and
 * previous/next. It floats over the page in place of the title bar and takes focus on open.
 */
@Composable
fun ReaderSearchBar(
    search: SearchState,
    onQuery: (String) -> Unit,
    onMatchCase: (Boolean) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    val matchCaseLabel = stringResource(R.string.reader_search_match_case)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
        modifier = modifier.fillMaxWidth().statusBarsPadding(),
    ) {
        Column(modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = search.query,
                    onValueChange = onQuery,
                    placeholder = { Text(stringResource(R.string.reader_search_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onNext() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cd_search_close))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp, end = 4.dp, bottom = 4.dp),
            ) {
                val count = search.count
                val status = when {
                    search.query.isBlank() -> ""
                    count == 0 && !search.running -> stringResource(R.string.reader_search_none)
                    count == 0 -> ""
                    search.running -> pluralStringResource(R.plurals.reader_search_found, count, count)
                    search.truncated -> pluralStringResource(R.plurals.reader_search_truncated, count, search.current + 1, count)
                    else -> stringResource(R.string.reader_search_count, search.current + 1, count)
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onMatchCase(!search.matchCase) },
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (search.matchCase) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            Color.Transparent
                        },
                    ),
                    modifier = Modifier.semantics {
                        contentDescription = matchCaseLabel
                        selected = search.matchCase
                    },
                ) {
                    Text(text = "Aa", style = MaterialTheme.typography.labelLarge)
                }
                IconButton(onClick = onPrev, enabled = count > 0) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = stringResource(R.string.cd_search_prev))
                }
                IconButton(onClick = onNext, enabled = count > 0) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = stringResource(R.string.cd_search_next))
                }
            }
        }
    }
}
