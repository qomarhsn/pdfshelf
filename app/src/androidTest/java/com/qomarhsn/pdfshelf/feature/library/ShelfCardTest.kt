package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qomarhsn.pdfshelf.core.database.CategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tonal shelf cards on Library home: books fanned like loose papers inside a container
 * card, the shelf name below, the count said to TalkBack on the card itself (the visual
 * count badge retired in the user-approved UI-7 pass), and a "+N" chip when the fan does
 * not fit the count. An empty shelf is a small glyph plus a quiet hint, not a grey slab.
 * The card itself is the tap target.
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
    fun cardShowsNameAndCountWithoutABadge() {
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
        // No number badge on the card any more; the count rides on the card's description.
        rule.onNodeWithText("12").assertDoesNotExist()
        rule.onNodeWithText("12 books").assertDoesNotExist()
        rule.onNodeWithContentDescription("12 books").assertExists()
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
    fun emptyShelfShowsQuietHintInsteadOfASlab() {
        rule.setContent {
            MaterialTheme {
                ShelfCard(category = shelf(), bookCount = 0, covers = emptyList(), onClick = { })
            }
        }

        // No cover placeholder slab and no fan covers; a small glyph plus the hint text.
        rule.onAllNodesWithTag("shelf-fan-cover", useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithTag("shelf-fan-empty", useUnmergedTree = true).assertCountEquals(1)
        rule.onNodeWithText("No books").assertExists()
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
        rule.onNodeWithText("3").assertDoesNotExist()
        rule.onNodeWithContentDescription("3 books").assertExists()
    }

    @Test
    fun emptyAndFilledShelfCardsShareOneHeight() {
        rule.setContent {
            MaterialTheme {
                Row(modifier = Modifier.fillMaxWidth().height(280.dp)) {
                    Box(modifier = Modifier.weight(1f).testTag("shelf-empty")) {
                        ShelfCard(shelf("empty"), bookCount = 0, covers = emptyList(), onClick = { })
                    }
                    Box(modifier = Modifier.weight(1f).testTag("shelf-filled")) {
                        ShelfCard(
                            shelf("filled"),
                            bookCount = 3,
                            covers = listOf("a.jpg", "b.jpg", "c.jpg"),
                            onClick = { },
                        )
                    }
                }
            }
        }

        val empty = rule.onNodeWithTag("shelf-empty").fetchSemanticsNode().boundsInRoot.height
        val filled = rule.onNodeWithTag("shelf-filled").fetchSemanticsNode().boundsInRoot.height
        assertTrue("filled card must actually measure for this test", filled > 0)
        assertEquals(empty.toFloat(), filled.toFloat(), 0.5f)
    }
}
