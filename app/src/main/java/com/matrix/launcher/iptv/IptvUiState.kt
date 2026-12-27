package com.matrix.launcher

import androidx.compose.runtime.Immutable
import com.matrix.launcher.core.IptvPlaylist

/** Explicit sealed UI state for the Live TV channel feed (eliminates ambiguous loading/empty/error fallthroughs). */
internal sealed interface IptvFeedState {
    data object Loading : IptvFeedState
    data class Content(val channels: List<IptvPlaylist.Channel>) : IptvFeedState
    data class Empty(val filtered: Boolean) : IptvFeedState
    data class Error(val message: String) : IptvFeedState
}

/** Immutable helper to derive [IptvFeedState] deterministically from loader and filter results. */
@Immutable
internal data class IptvStatusSummary(
    val sourceCount: Int,
    val totalChannels: Int,
    val visibleChannels: Int,
    val hdCount: Int,
    val unplayableCount: Int,
)

internal fun deriveIptvFeedState(
    loading: Boolean,
    hasEnabledSources: Boolean,
    loadError: String,
    allChannels: List<IptvPlaylist.Channel>,
    filteredChannels: List<IptvPlaylist.Channel>,
): IptvFeedState = when {
    loading && allChannels.isEmpty() && hasEnabledSources -> IptvFeedState.Loading
    allChannels.isEmpty() && loadError.isNotBlank() -> IptvFeedState.Error(loadError)
    filteredChannels.isEmpty() -> IptvFeedState.Empty(filtered = allChannels.isNotEmpty())
    else -> IptvFeedState.Content(filteredChannels)
}
