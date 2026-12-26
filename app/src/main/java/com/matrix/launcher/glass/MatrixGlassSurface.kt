package com.matrix.launcher

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
    val tint = if (role == MatrixGlass.Role.Toolbar) {
        HomeGlassPolicy.glassTint(HomeGlassPolicy.black, ambientTint, ambientWeight = 0.24)
    } else HomeGlassPolicy.glassTint(colors.primary.toArgb(), ambientTint)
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
            shadow = true, warp = paintedWarp, solidFallback = solidFill, onTreatment = onTreatment, fillForFrame = { size ->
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
    // The dock moves with the list. Only prepare a lens after its bounds settle.
    val backend = toolbarWarpBackend(LocalMatrixCapabilities.current.material, android.os.Build.VERSION.SDK_INT)
        .takeIf { visible && dockFrost != null }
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
    Box(modifier.onGloballyPositioned {
        dockCoordinates = it
        if (!scrollingNow()) crop.value = it.homeCrop(backdrop)
    }.homeGlass(light, lens?.request?.backend?.treatment ?: path, crop, MatrixGlass.toolbarCorner,
            fill, rim, shadow = true, warp = lens, solidFallback = solidFill, fillForFrame = { size ->
                homeChromeFrameFill(fill, solidFill, solved?.first, solved != null && !scrollingNow(), size)
            }),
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

/** A single liquid lens follows D-pad focus using a cached BitmapShader (no clipPath),
 * a clipped hairline Fresnel rim, and subtle motion stretch between icons. */
@Composable
private fun BoxScope.QuickActionLens(tracker: GlassLight, lens: ToolbarWarpFrame?) {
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
        label = "Quick action lens",
    )
    val positionY = animateFloatAsState(
        tracker.centerY,
        travel,
        visibilityThreshold = MatrixFocusMotion.threshold,
        label = "Quick action lens y",
    )
    val source = LocalMatrixGlassSource.current
    val shaderMatrix = remember { android.graphics.Matrix() }
    val cachedSource = remember { arrayOfNulls<android.graphics.Bitmap>(1) }
    val cachedShader = remember { arrayOfNulls<android.graphics.BitmapShader>(1) }
    Spacer(Modifier.matchParentSize().drawWithCache {
        val radius = MatrixControlStyle.toolbarButtonSize.toPx() * .5f
        val origin = Offset(radius, radius)
        val diameter = radius * 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val edge = Brush.radialGradient(
            0f to Color.Transparent, .70f to Color.Transparent,
            .88f to Color(0x18CBEBFF), .97f to Color(0x38F2F8FF), 1f to Color(0x0DFFFFFF),
            center = origin, radius = radius)
        val lip = Stroke(0.75.dp.toPx())
        // Directional Fresnel hairline: bright top-left glint, near-transparent sides, soft bounce.
        val glints = Brush.linearGradient(
            0f to Color(0x94F2F8FF), .24f to Color(0x3AE8F6FF), .48f to Color(0x0AFFFFFF),
            .74f to Color(0x16D5EFFF), 1f to Color(0x48FFFFFF),
            start = Offset.Zero, end = Offset(diameter, diameter))
        val top = Brush.radialGradient(listOf(Color(0x5CF6FBFF), Color.Transparent),
            center = Offset(radius * .62f, radius * .15f), radius = radius * .52f)
        val innerShadow = Brush.radialGradient(
            0f to Color.Transparent, .76f to Color.Transparent, 1f to Color(0x1A000000),
            center = Offset(radius * .92f, radius * .86f), radius = radius)
        onDrawBehind {
            val x = size.width * position.value
            val y = positionY.value.takeIf { it > 0f } ?: (8.dp.toPx() + radius)
            val travel = if (motion && size.width > 0f) kotlin.math.abs(tracker.center - position.value) else 0f
            val stretchX = (1f + travel * 0.45f).coerceAtMost(1.10f)
            val squeezeY = (1f / kotlin.math.sqrt(stretchX)).coerceAtLeast(0.95f)
            withTransform({
                translate(x - radius, y - radius)
                scale(stretchX, squeezeY, origin)
            }) {
                val bitmap = lens?.bitmap
                if (bitmap != null) {
                    paint.alpha = if (source?.outgoing != null) (source.fraction.value * 255).roundToInt().coerceIn(0, 255) else 255
                    val zoom = 1.30f
                    val scaleX = (size.width * zoom) / bitmap.width.coerceAtLeast(1)
                    val scaleY = (size.height * zoom) / bitmap.height.coerceAtLeast(1)
                    val left = radius - x * zoom
                    val upper = radius - y * zoom
                    if (cachedSource[0] !== bitmap) {
                        cachedSource[0] = bitmap
                        cachedShader[0] = android.graphics.BitmapShader(
                            bitmap, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                    }
                    cachedShader[0]?.let { shader ->
                        shaderMatrix.reset()
                        shaderMatrix.setScale(scaleX, scaleY)
                        shaderMatrix.postTranslate(left, upper)
                        shader.setLocalMatrix(shaderMatrix)
                        paint.shader = shader
                        drawIntoCanvas { wrapper ->
                            wrapper.nativeCanvas.drawCircle(radius, radius, radius, paint)
                        }
                    }
                    drawCircle(innerShadow, radius, origin)
                }
                drawCircle(edge, radius, origin)
                drawCircle(top, radius, origin)
                drawCircle(glints, radius - lip.width * 0.5f, origin, style = lip)
            }
        }
    })
}

/** Animate tight specular rim glints independently of wallpaper sampling, contrast and layout. */
@Composable
private fun BoxScope.FocusLight(tracker: GlassLight, path: HeaderTreatment) {
    val motion = LocalMatrixCapabilities.current.transitions
    val visible = LocalMatrixSurfaceVisible.current
    val lightX = animateFloatAsState(
        tracker.center,
        if (motion) spring(
            stiffness = MatrixFocusMotion.stiffness,
            dampingRatio = MatrixFocusMotion.damping,
            visibilityThreshold = MatrixFocusMotion.threshold,
        ) else snap(),
        visibilityThreshold = MatrixFocusMotion.threshold,
        label = "Glass focus",
    )
    val intensity = animateFloatAsState(
        if (tracker.hasFocus) 1f else 0f,
        if (motion) tween(200) else snap(),
        label = "Glass light",
    )
    if (path == HeaderTreatment.SOLID || !visible) return
    Spacer(Modifier.matchParentSize().drawWithCache {
        val radius = size.height.coerceAtLeast(1f)
        val focusLight = Brush.radialGradient(
            0f to Color(0x72F4F9FF), .24f to Color(0x2EE6F3FF), 1f to Color.Transparent,
            center = Offset.Zero, radius = radius)
        fun DrawScope.reflect(x: Float, y: Float, strength: Float, depth: Float) {
            withTransform({
                translate(x, y)
                scale(1.18f, depth, Offset.Zero)
            }) {
                drawRect(focusLight, Offset(-radius, -radius), Size(radius * 2f, radius * 2f), alpha = strength)
            }
        }
        onDrawBehind {
            val light = intensity.value
            if (light > 0f) {
                val x = lightX.value * size.width
                reflect(x - radius * .14f, 0f, light * .78f, .11f)
                reflect(x + radius * .14f, size.height, light * .44f, .08f)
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
    solidFallback: Color = fill.copy(alpha = 1f),
    onTreatment: ((HeaderTreatment) -> Unit)? = null,
    fillForFrame: ((Size) -> Color)? = null,
): Modifier {
    val source = LocalMatrixGlassSource.current
    val tier = LocalMatrixCapabilities.current.material
    val transitions = LocalMatrixCapabilities.current.transitions
    val shape = remember(corner) { RoundedCornerShape(corner) }
    // Drop-shadow blur allocates extra scratch render targets on unqualified (STATIC) TV GPUs.
    val shadowModifier = if (shadow && tier == MatrixMaterialQuality.FULL) Modifier.dropShadow(shape, Shadow(radius = 6.dp,
        color = Color.Black.copy(alpha = .16f), offset = DpOffset(0.dp, 2.dp))) else Modifier
    val glassActive = path != HeaderTreatment.SOLID && source?.blurred != null && fill.alpha < 1f
    val glassReveal = animateFloatAsState(
        targetValue = if (glassActive) 1f else 0f,
        animationSpec = if (transitions) tween(320, easing = FastOutSlowInEasing) else snap(),
        label = "Liquid glass reveal",
    )
    val currentFill by rememberUpdatedState(fill)
    val currentSolidFallback by rememberUpdatedState(solidFallback)
    val currentWarp by rememberUpdatedState(warp)
    val currentOnTreatment by rememberUpdatedState(onTreatment)
    val currentFillForFrame by rememberUpdatedState(fillForFrame)
    val window = remember { RectF() }
    val panel = remember { RectF() }
    val warpPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val frostRevealPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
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
            val reveal = glassReveal.value
            val bounds = crop.value
            val frame = if (display.height > 0 && source != null && bounds != null) {
                val ready = if (path == HeaderTreatment.FROST) source.blurred != null else activeWarp != null
                if (reveal < 0.999f && ready && path != HeaderTreatment.SOLID && frameFill.alpha < 1f) {
                    // Crossfade solid backing -> glass with zero saveLayer or extra render target.
                    drawRect(currentSolidFallback)
                    if (reveal > 0.001f) {
                        clipRect {
                            drawIntoCanvas { canvas ->
                                val native = canvas.nativeCanvas
                                if (path != HeaderTreatment.FROST && activeWarp != null) {
                                    val blend = if (source.outgoing != null) source.fraction.value else 1f
                                    if (blend < 1f) {
                                        window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                                        source.drawFrost(native, window)
                                    }
                                    warpPaint.alpha = (blend * reveal * 255).roundToInt().coerceIn(0, 255)
                                    native.drawBitmap(activeWarp.bitmap, null, panel, warpPaint)
                                } else {
                                    val frostBitmap = source.blurred?.current
                                    if (frostBitmap != null) {
                                        window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                                        frostRevealPaint.alpha = (reveal * 255).roundToInt().coerceIn(0, 255)
                                        native.drawBitmap(frostBitmap, null, window, frostRevealPaint)
                                    }
                                }
                            }
                        }
                        drawRect(frameFill.copy(alpha = frameFill.alpha * reveal))
                    }
                    path
                } else {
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
                }
            } else {
                drawRect(frameFill)
                HeaderTreatment.SOLID
            }
            if (frame != HeaderTreatment.SOLID && reveal > 0.001f) {
                drawRect(reflection, alpha = reveal)
                drawRoundRect(
                    brush = rimStroke,
                    topLeft = Offset(lipInset, lipInset),
                    size = lipSize,
                    cornerRadius = lipRadius,
                    style = lipStyle,
                    alpha = reveal,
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
