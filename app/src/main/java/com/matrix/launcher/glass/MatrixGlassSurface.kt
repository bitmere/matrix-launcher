package com.matrix.launcher

import android.graphics.RectF
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal fun LayoutCoordinates.homeCrop(backdrop: MatrixBackdropState?): HomeCrop {
    val origin = backdrop?.coordinates?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
    val offset = positionInWindow() - origin
    return HomeCrop(offset.x, offset.y, offset.x + size.width, offset.y + size.height)
}

internal val LocalMatrixGlassStyle = staticCompositionLocalOf { GlassSurfaceStyle.FROSTED }

/** Draws only a verified backdrop and tone together. A stale render uses an opaque backing. */
@Composable
internal fun HomeChrome(
    path: HeaderTreatment,
    role: MatrixGlass.Role = MatrixGlass.Role.Toolbar,
    scrolling: () -> Boolean,
    warpBackend: ToolbarWarpBackend? = null,
    active: Boolean = true,
    onTreatment: ((HeaderTreatment) -> Unit)? = null,
    content: @Composable BoxScope.(HomeGlassPolicy.ChromeTone) -> Unit,
) {
    val toolbar = role == MatrixGlass.Role.Toolbar
    val glassStyle = LocalMatrixGlassStyle.current
    val corner = if (toolbar) MatrixGlass.toolbarCorner else MatrixLayout.panelCorner
    // Reserve frosted Liquid Glass strictly for the Favorites dock so Toolbar actions
    // (Search / Live TV / Inputs / Settings) and NowPlaying render in <1 ms on TV GPUs.
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val fill = when (glassStyle) {
        GlassSurfaceStyle.OPAQUE -> ToolbarOpaqueFill
        GlassSurfaceStyle.CLEAR -> ToolbarClearFill
        GlassSurfaceStyle.FROSTED -> ToolbarSurfaceFill
    }
    val rim = when (glassStyle) {
        GlassSurfaceStyle.OPAQUE -> ToolbarOpaqueRim
        GlassSurfaceStyle.CLEAR -> ToolbarClearRim
        GlassSurfaceStyle.FROSTED -> ToolbarSurfaceRim
    }
    val rimWidth = if (glassStyle == GlassSurfaceStyle.CLEAR) 0.75.dp else 0.5.dp
    val light = remember { GlassLight() }
    LaunchedEffect(onTreatment) { onTreatment?.invoke(HeaderTreatment.SOLID) }
    Box(
        Modifier
            .clip(shape)
            .background(fill)
            .border(rimWidth, rim, shape)
            .onGloballyPositioned { light.parent = it }
            .onFocusChanged { light.hasFocus = it.hasFocus },
    ) {
        if (toolbar && light.hasFocus) {
            LightweightFocusPill(light)
        }
        CompositionLocalProvider(LocalLight provides light) { content(CleanToolbarTone) }
    }
}

private val ToolbarPillShape = RoundedCornerShape(50)
private val ToolbarPillFill = Color.White.copy(alpha = 0.18f)
private val ToolbarPillRim = Color.White.copy(alpha = 0.34f)
private val ToolbarSurfaceFill = Color.Black.copy(alpha = 0.42f)
private val ToolbarSurfaceRim = Color.White.copy(alpha = 0.16f)
private val ToolbarClearFill = Color.Black.copy(alpha = 0.28f)
private val ToolbarClearRim = Color.White.copy(alpha = 0.30f)
private val ToolbarOpaqueFill = Color.Black.copy(alpha = 0.90f)
private val ToolbarOpaqueRim = Color.White.copy(alpha = 0.14f)

private val CleanToolbarTone = HomeGlassPolicy.ChromeTone(
    foreground = HomeGlassPolicy.white,
    fill = HomeGlassPolicy.black,
    fillAlpha = 0.42,
    rim = HomeGlassPolicy.white,
    focusedGlyph = HomeGlassPolicy.white,
)

