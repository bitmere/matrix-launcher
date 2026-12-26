@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity

/** Lightweight gradient edge fade with zero offscreen saveLayer FBOs or redundant backdrop redraws. */
@Composable
internal fun Modifier.matrixScrollEdges(backward: () -> Boolean, forward: () -> Boolean): Modifier {
    val backdrop = LocalMatrixBackdrop.current ?: return this
    val baseColor = (backdrop.panelMaterial?.scrim?.base ?: backdrop.base) and 0x00ffffff
    return drawWithCache {
        val height = MatrixLayout.edgeFade.toPx().coerceAtMost(size.height / 2)
        val opaque = (0xE6 shl 24) or baseColor
        val clear = baseColor
        fun paint(top: Boolean) = Paint().apply {
            shader = LinearGradient(
                0f, if (top) 0f else size.height - height,
                0f, if (top) height else size.height,
                if (top) opaque else clear,
                if (top) clear else opaque,
                Shader.TileMode.CLAMP,
            )
        }
        val topPaint = paint(true)
        val bottomPaint = paint(false)
        onDrawWithContent {
            drawContent()
            if (height <= 0f) return@onDrawWithContent
            val fadeTop = backward()
            val fadeBottom = forward()
            if (!fadeTop && !fadeBottom) return@onDrawWithContent
            drawIntoCanvas { wrapper ->
                val canvas = wrapper.nativeCanvas
                if (fadeTop) canvas.drawRect(0f, 0f, size.width, height, topPaint)
                if (fadeBottom) canvas.drawRect(0f, size.height - height, size.width, size.height, bottomPaint)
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
