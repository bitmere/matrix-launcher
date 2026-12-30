package com.matrix.launcher

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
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
import androidx.core.graphics.createBitmap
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
    private var bakedDecoded: Bitmap? = null
    private var bakedSource: Bitmap? = null
    private var bakedDim: GlassDim? = null
    // Retain the most recent static wallpaper + frost in memory so returning from a Cinema backdrop is instant.
    private var cachedStatic: CachedStaticWallpaper? = null
    var decodedIdentity: String? = null
        private set
    var decodedGeneration: Long = -1L
        private set
    var outgoing by mutableStateOf<Bitmap?>(null)
        private set
    var outgoingBaked by mutableStateOf<Bitmap?>(null)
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
        outgoing = null; outgoingBaked = null; decoded = null; decodedIdentity = null; decodedGeneration = -1L
        bakedDecoded = null; bakedSource = null; bakedDim = null
        cachedStatic = null
        blurred = null; key = null; analysis = WallpaperAnalysis.Empty
        homeFrost = null
    }

    fun restoreCachedStatic(key: GlassSourceKey, fade: Boolean, requireFrost: Boolean = true): Boolean {
        val hit = cachedStatic ?: return false
        if (hit.key != key || hit.decoded.isRecycled || hit.blur.isRecycled) return false
        if (requireFrost && (hit.blur.width != key.width || hit.blur.height != key.height)) return false
        val baked = hit.baked?.takeUnless { it.isRecycled }
        publish(key, hit.decoded, hit.blur, hit.analysis, hit.samples, fade = fade, baked = baked)
        return true
    }

    fun rememberStatic(key: GlassSourceKey, decoded: Bitmap, blur: Bitmap,
                       analysis: WallpaperAnalysis, samples: HomeWallpaperMap, baked: Bitmap?) {
        if (!key.identity.startsWith("cinema:")) {
            cachedStatic = CachedStaticWallpaper(key, decoded, blur, analysis, samples, baked)
        }
    }

    fun bakedFor(bitmap: Bitmap, dim: GlassDim): Bitmap? =
        if (bakedSource === bitmap && bakedDim == dim && bakedDecoded?.isRecycled == false) bakedDecoded else null

    /** Drop frost and in-flight glass, but keep the decoded wallpaper for the next Home frame. */
    fun parkHeldWallpaper() {
        outgoing = null
        outgoingBaked = null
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
        outgoingBaked = null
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
        baked: Bitmap? = null,
        dim: GlassDim? = null,
    ) {
        this.decoded = bitmap
        if (baked != null && dim != null) {
            this.bakedDecoded = baked
            this.bakedSource = bitmap
            this.bakedDim = dim
        } else if (bakedSource !== bitmap) {
            this.bakedDecoded = null
            this.bakedSource = null
            this.bakedDim = null
        }
        this.decodedIdentity = identity
        this.decodedGeneration = generation
        this.analysis = analysis
    }

    fun matchesSource(identity: String?, generation: Long): Boolean =
        decodedIdentity == identity && decodedGeneration == generation

    fun publish(key: GlassSourceKey, decoded: Bitmap, blur: Bitmap, analysis: WallpaperAnalysis,
                wallpaper: HomeWallpaperMap, fade: Boolean, baked: Bitmap? = null) {
        val previous = if (fade) blurred?.current else null
        check(blur.allocationByteCount + (previous?.allocationByteCount ?: 0) <= GlassBudget.outputBytes)
        outgoing = this.decoded?.takeIf { fade && it !== decoded &&
            it.allocationByteCount <= GlassBudget.decodedBytes && decoded.allocationByteCount <= GlassBudget.decodedBytes }
        outgoingBaked = this.bakedDecoded?.takeIf { outgoing != null && !it.isRecycled && this.bakedSource === outgoing }
        this.key = key; this.decoded = decoded; this.decodedIdentity = key.identity; this.decodedGeneration = key.generation
        if (baked != null) {
            this.bakedDecoded = baked
            this.bakedSource = decoded
            this.bakedDim = key.dim
        } else if (bakedSource !== decoded || bakedDim != key.dim) {
            this.bakedDecoded = null
            this.bakedSource = null
            this.bakedDim = null
        }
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
                                       fadeFrost: Boolean, picture: Bitmap? = null,
                                       needFrost: Boolean = true): MatrixGlassSource {
    val context = LocalContext.current.applicationContext
    val base = MaterialTheme.colorScheme.background.toArgb()
    val density = LocalDensity.current.density
    val capabilities = LocalMatrixCapabilities.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wallpaperTiming = LocalMatrixUiInspection.current?.wallpaperTiming
    val source = remember(lifecycle) {
        MatrixGlassSource().apply {
            val metrics = context.resources.displayMetrics
            if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                size = IntSize(metrics.widthPixels, metrics.heightPixels)
            }
        }
    }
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
    LaunchedEffect(uri, generation, source.size, density, base, capabilities.wallpaper, work, needFrost) {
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
        val currentFrost = source.homeFrost
        if (key == source.key && currentFrost != null &&
            (!needFrost || (currentFrost.bitmap.width == key.width && currentFrost.bitmap.height == key.height))) {
            return@LaunchedEffect
        }
        // Fast path: returning from a Cinema backdrop back to the static wallpaper hits memory with zero I/O or blur.
        if (picture == null && source.restoreCachedStatic(key, fade = fading, requireFrost = needFrost)) {
            if (fading && source.blurred?.previous != null) {
                source.fraction.snapTo(0f)
                wallpaperTiming?.frostReady()
                animateWallpaperFade(source)
            } else {
                source.fraction.snapTo(1f)
                wallpaperTiming?.frostReady()
            }
            return@LaunchedEffect
        }
        val sourceChanged = !source.matchesSource(uri, generation)
        if (sourceChanged && (!fading || source.homeFrost == null)) {
            source.clear()
        }
        val fileStamp = if (picture == null) withContext(Dispatchers.IO) { WallpaperHoldCache.stamp(uri) } else null
        val sharpCacheHit = picture == null && fileStamp != null &&
            withContext(Dispatchers.IO) { WallpaperHoldCache.hasMatchingSharp(context, uri, fileStamp) }
        if (source.decoded == null && picture == null && sharpCacheHit) {
            wallpaperTiming?.decodeStarted()
            val heldTriple = withContext(Dispatchers.IO) {
                val heldSharp = WallpaperHoldCache.load(context, uri, fileStamp) ?: return@withContext null
                val heldFrost = WallpaperHoldCache.loadFrost(context, key, fileStamp)
                Triple(heldSharp, heldFrost, bakeWallpaperDim(heldSharp, key.dim))
            }
            if (heldTriple != null && source.work.accepts(work) && source.decoded == null) {
                val (heldSharp, heldFrost, heldBaked) = heldTriple
                if (heldFrost != null) {
                    val map = HomeWallpaperMap(key.displayWidth, key.displayHeight, key.dim, heldFrost.bounds)
                    source.rememberStatic(key, heldSharp, heldFrost.blur, heldFrost.analysis, map, heldBaked)
                    source.publish(key, heldSharp, heldFrost.blur, heldFrost.analysis, map, fade = false, baked = heldBaked)
                    source.fraction.snapTo(1f)
                    wallpaperTiming?.decodeFinished()
                    wallpaperTiming?.frostReady()
                    return@LaunchedEffect
                }
                source.publishDecoded(heldSharp, identity = uri, generation = generation, baked = heldBaked, dim = key.dim)
                wallpaperTiming?.decodeFinished()
            } else {
                wallpaperTiming?.decodeFinished()
            }
        }
        source.loadWallpaper(work, load = {
            val publishedSharpAlready = source.decoded != null && source.matchesSource(uri, generation)
            if (!publishedSharpAlready) wallpaperTiming?.decodeStarted()
            val bitmap = if (picture != null) {
                picture
            } else if (publishedSharpAlready) {
                source.decoded!!
            } else {
                withContext(Dispatchers.IO) { decodeMatrixWallpaper(key) }
            }
            val baked = if (source.bakedFor(bitmap, key.dim) != null) {
                source.bakedFor(bitmap, key.dim)
            } else {
                withContext(Dispatchers.Default) { bakeWallpaperDim(bitmap, key.dim) }
            }
            withContext(Dispatchers.Main) {
                if (picture != null && !publishedSharpAlready) {
                    wallpaperTiming?.decodeFinished()
                } else if (!publishedSharpAlready && source.work.accepts(work)) {
                    source.publishDecoded(bitmap, identity = uri, generation = generation, baked = baked, dim = key.dim)
                    wallpaperTiming?.decodeFinished()
                }
            }
            if (picture == null && fileStamp != null && !sharpCacheHit) {
                withContext(Dispatchers.IO) { WallpaperHoldCache.save(context, uri, bitmap, fileStamp) }
            }
            val prepared = withContext(Dispatchers.Default) {
                val colors = ArtworkColor.ambientColors(bitmap.toDrawable(context.resources))
                val analysis = WallpaperAnalysis.from(ArtworkPalette(colors[0], colors[1]))
                // Skip expensive 2-pass CPU blur and pixel scan when Clear/Opaque glass is active.
                val blur = if (needFrost) wallpaperBlur(bitmap, key.width, key.height, key.sourceRadiusPx)
                else createBitmap(1, 1, Bitmap.Config.RGB_565)
                val samples = if (needFrost) homeWallpaperMap(bitmap, blur, key)
                else HomeWallpaperMap(key.displayWidth, key.displayHeight, key.dim, HomeWallpaperBounds.fromRaw(1, 1, intArrayOf(0), intArrayOf(0)))
                DecodedWallpaper(bitmap, blur, analysis, samples, baked)
            }
            if (needFrost && picture == null && fileStamp != null) {
                withContext(Dispatchers.IO) {
                    WallpaperHoldCache.saveFrost(context, key, fileStamp, prepared.blur, prepared.analysis, prepared.samples.frostBounds)
                }
            }
            prepared
        }) { result ->
            source.fraction.snapTo(0f)
            coroutineContext.ensureActive()
            if (!source.work.accepts(work)) {
                source.fraction.snapTo(1f)
                return@loadWallpaper
            }
            source.rememberStatic(key, result.bitmap, result.blur, result.analysis, result.samples, result.baked)
            source.publish(key, result.bitmap, result.blur, result.analysis, result.samples, fading, baked = result.baked)
            wallpaperTiming?.frostReady()
            if (source.blurred?.previous != null) {
                animateWallpaperFade(source)
            } else {
                source.fraction.snapTo(1f)
            }
        }
    }
    return source
}

