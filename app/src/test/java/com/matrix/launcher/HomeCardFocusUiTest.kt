package com.matrix.launcher

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class HomeCardFocusUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun focusCardHandlesPressLongPressAndOrphanUp() {
        var clicks = 0
        var holds = 0
        val bridge = MatrixCardFocusBridge()
        compose.setContent {
            MatrixTvTheme {
                MatrixFocusCard(bridge = bridge, onClick = { clicks++ }, onLongClick = { holds++ }) {
                    Text("Hold card")
                }
            }
        }
        val card = compose.onNodeWithText("Hold card")
        card.requestFocus()
        card.assertIsFocused()
        check(bridge.focused) { "Expected bridge.focused after requestFocus" }

        // Orphan UP without a matching DOWN on this card must not click or long-press.
        card.performKeyPress(KeyEvent(AndroidKeyEvent(AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_CENTER)))
        compose.waitForIdle()
        check(clicks == 0 && holds == 0) { "Orphan UP triggered callback: clicks=$clicks holds=$holds" }

        // Short tap triggers onClick and clears pressed feedback.
        compose.mainClock.autoAdvance = false
        card.performKeyInput { keyDown(Key.DirectionCenter) }
        compose.runOnIdle { check(bridge.pressed) { "Expected bridge.pressed on DOWN" } }
        compose.mainClock.advanceTimeBy(120)
        card.performKeyInput { keyUp(Key.DirectionCenter) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        check(clicks == 1 && holds == 0 && !bridge.pressed) { "Tap failed: clicks=$clicks holds=$holds pressed=${bridge.pressed}" }

        // Long press fires onLongClick once and suppresses onClick on release.
        compose.mainClock.autoAdvance = false
        card.performKeyInput { keyDown(Key.DirectionCenter) }
        compose.runOnIdle { check(bridge.pressed) { "Expected bridge.pressed during hold" } }
        compose.mainClock.advanceTimeBy(420)
        compose.runOnIdle { check(holds == 1 && !bridge.pressed) { "Hold did not fire: holds=$holds pressed=${bridge.pressed}" } }
        card.performKeyInput { keyUp(Key.DirectionCenter) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        check(clicks == 1 && holds == 1) { "Long press leaked click: clicks=$clicks holds=$holds" }
    }

    @Test fun dpadRepeatThrottlePassesFirstPressAndLimitsRepeats() {
        compose.setContent {
            MatrixTvTheme {
                Column(Modifier.dpadRepeatThrottle(horizontalGateMs = 80L, verticalGateMs = 112L)) {
                    val b1 = remember { MatrixCardFocusBridge() }
                    val b2 = remember { MatrixCardFocusBridge() }
                    val b3 = remember { MatrixCardFocusBridge() }
                    MatrixFocusCard(b1, onClick = {}) { Text("One") }
                    MatrixFocusCard(b2, onClick = {}) { Text("Two") }
                    MatrixFocusCard(b3, onClick = {}) { Text("Three") }
                }
            }
        }
        val one = compose.onNodeWithText("One")
        one.requestFocus()
        one.assertIsFocused()
        // First press (repeatCount == 0) always moves focus immediately.
        one.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        val two = compose.onNodeWithText("Two")
        two.assertIsFocused()
        // First held repeat moves focus; an immediate repeat inside 112ms is dropped; after 112ms it moves again.
        val t0 = 1_000L
        two.performKeyPress(KeyEvent(AndroidKeyEvent(t0, t0, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN, 1)))
        compose.waitForIdle()
        compose.onNodeWithText("Three").assertIsFocused()
        compose.onNodeWithText("One").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("One").performKeyPress(KeyEvent(AndroidKeyEvent(t0, t0 + 40L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN, 2)))
        compose.waitForIdle()
        compose.onNodeWithText("One").assertIsFocused()
        compose.onNodeWithText("One").performKeyPress(KeyEvent(AndroidKeyEvent(t0, t0 + 130L, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_DOWN, 3)))
        compose.waitForIdle()
        compose.onNodeWithText("Two").assertIsFocused()
    }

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
        val firstReserve = homeRowCaptionReserve(listOf(previous, seeAll))
        val secondReserve = homeRowCaptionReserve(listOf(next))
        compose.setContent {
            MatrixTvTheme {
                val layout = HomeMediaCardLayout(
                    viewportHeight = 360.dp, previewBudget = { null }, scrolling = { false },
                    captions = rememberHomeCaptionStyles(),
                )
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

    @Test fun movingFocusAcrossHomeCardsKeepsTheirPlaces() {
        val repository = ComposeHomeRepository(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val first = MediaCard("a", "Alpha row", "", "link-a", metadata = "2024", mediaType = "Movie", summary = "First")
        val second = MediaCard("b", "Bravo row", "", "link-b", metadata = "2023", mediaType = "Movie", summary = "Second")
        val below = MediaCard("c", "Charlie row", "", "link-c", metadata = "2022", mediaType = "Series", summary = "Third")
        compose.setContent {
            MatrixTvTheme {
                MatrixHome(
                    snapshot = HomeSnapshot(
                        apps = listOf(LaunchApp("app.one", "One")),
                        favorites = listOf("app.one"),
                        rows = listOf(
                            MediaRow("row-1", "First channel", listOf(first, second)),
                            MediaRow("row-2", "Second channel", listOf(below)),
                        ),
                        status = "",
                    ),
                    loading = false,
                    clockProvider = { java.time.LocalDateTime.of(2026, 12, 25, 12, 0) },
                    repository = repository,
                    active = true,
                    wallpaper = null,
                    network = NetworkState(connected = true),
                    homeRequest = 0,
                    cinema = null,
                    movieFocus = {},
                    settings = {},
                    apps = {},
                    refresh = {},
                    inputs = {},
                    wifi = {},
                    search = {},
                    appClick = {},
                    favoritesEdit = {},
                    mediaClick = {},
                    mediaHold = { _, _ -> },
                    appHold = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("One").assertIsFocused()
        compose.onNodeWithContentDescription("One").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        val alpha = compose.onNodeWithText("Alpha row")
        alpha.assertIsFocused()
        val alphaBefore = alpha.getBoundsInRoot()
        val bravoBefore = compose.onNodeWithText("Bravo row").getBoundsInRoot()
        alpha.performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithText("Bravo row").assertIsFocused()
        val alphaAfter = compose.onNodeWithText("Alpha row").getBoundsInRoot()
        val bravoAfter = compose.onNodeWithText("Bravo row").getBoundsInRoot()
        fun centerX(bounds: androidx.compose.ui.unit.DpRect) = (bounds.left.value + bounds.right.value) / 2f
        fun centerY(bounds: androidx.compose.ui.unit.DpRect) = (bounds.top.value + bounds.bottom.value) / 2f
        check(kotlin.math.abs(centerX(alphaBefore) - centerX(alphaAfter)) < 1f &&
            kotlin.math.abs(centerY(alphaBefore) - centerY(alphaAfter)) < 1f &&
            kotlin.math.abs(centerX(bravoBefore) - centerX(bravoAfter)) < 1f &&
            kotlin.math.abs(centerY(bravoBefore) - centerY(bravoAfter)) < 1f) {
            "Home cards moved while focus changed. alpha $alphaBefore -> $alphaAfter bravo $bravoBefore -> $bravoAfter"
        }
        compose.onNodeWithText("Bravo row").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText("Charlie row").assertIsFocused()
    }
}
