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

/** Shared sRGB contrast and compositing math, with one process-wide luminance lookup. */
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

    fun onBase(color: Int, base: Int): Int =
        if (color ushr 24 == 255) color else over(color, (color ushr 24) / 255.0, base)

    fun shiftChannels(color: Int, offset: Int): Int {
        fun channel(shift: Int) = ((color ushr shift and 255) + offset).coerceIn(0, 255) shl shift
        return HomeGlassPolicy.black or channel(16) or channel(8) or channel(0)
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
        val black = 0xff000000.toInt()
        val white = -1
        for (step in (minimum * 1000).roundToInt()..1000) {
            val alpha = step / 1000.0
            val tintedBlack = over(tint, tintAlpha, over(base, alpha, black))
            val tintedWhite = over(tint, tintAlpha, over(base, alpha, white))
            if (ratio(foreground, tintedBlack) >= target &&
                ratio(foreground, tintedWhite) >= target &&
                ratio(foreground, over(black, highlightAlpha, tintedBlack)) >= target &&
                ratio(foreground, over(white, highlightAlpha, tintedBlack)) >= target &&
                ratio(foreground, over(black, highlightAlpha, tintedWhite)) >= target &&
                ratio(foreground, over(white, highlightAlpha, tintedWhite)) >= target) {
                return GlassScrim(base, alpha, tintAlpha, highlightAlpha)
            }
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

internal const val artworkPrimaryAlpha = 84
internal const val artworkSecondaryAlpha = 65
internal const val artworkEdgeAlpha = 30

private val artworkLobeAlphas = intArrayOf(artworkPrimaryAlpha, artworkSecondaryAlpha, artworkEdgeAlpha)

internal fun artworkBackdropLimit(base: Int, extreme: Int): Int =
    listOf(artworkPrimaryAlpha, artworkSecondaryAlpha, artworkEdgeAlpha).fold(base) { pixel, alpha ->
        GlassContrast.over(extreme, (alpha + 1) / 255.0, pixel)
    }

/** Tight per-channel [darkest, brightest] bounds across BackdropTextures lobes for [palette] over [base]. */
internal fun artworkBackdropBounds(base: Int, palette: ArtworkPalette): Pair<Int, Int> {
    fun bound(channel: Int, pickMax: Boolean): Int {
        var cur = base ushr channel and 255
        val p = palette.primary ushr channel and 255
        val s = palette.secondary ushr channel and 255
        val ext = if (pickMax) maxOf(cur, p, s) else minOf(cur, p, s)
        for (alpha in artworkLobeAlphas) {
            val a = (alpha + 1) / 255.0
            if ((pickMax && ext > cur) || (!pickMax && ext < cur)) {
                cur = (ext * a + cur * (1.0 - a)).roundToInt().coerceIn(0, 255)
            }
        }
        return cur
    }
    fun pack(pickMax: Boolean) = 0xff000000.toInt() or
        (bound(16, pickMax) shl 16) or (bound(8, pickMax) shl 8) or bound(0, pickMax)
    return pack(pickMax = false) to pack(pickMax = true)
}

/**
 * Solves Home chrome and text colors from measured bounds off the draw path. Uses
 * small color candidates and returns a solid pair when chrome bounds are unavailable.
 */
internal object HomeGlassPolicy {
    const val black = 0xff000000.toInt()
    const val white = -1
    const val glyphAlpha = .96f
    const val tintAlpha = .08
    const val toolbarTintAlpha = .18
    const val dockTintAlpha = .30f
    const val rimAlpha = .18f
    data class ChromeTone(val foreground: Int, val focusedGlyph: Int, val fill: Int, val fillAlpha: Double, val rim: Int)

    fun neutralTint(themeColor: Int): Int {
        val red = themeColor ushr 16 and 255
        val green = themeColor ushr 8 and 255
        val blue = themeColor and 255
        val gray = (.2126 * red + .7152 * green + .0722 * blue).roundToInt()
        return black or (gray shl 16) or (gray shl 8) or gray
    }

    data class SolidTone(val foreground: Int, val fill: Int)

    fun badge(preferred: Int, panel: Int, homeBase: Int): SolidTone {
        val fill = GlassContrast.onBase(panel, homeBase)
        val foreground = GlassContrast.onBase(preferred, fill)
        return SolidTone(if (GlassContrast.ratio(foreground, fill) >= GlassContrast.text) foreground
            else GlassContrast.contrastingBase(fill), fill)
    }

    private fun controlsPass(foreground: Int, darkest: Int, brightest: Int): Boolean {
        val text = GlassContrast.luminance(foreground) + .05
        val lightText = text >= (GlassContrast.luminance(brightest) + .05) * GlassContrast.text
        val darkText = GlassContrast.luminance(darkest) + .05 >= text * GlassContrast.text
        if (!lightText && !darkText) return false

        // Each composite is monotonic per channel. Compare the adverse bounds of
        // the face and glyph independently, including a byte for paint rounding.
        val face = GlassContrast.over(foreground, matrixButtonFaceAlpha.toDouble(),
            if (lightText) brightest else darkest)
        val glyphFace = GlassContrast.over(foreground, matrixButtonFaceAlpha.toDouble(),
            if (lightText) darkest else brightest)
        val glyph = GlassContrast.over(foreground, glyphAlpha.toDouble(), glyphFace)
        val direction = if (lightText) 1 else -1
        val faceLimit = GlassContrast.luminance(GlassContrast.shiftChannels(face, direction)) + .05
        val glyphLimit = GlassContrast.luminance(GlassContrast.shiftChannels(glyph, -2 * direction)) + .05
        return if (lightText) glyphLimit >= faceLimit * GlassContrast.largeTextAndBoundary
            else faceLimit >= glyphLimit * GlassContrast.largeTextAndBoundary
    }

    fun chrome(samples: List<HomeWallpaperRange>, preferred: Int, tint: Int, fallback: Int,
               rimSamples: List<HomeWallpaperRange> = samples, tintStrength: Double = tintAlpha): ChromeTone {
        val candidates = intArrayOf(GlassContrast.onBase(preferred, fallback), white, black)
        if (samples.isEmpty()) {
            val foreground = candidates.firstOrNull { controlsPass(it, fallback, fallback) }
            if (foreground != null) return ChromeTone(foreground, GlassContrast.contrastingBase(foreground),
                fallback, 1.0, GlassContrast.contrastingBase(fallback))
            val neutral = GlassContrast.contrastingBase(fallback)
            val solid = GlassContrast.contrastingBase(neutral)
            return ChromeTone(neutral, solid, solid, 1.0, neutral)
        }
        fun fill(base: Int, opacity: Double): Pair<Int, Double> {
            val alpha = tintStrength + opacity * (1 - tintStrength)
            val rgb = GlassContrast.over(tint, tintStrength / alpha, base)
            return rgb to (alpha * 255).roundToInt() / 255.0
        }
        fun passes(foreground: Int, base: Int, opacity: Double): Boolean {
            val (rgb, alpha) = fill(base, opacity)
            val rounding = if (alpha < 1.0) 1 else 0
            var lighter: Boolean? = null
            return samples.all {
                val darkest = GlassContrast.shiftChannels(GlassContrast.over(rgb, alpha, it.darkest), -rounding)
                val brightest = GlassContrast.shiftChannels(GlassContrast.over(rgb, alpha, it.brightest), rounding)
                // Keep one side of the foreground across cells and their shared filter edges.
                val lightText = GlassContrast.luminance(foreground) > GlassContrast.luminance(brightest)
                if (lighter == null) lighter = lightText
                lighter == lightText && controlsPass(foreground, darkest, brightest)
            }
        }
        fun tone(foreground: Int, base: Int, opacity: Double): ChromeTone {
            val (rgb, alpha) = fill(base, opacity)
            var light = 0.0
            var dark = 0.0
            for (sample in rimSamples) {
                // The clipped perimeter lies outside the inset controls and labels.
                val panel = GlassContrast.over(rgb, alpha, GlassContrast.over(sample.brightest, .5, sample.darkest))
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

    data class TextSample(val pixel: Int, val target: Double, val brightest: Int = pixel)
    data class TextTone(val foreground: Int, val backdrop: Int = black, val opacity: Double = 0.0)

    fun textFallback(preferred: Int, homeBase: Int, target: Double): TextTone {
        val foreground = GlassContrast.onBase(preferred, homeBase).let {
            if (preferred ushr 24 != 255 && it == homeBase) GlassContrast.contrastingBase(homeBase) else it
        }
        val base = GlassContrast.contrastingBase(foreground)
        val tone = TextTone(foreground, base, 1.0)
        val unknown = listOf(TextSample(black, target, white))
        if (!textPasses(unknown, tone)) {
            return if (GlassContrast.ratio(foreground, base) >= target) tone
                else TextTone(GlassContrast.contrastingBase(base), base, 1.0)
        }
        return tone.copy(opacity = GlassContrast.minimumOpacity(0.0) { textPasses(unknown, tone.copy(opacity = it)) })
    }

    fun textOnBase(foreground: Int, base: Int, target: Double): TextTone? =
        TextTone(foreground).takeIf { foreground ushr 24 == 255 && GlassContrast.ratio(foreground, base) >= target }

    fun text(samples: List<TextSample>, preferred: Int, fixedForeground: Boolean = false): TextTone {
        fun fallback() = textFallback(preferred, black, samples.maxOfOrNull { it.target } ?: GlassContrast.text)
        if (samples.isEmpty()) return fallback()
        val candidates = if (fixedForeground) intArrayOf(preferred) else intArrayOf(preferred, white, black)
        for (foreground in candidates) {
            val plain = TextTone(foreground)
            if (textPasses(samples, plain)) return plain
        }
        val adjusted = if (fixedForeground) candidates else intArrayOf(white, black)
        return adjusted.toList().mapNotNull { foreground ->
            val tone = TextTone(foreground, GlassContrast.contrastingBase(foreground), 1.0)
            if (!textPasses(samples, tone)) return@mapNotNull null
            val opacity = GlassContrast.minimumOpacity(0.0) { textPasses(samples, tone.copy(opacity = it)) }
            tone.copy(opacity = opacity).takeIf { textPasses(samples, it) }
        }.minByOrNull { it.opacity } ?: fallback()
    }

    fun textPasses(samples: List<TextSample>, tone: TextTone): Boolean {
        if (samples.isEmpty() || tone.foreground ushr 24 != 255) return false
        val foreground = GlassContrast.luminance(tone.foreground)
        // Reserve two alpha steps for quantization of the shader and final composite.
        val alpha = (tone.opacity - 2.0 / 255).coerceAtLeast(0.0)
        return samples.all { sample ->
            val dark = GlassContrast.over(tone.backdrop, alpha, sample.pixel)
            val light = GlassContrast.over(tone.backdrop, alpha, sample.brightest)
            // The luminance interval must pass on the same side of the foreground.
            val darkSidePasses = (tone.opacity == 0.0 || tone.backdrop == black) &&
                foreground + .05 >= (GlassContrast.luminance(light) + .05) * sample.target
            val lightSidePasses = (tone.opacity == 0.0 || tone.backdrop == white) &&
                GlassContrast.luminance(dark) + .05 >= (foreground + .05) * sample.target
            darkSidePasses || lightSidePasses
        }
    }
}

/** A full-strength text region with a transparent edge on each axis. */
internal class HomeTextFeather private constructor(val bounds: HomeCrop, private val x: Float, private val y: Float) {
    private fun stops(edge: Float): FloatArray {
        val clamped = edge.coerceIn(0f, 0.45f)
        return floatArrayOf(0f, clamped, 1f - clamped, 1f)
    }

    fun horizontalStops() = stops(if (bounds.width > 0f) x / bounds.width else 0f)
    fun verticalStops() = stops(if (bounds.height > 0f) y / bounds.height else 0f)

    companion object {
        fun textBand(text: HomeCrop, density: Float) = around(text, 18 * density, 14 * density)
        fun captionBand(band: HomeCrop, density: Float) = around(band, 12 * density, 8 * density)

        /** Keeps feathered margins inside a clipped container such as a card caption slot. */
        fun insetBand(band: HomeCrop, x: Float, y: Float) =
            HomeTextFeather(band, x.coerceAtMost(band.width * 0.45f), y.coerceAtMost(band.height * 0.45f))

        private fun around(text: HomeCrop, x: Float, y: Float) =
            HomeTextFeather(HomeCrop(text.left - x, text.top - y, text.right + x, text.bottom + y), x, y)
    }
}

internal data class HomeTextLayout(val bands: List<HomeCrop>)

internal data class HomeTextSolution(val layout: HomeTextLayout, val tone: HomeGlassPolicy.TextTone)

internal fun homeTextTone(layout: HomeTextLayout?, solution: HomeTextSolution?, fallback: HomeGlassPolicy.TextTone) =
    solution?.takeIf { it.layout == layout }?.tone ?: fallback
