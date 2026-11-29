package com.matrix.launcher

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Pure policy: sampled colours describe tint, never a bound on local wallpaper brightness. */
internal data class WallpaperAnalysis(val tint: Int, val luminance: Double) {
    companion object {
        val Empty = from(ArtworkPalette(0xff20242a.toInt(), 0xff20242a.toInt()))
        fun from(palette: ArtworkPalette) = WallpaperAnalysis(palette.primary,
            (GlassContrast.luminance(palette.primary) + GlassContrast.luminance(palette.secondary)) / 2)
    }
}

internal object GlassContrast {
    const val text = 4.5
    const val largeTextAndBoundary = 3.0
    fun luminance(rgb: Int): Double {
        fun linear(shift: Int): Double {
            val c = (rgb ushr shift and 255) / 255.0
            return if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
        }
        return .2126 * linear(16) + .7152 * linear(8) + .0722 * linear(0)
    }
    fun ratio(a: Int, b: Int): Double {
        val x = luminance(a); val y = luminance(b)
        return (max(x, y) + .05) / (min(x, y) + .05)
    }
    fun over(foreground: Int, alpha: Double, background: Int): Int {
        val a = alpha.coerceIn(0.0, 1.0)
        fun channel(shift: Int) = (((foreground ushr shift and 255) * a +
            (background ushr shift and 255) * (1 - a)).roundToInt() shl shift)
        return 0xff000000.toInt() or channel(16) or channel(8) or channel(0)
    }

    fun contrastingBase(foreground: Int) = if (luminance(foreground) > .179) 0xff000000.toInt() else -1

    /** The caller supplies a monotonic contrast check and a passing opaque endpoint. */
    fun minimumOpacity(minimum: Double, passes: (Double) -> Boolean): Double {
        if (passes(minimum)) return minimum
        var low = minimum
        var high = 1.0
        repeat(8) {
            val mid = (low + high) / 2
            if (passes(mid)) high = mid else low = mid
        }
        return high
    }
    /** Includes tint and the strongest highlight. Unknown imagery is bounded by BOTH black and white.
     * Returns an opaque contrasting fill if an imported foreground cannot meet the target with tint.
     * Consumers must use the returned tint/highlight alphas, including the opaque fallback. */
    fun scrim(foreground: Int, tint: Int, tintAlpha: Double, highlightAlpha: Double,
              minimum: Double, target: Double = text): GlassScrim {
        val base = contrastingBase(foreground)
        for (step in (minimum * 1000).roundToInt()..1000) {
            val alpha = step / 1000.0
            fun composite(bg: Int, highlight: Int, edge: Double) = over(highlight, edge, over(tint, tintAlpha, over(base, alpha, bg)))
            val extremes = listOf(0xff000000.toInt(), -1)
            if (extremes.all { bg -> extremes.all { highlight ->
                    listOf(0.0, highlightAlpha).all { edge -> ratio(foreground, composite(bg, highlight, edge)) >= target }
                } })
                return GlassScrim(base, alpha, tintAlpha, highlightAlpha)
        }
        return GlassScrim(base, 1.0, 0.0, 0.0)
    }
}
internal data class GlassScrim(val base: Int, val alpha: Double, val tintAlpha: Double, val highlightAlpha: Double)
internal data class GlassDim(val top: Float = .46f, val middle: Float = .22f, val bottom: Float = .62f) {
    fun minimumThrough(windowFraction: Float): Float =
        top + (middle - top) * (windowFraction * 2f).coerceIn(0f, 1f)
}

internal const val matrixButtonFaceAlpha = .12f

internal object HomeGlassPolicy {
    private val black = 0xff000000.toInt()
    private val navy = 0xff102238.toInt()
    val tint = 0xff8ccaff.toInt()
    const val tintAlpha = .06
    const val frostOpacity = .38f
    const val liveOpacity = .42f
    const val glyphAlpha = .96f
    private const val rimAlpha = .18
    // The no-wallpaper backdrop layers two artwork lobes over black.
    private val artworkMaximum = GlassContrast.over(-1, 65 / 255.0, GlassContrast.over(-1, 84 / 255.0, black))

