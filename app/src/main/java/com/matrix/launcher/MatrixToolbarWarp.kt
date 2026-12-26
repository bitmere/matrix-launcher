package com.matrix.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.snapshotFlow
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/** Holds a bounded toolbar image and bounds scanned from that same image. */
internal class ToolbarWarpFrame(val request: ToolbarWarpRequest, val bitmap: Bitmap, val samples: HomeChromeSamples)

/** Keeps a completed raster for the current request and cancels superseded or deferred work. */
internal suspend fun <T : Any> collectToolbarWarps(
    request: () -> ToolbarWarpRequest?,
    prepare: suspend (ToolbarWarpRequest) -> T?,
    discard: (T) -> Unit,
    canPrepare: (ToolbarWarpRequest) -> Boolean = { true },
    publish: (T?) -> Unit,
) {
    var publishedRequest: ToolbarWarpRequest? = null
    snapshotFlow {
        val next = request()
        next to (next != null && canPrepare(next))
    }.collectLatest { (next, allowed) ->
        if (publishedRequest == next) return@collectLatest
        publish(null)
        publishedRequest = null
        if (next == null || !allowed) return@collectLatest

        // A busy AGSL slot, readback timeout, or transient frost miss returns null.
        // Retry while this request is still current so the lens can appear after frost.
        var frame: T? = null
        var misses = 0
        while (frame == null && misses < 8) {
            coroutineContext.ensureActive()
            if (request() != next || !canPrepare(next)) return@collectLatest
            frame = prepare(next)
            if (frame == null) {
                misses++
                delay(40L * misses)
            }
        }
        if (frame == null) return@collectLatest
        var published = false
        try {
            coroutineContext.ensureActive()
            if (request() == next && canPrepare(next)) {
                publish(frame)
                published = true
                publishedRequest = next
            }
        } finally {
            if (!published) discard(frame)
        }
    }
}

/**
 * One process-wide AGSL slot keeps native resources bounded. Home stops waiting
 * on cancellation or timeout, but the slot stays held through native teardown.
 */
internal class ToolbarAgslWorker<T : Any>(private val waitMillis: Long, private val discard: (T) -> Unit) {
    private val slot = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun prepare(render: suspend () -> T?): T? {
        coroutineContext.ensureActive()
        if (!slot.tryLock()) return null
        // Native calls can block even after cancellation. Keep them off the CPU warp dispatcher
        // and outside the collector's job so they cannot delay the next collectLatest action.
        var completed: T? = null
        val result: Channel<T?>
        val worker: Deferred<Unit>
        try {
            result = Channel(capacity = 1, onUndeliveredElement = { it?.let(discard) })
            worker = scope.async { completed = render() }
        } catch (failure: Throwable) {
            slot.unlock()
            if (failure is OutOfMemoryError) return null
            throw failure
        }
        worker.invokeOnCompletion { failure ->
            slot.unlock()
            val frame = completed
            if (failure != null) {
                frame?.let(discard)
                result.close(failure)
            } else if (result.trySend(frame).isFailure) {
                frame?.let(discard)
            }
        }
        var received: T? = null
        try {
            withTimeoutOrNull(waitMillis) { received = result.receive() } ?: return null
            coroutineContext.ensureActive()
            return received.also { received = null }
        } finally {
            result.cancel()
            worker.cancel()
            received?.let(discard)
        }
    }
}

/**
 * Prepares one toolbar crop on a worker. The CPU path holds a bounded input patch
 * and a scratch row. Both paths retain one measured output. Failures leave frost available.
 */
internal suspend fun prepareToolbarWarp(source: Bitmap, frost: Bitmap, request: ToolbarWarpRequest): ToolbarWarpFrame? {
    val geometry = ToolbarWarpGeometry.create(request) ?: return null
    try {
        coroutineContext.ensureActive()
        val patch = createBitmap(geometry.width, geometry.height)
        val bitmap = try {
            prepareLensPatch(patch, source, frost, geometry)
            when (request.backend) {
                ToolbarWarpBackend.CPU -> renderCpuToolbarWarp(patch, geometry)
                ToolbarWarpBackend.AGSL -> if (Build.VERSION.SDK_INT >= 33) renderAgslToolbarWarp(patch, geometry) else null
            }
        } finally {
            patch.recycle()
        } ?: return null
        try {
            val samples = withContext(Dispatchers.Default) {
                val worker = coroutineContext
                measureToolbarWarp(request, bitmap.width, bitmap.height) { y, row ->
                    worker.ensureActive()
                    bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                }
            }
            return ToolbarWarpFrame(request, bitmap, samples)
        } catch (failure: Throwable) {
            // This output has never been published and no painter can be using it.
            bitmap.recycle()
            throw failure
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        return null
    } catch (_: OutOfMemoryError) {
        return null
    }
}

/** Scans the rendered output once, using a scratch row and retaining only filter-padded cell bounds. */
internal fun measureToolbarWarp(
    request: ToolbarWarpRequest, width: Int, height: Int, readRow: (Int, IntArray) -> Unit,
): HomeChromeSamples {
    val bounds = HomeWallpaperBounds.collect(width, height, (width / 8).coerceAtLeast(1),
        (height / 8).coerceAtLeast(1), readRow)
    return HomeChromeSamples(request.crop, request.source.displayHeight, request.source.dim, bounds)
}

// Both backends bend one diffused, shaded image. Never overlay an unwarped copy afterward.
private fun prepareLensPatch(patch: Bitmap, source: Bitmap, frost: Bitmap, geometry: ToolbarWarpGeometry) {
    val crop = geometry.crop
    val key = geometry.request.source
    val canvas = Canvas(patch)
    canvas.scale(1f / geometry.pixelWidth, 1f / geometry.pixelHeight)
    canvas.translate(-crop.left, -crop.top)
    val display = RectF(0f, 0f, key.displayWidth.toFloat(), key.displayHeight.toFloat())
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(source, null, display, paint)
    paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.18f) })
    paint.alpha = 206
    canvas.drawBitmap(frost, null, display, paint)
    paint.colorFilter = null
    paint.alpha = if (geometry.request.quickActions) 48 else 144
    paint.shader = LinearGradient(0f, 0f, 0f, display.bottom, key.dim.stops, null, Shader.TileMode.CLAMP)
    canvas.drawRect(display, paint)
}

