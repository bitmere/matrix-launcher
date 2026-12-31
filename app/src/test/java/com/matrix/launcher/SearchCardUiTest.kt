package com.matrix.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class SearchCardUiTest {
    @get:Rule val compose = createComposeRule()

    private val cards = listOf(
        MediaCard("1", "Dhandoraa", "", "link", portrait = true, metadata = "2025 · IMDb 6.4", mediaType = "Movie", summary = "Why: exact title match"),
        MediaCard("2", "Balagam", "", "link", portrait = true, metadata = "2023 · IMDb 7.3", mediaType = "Movie", summary = "Why: rural drama"),
        MediaCard("3", "Dasara", "", "link", portrait = true, metadata = "2023 · IMDb 6.5", mediaType = "Movie", summary = "Why: Telugu drama"),
        MediaCard("4", "Palasa 1978", "", "link", portrait = true, metadata = "2020 · IMDb 6.3", mediaType = "Movie", summary = "Why: period drama"),
        MediaCard("5", "Cinema", "", "link", portrait = true, metadata = "2024 · IMDb 7.0", mediaType = "Movie", summary = "Why: another pick"),
    )

    @Test fun searchResultTitleAndTypeBadgeAreFullyVisibleOnATvViewport() {
        compose.setContent {
            MatrixTvTheme {
                // Same vertical budget as the search panel on a 960×540 TV:
                // panel inset, search field, provider chips, result count, and the two-line summary.
                Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 28.dp)) {
                    Box(Modifier.fillMaxWidth().height(48.dp))
                    Box(Modifier.fillMaxWidth().height(60.dp))
                    Box(Modifier.fillMaxWidth().height(36.dp))
                    Box(Modifier.fillMaxWidth().height(64.dp))
                    MatrixMediaGrid(
                        cards = cards,
                        windowWidth = 960.dp,
                        columns = 5,
                        state = rememberLazyGridState(),
                        restoreId = null,
                        initial = remember { FocusRequester() },
                        focused = { _, _ -> },
                        open = {},
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
        }
        val title = compose.onNodeWithText("Dhandoraa", useUnmergedTree = true)
        val clipped = title.getBoundsInRoot()
        val full = title.getUnclippedBoundsInRoot()
        assertEquals("title is clipped", full.bottom.value, clipped.bottom.value, 0.5f)
        assertTrue("title bottom ${clipped.bottom} exceeds the TV viewport", clipped.bottom <= 540.dp)
        assertTrue("title height ${clipped.bottom - clipped.top}", (clipped.bottom - clipped.top) >= 16.dp)
        assertTrue("title width ${clipped.right - clipped.left}", (clipped.right - clipped.left) >= 80.dp)

        val movies = compose.onAllNodesWithText("Movie")
        movies.fetchSemanticsNodes().forEachIndexed { index, _ ->
            val node = movies[index]
            val clippedBadge = node.getBoundsInRoot()
            val fullBadge = node.getUnclippedBoundsInRoot()
            assertEquals("Movie badge is clipped", fullBadge.right.value, clippedBadge.right.value, 0.5f)
            assertTrue("Movie badge is too narrow to show the full word", (clippedBadge.right - clippedBadge.left) >= 40.dp)
        }
        val rating = compose.onNodeWithText("★ 6.4")
        val ratingClipped = rating.getBoundsInRoot()
        val ratingFull = rating.getUnclippedBoundsInRoot()
        assertEquals("rating badge is clipped", ratingFull.right.value, ratingClipped.right.value, 0.5f)

        val summary = compose.onNodeWithText("Why: exact title match", useUnmergedTree = true)
        val summaryClipped = summary.getBoundsInRoot()
        val summaryFull = summary.getUnclippedBoundsInRoot()
        assertEquals("summary is clipped", summaryFull.bottom.value, summaryClipped.bottom.value, 0.5f)
        assertTrue("summary bottom ${summaryClipped.bottom} exceeds the TV viewport", summaryClipped.bottom <= 540.dp)
    }

    @Test fun aiSummaryLeavesRoomForReadableSearchCards() {
        compose.setContent {
            MatrixTvTheme {
                Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 28.dp)) {
                    Box(Modifier.fillMaxWidth().height(48.dp))
                    Box(Modifier.fillMaxWidth().height(60.dp))
                    MatrixSearchResultsHeading(
                        "10 titles found · deepseek-v4.1-flash (Neuralwatt)",
                        "I researched Nayanthara's 2025-2026 slate, including her Telugu comeback and high-profile 2026 films.",
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        MatrixMediaGrid(
                            cards = cards,
                            windowWidth = 960.dp,
                            columns = 5,
                            state = rememberLazyGridState(),
                            restoreId = null,
                            initial = remember { FocusRequester() },
                            focused = { _, _ -> },
                            open = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        val summaryTitle = compose.onNodeWithText("I researched", substring = true, useUnmergedTree = true)
        val summaryBounds = summaryTitle.getBoundsInRoot()
        assertTrue("summary panel grew to ${summaryBounds.bottom}", summaryBounds.bottom < 250.dp)

        val title = compose.onNodeWithText("Dhandoraa", useUnmergedTree = true)
        val clipped = title.getBoundsInRoot()
        val full = title.getUnclippedBoundsInRoot()
        assertEquals("title is clipped", full.right.value, clipped.right.value, 0.5f)
        assertTrue("title width ${clipped.right - clipped.left} is too narrow to read", (clipped.right - clipped.left) >= 80.dp)
        assertTrue("title bottom ${clipped.bottom} exceeds the TV viewport", clipped.bottom <= 540.dp)

        val year = compose.onNodeWithText("2025 · IMDb 6.4", useUnmergedTree = true)
        val yearClipped = year.getBoundsInRoot()
        val yearFull = year.getUnclippedBoundsInRoot()
        assertEquals("metadata is clipped", yearFull.right.value, yearClipped.right.value, 0.5f)
    }

    @Test fun shortResultAreaKeepsTheCardSizePoster() {
        compose.setContent {
            MatrixTvTheme {
                Box(Modifier.fillMaxWidth().height(140.dp)) {
                    MatrixMediaGrid(
                        cards = cards,
                        windowWidth = 960.dp,
                        columns = 5,
                        state = rememberLazyGridState(),
                        restoreId = null,
                        initial = remember { FocusRequester() },
                        focused = { _, _ -> },
                        open = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        val title = compose.onNodeWithText("Dhandoraa", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("short grid title width ${title.right - title.left}", (title.right - title.left) >= 80.dp)
    }

    @Test fun pinnedListButtonShowsOneCheck() {
        compose.setContent {
            MatrixTvTheme {
                MatrixButton(onClick = {}, role = MatrixControlRole.Commit) {
                    androidx.tv.material3.Text("On Home")
                }
            }
        }
        compose.onNodeWithText("On Home").assertExists()
        compose.onNodeWithText("On Home ✓").assertDoesNotExist()
        compose.onNodeWithText("✓").assertDoesNotExist()
    }
}
