package com.matrix.launcher

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class HomeCardFocusUiTest {
    @get:Rule val compose = createComposeRule()

    private val previous = MediaCard(
        "prev", "Previous title", "", "link-prev",
        metadata = "2024 · IMDb 7.1", mediaType = "Movie", summary = "A longer home summary",
    )
    private val seeAll = MediaCard("see", "See all", "", "simkl-list:watch")
    private val next = MediaCard(
        "next", "Next row title", "", "link-next",
        metadata = "2023 · IMDb 6.8", mediaType = "Movie", summary = "Next row summary",
    )

    @Test fun downFromSeeAllMovesToTheNextRow() {
        val layout = HomeMediaCardLayout(viewportHeight = 360.dp, previewBudget = { null }, scrolling = { false })
        val firstReserve = homeRowCaptionReserve(listOf(previous, seeAll))
        val secondReserve = homeRowCaptionReserve(listOf(next))
        compose.setContent {
            MatrixTvTheme {
                Column(Modifier.fillMaxSize()) {
                    val first = rememberLazyListState()
                    val second = rememberLazyListState()
                    MatrixFocusRow(first, 48.dp, 120.dp, "row-1", 960.dp) { slot ->
                        item {
                            MatrixMediaCard(previous, slot, {}, home = layout, onLongClick = {},
                                reserveMetaLine = firstReserve.first, reserveSummaryLine = firstReserve.second) {}
                        }
                        item {
                            MatrixMediaCard(seeAll, slot, {}, home = layout,
                                reserveMetaLine = firstReserve.first, reserveSummaryLine = firstReserve.second) {}
                        }
                    }
                    MatrixFocusRow(second, 48.dp, 120.dp, "row-2", 960.dp) { slot ->
                        item {
                            MatrixMediaCard(next, slot, {}, home = layout, onLongClick = {},
                                reserveMetaLine = secondReserve.first, reserveSummaryLine = secondReserve.second) {}
                        }
                    }
                }
            }
        }
        val previousBounds = compose.onNodeWithText("Previous title").getBoundsInRoot()
        val seeAllNode = compose.onNodeWithContentDescription("See all")
        val seeAllBounds = seeAllNode.getBoundsInRoot()
        seeAllNode.requestFocus()
        seeAllNode.assertIsFocused()
        seeAllNode.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        val landedOnPrevious = runCatching { compose.onNodeWithText("Previous title").assertIsFocused() }.isSuccess
        val landedOnNext = runCatching { compose.onNodeWithText("Next row title").assertIsFocused() }.isSuccess
        check(previousBounds.bottom == seeAllBounds.bottom) {
            "See all is shorter than the card beside it. previous=$previousBounds seeAll=$seeAllBounds"
        }
        check(!landedOnPrevious) {
            "Down from See all focused the previous card. previous=$previousBounds seeAll=$seeAllBounds"
        }
        check(landedOnNext) {
            "Down from See all did not reach the next row. previous=$previousBounds seeAll=$seeAllBounds landedOnPrevious=$landedOnPrevious"
        }
    }

    @Test fun downInASeeAllGridMovesToTheCardBelow() {
        val cards = listOf(
            MediaCard("1", "Alpha", "", "a", metadata = "2024", mediaType = "Movie", summary = "One"),
            MediaCard("2", "Bravo", "", "b", metadata = "2024", mediaType = "Movie"),
            MediaCard("3", "Charlie", "", "c", mediaType = "Movie", summary = "Three"),
            MediaCard("4", "Delta", "", "d", metadata = "2023", mediaType = "Series", summary = "Four"),
            MediaCard("5", "Echo", "", "e", metadata = "2022", mediaType = "Movie", summary = "Five"),
            MediaCard("6", "Foxtrot", "", "f", metadata = "2021", mediaType = "Movie", summary = "Six"),
        )
        compose.setContent {
            MatrixTvTheme {
                val state = rememberLazyGridState()
                val initial = remember { FocusRequester() }
                MatrixMediaGrid(cards, 960.dp, 5, state, "1", initial, { _, _ -> }, {}, Modifier.fillMaxSize())
            }
        }
        val alpha = compose.onNodeWithText("Alpha")
        alpha.requestFocus()
        alpha.assertIsFocused()
        alpha.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        val stayedOrPrevious = runCatching { compose.onNodeWithText("Alpha").assertIsFocused() }.isSuccess ||
            runCatching { compose.onNodeWithText("Bravo").assertIsFocused() }.isSuccess
        val movedDown = runCatching { compose.onNodeWithText("Foxtrot").assertIsFocused() }.isSuccess
        check(movedDown && !stayedOrPrevious) {
            "Down in the See all grid did not move to the card below"
        }
    }
}
