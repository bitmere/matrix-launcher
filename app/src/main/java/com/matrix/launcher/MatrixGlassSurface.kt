package com.matrix.launcher

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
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
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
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
    val source = LocalMatrixGlassSource.current
    val backdrop = LocalMatrixBackdrop.current
    val frost = source?.homeFrost?.takeIf { path == HeaderTreatment.FROST }
    val colors = MaterialTheme.colorScheme
    val preferred = colors.onSurface.toArgb()
    val fallback = GlassContrast.onBase(colors.surface.toArgb(), colors.background.toArgb())
    val ambientTint = source?.takeIf { it.decoded != null }?.analysis?.tint
    val tint = if (role == MatrixGlass.Role.Toolbar) HomeGlassPolicy.black
        else HomeGlassPolicy.glassTint(colors.primary.toArgb(), ambientTint)
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val toolbar = role == MatrixGlass.Role.Toolbar
    val tintStrength = if (toolbar) HomeGlassPolicy.toolbarTintAlpha
        else HomeGlassPolicy.tintAlpha
    val corner = if (toolbar) MatrixGlass.toolbarCorner else MatrixLayout.panelCorner
    val cornerPx = with(LocalDensity.current) { corner.toPx() }
    val fallbackTone = remember(preferred, tint, fallback) {
        HomeGlassPolicy.chrome(emptyList(), preferred, tint, fallback)
    }
    val scrollingNow by rememberUpdatedState(scrolling)
    val chromeDim = HomeGlassPolicy.chromeDim
    val frostChrome = remember(frost, chromeDim) { frost?.map?.chrome?.withDim(chromeDim) }
    val frostTone = rememberChromeTone(frostChrome, crop, scrollingNow, preferred, tint, fallback, tintStrength, toolbar)
    val warp = if (toolbar) {
        rememberToolbarWarp(source, crop, warpBackend.takeIf { frost != null }, cornerPx, active)
    } else null
    val warpChrome = remember(warp, chromeDim) { warp?.samples?.withDim(chromeDim) }
    val warpTone = rememberChromeTone(warpChrome, crop, scrollingNow, preferred, tint, fallback, tintStrength, toolbar)
    // Keep the image and its own tone paired. Keep the settled colors while drawing a solid scroll frame.
    val warped = warp?.takeIf { warpTone?.first == it.request.crop }
    val pendingToolbar = toolbar && frost != null && frostTone == null && warped == null && active
    val treatment = homeChromeTreatment(warped?.request?.backend, frostTone != null || pendingToolbar, active)
    val solved = when (treatment) {
        HeaderTreatment.CPU_WARP, HeaderTreatment.AGSL_WARP -> warpTone
        HeaderTreatment.FROST -> frostTone
        HeaderTreatment.SOLID -> null
    }
    val current = solved?.second ?: if (pendingToolbar) {
        // The outgoing and incoming pictures may span the full luminance range.
        HomeGlassPolicy.ChromeTone(HomeGlassPolicy.white, HomeGlassPolicy.black,
            HomeGlassPolicy.black, .68, HomeGlassPolicy.white)
    } else fallbackTone
    fun verified() = solved != null && source != null && frost != null && source.homeFrost === frost &&
        crop.value == solved.first && source.size.width == frost.key.displayWidth &&
        source.size.height == frost.key.displayHeight
    val paintedWarp = warped?.takeIf { treatment == it.request.backend.treatment }
    // The prepared lens already contains the frost. Its measured pixels determine
    // contrast once settled. Only transitions need the conservative composite below.
    val fill = Color(current.fill).copy(alpha = current.fillAlpha.toFloat())
    val solidFill = Color(GlassContrast.contrastingBase(current.foreground))

    val light = remember { GlassLight() }
    Box(Modifier.onGloballyPositioned { crop.value = it.homeCrop(backdrop) }
        .homeGlass(light, treatment, crop, corner, fill, Color(current.rim),
            shadow = true, warp = paintedWarp, onTreatment = onTreatment, fillForFrame = { size ->
                if (toolbar && source?.outgoing != null && !scrollingNow()) {
                    val safeAlpha = maxOf(.68f, fill.alpha)
                    fill.copy(alpha = safeAlpha + (fill.alpha - safeAlpha) * source.fraction.value)
                } else homeChromeFrameFill(fill, solidFill, solved?.first, verified() && !scrollingNow(), size)
            })) {
        FocusLight(light, treatment)
        if (toolbar && light.hasFocus) QuickActionLens(light, paintedWarp)
        CompositionLocalProvider(LocalLight provides light) { content(current) }
    }
}

