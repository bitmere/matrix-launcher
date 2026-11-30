package com.matrix.launcher

internal enum class HeaderTreatment { CPU_WARP, AGSL_WARP, FROST, SOLID }
internal enum class ToolbarWarpBackend(val treatment: HeaderTreatment) {
    CPU(HeaderTreatment.CPU_WARP), AGSL(HeaderTreatment.AGSL_WARP),
}

/** The bounded CPU lens needs held frost. AGSL also requires GPU qualification. */
internal fun toolbarWarpBackend(tier: MatrixMaterialQuality, sdkInt: Int): ToolbarWarpBackend? = when {
    tier == MatrixMaterialQuality.CHEAP -> null
    sdkInt in 31..32 -> ToolbarWarpBackend.CPU
    sdkInt >= 33 && tier == MatrixMaterialQuality.FULL -> ToolbarWarpBackend.AGSL
    else -> null
}

/** Callers supply only crops whose bitmap, geometry and contrast solution still match. */
internal fun homeChromeTreatment(
    warp: ToolbarWarpBackend?, frostVerified: Boolean, active: Boolean = true, scrolling: Boolean = false,
): HeaderTreatment = when {
    scrolling -> HeaderTreatment.SOLID
    active && warp != null -> warp.treatment
    frostVerified -> HeaderTreatment.FROST
    else -> HeaderTreatment.SOLID
}

/** Dock and playback continue to use held frost whenever the wallpaper tier allows it. */
internal fun homeFrostTreatment(tier: MatrixMaterialQuality, wallpaperReady: Boolean) =
    if (tier == MatrixMaterialQuality.CHEAP || !wallpaperReady) HeaderTreatment.SOLID else HeaderTreatment.FROST

internal fun dialogBlurEnabled(tier: MatrixMaterialQuality, supported: Boolean) =
    tier == MatrixMaterialQuality.FULL && supported

internal object MatrixFocusMotion {
    const val stiffness = 600f
    const val damping = 1f
    const val threshold = .00075f
    fun target(focused: Boolean, pressed: Boolean, focusedScale: Float) =
        if (pressed || !focused) 1f else focusedScale
}

