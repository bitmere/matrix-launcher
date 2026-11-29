package com.matrix.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Scans sharp and frosted wallpaper once, using row scratch and a retained extrema grid per image. */
internal suspend fun homeWallpaperMap(sharp: Bitmap, frost: Bitmap, key: GlassSourceKey): HomeWallpaperMap {
    val (columns, rows) = GlassBudget.size(key.width, key.height).let { (w, h) ->
        (w / 8).coerceAtLeast(1) to (h / 8).coerceAtLeast(1)
    }
    return HomeWallpaperMap(key.displayWidth, key.displayHeight, key.dim,
        measureWallpaperBounds(sharp, columns, rows), measureWallpaperBounds(frost, columns, rows))
}

/** Measures every texel of an opaque held image, including samples around filter cell edges. */
internal suspend fun measureWallpaperBounds(bitmap: Bitmap, columns: Int, rows: Int): HomeWallpaperBounds {
    val worker = coroutineContext
    return HomeWallpaperBounds.collect(bitmap.width, bitmap.height, columns, rows) { y, line ->
        worker.ensureActive()
        bitmap.getPixels(line, 0, bitmap.width, 0, y, bitmap.width, 1)
    }
}

/**
 * Prepares the shared frost once per wallpaper key using one output and two bounded
 * scratch arrays. Edge clamping supplies padding. The source owner falls back to
 * solid when preparation fails.
 */
internal suspend fun wallpaperBlur(source: Bitmap, width: Int, height: Int, radius: Float): Bitmap {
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


/** Immutable decode and frost identity, including the geometry and dim used for display. */
internal data class GlassCrop(val x: Float = .5f, val y: Float = .5f)
internal data class GlassSourceKey(
    val identity: String, val generation: Long, val width: Int, val height: Int,
    val displayWidth: Int, val displayHeight: Int, val density: Float,
    val crop: GlassCrop, val radiusDp: Float, val theme: Int, val dim: GlassDim,
) {
    val sourceRadiusPx get() = radiusDp.coerceIn(0f, 24f) * density * width / displayWidth.coerceAtLeast(1)
}
/** Bounds wallpaper allocations before work starts. Oversized inputs are sampled or declined. */
internal object GlassBudget {
    const val decodedBytes = 1920 * 1080 * 4
    const val outputBytes = 4 * 1024 * 1024
    const val maxPixels = 854 * 480
    // Two pixel arrays plus one working bitmap, separate from current/previous outputs.
    const val scratchBytes = maxPixels * 12
    fun size(width: Int, height: Int): Pair<Int, Int> {
        val scale = min(1.0, min(854.0 / width.coerceAtLeast(1), 480.0 / height.coerceAtLeast(1)))
        return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
    }

    fun decodeSize(width: Int, height: Int, bytesPerPixel: Int): Pair<Int, Int> {
        val scale = minOf(1.0, 1920.0 / width, 1080.0 / height)
        val fitWidth = (width * scale).toInt().coerceAtLeast(1)
        val fitHeight = (height * scale).toInt().coerceAtLeast(1)
        val budgetScale = sqrt(decodedBytes.toDouble() / (fitWidth * fitHeight * bytesPerPixel)).coerceAtMost(1.0)
        return (fitWidth * budgetScale).toInt().coerceAtLeast(1) to (fitHeight * budgetScale).toInt().coerceAtLeast(1)
    }

    fun sampleSize(width: Int, height: Int, bytesPerPixel: Int, targetWidth: Int, targetHeight: Int): Int {
        require(width > 0 && height > 0)
        // Start at the usual FIT sample, then bound the native raster before any scaling.
        var sample = Integer.highestOneBit(maxOf(width / targetWidth, height / targetHeight)).coerceAtLeast(1)
        val pixelBudget = decodedBytes / bytesPerPixel
        while (((width - 1L) / sample + 1) * ((height - 1L) / sample + 1) > pixelBudget) {
            sample *= 2
        }
        return sample
    }
}
