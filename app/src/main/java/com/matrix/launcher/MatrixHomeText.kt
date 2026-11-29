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
    bandCount: Int,
    private val shadowRadius: Float,
    private val shadowOffset: Float,
    preferred: Int,
) {
    internal val bands = mutableStateListOf(*arrayOfNulls<HomeCrop>(bandCount))
    internal var origin by mutableStateOf<HomeCrop?>(null)
    internal var treatment by mutableStateOf(HomeTextTreatment(HomeGlassPolicy.TextTone(preferred)))
    val color get() = Color(treatment.tone.foreground)

    fun style(base: TextStyle): TextStyle {
        val shadow = GlassContrast.contrastingBase(treatment.tone.foreground)
        return base.copy(shadow = Shadow(Color(shadow).copy(alpha = if (shadow == HomeGlassPolicy.black) .75f else .48f),
            offset = Offset(0f, shadowOffset), blurRadius = shadowRadius))
    }

    fun band(index: Int): Modifier = Modifier.onGloballyPositioned { bands[index] = it.homeCrop(backdrop) }

    fun background(limitToRow: Boolean = false): Modifier = Modifier.onGloballyPositioned { origin = it.homeCrop(backdrop) }.drawWithCache {
        val (tone, feather) = treatment
        if (feather == null || tone.opacity == 0.0) return@drawWithCache onDrawBehind {}
        val (centerX, centerY) = feather
        val alpha = tone.opacity.toFloat()
        fun stops(color: Color, opacity: Float) =
            floatArrayOf(0f, .8f, 1f, .8f, 0f).map { color.copy(alpha = it * opacity).toArgb() }.toIntArray()
        val horizontal = LinearGradient(centerX - feather.radiusX, 0f, centerX + feather.radiusX, 0f,
            stops(Color(tone.backdrop), alpha), null, Shader.TileMode.CLAMP)
        val vertical = LinearGradient(0f, centerY - feather.radiusY, 0f, centerY + feather.radiusY,
            stops(Color.White, 1f), null, Shader.TileMode.CLAMP)
        val brush = ShaderBrush(ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN))
        val region = Rect(centerX - feather.radiusX, centerY - feather.radiusY,
            centerX + feather.radiusX, centerY + feather.radiusY)
        val paintBounds = if (limitToRow) region.intersect(Rect(Offset.Zero, size)) else region
        onDrawBehind {
            if (!paintBounds.isEmpty) drawRect(brush, topLeft = paintBounds.topLeft, size = paintBounds.size)
        }
    }
}

internal data class HomeTextTreatment(
    val tone: HomeGlassPolicy.TextTone,
    val feather: HomeTextFeather? = null,
)

@Composable
internal fun rememberHomeTextSection(
    preferred: Color,
    targets: List<Double> = listOf(GlassContrast.text),
    scrolling: () -> Boolean = { false },
    artworkBackdrop: Boolean = false,
): HomeTextSection {
    val backdrop = LocalMatrixBackdrop.current
    val map = LocalMatrixGlassSource.current?.homeWallpaper
    val cheap = LocalMatrixCapabilities.current.material == MatrixMaterialQuality.CHEAP
    val density = LocalDensity.current
    val preferredArgb = preferred.toArgb()
    val scrollingNow by rememberUpdatedState(scrolling)
    val section = remember(map, preferredArgb, backdrop, density, targets, cheap, artworkBackdrop) {
        with(density) { HomeTextSection(backdrop, targets.size, 2.5.dp.toPx(), 1.dp.toPx(), preferredArgb) }
    }
    val minRadiusX = with(density) { 80.dp.toPx() }
    val minRadiusY = with(density) { 32.dp.toPx() }
    LaunchedEffect(section) {
        snapshotFlow {
            val origin = section.origin
            val bands = section.bands.toList()
            if (origin == null || scrollingNow() || bands.any { it == null }) null else origin to bands.filterNotNull()
        }.collectLatest { measured ->
            if (measured == null) return@collectLatest
            val (origin, bands) = measured
            section.treatment = withContext(Dispatchers.Default) {
                val range = HomeCrop(bands.minOf { it.left }, bands.minOf { it.top },
                    bands.maxOf { it.right }, bands.maxOf { it.bottom })
                val feather = HomeTextFeather((range.left + range.right) / 2, (range.top + range.bottom) / 2,
                    range.width.coerceAtLeast(minRadiusX), range.height.coerceAtLeast(minRadiusY))
                val samples = bands.flatMapIndexed { index, band ->
                    map?.textSamples(band, targets[index], feather) ?: run {
                        val base = backdrop?.base ?: HomeGlassPolicy.black
                        val bright = if (artworkBackdrop && !cheap) {
                            // Bound all three artwork lobes without following their focus-driven palette.
                            listOf(84, 65, 30).fold(base) { pixel, alpha ->
                                GlassContrast.over(HomeGlassPolicy.white, alpha / 255.0, pixel)
                            }
                        } else base
                        val dark = if (artworkBackdrop && !cheap) {
                            listOf(84, 65, 30).fold(base) { pixel, alpha ->
                                GlassContrast.over(HomeGlassPolicy.black, alpha / 255.0, pixel)
                            }
                        } else base
                        listOf(dark, bright).map { HomeGlassPolicy.TextSample(it, targets[index],
                            feather.weight(band.left, band.top).coerceAtMost(feather.weight(band.right, band.bottom))) }
                    }
                }
                HomeTextTreatment(HomeGlassPolicy.text(samples, preferredArgb),
                    feather.copy(x = feather.x - origin.left, y = feather.y - origin.top))
            }
        }
    }
    return section
}
