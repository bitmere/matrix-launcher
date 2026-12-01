package com.matrix.launcher

import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Stable
// These modifier factories read or report geometry owned by this text section.
@Suppress("ModifierFactoryExtensionFunction")
internal class HomeTextSection(
    private val backdrop: MatrixBackdropState?,
    private val source: MatrixGlassSource?,
    private val map: HomeWallpaperMap?,
    private val artworkBackdrop: Boolean,
    private val scrolling: () -> Boolean,
    private val measuredBand: ((HomeCrop) -> HomeCrop?)?,
    bandCount: Int,
    private val shadowRadius: Float,
    private val shadowOffset: Float,
    private val fallback: HomeGlassPolicy.TextTone,
    private val solid: HomeGlassPolicy.TextTone?,
) {
    private val bands = mutableStateListOf(*arrayOfNulls<HomeCrop>(bandCount))
    private var origin by mutableStateOf<HomeCrop?>(null)
    internal var solution by mutableStateOf<HomeTextSolution?>(null)
    private val tone by computedStateOf(structuralEqualityPolicy()) {
        if (solid != null && matchesBackdrop()) solid else homeTextTone(currentLayout(), solution, fallback)
    }
    // A stable foreground lets draw switch the backing in the same frame as scrolling or placement.
    val color = Color(fallback.foreground)

    private val textBacking = backing(HomeTextFeather.Companion::textBand)
    private val captionBacking = backing { rect, density ->
        // Feather inside the card's existing caption padding so ClassicCard clipping never crops edges sharp.
        HomeTextFeather.insetBand(
            rect,
            MatrixLayout.posterCaptionHorizontalPadding.value * density,
            MatrixLayout.posterCaptionVerticalPadding.value * density,
        )
    }

    fun style(base: TextStyle): TextStyle {
        val shadow = fallback.backdrop
        return base.copy(shadow = Shadow(Color(shadow).copy(alpha = if (shadow == HomeGlassPolicy.black) .75f else .48f),
            offset = Offset(0f, shadowOffset), blurRadius = shadowRadius))
    }

    fun band(index: Int): Modifier = Modifier
        .onGloballyPositioned { bands[index] = it.homeCrop(backdrop) }
        .then(textBacking)

    private fun matchesBackdrop(): Boolean {
        if (source?.homeWallpaper !== map || (backdrop?.artworkEnabled == true) != artworkBackdrop) return false
        val size = backdrop?.size
        return map == null || (size != null && size.width == map.width && size.height == map.height)
    }

    internal fun currentLayout(): HomeTextLayout? {
        if (scrolling() || !matchesBackdrop()) return null
        val crops = if (measuredBand == null) bands.toList().filterNotNull()
            else listOfNotNull(origin?.let(measuredBand))
        return if (crops.size == bands.size && crops.all { it.width > 0f && it.height > 0f }) HomeTextLayout(crops) else null
    }

    fun measure(): Modifier = Modifier.onGloballyPositioned { origin = it.homeCrop(backdrop) }

    // The caption layout reserves 8 dp at the sides and 6 dp above and below the text.
    fun captionBackground(index: Int? = null): Modifier =
        if (index != null) Modifier.onGloballyPositioned { bands[index] = it.homeCrop(backdrop) }.then(captionBacking)
        else captionBacking

    private fun backing(featherFor: (HomeCrop, Float) -> HomeTextFeather): Modifier = Modifier.drawWithCache {
        val tone = tone
        if (tone.opacity == 0.0 || size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind {}
        val feather = featherFor(HomeCrop(0f, 0f, size.width, size.height), density)
        val bounds = feather.bounds
        val baseColor = Color(tone.backdrop)
        val alpha = tone.opacity.toFloat()
        val clear = baseColor.copy(alpha = 0f).toArgb()
        val low = baseColor.copy(alpha = alpha * 0.25f).toArgb()
        val high = baseColor.copy(alpha = alpha * 0.72f).toArgb()
        val full = baseColor.copy(alpha = alpha).toArgb()
        val hEdge = feather.horizontalStops()[1]
        val vEdge = feather.verticalStops()[1]
        val horizontal = LinearGradient(
            bounds.left, 0f, bounds.right, 0f,
            intArrayOf(clear, low, high, full, full, high, low, clear),
            floatArrayOf(0f, hEdge * 0.35f, hEdge * 0.70f, hEdge, 1f - hEdge, 1f - hEdge * 0.70f, 1f - hEdge * 0.35f, 1f),
            Shader.TileMode.CLAMP
        )
        val vertical = LinearGradient(
            0f, bounds.top, 0f, bounds.bottom,
            intArrayOf(0x00ffffff, 0x40ffffff, 0xb8ffffff.toInt(), -1, -1, 0xb8ffffff.toInt(), 0x40ffffff, 0x00ffffff),
            floatArrayOf(0f, vEdge * 0.35f, vEdge * 0.70f, vEdge, 1f - vEdge, 1f - vEdge * 0.70f, 1f - vEdge * 0.35f, 1f),
            Shader.TileMode.CLAMP
        )
        val brush = ShaderBrush(ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN))
        onDrawBehind {
            drawRect(brush, topLeft = Offset(bounds.left, bounds.top), size = Size(bounds.width, bounds.height))
        }
    }
}

