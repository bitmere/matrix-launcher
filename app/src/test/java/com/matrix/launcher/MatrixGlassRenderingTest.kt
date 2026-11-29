package com.matrix.launcher

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.lang.reflect.Proxy

/** Uses the production Compose clip with a JVM raster canvas. Android Canvas, bitmaps and Haze need a device. */
class MatrixGlassRenderingTest {
    private val windowWidth = 14
    private val windowHeight = 9
    private val left = 3
    private val top = 2
    private val width = 6
    private val height = 2
    private val home = Color(20, 20, 20)
    private val rows = Color(170, 30, 45)
    private val solid = Color(40, 50, 60)
    private val wallpaperLeft = Color(60, 220, 80)
    private val wallpaperRight = Color(225, 200, 40)

    @Test fun jvmRasterStaticFrostLeavesPopulatedAndEmptyHomeVisible() {
        for (populated in listOf(true, false)) {
            assertPixels(MatrixMaterialQuality.STATIC, populated, frostReady = true, expectFrost = true)
        }
    }

    @Test fun jvmRasterFullToStaticFallbackClipsTheNewFrostDraw() {
        val full = MatrixCapabilities.decide(safeMode = false, lowRam = false, sdkInt = 32, measuredGpu = true)
        val fallback = MatrixCapabilities.decide(safeMode = false, lowRam = false, sdkInt = 32, measuredGpu = false)
        assertPixels(full.material, populated = true, frostReady = true, expectLive = true)
        assertPixels(fallback.material, populated = true, frostReady = true, expectFrost = true)
    }

    @Test fun jvmRasterQualifiedApi31StillUsesClippedFrost() {
        assertPixels(MatrixMaterialQuality.FULL, populated = true, frostReady = true, expectFrost = true, sdkInt = 31)
    }

    @Test fun jvmRasterCheapAndMissingWallpaperFillOnlyTheSurface() {
        assertPixels(MatrixMaterialQuality.CHEAP, populated = true, frostReady = true)
        for (tier in listOf(MatrixMaterialQuality.STATIC, MatrixMaterialQuality.FULL)) {
            assertPixels(tier, populated = true, frostReady = false)
        }
    }

    @Test fun nowPlayingAndFavoritesUseCachedFrostOnQualifiedFullDevices() {
        assertEquals(HeaderTreatment.FROST, homeFrostTreatment(MatrixMaterialQuality.FULL, wallpaperReady = true))
        assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(MatrixMaterialQuality.FULL, wallpaperReady = false))
        assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(MatrixMaterialQuality.CHEAP, wallpaperReady = true))
    }

    private fun assertPixels(
        tier: MatrixMaterialQuality, populated: Boolean, frostReady: Boolean,
        expectFrost: Boolean = false, expectLive: Boolean = false, sdkInt: Int = 32
    ) {
        val image = BufferedImage(windowWidth, windowHeight, BufferedImage.TYPE_INT_ARGB)
        var graphics = image.createGraphics()
        val stack = ArrayDeque<Graphics2D>()
        fun paint(color: Color, x: Int, y: Int, w: Int, h: Int) {
            graphics.color = color
            graphics.fillRect(x, y, w, h)
        }
        val rowsStart = top + height + 1
        paint(home, 0, 0, windowWidth, windowHeight)
        if (populated) paint(rows, 0, rowsStart, windowWidth, windowHeight - rowsStart)
        graphics.translate(left, top)
        val canvas = Proxy.newProxyInstance(Canvas::class.java.classLoader, arrayOf(Canvas::class.java)) { _, method, args ->
            when (method.name.substringBefore('-')) {
                "save" -> { stack.addLast(graphics); graphics = graphics.create() as Graphics2D }
                "restore" -> { graphics.dispose(); graphics = stack.removeLast() }
                "clipRect" -> {
                    val (l, t, r, b) = args.take(4).map { it as Float }
                    graphics.clip(Rectangle2D.Float(l, t, r - l, b - t))
                }
                else -> error("Unexpected canvas operation ${method.name}")
            }
            null
        } as Canvas

        try {
            val path = headerTreatment(tier, active = true, sdkInt = sdkInt, wallpaperReady = frostReady)
            val live = path == HeaderTreatment.LIVE
            assertEquals(expectLive, live)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(width.toFloat(), height.toFloat())) {
                if (path == HeaderTreatment.SOLID) paint(solid, 0, 0, width, height)
                drawHomeFrost(path, frostReady) {
                    // Match the oversized window-relative destination used by the production bitmap draw.
                    val split = windowWidth / 2
                    paint(wallpaperLeft, -left, -top, split, windowHeight)
                    paint(wallpaperRight, split - left, -top, windowWidth - split, windowHeight)
                }
            }
            for (y in 0 until windowHeight) for (x in 0 until windowWidth) {
                val inside = x in left until left + width && y in top until top + height
                val expected = when {
                    inside && expectFrost -> if (x < windowWidth / 2) wallpaperLeft else wallpaperRight
                    inside && !expectLive -> solid
                    populated && y >= rowsStart -> rows
                    else -> home
                }
                assertEquals("$tier at ($x, $y)", expected.rgb, image.getRGB(x, y))
            }
        } finally {
            graphics.dispose()
            stack.forEach { it.dispose() }
        }
    }
}
