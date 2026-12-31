package com.matrix.launcher

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class HomeFavoritesReturnUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun downToFirstChannelAndUpReturnsFavoritesToHeroOrigin() {
        val repository = ComposeHomeRepository(ApplicationProvider.getApplicationContext())
        val inspection = MatrixUiInspection()
        val snapshot = HomeSnapshot(
            apps = listOf(
                LaunchApp("app.one", "One"),
                LaunchApp("app.two", "Two"),
            ),
            favorites = listOf("app.one", "app.two"),
            rows = listOf(
                MediaRow(
                    id = "channel-row-1",
                    title = "Continue watching",
                    cards = listOf(
                        MediaCard("c1", "First Show", "", "link-1", metadata = "2025 · IMDb 8.0", mediaType = "Series"),
                        MediaCard("c2", "Second Show", "", "link-2", metadata = "2024 · IMDb 7.5", mediaType = "Movie"),
                    ),
                ),
                MediaRow(
                    id = "channel-row-2",
                    title = "Short row",
                    cards = listOf(MediaCard("single", "Only Show", "", "link-3")),
                ),
            ),
            status = "",
        )
        compose.setContent {
            CompositionLocalProvider(LocalMatrixUiInspection provides inspection) {
                MatrixTvTheme {
                    MatrixHome(
                        snapshot = snapshot,
                        loading = false,
                        clockProvider = { LocalDateTime.of(2026, 12, 26, 7, 51) },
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
        }
        compose.waitForIdle()
        val firstFav = compose.onNodeWithContentDescription("One")
        firstFav.assertIsFocused()
        val column = requireNotNull(inspection.homeColumn)
        assertEquals(0, column.firstVisibleItemIndex)
        assertEquals(0, column.firstVisibleItemScrollOffset)

        firstFav.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        val firstCard = compose.onNodeWithText("First Show")
        firstCard.assertIsFocused()

        firstCard.performKeyInput { pressKey(Key.DirectionLeft) }
        firstCard.assertIsFocused()
        firstCard.performKeyInput { pressKey(Key.DirectionDown) }
        val single = compose.onNodeWithText("Only Show")
        single.assertIsFocused()
        single.performKeyInput { pressKey(Key.DirectionRight) }
        single.assertIsFocused()
        single.performKeyInput { pressKey(Key.DirectionLeft) }
        single.assertIsFocused()
        single.performKeyInput { pressKey(Key.DirectionUp) }
        firstCard.assertIsFocused()
        firstCard.performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("One").assertIsFocused()
        assertEquals(0, column.firstVisibleItemIndex)
        assertEquals(0, column.firstVisibleItemScrollOffset)
    }
}
