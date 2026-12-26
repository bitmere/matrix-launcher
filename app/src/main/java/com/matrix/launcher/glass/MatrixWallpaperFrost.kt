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

/** Scans the frosted wallpaper once, using row scratch and a retained extrema grid. */
internal suspend fun homeWallpaperMap(
    @Suppress("UNUSED_PARAMETER") sharp: Bitmap,
    frost: Bitmap,
    key: GlassSourceKey,
): HomeWallpaperMap {
    val (columns, rows) = GlassBudget.size(key.width, key.height).let { (w, h) ->
        (w / 8).coerceAtLeast(1) to (h / 8).coerceAtLeast(1)
    }
    return HomeWallpaperMap(key.displayWidth, key.displayHeight, key.dim,
        measureWallpaperBounds(frost, columns, rows))
}

/** Measures every texel of an opaque held image in one pixel read instead of repeated row JNI calls. */
internal suspend fun measureWallpaperBounds(bitmap: Bitmap, columns: Int, rows: Int): HomeWallpaperBounds {
    val worker = coroutineContext
    val width = bitmap.width
    val height = bitmap.height
    val allPixels = IntArray(width * height)
    bitmap.getPixels(allPixels, 0, width, 0, 0, width, height)
    return HomeWallpaperBounds.collect(width, height, columns, rows) { y, line ->
        worker.ensureActive()
        System.arraycopy(allPixels, y * width, line, 0, width)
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
    val divisor = r * 2 + 1
    suspend fun passHorizontal(input: IntArray, output: IntArray) {
        val lastX = width - 1
        val worker = coroutineContext
        for (line in 0 until height) {
            worker.ensureActive()
            val rowOffset = line * width
            var red = 0; var green = 0; var blue = 0
            for (offset in -r..r) {
                val pixel = input[rowOffset + offset.coerceIn(0, lastX)]
                red += pixel ushr 16 and 255
                green += pixel ushr 8 and 255
                blue += pixel and 255
            }
            for (x in 0 until width) {
                output[rowOffset + x] = 0xff000000.toInt() or ((red / divisor) shl 16) or ((green / divisor) shl 8) or (blue / divisor)
                val outPixel = input[rowOffset + (x - r).coerceAtLeast(0)]
                val inPixel = input[rowOffset + (x + r + 1).coerceAtMost(lastX)]
                red += (inPixel ushr 16 and 255) - (outPixel ushr 16 and 255)
                green += (inPixel ushr 8 and 255) - (outPixel ushr 8 and 255)
                blue += (inPixel and 255) - (outPixel and 255)
            }
        }
    }
    suspend fun passVertical(input: IntArray, output: IntArray) {
        val lastY = height - 1
        val worker = coroutineContext
        val red = IntArray(width)
        val green = IntArray(width)
        val blue = IntArray(width)
        for (offset in -r..r) {
            val rowOffset = offset.coerceIn(0, lastY) * width
            for (x in 0 until width) {
                val pixel = input[rowOffset + x]
                red[x] += pixel ushr 16 and 255
                green[x] += pixel ushr 8 and 255
                blue[x] += pixel and 255
            }
        }
        for (y in 0 until height) {
            worker.ensureActive()
            val rowOffset = y * width
            val outOffset = (y - r).coerceAtLeast(0) * width
            val inOffset = (y + r + 1).coerceAtMost(lastY) * width
            for (x in 0 until width) {
                output[rowOffset + x] = 0xff000000.toInt() or ((red[x] / divisor) shl 16) or ((green[x] / divisor) shl 8) or (blue[x] / divisor)
                val outPixel = input[outOffset + x]
                val inPixel = input[inOffset + x]
                red[x] += (inPixel ushr 16 and 255) - (outPixel ushr 16 and 255)
                green[x] += (inPixel ushr 8 and 255) - (outPixel ushr 8 and 255)
                blue[x] += (inPixel and 255) - (outPixel and 255)
            }
        }
    }
    repeat(2) {
        passHorizontal(pixels, scratch)
        passVertical(scratch, pixels)
    }
    // Gentle Rec.709 vibrancy boost keeps API 26–30 and fallback frost rich without extra allocation.
    val sat = 1.22f
    for (i in pixels.indices) {
        val p = pixels[i]
        val r = p ushr 16 and 255
        val g = p ushr 8 and 255
        val b = p and 255
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val nr = (luma + (r - luma) * sat).roundToInt().coerceIn(0, 255)
        val ng = (luma + (g - luma) * sat).roundToInt().coerceIn(0, 255)
        val nb = (luma + (b - luma) * sat).roundToInt().coerceIn(0, 255)
        pixels[i] = 0xff000000.toInt() or (nr shl 16) or (ng shl 8) or nb
    }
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
