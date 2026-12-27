package com.matrix.launcher

import com.matrix.launcher.core.IptvPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvUiStateTest {
    private val sampleChannel = IptvPlaylist.Channel(
        "src:1",
        "Test HD",
        "https://example.com/live.m3u8",
        "",
        "News",
        "",
        "src",
    )

    @Test
    fun loadingWithoutChannelsReturnsLoading() {
        val state = deriveIptvFeedState(
            loading = true,
            hasEnabledSources = true,
            loadError = "",
            allChannels = emptyList(),
            filteredChannels = emptyList(),
        )
        assertEquals(IptvFeedState.Loading, state)
    }

    @Test
    fun errorWithoutChannelsReturnsError() {
        val state = deriveIptvFeedState(
            loading = false,
            hasEnabledSources = true,
            loadError = "Network unavailable",
            allChannels = emptyList(),
            filteredChannels = emptyList(),
        )
        assertTrue(state is IptvFeedState.Error)
        assertEquals("Network unavailable", (state as IptvFeedState.Error).message)
    }

    @Test
    fun emptyFilteredDistinguishesUnfilteredVsFiltered() {
        val unfiltered = deriveIptvFeedState(
            loading = false,
            hasEnabledSources = true,
            loadError = "",
            allChannels = emptyList(),
            filteredChannels = emptyList(),
        )
        assertEquals(IptvFeedState.Empty(filtered = false), unfiltered)

        val filtered = deriveIptvFeedState(
            loading = false,
            hasEnabledSources = true,
            loadError = "",
            allChannels = listOf(sampleChannel),
            filteredChannels = emptyList(),
        )
        assertEquals(IptvFeedState.Empty(filtered = true), filtered)
    }

    @Test
    fun nonEmptyFilteredReturnsContent() {
        val state = deriveIptvFeedState(
            loading = false,
            hasEnabledSources = true,
            loadError = "",
            allChannels = listOf(sampleChannel),
            filteredChannels = listOf(sampleChannel),
        )
        assertTrue(state is IptvFeedState.Content)
        assertEquals(1, (state as IptvFeedState.Content).channels.size)
    }
}
