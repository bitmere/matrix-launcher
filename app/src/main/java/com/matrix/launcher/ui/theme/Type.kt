@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
package com.matrix.launcher

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography

/** Apple-style geometric Outfit typeface (OFL: weights 300, 400, 500). */
internal val MatrixOutfitFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.outfit, FontWeight.Light, variationSettings = FontVariation.Settings(FontVariation.weight(300))),
    Font(R.font.outfit, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
)

private fun matrixText(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontFamily = MatrixOutfitFamily,
        fontSize = size.sp,
        lineHeight = height.sp,
        fontWeight = weight,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
            mode = LineHeightStyle.Mode.PerLine,
        ),
    )

/** Shared TV Material 3 typographic scale. */
internal val MatrixTypography = Typography(
    displayLarge = matrixText(76, 84, FontWeight.Light),
    displayMedium = matrixText(56, 64, FontWeight.Light),
    displaySmall = matrixText(48, 56, FontWeight.Light),
    headlineLarge = matrixText(42, 50, FontWeight.Light),
    headlineMedium = matrixText(32, 40),
    headlineSmall = matrixText(26, 34),
    titleLarge = matrixText(22, 28, FontWeight.Medium),
    titleMedium = matrixText(18, 24, FontWeight.Medium),
    titleSmall = matrixText(16, 22, FontWeight.Medium),
    bodyLarge = matrixText(17, 24),
    bodyMedium = matrixText(14, 20),
    bodySmall = matrixText(12, 16),
    labelLarge = matrixText(15, 20, FontWeight.Medium),
    labelMedium = matrixText(12, 16, FontWeight.Medium),
    labelSmall = matrixText(11, 16, FontWeight.Medium),
)
