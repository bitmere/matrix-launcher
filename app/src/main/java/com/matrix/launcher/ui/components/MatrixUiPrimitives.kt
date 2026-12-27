package com.matrix.launcher

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme

/**
 * Shared pulsing skeleton alpha value. Using one [rememberInfiniteTransition] per
 * grid avoids allocating separate animation clocks for every placeholder slot.
 */
@Composable
internal fun rememberShimmerAlpha(
    minAlpha: Float = 0.28f,
    maxAlpha: Float = 0.62f,
    durationMs: Int = 950,
    enabled: Boolean = true,
): Float {
    val animate = enabled && LocalMatrixCapabilities.current.transitions
    if (!animate) return (minAlpha + maxAlpha) * 0.5f
    val transition = rememberInfiniteTransition(label = "matrixShimmer")
    return transition.animateFloat(
        initialValue = minAlpha,
        targetValue = maxAlpha,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "matrixShimmerAlpha",
    ).value
}

/**
 * Reduced-motion-safe pulsing skeleton placeholder.
 * Animates alpha purely on the RenderNode (`graphicsLayer`) so it triggers zero
 * relayouts or recompositions on TV/120Hz mobile displays.
 */
@Composable
internal fun ShimmerPlaceholder(
    modifier: Modifier = Modifier,
    shape: Shape = MatrixCardDefaults.artworkShape,
    color: Color = MaterialTheme.colorScheme.surfaceVariant,
    minAlpha: Float = 0.32f,
    maxAlpha: Float = 0.72f,
    durationMs: Int = 950,
    enabled: Boolean = true,
    sharedAlpha: Float? = null,
) {
    val alphaValue = sharedAlpha ?: rememberShimmerAlpha(minAlpha, maxAlpha, durationMs, enabled)
    Box(
        modifier = modifier
            .graphicsLayer { alpha = alphaValue }
            .background(color, shape),
    )
}

/**
 * Reusable card-shaped skeleton grid matching the layout geometry of Lists,
 * Device Pictures, and App Grids so zero layout jump occurs when real data arrives.
 */
@Composable
internal fun ShimmerCardGrid(
    columns: Int,
    count: Int,
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 16.dp),
    horizontalSpacing: Dp = MatrixLayout.gap,
    verticalSpacing: Dp = 20.dp,
    captionBar: Boolean = false,
) {
    val alpha = rememberShimmerAlpha()
    val cardColor = MaterialTheme.colorScheme.surfaceVariant
    val captionShape = RoundedCornerShape(4.dp)
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceAtLeast(1)),
        userScrollEnabled = false,
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing),
    ) {
        items(count, key = { "skel-grid-$it" }, contentType = { "card-skeleton" }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShimmerPlaceholder(
                    modifier = Modifier.fillMaxWidth().aspectRatio(aspectRatio),
                    shape = MatrixCardDefaults.artworkShape,
                    color = cardColor,
                    sharedAlpha = alpha,
                )
                if (captionBar) {
                    ShimmerPlaceholder(
                        modifier = Modifier.fillMaxWidth(0.72f).height(14.dp),
                        shape = captionShape,
                        color = cardColor,
                        sharedAlpha = alpha,
                    )
                }
            }
        }
    }
}

/**
 * Smooth, capability-aware state transition container for Loading / Empty / Error / Content views.
 * Snaps instantly when reduced motion is active or on constrained hardware.
 */
@Composable
internal fun <T> MatrixStateCrossfade(
    targetState: T,
    modifier: Modifier = Modifier,
    durationMs: Int = 180,
    label: String = "matrixStateCrossfade",
    content: @Composable (T) -> Unit,
) {
    val transitions = LocalMatrixCapabilities.current.transitions
    Crossfade(
        targetState = targetState,
        modifier = modifier,
        animationSpec = if (transitions) tween(durationMs) else snap(),
        label = label,
        content = content,
    )
}

/** Lightweight haptic feedback wrapper for optimistic toggles and focus commits (safe no-op on TVs without motor). */
@Immutable
internal class MatrixHaptics(
    val confirm: () -> Unit,
    val tick: () -> Unit,
)

@Composable
internal fun rememberMatrixHaptics(): MatrixHaptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) {
        MatrixHaptics(
            confirm = { runCatching { feedback.performHapticFeedback(HapticFeedbackType.LongPress) } },
            tick = { runCatching { feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove) } },
        )
    }
}
