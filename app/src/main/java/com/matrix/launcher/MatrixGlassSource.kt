package com.matrix.launcher

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.provider.Settings
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Owns the held wallpaper rasters, analysis and pressure epoch. Publishes only
 * completed source work. Stopping Home keeps the last decoded wallpaper so the
 * next Home frame is not black; pressure and failure still release the rasters.
 */
@Stable
internal class MatrixGlassSource {
    private val worker = Mutex()
    private val toolbarCpuWorker = Mutex()
    var size by mutableStateOf(IntSize.Zero)
    var key by mutableStateOf<GlassSourceKey?>(null)
    var analysis by mutableStateOf(WallpaperAnalysis.Empty)
    var decoded by mutableStateOf<Bitmap?>(null)
    var decodedIdentity: String? = null
        private set
    var decodedGeneration: Long = -1L
        private set
    var outgoing by mutableStateOf<Bitmap?>(null)
        private set
    var homeFrost by mutableStateOf<HomeFrost?>(null)
        private set
    val homeWallpaper get() = homeFrost?.map
    var blurred by mutableStateOf<BackdropFrame?>(null)
    val fraction = Animatable(1f)
    var work by mutableStateOf(WallpaperWorkState.Stopped)
        private set
    private var workJob: Job? = null
    private val frostPaint by lazy(LazyThreadSafetyMode.NONE) { Paint(Paint.FILTER_BITMAP_FLAG) }
    /** Caller clips its surface, then supplies the full window bounds in its local canvas.
     * No cross-window LayoutCoordinates and no independently stretched per-control crop. */
    fun drawFrost(canvas: Canvas, windowInLocal: RectF, transition: Boolean = true) {
        val frame = blurred ?: return
        val previous = if (transition) frame.previous else null
        val progress = if (previous == null) 1f else fraction.value
        frostPaint.alpha = 255
        if (previous != null && progress < 1f) {
            canvas.drawBitmap(previous, null, windowInLocal, frostPaint)
            frostPaint.alpha = (progress * 255).roundToInt().coerceIn(0, 255)
        }
        canvas.drawBitmap(frame.current, null, windowInLocal, frostPaint)
    }
    fun clear() {
        outgoing = null; decoded = null; decodedIdentity = null; decodedGeneration = -1L
        blurred = null; key = null; analysis = WallpaperAnalysis.Empty
        homeFrost = null
    }

    /** Drop frost and in-flight glass, but keep the decoded wallpaper for the next Home frame. */
    fun parkHeldWallpaper() {
        outgoing = null
        blurred = null
        homeFrost = null
    }

    fun changeWork(next: WallpaperWorkState) {
        if (work == next) return
        work = next
        if (!next.allowed) {
            workJob?.cancel()
            if (next.keepsHeldWallpaper) parkHeldWallpaper() else clear()
        }
    }

    suspend fun <T> loadWallpaper(started: WallpaperWorkState, load: suspend () -> T, publish: suspend (T) -> Unit) {
        if (!work.accepts(started)) return
        val job = coroutineContext.job
        workJob = job
        try {
            val result = worker.withLock { load() }
            coroutineContext.ensureActive()
            if (work.accepts(started)) publish(result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: OutOfMemoryError) {
            changeWork(work.fail())
        } catch (failure: Exception) {
            runCatching { android.util.Log.w("MatrixGlassSource", "Wallpaper glass failed", failure) }
            if (work.accepts(started) && job.isActive) clear()
        } finally {
            if (workJob === job) workJob = null
        }
    }

    fun dropPreviousFrost() {
        outgoing = null
        val frame = blurred ?: return
        if (frame.previous != null) blurred = BackdropFrame(null, frame.current)
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int, foreground: Boolean) {
        when {
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> Unit
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                if (foreground) dropPreviousFrost() else changeWork(work.stop())
            }
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> changeWork(work.trim(foreground))
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> changeWork(work.stop())
        }
    }

    /** Runs off main, independently of wallpaper decode and dialog fades. */
    suspend fun prepareToolbar(request: ToolbarWarpRequest): ToolbarWarpFrame? {
        val published = toolbarFrost(request) ?: return null
        val bitmap = published.decoded
        if (request.backend == ToolbarWarpBackend.AGSL) {
            return toolbarAgslWorker.prepare { prepareToolbarWarp(bitmap, published.bitmap, request) }
        }
        return toolbarCpuWorker.withLock {
            if (toolbarFrost(request) !== published) return@withLock null
            var prepared: ToolbarWarpFrame? = null
            try {
                // Keep ownership outside withContext in case cancellation drops its return value.
                withContext(Dispatchers.Default) { prepared = prepareToolbarWarp(bitmap, published.bitmap, request) }
                prepared.also { prepared = null }
            } finally {
                prepared?.bitmap?.recycle()
            }
        }
    }

