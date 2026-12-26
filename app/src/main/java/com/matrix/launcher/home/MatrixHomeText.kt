package com.matrix.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/**
 * Shared floating-text styling for Home clock, row headings, status text, and card captions.
 * Renders clean text with a soft shadow over the global wallpaper scrim instead of local dark blocks.
 */
@Immutable
internal class HomeTextSection(
    val color: Color,
    private val shadowColor: Int,
    private val shadowRadius: Float,
    private val shadowOffset: Float,
) {
    fun style(base: TextStyle): TextStyle = base.copy(
        shadow = Shadow(
            color = Color(shadowColor).copy(alpha = if (shadowColor == HomeGlassPolicy.black) .88f else .55f),
            offset = Offset(0f, shadowOffset),
            blurRadius = shadowRadius,
        )
    )
}

@Composable
internal fun rememberHomeTextSection(preferred: Color): HomeTextSection {
    val backdrop = LocalMatrixBackdrop.current
    val density = LocalDensity.current
    val preferredArgb = preferred.toArgb()
    val base = backdrop?.base ?: HomeGlassPolicy.black
    val fallback = remember(preferredArgb, base) {
        HomeGlassPolicy.textFallback(preferredArgb, base, GlassContrast.text)
    }
    return remember(fallback, density) {
        with(density) {
            HomeTextSection(
                color = Color(fallback.foreground),
                shadowColor = fallback.backdrop,
                shadowRadius = 4.dp.toPx(),
                shadowOffset = 1.5.dp.toPx(),
            )
        }
    }
}
