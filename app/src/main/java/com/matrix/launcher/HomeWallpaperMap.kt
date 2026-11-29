package com.matrix.launcher

import kotlin.math.ceil
import kotlin.math.floor

/** Layout in pixels relative to the wallpaper, including space outside the visible viewport. */
internal data class HomeCrop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Per-channel limits include every source texel that can contribute to a filtered cell. */
internal class HomeWallpaperBounds private constructor(val darkest: IntArray, val brightest: IntArray) {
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
            return HomeWallpaperBounds(darkest, brightest)
        }
    }
}

internal data class HomeWallpaperRange(val darkest: Int, val brightest: Int = darkest)

/** Small, immutable bounds of the displayed wallpaper and its aligned frost. */
internal class HomeWallpaperMap(
    private val columns: Int,
    private val rows: Int,
    val width: Int,
    val height: Int,
    private val dim: GlassDim,
    private val sharpBounds: HomeWallpaperBounds,
    private val frostBounds: HomeWallpaperBounds,
) {
    fun chromeSamples(crop: HomeCrop): List<HomeWallpaperRange> = buildList {
        visit(crop) { index, _, top, _, bottom ->
            val range = dimmed(frostBounds, index, top, bottom)
            // Bitmap filtering and the dim composite can round independently.
            add(HomeWallpaperRange(GlassContrast.shiftChannels(range.darkest, -2),
                GlassContrast.shiftChannels(range.brightest, 2)))
        }
    }

    fun textSamples(crop: HomeCrop, target: Double, feather: HomeTextFeather) = buildList {
        visit(crop) { index, left, top, right, bottom ->
            val range = dimmed(sharpBounds, index, top, bottom)
            add(HomeGlassPolicy.TextSample(range.darkest, target,
                feather.minimumWeight(HomeCrop(left, top, right, bottom)), range.brightest))
        }
    }

    private fun dimmed(bounds: HomeWallpaperBounds, index: Int, top: Float, bottom: Float): HomeWallpaperRange {
        val startDim = dim.alphaAt(top / height)
        val endDim = dim.alphaAt(bottom / height)
        val middleDim = dim.alphaAt(.5f.coerceIn(top / height, bottom / height))
        return HomeWallpaperRange(
            GlassContrast.over(HomeGlassPolicy.black,
                maxOf(startDim, endDim, middleDim) + 1.0 / 255, bounds.darkest[index]),
            GlassContrast.over(HomeGlassPolicy.black,
                minOf(startDim, endDim, middleDim) - 1.0 / 255, bounds.brightest[index]),
        )
    }

    private inline fun visit(crop: HomeCrop, sample: (Int, Float, Float, Float, Float) -> Unit) {
        val (left, top, right, bottom) = crop
        if (left < 0f || top < 0f || right > width || bottom > height) return
        if (!(right > left && bottom > top)) return
        val firstX = floor(left * columns / width).toInt()
        val firstY = floor(top * rows / height).toInt()
        val endX = ceil(right * columns / width).toInt().coerceAtMost(columns)
        val endY = ceil(bottom * rows / height).toInt().coerceAtMost(rows)
        for (y in firstY until endY) for (x in firstX until endX) {
            sample(y * columns + x, maxOf(left, x.toFloat() * width / columns),
                maxOf(top, y.toFloat() * height / rows), minOf(right, (x + 1f) * width / columns),
                minOf(bottom, (y + 1f) * height / rows))
        }
    }
}