/** Ultra-light focus indicator pill moved purely on RenderNode (`graphicsLayer`), zero BitmapShader/gradients. */
@Composable
private fun BoxScope.LightweightFocusPill(tracker: GlassLight) {
    val motion = LocalMatrixCapabilities.current.transitions
    val travel = if (motion) spring(
        stiffness = MatrixFocusMotion.stiffness,
        dampingRatio = MatrixFocusMotion.damping,
        visibilityThreshold = MatrixFocusMotion.threshold,
    ) else snap()
    val position = animateFloatAsState(
        tracker.center,
        travel,
        visibilityThreshold = MatrixFocusMotion.threshold,
        label = "Toolbar pill x",
    )
    val positionY = animateFloatAsState(
        tracker.centerY,
        travel,
        visibilityThreshold = MatrixFocusMotion.threshold,
        label = "Toolbar pill y",
    )
    Box(
        Modifier
            .size(MatrixControlStyle.toolbarButtonSize)
            .graphicsLayer {
                val parentWidth = tracker.parent?.size?.width?.toFloat() ?: 0f
                val radius = size.width * 0.5f
                val x = if (parentWidth > 0f) parentWidth * position.value else radius
                val y = positionY.value.takeIf { it > 0f } ?: (8.dp.toPx() + radius)
                translationX = x - radius
                translationY = y - radius
            }
            .background(ToolbarPillFill, ToolbarPillShape)
            .border(0.75.dp, ToolbarPillRim, ToolbarPillShape),
    )
}

/** Reuses the last solved colors during scroll, with an opaque backing while the crop is unverified. */
@Composable
private fun rememberChromeTone(
    map: HomeChromeSamples?, crop: State<HomeCrop?>, scrolling: () -> Boolean,
    preferred: Int, tint: Int, fallback: Int, tintStrength: Double, toolbar: Boolean = false,
): Pair<HomeCrop, HomeGlassPolicy.ChromeTone>? {
    val solution = remember(map, preferred, tint, fallback, tintStrength, toolbar) {
        mutableStateOf<Pair<HomeCrop, HomeGlassPolicy.ChromeTone>?>(null)
    }
    val scrollingNow by rememberUpdatedState(scrolling)
    LaunchedEffect(map, solution) {
        if (map == null) {
            solution.value = null
            return@LaunchedEffect
        }
        snapshotFlow { crop.value.takeUnless { scrollingNow() } }.collectLatest { bounds ->
            if (bounds != null && solution.value?.first != bounds) {
                solution.value = withContext(Dispatchers.Default) {
                    map.chromeTone(bounds, preferred, tint, fallback, tintStrength, toolbar)?.let { bounds to it }
                }
            }
        }
    }
    return if (map == null) null else solution.value
}

