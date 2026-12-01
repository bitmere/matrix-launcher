package com.matrix.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.isCrossWindowBlurEnabled
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties

internal val LocalMatrixSurfaceVisible = compositionLocalOf { true }

/**
 * Configures native API 31+ dialog window blurs via Compose 1.13 DialogProperties and
 * LocalWindowInfo.isCrossWindowBlurEnabled. MatrixPanel's frost/solid contrast floor never depends on this.
 */
@Composable
internal fun rememberMatrixDialogProperties(
    dismissOnBackPress: Boolean = true,
    backgroundBlurRadius: Dp = Dp.Unspecified,
    windowShape: Shape? = null,
): DialogProperties {
    val tier = LocalMatrixCapabilities.current.material
    val enabled = dialogBlurEnabled(tier, LocalWindowInfo.current.isCrossWindowBlurEnabled)
    return DialogProperties(
        dismissOnBackPress = dismissOnBackPress,
        usePlatformDefaultWidth = false,
        blurBehindRadius = if (enabled) MatrixGlass.blurRadius else Dp.Unspecified,
        backgroundBlurRadius = if (enabled) backgroundBlurRadius else Dp.Unspecified,
        scrimAlpha = 0f,
        windowShape = if (enabled) windowShape else null,
    )
}

@Composable
internal fun matrixDialogScrimColor(): Color {
    val tier = LocalMatrixCapabilities.current.material
    val enabled = dialogBlurEnabled(tier, LocalWindowInfo.current.isCrossWindowBlurEnabled)
    return Color.Black.copy(alpha = if (enabled) .28f else .44f)
}
