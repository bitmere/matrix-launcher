package com.matrix.launcher

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/**
 * Shared glass geometry and dialog paint roles. Builds only color stops and a brush
 * when the dialog palette changes. Unknown contrast uses the solver's opaque pair.
 */
internal object MatrixGlass {
    enum class Role { Toolbar, NowPlaying }
    val blurRadius = 18.dp // Never exceed 24dp; raising this requires device measurement. Used by dialog blur-behind.
    val edgeWidth = .5.dp
    val toolbarCorner = 34.dp
    data class Material(val edgeLight: Brush, val scrim: GlassScrim, val fillStops: List<Color>)
    fun panelMaterial(analysis: WallpaperAnalysis, foreground: Color): Material {
        val light = analysis.luminance.toFloat().coerceIn(0f, 1f)
        val scrim = GlassContrast.scrim(foreground.toArgb(), analysis.tint, .12, .15, .62 + .08 * light)
        // Collapse base + tint into one translucent fill with equivalent source-over composition.
        val alpha = scrim.tintAlpha + scrim.alpha * (1 - scrim.tintAlpha)
        val mix = if (alpha == 0.0) 0.0 else scrim.tintAlpha / alpha
        val fill = Color(GlassContrast.over(analysis.tint, mix, scrim.base)).copy(alpha = alpha.toFloat())
        val scrimRim = if (GlassContrast.luminance(foreground.toArgb()) > .179) {
            Color(GlassContrast.over(HomeGlassPolicy.white, .55, analysis.tint))
        } else Color(analysis.tint)
        // Top-lit directional hairline Fresnel edge instead of a uniform flat outline.
        val peak = (scrim.highlightAlpha * 1.4).coerceAtMost(0.28).toFloat()
        val edge = Brush.linearGradient(
            0f to scrimRim.copy(alpha = peak),
            .32f to scrimRim.copy(alpha = peak * .28f),
            .55f to scrimRim.copy(alpha = .03f),
            1f to scrimRim.copy(alpha = peak * .48f),
        )
        val litAlpha = alpha + scrim.highlightAlpha * (1 - alpha)
        val litMix = if (litAlpha == 0.0) 0.0 else scrim.highlightAlpha / litAlpha
        val lit = Color(GlassContrast.over(analysis.tint, litMix, fill.toArgb())).copy(alpha = litAlpha.toFloat())
        return Material(edge, scrim, listOf(lit, fill, fill))
    }
}
