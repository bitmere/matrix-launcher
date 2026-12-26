package com.matrix.launcher

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor

/** Search progress uses the same foreground as the status label. No extra render layer. */
@Composable
internal fun MatrixSearchIndicator() {
    val color = LocalContentColor.current
    val angle = if (LocalMatrixCapabilities.current.animations) {
        rememberInfiniteTransition(label = "search").animateFloat(
            0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "lens")
    } else remember { mutableFloatStateOf(0f) }
    val stroke = with(androidx.compose.ui.platform.LocalDensity.current) { 2.dp.toPx() }
    val ring = remember(stroke) { Stroke(stroke, cap = StrokeCap.Round) }
    Canvas(Modifier.size(32.dp)) {
        val d = size.minDimension
        val origin = Offset(d * .12f, d * .12f)
        val lens = Size(d * .55f, d * .55f)
        drawArc(color.copy(alpha = .35f), 0f, 360f, false, origin, lens, style = ring)
        drawArc(color, angle.value, 135f, false, origin, lens, style = ring)
        drawLine(color, Offset(d * .6f, d * .6f), Offset(d * .88f, d * .88f), stroke, StrokeCap.Round)
    }
}
