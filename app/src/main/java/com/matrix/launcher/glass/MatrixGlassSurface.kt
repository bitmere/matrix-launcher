package com.matrix.launcher

import android.graphics.Paint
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
import androidx.compose.ui.platform.LocalDensity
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
    val corner = if (toolbar) MatrixGlass.toolbarCorner else MatrixLayout.panelCorner
    // Reserve full Liquid Glass strictly for the Favorites dock so Toolbar actions
    // (Search / Live TV / Inputs / Settings) and NowPlaying render in <1 ms on TV GPUs.
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val light = remember { GlassLight() }
    LaunchedEffect(onTreatment) { onTreatment?.invoke(HeaderTreatment.SOLID) }
    Box(
        Modifier
            .clip(shape)
            .background(ToolbarSurfaceFill)
            .border(0.5.dp, ToolbarSurfaceRim, shape)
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

/** Requests a new raster only when the held source, relative crop or lens configuration changes. */
@Composable
private fun rememberToolbarWarp(
    source: MatrixGlassSource?, crop: State<HomeCrop?>, backend: ToolbarWarpBackend?, cornerPx: Float, active: Boolean, quickActions: Boolean = true,
): ToolbarWarpFrame? {
    val prepared = remember(source) { mutableStateOf<ToolbarWarpFrame?>(null) }
    val latestBackend by rememberUpdatedState(backend)
    val latestCorner by rememberUpdatedState(cornerPx)
    val activeNow by rememberUpdatedState(active)
    val request = remember(source, crop, quickActions) {
        computedStateOf {
            val owner = source ?: return@computedStateOf null
            val frost = owner.homeFrost ?: return@computedStateOf null
            val key = frost.key
            if (owner.size.width != key.displayWidth || owner.size.height != key.displayHeight) return@computedStateOf null
            ToolbarWarpRequest(frost.publication, crop.value ?: return@computedStateOf null,
                latestCorner, latestBackend ?: return@computedStateOf null, quickActions)
        }
    }
    LaunchedEffect(source, request) {
        if (source == null) return@LaunchedEffect
        var preparedOnce = false
        collectToolbarWarps({ request.value }, { pending ->
            // Do not stall initial dock glass behind the scroll-settling debounce.
            if (!pending.quickActions && preparedOnce) kotlinx.coroutines.delay(140)
            source.prepareToolbar(pending).also { if (it != null) preparedOnce = true }
        }, discard = { it.bitmap.recycle() },
            canPrepare = { it.backend != ToolbarWarpBackend.AGSL || activeNow }) {
            prepared.value = it
        }
    }
    val currentRequest = request.value
    return prepared.value?.takeIf { frame ->
        frame.request == currentRequest || (
            activeNow &&
                currentRequest != null &&
                source?.homeFrost != null &&
                frame.request.crop == currentRequest.crop &&
                frame.request.backend == currentRequest.backend &&
                frame.request.cornerPx == currentRequest.cornerPx &&
                frame.request.quickActions == currentRequest.quickActions &&
                frame.request.publication.key.identity.startsWith("cinema:") &&
                currentRequest.publication.key.identity.startsWith("cinema:")
            )
    }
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
    val colors = MaterialTheme.colorScheme
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val ambientTint = source?.takeIf { it.decoded != null }?.analysis?.tint
    val dockTint = HomeGlassPolicy.glassTint(colors.surface.toArgb(), ambientTint)
    val fill = if (path == HeaderTreatment.FROST) {
        Color(dockTint).copy(alpha = HomeGlassPolicy.dockTintAlpha)
    } else {
        Color(HomeGlassPolicy.glassTint(colors.primary.toArgb(), ambientTint)).copy(alpha = .06f)
    }
    val preferred = colors.onSurface.toArgb()
    val fallback = GlassContrast.onBase(colors.surface.toArgb(), colors.background.toArgb())
    val dockFrost = source?.homeFrost?.takeIf { path == HeaderTreatment.FROST }
    val dockChrome = remember(dockFrost) { dockFrost?.map?.chrome?.withDim(HomeGlassPolicy.chromeDim) }
    val dockTone = rememberChromeTone(
        dockChrome,
        crop, scrolling, preferred, dockTint, fallback, HomeGlassPolicy.dockTintAlpha.toDouble(),
    )
    val visible = LocalMatrixSurfaceVisible.current
    val cornerPx = with(LocalDensity.current) { MatrixGlass.toolbarCorner.toPx() }
    // Keep the dock lens intact while an in-app dialog covers Home so color/refraction never shift or flash on return.
    val backend = toolbarWarpBackend(LocalMatrixCapabilities.current.material, android.os.Build.VERSION.SDK_INT)
        .takeIf { dockFrost != null }
    val lens = rememberToolbarWarp(source, crop, backend, cornerPx, visible, quickActions = false)
    val warpChrome = remember(lens) { lens?.samples?.withDim(HomeGlassPolicy.chromeDim) }
    val warpTone = rememberChromeTone(
        warpChrome,
        crop, scrolling, preferred, dockTint, fallback, HomeGlassPolicy.dockTintAlpha.toDouble(),
    )
    val solved = if (lens != null && warpTone?.first == lens.request.crop) warpTone else dockTone
    val rim = Color(solved?.second?.rim ?: preferred)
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
    val ambientGlass = path == HeaderTreatment.SOLID && source?.decoded == null &&
        backdrop?.artworkEnabled == true && LocalMatrixCapabilities.current.material != MatrixMaterialQuality.CHEAP
    Box(modifier.onGloballyPositioned {
        dockCoordinates = it
        if (!scrollingNow()) crop.value = it.homeCrop(backdrop)
    }.homeGlass(light, lens?.request?.backend?.treatment ?: path, crop, MatrixGlass.toolbarCorner,
            fill, rim, shadow = true, warp = lens, ambientGlass = ambientGlass, fillForFrame = { size ->
                homeChromeFrameFill(fill, solidFill, solved?.first, solved != null && !scrollingNow(), size)
            }),
    ) {
        // Keep the frosted Liquid Glass dock clean and skip per-frame animated FocusLight gradients on TV GPUs.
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
    shadow: Boolean = false,
    warp: ToolbarWarpFrame? = null,
    ambientGlass: Boolean = false,
    onTreatment: ((HeaderTreatment) -> Unit)? = null,
    fillForFrame: ((Size) -> Color)? = null,
): Modifier {
    val source = LocalMatrixGlassSource.current
    val tier = LocalMatrixCapabilities.current.material
    val shape = remember(corner) { RoundedCornerShape(corner) }
    // Drop-shadow Gaussian blur forces extra offscreen RenderTargets on every frame when
    // FocusLight/QuickActionLens animate inside Toolbar/Dock; the directional Fresnel rim provides clean separation.
    val shadowModifier = Modifier
    val currentFill by rememberUpdatedState(fill)
    val currentWarp by rememberUpdatedState(warp)
    val currentOnTreatment by rememberUpdatedState(onTreatment)
    val currentFillForFrame by rememberUpdatedState(fillForFrame)
    val window = remember { RectF() }
    val panel = remember { RectF() }
    val warpPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val display = if (path != HeaderTreatment.SOLID) source?.size ?: IntSize.Zero else IntSize.Zero
    return then(shadowModifier).clip(shape)
        .onGloballyPositioned { tracker.parent = it }
        .onFocusChanged { tracker.hasFocus = it.hasFocus }.drawWithCache {
        panel.set(0f, 0f, size.width, size.height)
        val rimBase = rim.copy(alpha = 1f)
        // Fade reflected light across the surface with a cached hairline Fresnel lip.
        val reflection = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = if (rimBase == Color.Black) .045f else .095f), Color.Transparent),
            center = Offset.Zero, radius = size.height.coerceAtLeast(1f) * 1.6f)
        val lipWidth = MatrixGlass.edgeWidth.toPx()
        val lipInset = lipWidth * 0.5f
        val lipSize = Size((size.width - lipWidth).coerceAtLeast(0f), (size.height - lipWidth).coerceAtLeast(0f))
        val lipRadius = androidx.compose.ui.geometry.CornerRadius((corner.toPx() - lipInset).coerceAtLeast(0f))
        val lipStyle = Stroke(width = lipWidth)
        val rimStroke = Brush.linearGradient(
            0f to rimBase.copy(alpha = if (rimBase == Color.Black) .10f else .22f),
            .30f to rimBase.copy(alpha = .04f),
            .65f to Color.Transparent,
            1f to rimBase.copy(alpha = if (rimBase == Color.Black) .06f else .12f),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        onDrawWithContent {
            val activeWarp = currentWarp
            val frameFill = currentFillForFrame?.invoke(size) ?: currentFill
            val bounds = crop.value
            val frame = if (display.height > 0 && source != null && bounds != null) {
                val ready = if (path == HeaderTreatment.FROST) source.blurred != null else activeWarp != null
                drawHomeGlassFrame(path, ready, frameFill, drawFill = { drawRect(it) }) { displayed ->
                    if (displayed != HeaderTreatment.FROST && activeWarp != null) {
                        drawIntoCanvas {
                            val blend = if (source.outgoing != null) source.fraction.value else 1f
                            if (blend < 1f) {
                                window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                                source.drawFrost(it.nativeCanvas, window)
                            }
                            warpPaint.alpha = (blend * 255).roundToInt()
                            it.nativeCanvas.drawBitmap(activeWarp.bitmap, null, panel, warpPaint)
                        }
                    } else {
                        window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                        drawIntoCanvas { source.drawFrost(it.nativeCanvas, window, transition = true) }
                    }
                }
            } else {
                drawRect(frameFill)
                HeaderTreatment.SOLID
            }
            if (frame != HeaderTreatment.SOLID || ambientGlass) {
                drawRect(reflection)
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
