package com.matrix.launcher

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.matrix.launcher.core.IptvPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IptvRepositoryTest {
    @Test fun managesCustomSourcesAndFavorites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("iptv_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val repo = IptvRepository(context, prefs)

        assertEquals(IptvPlaylist.DEFAULT_SOURCE_ID, repo.activeSourceId)
        assertNull(repo.addCustomSource("Bad", "ftp://invalid.example/list.m3u"))

        val added = repo.addCustomSource("My Free List", "https://example.com/my.m3u8")
        assertNotNull(added)
        assertEquals(added!!.id, repo.activeSourceId)
        assertTrue(repo.customSources().any { it.url == "https://example.com/my.m3u8" })

        val channel = IptvPlaylist.Channel(
            "id1", "Demo News", "https://example.com/news.m3u8", "", "News", "", added.id
        )
        assertTrue(repo.toggleFavorite(channel))
        assertTrue(repo.isFavorite(channel.streamUrl))
        assertFalse(repo.toggleFavorite(channel))
        assertFalse(repo.isFavorite(channel.streamUrl))

        repo.removeCustomSource(added.id)
        assertTrue(repo.customSources().isEmpty())
        assertEquals(IptvPlaylist.DEFAULT_SOURCE_ID, repo.activeSourceId)

        assertTrue(repo.isSourceEnabled("iptv-org-tel"))
        assertFalse(repo.toggleSourceEnabled("iptv-org-tel"))
        assertFalse(repo.isSourceEnabled("iptv-org-tel"))
        assertTrue(repo.toggleSourceEnabled("iptv-org-tel"))

        assertEquals("", repo.preferredSubtitleLang)
        repo.preferredSubtitleLang = "te"
        assertEquals("te", repo.preferredSubtitleLang)

        assertEquals("", repo.preferredAudioLang)
        repo.preferredAudioLang = "te"
        assertEquals("te", repo.preferredAudioLang)

        assertTrue(repo.epgEnabled)
        repo.epgEnabled = false
        assertFalse(repo.epgEnabled)

        assertEquals(IptvPlaylist.SortMode.CLARITY, repo.sortMode)
        repo.sortMode = IptvPlaylist.SortMode.NAME
        assertEquals(IptvPlaylist.SortMode.NAME, repo.sortMode)

        assertFalse(repo.hideUnplayable)
        repo.hideUnplayable = true
        assertTrue(repo.hideUnplayable)

        assertFalse(repo.allowHttpStreams)
        repo.allowHttpStreams = true
        assertTrue(repo.allowHttpStreams)

        repo.activeSourceId = IptvPlaylist.ALL_ENABLED_SOURCE_ID
        assertEquals(IptvPlaylist.ALL_ENABLED_SOURCE_ID, repo.activeSourceId)
    }

    @Test fun blocksHttpPlaylistLoadUntilOptedIn() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("iptv_http_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val repo = IptvRepository(context, prefs)
        val httpSource = IptvPlaylist.Source("custom-http", "HTTP Demo", "http://127.0.0.1:1/list.m3u", "Test", false)
        val result = repo.loadChannels(httpSource)
        assertTrue(result.channels.isEmpty())
        assertTrue(result.status.contains("HTTP is off", ignoreCase = true))
    }

    @Test fun tracksRecentChannelsMruAndBuildsCachedHomeRowsOffline() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("iptv_home_rows_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val repo = IptvRepository(context, prefs)

        repo.recordRecent("https://example.com/a.m3u8")
        repo.recordRecent("https://example.com/b.m3u8")
        repo.recordRecent("https://example.com/a.m3u8")
        assertEquals(listOf("https://example.com/a.m3u8", "https://example.com/b.m3u8"), repo.recentUrls())

        // Seed cached playlist file directly so zero network calls happen.
        val cacheDir = java.io.File(context.cacheDir, "iptv").apply { mkdirs() }
        val telFile = java.io.File(cacheDir, "iptv-org-tel.m3u")
        telFile.writeText(
            """
            #EXTM3U
            #EXTINF:-1 group-title="News",ETV Telugu HD (1080p)
            https://example.com/etv-hd.m3u8
            #EXTINF:-1 group-title="Movies",Classic SD (360p)
            https://example.com/classic-sd.m3u8
            """.trimIndent(),
            Charsets.UTF_8,
        )
        val favChannel = IptvPlaylist.Channel("1", "Classic SD", "https://example.com/classic-sd.m3u8", "", "Movies", "", "iptv-org-tel")
        repo.toggleFavorite(favChannel)

        val (favs, hd, names) = repo.loadCachedHomeRows(10)
        assertEquals(1, favs.size)
        assertEquals("https://example.com/classic-sd.m3u8", favs[0].streamUrl)
        assertTrue(hd.any { it.streamUrl == "https://example.com/etv-hd.m3u8" })
        assertTrue(names.containsKey("iptv-org-tel"))
        telFile.delete()
    }
}
