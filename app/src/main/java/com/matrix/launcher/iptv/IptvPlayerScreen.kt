@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.matrix.launcher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.matrix.launcher.core.IptvEpg
import com.matrix.launcher.core.IptvPlaylist
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Android TV) MatrixLauncher/IPTV"
private const val HUD_AUTO_HIDE_MS = 5_000L
private const val IPTV_MIN_BUFFER_MS = 15_000
private const val IPTV_MAX_BUFFER_MS = 50_000
private const val IPTV_BUFFER_FOR_PLAYBACK_MS = 2_500
private const val IPTV_BUFFER_FOR_REBUFFER_MS = 5_000

private data class TrackOption(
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

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun streamHost(rawUrl: String): String = runCatching {
    URI.create(rawUrl).host.orEmpty()
}.getOrDefault("")

private fun displayLanguage(code: String?): String {
    val clean = code?.trim().orEmpty()
    if (clean.isEmpty() || clean == "und") return ""
    return runCatching {
        Locale.forLanguageTag(clean).getDisplayLanguage(Locale.getDefault())
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
    }.getOrDefault(clean)
}

private fun trackLabel(language: String?, formatLabel: String?, extra: String, fallback: String): String {
    val display = displayLanguage(language)
    val base = when {
        !formatLabel.isNullOrBlank() && display.isNotBlank() && !formatLabel.contains(display, ignoreCase = true) ->
            "$display · $formatLabel"
        !formatLabel.isNullOrBlank() -> formatLabel
        display.isNotBlank() -> display
        else -> fallback
    }
    return if (extra.isNotBlank()) "$base · $extra" else base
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
    onOverlayChanged: (Boolean) -> Unit = {},
    close: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var currentIndex by remember(queue, startIndex) {
        mutableIntStateOf(startIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0)))
    }
    var previousIndex by remember(queue) { mutableIntStateOf(-1) }
    var numericBuffer by remember { mutableStateOf("") }
    var drawerFilter by remember { mutableStateOf("all") }
    var drawerQuery by remember { mutableStateOf("") }
    var favoriteUrls by remember { mutableStateOf(repository.favorites()) }
    var recentUrls by remember { mutableStateOf(repository.recentUrls()) }
    val channel = queue.getOrNull(currentIndex) ?: return
    val sourceLabel = sourceNames[channel.sourceId] ?: channel.sourceId
    val epgSnapshot = remember(queue) { repository.currentEpg() }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var clockText by remember { mutableStateOf(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())) }
    val nowNext = remember(epgSnapshot, channel.id, nowMs / 60_000L) {
        IptvEpg.lookup(epgSnapshot, channel, nowMs)
    }

    var favorite by remember(channel.streamUrl) { mutableStateOf(repository.isFavorite(channel.streamUrl)) }
    var hudVisible by remember { mutableStateOf(true) }
    var infoPanelOpen by remember { mutableStateOf(false) }
    var drawerOpen by remember { mutableStateOf(false) }
    var tracksPickerOpen by remember { mutableStateOf(false) }
    var hudEpoch by remember { mutableIntStateOf(0) }
    var buffering by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var httpBlocked by remember { mutableStateOf(false) }
    var allowHttp by remember { mutableStateOf(repository.allowHttpStreams) }
    var retryToken by remember { mutableIntStateOf(0) }
    var forceHls by remember(channel.streamUrl) { mutableStateOf(IptvPlaylist.likelyHls(channel.streamUrl)) }
    var audioOptions by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleOptions by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var activeAudioLang by remember { mutableStateOf(repository.preferredAudioLang) }
    var activeSubtitleLang by remember { mutableStateOf(repository.preferredSubtitleLang) }
    var subtitleText by remember { mutableStateOf("") }
    var stats by remember(channel.streamUrl) { mutableStateOf(StreamStats()) }

    val primaryFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val tracksFocus = remember { FocusRequester() }
    val drawerFocus = remember { FocusRequester() }
    val drawerSearchFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val drawerListState = rememberLazyListState()
    val drawerScope = rememberCoroutineScope()

    val player = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                IPTV_MIN_BUFFER_MS,
                IPTV_MAX_BUFFER_MS,
                IPTV_BUFFER_FOR_PLAYBACK_MS,
                IPTV_BUFFER_FOR_REBUFFER_MS,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply { playWhenReady = true }
    }

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        while (true) {
            val now = System.currentTimeMillis()
            nowMs = now
            clockText = fmt.format(Date(now))
            delay(30_000L)
        }
    }

    val view = LocalView.current
    val keepScreenActive = !paused && errorMessage == null
    DisposableEffect(view, context, keepScreenActive) {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        val activityWindow = context.findActivity()?.window
        val prevViewKeep = view.keepScreenOn
        if (keepScreenActive) {
            view.keepScreenOn = true
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            view.keepScreenOn = false
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            view.keepScreenOn = prevViewKeep
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activityWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun showHud(keepOpen: Boolean = false) {
        hudVisible = true
        if (!keepOpen) hudEpoch++
    }

    fun applyAudioLanguage(langCode: String, option: TrackOption? = null) {
        activeAudioLang = langCode
        repository.preferredAudioLang = langCode
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if (langCode.isBlank()) {
            builder.setPreferredAudioLanguage(null)
        } else {
            builder.setPreferredAudioLanguage(langCode)
            if (option != null) {
                builder.setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex))
            }
        }
        player.trackSelectionParameters = builder.build()
    }

    fun applySubtitleLanguage(langCode: String, option: TrackOption? = null) {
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
                if (playbackState == Player.STATE_READY) errorMessage = null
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
                val foundAudio = ArrayList<TrackOption>()
                val foundSubs = ArrayList<TrackOption>()
                var audioIdx = 1
                var subIdx = 1
                for (group in tracks.groups) {
                    when (group.type) {
                        C.TRACK_TYPE_VIDEO -> if (videoFmt == null) {
                            for (i in 0 until group.length) {
                                if (group.isTrackSelected(i)) { videoFmt = group.getTrackFormat(i); break }
                            }
                        }
                        C.TRACK_TYPE_AUDIO -> {
                            for (i in 0 until group.length) {
                                if (!group.isTrackSupported(i)) continue
                                val fmt = group.getTrackFormat(i)
                                if (group.isTrackSelected(i) && audioFmt == null) audioFmt = fmt
                                val lang = fmt.language?.trim().orEmpty()
                                val extra = listOf(friendlyCodec(fmt.sampleMimeType), channelLayoutLabel(fmt.channelCount))
                                    .filter { it.isNotBlank() }.joinToString(" ")
                                foundAudio.add(
                                    TrackOption(
                                        id = "a:${group.hashCode()}:$i",
                                        label = trackLabel(lang, fmt.label, extra, "Audio ${audioIdx++}"),
                                        languageCode = lang.ifBlank { "und" },
                                        group = group,
                                        trackIndex = i,
                                        selected = group.isTrackSelected(i),
                                    )
                                )
                            }
                        }
                        C.TRACK_TYPE_TEXT -> {
                            for (i in 0 until group.length) {
                                if (!group.isTrackSupported(i)) continue
                                val fmt = group.getTrackFormat(i)
                                val lang = fmt.language?.trim().orEmpty()
                                foundSubs.add(
                                    TrackOption(
                                        id = "t:${group.hashCode()}:$i",
                                        label = trackLabel(lang, fmt.label, "", "Subtitle ${subIdx++}"),
                                        languageCode = lang.ifBlank { "und" },
                                        group = group,
                                        trackIndex = i,
                                        selected = group.isTrackSelected(i),
                                    )
                                )
                            }
                        }
                    }
                }
                audioOptions = foundAudio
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
                errorMessage = when {
                    causeText.contains("CLEARTEXT", ignoreCase = true) ->
                        "Android blocked this HTTP stream. Try opening it in an external player like VLC or Kodi."
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                        "Stream playlist is malformed or offline. Retry, switch to another channel, or open in an external player."
                    else ->
                        "Stream unavailable right now. Retry, switch to another channel, or open in an external player."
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

    LaunchedEffect(channel.streamUrl, retryToken, forceHls, allowHttp) {
        errorMessage = null
        httpBlocked = false
        paused = false
        repository.lastChannelUrl = channel.streamUrl
        repository.recordRecent(channel.streamUrl)
        recentUrls = repository.recentUrls()
        audioOptions = emptyList()
        subtitleOptions = emptyList()
        subtitleText = ""
        stats = StreamStats()
        if (channel.isCleartextHttp && !allowHttp) {
            player.stop()
            player.clearMediaItems()
            buffering = false
            httpBlocked = true
            errorMessage = "This stream uses unencrypted HTTP (disabled by default). Enable Allow HTTP to play it in Matrix, or open it in an external player."
            hudVisible = true
            return@LaunchedEffect
        }
        buffering = true
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        builder.setPreferredAudioLanguage(activeAudioLang.takeIf { it.isNotBlank() })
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

    LaunchedEffect(hudVisible, hudEpoch, errorMessage, paused, tracksPickerOpen, infoPanelOpen, drawerOpen) {
        if (hudVisible && errorMessage == null && !paused && !tracksPickerOpen && !infoPanelOpen && !drawerOpen) {
            delay(HUD_AUTO_HIDE_MS)
            hudVisible = false
        }
    }

    LaunchedEffect(drawerOpen, tracksPickerOpen, infoPanelOpen, numericBuffer) {
        onOverlayChanged(drawerOpen || tracksPickerOpen || infoPanelOpen || numericBuffer.isNotEmpty())
    }

    LaunchedEffect(hudVisible, errorMessage, tracksPickerOpen, drawerOpen) {
        when {
            drawerOpen -> Unit
            tracksPickerOpen -> {
                withFrameNanos { }
                runCatching { tracksFocus.requestFocus() }
            }
            errorMessage != null -> runCatching { retryFocus.requestFocus() }
            hudVisible -> {
                withFrameNanos { }
                runCatching { primaryFocus.requestFocus() }
            }
            else -> {
                runCatching { rootFocus.requestFocus() }
                delay(180L)
                runCatching { rootFocus.requestFocus() }
            }
        }
    }

    fun switchToChannel(targetIdx: Int) {
        val clamped = targetIdx.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        if (clamped == currentIndex) return
        previousIndex = currentIndex
        tracksPickerOpen = false
        infoPanelOpen = false
        currentIndex = clamped
        showHud()
    }

    fun tuneNumeric(digits: String) {
        val number = digits.toIntOrNull() ?: return
        val byChno = queue.indexOfFirst { it.channelNumber.trim() == digits }
        val target = when {
            byChno >= 0 -> byChno
            number in 1..queue.size -> number - 1
            else -> -1
        }
        if (target >= 0) switchToChannel(target)
    }

    LaunchedEffect(numericBuffer) {
        if (numericBuffer.isNotEmpty()) {
            delay(1_400L)
            val typed = numericBuffer
            numericBuffer = ""
            tuneNumeric(typed)
        }
    }

    fun zap(delta: Int) {
        if (queue.size <= 1) return
        switchToChannel((currentIndex + delta + queue.size) % queue.size)
    }

    fun recallLastChannel() {
        if (previousIndex in queue.indices && previousIndex != currentIndex) {
            switchToChannel(previousIndex)
        }
    }

    val drawerEntries = remember(queue, drawerFilter, drawerQuery, favoriteUrls, recentUrls) {
        val indexed = queue.mapIndexed { idx, ch -> idx to ch }
        val byTab = when (drawerFilter) {
            "hd" -> indexed.filter { it.second.isHd }
            "fav" -> indexed.filter { it.second.streamUrl in favoriteUrls }
            "recent" -> {
                val order = recentUrls.withIndex().associate { it.value to it.index }
                indexed.filter { it.second.streamUrl in order }.sortedBy { order[it.second.streamUrl] ?: Int.MAX_VALUE }
            }
            else -> indexed
        }
        val needle = drawerQuery.trim()
        if (needle.isEmpty()) byTab else byTab.filter { (_, ch) ->
            ch.displayName.contains(needle, ignoreCase = true) ||
                ch.group.contains(needle, ignoreCase = true) ||
                ch.channelNumber.contains(needle, ignoreCase = true)
        }
    }

    LaunchedEffect(drawerOpen) {
        if (drawerOpen) {
            val pos = drawerEntries.indexOfFirst { it.first == currentIndex }
            if (pos >= 0) {
                drawerListState.scrollToItem((pos - 2).coerceAtLeast(0))
            } else {
                drawerListState.scrollToItem(0)
            }
            withFrameNanos { }
            val focused = if (pos >= 0) runCatching { drawerFocus.requestFocus() }.getOrDefault(false) else false
            if (!focused) runCatching { drawerSearchFocus.requestFocus() }
        }
    }

    fun togglePlayPause() {
        if (player.isPlaying) { player.pause(); paused = true } else { player.play(); paused = false }
        showHud()
    }

    fun handleBack() {
        when {
            numericBuffer.isNotEmpty() -> numericBuffer = ""
            tracksPickerOpen -> { tracksPickerOpen = false; hudEpoch++ }
            infoPanelOpen -> { infoPanelOpen = false; hudEpoch++ }
            drawerOpen -> { drawerOpen = false; hudEpoch++ }
            else -> close()
        }
    }

    BackHandler { handleBack() }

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
                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { handleBack(); true }
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> { zap(1); true }
                    KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { zap(-1); true }
                    KeyEvent.KEYCODE_LAST_CHANNEL -> { recallLastChannel(); true }
                    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                        if (!tracksPickerOpen && !drawerOpen) {
                            val digit = (native.keyCode - KeyEvent.KEYCODE_0).toString()
                            if (numericBuffer.length < 4) numericBuffer += digit
                            true
                        } else false
                    }
                    KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_BLUE -> {
                        drawerOpen = false
                        tracksPickerOpen = false
                        infoPanelOpen = !infoPanelOpen
                        if (infoPanelOpen) hudVisible = true
                        hudEpoch++
                        true
                    }
                    KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_TV_CONTENTS_MENU -> {
                        tracksPickerOpen = false
                        infoPanelOpen = false
                        drawerOpen = !drawerOpen
                        if (drawerOpen) hudVisible = false
                        true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        if (hudVisible && !infoPanelOpen && !tracksPickerOpen && !drawerOpen && errorMessage == null) {
                            hudVisible = false
                        } else {
                            drawerOpen = false
                            showHud()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {
                        drawerOpen = false
                        hudVisible = true
                        tracksPickerOpen = !tracksPickerOpen
                        hudEpoch++
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlayPause(); true }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); paused = false; showHud(); true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); paused = true; showHud(); true }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (!hudVisible && !drawerOpen) { showHud(); true } else { hudEpoch++; false }
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (!hudVisible && !drawerOpen && !tracksPickerOpen && !infoPanelOpen) {
                        drawerOpen = true; true
                    } else { hudEpoch++; false }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (!hudVisible && !drawerOpen) { showHud(); true } else { hudEpoch++; false }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> when {
                        numericBuffer.isNotEmpty() -> {
                            val typed = numericBuffer
                            numericBuffer = ""
                            tuneNumeric(typed)
                            true
                        }
                        !hudVisible && !drawerOpen -> { showHud(); true }
                        else -> { hudEpoch++; false }
                    }
                    else -> false
                }
            }
    ) {
        // TextureView keeps HUD, drawer, Audio/CC picker, subtitles, and Info panel cleanly above video on Android TV.
        PlayerSurface(
            player = player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
        )

        if (subtitleText.isNotBlank() && errorMessage == null && !drawerOpen) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 64.dp, vertical = if (hudVisible) 114.dp else 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(subtitleText, color = Color.White, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            }
        }

        // DTH numeric channel-entry pill (e.g. pressing 1-0-1 tunes directly)
        AnimatedVisibility(
            visible = numericBuffer.isNotEmpty(),
            enter = fadeIn(tween(80)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 36.dp, end = 48.dp),
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(MatrixColors.OverlayNumericPill)
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Text("CH $numericBuffer", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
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
                Text("Tuning ${channel.displayName}…", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }

        AnimatedVisibility(
            visible = errorMessage != null && !drawerOpen,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(100)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Column(
                Modifier
                    .widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MatrixColors.OverlayErrorCard)
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(channel.displayName, color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(errorMessage.orEmpty(), color = Color.White.copy(alpha = 0.80f), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (httpBlocked) {
                        MatrixButton(
                            onClick = {
                                repository.allowHttpStreams = true
                                allowHttp = true
                                httpBlocked = false
                            },
                            modifier = Modifier
                                .focusRequester(retryFocus)
                                .onPreviewKeyEvent { event ->
                                    val native = event.nativeKeyEvent
                                    if (native.action == KeyEvent.ACTION_DOWN && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                        infoPanelOpen = false; tracksPickerOpen = false; hudVisible = false; drawerOpen = true; true
                                    } else false
                                },
                            role = MatrixControlRole.Commit,
                        ) { Text("Allow HTTP & play") }
                    } else {
                        MatrixButton(
                            onClick = { retryToken++ },
                            modifier = Modifier
                                .focusRequester(retryFocus)
                                .onPreviewKeyEvent { event ->
                                    val native = event.nativeKeyEvent
                                    if (native.action == KeyEvent.ACTION_DOWN && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                        infoPanelOpen = false; tracksPickerOpen = false; hudVisible = false; drawerOpen = true; true
                                    } else false
                                },
                            role = MatrixControlRole.Action,
                        ) { Text("Retry") }
                    }
                    if (queue.size > 1) MatrixButton(onClick = { zap(1) }) { Text("Next channel") }
                    MatrixButton(onClick = { openExternal(repository.externalPlayerIntent(channel)) }) { Text("External player") }
                }
            }
        }

        // Top HUD + Stream info + compact 8-pill bottom bar
        AnimatedVisibility(
            visible = hudVisible && !drawerOpen && !tracksPickerOpen,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.90f), Color.Black.copy(alpha = 0.54f), Color.Transparent)))
                        .padding(horizontal = 44.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (channel.logoUrl.isNotBlank()) {
                        val logoReq = remember(context, channel.logoUrl) {
                            ImageRequest.Builder(context)
                                .data(channel.logoUrl)
                                .size(120, 120)
                                .allowRgb565(true)
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = logoReq,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .padding(6.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            val chLabel = if (channel.channelNumber.isNotBlank()) "#${channel.channelNumber} · ${currentIndex + 1}/${queue.size}" else "${currentIndex + 1} / ${queue.size}"
                            PlayerMetaBadge(chLabel, Color.White.copy(alpha = 0.16f), Color.White)
                            val stateText = when {
                                errorMessage != null -> "ERROR"
                                paused -> "PAUSED"
                                buffering -> "BUFFERING"
                                muted -> "MUTED"
                                else -> "LIVE"
                            }
                            val stateColor = when (stateText) {
                                "LIVE" -> MatrixColors.LiveDot
                                "ERROR" -> MatrixColors.ErrorAccent
                                else -> MatrixColors.WarningAmber
                            }
                            PlayerMetaBadge(stateText, stateColor.copy(alpha = 0.22f), stateColor, bold = true)
                            val clarity = stats.qualityBadge.ifBlank { channel.qualityLabel }
                            if (clarity.isNotBlank()) PlayerMetaBadge(clarity, MatrixColors.HdBgDark, MatrixColors.HdTextDark, bold = true)
                            if (channel.geoBlocked) PlayerMetaBadge("GEO", MatrixColors.GeoBgDark, MatrixColors.GeoTextDark)
                            if (channel.isCleartextHttp) PlayerMetaBadge("HTTP", MatrixColors.HttpBgDark, MatrixColors.HttpTextDark)
                            Text("${channel.group} · $sourceLabel", color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(channel.displayName, color = Color.White, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val epgLine = buildString {
                            nowNext?.now?.let { p ->
                                append("Now: ${p.title}")
                                val range = p.timeRange(TimeZone.getDefault())
                                if (range.isNotBlank()) append(" ($range)")
                            }
                            nowNext?.next?.let { n ->
                                if (isNotEmpty()) append("  ·  ")
                                append("Next: ${n.title}")
                            }
                        }
                        val techLine = buildList {
                            if (stats.resolutionText.isNotBlank()) add(stats.resolutionText)
                            if (stats.frameRate > 0f) add("${stats.frameRate.toInt()} fps")
                            if (stats.videoCodec.isNotBlank()) add(stats.videoCodec)
                            if (stats.audioCodec.isNotBlank()) {
                                val ch = channelLayoutLabel(stats.audioChannels)
                                add(if (ch.isNotBlank()) "${stats.audioCodec} $ch" else stats.audioCodec)
                            }
                            if (audioOptions.size > 1) add("${audioOptions.size} audio")
                            if (subtitleOptions.isNotEmpty()) add("${subtitleOptions.size} CC")
                        }.joinToString(" · ")
                        val metaSub = epgLine.ifBlank { techLine }
                        if (metaSub.isNotBlank()) {
                            Text(metaSub, color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(clockText, color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.titleMedium)
                        Text("Left: Guide · Down/OK: Controls · CH+/-", color = Color.White.copy(alpha = 0.62f), style = MaterialTheme.typography.labelSmall)
                    }
                }

                // Detailed stream info + EPG + External player action
                AnimatedVisibility(
                    visible = infoPanelOpen,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(100)),
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 124.dp, end = 44.dp),
                ) {
                    Column(
                        Modifier
                            .widthIn(min = 330.dp, max = 440.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MatrixColors.OverlayInfoPanel)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text("Stream info", color = Color.White, style = MaterialTheme.typography.titleSmall)
                        InfoLine("Channel", channel.displayName + if (channel.channelNumber.isNotBlank()) " (#${channel.channelNumber})" else "")
                        InfoLine("Source", "$sourceLabel · ${channel.group}")
                        nowNext?.now?.let { p ->
                            val r = p.timeRange(TimeZone.getDefault())
                            InfoLine("Now", if (r.isNotBlank()) "${p.title} ($r)" else p.title)
                        }
                        nowNext?.next?.let { n ->
                            val r = n.timeRange(TimeZone.getDefault())
                            InfoLine("Next", if (r.isNotBlank()) "${n.title} ($r)" else n.title)
                        }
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
                            if (audioOptions.size > 1) add("${audioOptions.size} tracks")
                        }.joinToString(" · ").ifBlank { "Detecting…" }
                        InfoLine("Audio", audioDetail)
                        val subDetail = when {
                            subtitleOptions.isEmpty() -> if (activeSubtitleLang.isNotBlank()) "Pref: ${activeSubtitleLang.uppercase(Locale.ROOT)} (none reported)" else "None reported"
                            activeSubtitleLang.isBlank() -> "${subtitleOptions.size} available (Off)"
                            else -> "${subtitleOptions.size} available (${activeSubtitleLang.uppercase(Locale.ROOT)})"
                        }
                        InfoLine("Subtitles", subDetail)
                        val proto = if (channel.isCleartextHttp) "HTTP (unencrypted)" else "HTTPS"
                        val kind = if (forceHls || IptvPlaylist.likelyHls(channel.streamUrl)) "HLS" else "Direct"
                        InfoLine("Stream", listOf(proto, kind, streamHost(channel.streamUrl)).filter { it.isNotBlank() }.joinToString(" · "))
                        MatrixButton(
                            onClick = { openExternal(repository.externalPlayerIntent(channel)) },
                            compact = true,
                            role = MatrixControlRole.Secondary,
                            modifier = Modifier.padding(top = 6.dp),
                        ) { Text("Open in external player") }
                    }
                }

                // Crisp single-line DTH bottom control bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.94f))))
                        .padding(horizontal = 40.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MatrixButton(
                        onClick = { togglePlayPause() },
                        compact = true,
                        modifier = Modifier
                            .focusRequester(primaryFocus)
                            .onPreviewKeyEvent { event ->
                                val native = event.nativeKeyEvent
                                if (native.action == KeyEvent.ACTION_DOWN && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                    infoPanelOpen = false
                                    tracksPickerOpen = false
                                    hudVisible = false
                                    drawerOpen = true
                                    true
                                } else false
                            },
                        role = MatrixControlRole.Action,
                    ) { Text(if (paused) "Play" else "Pause", maxLines = 1) }
                    MatrixButton(
                        onClick = {
                            infoPanelOpen = false
                            tracksPickerOpen = false
                            hudVisible = false
                            drawerOpen = true
                        },
                        compact = true,
                        role = MatrixControlRole.Action,
                    ) { Text("Guide", maxLines = 1) }
                    if (queue.size > 1) MatrixButton(onClick = { zap(-1) }, compact = true) { Text("Prev", maxLines = 1) }
                    if (queue.size > 1) MatrixButton(onClick = { zap(1) }, compact = true) { Text("Next", maxLines = 1) }
                    if (previousIndex in queue.indices && previousIndex != currentIndex) {
                        MatrixButton(onClick = { recallLastChannel() }, compact = true) { Text("Last", maxLines = 1) }
                    }
                    MatrixButton(
                        onClick = {
                            muted = !muted
                            player.volume = if (muted) 0f else 1f
                            hudEpoch++
                        },
                        compact = true,
                    ) { Text(if (muted) "Unmute" else "Mute", maxLines = 1) }
                    val langActive = activeAudioLang.isNotBlank() || activeSubtitleLang.isNotBlank()
                    val langBadge = buildString {
                        append("Audio")
                        if (activeAudioLang.isNotBlank() || activeSubtitleLang.isNotBlank()) {
                            append(" · ")
                            append(listOfNotNull(
                                activeAudioLang.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT),
                                activeSubtitleLang.takeIf { it.isNotBlank() }?.let { "CC:${it.uppercase(Locale.ROOT)}" },
                            ).joinToString("/"))
                        }
                    }
                    MatrixButton(
                        onClick = { tracksPickerOpen = !tracksPickerOpen; hudEpoch++ },
                        compact = true,
                        role = if (langActive) MatrixControlRole.Commit else MatrixControlRole.Action,
                    ) { Text(langBadge, maxLines = 1) }
                    MatrixButton(
                        onClick = { infoPanelOpen = !infoPanelOpen; hudEpoch++ },
                        compact = true,
                        role = if (infoPanelOpen) MatrixControlRole.Commit else MatrixControlRole.Action,
                    ) { Text("Info", maxLines = 1) }
                    MatrixButton(
                        onClick = {
                            favorite = repository.toggleFavorite(channel)
                            favoriteUrls = repository.favorites()
                            hudEpoch++
                        },
                        compact = true,
                    ) { Text(if (favorite) "★ Fav" else "☆ Fav", maxLines = 1) }
                }
            }
        }

        // Translucent in-player quick channel drawer (keeps live video playing!)
        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInHorizontally(tween(180)) { -it } + fadeIn(tween(140)),
            exit = slideOutHorizontally(tween(150)) { -it } + fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(360.dp)
                    .background(MatrixColors.OverlayGuideDrawer)
                    .border(1.dp, Color.White.copy(alpha = 0.12f))
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Channel Guide", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("$sourceLabel · ${drawerEntries.size} shown", color = Color.White.copy(alpha = 0.62f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MatrixButton(onClick = close, compact = true, role = MatrixControlRole.Secondary) { Text("Exit") }
                }
                MatrixTextEntry(
                    label = "Search channels",
                    value = drawerQuery,
                    changed = { drawerQuery = it },
                    focus = drawerSearchFocus,
                    compact = true,
                    showLabel = false,
                    placeholder = "Search channels…",
                    modifier = Modifier.fillMaxWidth(),
                    next = { drawerScope.launch { drawerListState.scrollToItem(0) } },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((key, label) in listOf("all" to "All", "hd" to "HD", "fav" to "Fav", "recent" to "Recent")) {
                        MatrixButton(
                            onClick = { drawerFilter = key },
                            compact = true,
                            role = if (drawerFilter == key) MatrixControlRole.Commit else MatrixControlRole.Option,
                        ) { Text(label) }
                    }
                }
                LazyColumn(
                    state = drawerListState,
                    modifier = Modifier.fillMaxSize().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    itemsIndexed(drawerEntries, key = { _, pair -> pair.second.id }, contentType = { _, _ -> "guide-ch" }) { _, (idx, ch) ->
                        val isCurrent = idx == currentIndex
                        val prog = remember(epgSnapshot, ch.id, nowMs / 60_000L) {
                            if (epgSnapshot.isEmpty()) null else IptvEpg.lookup(epgSnapshot, ch, nowMs)?.now
                        }
                        var focused by remember { mutableStateOf(false) }
                        MatrixButton(
                            onClick = {
                                if (!isCurrent) switchToChannel(idx)
                                drawerOpen = false
                                showHud()
                            },
                            menuRow = true,
                            role = if (isCurrent) MatrixControlRole.Commit else MatrixControlRole.Option,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isCurrent) Modifier.focusRequester(drawerFocus) else Modifier)
                                .onFocusChanged { focused = it.isFocused },
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    if (ch.channelNumber.isNotBlank()) "#${ch.channelNumber}" else "${idx + 1}",
                                    color = LocalContentColor.current.copy(alpha = if (focused) 0.72f else 0.56f),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.widthIn(min = 32.dp),
                                    maxLines = 1,
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(ch.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val sub = prog?.title?.takeIf { it.isNotBlank() } ?: listOfNotNull(ch.qualityLabel.takeIf { it.isNotBlank() }, ch.group).joinToString(" · ")
                                    Text(sub, style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(alpha = 0.70f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (isCurrent) {
                                    Text("LIVE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (focused) MatrixColors.LiveTextLight else MatrixColors.LiveTextDark)
                                } else if (ch.qualityLabel.isNotBlank()) {
                                    Text(ch.qualityLabel, style = MaterialTheme.typography.labelSmall, color = if (focused) MatrixColors.HdProgressLight else MatrixColors.HdTextDark)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Unified 2-column Audio & Subtitles (CC) language picker
        AnimatedVisibility(
            visible = tracksPickerOpen && !drawerOpen,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(100)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Column(
                Modifier
                    .widthIn(min = 640.dp, max = 820.dp)
                    .heightIn(max = 500.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MatrixColors.OverlayTracksPicker)
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Audio & Subtitles", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                    MatrixButton(onClick = { tracksPickerOpen = false; hudEpoch++ }, compact = true) { Text("Close") }
                }
                Row(Modifier.fillMaxWidth().weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    // Left column: Audio language (only tracks actually present in the stream)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Audio language", color = Color.White.copy(alpha = 0.80f), style = MaterialTheme.typography.titleSmall)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            item(key = "aud-auto") {
                                MatrixButton(
                                    onClick = { applyAudioLanguage(""); tracksPickerOpen = false; hudEpoch++ },
                                    modifier = Modifier.fillMaxWidth().focusRequester(tracksFocus),
                                    role = if (activeAudioLang.isBlank()) MatrixControlRole.Commit else MatrixControlRole.Option,
                                    menuRow = true,
                                    compact = true,
                                ) { Text("Auto (stream default)") }
                            }
                            items(audioOptions, key = { it.id }, contentType = { "audio-track" }) { opt ->
                                val sel = opt.selected || (activeAudioLang.isNotBlank() && activeAudioLang.equals(opt.languageCode, ignoreCase = true))
                                MatrixButton(
                                    onClick = { applyAudioLanguage(opt.languageCode, opt); tracksPickerOpen = false; hudEpoch++ },
                                    modifier = Modifier.fillMaxWidth(),
                                    role = if (sel) MatrixControlRole.Commit else MatrixControlRole.Option,
                                    menuRow = true,
                                    compact = true,
                                ) { Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            if (audioOptions.size <= 1) {
                                item(key = "aud-single") {
                                    Text(
                                        if (audioOptions.isEmpty()) "No audio tracks reported yet."
                                        else "Only 1 audio track in this stream.",
                                        color = Color.White.copy(alpha = 0.56f),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    // Right column: Subtitles (CC) (only tracks actually present in the stream)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Subtitles (CC)", color = Color.White.copy(alpha = 0.80f), style = MaterialTheme.typography.titleSmall)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            item(key = "sub-off") {
                                MatrixButton(
                                    onClick = { applySubtitleLanguage(""); tracksPickerOpen = false; hudEpoch++ },
                                    modifier = Modifier.fillMaxWidth(),
                                    role = if (activeSubtitleLang.isBlank()) MatrixControlRole.Commit else MatrixControlRole.Option,
                                    menuRow = true,
                                    compact = true,
                                ) { Text("Off") }
                            }
                            items(subtitleOptions, key = { it.id }, contentType = { "sub-track" }) { opt ->
                                val sel = opt.selected || (activeSubtitleLang.isNotBlank() && activeSubtitleLang.equals(opt.languageCode, ignoreCase = true))
                                MatrixButton(
                                    onClick = { applySubtitleLanguage(opt.languageCode, opt); tracksPickerOpen = false; hudEpoch++ },
                                    modifier = Modifier.fillMaxWidth(),
                                    role = if (sel) MatrixControlRole.Commit else MatrixControlRole.Option,
                                    menuRow = true,
                                    compact = true,
                                ) { Text(opt.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            if (subtitleOptions.isEmpty()) {
                                item(key = "sub-empty") {
                                    Text(
                                        "No subtitle tracks in this stream.",
                                        color = Color.White.copy(alpha = 0.56f),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerMetaBadge(label: String, background: Color, foreground: Color, bold: Boolean = false) {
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.56f), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(68.dp))
        Text(value, color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
