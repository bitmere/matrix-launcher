package com.matrix.launcher

import android.graphics.LinearGradient
import android.graphics.Paint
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
import androidx.compose.ui.geometry.Size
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
    val tint = HomeGlassPolicy.neutralTint(colors.primary.toArgb())
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val toolbar = role == MatrixGlass.Role.Toolbar
    val tintStrength = if (toolbar) HomeGlassPolicy.toolbarTintAlpha else HomeGlassPolicy.tintAlpha
    val corner = if (toolbar) MatrixGlass.toolbarCorner else MatrixLayout.panelCorner
    val cornerPx = with(LocalDensity.current) { corner.toPx() }
    val fallbackTone = remember(preferred, tint, fallback) {
        HomeGlassPolicy.chrome(emptyList(), preferred, tint, fallback)
    }
    val scrollingNow by rememberUpdatedState(scrolling)
    val frostTone = rememberChromeTone(frost?.map?.chrome, crop, scrollingNow, preferred, tint, fallback, tintStrength)
    val warp = if (toolbar) {
        rememberToolbarWarp(source, crop, warpBackend.takeIf { frost != null }, cornerPx, active)
    } else null
    val warpTone = rememberChromeTone(warp?.samples, crop, scrollingNow, preferred, tint, fallback, tintStrength)
    // Keep the image and its own tone paired. Keep the settled colors while drawing a solid scroll frame.
    val warped = warp?.takeIf { warpTone?.first == it.request.crop }
    val treatment = homeChromeTreatment(warped?.request?.backend, frostTone != null, active)
    val solved = when (treatment) {
        HeaderTreatment.CPU_WARP, HeaderTreatment.AGSL_WARP -> warpTone
        HeaderTreatment.FROST -> frostTone
        HeaderTreatment.SOLID -> null
    }
    val current = solved?.second ?: fallbackTone
    fun verified() = solved != null && source != null && frost != null && source.homeFrost === frost &&
        crop.value == solved.first && source.size.width == frost.key.displayWidth &&
        source.size.height == frost.key.displayHeight
    val paintedWarp = warped?.takeIf { treatment == it.request.backend.treatment }
    val fill = Color(current.fill).copy(alpha = current.fillAlpha.toFloat())
    val solidFill = Color(GlassContrast.contrastingBase(current.foreground))

    Box(Modifier.onGloballyPositioned { crop.value = it.homeCrop(backdrop) }
        .homeGlass(treatment, crop, corner, fill, Color(current.rim).copy(alpha = HomeGlassPolicy.rimAlpha),
            shadow = toolbar, warp = paintedWarp, onTreatment = onTreatment, fillForFrame = { size ->
                homeChromeFrameFill(fill, solidFill, solved?.first, verified() && !scrollingNow(), size)
            })) {
        content(current)
    }
}

/** Reuses the last solved colors during scroll, with an opaque backing while the crop is unverified. */
@Composable
private fun rememberChromeTone(
    map: HomeChromeSamples?, crop: State<HomeCrop?>, scrolling: () -> Boolean,
    preferred: Int, tint: Int, fallback: Int, tintStrength: Double,
): Pair<HomeCrop, HomeGlassPolicy.ChromeTone>? {
    if (map == null) return null
    val solution = remember(map, preferred, tint, fallback, tintStrength) {
        mutableStateOf<Pair<HomeCrop, HomeGlassPolicy.ChromeTone>?>(null)
    }
    val scrollingNow by rememberUpdatedState(scrolling)
    LaunchedEffect(map, solution) {
        snapshotFlow { crop.value.takeUnless { scrollingNow() } }.collectLatest { bounds ->
            if (bounds != null && solution.value?.first != bounds) {
                solution.value = withContext(Dispatchers.Default) {
                    map.chromeTone(bounds, preferred, tint, fallback, tintStrength)?.let { bounds to it }
                }
            }
        }
    }
    return solution.value
}