@Composable
internal fun HomeDockGlass(
    path: HeaderTreatment,
    modifier: Modifier = Modifier,
    scrolling: () -> Boolean = { false },
    content: @Composable BoxScope.() -> Unit,
) {
    val source = LocalMatrixGlassSource.current
    val backdrop = LocalMatrixBackdrop.current
    val glassStyle = LocalMatrixGlassStyle.current
    val colors = MaterialTheme.colorScheme
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val ambientTint = source?.takeIf { it.decoded != null }?.analysis?.tint
    val dockTint = HomeGlassPolicy.glassTint(colors.surface.toArgb(), ambientTint)
    val useFrost = glassStyle == GlassSurfaceStyle.FROSTED && path == HeaderTreatment.FROST
    val effectivePath = if (useFrost) HeaderTreatment.FROST else HeaderTreatment.SOLID
    val fill = when (glassStyle) {
        GlassSurfaceStyle.FROSTED -> if (useFrost) {
            Color(dockTint).copy(alpha = HomeGlassPolicy.dockTintAlpha)
        } else {
            Color(HomeGlassPolicy.glassTint(colors.primary.toArgb(), ambientTint)).copy(alpha = .06f)
        }
        GlassSurfaceStyle.CLEAR -> Color(dockTint).copy(alpha = 0.26f)
        GlassSurfaceStyle.OPAQUE -> Color(dockTint).copy(alpha = 0.92f)
    }
    val preferred = colors.onSurface.toArgb()
    val fallback = GlassContrast.onBase(colors.surface.toArgb(), colors.background.toArgb())
    val dockFrost = source?.homeFrost?.takeIf { useFrost }
    val dockChrome = remember(dockFrost) { dockFrost?.map?.chrome?.withDim(HomeGlassPolicy.chromeDim) }
    val dockTone = rememberChromeTone(
        dockChrome,
        crop, scrolling, preferred, dockTint, fallback, HomeGlassPolicy.dockTintAlpha.toDouble(),
    )
    val rim = if (glassStyle == GlassSurfaceStyle.CLEAR) Color.White else Color(dockTone?.second?.rim ?: preferred)
    val light = remember { GlassLight() }
    val scrollingNow by rememberUpdatedState(scrolling)
    var dockCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(backdrop, dockFrost) {
        val initial = dockCoordinates
        if (!scrollingNow() && initial != null && initial.isAttached) {
            crop.value = initial.homeCrop(backdrop)
        }
        snapshotFlow { scrollingNow() }.collect { moving ->
            val coordinates = dockCoordinates
            if (!moving && coordinates != null && coordinates.isAttached) {
                crop.value = coordinates.homeCrop(backdrop)
            }
        }
    }
    val solidFill = Color(GlassContrast.contrastingBase(preferred))
    val clearRim = glassStyle == GlassSurfaceStyle.CLEAR
    val opaqueRim = glassStyle == GlassSurfaceStyle.OPAQUE
    val drawRim = clearRim || opaqueRim || useFrost || (source?.decoded == null &&
        backdrop?.artworkEnabled == true && LocalMatrixCapabilities.current.material != MatrixMaterialQuality.CHEAP)
    Box(modifier.onGloballyPositioned {
        dockCoordinates = it
        if (!scrollingNow()) crop.value = it.homeCrop(backdrop)
    }.homeGlass(light, effectivePath, crop, MatrixGlass.toolbarCorner,
            fill, rim, drawRim = drawRim, clearRim = clearRim, fillForFrame = { size ->
                if (useFrost) homeChromeFrameFill(fill, solidFill, dockTone?.first, dockTone != null && !scrollingNow(), size)
                else fill
            }),
    ) {
        // Keep the Favorites dock clean and skip per-frame warp rasters and FocusLight gradients on TV GPUs.
        CompositionLocalProvider(LocalLight provides light) { content() }
    }
}

private class GlassLight {
    var hasFocus by mutableStateOf(false)
    var parent: LayoutCoordinates? = null
    var center by mutableFloatStateOf(.28f)
    var centerY by mutableFloatStateOf(0f)
    fun track(child: LayoutCoordinates?) {
        val panel = parent ?: return
        if (child == null || !child.isAttached || !panel.isAttached || panel.size.width == 0) return
        val point = panel.localPositionOf(child, Offset(child.size.width * .5f, child.size.height * .5f))
        center = (point.x / panel.size.width).coerceIn(0f, 1f)
        centerY = point.y
    }
}

private val LocalLight = staticCompositionLocalOf<GlassLight?> { null }

@Composable
internal fun Modifier.glassTarget(): Modifier {
    val light = LocalLight.current ?: return this
    val target = remember { object {
        var coordinates: LayoutCoordinates? = null
        var focused = false
    } }
    return onGloballyPositioned {
        target.coordinates = it
        if (target.focused) light.track(it)
    }.onFocusChanged {
        target.focused = it.isFocused
        if (target.focused) light.track(target.coordinates)
    }
}

