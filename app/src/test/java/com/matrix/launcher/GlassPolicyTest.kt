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
    @Test fun quickActionsLiftShadowsWithoutLettingBrightSkyDimTheWholeToolbar() {
        val levels = IntArray(256) { HomeGlassPolicy.black or (it * 0x010101) }
        balanceQuickActions(levels)
        assertTrue((levels[50] and 255) > 50)
        assertTrue(levels.asList().zipWithNext().all { (a, b) -> a <= b })
        val peak = levels.last()
        val white = HomeGlassPolicy.white
        val black = HomeGlassPolicy.black
        val tone = HomeGlassPolicy.chrome(listOf(HomeWallpaperRange(levels.first(), peak)), white,
            black, black, tintStrength = HomeGlassPolicy.toolbarTintAlpha, toolbar = true)
        assertTrue(tone.fillAlpha < .25)
        assertTrue(GlassContrast.ratio(white, GlassContrast.over(tone.fill, tone.fillAlpha, peak)) >= 4.5)
    }

    @Test fun clearToolbarKeepsWhiteLabelsReadableAcrossMixedArtwork() {
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        for (peak in listOf(black, 0xff808080.toInt(), white)) {
            val tone = HomeGlassPolicy.chrome(listOf(HomeWallpaperRange(black, peak)), black,
                black, black, tintStrength = HomeGlassPolicy.toolbarTintAlpha, toolbar = true)
            assertEquals(white, tone.foreground)
            assertEquals(black, tone.fill)
            assertTrue(tone.fillAlpha < .75)
            assertTrue(GlassContrast.ratio(white, GlassContrast.over(tone.fill, tone.fillAlpha, peak)) >= 4.5)
        }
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

    @Test fun textFallbackGuaranteesContrastAcrossUnknownBackdrops() {
        for (base in intArrayOf(HomeGlassPolicy.black, HomeGlassPolicy.white)) {
            for (preferred in intArrayOf(HomeGlassPolicy.white, HomeGlassPolicy.black, 0xff777777.toInt(), 0x00ffffff)) {
                assertPassingUnknownBackdrop(HomeGlassPolicy.textFallback(preferred, base, GlassContrast.text))
            }
        }
    }

    @Test fun glassSurfaceStyleParsesKnownKeysAndFallsBackToFrosted() {
        assertEquals(GlassSurfaceStyle.FROSTED, GlassSurfaceStyle.fromKey("frosted"))
        assertEquals(GlassSurfaceStyle.CLEAR, GlassSurfaceStyle.fromKey("clear"))
        assertEquals(GlassSurfaceStyle.OPAQUE, GlassSurfaceStyle.fromKey("opaque"))
        assertEquals(GlassSurfaceStyle.FROSTED, GlassSurfaceStyle.fromKey(null))
        assertEquals(GlassSurfaceStyle.FROSTED, GlassSurfaceStyle.fromKey("unknown"))
        assertEquals(GlassSurfaceStyle.entries.size, GlassSurfaceStyle.entries.map { it.key }.toSet().size)
    }

    @Test fun glassTintBlendsAmbientWallpaperHueIntoNeutralBase() {
        val primary = 0xff4d9fff.toInt()
        val neutral = HomeGlassPolicy.neutralTint(primary)
        assertEquals(neutral, HomeGlassPolicy.glassTint(primary, null))
        val ambient = 0xffe06030.toInt()
        assertEquals(GlassContrast.over(ambient, .28, neutral), HomeGlassPolicy.glassTint(primary, ambient))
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

        val frost = HomeWallpaperBounds.collect(frostWidth, frostHeight, columns, rows) { _, line -> blurred.copyInto(line) }
        val map = HomeWallpaperMap(width, height, dim, frost)
        val samples = map.chrome.samples(crop)
        assertTrue(samples.maxOf { it.brightest } >= filtered(1430.5, 126.5f))
        val tone = HomeGlassPolicy.chrome(samples, white, white, ThemeState.DEFAULT_PANEL)
        for (y in 126 until 144) for (x in 1370 until 1538) {
            val panel = GlassContrast.over(tone.fill, tone.fillAlpha, filtered(x + .5, y + .5f))
            assertTrue(GlassContrast.ratio(tone.foreground, panel) >= GlassContrast.text)
            assertTrue(idleGlyphRatio(tone.foreground, panel) >= GlassContrast.largeTextAndBoundary)
        }
        assertTrue(map.chrome.samples(crop.copy(top = -1f)).isEmpty())

        val undimmedSamples = map.chrome.withDim(HomeGlassPolicy.chromeDim).samples(crop)
        val undimmedTone = HomeGlassPolicy.chrome(undimmedSamples, white, white, ThemeState.DEFAULT_PANEL)
        val rawPeak = GlassContrast.over(blurred[635], 0.0, blurred[635])
        val undimmedPanel = GlassContrast.over(undimmedTone.fill, undimmedTone.fillAlpha, rawPeak)
        assertTrue(GlassContrast.ratio(undimmedTone.foreground, undimmedPanel) >= GlassContrast.text)
        assertTrue(idleGlyphRatio(undimmedTone.foreground, undimmedPanel) >= GlassContrast.largeTextAndBoundary)
    }

    private fun idleGlyphRatio(foreground: Int, panel: Int): Double {
        val face = GlassContrast.over(foreground, matrixButtonFaceAlpha.toDouble(), panel)
        val glyph = GlassContrast.over(foreground, HomeGlassPolicy.glyphAlpha.toDouble(), face)
        return GlassContrast.ratio(glyph, face)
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
