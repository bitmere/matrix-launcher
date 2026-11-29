package com.matrix.launcher

import kotlin.math.abs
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
    private val linear = DoubleArray(256) {
        val c = it / 255.0
        if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
    }

    fun luminance(rgb: Int) = .2126 * linear[rgb ushr 16 and 255] +
        .7152 * linear[rgb ushr 8 and 255] + .0722 * linear[rgb and 255]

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
    private val topByte = (top * 255).toInt()
    private val middleByte = (middle * 255).toInt()
    private val bottomByte = (bottom * 255).toInt()
    val stops get() = intArrayOf(topByte shl 24, middleByte shl 24, bottomByte shl 24)

    fun alphaAt(windowFraction: Float): Double {
        val y = windowFraction.coerceIn(0f, 1f) * 2.0
        val alpha = if (y <= 1.0) topByte + (middleByte - topByte) * y
            else middleByte + (bottomByte - middleByte) * (y - 1.0)
        return alpha / 255.0
    }
}

internal const val matrixButtonFaceAlpha = .12f

internal object HomeGlassPolicy {
    const val black = 0xff000000.toInt()
    const val white = -1
    const val liveOpacity = .42f
    const val glyphAlpha = .96f
    const val tintAlpha = .08
    const val rimAlpha = .18f
    data class ChromeTone(val foreground: Int, val focusedGlyph: Int, val fill: Int, val fillAlpha: Double, val rim: Int)

    fun neutralTint(themeColor: Int): Int {
        val red = themeColor ushr 16 and 255
        val green = themeColor ushr 8 and 255
        val blue = themeColor and 255
        val gray = (.2126 * red + .7152 * green + .0722 * blue).roundToInt()
        return black or (gray shl 16) or (gray shl 8) or gray
    }

    fun opaqueForeground(preferred: Int, panel: Int): Int =
        if (GlassContrast.ratio(preferred, panel) >= GlassContrast.text) preferred else GlassContrast.contrastingBase(panel)

    private fun controlsPass(foreground: Int, panel: Int): Boolean {
        if (GlassContrast.ratio(foreground, panel) < GlassContrast.text) return false
        val face = GlassContrast.over(foreground, matrixButtonFaceAlpha.toDouble(), panel)
        val glyph = GlassContrast.over(foreground, glyphAlpha.toDouble(), face)
        return GlassContrast.ratio(glyph, face) >= GlassContrast.largeTextAndBoundary
    }

    fun chrome(samples: IntArray, preferred: Int, tint: Int, fallback: Int, rimSamples: IntArray = samples): ChromeTone {
        val candidates = intArrayOf(preferred, white, black)
        if (samples.isEmpty()) {
            val foreground = candidates.firstOrNull { controlsPass(it, fallback) }
            if (foreground != null) return ChromeTone(foreground, GlassContrast.contrastingBase(foreground),
                fallback, 1.0, GlassContrast.contrastingBase(fallback))
            val neutral = GlassContrast.contrastingBase(fallback)
            val solid = GlassContrast.contrastingBase(neutral)
            return ChromeTone(neutral, solid, solid, 1.0, neutral)
        }
        fun fill(base: Int, opacity: Double): Pair<Int, Double> {
            val alpha = tintAlpha + opacity * (1 - tintAlpha)
            val rgb = GlassContrast.over(tint, tintAlpha / alpha, base)
            return rgb to (alpha * 255).roundToInt() / 255.0
        }
        fun passes(foreground: Int, base: Int, opacity: Double): Boolean {
            val (rgb, alpha) = fill(base, opacity)
            return samples.all { controlsPass(foreground, GlassContrast.over(rgb, alpha, it)) }
        }
        fun tone(foreground: Int, base: Int, opacity: Double): ChromeTone {
            val (rgb, alpha) = fill(base, opacity)
            var light = 0.0
            var dark = 0.0
            for (sample in rimSamples) {
                // The clipped perimeter lies outside the inset controls and labels.
                val panel = GlassContrast.over(rgb, alpha, sample)
                light += GlassContrast.ratio(panel, GlassContrast.over(white, rimAlpha.toDouble(), panel))
                dark += GlassContrast.ratio(panel, GlassContrast.over(black, rimAlpha.toDouble(), panel))
            }
            return ChromeTone(foreground, GlassContrast.contrastingBase(foreground), rgb, alpha,
                if (light >= dark) white else black)
        }
        for (foreground in candidates) {
            if (passes(foreground, black, 0.0)) return tone(foreground, black, 0.0)
        }
        val darkening = GlassContrast.minimumOpacity(0.0) { passes(white, black, it) }
        val lightening = GlassContrast.minimumOpacity(0.0) { passes(black, white, it) }
        return if (darkening <= lightening) tone(white, black, darkening) else tone(black, white, lightening)
    }

    data class TextSample(val pixel: Int, val target: Double, val weight: Float)
    data class TextTone(val foreground: Int, val backdrop: Int = black, val opacity: Double = 0.0)

    fun text(samples: List<TextSample>, preferred: Int): TextTone {
        fun passes(foreground: Int, base: Int, opacity: Double) = samples.all { sample ->
            val background = GlassContrast.over(base, opacity * sample.weight, sample.pixel)
            GlassContrast.ratio(foreground, background) >= sample.target
        }
        for (foreground in intArrayOf(preferred, white, black)) {
            if (passes(foreground, black, 0.0)) return TextTone(foreground)
        }
        return listOf(white, black).map { foreground ->
            val base = GlassContrast.contrastingBase(foreground)
            TextTone(foreground, base, GlassContrast.minimumOpacity(0.0) { passes(foreground, base, it) })
        }.minBy { it.opacity }
    }
}

/** Both axes fade from a single peak. The same stops are used for sampling and drawing. */
internal data class HomeTextFeather(val x: Float, val y: Float, val radiusX: Float, val radiusY: Float) {
    fun weight(px: Float, py: Float): Float {
        fun axis(distance: Float) = if (distance <= .5f) 1f - .4f * distance
            else (1.6f * (1f - distance)).coerceAtLeast(0f)
        return axis(abs(px - x) / radiusX) * axis(abs(py - y) / radiusY)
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