    private fun toolbarFrost(request: ToolbarWarpRequest): HomeFrost? =
        homeFrost?.takeIf { work.allowed && it.publication === request.publication }

    fun publishDecoded(
        bitmap: Bitmap,
        analysis: WallpaperAnalysis = this.analysis,
        identity: String? = this.decodedIdentity,
        generation: Long = this.decodedGeneration,
    ) {
        this.decoded = bitmap
        this.decodedIdentity = identity
        this.decodedGeneration = generation
        this.analysis = analysis
    }

    fun matchesSource(identity: String?, generation: Long): Boolean =
        decodedIdentity == identity && decodedGeneration == generation

    fun publish(key: GlassSourceKey, decoded: Bitmap, blur: Bitmap, analysis: WallpaperAnalysis,
                wallpaper: HomeWallpaperMap, fade: Boolean) {
        val previous = if (fade) blurred?.current else null
        check(blur.allocationByteCount + (previous?.allocationByteCount ?: 0) <= GlassBudget.outputBytes)
        outgoing = this.decoded?.takeIf { fade && it !== decoded &&
            it.allocationByteCount <= GlassBudget.decodedBytes && decoded.allocationByteCount <= GlassBudget.decodedBytes }
        this.key = key; this.decoded = decoded; this.decodedIdentity = key.identity; this.decodedGeneration = key.generation
        this.analysis = analysis
        blurred = BackdropFrame(previous, blur)
        homeFrost = HomeFrost(HomeFrostPublication(key), decoded, blur, wallpaper)
    }
}

// The 100 ms readback budget leaves some room here for setup, measurement and teardown.
private val toolbarAgslWorker = ToolbarAgslWorker<ToolbarWarpFrame>(waitMillis = 250) { it.bitmap.recycle() }

/** Associates the exact current frost bitmap and source bitmap with the extrema measured from its pixels. */
internal class HomeFrost(
    val publication: HomeFrostPublication,
    val decoded: Bitmap,
    val bitmap: Bitmap,
    val map: HomeWallpaperMap,
) {
    val key get() = publication.key
}
internal val LocalMatrixGlassSource = staticCompositionLocalOf<MatrixGlassSource?> { null }

@Composable
internal fun rememberMatrixReducedMotion(): Boolean {
    val context = LocalContext.current
    var reduced by remember { mutableStateOf(!android.animation.ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = !android.animation.ValueAnimator.areAnimatorsEnabled() }
        }
        context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return reduced
}

