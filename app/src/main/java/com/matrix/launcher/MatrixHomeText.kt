package com.matrix.launcher

import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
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
    private val tone by derivedStateOf(structuralEqualityPolicy()) {
        if (solid != null && matchesBackdrop()) solid else homeTextTone(currentLayout(), solution, fallback)
    }
    // A stable foreground lets draw switch the backing in the same frame as scrolling or placement.
    val color = Color(fallback.foreground)

    fun style(base: TextStyle): TextStyle {
        val shadow = fallback.backdrop
        return base.copy(shadow = Shadow(Color(shadow).copy(alpha = if (shadow == HomeGlassPolicy.black) .75f else .48f),
            offset = Offset(0f, shadowOffset), blurRadius = shadowRadius))
    }

    fun band(index: Int): Modifier = Modifier
        .onGloballyPositioned { bands[index] = it.homeCrop(backdrop) }
        .then(backing(HomeTextFeather.Companion::textBand))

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
    fun captionBackground(): Modifier = backing(HomeTextFeather.Companion::captionBand)

    private fun backing(featherFor: (HomeCrop, Float) -> HomeTextFeather): Modifier = Modifier.drawWithCache {
        val tone = tone
        if (tone.opacity == 0.0 || size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind {}
        val feather = featherFor(HomeCrop(0f, 0f, size.width, size.height), density)
        val bounds = feather.bounds
        val color = Color(tone.backdrop).copy(alpha = tone.opacity.toFloat()).toArgb()
        val clear = color and 0x00ffffff
        val horizontal = LinearGradient(bounds.left, 0f, bounds.right, 0f,
            intArrayOf(clear, color, color, clear), feather.horizontalStops(), Shader.TileMode.CLAMP)
        val vertical = LinearGradient(0f, bounds.top, 0f, bounds.bottom,
            intArrayOf(0x00ffffff, -1, -1, 0x00ffffff), feather.verticalStops(), Shader.TileMode.CLAMP)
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
    LaunchedEffect(section) {
        val darkest = if (artworkBackdrop) artworkBackdropLimit(base, HomeGlassPolicy.black) else base
        val brightest = if (artworkBackdrop) artworkBackdropLimit(base, HomeGlassPolicy.white) else base
        snapshotFlow { section.currentLayout() }.collectLatest { layout ->
            if (layout == null) return@collectLatest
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
