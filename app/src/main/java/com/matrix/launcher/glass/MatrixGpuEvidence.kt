package com.matrix.launcher

/** Process-local evidence. A failed or incomplete run never grants FULL. No model allowlist. */
internal class MatrixGpuEvidence {
    private var frames = 0
    private var baselineOutliers = 0
    private var failed = false
    private val blurSamples = mutableListOf<Long>()
    val baselineReady get() = !failed && frames == baselineCount
    val qualified get() = baselineReady && blurSamples.size == probeCount
    fun frame(totalNanos: Long, gpuNanos: Long, dropped: Int) {
        if (failed || frames == baselineCount) return
        if (isBadFrame(totalNanos, gpuNanos, dropped)) {
            if (++baselineOutliers > maxBaselineOutliers) failed = true
        } else {
            frames++
        }
    }
    fun probe(completionNanos: Long): Boolean {
        if (!baselineReady || completionNanos !in 1..probeLimit) { fail(); return false }
        if (blurSamples.size < probeCount) blurSamples.add(completionNanos)
        return true
    }
    fun fail() { failed = true; blurSamples.clear() }
    companion object {
        const val baselineCount = 48
        const val maxBaselineOutliers = 3
        const val probeCount = 12
        const val totalLimit = 16_000_000L
        const val gpuLimit = 8_000_000L
        const val probeLimit = 8_000_000L

        /** Drivers that omit per-frame GPU duration report gpuNanos <= 0; treat only positive overruns as bad. */
        fun isBadFrame(totalNanos: Long, gpuNanos: Long, dropped: Int): Boolean =
            totalNanos !in 1..totalLimit || (gpuNanos > 0L && gpuNanos > gpuLimit) || dropped != 0
    }
}
