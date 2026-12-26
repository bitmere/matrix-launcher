@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.matrix.launcher.core.IptvPlaylist
import java.util.Locale
import kotlinx.coroutines.delay

private data class SubtitleOption(
    val id: String,
    val label: String,
    val languageCode: String,
    val group: Tracks.Group,
    val trackIndex: Int,
    val selected: Boolean,
)

private fun subtitleLabel(language: String?, formatLabel: String?, fallbackIndex: Int): String {
    val code = language?.trim().orEmpty()
    val display = if (code.isNotEmpty() && code != "und") {
        runCatching {
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault())
                .replaceFirstChar { it.titlecase(Locale.getDefault()) }
        }.getOrDefault(code)
    } else ""
    return when {
        !formatLabel.isNullOrBlank() && display.isNotBlank() && !formatLabel.contains(display, ignoreCase = true) ->
            "$display · $formatLabel"
        !formatLabel.isNullOrBlank() -> formatLabel
        display.isNotBlank() -> display
        else -> "Subtitle $fallbackIndex"
    }
}

/** Pure-Compose live IPTV player backed by Media3 ExoPlayer + PlayerSurface (zero AndroidView). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun IptvPlayerScreen(
    queue: List<IptvPlaylist.Channel>,
    startIndex: Int,
    sourceName: String,
    repository: IptvRepository,
    openExternal: (Intent) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var currentIndex by remember(queue, startIndex) {
        mutableIntStateOf(startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)))
    }
    val channel = queue.getOrNull(currentIndex) ?: return
    var favorite by remember(channel.streamUrl) { mutableStateOf(repository.isFavorite(channel.streamUrl)) }
    var hudVisible by remember { mutableStateOf(true) }
    var hudEpoch by remember { mutableIntStateOf(0) }
    var buffering by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryToken by remember { mutableIntStateOf(0) }
    var forceHls by remember(channel.streamUrl) { mutableStateOf(IptvPlaylist.likelyHls(channel.streamUrl)) }
    var subtitleOptions by remember { mutableStateOf<List<SubtitleOption>>(emptyList()) }
    var activeSubtitleLang by remember { mutableStateOf(repository.preferredSubtitleLang) }
    var subtitlePickerOpen by remember { mutableStateOf(false) }
    var subtitleText by remember { mutableStateOf("") }

    val primaryFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val subtitleFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }

    val player = remember(context) {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("Mozilla/5.0 (Android TV) MatrixLauncher/IPTV")
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply { playWhenReady = true }
    }

    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun applySubtitleLanguage(langCode: String, option: SubtitleOption? = null) {
        activeSubtitleLang = langCode
        repository.preferredSubtitleLang = langCode
        val builder = player.trackSelectionParameters.buildUpon()
        if (langCode.isBlank()) {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            subtitleText = ""
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setPreferredTextLanguage(langCode)
            if (option != null) {
                builder.setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
            } else {
                builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            }
        }
        player.trackSelectionParameters = builder.build()
    }

    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                paused = !isPlaying && player.playbackState != Player.STATE_BUFFERING && errorMessage == null
            }

            override fun onTracksChanged(tracks: Tracks) {
                val found = buildList {
                    var idx = 1
                    for (group in tracks.groups) {
                        if (group.type != C.TRACK_TYPE_TEXT) continue
                        for (trackIndex in 0 until group.length) {
                            if (!group.isTrackSupported(trackIndex)) continue
                            val format = group.getTrackFormat(trackIndex)
                            val lang = format.language?.trim().orEmpty()
                            val label = subtitleLabel(lang, format.label, idx++)
                            add(
                                SubtitleOption(
                                    id = "${group.hashCode()}:$trackIndex",
                                    label = label,
                                    languageCode = lang.ifBlank { "und" },
                                    group = group,
                                    trackIndex = trackIndex,
                                    selected = group.isTrackSelected(trackIndex),
                                )
                            )
                        }
                    }
                }
                subtitleOptions = found
            }

            override fun onCues(cueGroup: CueGroup) {
                subtitleText = if (activeSubtitleLang.isBlank()) {
                    ""
                } else {
                    cueGroup.cues.mapNotNull { it.text?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                        .joinToString("\n")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!forceHls && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                    forceHls = true
                    return
                }
                buffering = false
                val causeText = error.cause?.message.orEmpty()
                errorMessage = if (causeText.contains("CLEARTEXT", ignoreCase = true) ||
                    channel.streamUrl.startsWith("http://", ignoreCase = true)
                ) {
                    "This stream uses HTTP (blocked by Android security). Try opening it in an external player like VLC or Kodi."
                } else {
                    "Stream unavailable right now. Retry, zap to another channel, or open in an external player."
                }
                hudVisible = true
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> player.pause()
                Lifecycle.Event.ON_START -> if (errorMessage == null && !paused) player.play()
                else -> Unit
            }
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(channel.streamUrl, retryToken, forceHls) {
        errorMessage = null
        buffering = true
        paused = false
        repository.lastChannelUrl = channel.streamUrl
        subtitleOptions = emptyList()
        subtitleText = ""
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (activeSubtitleLang.isBlank()) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setPreferredTextLanguage(activeSubtitleLang)
        }
        player.trackSelectionParameters = builder.build()
        val item = MediaItem.Builder()
            .setUri(channel.streamUrl)
            .apply { if (forceHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
        hudVisible = true
        hudEpoch++
    }

    LaunchedEffect(hudVisible, hudEpoch, errorMessage, paused, subtitlePickerOpen) {
        if (hudVisible && errorMessage == null && !paused && !subtitlePickerOpen) {
            delay(4_500L)
            hudVisible = false
        }
    }

    LaunchedEffect(hudVisible, errorMessage, subtitlePickerOpen) {
        when {
            subtitlePickerOpen -> runCatching { subtitleFocus.requestFocus() }
            errorMessage != null -> runCatching { retryFocus.requestFocus() }
            hudVisible -> runCatching { primaryFocus.requestFocus() }
            else -> runCatching { rootFocus.requestFocus() }
        }
    }

    fun zap(delta: Int) {
        if (queue.size <= 1) return
        subtitlePickerOpen = false
        currentIndex = (currentIndex + delta + queue.size) % queue.size
        hudVisible = true
        hudEpoch++
    }

    BackHandler {
        when {
            subtitlePickerOpen -> {
                subtitlePickerOpen = false
                hudEpoch++
            }
            hudVisible && errorMessage == null -> hudVisible = false
            else -> close()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (native.keyCode) {
                    KeyEvent.KEYCODE_CHANNEL_UP -> {
                        zap(1); true
                    }
                    KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        zap(-1); true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> if (!hudVisible) {
                        zap(1); true
                    } else {
                        hudEpoch++; false
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (!hudVisible) {
                        zap(-1); true
                    } else {
                        hudEpoch++; false
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (!hudVisible) {
                        hudVisible = true
                        hudEpoch++
                        true
                    } else {
                        hudEpoch++; false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        hudEpoch++; false
                    }
                    else -> false
                }
            }
    ) {
        PlayerSurface(
            player = player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = SURFACE_TYPE_SURFACE_VIEW,
        )

        if (subtitleText.isNotBlank() && errorMessage == null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 64.dp, vertical = if (hudVisible) 116.dp else 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    subtitleText,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
            }
        }

        if (buffering && errorMessage == null) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                Text("Tuning ${channel.name}…", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }

        AnimatedVisibility(
            visible = errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xE6141418))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(channel.name, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(
                    errorMessage.orEmpty(),
                    color = Color.White.copy(alpha = 0.80f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MatrixButton(
                        onClick = { retryToken++ },
                        modifier = Modifier.focusRequester(retryFocus),
                        role = MatrixControlRole.Action,
                    ) { Text("Retry") }
                    if (queue.size > 1) {
                        MatrixButton(onClick = { zap(1) }) { Text("Next channel") }
                    }
                    MatrixButton(
                        onClick = { openExternal(repository.externalPlayerIntent(channel)) },
                    ) { Text("External player") }
                }
            }
        }

        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top Liquid Glass channel header
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.80f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 48.dp, vertical = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (channel.logoUrl.isNotBlank()) {
                        AsyncImage(
                            model = channel.logoUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .padding(6.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "${currentIndex + 1} / ${queue.size}",
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                "LIVE",
                                color = Color(0xFFFF6B6B),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "${channel.group} · $sourceName",
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            channel.name,
                            color = Color.White,
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Bottom Liquid Glass controls
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f))
                            )
                        )
                        .padding(horizontal = 48.dp, vertical = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (queue.size > 1) {
                        MatrixButton(onClick = { zap(-1) }) { Text("Prev") }
                    }
                    MatrixButton(
                        onClick = {
                            if (player.isPlaying) {
                                player.pause()
                                paused = true
                            } else {
                                player.play()
                                paused = false
                            }
                            hudEpoch++
                        },
                        modifier = Modifier.focusRequester(primaryFocus),
                        role = MatrixControlRole.Action,
                    ) { Text(if (paused) "Play" else "Pause") }
                    if (queue.size > 1) {
                        MatrixButton(onClick = { zap(1) }) { Text("Next") }
                    }
                    MatrixButton(
                        onClick = {
                            muted = !muted
                            player.volume = if (muted) 0f else 1f
                            hudEpoch++
                        },
                    ) { Text(if (muted) "Unmute" else "Mute") }
                    MatrixButton(
                        onClick = {
                            subtitlePickerOpen = !subtitlePickerOpen
                            hudEpoch++
                        },
                        role = if (activeSubtitleLang.isNotBlank()) MatrixControlRole.Commit else MatrixControlRole.Action,
                    ) {
                        val badge = if (activeSubtitleLang.isBlank()) "CC" else "CC: ${activeSubtitleLang.uppercase()}"
                        Text(badge)
                    }
                    MatrixButton(
                        onClick = {
                            favorite = repository.toggleFavorite(channel)
                            hudEpoch++
                        },
                    ) { Text(if (favorite) "Unfavorite" else "Favorite") }
                    MatrixButton(
                        onClick = { openExternal(repository.externalPlayerIntent(channel)) },
                    ) { Text("External player") }
                    Spacer(Modifier.weight(1f))
                    MatrixButton(onClick = close) { Text("Channels") }
                }
            }
        }

        AnimatedVisibility(
            visible = subtitlePickerOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Column(
                Modifier
                    .widthIn(min = 380.dp, max = 520.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xEB141418))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Subtitles", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                ) {
                    item(key = "sub-off") {
                        MatrixButton(
                            onClick = {
                                applySubtitleLanguage("")
                                subtitlePickerOpen = false
                                hudEpoch++
                            },
                            modifier = Modifier.fillMaxWidth().focusRequester(subtitleFocus),
                            role = if (activeSubtitleLang.isBlank()) MatrixControlRole.Commit else MatrixControlRole.Option,
                            menuRow = true,
                        ) { Text("Off") }
                    }
                    if (subtitleOptions.isEmpty()) {
                        item(key = "sub-empty") {
                            Text(
                                "No subtitle tracks reported for this stream. Preferred language defaults still apply when a channel includes captions.",
                                color = Color.White.copy(alpha = 0.68f),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    } else {
                        items(subtitleOptions, key = { it.id }) { option ->
                            val isSelected = option.selected || (activeSubtitleLang.isNotBlank() && activeSubtitleLang.equals(option.languageCode, ignoreCase = true))
                            MatrixButton(
                                onClick = {
                                    applySubtitleLanguage(option.languageCode, option)
                                    subtitlePickerOpen = false
                                    hudEpoch++
                                },
                                modifier = Modifier.fillMaxWidth(),
                                role = if (isSelected) MatrixControlRole.Commit else MatrixControlRole.Option,
                                menuRow = true,
                            ) { Text(option.label) }
                        }
                    }
                    val presets = listOf("en" to "English (prefer)", "te" to "Telugu (prefer)", "hi" to "Hindi (prefer)", "ta" to "Tamil (prefer)")
                    items(presets.filter { (code, _) -> subtitleOptions.none { it.languageCode.equals(code, ignoreCase = true) } }, key = { "pref-${it.first}" }) { (code, label) ->
                        MatrixButton(
                            onClick = {
                                applySubtitleLanguage(code)
                                subtitlePickerOpen = false
                                hudEpoch++
                            },
                            modifier = Modifier.fillMaxWidth(),
                            role = if (activeSubtitleLang.equals(code, ignoreCase = true)) MatrixControlRole.Commit else MatrixControlRole.Secondary,
                            menuRow = true,
                        ) { Text(label) }
                    }
                }
                MatrixButton(
                    onClick = {
                        subtitlePickerOpen = false
                        hudEpoch++
                    },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("Close") }
            }
        }
    }
}
