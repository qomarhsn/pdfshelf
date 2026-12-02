package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tonal shelf cards on Library home (user-approved UI-6): books fanned like loose papers
 * inside a container card, the shelf name below, a number-only count badge on the top-left
 * (read as "N books" by TalkBack), and a "+N" chip when the fan does not fit the count. The
 * card itself is the tap target.
 */
@RunWith(AndroidJUnit4::class)
class ShelfCardTest {

    @get:Rule
    val rule = createComposeRule()

    private fun shelf(id: String = "shelf") = CategoryEntity(
        id = id,
        name = "Essays",
        parentId = null,
        sortOrder = 0,
        colorArgb = null,
        icon = null,
        createdAt = 0L,
    )

    @Test
    fun cardShowsNameBadgeAndCountWithoutTextLine() {
        rule.setContent {
            MaterialTheme {
                ShelfCard(
                    category = shelf(),
                    bookCount = 12,
                    covers = emptyList(),
                    onClick = { },
                )
            }
        }

        rule.onNodeWithText("Essays").assertExists()
        // Number-only badge; its semantics say "12 books".
        rule.onNodeWithText("12").assertExists()
        rule.onNodeWithContentDescription("12 books").assertExists()
        rule.onNodeWithText("12 books").assertDoesNotExist()
    }

    @Test
    fun tappingTheCardOpensTheShelf() {
        var opened = ""
        rule.setContent {
            MaterialTheme {
                ShelfCard(category = shelf(), bookCount = 1, covers = emptyList(), onClick = { opened = "shelf" })
            }
        }

        rule.onNodeWithText("Essays").performClick()
        rule.runOnIdle { assertEquals("shelf", opened) }
    }

    @Test
    fun fanDrawsUpToThreeCovers() {
        rule.setContent {
            MaterialTheme {
                ShelfCard(
                    category = shelf(),
                    bookCount = 3,
                    covers = listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg"),
                    onClick = { },
                )
            }
        }

        // The fan caps at three covers; a fourth on the list never adds a node.
        // (Tags live in the unmerged tree: the clickable card merges its descendants.)
        rule.onAllNodesWithTag("shelf-fan-cover", useUnmergedTree = true).assertCountEquals(3)
    }

    @Test
    fun emptyShelfShowsOnePlaceholderAndNoChip() {
        rule.setContent {
            MaterialTheme {
                ShelfCard(category = shelf(), bookCount = 0, covers = emptyList(), onClick = { })
            }
        }

        rule.onAllNodesWithTag("shelf-fan-cover", useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithTag("shelf-fan-placeholder", useUnmergedTree = true).assertCountEquals(1)
        rule.onNodeWithText("+0").assertDoesNotExist()
    }

    @Test
    fun overflowCountBecomesAPlusNChip() {
        rule.setContent {
            MaterialTheme {
                ShelfCard(category = shelf(), bookCount = 8, covers = emptyList(), onClick = { })
            }
        }

        rule.onNodeWithText("+8").assertExists()
    }

    @Test
    fun listRowCarriesTheSameTreatment() {
        rule.setContent {
            MaterialTheme {
                ShelfCardRow(category = shelf(), bookCount = 3, covers = emptyList(), onClick = { })
            }
        }

        rule.onNodeWithText("Essays").assertExists()
        rule.onNodeWithText("3").assertExists()
        rule.onNodeWithText("3 books").assertDoesNotExist()
    }
}
