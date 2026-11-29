package com.matrix.launcher

import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
internal class HomeTextSection(
    private val backdrop: MatrixBackdropState?,
    private val source: MatrixGlassSource?,
    private val map: HomeWallpaperMap?,
    private val artworkBackdrop: Boolean,
    private val scrolling: () -> Boolean,
    private val measuredBand: (HomeCrop) -> HomeCrop?,
    bandCount: Int,
    private val shadowRadius: Float,
    private val shadowOffset: Float,
    private val fallback: HomeTextTreatment,
    private val solid: HomeTextTreatment?,
) {
    private val bands = mutableStateListOf(*arrayOfNulls<HomeCrop>(bandCount))
    private var origin by mutableStateOf<HomeCrop?>(null)
    internal var solution by mutableStateOf<HomeTextSolution?>(null)
    // A stable foreground lets draw switch the backing in the same frame as scrolling or placement.
    val color = Color(fallback.tone.foreground)

    fun style(base: TextStyle): TextStyle {
        val shadow = fallback.tone.backdrop
        return base.copy(shadow = Shadow(Color(shadow).copy(alpha = if (shadow == HomeGlassPolicy.black) .75f else .48f),
            offset = Offset(0f, shadowOffset), blurRadius = shadowRadius))
    }

    fun band(index: Int): Modifier = Modifier.onGloballyPositioned { bands[index] = it.homeCrop(backdrop) }

    private fun matchesBackdrop(): Boolean {
        if (source?.homeWallpaper !== map || (backdrop?.artworkEnabled == true) != artworkBackdrop) return false
        val size = backdrop?.size
        return map == null || (size != null && size.width == map.width && size.height == map.height)
    }

    internal fun currentLayout(): HomeTextLayout? {
        if (scrolling() || !matchesBackdrop()) return null
        val row = origin ?: return null
        val crops = measuredBand(row)?.let { listOf(it) } ?: bands.toList().filterNotNull()
        return if (crops.size == bands.size && crops.all { it.width > 0f && it.height > 0f }) HomeTextLayout(row, crops) else null
    }

    fun background(): Modifier = Modifier.onGloballyPositioned { origin = it.homeCrop(backdrop) }.drawWithCache {
        val (tone, feather) = if (solid != null && matchesBackdrop()) solid
            else homeTextTreatment(currentLayout(), solution, fallback)
        if (tone.opacity == 0.0) return@drawWithCache onDrawBehind {}
        val alpha = tone.opacity.toFloat()
        val color = Color(tone.backdrop)
        if (feather == null) return@drawWithCache onDrawBehind { drawRect(color.copy(alpha = alpha)) }
        val (centerX, centerY) = feather
        fun stops(color: Color, opacity: Float) =
            floatArrayOf(0f, .8f, 1f, .8f, 0f).map { color.copy(alpha = it * opacity).toArgb() }.toIntArray()
        val horizontal = LinearGradient(centerX - feather.radiusX, 0f, centerX + feather.radiusX, 0f,
            stops(color, alpha), null, Shader.TileMode.CLAMP)
        val vertical = LinearGradient(0f, centerY - feather.radiusY, 0f, centerY + feather.radiusY,
            stops(Color.White, 1f), null, Shader.TileMode.CLAMP)
        val brush = ShaderBrush(ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN))
        val region = Rect(centerX - feather.radiusX, centerY - feather.radiusY,
            centerX + feather.radiusX, centerY + feather.radiusY).intersect(Rect(Offset.Zero, size))
        onDrawBehind {
            if (!region.isEmpty) drawRect(brush, topLeft = region.topLeft, size = region.size)
        }
    }
}

@Composable
internal fun rememberHomeTextSection(
    preferred: Color,
    targets: List<Double> = listOf(GlassContrast.text),
    scrolling: () -> Boolean = { false },
    measuredBand: (HomeCrop) -> HomeCrop? = { null },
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
    val fallback = remember(preferredArgb, base, targets) {
        HomeTextTreatment(HomeGlassPolicy.textFallback(preferredArgb, base, targets.max()))
    }
    val section = remember(map, fallback, backdrop, source, density, targets, artworkBackdrop) {
        val solid = if (map == null && !artworkBackdrop) {
            HomeGlassPolicy.textOnBase(fallback.tone.foreground, base, targets.max())?.let { HomeTextTreatment(it) }
        } else null
        with(density) {
            HomeTextSection(backdrop, source, map, artworkBackdrop, { scrollingNow() }, { measuredBandNow(it) },
                targets.size, 2.5.dp.toPx(), 1.dp.toPx(), fallback, solid)
        }
    }
    val minRadiusX = with(density) { 80.dp.toPx() }
    val minRadiusY = with(density) { 32.dp.toPx() }
    LaunchedEffect(section) {
        val darkest = if (artworkBackdrop) artworkBackdropLimit(base, HomeGlassPolicy.black) else base
        val brightest = if (artworkBackdrop) artworkBackdropLimit(base, HomeGlassPolicy.white) else base
        snapshotFlow { section.currentLayout() }.collectLatest { layout ->
            if (layout == null) return@collectLatest
            section.solution = withContext(Dispatchers.Default) {
                val (origin, bands) = layout
                val range = HomeCrop(bands.minOf { it.left }, bands.minOf { it.top },
                    bands.maxOf { it.right }, bands.maxOf { it.bottom })
                val feather = HomeTextFeather((range.left + range.right) / 2, (range.top + range.bottom) / 2,
                    range.width.coerceAtLeast(minRadiusX), range.height.coerceAtLeast(minRadiusY))
                val samples = ArrayList<HomeGlassPolicy.TextSample>()
                for ((index, band) in bands.withIndex()) {
                    if (map == null) {
                        samples.add(HomeGlassPolicy.TextSample(darkest, targets[index], feather.minimumWeight(band), brightest))
                    } else {
                        val crop = map.textSamples(band, targets[index], feather)
                        if (crop.isEmpty()) return@withContext null
                        samples.addAll(crop)
                    }
                }
                val tone = HomeGlassPolicy.text(samples, fallback.tone.foreground, fixedForeground = true)
                if (tone.foreground != fallback.tone.foreground || !HomeGlassPolicy.textPasses(samples, tone)) {
                    return@withContext null
                }
                HomeTextSolution(layout, HomeTextTreatment(tone,
                    feather.copy(x = feather.x - origin.left, y = feather.y - origin.top)))
            }
        }
    }
    return section
}
