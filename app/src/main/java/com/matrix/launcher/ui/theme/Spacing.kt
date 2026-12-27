package com.matrix.launcher

import androidx.compose.ui.unit.dp

/** Shared static spacing, sizing, and touch-target constants across Matrix screens. */
internal object MatrixSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 6.dp
    val md = 8.dp
    val lg = 12.dp
    val xl = 16.dp
    val xxl = 20.dp
    val xxxl = 24.dp
    val section = 28.dp

    /** Minimum recommended interactive touch target on mobile/touch displays. */
    val minTouchTarget = 48.dp

    val panelWidth = 440.dp
    val panelInset = 30.dp
    val panelVerticalInset = 28.dp
    val edgeFade = 24.dp
    val focusInset = 8.dp
    val focusOutlineOffset = 1.dp
    val focusOutlineWidth = 2.dp
    val focusHaloSpread = 8.dp
    val homeArtworkEdge = 62.dp
    val dockInset = 12.dp
    val playbackTrackHeight = 4.dp
    val posterCaptionHorizontalPadding = 8.dp
    val posterCaptionVerticalPadding = 6.dp
}
