package com.matrix.launcher

internal enum class HeaderTreatment { LIVE, FROST, SOLID }
// The live blur does not yet have a verified contrast envelope.
internal val HeaderTreatment.chromeTreatment get() = if (this == HeaderTreatment.LIVE) HeaderTreatment.SOLID else this

internal fun headerTreatment(tier: MatrixMaterialQuality, active: Boolean, sdkInt: Int, wallpaperReady: Boolean) = when {
    tier == MatrixMaterialQuality.FULL && active && sdkInt >= 32 && wallpaperReady -> HeaderTreatment.LIVE
    else -> homeFrostTreatment(tier, wallpaperReady)
}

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