@Composable
internal fun rememberHomeTextSection(
    preferred: Color,
    bandCount: Int = 1,
    scrolling: () -> Boolean = { false },
    measuredBand: ((HomeCrop) -> HomeCrop?)? = null,
): HomeTextSection {
    val backdrop = LocalMatrixBackdrop.current
    val artworkBackdrop = backdrop?.artworkEnabled == true
    val source = LocalMatrixGlassSource.current
    val map = source?.homeWallpaper
    val density = LocalDensity.current
    val preferredArgb = preferred.toArgb()
    val scrollingNow by rememberUpdatedState(scrolling)
    val measuredBandNow by rememberUpdatedState(measuredBand)
    val base = backdrop?.base ?: HomeGlassPolicy.black
    val ambientFallbackArgb = androidx.compose.ui.res.colorResource(R.color.home_surface).toArgb()
    val fallback = remember(preferredArgb, base) {
        HomeGlassPolicy.textFallback(preferredArgb, base, GlassContrast.text)
    }
    val section = remember(map, fallback, backdrop, source, density, bandCount, artworkBackdrop, measuredBand != null) {
        val solid = if (map == null && !artworkBackdrop) {
            HomeGlassPolicy.textOnBase(fallback.foreground, base, GlassContrast.text)
        } else null
        with(density) {
            HomeTextSection(backdrop, source, map, artworkBackdrop, { scrollingNow() },
                measuredBand?.let { { bounds: HomeCrop -> measuredBandNow?.invoke(bounds) } },
                bandCount, 2.5.dp.toPx(), 1.dp.toPx(), fallback, solid)
        }
    }
    LaunchedEffect(section, ambientFallbackArgb) {
        snapshotFlow {
            val palette = if (map == null && artworkBackdrop) {
                MatrixAppearance.palette ?: ArtworkPalette.app(ambientFallbackArgb)
            } else null
            section.currentLayout() to palette
        }.collectLatest { (layout, palette) ->
            if (layout == null) return@collectLatest
            val (darkest, brightest) = if (palette != null) artworkBackdropBounds(base, palette) else base to base
            section.solution = withContext(Dispatchers.Default) {
                // These layout bands enclose only full-strength text regions. The
                // caption rail supplies an envelope that includes card focus scale.
                val samples = ArrayList<HomeGlassPolicy.TextSample>()
                for (band in layout.bands) {
                    if (map == null) {
                        samples.add(HomeGlassPolicy.TextSample(darkest, GlassContrast.text, brightest))
                    } else {
                        val crop = map.textSamples(band, GlassContrast.text)
                        if (crop.isEmpty()) return@withContext null
                        samples.addAll(crop)
                    }
                }
                val tone = HomeGlassPolicy.text(samples, fallback.foreground, fixedForeground = true)
                if (tone.foreground != fallback.foreground || !HomeGlassPolicy.textPasses(samples, tone)) {
                    return@withContext null
                }
                HomeTextSolution(layout, tone)
            }
        }
    }
    return section
}
