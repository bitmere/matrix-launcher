package com.matrix.launcher

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf

internal enum class MatrixMaterialQuality { FULL, STATIC, CHEAP }
internal enum class MatrixMotionPolicy { NORMAL, REDUCED }

@ConsistentCopyVisibility
internal data class WallpaperWorkState private constructor(private val mode: Mode, private val epoch: Long) {
    private enum class Mode { READY, PRESSURE, STOPPED, FAILED }

    val allowed get() = mode == Mode.READY
    val pressured get() = mode == Mode.PRESSURE

    fun trim(foreground: Boolean) = when {
        mode == Mode.FAILED -> this
        foreground -> moveTo(Mode.PRESSURE)
        else -> stop()
    }

    fun stop() = if (mode == Mode.FAILED) this else moveTo(Mode.STOPPED)
    fun resume() = if (mode == Mode.STOPPED) moveTo(Mode.READY) else this
    fun recoverFromPressure() = if (mode == Mode.PRESSURE) moveTo(Mode.READY) else this
    fun fail() = moveTo(Mode.FAILED)
    fun accepts(started: WallpaperWorkState) = allowed && this == started

    private fun moveTo(next: Mode) = if (mode == next) this else WallpaperWorkState(next, epoch + 1)

    companion object {
        val Stopped = WallpaperWorkState(Mode.STOPPED, 0)
    }
}

/** Material, motion and cross-window support are independent runtime decisions. */
internal data class MatrixCapabilities(
    val material: MatrixMaterialQuality,
    val motion: MatrixMotionPolicy = MatrixMotionPolicy.NORMAL,
    val crossWindowBlur: Boolean = false,
) {
    val liveBlur get() = material == MatrixMaterialQuality.FULL
    val wallpaper get() = material != MatrixMaterialQuality.CHEAP
    val animations get() = material == MatrixMaterialQuality.FULL && motion == MatrixMotionPolicy.NORMAL
    val transitions get() = material != MatrixMaterialQuality.CHEAP && motion == MatrixMotionPolicy.NORMAL

    fun withWallpaperWork(state: WallpaperWorkState) =
        if (state.allowed) this else copy(material = MatrixMaterialQuality.CHEAP)
    companion object {
        val FULL = MatrixCapabilities(MatrixMaterialQuality.FULL)
        val STATIC = MatrixCapabilities(MatrixMaterialQuality.STATIC)
        val CHEAP = MatrixCapabilities(MatrixMaterialQuality.CHEAP)
        /** measuredGpu must come from device profiling, never SDK inference. Defaults closed. */
        fun decide(safeMode: Boolean, lowRam: Boolean, sdkInt: Int, measuredGpu: Boolean = false,
                   allocationFailed: Boolean = false, lowEffects: Boolean = false,
                   reducedMotion: Boolean = false, crossWindowSupported: Boolean = false): MatrixCapabilities {
            val tier = when {
                safeMode || lowRam || allocationFailed || lowEffects -> MatrixMaterialQuality.CHEAP
                sdkInt >= 31 && measuredGpu -> MatrixMaterialQuality.FULL
                else -> MatrixMaterialQuality.STATIC
            }
            return MatrixCapabilities(tier, if (reducedMotion) MatrixMotionPolicy.REDUCED else MatrixMotionPolicy.NORMAL,
                sdkInt >= 31 && crossWindowSupported)
        }
    }
}
internal val LocalMatrixCapabilities: ProvidableCompositionLocal<MatrixCapabilities> =
    compositionLocalOf { MatrixCapabilities.STATIC }
