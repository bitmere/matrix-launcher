package com.matrix.launcher

import android.graphics.RectF
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal fun LayoutCoordinates.homeCrop(backdrop: MatrixBackdropState?): HomeCrop {
    val origin = backdrop?.coordinates?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
    val offset = positionInWindow() - origin
    return HomeCrop(offset.x, offset.y, offset.x + size.width, offset.y + size.height)
}

internal val LocalMatrixGlassStyle = staticCompositionLocalOf { GlassSurfaceStyle.FROSTED }

/**
 * Turns raw wallpaper/image ambient color into a clean, high-key specular light tint.
 * Caps saturation and lifts brightness so warm wallpapers cast subtle golden glass light
 * instead of turning the whole surface muddy orange or brown.
 */
private fun luminousGlassLight(ambientArgb: Int?): Color {
    if (ambientArgb == null) return Color.White
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(ambientArgb, hsv)
    hsv[1] = hsv[1].coerceAtMost(0.42f)
    hsv[2] = hsv[2].coerceAtLeast(0.92f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

@Composable
private fun unifiedGlassFill(glassStyle: GlassSurfaceStyle, useFrost: Boolean, colors: androidx.tv.material3.ColorScheme): Color =
    when (glassStyle) {
        GlassSurfaceStyle.FROSTED -> if (useFrost) Color.Black.copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.34f)
        GlassSurfaceStyle.CLEAR -> Color.Black.copy(alpha = 0.22f)
        GlassSurfaceStyle.OPAQUE -> Color(HomeGlassPolicy.neutralTint(colors.surface.toArgb())).copy(alpha = 0.92f)
    }

/** Unified Liquid Glass container shared by the top Toolbar, Now Playing card, and Favorites dock. */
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
    val source = LocalMatrixGlassSource.current
    val backdrop = LocalMatrixBackdrop.current
    val glassStyle = LocalMatrixGlassStyle.current
    val colors = MaterialTheme.colorScheme
    val corner = if (toolbar) MatrixGlass.toolbarCorner else MatrixLayout.panelCorner
    val useFrost = glassStyle == GlassSurfaceStyle.FROSTED && path == HeaderTreatment.FROST && source?.blurred != null
    val effectivePath = if (useFrost) HeaderTreatment.FROST else HeaderTreatment.SOLID
    val fill = unifiedGlassFill(glassStyle, useFrost, colors)
    val ambientTint = source?.takeIf { it.decoded != null }?.analysis?.tint
    val rimLight = remember(ambientTint) { luminousGlassLight(ambientTint) }
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val light = remember { GlassLight() }
    val scrollingNow by rememberUpdatedState(scrolling)
    var chromeCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(backdrop, source?.homeFrost) {
        val initial = chromeCoordinates
        if (!scrollingNow() && initial != null && initial.isAttached) {
            crop.value = initial.homeCrop(backdrop)
        }
        snapshotFlow { scrollingNow() }.collect { moving ->
            val coordinates = chromeCoordinates
            if (!moving && coordinates != null && coordinates.isAttached) {
                crop.value = coordinates.homeCrop(backdrop)
            }
        }
    }
    Box(
        Modifier
            .onGloballyPositioned {
                chromeCoordinates = it
                if (!scrollingNow()) crop.value = it.homeCrop(backdrop)
            }
            .homeGlass(
                light,
                effectivePath,
                crop,
                corner,
                fill,
                rimLight,
                drawRim = true,
                clearRim = glassStyle == GlassSurfaceStyle.CLEAR,
                opaqueRim = glassStyle == GlassSurfaceStyle.OPAQUE,
                onTreatment = onTreatment,
                fillForFrame = { fill },
            ),
    ) {
        if (toolbar) {
            LightweightFocusPill(light, rimLight)
        }
        CompositionLocalProvider(LocalLight provides light) { content(CleanToolbarTone) }
    }
}

private val ToolbarPillShape = RoundedCornerShape(50)

private val CleanToolbarTone = HomeGlassPolicy.ChromeTone(
    foreground = HomeGlassPolicy.white,
    fill = HomeGlassPolicy.black,
    fillAlpha = 0.26,
    rim = HomeGlassPolicy.white,
    focusedGlyph = HomeGlassPolicy.white,
)

