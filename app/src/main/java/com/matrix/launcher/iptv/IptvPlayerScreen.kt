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
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.matrix.launcher.core.IptvPlaylist
import kotlinx.coroutines.delay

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

    val primaryFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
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

            override fun onPlayerError(error: PlaybackException) {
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

    LaunchedEffect(channel.streamUrl, retryToken) {
        errorMessage = null
        buffering = true
        paused = false
        repository.lastChannelUrl = channel.streamUrl
        player.setMediaItem(MediaItem.fromUri(channel.streamUrl))
        player.prepare()
        player.playWhenReady = true
        hudVisible = true
        hudEpoch++
    }

    LaunchedEffect(hudVisible, hudEpoch, errorMessage, paused) {
        if (hudVisible && errorMessage == null && !paused) {
            delay(4_500L)
            hudVisible = false
        }
    }

    LaunchedEffect(hudVisible, errorMessage) {
        if (errorMessage != null) {
            runCatching { retryFocus.requestFocus() }
        } else if (hudVisible) {
            runCatching { primaryFocus.requestFocus() }
        } else {
            runCatching { rootFocus.requestFocus() }
        }
    }

    fun zap(delta: Int) {
        if (queue.size <= 1) return
        currentIndex = (currentIndex + delta + queue.size) % queue.size
        hudVisible = true
        hudEpoch++
    }

    BackHandler {
        if (hudVisible && errorMessage == null) hudVisible = false else close()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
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
    }
}