/** Frame-paced cubic dissolve so wallpaper/Cinema swaps flow smoothly even if one upload lags. */
private suspend fun animateWallpaperFade(source: MatrixGlassSource, durationMs: Float = 380f) {
    try {
        var last = withFrameNanos { it }
        var elapsedMs = 0f
        while (elapsedMs < durationMs) {
            val now = withFrameNanos { it }
            elapsedMs += ((now - last) / 1_000_000f).coerceIn(0f, 50f)
            last = now
            val progress = (elapsedMs / durationMs).coerceAtMost(1f)
            source.fraction.snapTo(progress * progress * (3f - 2f * progress))
        }
    } finally {
        source.dropPreviousFrost()
        source.fraction.snapTo(1f)
    }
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
    val baked: Bitmap? = null,
)

private data class CachedStaticWallpaper(
    val key: GlassSourceKey, val decoded: Bitmap, val blur: Bitmap,
    val analysis: WallpaperAnalysis, val samples: HomeWallpaperMap, val baked: Bitmap? = null,
)

/** Pre-composites the wallpaper scrim once off the UI draw thread. */
internal fun bakeWallpaperDim(bitmap: Bitmap, dim: GlassDim): Bitmap? {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
    if (bitmap.allocationByteCount > GlassBudget.decodedBytes) return null
    return runCatching {
        val config = if (bitmap.hasAlpha()) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        val copy = createBitmap(bitmap.width, bitmap.height, config)
        val buffer = Canvas(copy)
        buffer.drawBitmap(bitmap, 0f, 0f, Paint(Paint.DITHER_FLAG))
        val shade = Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, bitmap.height.toFloat(),
                dim.stops, null, Shader.TileMode.CLAMP)
        }
        buffer.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), shade)
        if (!bitmap.hasAlpha()) copy.setHasAlpha(false)
        copy
    }.getOrNull()
}
