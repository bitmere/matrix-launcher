package com.matrix.launcher

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.IOException
import java.lang.reflect.Proxy
import androidx.compose.ui.graphics.Color as ComposeColor

/** Exercises the production frame painter with real bitmap pixels on a JVM canvas. */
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
    private val warpedWallpaper = Color(180, 100, 35)
    private val crop = HomeCrop(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + height).toFloat())
    private val area = HomeCrop(0f, 0f, windowWidth.toFloat(), windowHeight.toFloat())
    private val dim = GlassDim(0f, 0f, 0f)
    private val key = GlassSourceKey("wallpaper", 1, windowWidth, windowHeight, windowWidth, windowHeight, 1f,
        GlassCrop(), 18f, HomeGlassPolicy.black, dim)
    private val request = ToolbarWarpRequest(HomeFrostPublication(key), crop, 1f, ToolbarWarpBackend.AGSL)
    private val warpBitmap = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).apply {
        for (y in 0 until height) for (x in 0 until width) setRGB(x, y, warpedWallpaper.rgb)
    }

    @Test fun jvmRasterStaticFrostLeavesPopulatedAndEmptyHomeVisible() {
        for (populated in listOf(true, false)) {
            assertPixels(MatrixMaterialQuality.STATIC, populated, frostReady = true, expectedPath = HeaderTreatment.FROST)
        }
    }

    @Test fun jvmRasterFullToStaticFallbackClipsTheNewFrostDraw() {
        for ((sdk, expected) in listOf(31 to HeaderTreatment.CPU_WARP, 32 to HeaderTreatment.CPU_WARP,
            33 to HeaderTreatment.AGSL_WARP)) {
            val full = MatrixCapabilities.decide(safeMode = false, lowRam = false, sdkInt = sdk, measuredGpu = true)
            val fallback = MatrixCapabilities.decide(safeMode = false, lowRam = false, sdkInt = sdk, measuredGpu = false)
            assertPixels(full.material, populated = true, frostReady = true, warpReady = true, sdkInt = sdk, expectedPath = expected)
            // The bounded CPU lens needs only held frost, so on API 31/32 it still
            // engages after the FULL -> STATIC fallback; AGSL on 33+ still needs FULL.
            val fallbackExpected = if (sdk >= 33) HeaderTreatment.FROST else expected
            assertPixels(fallback.material, populated = true, frostReady = true, warpReady = true, sdkInt = sdk,
                expectedPath = fallbackExpected)
            // Without a warp the fallback still clips verified frost.
            assertPixels(fallback.material, populated = true, frostReady = true, warpReady = false, sdkInt = sdk,
                expectedPath = HeaderTreatment.FROST)
        }
    }

    @Test fun jvmRasterMissingWarpStillUsesClippedFrost() {
        assertPixels(MatrixMaterialQuality.FULL, populated = true, frostReady = true, expectedPath = HeaderTreatment.FROST)
    }

    @Test fun jvmRasterCheapAndMissingWallpaperFillOnlyTheSurface() {
        assertPixels(MatrixMaterialQuality.CHEAP, populated = true, frostReady = true)
        for (tier in listOf(MatrixMaterialQuality.STATIC, MatrixMaterialQuality.FULL)) {
            assertPixels(tier, populated = true, frostReady = false)
        }
    }

    @Test fun unsupportedInBoundsLensPaintsVerifiedFrostAndOutOfBoundsCropPaintsSolid() {
        val unsupported = request.copy(cornerPx = Float.NaN)
        assertNull(ToolbarWarpGeometry.create(unsupported))
        assertMeasuredFrame(unsupported.crop, warp = null, expected = HeaderTreatment.FROST)

        val outside = request.copy(crop = crop.copy(left = -1f))
        assertNull(ToolbarWarpGeometry.create(outside))
        assertMeasuredFrame(outside.crop, warp = null, expected = HeaderTreatment.SOLID)
    }

    @Test fun fenceAcquisitionFailureLeavesVerifiedFrostVisible() = kotlinx.coroutines.runBlocking {
        val geometry = requireNotNull(ToolbarWarpGeometry.create(request))
        val warp = geometry.request.backend.takeIf {
            readbackFenceReady<AutoCloseable>(ReadbackDeadline(toolbarReadbackNanos) { 0L },
                { throw IOException("Could not acquire fence") }, { error("There is no fence to inspect") }) { _, _ ->
                error("There is no fence to wait for")
            }
        }
        assertNull(warp)
        assertMeasuredFrame(request.crop, warp, expected = HeaderTreatment.FROST)
    }

    @Test fun sizeMismatchPaintsAndReportsSolidForVerifiedWarpAndFrost() {
        for (warp in listOf(null, ToolbarWarpBackend.CPU)) {
            assertMeasuredFrame(crop, warp, expected = HeaderTreatment.SOLID, panelWidth = width - 1)
        }
    }

    @Test fun nowPlayingAndFavoritesUseCachedFrostOnQualifiedFullDevices() {
        assertEquals(HeaderTreatment.FROST, homeFrostTreatment(MatrixMaterialQuality.FULL, wallpaperReady = true))
        assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(MatrixMaterialQuality.FULL, wallpaperReady = false))
        assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(MatrixMaterialQuality.CHEAP, wallpaperReady = true))
    }

    private fun assertPixels(
        tier: MatrixMaterialQuality, populated: Boolean, frostReady: Boolean,
        warpReady: Boolean = false, sdkInt: Int = 32, expectedPath: HeaderTreatment = HeaderTreatment.SOLID,
    ) {
        val frost = homeFrostTreatment(tier, frostReady) == HeaderTreatment.FROST
        val warp = toolbarWarpBackend(tier, sdkInt).takeIf { warpReady && frost }
        val path = homeChromeTreatment(warp, frost)
        assertEquals(expectedPath, path)
        val fill = if (path == HeaderTreatment.SOLID) solid else Color(0, 0, 0, 0)
        assertPixels(path, frostReady, fill, frostBitmap(wallpaperLeft, wallpaperRight), populated, width, expectedPath)
    }

    private fun assertMeasuredFrame(
        requestedCrop: HomeCrop, warp: ToolbarWarpBackend?, expected: HeaderTreatment, panelWidth: Int = width,
    ) {
        val frost = frostBitmap(Color(12, 26, 30), Color(42, 51, 25))
        val bounds = HomeWallpaperBounds.collect(frost.width, frost.height, 2, 2) { y, row ->
            frost.getRGB(0, y, row.size, 1, row, 0, row.size)
        }
        val samples = HomeChromeSamples(area, windowHeight, dim, bounds)
        val frostTone = samples.chromeTone(requestedCrop, HomeGlassPolicy.white, HomeGlassPolicy.black, HomeGlassPolicy.black)
        if (area.contains(requestedCrop)) assertTrue(requireNotNull(frostTone).fillAlpha < 1.0)
        else assertNull(frostTone)
        val warpTone = warp?.let {
            val warpRequest = request.copy(backend = it, crop = requestedCrop)
            measureToolbarWarp(warpRequest, warpBitmap.width, warpBitmap.height) { y, row ->
                warpBitmap.getRGB(0, y, row.size, 1, row, 0, row.size)
            }.chromeTone(requestedCrop, HomeGlassPolicy.white, HomeGlassPolicy.black, HomeGlassPolicy.black)
        }
        if (warp != null) assertTrue(requireNotNull(warpTone).fillAlpha < 1.0)
        val path = homeChromeTreatment(warp.takeIf { warpTone != null }, frostVerified = frostTone != null)
        val measuredTone = warpTone ?: frostTone
        val tone = measuredTone ?: HomeGlassPolicy.chrome(emptyList(), HomeGlassPolicy.white, HomeGlassPolicy.black, HomeGlassPolicy.black)
        val fill = ComposeColor(tone.fill).copy(alpha = tone.fillAlpha.toFloat())
        val opaque = ComposeColor(GlassContrast.contrastingBase(tone.foreground))
        val actualFill = homeChromeFrameFill(fill, opaque, requestedCrop.takeIf { measuredTone != null },
            verified = measuredTone != null, size = Size(panelWidth.toFloat(), height.toFloat()))
        if (expected == HeaderTreatment.SOLID) assertEquals(opaque, actualFill)
        else assertFalse(actualFill.alpha == 1f)
        assertPixels(path, true, Color(actualFill.toArgb(), true), frost, true, panelWidth, expected)
    }

    private fun frostBitmap(first: Color, second: Color): BufferedImage =
        BufferedImage(windowWidth, windowHeight, BufferedImage.TYPE_INT_ARGB).apply {
            for (y in 0 until height) for (x in 0 until width) {
                setRGB(x, y, if (x < width / 2) first.rgb else second.rgb)
            }
        }

    private fun assertPixels(
        path: HeaderTreatment, ready: Boolean, fill: Color, frost: BufferedImage, populated: Boolean,
        panelWidth: Int, expectedPath: HeaderTreatment,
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
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(panelWidth.toFloat(), height.toFloat())) {
                val displayed = drawHomeGlassFrame(path, ready, ComposeColor(fill.rgb),
                    drawFill = { paint(Color(it.toArgb(), true), 0, 0, panelWidth, height) }) { backdrop ->
                    if (backdrop == HeaderTreatment.FROST) graphics.drawImage(frost, -left, -top, null)
                    else graphics.drawImage(warpBitmap, -1, -1, panelWidth + 2, height + 2, null)
                }
                assertEquals(expectedPath, displayed)
            }
            for (y in 0 until windowHeight) for (x in 0 until windowWidth) {
                val inside = x in left until left + panelWidth && y in top until top + height
                val expected = when {
                    inside && expectedPath == HeaderTreatment.FROST ->
                        GlassContrast.over(fill.rgb, fill.alpha / 255.0, frost.getRGB(x, y))
                    inside && expectedPath == HeaderTreatment.SOLID -> fill.rgb
                    inside -> warpedWallpaper.rgb
                    populated && y >= rowsStart -> rows.rgb
                    else -> home.rgb
                }
                assertEquals("$expectedPath at ($x, $y)", expected, image.getRGB(x, y))
            }
        } finally {
            graphics.dispose()
            stack.forEach { it.dispose() }
        }
    }
}
