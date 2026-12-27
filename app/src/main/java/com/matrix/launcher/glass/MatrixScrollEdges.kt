@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import androidx.core.graphics.withTranslation
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity

/** Fade only the short clipped vertical strips into the exact parent backdrop; no full-screen layer. */
@Composable
internal fun Modifier.matrixScrollEdges(backward: () -> Boolean, forward: () -> Boolean): Modifier =
    scrollEdgeFade(vertical = true, backward = backward, forward = forward)

/** Fade left/right overflowing strips into the exact parent backdrop for horizontal chip rows. */
@Composable
internal fun Modifier.matrixHorizontalScrollEdges(backward: () -> Boolean, forward: () -> Boolean): Modifier =
    scrollEdgeFade(vertical = false, backward = backward, forward = forward)

@Composable
private fun Modifier.scrollEdgeFade(
    vertical: Boolean,
    backward: () -> Boolean,
    forward: () -> Boolean,
): Modifier {
    val backdrop = LocalMatrixBackdrop.current ?: return this
    val location = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val cachedOffset = remember { arrayOf(androidx.compose.ui.geometry.Offset.Zero) }
    val hasCachedOffset = remember { booleanArrayOf(false) }
    return onGloballyPositioned {
        location[0] = it
        val parent = backdrop.coordinates
        if (parent?.isAttached == true && it.isAttached) {
            cachedOffset[0] = it.positionInRoot() - parent.positionInRoot()
            hasCachedOffset[0] = true
        }
    }.drawWithCache {
        val axisSize = if (vertical) size.height else size.width
        val span = MatrixLayout.edgeFade.toPx().coerceAtMost(axisSize / 2)
        val baseColor = backdrop.base
        val baseOpaque = (baseColor and 0x00FFFFFF) or (0xE0 shl 24)
        val baseClear = baseColor and 0x00FFFFFF
        fun mask(leading: Boolean) = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            val start = if (leading) 0f else axisSize - span
            val end = if (leading) span else axisSize
            shader = LinearGradient(
                if (vertical) 0f else start,
                if (vertical) start else 0f,
                if (vertical) 0f else end,
                if (vertical) end else 0f,
                if (leading) Color.WHITE else Color.TRANSPARENT,
                if (leading) Color.TRANSPARENT else Color.WHITE,
                Shader.TileMode.CLAMP,
            )
        }
        fun solidFade(leading: Boolean) = Paint().apply {
            val start = if (leading) 0f else axisSize - span
            val end = if (leading) span else axisSize
            shader = LinearGradient(
                if (vertical) 0f else start,
                if (vertical) start else 0f,
                if (vertical) 0f else end,
                if (vertical) end else 0f,
                if (leading) baseOpaque else baseClear,
                if (leading) baseClear else baseOpaque,
                Shader.TileMode.CLAMP,
            )
        }
        val leadingMask = mask(true)
        val trailingMask = mask(false)
        val leadingSolid = solidFade(true)
        val trailingSolid = solidFade(false)
        onDrawWithContent {
            drawContent()
            if (span <= 0f) return@onDrawWithContent
            val fadeLeading = backward()
            val fadeTrailing = forward()
            if (!fadeLeading && !fadeTrailing) return@onDrawWithContent
            val useSolidFastPath = backdrop.glassSource?.decoded == null && !backdrop.panelLocal
            drawIntoCanvas { wrapper ->
                val canvas = wrapper.nativeCanvas
                if (useSolidFastPath) {
                    // Single-pass gradient fade avoids two offscreen saveLayer + full backdrop redraws per scroll frame.
                    if (fadeLeading) {
                        canvas.drawRect(0f, 0f, if (vertical) size.width else span, if (vertical) span else size.height, leadingSolid)
                    }
                    if (fadeTrailing) {
                        val start = axisSize - span
                        canvas.drawRect(if (vertical) 0f else start, if (vertical) start else 0f, size.width, size.height, trailingSolid)
                    }
                    return@drawIntoCanvas
                }
                if (!hasCachedOffset[0]) {
                    val parent = backdrop.coordinates
                    val child = location[0]
                    if (parent?.isAttached == true && child?.isAttached == true) {
                        cachedOffset[0] = child.positionInRoot() - parent.positionInRoot()
                        hasCachedOffset[0] = true
                    } else return@drawIntoCanvas
                }
                val offset = cachedOffset[0]
                fun strip(leading: Boolean) {
                    val start = if (leading) 0f else axisSize - span
                    val end = if (leading) span else axisSize
                    val left = if (vertical) 0f else start
                    val top = if (vertical) start else 0f
                    val right = if (vertical) size.width else end
                    val bottom = if (vertical) end else size.height
                    val layer = canvas.saveLayer(left, top, right, bottom, null)
                    canvas.clipRect(left, top, right, bottom)
                    canvas.withTranslation(-offset.x, -offset.y) { backdrop.draw(this) }
                    canvas.drawRect(left, top, right, bottom, if (leading) leadingMask else trailingMask)
                    canvas.restoreToCount(layer)
                }
                if (fadeLeading) strip(true)
                if (fadeTrailing) strip(false)
            }
        }
    }
}

/** Vertical page focus stays clear of the fade; horizontal Home rows retain their own inset. */
@Composable
internal fun MatrixScrollViewport(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val inset = with(LocalDensity.current) { (MatrixLayout.edgeFade + MatrixLayout.focusInset).toPx() }
    val reveal = remember(inset) { object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
            ComposeRevealPolicy.distance(offset, size, containerSize, inset)
    } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides reveal) {
        Box(modifier, propagateMinConstraints = true) { content() }
    }
}