/** Requests a new raster only when the held source, relative crop or lens configuration changes. */
@Composable
private fun rememberToolbarWarp(
    source: MatrixGlassSource?, crop: State<HomeCrop?>, backend: ToolbarWarpBackend?, cornerPx: Float, active: Boolean,
): ToolbarWarpFrame? {
    val prepared = remember(source) { mutableStateOf<ToolbarWarpFrame?>(null) }
    val latestBackend by rememberUpdatedState(backend)
    val latestCorner by rememberUpdatedState(cornerPx)
    val activeNow by rememberUpdatedState(active)
    val request = remember(source, crop) {
        derivedStateOf {
            val owner = source ?: return@derivedStateOf null
            val frost = owner.homeFrost ?: return@derivedStateOf null
            val key = frost.key
            if (owner.size.width != key.displayWidth || owner.size.height != key.displayHeight) return@derivedStateOf null
            ToolbarWarpRequest(frost.publication, crop.value ?: return@derivedStateOf null,
                latestCorner, latestBackend ?: return@derivedStateOf null)
        }
    }
    LaunchedEffect(source, request) {
        if (source == null) return@LaunchedEffect
        collectToolbarWarps({ request.value }, source::prepareToolbar, discard = { it.bitmap.recycle() },
            canPrepare = { it.backend != ToolbarWarpBackend.AGSL || activeNow }) {
            prepared.value = it
        }
    }
    return prepared.value?.takeIf { it.request == request.value }
}

@Composable
internal fun HomeDockGlass(path: HeaderTreatment, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val backdrop = LocalMatrixBackdrop.current
    val colors = MaterialTheme.colorScheme
    val crop = remember { mutableStateOf<HomeCrop?>(null) }
    val fill = if (path == HeaderTreatment.FROST) {
        Color(HomeGlassPolicy.neutralTint(colors.surface.toArgb())).copy(alpha = HomeGlassPolicy.dockTintAlpha)
    } else {
        Color(HomeGlassPolicy.neutralTint(colors.primary.toArgb())).copy(alpha = .06f)
    }
    Box(modifier.onGloballyPositioned { crop.value = it.homeCrop(backdrop) }
        .homeGlass(path, crop, MatrixGlass.toolbarCorner, fill, colors.onSurface.copy(alpha = .11f)),
        content = content)
}

@Composable
private fun Modifier.homeGlass(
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
        color = Color.Black.copy(alpha = .12f), offset = DpOffset(0.dp, 2.dp))) else Modifier
    val currentFill by rememberUpdatedState(fill)
    val currentWarp by rememberUpdatedState(warp)
    val currentOnTreatment by rememberUpdatedState(onTreatment)
    val currentFillForFrame by rememberUpdatedState(fillForFrame)
    val window = remember { RectF() }
    val panel = remember { RectF() }
    val warpPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val display = if (path != HeaderTreatment.SOLID) source?.size ?: IntSize.Zero else IntSize.Zero
    val dimSpec = if (display.height > 0) source?.key?.dim ?: GlassDim() else null
    val dim = remember(display.height, dimSpec) {
        if (display.height > 0 && dimSpec != null) {
            ShaderBrush(LinearGradient(0f, 0f, 0f, display.height.toFloat(), dimSpec.stops, null, Shader.TileMode.CLAMP))
        } else null
    }
    return then(shadowModifier).clip(shape).drawWithCache {
        panel.set(0f, 0f, size.width, size.height)
        val edge = Brush.linearGradient(0f to rim, .60f to rim.copy(alpha = 0f),
            end = Offset(size.width * .38f, size.height))
        val cornerRadius = CornerRadius(corner.toPx())
        val strokeWidth = MatrixGlass.edgeWidth.toPx() * 2
        onDrawWithContent {
            val activeWarp = currentWarp
            val frameFill = currentFillForFrame?.invoke(size) ?: currentFill
            val bounds = crop.value
            val frame = if (dim != null && source != null && bounds != null) {
                val ready = if (path == HeaderTreatment.FROST) source.blurred != null else activeWarp != null
                drawHomeGlassFrame(path, ready, frameFill, drawFill = { drawRect(it) }) { displayed ->
                    if (displayed != HeaderTreatment.FROST && activeWarp != null) {
                        drawIntoCanvas { it.nativeCanvas.drawBitmap(activeWarp.bitmap, null, panel, warpPaint) }
                    } else {
                        window.set(-bounds.left, -bounds.top, display.width - bounds.left, display.height - bounds.top)
                        drawIntoCanvas { source.drawFrost(it.nativeCanvas, window, transition = false) }
                    }
                    translate(-bounds.left, -bounds.top) {
                        drawRect(dim, topLeft = Offset(bounds.left, bounds.top), size = size)
                    }
                }
            } else {
                drawRect(frameFill)
                HeaderTreatment.SOLID
            }
            drawContent()
            // The clip retains the inside half of the perimeter stroke.
            drawRoundRect(edge, cornerRadius = cornerRadius, style = Stroke(strokeWidth))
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
