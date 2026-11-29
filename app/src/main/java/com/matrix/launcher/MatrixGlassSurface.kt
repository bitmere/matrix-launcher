package com.matrix.launcher

import android.graphics.LinearGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private val toolbarBlur = HazeBlurStyle {
    blurRadius(14.dp)
    alpha(HomeGlassPolicy.liveOpacity)
    noiseFactor(0f)
    colorEffects(emptyList())
}

internal fun LayoutCoordinates.homeCrop(backdrop: MatrixBackdropState?): HomeCrop {
    val origin = backdrop?.coordinates?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
    val offset = positionInWindow() - origin
    return HomeCrop(offset.x, offset.y, offset.x + size.width, offset.y + size.height)
}

@Composable
internal fun HomeChrome(
    path: HeaderTreatment,
    role: MatrixGlass.Role = MatrixGlass.Role.Toolbar,
    haze: HazeState? = null,
    scrolling: () -> Boolean = { false },
    content: @Composable BoxScope.(HomeGlassPolicy.ChromeTone) -> Unit,
) {
    val source = LocalMatrixGlassSource.current
    val backdrop = LocalMatrixBackdrop.current
    val map = if (path == HeaderTreatment.SOLID) null else source?.homeWallpaper
    val colors = MaterialTheme.colorScheme
    val preferred = colors.onSurface.toArgb()
    val fallback = GlassContrast.onBase(colors.surface.toArgb(), colors.background.toArgb())
    val tint = HomeGlassPolicy.neutralTint(colors.primary.toArgb())
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val fallbackTone = remember(preferred, tint, fallback) {
        HomeGlassPolicy.chrome(intArrayOf(), preferred, tint, fallback)
    }
    val solution = remember(map, path, preferred, fallback, tint) {
        mutableStateOf<Pair<HomeCrop, HomeGlassPolicy.ChromeTone>?>(null)
    }
    val scrollingNow by rememberUpdatedState(scrolling)
    LaunchedEffect(map, path, solution) {
        if (map == null) return@LaunchedEffect
        snapshotFlow { crop.value.takeUnless { scrollingNow() } }.collectLatest { bounds ->
            if (bounds != null) solution.value = withContext(Dispatchers.Default) {
                val rim = HomeCrop(bounds.left, bounds.top, bounds.left + bounds.width * .35f,
                    bounds.top + bounds.height * .25f)
                bounds to HomeGlassPolicy.chrome(map.sample(bounds, path), preferred, tint, fallback, map.sample(rim, path))
            }
        }
    }
    val solved = solution.value
    val current = solved?.second ?: fallbackTone
    val toolbar = role == MatrixGlass.Role.Toolbar
    val corner = if (toolbar) MatrixGlass.toolbarCorner else MatrixLayout.panelCorner
    Box(Modifier.onGloballyPositioned { crop.value = it.homeCrop(backdrop) }
        .homeGlass(path, crop, corner, Color(current.fill).copy(alpha = current.fillAlpha.toFloat()),
            Color(current.rim).copy(alpha = HomeGlassPolicy.rimAlpha), haze, shadow = toolbar, fillForFrame = {
                val size = source?.size
                if (solved != null && (scrollingNow() || crop.value != solved.first || source?.homeWallpaper !== map ||
                        size == null || map == null || size.width != map.width || size.height != map.height)) {
                    Color(GlassContrast.contrastingBase(current.foreground))
                } else null
            })) {
        content(current)
    }
}

@Composable
internal fun HomeDockGlass(path: HeaderTreatment, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val backdrop = LocalMatrixBackdrop.current
    val colors = MaterialTheme.colorScheme
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    Box(modifier.onGloballyPositioned { crop.value = it.homeCrop(backdrop) }
        .homeGlass(path, crop, MatrixGlass.toolbarCorner,
            Color(HomeGlassPolicy.neutralTint(colors.primary.toArgb())).copy(alpha = .06f),
            colors.onSurface.copy(alpha = .11f)), content = content)
}

@Composable
private fun Modifier.homeGlass(
    path: HeaderTreatment,
    crop: State<HomeCrop?>,
    corner: Dp,
    fill: Color,
    rim: Color,
    haze: HazeState? = null,
    shadow: Boolean = false,
    fillForFrame: (() -> Color?)? = null,
): Modifier {
    val source = LocalMatrixGlassSource.current
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val shadowModifier = if (shadow) Modifier.dropShadow(shape, Shadow(radius = 6.dp,
        color = Color.Black.copy(alpha = .12f), offset = DpOffset(0.dp, 2.dp))) else Modifier
    return then(shadowModifier).clip(shape)
        .then(if (path == HeaderTreatment.LIVE && haze != null)
            Modifier.hazeBlur(input = HazeInput.Sources(haze), style = toolbarBlur) else Modifier)
        .drawWithCache {
            val display = if (path == HeaderTreatment.FROST) source?.size ?: IntSize.Zero else IntSize.Zero
            val window = RectF()
            val dim = if (display.height > 0) {
                val stops = (source?.key?.dim ?: GlassDim()).stops
                ShaderBrush(LinearGradient(0f, 0f, 0f, display.height.toFloat(), stops, null, Shader.TileMode.CLAMP))
            } else null
            val edge = Brush.linearGradient(0f to rim, .60f to rim.copy(alpha = 0f),
                end = Offset(size.width * .38f, size.height))
            onDrawWithContent {
                if (dim != null && source != null) {
                    val bounds = crop.value
                    if (bounds != null) drawHomeFrost(path, source.blurred != null) {
                        window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                        drawIntoCanvas { source.drawFrost(it.nativeCanvas, window, transition = false) }
                        translate(-bounds.left, -bounds.top) {
                            drawRect(dim, topLeft = Offset(bounds.left, bounds.top), size = size)
                        }
                    }
                }
                drawRect(fillForFrame?.invoke() ?: fill)
                drawContent()
                val stroke = MatrixGlass.edgeWidth.toPx()
                // The clip retains the inside half of the perimeter stroke.
                drawRoundRect(edge, cornerRadius = CornerRadius(corner.toPx()), style = Stroke(stroke * 2))
            }
        }
}

internal inline fun DrawScope.drawHomeFrost(path: HeaderTreatment, frostReady: Boolean, draw: () -> Unit) {
    if (path == HeaderTreatment.FROST && frostReady) clipRect { draw() }
}
