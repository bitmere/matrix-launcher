package com.matrix.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.*
import org.junit.Test

class MatrixGlassThemeTest {
    @Test fun panelMaterialKeepsTranslucentFloorAndWcagTextContrast() {
        val darkAnalysis = WallpaperAnalysis(0xff18202c.toInt(), 0.05)
        val lightAnalysis = WallpaperAnalysis(0xffe0e8f0.toInt(), 0.85)
        for (analysis in listOf(WallpaperAnalysis.Empty, darkAnalysis, lightAnalysis)) {
            for (foreground in listOf(Color.White, Color.Black)) {
                val material = MatrixGlass.panelMaterial(analysis, foreground)
                val scrim = material.scrim
                assertTrue(scrim.alpha >= .62)
                assertTrue(scrim.alpha < .85 || scrim.tintAlpha == 0.0)
                if (scrim.alpha < 1.0) assertEquals(.12, scrim.tintAlpha, .0001)
                val fg = foreground.toArgb()
                for (bg in intArrayOf(HomeGlassPolicy.black, 0xff777777.toInt(), HomeGlassPolicy.white)) {
                    val composite = GlassContrast.over(
                        HomeGlassPolicy.white, scrim.highlightAlpha,
                        GlassContrast.over(analysis.tint, scrim.tintAlpha, GlassContrast.over(scrim.base, scrim.alpha, bg)),
                    )
                    assertTrue(GlassContrast.ratio(fg, composite) >= GlassContrast.text)
                }
            }
        }
    }
}