private suspend fun renderCpuToolbarWarp(patch: Bitmap, geometry: ToolbarWarpGeometry): Bitmap {
    val pixels = IntArray(geometry.width * geometry.height)
    patch.getPixels(pixels, 0, geometry.width, 0, 0, geometry.width, geometry.height)
    return writeToolbarRaster(geometry) { y, row -> sampleLensRow(geometry, pixels, y, row) }
}

/** Production and JVM tests sample the same bounded, panel-local patch. */
internal fun sampleLensRow(geometry: ToolbarWarpGeometry, pixels: IntArray, y: Int, row: IntArray) {
    geometry.sampleRow(y, row) { sx, sy ->
        bilinear(pixels, geometry.width, geometry.height,
            (sx - geometry.crop.left) / geometry.pixelWidth - .5f,
            (sy - geometry.crop.top) / geometry.pixelHeight - .5f)
    }
}

private fun bilinear(pixels: IntArray, width: Int, height: Int, x: Float, y: Float): Int {
    val sx = x.coerceIn(0f, (width - 1).toFloat())
    val sy = y.coerceIn(0f, (height - 1).toFloat())
    val left = sx.toInt()
    val top = sy.toInt()
    val right = (left + 1).coerceAtMost(width - 1)
    val bottom = ((top + 1).coerceAtMost(height - 1)) * width
    val dx = sx - left
    val dy = sy - top
    val a = pixels[top * width + left]
    val b = pixels[top * width + right]
    val c = pixels[bottom + left]
    val d = pixels[bottom + right]
    fun channel(shift: Int): Int {
        val upper = (a ushr shift and 255) * (1f - dx) + (b ushr shift and 255) * dx
        val lower = (c ushr shift and 255) * (1f - dx) + (d ushr shift and 255) * dx
        return (upper * (1f - dy) + lower * dy).roundToInt() shl shift
    }
    return HomeGlassPolicy.black or channel(16) or channel(8) or channel(0)
}

// Luminance-preserving shoulder roll-off keeps bright skies vivid instead of
// collapsing independent RGB channels into gray. Runs once per cached raster.
internal fun balanceQuickActions(row: IntArray) {
    for (i in row.indices) {
        val pixel = row[i]
        val r = (pixel ushr 16 and 255).toFloat()
        val g = (pixel ushr 8 and 255).toFloat()
        val b = (pixel and 255).toFloat()
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val high = (luma - 88f).coerceAtLeast(0f)
        val targetLuma = if (high == 0f) luma + 4f else 92f + (high * 54f) / (high + 54f)
        val scale = if (luma > 0.5f) targetLuma / luma else 1f
        val satBoost = 1.15f
        val nr = (targetLuma + (r * scale - targetLuma) * satBoost).roundToInt().coerceIn(0, 255)
        val ng = (targetLuma + (g * scale - targetLuma) * satBoost).roundToInt().coerceIn(0, 255)
        val nb = (targetLuma + (b * scale - targetLuma) * satBoost).roundToInt().coerceIn(0, 255)
        row[i] = HomeGlassPolicy.black or (nr shl 16) or (ng shl 8) or nb
    }
}

/** Writes opaque sRGB pixels with one row of scratch and releases aborted outputs. */
internal suspend inline fun writeToolbarRaster(
    geometry: ToolbarWarpGeometry,
    readRow: (Int, IntArray) -> Unit,
): Bitmap {
    val row = IntArray(geometry.width)
    val bitmap = createBitmap(geometry.width, geometry.height)
    try {
        bitmap.setHasAlpha(false)
        for (y in 0 until geometry.height) {
            coroutineContext.ensureActive()
            readRow(y, row)
            if (geometry.request.quickActions) balanceQuickActions(row)
            bitmap.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
        return bitmap
    } catch (failure: Throwable) {
        bitmap.recycle()
        throw failure
    }
}
