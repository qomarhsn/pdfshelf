package com.qomarhsn.pdfshelf.feature.books

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.material3.MaterialTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.datastore.BooksFilters
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The inline "no books match" state (user-approved UI batch, item 2): the message renders
 * inside the screen — icon + specific headline + hint + Clear — and Clear reports back.
 */
@RunWith(AndroidJUnit4::class)
class InlineNoMatchStateTest {

    @get:Rule
    val rule = createComposeRule()

    private var cleared = 0

    @Test
    fun showsQueryEchoHintAndClearAction() {
        rule.setContent {
            MaterialTheme {
                InlineNoMatchState(
                    query = "kotlin",
                    filters = BooksFilters(),
                    onClear = { cleared++ },
                )
            }
        }

        rule.onNodeWithText("No books match \"kotlin\"").assertExists()
        rule.onNodeWithText("Try different words or clear the filters").assertExists()
        rule.onNodeWithText("Clear").performClick()
        rule.runOnIdle { assertEquals(1, cleared) }
    }

    @Test
    fun favoritesFilterGetsItsOwnHeadline() {
        rule.setContent {
            MaterialTheme {
                InlineNoMatchState(query = "", filters = BooksFilters(favorites = true), onClear = { cleared++ })
            }
        }

        rule.onNodeWithText("No favorites yet").assertExists()
        rule.onNodeWithText("Clear").performClick()
        rule.runOnIdle { assertEquals(1, cleared) }
    }
}