/** Ultra-light focus indicator pill moved purely on RenderNode (`graphicsLayer`), catching the image's specular tint. */
@Composable
private fun BoxScope.LightweightFocusPill(tracker: GlassLight, rimLight: Color) {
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
    val pillAlpha = animateFloatAsState(
        if (tracker.hasFocus) 1f else 0f,
        if (motion) spring(stiffness = 420f, dampingRatio = 0.86f) else snap(),
        label = "Toolbar pill alpha",
    )
    val pillFill = remember(rimLight) { rimLight.copy(alpha = 0.18f) }
    val pillRim = remember(rimLight) { rimLight.copy(alpha = 0.46f) }
    Box(
        Modifier
            .size(MatrixControlStyle.toolbarButtonSize)
            .graphicsLayer {
                alpha = pillAlpha.value
                val parentWidth = tracker.parent?.size?.width?.toFloat() ?: 0f
                val radius = size.width * 0.5f
                val x = if (parentWidth > 0f) parentWidth * position.value else radius
                val y = positionY.value.takeIf { it > 0f } ?: (8.dp.toPx() + radius)
                translationX = x - radius
                translationY = y - radius
            }
            .background(pillFill, ToolbarPillShape)
            .border(0.75.dp, pillRim, ToolbarPillShape),
    )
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
    val useFrost = glassStyle == GlassSurfaceStyle.FROSTED && path == HeaderTreatment.FROST && source?.blurred != null
    val effectivePath = if (useFrost) HeaderTreatment.FROST else HeaderTreatment.SOLID
    val fill = unifiedGlassFill(glassStyle, useFrost, colors)
    val ambientTint = source?.takeIf { it.decoded != null }?.analysis?.tint
    val rimLight = remember(ambientTint) { luminousGlassLight(ambientTint) }
    val light = remember { GlassLight() }
    val scrollingNow by rememberUpdatedState(scrolling)
    var dockCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(backdrop, source?.homeFrost) {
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
    Box(modifier.onGloballyPositioned {
        dockCoordinates = it
        if (!scrollingNow()) crop.value = it.homeCrop(backdrop)
    }.homeGlass(light, effectivePath, crop, MatrixGlass.toolbarCorner,
            fill, rimLight, drawRim = true,
            clearRim = glassStyle == GlassSurfaceStyle.CLEAR,
            opaqueRim = glassStyle == GlassSurfaceStyle.OPAQUE,
            fillForFrame = { fill }),
    ) {
        CompositionLocalProvider(LocalLight provides light) {
            content()
            LightweightDockFocusRing(light, rimLight, scrolling)
        }
    }
}

@Composable
internal fun rememberGlassRimLight(): Color {
    val ambientTint = LocalMatrixGlassSource.current?.takeIf { it.decoded != null }?.analysis?.tint
    return remember(ambientTint) { luminousGlassLight(ambientTint) }
}

/** Single flowing focus border that hugs exact artwork bounds with zero overshoot on graphicsLayer. */
@Composable
internal fun BoxScope.LightweightDockFocusRing(
    tracker: GlassLight,
    rimLight: Color,
    scrolling: () -> Boolean,
) {
    val motion = LocalMatrixCapabilities.current.transitions
    val density = LocalDensity.current
    val expandPx = with(density) { (MatrixLayout.focusOutlineOffset + MatrixLayout.focusOutlineWidth * 0.5f).toPx() }
    val corner = MatrixLayout.cardCorner + MatrixLayout.focusOutlineOffset + MatrixLayout.focusOutlineWidth * 0.5f
    val posX = remember { Animatable(0f) }
    val posY = remember { Animatable(0f) }
    var snappedOnce by remember { mutableStateOf(false) }
    val ringActive = tracker.hasFocus && tracker.hasTracked && snappedOnce
    val ringAlpha = animateFloatAsState(
        if (ringActive) 1f else 0f,
        if (motion) spring(stiffness = MatrixFocusMotion.stiffness, dampingRatio = MatrixFocusMotion.damping) else snap(),
        label = "Dock ring alpha",
    )
    val ringScale = animateFloatAsState(
        if (ringActive) MatrixLayout.cardFocusScale else 1f,
        if (motion) spring(stiffness = MatrixFocusMotion.stiffness, dampingRatio = MatrixFocusMotion.damping) else snap(),
        label = "Dock ring scale",
    )
    val travel = if (motion) spring<Float>(
        stiffness = MatrixFocusMotion.stiffness,
        dampingRatio = MatrixFocusMotion.damping,
        visibilityThreshold = 0.25f,
    ) else snap()
    val scrollingNow by rememberUpdatedState(scrolling)
    LaunchedEffect(tracker.centerX, tracker.centerY, tracker.hasFocus, tracker.hasTracked) {
        if (!tracker.hasTracked) return@LaunchedEffect
        if (!tracker.hasFocus) {
            snappedOnce = false
            return@LaunchedEffect
        }
        if (!snappedOnce || !motion || scrollingNow()) {
            posX.snapTo(tracker.centerX)
            posY.snapTo(tracker.centerY)
            snappedOnce = true
        } else {
            launch { posX.animateTo(tracker.centerX, travel) }
            launch { posY.animateTo(tracker.centerY, travel) }
        }
    }
    if (!tracker.hasTracked || tracker.targetWidth <= 0f || tracker.targetHeight <= 0f) return
    val ringW = with(density) { (tracker.targetWidth + expandPx * 2f).coerceAtLeast(0f).toDp() }
    val ringH = with(density) { (tracker.targetHeight + expandPx * 2f).coerceAtLeast(0f).toDp() }
    Spacer(
        Modifier
            .size(ringW, ringH)
            .graphicsLayer {
                alpha = if (snappedOnce) ringAlpha.value else 0f
                val s = ringScale.value
                scaleX = s
                scaleY = s
                translationX = posX.value - size.width * 0.5f
                translationY = posY.value - size.height * 0.5f
            }
            .drawWithCache {
                val cornerPx = corner.toPx()
                val strokePx = MatrixLayout.focusOutlineWidth.toPx()
                val spreadPx = MatrixLayout.focusHaloSpread.toPx()
                val innerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx)
                val rimBrush = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.96f),
                    0.28f to rimLight.copy(alpha = 0.92f),
                    0.55f to Color.White.copy(alpha = 0.68f),
                    1f to rimLight.copy(alpha = 0.88f),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                val rimStroke = Stroke(width = strokePx)
                val outerStep = spreadPx * 0.5f
                val halo1Width = outerStep + 2.dp.toPx()
                val halo2Width = outerStep + 1.dp.toPx()
                val halo1Offset = outerStep * 0.45f
                val halo2Offset = outerStep * 0.95f
                val halo1Color = rimLight.copy(alpha = 0.24f)
                val halo2Color = rimLight.copy(alpha = 0.11f)
                onDrawBehind {
                    drawRoundRect(
                        color = halo2Color,
                        topLeft = Offset(-halo2Offset, -halo2Offset),
                        size = Size(size.width + halo2Offset * 2f, size.height + halo2Offset * 2f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx + halo2Offset),
                        style = Stroke(width = halo2Width),
                    )
                    drawRoundRect(
                        color = halo1Color,
                        topLeft = Offset(-halo1Offset, -halo1Offset),
                        size = Size(size.width + halo1Offset * 2f, size.height + halo1Offset * 2f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx + halo1Offset),
                        style = Stroke(width = halo1Width),
                    )
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = innerRadius,
                        style = rimStroke,
                    )
                }
            },
    )
}

