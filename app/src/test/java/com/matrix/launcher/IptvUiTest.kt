package com.matrix.launcher

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-mdpi")
class IptvUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun iptvPageAsksForAPlaylistBeforeShowingChannels() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        IptvLibrary.clear(context)
        compose.setContent {
            MatrixTvTheme { Box(Modifier.fillMaxSize()) { MatrixIptvScreen("iptv", {}, {}, {}, {}) } }
        }
        compose.onNodeWithText("Public playlists").assertIsDisplayed()
        compose.onNodeWithText("Playlist address").assertIsDisplayed()
        compose.onNodeWithText("Playlist file").assertIsDisplayed()
        compose.onNodeWithText("Channels").assertDoesNotExist()
    }

    @Test fun publicPlaylistChoicesAreListed() {
        compose.setContent {
            MatrixTvTheme { Box(Modifier.fillMaxSize()) { MatrixIptvScreen("iptv-sources", {}, {}, {}, {}) } }
        }
        compose.onNodeWithText("India").assertIsDisplayed()
        compose.onNodeWithText("News").assertIsDisplayed()
    }

    @Test fun savedPlaylistShowsChannelNames() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        IptvLibrary.clear(context)
        val file = File(context.cacheDir, "ui-playlist.m3u")
        file.writeText("#EXTM3U\n#EXTINF:-1 group-title=\"News\",City News\nhttps://cdn.example/city.m3u8\n")
        IptvLibrary.saveFile(context, Uri.fromFile(file))
        compose.setContent {
            MatrixTvTheme { Box(Modifier.fillMaxSize()) { MatrixIptvScreen("iptv-channels", {}, {}, {}, {}) } }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("News").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("News").assertIsDisplayed()
        compose.onNodeWithText("All channels").assertIsDisplayed()
    }
}
