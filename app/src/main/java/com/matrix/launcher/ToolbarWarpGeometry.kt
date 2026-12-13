package com.matrix.launcher

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sign
import kotlin.math.sqrt

/** A fresh identity for every frost publication, including reuse of the same wallpaper key. */
internal class HomeFrostPublication(val key: GlassSourceKey)

/** Identity for one preparation. UI state such as focus and scroll is outside this key. */
internal data class ToolbarWarpRequest(
    val publication: HomeFrostPublication,
    val crop: HomeCrop,
    val cornerPx: Float,
    val backend: ToolbarWarpBackend,
) {
    val source get() = publication.key
}

/**
 * Rounded lens geometry shared by both rasterizers. Allocate once per request.
 * The inward displacement fades to exactly zero beyond the rim band. Invalid
 * geometry leaves the existing frost eligible for independent verification.
 */
internal class ToolbarWarpGeometry private constructor(
    val request: ToolbarWarpRequest,
    val width: Int,
    val height: Int,
    val radius: Float,
    val rim: Float,
    val strength: Float,
) {
    val crop get() = request.crop
    val frostX = request.source.width.toFloat() / request.source.displayWidth
    val frostY = request.source.height.toFloat() / request.source.displayHeight
    val pixelWidth = crop.width / width
    val pixelHeight = crop.height / height

    /** Samples pixel centers into the caller's reusable output row. */
    inline fun sampleRow(y: Int, row: IntArray, read: (Float, Float) -> Int) {
        val dy = (y + .5f) * pixelHeight
        for (x in row.indices) row[x] = sample((x + .5f) * pixelWidth, dy, read)
    }

    /** Maps a panel-local point back to the held wallpaper in display pixels, without allocating. */
    inline fun sample(x: Float, y: Float, read: (Float, Float) -> Int): Int {
        val localX = x - crop.width * .5f
        val localY = y - crop.height * .5f
        val qx = abs(localX) - (crop.width * .5f - radius)
        val qy = abs(localY) - (crop.height * .5f - radius)
        val ax = qx.coerceAtLeast(0f)
        val ay = qy.coerceAtLeast(0f)
        val length = sqrt(ax * ax + ay * ay)
        val distance = length + minOf(maxOf(qx, qy), 0f) - radius
        val weight = (1f + distance / rim).coerceIn(0f, 1f)
        if (weight == 0f) return read(crop.left + x, crop.top + y)

        // Outside the inner rectangle the normal is radial. Inside it the nearest side wins.
        val nx = if (length > 0f) ax / length else if (qx >= qy) 1f else 0f
        val ny = if (length > 0f) ay / length else if (qy > qx) 1f else 0f
        val shift = strength * weight * weight
        return read(crop.left + x - nx * sign(localX) * shift,
            crop.top + y - ny * sign(localY) * shift)
    }

    companion object {
        const val maxPixels = 65_536

        /** Rejects out-of-source geometry so the caller can keep unwarped frost. */
        fun create(request: ToolbarWarpRequest): ToolbarWarpGeometry? {
            val key = request.source
            val crop = request.crop
            val display = HomeCrop(0f, 0f, key.displayWidth.toFloat(), key.displayHeight.toFloat())
            if (key.width <= 0 || key.height <= 0 || !display.contains(crop) ||
                !key.density.isFinite() || key.density <= 0f ||
                !request.cornerPx.isFinite() || request.cornerPx < 0f) return null
            val width = ceil(crop.width * key.width / key.displayWidth).toInt().coerceAtLeast(1)
            val height = ceil(crop.height * key.height / key.displayHeight).toInt().coerceAtLeast(1)
            val scale = sqrt(maxPixels.toDouble() / (width.toLong() * height)).coerceAtMost(1.0)
            val boundedWidth = (width * scale).toInt().coerceIn(1, maxPixels)
            val boundedHeight = (height * scale).toInt().coerceIn(1, maxPixels / boundedWidth)
            val halfShortSide = minOf(crop.width, crop.height) * .5f
            val rim = minOf(16f * key.density, halfShortSide * .8f)
            if (rim <= 0f) return null
            return ToolbarWarpGeometry(request, boundedWidth, boundedHeight,
                minOf(request.cornerPx, halfShortSide), rim, minOf(10f * key.density, rim * .625f))
        }
    }
}