    fun backdropMaximum(wallpaper: Boolean, dim: Float) =
        if (wallpaper) GlassContrast.over(black, dim.toDouble(), -1) else artworkMaximum

    fun toolbarMaximum(wallpaper: Boolean, dim: Float, path: HeaderTreatment): Int {
        val backdrop = backdropMaximum(wallpaper, dim)
        return when (path) {
            HeaderTreatment.FROST -> GlassContrast.over(-1, frostOpacity.toDouble(), backdrop)
            HeaderTreatment.LIVE -> GlassContrast.over(backdropMaximum(true, GlassDim().middle), liveOpacity.toDouble(), backdrop)
            HeaderTreatment.SOLID -> backdrop
        }
    }

    fun toolbarScrim(foreground: Int, brightest: Int): GlassScrim {
        val neutral = GlassContrast.contrastingBase(foreground)
        val base = if (neutral == black) navy else neutral
        fun meetsContrast(alpha: Double, fill: Int, tintAmount: Double, rim: Double) =
            listOf(black, brightest).all { source ->
                val tinted = GlassContrast.over(tint, tintAmount, GlassContrast.over(fill, alpha, source))
                listOf(tinted, GlassContrast.over(-1, rim, tinted)).all { background ->
                    val face = GlassContrast.over(foreground, matrixButtonFaceAlpha.toDouble(), background)
                    val glyph = GlassContrast.over(foreground, glyphAlpha.toDouble(), face)
                    GlassContrast.ratio(foreground, background) >= GlassContrast.text &&
                        GlassContrast.ratio(glyph, face) >= GlassContrast.largeTextAndBoundary
                }
            }
        if (!meetsContrast(1.0, base, tintAlpha, rimAlpha)) return GlassScrim(neutral, 1.0, 0.0, 0.0)
        val opacity = GlassContrast.minimumOpacity(.22) { meetsContrast(it, base, tintAlpha, rimAlpha) }
        return GlassScrim(base, opacity, tintAlpha, rimAlpha)
    }

    fun textScrim(foreground: Int, brightest: Int, minimum: Double): GlassScrim {
        val base = GlassContrast.contrastingBase(foreground)
        val alpha = GlassContrast.minimumOpacity(minimum) { opacity ->
            GlassContrast.ratio(foreground, GlassContrast.over(base, opacity, black)) >= GlassContrast.text &&
                GlassContrast.ratio(foreground, GlassContrast.over(base, opacity, brightest)) >= GlassContrast.text
        }
        return GlassScrim(base, alpha, 0.0, 0.0)
    }
}
internal data class GlassCrop(val x: Float = .5f, val y: Float = .5f)
internal data class GlassSourceKey(
    val identity: String, val generation: Long, val width: Int, val height: Int,
    val displayWidth: Int, val displayHeight: Int, val density: Float,
    val crop: GlassCrop, val radiusDp: Float, val theme: Int, val dim: GlassDim,
) {
    val sourceRadiusPx get() = radiusDp.coerceIn(0f, 24f) * density * width / displayWidth.coerceAtLeast(1)
}
internal object GlassBudget {
    const val decodedBytes = 1920 * 1080 * 4
    const val decodeScratchBytes = decodedBytes * 2
    const val outputBytes = 4 * 1024 * 1024
    const val maxPixels = 854 * 480
    // Two pixel arrays plus one working bitmap, separate from current/previous outputs.
    const val scratchBytes = maxPixels * 12
    fun size(width: Int, height: Int): Pair<Int, Int> {
        val scale = min(1.0, min(854.0 / width.coerceAtLeast(1), 480.0 / height.coerceAtLeast(1)))
        return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
    }
}
