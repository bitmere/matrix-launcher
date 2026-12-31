package com.matrix.launcher

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.core.graphics.ColorUtils
import androidx.tv.material3.MaterialTheme
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Tracks the live focused artwork coordinates and glow palette inside one [MatrixFocusRow]. */
internal class RowFocusTracker {
    var rowCoords: LayoutCoordinates? = null
    var childCoords: LayoutCoordinates? = null
    var hasFocus by mutableStateOf(false)
    var focusRevision by mutableIntStateOf(0)
    var hasShown by mutableStateOf(false)
    var targetPrimary: Int = 0
    var targetSecondary: Int = 0
    var startPrimary: Int = 0
    var startSecondary: Int = 0
    var lastDrawnPrimary: Int = 0
    var lastDrawnSecondary: Int = 0
    var startRect: Rect? = null
    var lastDrawnRect: Rect? = null
    var lastTargetRect: Rect? = null
    private var lastChild: LayoutCoordinates? = null

    fun focus(coords: LayoutCoordinates?, primary: Int, secondary: Int) {
        val nextPrimary = luminousGlowColor(primary)
        val nextSecondary = luminousGlowColor(secondary)
        val movedCard = coords !== lastChild
        if (coords != null && coords.isAttached) {
            childCoords = coords
            lastChild = coords
        }
        val currentLive = liveTargetRect()
        if (currentLive != null) lastTargetRect = currentLive
        if (!hasShown || startRect == null || (!movedCard && lastDrawnRect == null)) {
            startPrimary = nextPrimary
            startSecondary = nextSecondary
            targetPrimary = nextPrimary
            targetSecondary = nextSecondary
            lastDrawnPrimary = nextPrimary
            lastDrawnSecondary = nextSecondary
            startRect = currentLive ?: lastTargetRect
            lastDrawnRect = startRect
            focusRevision++
            return
        }
        if (!movedCard && nextPrimary == targetPrimary && nextSecondary == targetSecondary) return
        startPrimary = if (lastDrawnPrimary != 0) lastDrawnPrimary else targetPrimary
        startSecondary = if (lastDrawnSecondary != 0) lastDrawnSecondary else targetSecondary
        targetPrimary = nextPrimary
        targetSecondary = nextSecondary
        if (movedCard) {
            startRect = lastDrawnRect ?: currentLive ?: lastTargetRect
        } else {
            // Color-only update (e.g. banner finished loading): stay locked to the current card rect.
            startRect = currentLive ?: lastDrawnRect ?: lastTargetRect
        }
        focusRevision++
    }

    fun liveTargetRect(): Rect? {
        val row = rowCoords?.takeIf { it.isAttached } ?: return lastTargetRect
        val child = childCoords?.takeIf { it.isAttached } ?: return lastTargetRect
        return runCatching { row.localBoundingBoxOf(child, clipBounds = false) }
            .getOrNull()
            ?.takeIf { it.width > 0f && it.height > 0f }
            ?.also { lastTargetRect = it }
            ?: lastTargetRect
    }

    fun clearFocus() {
        hasFocus = false
    }
}

internal val LocalRowFocusTracker = staticCompositionLocalOf<RowFocusTracker?> { null }

@Composable
internal fun rememberRowFocusTracker(): RowFocusTracker = remember { RowFocusTracker() }

private fun luminousGlowColor(argb: Int): Int {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    hsv[2] = hsv[2].coerceAtLeast(0.90f)
    return android.graphics.Color.HSVToColor(hsv)
}

/**
 * Single silky gliding glowing focus border shared across one [MatrixFocusRow].
 *
 * Smoothly interpolates all four edges (`left`, `top`, `right`, `bottom`) and
 * the luminous primary/secondary glow colors in one critically-damped spring,
 * tracks live scroll + card-scale bounds on every draw frame via `localBoundingBoxOf`,
 * and eliminates per-card `ArtworkFocusLayer` RenderTarget allocations.
 */
