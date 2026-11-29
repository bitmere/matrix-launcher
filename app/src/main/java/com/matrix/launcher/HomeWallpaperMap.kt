package com.matrix.launcher

import kotlin.math.ceil
import kotlin.math.floor

/** Layout in pixels relative to the wallpaper, including space outside the visible viewport. */
internal data class HomeCrop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Per-channel limits include every source texel that can contribute to a filtered cell. */
internal class HomeWallpaperBounds private constructor(
    private val columns: Int,
    private val rows: Int,
    val darkest: IntArray,
    val brightest: IntArray,
) {
    companion object {
        fun collect(width: Int, height: Int, columns: Int, rows: Int, readRow: (Int, IntArray) -> Unit): HomeWallpaperBounds {
            fun start(cell: Int, pixels: Int, cells: Int) = (cell * pixels / cells - 1).coerceAtLeast(0)
            fun end(cell: Int, pixels: Int, cells: Int) =
                (((cell + 1) * pixels + cells - 1) / cells + 1).coerceAtMost(pixels)

            val left = IntArray(columns) { start(it, width, columns) }
            val right = IntArray(columns) { end(it, width, columns) }
            val darkest = IntArray(columns * rows) { HomeGlassPolicy.white }
            val brightest = IntArray(columns * rows) { HomeGlassPolicy.black }
            val line = IntArray(width)
            for (y in 0 until rows) {
                for (py in start(y, height, rows) until end(y, height, rows)) {
                    readRow(py, line)
                    for (x in 0 until columns) {
                        val index = y * columns + x
                        val dark = darkest[index]
                        val light = brightest[index]
                        var rMin = dark ushr 16 and 255
                        var gMin = dark ushr 8 and 255
                        var bMin = dark and 255
                        var rMax = light ushr 16 and 255
                        var gMax = light ushr 8 and 255
                        var bMax = light and 255
                        for (px in left[x] until right[x]) {
                            val pixel = line[px]
                            val red = pixel ushr 16 and 255
                            val green = pixel ushr 8 and 255
                            val blue = pixel and 255
                            rMin = minOf(rMin, red)
                            gMin = minOf(gMin, green)
                            bMin = minOf(bMin, blue)
                            rMax = maxOf(rMax, red)
                            gMax = maxOf(gMax, green)
                            bMax = maxOf(bMax, blue)
                        }
                        darkest[index] = HomeGlassPolicy.black or (rMin shl 16) or (gMin shl 8) or bMin
                        brightest[index] = HomeGlassPolicy.black or (rMax shl 16) or (gMax shl 8) or bMax
                    }
                }
            }
            return HomeWallpaperBounds(columns, rows, darkest, brightest)
        }
    }

    internal inline fun visit(area: HomeCrop, crop: HomeCrop, sample: (Int, Float, Float, Float, Float) -> Unit) {
        val (left, top, right, bottom) = crop
        if (!area.contains(crop)) return
        val firstX = floor((left - area.left) * columns / area.width).toInt()
        val firstY = floor((top - area.top) * rows / area.height).toInt()
        val endX = ceil((right - area.left) * columns / area.width).toInt().coerceAtMost(columns)
        val endY = ceil((bottom - area.top) * rows / area.height).toInt().coerceAtMost(rows)
        for (y in firstY until endY) for (x in firstX until endX) {
            sample(y * columns + x, maxOf(left, area.left + x.toFloat() * area.width / columns),
                maxOf(top, area.top + y.toFloat() * area.height / rows),
                minOf(right, area.left + (x + 1f) * area.width / columns),
                minOf(bottom, area.top + (y + 1f) * area.height / rows))
        }
    }
}

internal data class HomeWallpaperRange(val darkest: Int, val brightest: Int = darkest)

/**
 * Solves chrome from retained extrema in wallpaper coordinates. Allocates sample
 * ranges after crop or palette changes and leaves unverified crops to solid chrome.
 */
internal class HomeChromeSamples(
    private val area: HomeCrop,
    private val displayHeight: Int,
    private val dim: GlassDim,
    private val bounds: HomeWallpaperBounds,
) {
    fun samples(crop: HomeCrop): List<HomeWallpaperRange> = buildList {
        bounds.visit(area, crop) { index, _, top, _, bottom ->
            val range = bounds.dimmed(index, top, bottom, displayHeight, dim)
            // Bitmap filtering and the dim composite can round independently.
            add(HomeWallpaperRange(GlassContrast.shiftChannels(range.darkest, -2),
                GlassContrast.shiftChannels(range.brightest, 2)))
        }
    }

    /** Supplies the same solver and rim region for frost and warped pixels. */
    fun chromeTone(crop: HomeCrop, preferred: Int, tint: Int, fallback: Int): HomeGlassPolicy.ChromeTone? {
        val samples = samples(crop)
        if (samples.isEmpty()) return null
        val rim = HomeCrop(crop.left, crop.top, crop.left + crop.width * .35f, crop.top + crop.height * .25f)
        return HomeGlassPolicy.chrome(samples, preferred, tint, fallback, samples(rim))
    }
}

/** Immutable bounds for the displayed sharp wallpaper and its aligned frost. Invalid crops return no samples. */
internal class HomeWallpaperMap(
    val width: Int,
    val height: Int,
    private val dim: GlassDim,
    private val sharpBounds: HomeWallpaperBounds,
    frostBounds: HomeWallpaperBounds,
) {
    private val area = HomeCrop(0f, 0f, width.toFloat(), height.toFloat())
    val chrome = HomeChromeSamples(area, height, dim, frostBounds)

    fun textSamples(crop: HomeCrop, target: Double, feather: HomeTextFeather) = buildList {
        sharpBounds.visit(area, crop) { index, left, top, right, bottom ->
            val range = sharpBounds.dimmed(index, top, bottom, height, dim)
            add(HomeGlassPolicy.TextSample(range.darkest, target,
                feather.minimumWeight(HomeCrop(left, top, right, bottom)), range.brightest))
        }
    }
}

internal fun HomeCrop.contains(crop: HomeCrop): Boolean =
    crop.width > 0f && crop.height > 0f && crop.left >= left && crop.top >= top &&
        crop.right <= right && crop.bottom <= bottom

private fun HomeWallpaperBounds.dimmed(index: Int, top: Float, bottom: Float, height: Int, dim: GlassDim): HomeWallpaperRange {
    val startDim = dim.alphaAt(top / height)
    val endDim = dim.alphaAt(bottom / height)
    val middleDim = dim.alphaAt(.5f.coerceIn(top / height, bottom / height))
    return HomeWallpaperRange(
        GlassContrast.over(HomeGlassPolicy.black,
            maxOf(startDim, endDim, middleDim) + 1.0 / 255, darkest[index]),
        GlassContrast.over(HomeGlassPolicy.black,
            minOf(startDim, endDim, middleDim) - 1.0 / 255, brightest[index]),
    )
}
