package com.matrix.launcher

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.floor

class GlassPolicyTest {
    @Test fun wcagReferenceEndpoints() {
        assertEquals(0.0, GlassContrast.luminance(0xff000000.toInt()), .000001)
        assertEquals(1.0, GlassContrast.luminance(-1), .000001)
        assertEquals(21.0, GlassContrast.ratio(-1, 0xff000000.toInt()), .000001)
        assertEquals(1.0, GlassContrast.ratio(-1, -1), .000001)
    }
    @Test fun wcagPrimaryCoefficients() {
        assertEquals(.2126, GlassContrast.luminance(0xffff0000.toInt()), .000001)
        assertEquals(.7152, GlassContrast.luminance(0xff00ff00.toInt()), .000001)
        assertEquals(.0722, GlassContrast.luminance(0xff0000ff.toInt()), .000001)
    }
    @Test fun tintUsesWallpaperPrimaryAndMeanLinearLuminance() {
        val result = WallpaperAnalysis.from(ArtworkPalette(-1, 0xff000000.toInt()))
        assertEquals(-1, result.tint); assertEquals(.5, result.luminance, .000001)
    }
    @Test fun thirtyFivePercentDimIsInsufficient() {
        assertTrue(GlassContrast.ratio(-1, GlassContrast.over(0xff000000.toInt(), .35, -1)) < 4.5)
    }
    @Test fun finalCompositeMeetsTextAndBoundaryTargets() {
        for (fg in listOf(-1, 0xffbbbbbb.toInt(), 0xff777777.toInt(), 0xff000000.toInt()))
            for (tint in listOf(-1, 0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), 0xff000000.toInt()))
                for (target in listOf(4.5, 3.0)) for (minimum in listOf(.60, .72, .85)) {
                    val rule = GlassContrast.scrim(fg, tint, .08, .15, minimum, target)
                    for (bg in listOf(-1, 0xff808080.toInt(), 0xff000000.toInt())) {
                        val final = GlassContrast.over(-1, rule.highlightAlpha,
                            GlassContrast.over(tint, rule.tintAlpha, GlassContrast.over(rule.base, rule.alpha, bg)))
                        assertTrue("foreground=$fg tint=$tint target=$target", GlassContrast.ratio(fg, final) >= target)
                    }
                }
    }
    @Test fun opaqueFallbackRemovesTintAndHighlightWhenNecessary() {
        val rule = GlassContrast.scrim(0xff777777.toInt(), -1, .08, .3, .60)
        assertEquals(1.0, rule.alpha, 0.0); assertEquals(0.0, rule.tintAlpha, 0.0)
        assertEquals(0.0, rule.highlightAlpha, 0.0)
    }
    @Test fun toolbarUsesTheRoundedCompositeInTheContrastSearch() {
        val samples = intArrayOf(0xff000000.toInt(), 0xff777777.toInt())
        val tone = HomeGlassPolicy.chrome(samples.map { HomeWallpaperRange(it) }, -1, 0xff8ccaff.toInt(), 0xff1c1e24.toInt())
        val contrast = samples.minOf { GlassContrast.ratio(tone.foreground, GlassContrast.over(tone.fill, tone.fillAlpha, it)) }
        assertEquals(36.0 / 255, tone.fillAlpha, 0.0)
        assertEquals(4.586, contrast, .001)
    }

    @Test fun toolbarToneKeepsLabelAndBothIconStatesReadable() {
        val tint = 0xff8ccaff.toInt()
        val fallback = 0xff1c1e24.toInt()
        for (samples in listOf(intArrayOf(), intArrayOf(0xff121212.toInt()), intArrayOf(-1),
            intArrayOf(0xff000000.toInt(), -1))) {
            for (preferred in intArrayOf(-1, 0xffdddddd.toInt(), 0xff777777.toInt(), 0xff111111.toInt())) {
                val tone = HomeGlassPolicy.chrome(samples.map { HomeWallpaperRange(it) }, preferred, tint, fallback)
                val evaluated = if (samples.isEmpty()) intArrayOf(fallback) else samples
                for (sample in evaluated) {
                    val panel = GlassContrast.over(tone.fill, tone.fillAlpha, sample)
                    val face = GlassContrast.over(tone.foreground, matrixButtonFaceAlpha.toDouble(), panel)
                    val glyph = GlassContrast.over(tone.foreground, HomeGlassPolicy.glyphAlpha.toDouble(), face)
                    assertTrue(GlassContrast.ratio(tone.foreground, panel) >= GlassContrast.text)
                    assertTrue(GlassContrast.ratio(glyph, face) >= GlassContrast.largeTextAndBoundary)
                    assertTrue(GlassContrast.ratio(tone.focusedGlyph, tone.foreground) >= GlassContrast.largeTextAndBoundary)
                }
            }
        }
    }

    @Test fun rimColorFollowsThePerimeterWithoutChangingTheInteriorContrastSolution() {
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        val samples = listOf(HomeWallpaperRange(0xff141414.toInt()), HomeWallpaperRange(0xff3c3c3c.toInt()))
        val tint = 0xff8ccaff.toInt()
        val light = HomeGlassPolicy.chrome(samples, white, tint, black, rimSamples = listOf(HomeWallpaperRange(black)))
        val dark = HomeGlassPolicy.chrome(samples, white, tint, black, rimSamples = listOf(HomeWallpaperRange(white)))
        assertEquals(white, light.rim)
        assertEquals(black, dark.rim)
        assertEquals(light.copy(rim = black), dark)
    }

    @Test fun homeTextUsesTheTargetForEachBandAndKeepsOneForeground() {
        val white = HomeGlassPolicy.white
        val black = HomeGlassPolicy.black
        val gray = 0xff888888.toInt()
        val large = HomeGlassPolicy.TextSample(gray, GlassContrast.largeTextAndBoundary)
        val small = HomeGlassPolicy.TextSample(black, GlassContrast.text)
        assertEquals(HomeGlassPolicy.TextTone(white), HomeGlassPolicy.text(listOf(large, small), white))
        assertEquals(black, HomeGlassPolicy.text(listOf(large.copy(target = GlassContrast.text)), white).foreground)
    }

    @Test fun textBandFeatherKeepsAFullStrengthPlateauWithTransparentEdges() {
        val white = HomeGlassPolicy.white
        val black = HomeGlassPolicy.black
        val text = HomeCrop(40f, 50f, 140f, 100f)
        val feather = HomeTextFeather.textBand(text, 1f)
        // 18 dp horizontal and 14 dp vertical fades around the text at unit density.
        assertEquals(HomeCrop(22f, 36f, 158f, 114f), feather.bounds)
        val horizontal = feather.horizontalStops()
        assertEquals(0f, horizontal[0], .001f)
        assertEquals(18f / 136f, horizontal[1], .001f)
        assertEquals(1f - 18f / 136f, horizontal[2], .001f)
        assertEquals(1f, horizontal[3], .001f)
        val vertical = feather.verticalStops()
        assertEquals(0f, vertical[0], .001f)
        assertEquals(14f / 78f, vertical[1], .001f)
        assertEquals(1f - 14f / 78f, vertical[2], .001f)
        assertEquals(1f, vertical[3], .001f)

        val caption = HomeTextFeather.captionBand(text, 1f)
        assertEquals(HomeCrop(28f, 42f, 152f, 108f), caption.bounds)
        val inset = HomeTextFeather.insetBand(HomeCrop(0f, 0f, 100f, 50f), 8f, 6f)
        assertEquals(HomeCrop(0f, 0f, 100f, 50f), inset.bounds)
        assertEquals(0.08f, inset.horizontalStops()[1], .001f)
        assertEquals(0.12f, inset.verticalStops()[1], .001f)
        val tiny = HomeTextFeather.captionBand(HomeCrop(0f, 0f, 2f, 2f), 1f)
        assertTrue(tiny.horizontalStops()[1] <= 0.45f)
        assertTrue(tiny.verticalStops()[1] <= 0.45f)
        assertTrue(tiny.horizontalStops()[1] < tiny.horizontalStops()[2])
        assertTrue(tiny.verticalStops()[1] < tiny.verticalStops()[2])
        val samples = listOf(
            HomeGlassPolicy.TextSample(black, GlassContrast.text),
            HomeGlassPolicy.TextSample(white, GlassContrast.text),
        )
        val tone = HomeGlassPolicy.text(samples, white)
        assertTrue(tone.opacity > 0.0)
        assertTrue(HomeGlassPolicy.textPasses(samples, tone))
        // Independent of textPasses (the predicate the solver itself uses to choose
        // the tone): recompute the painted composite at the tone's own opacity for
        // both ends of each sample's luminance interval and check the ratio directly.
        for (sample in samples) {
            for (pixel in listOf(sample.pixel, sample.brightest)) {
                val composite = GlassContrast.over(tone.backdrop, tone.opacity, pixel)
                assertTrue("foreground=${tone.foreground} composite=$composite target=${sample.target}",
                    GlassContrast.ratio(tone.foreground, composite) >= sample.target)
            }
        }
    }

    @Test fun artworkBackdropBoundsTrackActualPaletteWithoutWhiteBoxInflation() {
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        val dark = ArtworkPalette(0xff4a180a.toInt(), 0xff2c1008.toInt())
        val (darkest, brightest) = artworkBackdropBounds(black, dark)
        assertEquals(black, darkest)
        val darkTone = HomeGlassPolicy.text(
            listOf(HomeGlassPolicy.TextSample(darkest, GlassContrast.text, brightest)),
            white, fixedForeground = true,
        )
        assertEquals(0.0, darkTone.opacity, .0001)

        val bright = ArtworkPalette(white, white)
        val (brightMin, brightMax) = artworkBackdropBounds(black, bright)
        assertEquals(black, brightMin)
        assertEquals(artworkBackdropLimit(black, white), brightMax)
    }

    @Test fun chromeStripeMissedByCoarseSamplingUsesTheRenderedFrostBounds() {
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        val dim = GlassDim()
        val width = 1920
        val height = 1080
        val (frostWidth, frostHeight) = GlassBudget.size(width, height)
        val columns = frostWidth / 8
        val rows = frostHeight / 8
        val stripe = 627..643
        val crop = HomeCrop(1370f, 126f, 1538f, 144f)
        fun gray(channel: Int) = black or (channel * 0x010101)
        val blurred = IntArray(frostWidth) { x ->
            // A vertical 17-texel stripe is unchanged by the vertical box pass.
            gray((x - 8..x + 8).count { it in stripe } * 255 / 17)
        }
        fun filtered(x: Double, y: Float): Int {
            val texel = x * frostWidth / width - .5
            val left = floor(texel).toInt()
            val pixel = GlassContrast.over(blurred[left + 1], texel - left, blurred[left])
            return GlassContrast.over(black, dim.alphaAt(y / height), pixel)
        }
        val coarse = (75..84).maxOf { column -> filtered((column + .5) * width / columns, 135f) }
        assertEquals(gray(119), coarse)
        // The original solve's rounded fill for these coarse pixels gives 4.54:1.
        val oldAlpha = 45.0 / 255
        val oldFill = gray(115)
        assertEquals(4.54, GlassContrast.ratio(white, GlassContrast.over(oldFill, oldAlpha, coarse)), .005)
        val oldPanel = GlassContrast.over(oldFill, oldAlpha, filtered(1430.5, 126.5f))
        assertEquals(3.15, GlassContrast.ratio(white, oldPanel), .005)
        assertEquals(2.59, idleGlyphRatio(white, oldPanel), .005)

        val sharp = HomeWallpaperBounds.collect(frostWidth, frostHeight, columns, rows) { _, line ->
            for (x in line.indices) line[x] = if (x in stripe) white else black
        }
        val frost = HomeWallpaperBounds.collect(frostWidth, frostHeight, columns, rows) { _, line -> blurred.copyInto(line) }
        val map = HomeWallpaperMap(width, height, dim, sharp, frost)
        val samples = map.chrome.samples(crop)
        assertTrue(samples.maxOf { it.brightest } >= filtered(1430.5, 126.5f))
        val tone = HomeGlassPolicy.chrome(samples, white, white, ThemeState.DEFAULT_PANEL)
        for (y in 126 until 144) for (x in 1370 until 1538) {
            val panel = GlassContrast.over(tone.fill, tone.fillAlpha, filtered(x + .5, y + .5f))
            assertTrue(GlassContrast.ratio(tone.foreground, panel) >= GlassContrast.text)
            assertTrue(idleGlyphRatio(tone.foreground, panel) >= GlassContrast.largeTextAndBoundary)
        }
        assertTrue(map.chrome.samples(crop.copy(top = -1f)).isEmpty())
    }

    private fun idleGlyphRatio(foreground: Int, panel: Int): Double {
        val face = GlassContrast.over(foreground, matrixButtonFaceAlpha.toDouble(), panel)
        val glyph = GlassContrast.over(foreground, HomeGlassPolicy.glyphAlpha.toDouble(), face)
        return GlassContrast.ratio(glyph, face)
    }

    @Test fun narrowStripeAndDarkGapSurviveTheWallpaperGrid() {
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        val width = 64
        val height = 16
        val dim = GlassDim()
        val bounds = HomeWallpaperBounds.collect(width, height, 8, 2) { _, line ->
            for (x in line.indices) line[x] = if (x == 2 || (x >= 32 && x != 34)) white else black
        }
        val map = HomeWallpaperMap(width, height, dim, bounds, bounds)
        val stripe = HomeCrop(1f, 8f, 4f, 10f)
        val gap = HomeCrop(33f, 8f, 36f, 10f)
        val dimmedWhite = GlassContrast.over(black, dim.alphaAt(.5f), white)

        assertTrue(GlassContrast.ratio(white, dimmedWhite) < GlassContrast.text)
        for ((crop, preferred) in listOf(stripe to white, gap to black)) {
            val samples = map.textSamples(crop, GlassContrast.text)
            assertEquals(black, samples.single().pixel)
            assertTrue(GlassContrast.luminance(samples.single().brightest) >= GlassContrast.luminance(dimmedWhite))
            val tone = HomeGlassPolicy.text(samples, preferred, fixedForeground = true)
            assertTrue(tone.opacity > 0.0)
            assertTrue(HomeGlassPolicy.textPasses(samples, tone))
        }
    }

    @Test fun textExtremaIncludeTexelsOnBothSidesOfACellBoundary() {
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        val dim = GlassDim()
        for (stripe in 7..8) {
            val bounds = HomeWallpaperBounds.collect(16, 16, 2, 2) { _, line ->
                line.fill(black)
                line[stripe] = white
            }
            val map = HomeWallpaperMap(16, 16, dim, bounds, bounds)
            val adjacentCell = if (stripe == 7) HomeCrop(8f, 8f, 8.5f, 9f) else HomeCrop(7.5f, 8f, 8f, 9f)
            val samples = map.textSamples(adjacentCell, GlassContrast.text)
            assertEquals(GlassContrast.over(black, dim.alphaAt(.5f) - 1.0 / 255, white), samples.single().brightest)
            assertFalse(HomeGlassPolicy.textPasses(samples, HomeGlassPolicy.TextTone(white)))
        }
    }

    @Test fun wallpaperTextUsesTheWeakestDimAcrossTheWholeCrop() {
        val white = HomeGlassPolicy.white
        val black = HomeGlassPolicy.black
        val dim = GlassDim()
        val bounds = HomeWallpaperBounds.collect(10, 10, 1, 1) { _, line -> line.fill(white) }
        val map = HomeWallpaperMap(10, 10, dim, bounds, bounds)
        val crop = HomeCrop(2f, 3f, 9f, 8f)
        val sample = map.textSamples(crop, GlassContrast.text).single()

        assertEquals(GlassContrast.over(black, dim.alphaAt(.5f) - 1.0 / 255, white), sample.brightest)
        assertTrue(map.textSamples(crop.copy(top = -1f), GlassContrast.text).isEmpty())
    }

    @Test fun emptyAndUnsolvableCropsCannotCertifyABacking() {
        val white = HomeGlassPolicy.white
        val black = HomeGlassPolicy.black
        val empty = emptyList<HomeGlassPolicy.TextSample>()
        val impossible = listOf(HomeGlassPolicy.TextSample(black, 100.0, white))
        for (samples in listOf(empty, impossible)) {
            val tone = HomeGlassPolicy.text(samples, white)
            assertFalse(HomeGlassPolicy.textPasses(samples, tone))
            assertPassingUnknownBackdrop(tone)
        }
    }

    @Test fun newlyComposedTextUsesAQualifiedFirstFrameBeforeLayoutOrSampling() {
        val fallback = HomeGlassPolicy.textFallback(HomeGlassPolicy.white, HomeGlassPolicy.black, GlassContrast.text)
        val crop = HomeCrop(32f, 100f, 72f, 140f)
        for (layout in listOf(null, HomeTextLayout(listOf(crop)))) {
            assertPassingUnknownBackdrop(homeTextTone(layout, null, fallback))
        }
    }

    @Test fun scrollingAndNewlyExposedPositionsUseTheSamePassingFallback() {
        val white = HomeGlassPolicy.white
        val fallback = HomeGlassPolicy.textFallback(white, HomeGlassPolicy.black, GlassContrast.text)
        val oldCrop = HomeCrop(32f, 100f, 72f, 140f)
        val newCrop = HomeCrop(32f, 200f, 72f, 240f)
        val before = HomeTextLayout(listOf(oldCrop))
        val after = HomeTextLayout(listOf(newCrop))
        val solved = HomeTextSolution(before, HomeGlassPolicy.TextTone(white))

        assertEquals(solved.tone, homeTextTone(before, solved, fallback))
        for (layout in listOf(null, after)) {
            val frame = homeTextTone(layout, solved, fallback)
            assertEquals(solved.tone.foreground, frame.foreground)
            assertPassingUnknownBackdrop(frame)
        }
    }

    @Test fun badgeResolvesTransparentForegroundAndPanelOpaque() {
        val badge = HomeGlassPolicy.badge(0x00FFFFFF, 0x801C1E24.toInt(), HomeGlassPolicy.black)
        assertEquals(0xFF0E0F12.toInt(), badge.fill)
        assertEquals(HomeGlassPolicy.white, badge.foreground)
        assertEquals(255, badge.foreground ushr 24)
        assertEquals(255, badge.fill ushr 24)
        assertTrue(GlassContrast.ratio(badge.foreground, badge.fill) >= GlassContrast.text)
    }

    @Test fun chromeWithNoSamplesKeepsTransparentPreferredOpaque() {
        val tone = HomeGlassPolicy.chrome(emptyList(), 0x00FFFFFF,
            HomeGlassPolicy.neutralTint(0xFF4D9FFF.toInt()), HomeGlassPolicy.black)
        assertEquals(HomeGlassPolicy.white, tone.foreground)
        assertEquals(255, tone.foreground ushr 24)
        assertEquals(HomeGlassPolicy.black, tone.fill)
        assertEquals(255, tone.fill ushr 24)
    }

    private fun assertPassingUnknownBackdrop(tone: HomeGlassPolicy.TextTone) {
        assertEquals(255, tone.foreground ushr 24)
        for (pixel in listOf(HomeGlassPolicy.black, 0xff777777.toInt(), HomeGlassPolicy.white)) {
            assertTrue(GlassContrast.ratio(tone.foreground, GlassContrast.over(tone.backdrop, tone.opacity, pixel)) >= GlassContrast.text)
        }
    }

    private val key = GlassSourceKey("wallpaper", 1, 854, 480, 1920, 1080, 2f, GlassCrop(), 18f, 0, GlassDim())
    @Test fun sameUriNewContentGenerationInvalidates() { assertNotEquals(key, key.copy(generation = 2)) }
    @Test fun everyRenderingInputInvalidates() {
        val changes = listOf(key.copy(identity = "other"), key.copy(width = 800), key.copy(height = 400),
            key.copy(displayWidth = 3840), key.copy(displayHeight = 2160), key.copy(density = 1f),
            key.copy(crop = GlassCrop(.2f)), key.copy(radiusDp = 24f), key.copy(theme = 1),
            key.copy(dim = GlassDim(middle = .5f)))
        changes.forEach { assertNotEquals(key, it) }
        assertEquals(key, key.copy())
    }
    @Test fun radiusScalesFromDisplayToSourcePixels() {
        assertEquals(18f * 2f * 854 / 1920, key.sourceRadiusPx, .0001f)
        assertEquals(24f * 2f * 854 / 1920, key.copy(radiusDp = 100f).sourceRadiusPx, .0001f)
    }
    @Test fun outputAndScratchBudgetsHoldForAllAspectRatios() {
        for ((w, h) in listOf(3840 to 2160, 1920 to 1080, 1080 to 1920, 8000 to 100, 1 to 1, 0 to 0)) {
            val (width, height) = GlassBudget.size(w, h)
            assertTrue(width * height <= GlassBudget.maxPixels)
            assertTrue(width * height * 8 <= GlassBudget.outputBytes)
            assertTrue(width * height * 12 <= GlassBudget.scratchBytes)
        }
    }

    @Test fun wallpaperOutputSizeStaysWithinTheBudget() {
        assertEquals(1920 to 1080, GlassBudget.decodeSize(3840, 2160, 4))
        for (bytesPerPixel in listOf(4, 8)) {
            for ((width, height) in listOf(3840 to 2160, 1920 to 1080, 720 to 1280, 8000 to 100, 1 to 1)) {
                val (w, h) = GlassBudget.decodeSize(width, height, bytesPerPixel)
                assertTrue(w <= minOf(width, 1920) && h <= minOf(height, 1080))
                assertTrue(w * h * bytesPerPixel <= GlassBudget.decodedBytes)
            }
        }
    }

    @Test fun legacyWallpaperSampleBoundsTheNativeRasterBeforeScaling() {
        val width = 3808
        val height = 2142
        for ((bytesPerPixel, expected) in listOf(2 to 2, 4 to 2, 8 to 4)) {
            assertTrue(nativeRasterBytes(width, height, sample = 1, bytesPerPixel) > GlassBudget.decodedBytes)
            val sample = GlassBudget.sampleSize(width, height, bytesPerPixel, 1920, 1080)
            assertEquals(expected, sample)
            assertTrue(nativeRasterBytes(width, height, sample, bytesPerPixel) <= GlassBudget.decodedBytes)
        }
    }

    @Test fun nativeSampleRoundsUpEachSourceDimensionAndHandlesLargeHeaders() {
        // Round-down arithmetic would treat the 1921x1080 sampled F16 image as 1920x1080.
        val sample = GlassBudget.sampleSize(2715, 1527, 8, 1920, 1080)
        assertEquals(4, sample)
        assertTrue(nativeRasterBytes(2715, 1527, sample, 8) <= GlassBudget.decodedBytes)
        val huge = GlassBudget.sampleSize(Int.MAX_VALUE, Int.MAX_VALUE, 8, 1920, 1080)
        assertTrue(nativeRasterBytes(Int.MAX_VALUE, Int.MAX_VALUE, huge, 8) <= GlassBudget.decodedBytes)
        assertEquals(1, GlassBudget.sampleSize(1920, 1080, 2, 1920, 1080))
    }

    private fun nativeRasterBytes(width: Int, height: Int, sample: Int, bytesPerPixel: Int): Long {
        val sampledWidth = (width.toLong() + sample - 1) / sample
        val sampledHeight = (height.toLong() + sample - 1) / sample
        return sampledWidth * sampledHeight * bytesPerPixel
    }
}
