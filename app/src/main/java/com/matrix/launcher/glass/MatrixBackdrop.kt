package com.matrix.launcher

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.isCrossWindowBlurEnabled
import androidx.tv.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private data class BackdropKey(val palette: ArtworkPalette, val base: Int, val width: Int, val height: Int)
internal data class BackdropFrame(val previous: Bitmap?, val current: Bitmap)

/** Cached high-precision 720p gradients; no noise layer or per-frame shader generation. */
private object BackdropTextures {
    private val cache = object : android.util.LruCache<BackdropKey, Bitmap>(BackdropQuality.cacheBytes) {
        override fun sizeOf(key: BackdropKey, value: Bitmap) = value.allocationByteCount
    }
    @Synchronized fun get(palette: ArtworkPalette, base: Int, size: IntSize): Bitmap {
        val texture = BackdropQuality.size(size.width, size.height)
        val width = texture.width; val height = texture.height
        val key = BackdropKey(palette, base, width, height)
        cache.get(key)?.let { return it }
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        canvas.drawColor(base)
        fun lobe(color: Int, alpha: Int, x: Float, y: Float, radius: Float) {
            paint.shader = RadialGradient(width * x, height * y, width * radius,
                intArrayOf((color and 0xffffff) or (alpha shl 24), color and 0xffffff), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        lobe(palette.primary, artworkPrimaryAlpha, .18f, .62f, .72f)
        lobe(palette.secondary, artworkSecondaryAlpha, .86f, .28f, .60f)
        lobe(palette.secondary, artworkEdgeAlpha, .65f, .94f, .68f)
        cache.put(key, bitmap)
        return bitmap
    }
    fun snapshot(frame: BackdropFrame, fraction: Float): Bitmap {
        if (frame.previous == null || fraction >= .999f) return frame.current
        val bitmap = createBitmap(frame.current.width, frame.current.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rect = RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(frame.previous, null, rect, paint)
        paint.alpha = (255 * fraction).toInt().coerceIn(0, 255)
        canvas.drawBitmap(frame.current, null, rect, paint)
        return bitmap
    }
}

/** One parent backdrop also supplies exact background pixels for short scroll-edge fades. */
@Stable
internal class MatrixBackdropState(val base: Int) {
    var frame by mutableStateOf<BackdropFrame?>(null)
    var artworkEnabled by mutableStateOf(false)
    val fraction = Animatable(1f)
    var size by mutableStateOf(IntSize.Zero)
    var coordinates: LayoutCoordinates? = null
    // Shared photo resources; coordinates remain local to this window for edge fades.
    var glassSource: MatrixGlassSource? = null
    var panelLocal: Boolean = false
    var panelMaterial by mutableStateOf<MatrixGlass.Material?>(null)
    var panelSolid by mutableStateOf(false)
    var panelCrossWindowBlur by mutableStateOf(false)
    private val panelPaint = Paint()
    private var panelStops: List<androidx.compose.ui.graphics.Color>? = null
    private var panelHeight = -1
    var panelOffset by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    var panelWindowSize by mutableStateOf(IntSize.Zero)
    private val windowInPanel = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val defaultDim = GlassDim()
    fun draw(canvas: Canvas) {
        if (panelLocal) { drawPanel(canvas); return }
        val source = glassSource
        val bitmap = source?.decoded
        val dim = source?.key?.dim ?: defaultDim
        if (bitmap == null || size.width <= 0 || size.height <= 0) clearBakedDimmed()
        if (bitmap != null && !bitmap.hasAlpha() && size.width > 0 && size.height > 0) {
            drawWallpaper(canvas, bitmap, dim)
            return
        }
        val value = frame.takeIf { artworkEnabled }
        if (value == null) canvas.drawColor(base)
        else {
            rect.set(0f, 0f, size.width.toFloat(), size.height.toFloat())
            paint.alpha = 255
            value.previous?.let { canvas.drawBitmap(it, null, rect, paint) }
            paint.alpha = if (value.previous == null) 255 else (255 * fraction.value).toInt().coerceIn(0, 255)
            canvas.drawBitmap(value.current, null, rect, paint)
        }
        if (bitmap != null) drawWallpaper(canvas, bitmap, dim)
    }
    private fun drawPanel(canvas: Canvas) {
        val material = panelMaterial ?: return
        rect.set(0f, 0f, size.width.toFloat(), size.height.toFloat())
        if (!panelCrossWindowBlur) {
            canvas.withClip(rect) {
                if (panelSolid || glassSource?.blurred == null) drawColor(material.scrim.base)
                else {
                    windowInPanel.set(-panelOffset.x, -panelOffset.y,
                        panelWindowSize.width - panelOffset.x, panelWindowSize.height - panelOffset.y)
                    glassSource?.drawFrost(this, windowInPanel)
                }
            }
        }
        if (panelStops != material.fillStops || panelHeight != size.height) {
            panelStops = material.fillStops; panelHeight = size.height
            panelPaint.shader = LinearGradient(0f, 0f, 0f, size.height.coerceAtLeast(1).toFloat(),
                material.fillStops.map { it.toArgb() }.toIntArray(), null, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect, panelPaint)
    }
    private fun drawWallpaper(canvas: Canvas, bitmap: Bitmap, dim: GlassDim) {
        rect.set(0f, 0f, size.width.toFloat(), size.height.toFloat())
        val source = glassSource
        val outgoing = source?.outgoing
        if (outgoing != null) {
            paint.alpha = 255
            canvas.drawBitmap(outgoing, null, rect, paint)
            paint.alpha = (255f * source.fraction.value).toInt().coerceIn(0, 255)
            canvas.drawBitmap(bitmap, null, rect, paint)
            paint.alpha = 255
            if (dimHeight != size.height || dimValue != dim) {
                dimHeight = size.height; dimValue = dim
                dimPaint.shader = LinearGradient(0f, 0f, 0f, size.height.toFloat(),
                    dim.stops, null, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(rect, dimPaint)
            return
        }
        // Pre-composite the full-screen dim once per settled bitmap to avoid a second 1080p fill every frame.
        val baked = bakedDimmed(bitmap, dim)
        paint.alpha = 255
        if (baked != null) {
            canvas.drawBitmap(baked, null, rect, paint)
        } else {
            canvas.drawBitmap(bitmap, null, rect, paint)
            if (dimHeight != size.height || dimValue != dim) {
                dimHeight = size.height; dimValue = dim
                dimPaint.shader = LinearGradient(0f, 0f, 0f, size.height.toFloat(),
                    dim.stops, null, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(rect, dimPaint)
        }
    }
    private fun bakedDimmed(bitmap: Bitmap, dim: GlassDim): Bitmap? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        if (bakedSource === bitmap && bakedDim == dim && bakedBitmap?.isRecycled == false) {
            return bakedBitmap
        }
        if (bitmap.allocationByteCount > GlassBudget.decodedBytes) return null
        return runCatching {
            val copy = createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val buffer = Canvas(copy)
            buffer.drawBitmap(bitmap, 0f, 0f, null)
            val shade = Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, bitmap.height.toFloat(),
                    dim.stops, null, Shader.TileMode.CLAMP)
            }
            buffer.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), shade)
            copy.setHasAlpha(false)
            bakedSource = bitmap
            bakedDim = dim
            bakedBitmap = copy
            copy
        }.getOrNull()
    }
    private fun clearBakedDimmed() {
        bakedSource = null
        bakedDim = null
        bakedBitmap = null
    }
    private val dimPaint = Paint()
    private var dimHeight = -1
    private var dimValue: GlassDim? = null
    private var bakedSource: Bitmap? = null
    private var bakedDim: GlassDim? = null
    private var bakedBitmap: Bitmap? = null
}
internal val LocalMatrixBackdrop = staticCompositionLocalOf<MatrixBackdropState?> { null }

@Composable
internal fun MatrixBackdropSurface(modifier: Modifier = Modifier, panel: Boolean = false, artworkBackdrop: Boolean = true,
                                  backdropModifier: Modifier = Modifier, fillMax: Boolean = true,
                                  content: @Composable BoxScope.() -> Unit) {
    val tier = LocalMatrixCapabilities.current.material
    val cheap = tier == MatrixMaterialQuality.CHEAP
    val panelBlurBehind = panel && dialogBlurEnabled(tier, LocalWindowInfo.current.isCrossWindowBlurEnabled)
    val base = if (panel) MaterialTheme.colorScheme.surface.toArgb() else MaterialTheme.colorScheme.background.toArgb()
    val fallback = MaterialTheme.colorScheme.surfaceVariant.toArgb()
    val source = LocalMatrixGlassSource.current
    val wallpaperTiming = LocalMatrixUiInspection.current?.wallpaperTiming
    val state = remember(base) { MatrixBackdropState(base) }
    // Menu/grid edge fades sample panel pixels, never activity coordinates across a Dialog window.
    state.glassSource = source
    state.panelLocal = panel
    state.panelSolid = cheap
    state.panelCrossWindowBlur = panelBlurBehind
    state.artworkEnabled = !cheap && !panel && artworkBackdrop
    val analysis = source?.analysis ?: WallpaperAnalysis.Empty
    val foreground = MaterialTheme.colorScheme.onSurface
    state.panelMaterial = remember(panel, analysis, foreground) {
        if (panel) MatrixGlass.panelMaterial(analysis, foreground) else null
    }
    if (panel) {
        source?.size?.takeIf { it != IntSize.Zero }?.let { state.panelWindowSize = it }
    }
    val view = LocalView.current
    val transitions = LocalMatrixCapabilities.current.transitions
    LaunchedEffect(state, cheap, panel, artworkBackdrop, base, transitions) {
        if (cheap || panel || !artworkBackdrop) {
            state.frame = null
            state.fraction.snapTo(1f)
            return@LaunchedEffect
        }
        snapshotFlow {
            val palette = MatrixAppearance.palette ?: ArtworkPalette.app(fallback)
            palette to state.size
        }.collectLatest { (palette, size) ->
            if (size == IntSize.Zero) return@collectLatest
            delay(35)
            val old = state.frame
            val progress = state.fraction.value
            val (previous, target) = withContext(Dispatchers.Default) {
                val next = BackdropTextures.get(palette, base, size)
                // Only snapshot the blended transition frame when mid-animation; skip the allocation at rest.
                val snap = if (old != null && progress < .999f) BackdropTextures.snapshot(old, progress) else old?.current
                snap to next
            }
            if (old?.current === target && progress >= .999f) return@collectLatest
            state.fraction.snapTo(if (previous == null) 1f else 0f)
            state.frame = BackdropFrame(previous, target)
            if (previous != null && transitions) state.fraction.animateTo(1f, tween(320))
            state.frame = BackdropFrame(null, target)
        }
    }
    val backdropDraw = Modifier.drawBehind { drawIntoCanvas { state.draw(it.nativeCanvas) } }
    Box((if (fillMax) modifier.fillMaxSize() else modifier).onSizeChanged {
            state.size = it
            if (!panel && source != null) {
                source.size = it
                if (it.width > 0 && it.height > 0) wallpaperTiming?.boundsReady()
            }
        }.onGloballyPositioned {
            state.coordinates = it
            if (panel) {
                state.panelOffset = it.positionInWindow()
                state.panelWindowSize = source?.size?.takeIf { s -> s != IntSize.Zero }
                    ?: IntSize(view.rootView.width, view.rootView.height)
            }
        }
        .then(if (backdropModifier == Modifier) backdropDraw else Modifier)) {
        if (backdropModifier != Modifier) Spacer(Modifier.matchParentSize().then(backdropModifier).then(backdropDraw))
        CompositionLocalProvider(LocalMatrixBackdrop provides state) { content() }
    }
}
