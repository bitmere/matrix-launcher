package com.matrix.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class HomeColdStartUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun loadingHomeDoesNotFocusEditFavorites() {
        val repository = ComposeHomeRepository(ApplicationProvider.getApplicationContext())
        var loading by mutableStateOf(true)
        var snapshot by mutableStateOf(HomeSnapshot(status = "Loading Home…"))
        compose.setContent {
            MatrixTvTheme {
                MatrixHome(
                    snapshot = snapshot,
                    loading = loading,
                    clockProvider = { LocalDateTime.of(2026, 12, 25, 12, 0) },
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
        compose.onNodeWithContentDescription("Edit favorites").assertDoesNotExist()
        compose.onNodeWithContentDescription("Inputs").assertIsFocused()

        snapshot = HomeSnapshot(
            apps = listOf(LaunchApp("app.one", "One")),
            favorites = listOf("app.one"),
            status = "",
        )
        loading = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("One").assertIsFocused()
        compose.onNodeWithText("Edit favorites").assertExists()
    }
}
