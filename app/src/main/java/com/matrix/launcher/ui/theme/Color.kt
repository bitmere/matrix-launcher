package com.matrix.launcher

import androidx.compose.ui.graphics.Color

/**
 * Centralized semantic, overlay, orb, and optical highlight color tokens.
 * User-configurable surface/background/text/accent colors continue to flow
 * from [ThemeState] and `theme.json` via [matrixColorScheme].
 */
internal object MatrixColors {
    // Live TV / IPTV player & browser overlays
    val OverlayNumericPill = Color(0xE812141B)
    val OverlayErrorCard = Color(0xE6141418)
    val OverlayInfoPanel = Color(0xE0101218)
    val OverlayGuideDrawer = Color(0xE30C0E14)
    val OverlayTracksPicker = Color(0xEE12141B)
    val OverlayBrowseDrawer = Color(0xFA101219)

    // Semantic status accents (dark surface / focused light pill variants)
    val LiveDot = Color(0xFFFF5C5C)
    val LiveTextDark = Color(0xFFFF6B6B)
    val LiveTextLight = Color(0xFFC62828)
    val ErrorAccent = Color(0xFFFF8A4C)
    val WarningAmber = Color(0xFFFFD166)
    val FavoriteGoldLight = Color(0xFFB26A00)

    // Quality / metadata badges
    val HdBgDark = Color(0x384CC9F0)
    val HdBgLight = Color(0x29005B7F)
    val HdTextDark = Color(0xFF9BE7FF)
    val HdTextLight = Color(0xFF004B6B)
    val HdProgressDark = Color(0xFF4CC9F0)
    val HdProgressLight = Color(0xFF005B7F)
    val GeoBgDark = Color(0x38FF9F1C)
    val GeoBgLight = Color(0x29E65100)
    val GeoTextDark = Color(0xFFFFCA7A)
    val GeoTextLight = Color(0xFFBF360C)
    val HttpBgDark = Color(0x33FF6B6B)
    val HttpBgLight = Color(0x24C62828)
    val HttpTextDark = Color(0xFFFFB4B4)
    val HttpTextLight = Color(0xFFB71C1C)
    val FocusedNeutralText = Color(0xFF222222)

    // Liquid Glass directional Fresnel highlights
    val GlassEdgeSoftBlue = Color(0x18CBEBFF)
    val GlassEdgeBright = Color(0x38F2F8FF)
    val GlassEdgeRim = Color(0x0DFFFFFF)
    val GlassGlintStrong = Color(0x94F2F8FF)
    val GlassGlintMid = Color(0x3AE8F6FF)
    val GlassGlintFade = Color(0x0AFFFFFF)
    val GlassGlintCool = Color(0x16D5EFFF)
    val GlassGlintBounce = Color(0x48FFFFFF)
    val GlassTopHighlight = Color(0x5CF6FBFF)
    val GlassInnerShadow = Color(0x1A000000)
    val GlassFocusLightCore = Color(0x72F4F9FF)
    val GlassFocusLightHalo = Color(0x2EE6F3FF)

    // Search & AI Aurora Orb fallback palette
    val OrbAtmosAi = Color(0x48BD99FE)
    val OrbAtmosSearch = Color(0x424893FC)
    val OrbAtmosAiMid = Color(0x283186FF)
    val OrbAtmosSearchMid = Color(0x22749BFF)
    val OrbAiBlue = Color(0xCC3186FF)
    val OrbAiViolet = Color(0xDCBD99FE)
    val OrbAiCoral = Color(0xECFC413D)
    val OrbAiYellow = Color(0xE8FFE432)
    val OrbAiGreen = Color(0xCC00B95C)
    val OrbSearchBlue = Color(0xBC3186FF)
    val OrbSearchSky = Color(0xD44893FC)
    val OrbSearchPeriwinkle = Color(0xD4969DFF)
    val OrbSearchViolet = Color(0xBCBD99FE)
    val OrbSpineIce = Color(0xCC8CC2FF)
    val OrbSpineBlush = Color(0xE6FFD2DC)
    val OrbSpineCream = Color(0xE6FFF4A0)
    val OrbSpineMint = Color(0xCC7BE0AE)
    val OrbSpineSearchMid = Color(0xE0E4E8FF)
    val OrbSpineSearchEnd = Color(0xCCD8C4FF)
}
