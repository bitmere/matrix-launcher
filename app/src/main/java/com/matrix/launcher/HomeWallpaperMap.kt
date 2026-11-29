package com.matrix.launcher

import kotlin.math.ceil
import kotlin.math.floor

/** Layout in pixels relative to the wallpaper, including space outside the visible viewport. */
internal data class HomeCrop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Small, immutable samples of the displayed wallpaper and its aligned frost. */
internal class HomeWallpaperMap(
    sharp: IntArray,
    frost: IntArray,
    private val columns: Int,
    private val rows: Int,
    val width: Int,
    val height: Int,
    private val dim: GlassDim,
) {
    private val sharpDimmed = dimPixels(sharp)
    private val frostDimmed = dimPixels(frost)

    private fun dimPixels(pixels: IntArray) = IntArray(pixels.size) { i ->
        val y = (i / columns + .5f) / rows
        GlassContrast.over(HomeGlassPolicy.black, dim.alphaAt(y), pixels[i])
    }

    fun sample(crop: HomeCrop, path: HeaderTreatment): IntArray = buildList {
        visit(crop) { index, _, _ ->
            add(when (path) {
                HeaderTreatment.FROST -> frostDimmed[index]
                HeaderTreatment.LIVE -> GlassContrast.over(frostDimmed[index], HomeGlassPolicy.liveOpacity.toDouble(),
                    sharpDimmed[index])
                HeaderTreatment.SOLID -> sharpDimmed[index]
            })
        }
    }.toIntArray()

    fun textSamples(crop: HomeCrop, target: Double, feather: HomeTextFeather) = buildList {
        visit(crop) { index, x, y -> add(HomeGlassPolicy.TextSample(sharpDimmed[index], target, feather.weight(x, y))) }
    }

    private inline fun visit(crop: HomeCrop, sample: (Int, Float, Float) -> Unit) {
        val left = crop.left.coerceAtLeast(0f)
        val top = crop.top.coerceAtLeast(0f)
        val right = crop.right.coerceAtMost(width.toFloat())
        val bottom = crop.bottom.coerceAtMost(height.toFloat())
        if (right <= left || bottom <= top) return
        val firstX = floor(left * columns / width).toInt()
        val firstY = floor(top * rows / height).toInt()
        val endX = ceil(right * columns / width).toInt().coerceAtMost(columns)
        val endY = ceil(bottom * rows / height).toInt().coerceAtMost(rows)
        for (y in firstY until endY) for (x in firstX until endX) {
            sample(y * columns + x, ((x + .5f) * width / columns).coerceIn(left, right),
                ((y + .5f) * height / rows).coerceIn(top, bottom))
        }
    }
}
