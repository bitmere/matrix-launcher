package com.matrix.launcher

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.matrix.launcher.core.IptvPlaylist
import com.matrix.launcher.core.IptvSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PLAYLIST_TYPES = arrayOf(
    "audio/x-mpegurl",
    "application/vnd.apple.mpegurl",
    "application/x-mpegurl",
    "text/plain",
    "*/*",
)

@Composable
internal fun MatrixIptvScreen(
    page: String,
    push: (String) -> Unit,
    back: () -> Unit,
    open: (Intent) -> Unit,
    notice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var playlist by remember { mutableStateOf<IptvPlaylist?>(null) }
    val source = remember(revision) { IptvLibrary.sourceLabel(context) }
    var handledReload by remember { mutableIntStateOf(0) }
    val loadFailed = stringResource(R.string.iptv_load_failed)
    val urlInvalid = stringResource(R.string.iptv_url_invalid)

    fun reload(force: Boolean) {
        if (source.isEmpty()) {
            playlist = null
            error = ""
            loading = false
            return
        }
        loading = true
        error = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { IptvLibrary.load(context, force) } }
            loading = false
            result.fold(
                onSuccess = { playlist = it },
                onFailure = { failure ->
                    playlist = null
                    error = failure.message ?: loadFailed
                },
            )
        }
    }

    LaunchedEffect(page, revision, reloadTick) {
        if (page == "iptv" || page == "iptv-channels" || page == "iptv-all" || page.startsWith("iptv-group:")) {
            val force = reloadTick != handledReload
            handledReload = reloadTick
            reload(force)
        }
    }

    when {
        page == "iptv-sources" -> MatrixMenu(
            stringResource(R.string.iptv_sources_title),
            IptvSources.PUBLIC.map { source ->
                MatrixMenuItem(source.title, source.detail, selected = IptvLibrary.savedUrl(context) == source.url, id = source.id)
            },
            back,
            stringResource(R.string.iptv_sources_help),
        ) { index ->
            val source = IptvSources.PUBLIC.getOrNull(index) ?: return@MatrixMenu
            runCatching { IptvLibrary.saveUrl(context, source.url) }
                .onSuccess { revision++; back() }
                .onFailure { notice(it.message ?: urlInvalid) }
        }
        page == "iptv-url" -> SettingsForm(
            stringResource(R.string.iptv_url_title),
            stringResource(R.string.iptv_url_help),
            listOf(FormField("url", stringResource(R.string.iptv_url_field), IptvLibrary.savedUrl(context), secret = true)),
            back,
        ) { values ->
            val url = values["url"].orEmpty()
            runCatching { IptvLibrary.saveUrl(context, url) }
                .onSuccess { revision++; back() }
                .onFailure { notice(it.message ?: urlInvalid) }
        }
        page == "iptv-channels" || page == "iptv-all" || page.startsWith("iptv-group:") -> ChannelPage(
            page, playlist, loading, error, push, back, open, notice,
        )
        else -> SettingsPage(
            stringResource(R.string.iptv_title),
            stringResource(R.string.iptv_description),
            buildList {
                add(SettingAction(stringResource(R.string.iptv_sources_title), source.ifBlank { stringResource(R.string.iptv_sources_detail) }) {
                    push("iptv-sources")
                })
                add(SettingAction(stringResource(R.string.iptv_url_title), stringResource(R.string.iptv_url_detail)) {
                    push("iptv-url")
                })
                add(SettingAction(stringResource(R.string.iptv_file_title), stringResource(R.string.iptv_file_detail)) {
                    MatrixSaf.notice(context, MatrixSaf.open(PLAYLIST_TYPES) { uri ->
                        if (uri == null) return@open
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) { runCatching { IptvLibrary.saveFile(context, uri) } }
                            saved.fold(
                                onSuccess = { revision++ },
                                onFailure = { notice(it.message ?: loadFailed) },
                            )
                        }
                    }, notice)
                })
                if (source.isNotEmpty()) {
                    add(SettingAction(stringResource(R.string.iptv_channels_title), channelDetail(playlist, loading, error)) {
                        push("iptv-channels")
                    })
                    add(SettingAction(stringResource(R.string.iptv_reload_title), stringResource(R.string.iptv_reload_detail)) {
                        reloadTick++
                    })
                    add(SettingAction(stringResource(R.string.iptv_remove_title), stringResource(R.string.iptv_remove_detail), role = MatrixControlRole.Destructive) {
                        IptvLibrary.clear(context)
                        playlist = null
                        revision++
                    })
                }
            },
            back,
        )
    }
}

@Composable
private fun ChannelPage(
    page: String,
    playlist: IptvPlaylist?,
    loading: Boolean,
    error: String,
    push: (String) -> Unit,
    back: () -> Unit,
    open: (Intent) -> Unit,
    notice: (String) -> Unit,
) {
    val context = LocalContext.current
    val noPlayer = stringResource(R.string.iptv_no_player)
    when {
        loading && playlist == null -> MatrixStatusPage(stringResource(R.string.iptv_channels_title), stringResource(R.string.iptv_loading), true, back)
        error.isNotBlank() && playlist == null -> MatrixStatusPage(stringResource(R.string.iptv_channels_title), error, false, back)
        playlist == null || playlist.channels.isEmpty() -> MatrixStatusPage(stringResource(R.string.iptv_channels_title), stringResource(R.string.iptv_empty), false, back)
        page == "iptv-channels" && playlist.groups.isNotEmpty() -> MatrixMenu(
            stringResource(R.string.iptv_channels_title),
            buildList {
                add(MatrixMenuItem(stringResource(R.string.iptv_all_channels), playlist.channels.size.toString(), id = "all"))
                playlist.groups.forEachIndexed { index, group ->
                    add(MatrixMenuItem(group, playlist.inGroup(group).size.toString(), id = "group-$index"))
                }
            },
            back,
        ) { index ->
            if (index == 0) push("iptv-all")
            else push("iptv-group:${index - 1}")
        }
        else -> {
            val channels = if (page.startsWith("iptv-group:")) {
                val group = playlist.groups.getOrNull(page.removePrefix("iptv-group:").toIntOrNull() ?: -1)
                if (group == null) emptyList() else playlist.inGroup(group)
            } else playlist.channels
            MatrixMenu(
                stringResource(R.string.iptv_channels_title),
                channels.mapIndexed { index, channel -> MatrixMenuItem(channel.name, channel.group, id = "channel-$index") },
                back,
                error,
            ) { index ->
                val channel = channels.getOrNull(index) ?: return@MatrixMenu
                val intent = IptvPlayer.intent(context, channel.url)
                if (intent != null) open(intent) else notice(noPlayer)
            }
        }
    }
}

@Composable
private fun channelDetail(playlist: IptvPlaylist?, loading: Boolean, error: String): String = when {
    loading -> stringResource(R.string.iptv_loading)
    error.isNotBlank() -> error
    playlist == null -> stringResource(R.string.iptv_channels_detail)
    else -> playlist.channels.size.toString()
}
