@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.matrix.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

internal fun matrixColorScheme(theme: ThemeState) = darkColorScheme(
    primary = Color(theme.accent), onPrimary = Color(GlassContrast.contrastingBase(theme.accent)),
    background = Color(theme.background), onBackground = Color(theme.text),
    surface = Color(theme.panel), onSurface = Color(theme.text),
    surfaceVariant = Color(theme.surface), onSurfaceVariant = Color(theme.textSecondary)
)

/** TV Material components use the existing Matrix roles, licensed typeface and visual direction. */
@Composable
internal fun MatrixTvTheme(theme: ThemeState = MatrixLayout.theme, content: @Composable () -> Unit) {
    val inset = with(LocalDensity.current) { MatrixLayout.focusInset.toPx() }
    val reveal = remember(inset) { object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =
            ComposeRevealPolicy.distance(offset, size, containerSize, inset)
    } }
    MaterialTheme(
        colorScheme = matrixColorScheme(theme),
        typography = MatrixTypography
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            LocalBringIntoViewSpec provides reveal, content = content)
    }
}