@Composable
internal fun BoxScope.GlidingGlowFocusRing(
    tracker: RowFocusTracker,
    scrollTick: () -> Unit,
) {
    val fallbackArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val motion = LocalMatrixCapabilities.current.transitions
    val glide = remember { Animatable(1f) }
    val alpha = remember { Animatable(0f) }
    val drawState = remember {
        object {
            val rect = RectF()
            val haloRect = RectF()
            val matrix = Matrix()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            var cachedPrimary = 0
            var cachedSecondary = 0
            var rimShader: LinearGradient? = null
            var haloShader: LinearGradient? = null
            val white = android.graphics.Color.WHITE
        }
    }
    val glideSpring = remember {
        spring<Float>(stiffness = cardFocusStiffness, dampingRatio = cardFocusDamping, visibilityThreshold = 0.001f)
    }
    val alphaSpring = remember {
        spring<Float>(stiffness = cardFocusStiffness, dampingRatio = cardFocusDamping, visibilityThreshold = 0.005f)
    }

    LaunchedEffect(tracker.hasFocus, tracker.focusRevision, motion) {
        if (!tracker.hasFocus) {
            if (motion) alpha.animateTo(0f, alphaSpring) else alpha.snapTo(0f)
            tracker.hasShown = false
            return@LaunchedEffect
        }
        val target = tracker.liveTargetRect() ?: return@LaunchedEffect
        if (tracker.targetPrimary == 0) {
            val fallback = luminousGlowColor(fallbackArgb)
            tracker.startPrimary = fallback
            tracker.targetPrimary = fallback
            tracker.startSecondary = fallback
            tracker.targetSecondary = fallback
        }
        if (!tracker.hasShown || !motion) {
            tracker.startRect = target
            tracker.lastDrawnRect = target
            tracker.hasShown = true
            glide.snapTo(1f)
            if (motion) launch(start = CoroutineStart.UNDISPATCHED) { alpha.animateTo(1f, alphaSpring) }
            else alpha.snapTo(1f)
        } else {
            glide.snapTo(0f)
            launch(start = CoroutineStart.UNDISPATCHED) {
                if (alpha.targetValue != 1f) alpha.animateTo(1f, alphaSpring)
            }
            glide.animateTo(1f, glideSpring)
        }
    }

    Spacer(
        Modifier
            .matchParentSize()
            .drawBehind {
                scrollTick()
                val ringAlpha = alpha.value.coerceIn(0f, 1f)
                if (ringAlpha <= 0f) return@drawBehind
                val target = tracker.liveTargetRect() ?: return@drawBehind
                val start = tracker.startRect ?: target
                val t = glide.value.coerceIn(0f, 1f)
                val drawn = if (t >= 0.999f) target else lerp(start, target, t)
                tracker.lastDrawnRect = drawn

                val strokePx = MatrixLayout.focusOutlineWidth.toPx()
                val expandPx = MatrixLayout.focusOutlineOffset.toPx() + strokePx * 0.5f
                val cornerPx = MatrixLayout.cardCorner.toPx() + expandPx
                val spreadPx = MatrixLayout.focusHaloSpread.toPx()

                val pColor = if (tracker.targetPrimary != 0) {
                    ColorUtils.blendARGB(tracker.startPrimary, tracker.targetPrimary, t)
                } else luminousGlowColor(fallbackArgb)
                val sColor = if (tracker.targetSecondary != 0) {
                    ColorUtils.blendARGB(tracker.startSecondary, tracker.targetSecondary, t)
                } else pColor
                tracker.lastDrawnPrimary = pColor
                tracker.lastDrawnSecondary = sColor

                drawState.rect.set(
                    drawn.left - expandPx,
                    drawn.top - expandPx,
                    drawn.right + expandPx,
                    drawn.bottom + expandPx,
                )
                if (drawState.rect.width() <= 0f || drawState.rect.height() <= 0f) return@drawBehind

                if (drawState.rimShader == null || drawState.cachedPrimary != pColor || drawState.cachedSecondary != sColor) {
                    drawState.cachedPrimary = pColor
                    drawState.cachedSecondary = sColor
                    val highlight = ColorUtils.blendARGB(pColor, drawState.white, 0.42f)
                    drawState.rimShader = LinearGradient(
                        0f, 0f, 1f, 1f,
                        intArrayOf(highlight, pColor, drawState.white, sColor, highlight),
                        floatArrayOf(0f, 0.24f, 0.48f, 0.78f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    drawState.haloShader = LinearGradient(
                        0f, 0f, 1f, 1f,
                        intArrayOf(pColor, sColor, pColor),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }

                val r = drawState.rect
                drawState.matrix.setScale(r.width().coerceAtLeast(1f), r.height().coerceAtLeast(1f))
                drawState.matrix.postTranslate(r.left, r.top)
                drawState.rimShader?.setLocalMatrix(drawState.matrix)
                drawState.haloShader?.setLocalMatrix(drawState.matrix)

                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val paint = drawState.paint

                    // 2-ring softly feathered luminous halo matching MatrixGlassBorder richness.
                    paint.shader = drawState.haloShader
                    val rings = 2
                    val step = spreadPx / rings
                    paint.strokeWidth = step + 2.5f
                    for (band in rings - 1 downTo 0) {
                        val distance = step * (band + 0.5f)
                        val fade = 1f - distance / spreadPx
                        paint.alpha = (255f * ringAlpha * 0.36f * fade * fade).toInt().coerceIn(0, 255)
                        drawState.haloRect.set(
                            r.left - distance,
                            r.top - distance,
                            r.right + distance,
                            r.bottom + distance,
                        )
                        native.drawRoundRect(
                            drawState.haloRect,
                            cornerPx + distance,
                            cornerPx + distance,
                            paint,
                        )
                    }

                    // Crisp luminous diagonal specular rim.
                    paint.shader = drawState.rimShader
                    paint.strokeWidth = strokePx
                    paint.alpha = (255f * ringAlpha).toInt().coerceIn(0, 255)
                    native.drawRoundRect(r, cornerPx, cornerPx, paint)
                }
            },
    )
}