/** Reuses the last solved colors during scroll, with an opaque backing while the crop is unverified. */
@Composable
private fun rememberChromeTone(
    map: HomeChromeSamples?, crop: State<HomeCrop?>, scrolling: () -> Boolean,
    preferred: Int, tint: Int, fallback: Int, tintStrength: Double, toolbar: Boolean = false,
): Pair<HomeCrop, HomeGlassPolicy.ChromeTone>? {
    if (map == null) return null
    val solution = remember(map, preferred, tint, fallback, tintStrength, toolbar) {
        mutableStateOf<Pair<HomeCrop, HomeGlassPolicy.ChromeTone>?>(null)
    }
    val scrollingNow by rememberUpdatedState(scrolling)
    LaunchedEffect(map, solution) {
        snapshotFlow { crop.value.takeUnless { scrollingNow() } }.collectLatest { bounds ->
            if (bounds != null && solution.value?.first != bounds) {
                solution.value = withContext(Dispatchers.Default) {
                    map.chromeTone(bounds, preferred, tint, fallback, tintStrength, toolbar)?.let { bounds to it }
                }
            }
        }
    }
    return solution.value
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
        collectToolbarWarps({ request.value }, { pending ->
            if (!pending.quickActions) kotlinx.coroutines.delay(140)
            source.prepareToolbar(pending)
        }, discard = { it.bitmap.recycle() },
            canPrepare = { it.backend != ToolbarWarpBackend.AGSL || activeNow }) {
            prepared.value = it
        }
    }
    return prepared.value?.takeIf { it.request == request.value }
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
    val rim = Color(dockTone?.second?.rim ?: preferred)
    val visible = LocalMatrixSurfaceVisible.current
    val cornerPx = with(LocalDensity.current) { MatrixGlass.toolbarCorner.toPx() }
    // The dock moves with the list. Only prepare a lens after its bounds settle.
    val backend = ToolbarWarpBackend.CPU.takeIf {
        visible && dockFrost != null && android.os.Build.VERSION.SDK_INT >= 31
    }
    val lens = rememberToolbarWarp(source, crop, backend, cornerPx, visible, quickActions = false)
    val light = remember { GlassLight() }
    Box(modifier.onGloballyPositioned { if (!scrolling()) crop.value = it.homeCrop(backdrop) }
        .homeGlass(light, lens?.request?.backend?.treatment ?: path, crop, MatrixGlass.toolbarCorner,
            fill, rim, shadow = true, warp = lens),
    ) {
        FocusLight(light, path)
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

/** A single lens follows D-pad focus. Its source is the already prepared toolbar,
 * so moving it never decodes wallpaper or requests another CPU or GPU raster. */
@Composable
private fun BoxScope.QuickActionLens(tracker: GlassLight, lens: ToolbarWarpFrame?) {
    val motion = LocalMatrixCapabilities.current.transitions
    val position = animateFloatAsState(tracker.center,
        if (motion) tween(230) else androidx.compose.animation.core.snap(), label = "Quick action lens")
    val source = LocalMatrixGlassSource.current
    Spacer(Modifier.matchParentSize().drawWithCache {
        val radius = MatrixControlStyle.toolbarButtonSize.toPx() * .5f
        val origin = Offset(radius, radius)
        val diameter = radius * 2f
        val circle = android.graphics.Path().apply {
            addCircle(radius, radius, radius, android.graphics.Path.Direction.CW)
        }
        val dest = RectF()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val edge = Brush.radialGradient(
            0f to Color.Transparent, .56f to Color.Transparent,
            .79f to Color(0x26CCEDFF), .94f to Color(0x61F1FAFF), 1f to Color(0x15FFFFFF),
            center = origin, radius = radius)
        val glints = Brush.linearGradient(
            0f to Color.White, .26f to Color(0x8DE8F6FF), .49f to Color.Transparent,
            .72f to Color(0x46D5EFFF), 1f to Color.White,
            start = Offset.Zero, end = Offset(diameter, diameter))
        val lip = Stroke(1.dp.toPx())
        val top = Brush.radialGradient(listOf(Color(0xAAFFFFFF), Color.Transparent),
            center = Offset(radius * .62f, radius * .13f), radius = radius * .6f)
        onDrawBehind {
            val x = size.width * position.value
            val y = tracker.centerY.takeIf { it > 0f } ?: (8.dp.toPx() + radius)
            withTransform({ translate(x - radius, y - radius) }) {
                val bitmap = lens?.bitmap
                if (bitmap != null && source?.outgoing == null) {
                    // Anchor magnification at the selected icon and sample only the toolbar.
                    val zoom = 1.34f
                    val left = radius - x * zoom
                    val upper = radius - y * zoom
                    dest.set(left, upper, left + size.width * zoom, upper + size.height * zoom)
                    drawIntoCanvas { wrapper ->
                        val canvas = wrapper.nativeCanvas
                        val save = canvas.save()
                        try {
                            canvas.clipPath(circle)
                            canvas.drawBitmap(bitmap, null, dest, paint)
                        } finally {
                            canvas.restoreToCount(save)
                        }
                    }
                    drawCircle(Color.Black.copy(alpha = .18f), radius, origin)
                }
                drawCircle(edge, radius, origin)
                drawCircle(top, radius, origin)
                drawCircle(glints, radius - lip.width / 2, origin, style = lip)
            }
        }
    })
}

/** Animate the glints independently of wallpaper sampling, panel contrast and card layout. */
@Composable
private fun BoxScope.FocusLight(tracker: GlassLight, path: HeaderTreatment) {
    if (path == HeaderTreatment.SOLID || !LocalMatrixSurfaceVisible.current ||
        !LocalMatrixCapabilities.current.transitions) return
    val lightX = animateFloatAsState(tracker.center, tween(380), label = "Glass focus")
    val intensity = animateFloatAsState(if (tracker.hasFocus) 1f else 0f, tween(240), label = "Glass light")
    Spacer(Modifier.matchParentSize().drawWithCache {
        val radius = size.height.coerceAtLeast(1f)
        val focusLight = Brush.radialGradient(
            0f to Color(0x68FFF9EC), .28f to Color(0x32F1FAFF), 1f to Color.Transparent,
            center = Offset.Zero, radius = radius)
        fun DrawScope.reflect(x: Float, y: Float, strength: Float, depth: Float) {
            withTransform({
                translate(x, y)
                scale(1.24f, depth, Offset.Zero)
            }) {
                drawRect(focusLight, Offset(-radius, -radius), Size(radius * 2f, radius * 2f), alpha = strength)
            }
        }
        onDrawBehind {
            val light = intensity.value
            if (light > 0f) {
                val x = lightX.value * size.width
                reflect(x - radius * .18f, 0f, light * .82f, .22f)
                reflect(x + radius * .18f, size.height, light * .55f, .16f)
            }
        }
    })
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
    onTreatment: ((HeaderTreatment) -> Unit)? = null,
    fillForFrame: ((Size) -> Color)? = null,
): Modifier {
    val source = LocalMatrixGlassSource.current
    val shape = remember(corner) { RoundedCornerShape(corner) }
    val shadowModifier = if (shadow) Modifier.dropShadow(shape, Shadow(radius = 6.dp,
        color = Color.Black.copy(alpha = .16f), offset = DpOffset(0.dp, 2.dp))) else Modifier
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
        // Fade reflected light across the surface without a separate perimeter stroke.
        val reflection = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = if (rimBase == Color.Black) .045f else .095f), Color.Transparent),
            center = Offset.Zero, radius = size.height.coerceAtLeast(1f) * 1.6f)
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
            if (frame != HeaderTreatment.SOLID) {
                drawRect(reflection)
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
