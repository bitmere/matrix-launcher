@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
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
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.matrix.launcher.core.IptvPlaylist
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Android TV) MatrixLauncher/IPTV"
private const val HUD_AUTO_HIDE_MS = 5_000L

private data class SubtitleOption(
    val id: String,
    val label: String,
    val languageCode: String,
    val group: Tracks.Group,
    val trackIndex: Int,
    val selected: Boolean,
)

private data class StreamStats(
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val frameRate: Float = 0f,
    val videoCodec: String = "",
    val videoBitrateKbps: Int = 0,
    val audioCodec: String = "",
    val audioChannels: Int = 0,
    val audioLang: String = "",
    val audioBitrateKbps: Int = 0,
) {
    val resolutionText: String
        get() = if (videoWidth > 0 && videoHeight > 0) "${videoWidth}×${videoHeight}" else ""

    val qualityBadge: String
        get() = when {
            videoHeight >= 2160 -> "4K"
            videoHeight >= 1440 -> "1440p"
            videoHeight >= 1080 -> "1080p"
            videoHeight >= 720 -> "720p"
            videoHeight >= 576 -> "576p"
            videoHeight >= 480 -> "480p"
            videoHeight > 0 -> "${videoHeight}p"
            else -> ""
        }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun friendlyCodec(mime: String?): String = when (mime?.lowercase(Locale.ROOT)) {
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_H265 -> "HEVC"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.VIDEO_VP8 -> "VP8"
    MimeTypes.VIDEO_MP4V -> "MPEG-4"
    MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_AC3 -> "AC-3"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
    MimeTypes.AUDIO_OPUS -> "Opus"
    MimeTypes.AUDIO_MPEG -> "MP3"
    MimeTypes.AUDIO_FLAC -> "FLAC"
    MimeTypes.AUDIO_DTS -> "DTS"
    null, "" -> ""
    else -> mime.substringAfter('/').uppercase(Locale.ROOT)
}

private fun channelLayoutLabel(channels: Int): String = when {
    channels >= 8 -> "7.1"
    channels >= 6 -> "5.1"
    channels == 2 -> "Stereo"
    channels == 1 -> "Mono"
    channels > 0 -> "$channels ch"
    else -> ""
}

private fun streamHost(rawUrl: String): String = runCatching {
    URI.create(rawUrl).host.orEmpty()
}.getOrDefault("")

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

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun buildHttpFactory(userAgent: String, referrer: String): DefaultHttpDataSource.Factory {
    val ua = userAgent.trim().ifBlank { DEFAULT_USER_AGENT }
    val factory = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(true)
        .setUserAgent(ua)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)
    if (referrer.isNotBlank()) {
        factory.setDefaultRequestProperties(mapOf("Referer" to referrer.trim()))
    }
    return factory
}