internal class GlassLight {
    var hasFocus by mutableStateOf(false)
    var hasTracked by mutableStateOf(false)
    var parent: LayoutCoordinates? = null
    var center by mutableFloatStateOf(.28f)
    var centerX by mutableFloatStateOf(0f)
    var centerY by mutableFloatStateOf(0f)
    var targetWidth by mutableFloatStateOf(0f)
    var targetHeight by mutableFloatStateOf(0f)
    fun track(child: LayoutCoordinates?) {
        val panel = parent ?: return
        if (child == null || !child.isAttached || !panel.isAttached || panel.size.width == 0) return
        val point = panel.localPositionOf(child, Offset(child.size.width * .5f, child.size.height * .5f))
        center = (point.x / panel.size.width).coerceIn(0f, 1f)
        centerX = point.x
        centerY = point.y
        targetWidth = child.size.width.toFloat()
        targetHeight = child.size.height.toFloat()
        hasTracked = true
    }
}

internal val LocalLight = staticCompositionLocalOf<GlassLight?> { null }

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

/** Tracks the exact painted artwork rectangle synchronously on focus change (0-frame lag). */
@Composable
internal fun Modifier.glassArtworkTarget(focused: State<Boolean>, coordinates: Array<LayoutCoordinates?>): Modifier {
    val light = LocalLight.current ?: return this
    return onGloballyPositioned {
        coordinates[0] = it
        if (focused.value) light.track(it)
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
    opaqueRim: Boolean = false,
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
        val peakAlpha = when {
            opaqueRim -> .20f
            clearRim -> .50f
            else -> .40f
        }
        val midAlpha = when {
            opaqueRim -> .08f
            clearRim -> .18f
            else -> .14f
        }
        val tailAlpha = when {
            opaqueRim -> .12f
            clearRim -> .30f
            else -> .24f
        }
        val rimStroke = Brush.linearGradient(
            0f to rimBase.copy(alpha = peakAlpha),
            .35f to rimBase.copy(alpha = midAlpha),
            .65f to if (opaqueRim) Color.Transparent else rimBase.copy(alpha = if (clearRim) .06f else .02f),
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