@Composable
internal fun rememberMatrixGlassSource(uri: String?, generation: Long,
                                       fadeFrost: Boolean, picture: Bitmap? = null): MatrixGlassSource {
    val context = LocalContext.current.applicationContext
    val base = MaterialTheme.colorScheme.background.toArgb()
    val density = LocalDensity.current.density
    val capabilities = LocalMatrixCapabilities.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wallpaperTiming = LocalMatrixUiInspection.current?.wallpaperTiming
    val source = remember(lifecycle) { MatrixGlassSource() }
    val fading by rememberUpdatedState(fadeFrost && capabilities.transitions)
    LaunchedEffect(source, fadeFrost, capabilities.transitions) {
        if (!fading) source.dropPreviousFrost()
    }
    DisposableEffect(source, lifecycle) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            private fun foreground() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            @Deprecated("Deprecated in ComponentCallbacks")
            override fun onLowMemory() = source.changeWork(source.work.trim(foreground()))
            override fun onTrimMemory(level: Int) = source.trimMemory(level, foreground())
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> source.changeWork(source.work.resume())
                Lifecycle.Event.ON_STOP -> source.changeWork(source.work.stop())
                else -> Unit
            }
        }
        context.registerComponentCallbacks(callbacks)
        lifecycle.addObserver(observer)
        // A source first composed while already resumed gets no ON_RESUME
        // to come; sync once from the stopped state instead of waiting.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) source.changeWork(source.work.resume())
        onDispose {
            context.unregisterComponentCallbacks(callbacks)
            lifecycle.removeObserver(observer)
            source.changeWork(source.work.stop())
        }
    }
    val work = source.work
    var pressureRecoveries by remember(source) { mutableIntStateOf(0) }
    var lastPressureRecoveryMs by remember(source) { mutableLongStateOf(0L) }
    LaunchedEffect(source, work) {
        if (!work.pressured) return@LaunchedEffect
        wallpaperTiming?.pressured()
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastPressureRecoveryMs > 15_000L) pressureRecoveries = 0
        val am = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        var attempt = 0
        while (isActive && source.work.pressured) {
            val waitMs = pressureRecoveryWaitMs(attempt, pressureRecoveries)
            attempt++
            delay(waitMs)
            if (!source.work.pressured) return@LaunchedEffect
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) continue
            if (am != null) am.getMemoryInfo(info)
            if (am == null || !info.lowMemory) {
                lastPressureRecoveryMs = android.os.SystemClock.uptimeMillis()
                pressureRecoveries++
                wallpaperTiming?.recovered()
                source.changeWork(source.work.recoverFromPressure())
                return@LaunchedEffect
            }
        }
    }
    LaunchedEffect(uri, generation, source.size, density, base, capabilities.wallpaper, work) {
        if (!source.work.accepts(work)) return@LaunchedEffect
        if (!capabilities.wallpaper || uri == null) {
            source.clear(); return@LaunchedEffect
        }
        if (source.size == IntSize.Zero) return@LaunchedEffect
        // Discard a previous transition before starting another worker: at most two retained outputs.
        source.dropPreviousFrost()
        source.fraction.snapTo(1f)
        val (width, height) = GlassBudget.size(source.size.width, source.size.height)
        val key = GlassSourceKey(uri, generation, width, height, source.size.width, source.size.height,
            density, GlassCrop(), HomeGlassPolicy.wallpaperRadiusDp(android.os.Build.VERSION.SDK_INT),
            base, GlassDim())
        if (key == source.key && source.homeFrost != null) return@LaunchedEffect
        val sourceChanged = !source.matchesSource(uri, generation)
        if (sourceChanged && (!fading || source.homeFrost == null)) {
            source.clear()
        }
        val fileStamp = if (picture == null) withContext(Dispatchers.IO) { WallpaperHoldCache.stamp(uri) } else null
        if (source.decoded == null && picture == null && fileStamp != null) {
            val held = withContext(Dispatchers.IO) { WallpaperHoldCache.load(context, uri, fileStamp) }
            if (held != null && source.work.accepts(work) && source.decoded == null) {
                source.publishDecoded(held, identity = uri, generation = generation)
                wallpaperTiming?.decodeFinished()
            }
        }
        source.loadWallpaper(work, load = {
            wallpaperTiming?.decodeStarted()
            val bitmap = picture ?: withContext(Dispatchers.IO) { decodeMatrixWallpaper(key) }
            withContext(Dispatchers.Main) {
                if (picture != null) {
                    wallpaperTiming?.decodeFinished()
                } else if (source.work.accepts(work) &&
                    (source.decoded == null || !source.matchesSource(uri, generation))) {
                    source.publishDecoded(bitmap, identity = uri, generation = generation)
                    wallpaperTiming?.decodeFinished()
                }
            }
            if (picture == null && fileStamp != null) {
                withContext(Dispatchers.IO) { WallpaperHoldCache.save(context, uri, bitmap, fileStamp) }
            }
            withContext(Dispatchers.Default) {
                val colors = ArtworkColor.ambientColors(bitmap.toDrawable(context.resources))
                val analysis = WallpaperAnalysis.from(ArtworkPalette(colors[0], colors[1]))
                val blur = wallpaperBlur(bitmap, key.width, key.height, key.sourceRadiusPx)
                val samples = homeWallpaperMap(bitmap, blur, key)
                DecodedWallpaper(bitmap, blur, analysis, samples)
            }
        }) { result ->
            source.fraction.snapTo(0f)
            coroutineContext.ensureActive()
            if (!source.work.accepts(work)) {
                source.fraction.snapTo(1f)
                return@loadWallpaper
            }
            source.publish(key, result.bitmap, result.blur, result.analysis, result.samples, fading)
            wallpaperTiming?.frostReady()
            if (source.blurred?.previous != null) {
                try {
                    // Bound progress per displayed frame so a slow texture upload cannot skip the blend.
                    var last = withFrameNanos { it }
                    var elapsedMs = 0f
                    while (elapsedMs < 480f) {
                        val now = withFrameNanos { it }
                        elapsedMs += ((now - last) / 1_000_000f).coerceIn(0f, 80f)
                        last = now
                        val progress = (elapsedMs / 480f).coerceAtMost(1f)
                        source.fraction.snapTo(progress * progress * (3f - 2f * progress))
                    }
                } finally {
                    source.dropPreviousFrost()
                    source.fraction.snapTo(1f)
                }
            } else {
                source.fraction.snapTo(1f)
            }
        }
    }
    return source
}

internal fun pressureRecoveryWaitMs(attempt: Int, recentRecoveries: Int): Long =
    when (attempt + recentRecoveries) {
        0 -> 800L
        1 -> 2_000L
        2 -> 4_000L
        3 -> 8_000L
        else -> 15_000L
    }

private data class DecodedWallpaper(
    val bitmap: Bitmap, val blur: Bitmap, val analysis: WallpaperAnalysis, val samples: HomeWallpaperMap,
)