/** Pure-Compose live IPTV player backed by Media3 ExoPlayer + PlayerSurface (zero AndroidView). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun IptvPlayerScreen(
    queue: List<IptvPlaylist.Channel>,
    startIndex: Int,
    sourceNames: Map<String, String>,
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
    val sourceLabel = sourceNames[channel.sourceId] ?: channel.sourceId
    var favorite by remember(channel.streamUrl) { mutableStateOf(repository.isFavorite(channel.streamUrl)) }
    var hudVisible by remember { mutableStateOf(true) }
    var infoPanelOpen by remember { mutableStateOf(false) }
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
    var stats by remember(channel.streamUrl) { mutableStateOf(StreamStats()) }
    var clockText by remember { mutableStateOf(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())) }

    val primaryFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val subtitleFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }

    val player = remember(context) {
        ExoPlayer.Builder(context)
            .build()
            .apply { playWhenReady = true }
    }

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(30_000L)
        }
    }

    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun showHud(keepOpen: Boolean = false) {
        hudVisible = true
        if (!keepOpen) hudEpoch++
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

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    stats = stats.copy(videoWidth = videoSize.width, videoHeight = videoSize.height)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                var videoFmt: Format? = null
                var audioFmt: Format? = null
                val foundSubs = buildList {
                    var idx = 1
                    for (group in tracks.groups) {
                        when (group.type) {
                            C.TRACK_TYPE_VIDEO -> if (videoFmt == null) {
                                for (i in 0 until group.length) {
                                    if (group.isTrackSelected(i)) {
                                        videoFmt = group.getTrackFormat(i)
                                        break
                                    }
                                }
                            }
                            C.TRACK_TYPE_AUDIO -> if (audioFmt == null) {
                                for (i in 0 until group.length) {
                                    if (group.isTrackSelected(i)) {
                                        audioFmt = group.getTrackFormat(i)
                                        break
                                    }
                                }
                            }
                            C.TRACK_TYPE_TEXT -> {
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
                    }
                }
                subtitleOptions = foundSubs
                stats = stats.copy(
                    videoWidth = videoFmt?.width?.takeIf { it > 0 } ?: stats.videoWidth,
                    videoHeight = videoFmt?.height?.takeIf { it > 0 } ?: stats.videoHeight,
                    frameRate = videoFmt?.frameRate?.takeIf { it > 0f } ?: stats.frameRate,
                    videoCodec = friendlyCodec(videoFmt?.sampleMimeType).ifBlank { stats.videoCodec },
                    videoBitrateKbps = videoFmt?.bitrate?.takeIf { it > 0 }?.div(1000) ?: stats.videoBitrateKbps,
                    audioCodec = friendlyCodec(audioFmt?.sampleMimeType).ifBlank { stats.audioCodec },
                    audioChannels = audioFmt?.channelCount?.takeIf { it > 0 } ?: stats.audioChannels,
                    audioLang = audioFmt?.language?.trim().orEmpty().ifBlank { stats.audioLang },
                    audioBitrateKbps = audioFmt?.bitrate?.takeIf { it > 0 }?.div(1000) ?: stats.audioBitrateKbps,
                )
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
                    channel.isCleartextHttp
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
        stats = StreamStats()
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
        val mediaSource = DefaultMediaSourceFactory(buildHttpFactory(channel.userAgent, channel.referrer))
            .createMediaSource(item)
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
        hudVisible = true
        hudEpoch++
    }

    LaunchedEffect(hudVisible, hudEpoch, errorMessage, paused, subtitlePickerOpen, infoPanelOpen) {
        if (hudVisible && errorMessage == null && !paused && !subtitlePickerOpen && !infoPanelOpen) {
            delay(HUD_AUTO_HIDE_MS)
            hudVisible = false
        }
    }

    LaunchedEffect(hudVisible, errorMessage, subtitlePickerOpen) {
        when {
            subtitlePickerOpen -> runCatching { subtitleFocus.requestFocus() }
            errorMessage != null -> runCatching { retryFocus.requestFocus() }
            hudVisible -> {
                withFrameNanos { }
                runCatching { primaryFocus.requestFocus() }
            }
            else -> {
                // Request immediately and again after fadeOut finishes so focus never drops on TV remotes.
                runCatching { rootFocus.requestFocus() }
                delay(180L)
                runCatching { rootFocus.requestFocus() }
            }
        }
    }

    fun zap(delta: Int) {
        if (queue.size <= 1) return
        subtitlePickerOpen = false
        infoPanelOpen = false
        currentIndex = (currentIndex + delta + queue.size) % queue.size
        showHud()
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
            paused = true
        } else {
            player.play()
            paused = false
        }
        showHud()
    }

    BackHandler {
        when {
            subtitlePickerOpen -> {
                subtitlePickerOpen = false
                hudEpoch++
            }
            infoPanelOpen -> {
                infoPanelOpen = false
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
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        zap(1); true
                    }
                    KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        zap(-1); true
                    }
                    KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_PROG_BLUE -> {
                        infoPanelOpen = !infoPanelOpen
                        if (infoPanelOpen) hudVisible = true
                        hudEpoch++
                        true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        if (hudVisible && !infoPanelOpen && !subtitlePickerOpen && errorMessage == null) {
                            hudVisible = false
                        } else {
                            showHud()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_CAPTIONS -> {
                        hudVisible = true
                        subtitlePickerOpen = !subtitlePickerOpen
                        hudEpoch++
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        togglePlayPause(); true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        player.play(); paused = false; showHud(); true
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        player.pause(); paused = true; showHud(); true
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
                        showHud(); true
                    } else {
                        hudEpoch++; false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (!hudVisible) {
                        showHud(); true
                    } else {
                        hudEpoch++; false
                    }
                    else -> false
                }
            }
    ) {
        // Use TextureView so Compose overlays (HUD, Info panel, subtitles, errors) stay reliably above video inside Dialog windows on Android TV.
        PlayerSurface(
            player = player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        )

        if (subtitleText.isNotBlank() && errorMessage == null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 64.dp, vertical = if (hudVisible) 118.dp else 44.dp)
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
                    .background(Color.Black.copy(alpha = 0.68f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                Text(
                    "Tuning ${channel.displayName}…",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        AnimatedVisibility(
            visible = errorMessage != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(100)),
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
                Text(channel.displayName, color = Color.White, style = MaterialTheme.typography.headlineSmall)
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
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top channel header with live metadata badges and clock
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.84f), Color.Black.copy(alpha = 0.36f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 48.dp, vertical = 28.dp),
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
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(6.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val chLabel = if (channel.channelNumber.isNotBlank()) {
                                "#${channel.channelNumber} · ${currentIndex + 1}/${queue.size}"
                            } else {
                                "${currentIndex + 1} / ${queue.size}"
                            }
                            PlayerMetaBadge(chLabel, Color.White.copy(alpha = 0.16f), Color.White)
                            val stateText = when {
                                errorMessage != null -> "ERROR"
                                paused -> "PAUSED"
                                buffering -> "BUFFERING"
                                muted -> "MUTED"
                                else -> "LIVE"
                            }
                            val stateColor = when (stateText) {
                                "LIVE" -> Color(0xFFFF5C5C)
                                "ERROR" -> Color(0xFFFF8A4C)
                                else -> Color(0xFFFFD166)
                            }
                            PlayerMetaBadge(stateText, stateColor.copy(alpha = 0.22f), stateColor, bold = true)
                            val clarity = stats.qualityBadge.ifBlank { channel.qualityLabel }
                            if (clarity.isNotBlank()) {
                                PlayerMetaBadge(clarity, Color(0xFF4CC9F0).copy(alpha = 0.22f), Color(0xFF9BE7FF), bold = true)
                            }
                            if (channel.geoBlocked) {
                                PlayerMetaBadge("GEO", Color(0xFFFF9F1C).copy(alpha = 0.22f), Color(0xFFFFCA7A))
                            }
                            if (channel.isCleartextHttp) {
                                PlayerMetaBadge("HTTP", Color(0xFFFF6B6B).copy(alpha = 0.20f), Color(0xFFFFB4B4))
                            }
                            Text(
                                "${channel.group} · $sourceLabel",
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            channel.displayName,
                            color = Color.White,
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val liveLine = buildList {
                            if (stats.resolutionText.isNotBlank()) add(stats.resolutionText)
                            if (stats.frameRate > 0f) add("${stats.frameRate.toInt()} fps")
                            if (stats.videoCodec.isNotBlank()) add(stats.videoCodec)
                            if (stats.audioCodec.isNotBlank()) {
                                val ch = channelLayoutLabel(stats.audioChannels)
                                add(if (ch.isNotBlank()) "${stats.audioCodec} $ch" else stats.audioCodec)
                            }
                            if (subtitleOptions.isNotEmpty()) add("${subtitleOptions.size} CC")
                        }.joinToString(" · ")
                        if (liveLine.isNotBlank()) {
                            Text(
                                liveLine,
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            clockText,
                            color = Color.White.copy(alpha = 0.90f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "INFO details · ▲▼ zap",
                            color = Color.White.copy(alpha = 0.56f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                // Detailed stream info panel (toggled via Info button or remote INFO/GUIDE key)
                AnimatedVisibility(
                    visible = infoPanelOpen,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(100)),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 128.dp, end = 48.dp),
                ) {
                    Column(
                        Modifier
                            .widthIn(min = 320.dp, max = 420.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xE0101218))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Stream info", color = Color.White, style = MaterialTheme.typography.titleSmall)
                        InfoLine("Channel", channel.displayName + if (channel.channelNumber.isNotBlank()) " (#${channel.channelNumber})" else "")
                        InfoLine("Source", "$sourceLabel · ${channel.group}")
                        val videoDetail = buildList {
                            if (stats.resolutionText.isNotBlank()) add(stats.resolutionText)
                            else if (channel.qualityLabel.isNotBlank()) add(channel.qualityLabel)
                            if (stats.frameRate > 0f) add("${stats.frameRate.toInt()} fps")
                            if (stats.videoCodec.isNotBlank()) add(stats.videoCodec)
                            if (stats.videoBitrateKbps > 0) add("${stats.videoBitrateKbps} kbps")
                        }.joinToString(" · ").ifBlank { "Detecting…" }
                        InfoLine("Video", videoDetail)
                        val audioDetail = buildList {
                            if (stats.audioCodec.isNotBlank()) add(stats.audioCodec)
                            val ch = channelLayoutLabel(stats.audioChannels)
                            if (ch.isNotBlank()) add(ch)
                            if (stats.audioLang.isNotBlank()) add(stats.audioLang.uppercase(Locale.ROOT))
                            if (stats.audioBitrateKbps > 0) add("${stats.audioBitrateKbps} kbps")
                        }.joinToString(" · ").ifBlank { "Detecting…" }
                        InfoLine("Audio", audioDetail)
                        val subDetail = when {
                            subtitleOptions.isEmpty() -> if (activeSubtitleLang.isNotBlank()) "Pref: ${activeSubtitleLang.uppercase(Locale.ROOT)} (none reported)" else "None reported"
                            activeSubtitleLang.isBlank() -> "${subtitleOptions.size} available (Off)"
                            else -> "${subtitleOptions.size} available (${activeSubtitleLang.uppercase(Locale.ROOT)})"
                        }
                        InfoLine("Subtitles", subDetail)
                        val proto = if (channel.isCleartextHttp) "HTTP" else "HTTPS"
                        val kind = if (forceHls || IptvPlaylist.likelyHls(channel.streamUrl)) "HLS" else "Direct"
                        val host = streamHost(channel.streamUrl)
                        InfoLine("Stream", listOf(proto, kind, host).filter { it.isNotBlank() }.joinToString(" · "))
                        if (channel.geoBlocked || channel.notAlwaysLive) {
                            val flags = buildList {
                                if (channel.geoBlocked) add("Geo-blocked")
                                if (channel.notAlwaysLive) add("Not 24/7")
                            }.joinToString(" · ")
                            InfoLine("Notes", flags)
                        }
                        Text(
                            "OK controls · ▲▼ zap · CC captions · Back hide",
                            color = Color.White.copy(alpha = 0.54f),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                // Bottom controls bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .padding(horizontal = 48.dp, vertical = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (queue.size > 1) {
                        MatrixButton(onClick = { zap(-1) }) { Text("Prev") }
                    }
                    MatrixButton(
                        onClick = { togglePlayPause() },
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
                            infoPanelOpen = !infoPanelOpen
                            hudEpoch++
                        },
                        role = if (infoPanelOpen) MatrixControlRole.Commit else MatrixControlRole.Action,
                    ) { Text("Info") }
                    MatrixButton(
                        onClick = {
                            subtitlePickerOpen = !subtitlePickerOpen
                            hudEpoch++
                        },
                        role = if (activeSubtitleLang.isNotBlank()) MatrixControlRole.Commit else MatrixControlRole.Action,
                    ) {
                        val badge = if (activeSubtitleLang.isBlank()) "CC" else "CC: ${activeSubtitleLang.uppercase(Locale.ROOT)}"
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
                    ) { Text("External") }
                    Spacer(Modifier.weight(1f))
                    MatrixButton(onClick = close) { Text("Channels") }
                }
            }
        }

        AnimatedVisibility(
            visible = subtitlePickerOpen,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(100)),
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

@Composable
private fun PlayerMetaBadge(
    label: String,
    background: Color,
    foreground: Color,
    bold: Boolean = false,
) {
    Text(
        text = label,
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            label,
            color = Color.White.copy(alpha = 0.56f),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(68.dp),
        )
        Text(
            value,
            color = Color.White.copy(alpha = 0.92f),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
