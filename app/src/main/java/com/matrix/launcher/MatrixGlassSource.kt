package com.matrix.launcher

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
import androidx.compose.animation.core.tween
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/** Shared resource owner, not a window-coordinate owner. Panel fades retain their local coordinates. */
@Stable
internal class MatrixGlassSource {
    private val worker = Mutex()
    var size by mutableStateOf(IntSize.Zero)
    var key by mutableStateOf<GlassSourceKey?>(null)
    var analysis by mutableStateOf(WallpaperAnalysis.Empty)
    var decoded by mutableStateOf<Bitmap?>(null)
    var homeWallpaper by mutableStateOf<HomeWallpaperMap?>(null)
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
        decoded = null; blurred = null; key = null; analysis = WallpaperAnalysis.Empty
        homeWallpaper = null
    }

    fun changeWork(next: WallpaperWorkState) {
        if (work == next) return
        work = next
        if (!next.allowed) {
            workJob?.cancel()
            clear()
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
        } catch (_: Exception) {
            if (work.accepts(started) && job.isActive) clear()
        } finally {
            if (workJob === job) workJob = null
        }
    }

    fun dropPreviousFrost() {
        val frame = blurred ?: return
        if (frame.previous != null) blurred = BackdropFrame(null, frame.current)
    }

    fun publish(key: GlassSourceKey, decoded: Bitmap, blur: Bitmap, analysis: WallpaperAnalysis,
                wallpaper: HomeWallpaperMap, fade: Boolean) {
        val previous = if (fade) blurred?.current else null
        check(blur.allocationByteCount + (previous?.allocationByteCount ?: 0) <= GlassBudget.outputBytes)
        this.key = key; this.decoded = decoded; this.analysis = analysis
        blurred = BackdropFrame(previous, blur)
        homeWallpaper = wallpaper
    }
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
                                       fadeFrost: Boolean): MatrixGlassSource {
    val context = LocalContext.current.applicationContext
    val base = MaterialTheme.colorScheme.background.toArgb()
    val density = LocalDensity.current.density
    val capabilities = LocalMatrixCapabilities.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val source = remember(lifecycle) { MatrixGlassSource() }
    val fading by rememberUpdatedState(fadeFrost && capabilities.transitions)
    LaunchedEffect(source, fadeFrost, capabilities.transitions) {
        if (!fading) source.dropPreviousFrost()
    }
    DisposableEffect(source, lifecycle) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            private fun trim() {
                source.changeWork(source.work.trim(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)))
            }
            override fun onLowMemory() = trim()
            override fun onTrimMemory(level: Int) = trim()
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
    LaunchedEffect(uri, generation, source.size, density, base, capabilities.wallpaper, work) {
        if (!source.work.accepts(work)) return@LaunchedEffect
        if (!capabilities.wallpaper || uri == null) {
            source.clear(); return@LaunchedEffect
        }
        if (source.size == IntSize.Zero) return@LaunchedEffect
        // Discard a previous transition before starting another worker: at most two retained outputs.
        source.dropPreviousFrost()
        val (width, height) = GlassBudget.size(source.size.width, source.size.height)
        val key = GlassSourceKey(uri, generation, width, height, source.size.width, source.size.height,
            density, GlassCrop(), 18f, base, GlassDim())
        if (key == source.key) return@LaunchedEffect
        source.loadWallpaper(work, load = {
            val bitmap = withContext(Dispatchers.IO) { decodeMatrixWallpaper(key) }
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
            if (!source.work.accepts(work)) return@loadWallpaper
            source.publish(key, result.bitmap, result.blur, result.analysis, result.samples, fading)
            if (source.blurred?.previous != null) {
                source.fraction.animateTo(1f, tween(320))
                source.dropPreviousFrost()
            }
        }
    }
    return source
}

private data class DecodedWallpaper(
    val bitmap: Bitmap, val blur: Bitmap, val analysis: WallpaperAnalysis, val samples: HomeWallpaperMap,
)

private suspend fun homeWallpaperMap(sharp: Bitmap, frost: Bitmap, key: GlassSourceKey): HomeWallpaperMap {
    val (columns, rows) = GlassBudget.size(key.width, key.height).let { (w, h) ->
        (w / 8).coerceAtLeast(1) to (h / 8).coerceAtLeast(1)
    }
    val worker = coroutineContext
    fun collect(bitmap: Bitmap): HomeWallpaperBounds =
        HomeWallpaperBounds.collect(bitmap.width, bitmap.height, columns, rows) { y, line ->
            worker.ensureActive()
            bitmap.getPixels(line, 0, bitmap.width, 0, y, bitmap.width, 1)
        }
    return HomeWallpaperMap(columns, rows, key.displayWidth, key.displayHeight, key.dim, collect(sharp), collect(frost))
}

/** Separable, edge-clamped box blur, one worker per owner. No frame or focus-path work.
 * Edge extension supplies radius padding without allocating an expanded bitmap. */
private suspend fun wallpaperBlur(source: Bitmap, width: Int, height: Int, radius: Float): Bitmap {
    require(width * height <= GlassBudget.maxPixels)
    val bitmap = createBitmap(width, height)
    Canvas(bitmap).drawBitmap(source, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
    val pixels = IntArray(width * height)
    val scratch = IntArray(pixels.size)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val r = radius.roundToInt().coerceIn(1, 24)
    suspend fun pass(input: IntArray, output: IntArray, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        val divisor = r * 2 + 1
        for (line in 0 until lines) {
            coroutineContext.ensureActive()
            fun index(position: Int) = if (horizontal) line * width + position.coerceIn(0, length - 1) else position.coerceIn(0, length - 1) * width + line
            var red = 0; var green = 0; var blue = 0
            fun add(pixel: Int, sign: Int) { red += (pixel ushr 16 and 255) * sign; green += (pixel ushr 8 and 255) * sign; blue += (pixel and 255) * sign }
            for (offset in -r..r) add(input[index(offset)], 1)
            for (position in 0 until length) {
                output[index(position)] = 0xff000000.toInt() or ((red / divisor) shl 16) or ((green / divisor) shl 8) or (blue / divisor)
                add(input[index(position - r)], -1); add(input[index(position + r + 1)], 1)
            }
        }
    }
    pass(pixels, scratch, true); pass(scratch, pixels, false)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap
}