@Composable
private fun Modifier.homeGlass(
    tracker: GlassLight,
    path: HeaderTreatment,
    crop: State<HomeCrop?>,
    corner: Dp,
    fill: Color,
    rim: Color,
    drawRim: Boolean = false,
    clearRim: Boolean = false,
    onTreatment: ((HeaderTreatment) -> Unit)? = null,
    fillForFrame: ((Size) -> Color)? = null,
): Modifier {
    val source = LocalMatrixGlassSource.current
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val currentFill by rememberUpdatedState(fill)
    val currentOnTreatment by rememberUpdatedState(onTreatment)
    val currentFillForFrame by rememberUpdatedState(fillForFrame)
    val window = remember { RectF() }
    val display = if (path == HeaderTreatment.FROST) source?.size ?: IntSize.Zero else IntSize.Zero
    return clip(shape)
        .onGloballyPositioned { tracker.parent = it }
        .onFocusChanged { tracker.hasFocus = it.hasFocus }.drawWithCache {
        val rimBase = rim.copy(alpha = 1f)
        val lipWidth = MatrixGlass.edgeWidth.toPx()
        val lipInset = lipWidth * 0.5f
        val lipSize = Size((size.width - lipWidth).coerceAtLeast(0f), (size.height - lipWidth).coerceAtLeast(0f))
        val lipRadius = androidx.compose.ui.geometry.CornerRadius((corner.toPx() - lipInset).coerceAtLeast(0f))
        val lipStyle = Stroke(width = lipWidth)
        val peakAlpha = if (clearRim) .34f else if (rimBase == Color.Black) .10f else .22f
        val tailAlpha = if (clearRim) .20f else if (rimBase == Color.Black) .06f else .12f
        val rimStroke = Brush.linearGradient(
            0f to rimBase.copy(alpha = peakAlpha),
            .35f to rimBase.copy(alpha = if (clearRim) .12f else .04f),
            .65f to if (clearRim) rimBase.copy(alpha = .06f) else Color.Transparent,
            1f to rimBase.copy(alpha = tailAlpha),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        onDrawWithContent {
            val frameFill = currentFillForFrame?.invoke(size) ?: currentFill
            val bounds = crop.value
            val frame = if (display.height > 0 && source != null && bounds != null) {
                drawHomeGlassFrame(path, source.blurred != null, frameFill, drawFill = { drawRect(it) }) {
                    window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                    drawIntoCanvas { source.drawFrost(it.nativeCanvas, window, transition = true) }
                }
            } else {
                drawRect(frameFill)
                HeaderTreatment.SOLID
            }
            if (frame != HeaderTreatment.SOLID || drawRim) {
                drawRoundRect(
                    brush = rimStroke,
                    topLeft = Offset(lipInset, lipInset),
                    size = lipSize,
                    cornerRadius = lipRadius,
                    style = lipStyle,
                )
            }
            drawContent()
            currentOnTreatment?.invoke(frame)
        }
    }
}

internal fun homeChromeFrameFill(fill: Color, solid: Color, solvedCrop: HomeCrop?, verified: Boolean, size: Size): Color {
    if (solvedCrop == null) return fill
    return if (verified && solvedCrop.width.roundToInt() == size.width.roundToInt() &&
        solvedCrop.height.roundToInt() == size.height.roundToInt()) fill else solid
}

/** Paints the clipped backdrop and fill, returning the material that actually reached the canvas. */
internal inline fun DrawScope.drawHomeGlassFrame(
    path: HeaderTreatment, ready: Boolean, fill: Color, drawFill: (Color) -> Unit, drawBackdrop: (HeaderTreatment) -> Unit,
): HeaderTreatment {
    val displayed = if (path != HeaderTreatment.SOLID && ready && fill.alpha < 1f) path else HeaderTreatment.SOLID
    if (displayed != HeaderTreatment.SOLID) clipRect { drawBackdrop(displayed) }
    drawFill(fill)
    return displayed
}
