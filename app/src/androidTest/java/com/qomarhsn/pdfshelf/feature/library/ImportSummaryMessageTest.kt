package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Import results are listed one per line instead of a single run-together sentence
 * (F-Droid review, 1.1.0): a new PDF, a duplicate and a damaged file stay distinct.
 */
@RunWith(AndroidJUnit4::class)
class ImportSummaryMessageTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun addedDuplicateAndFailedAppearOnSeparateLines() {
        rule.setContent {
            MaterialTheme {
                Text(ImportSummary(added = 1, duplicates = 1, failed = 1).message())
            }
        }

        rule.onNodeWithText("Book added\n1 duplicate skipped\n1 file could not be added").assertExists()
    }

    @Test
    fun singleOutcomeHasNoLineBreaks() {
        rule.setContent {
            MaterialTheme {
                Text(ImportSummary(added = 2, duplicates = 0, failed = 0).message())
            }
        }

        rule.onNodeWithText("2 books added").assertExists()
    }
}
