package com.matrix.launcher

import org.junit.Assert.*
import org.junit.Test

class MatrixGpuEvidenceTest {
    private fun baseline() = MatrixGpuEvidence().apply {
        repeat(MatrixGpuEvidence.baselineCount) { frame(12_000_000, 3_000_000, 0) }
    }
    @Test fun emptyEvidenceCannotPromote() {
        val evidence = MatrixGpuEvidence()
        assertFalse(evidence.qualified)
        assertEquals(MatrixMaterialQuality.STATIC, MatrixCapabilities.decide(false, false, 37,
            measuredGpu = evidence.qualified).material)
    }
    @Test fun measuredCompletionPromotesAndFailureRevokes() {
        val evidence = baseline()
        assertFalse(evidence.qualified)
        repeat(MatrixGpuEvidence.probeCount) { assertTrue(evidence.probe(5_000_000)) }
        assertEquals(MatrixMaterialQuality.FULL, MatrixCapabilities.decide(false, false, 33,
            measuredGpu = evidence.qualified).material)
        evidence.fail()
        assertEquals(MatrixMaterialQuality.STATIC, MatrixCapabilities.decide(false, false, 33,
            measuredGpu = evidence.qualified).material)
    }
    @Test fun probeWithoutBaselineCannotQualify() {
        val evidence = MatrixGpuEvidence()
        repeat(MatrixGpuEvidence.probeCount) { assertFalse(evidence.probe(1_000_000)) }
        assertFalse(evidence.qualified)
    }
    @Test fun omittedGpuDurationAllowsBaselineAndRepeatedBadFramesCloseGate() {
        val omitted = MatrixGpuEvidence()
        repeat(MatrixGpuEvidence.baselineCount) { omitted.frame(12_000_000L, 0L, 0) }
        assertTrue(omitted.baselineReady)
        val negativeGpu = MatrixGpuEvidence()
        repeat(MatrixGpuEvidence.baselineCount) { negativeGpu.frame(12_000_000L, -1L, 0) }
        assertTrue(negativeGpu.baselineReady)

        // Minor transient startup outliers are tolerated without closing baseline.
        val transient = MatrixGpuEvidence()
        repeat(MatrixGpuEvidence.maxBaselineOutliers) { transient.frame(20_000_000L, 1L, 0) }
        repeat(MatrixGpuEvidence.baselineCount) { transient.frame(12_000_000L, 4_000_000L, 0) }
        assertTrue(transient.baselineReady)

        for ((total, gpu, dropped) in listOf(
            Triple(0L, 1L, 0),
            Triple(MatrixGpuEvidence.totalLimit + 1, 1L, 0),
            Triple(1L, MatrixGpuEvidence.gpuLimit + 1, 0),
            Triple(1L, 1L, 1),
        )) {
            val evidence = MatrixGpuEvidence()
            repeat(MatrixGpuEvidence.maxBaselineOutliers + 1) { evidence.frame(total, gpu, dropped) }
            repeat(MatrixGpuEvidence.baselineCount) { evidence.frame(1, 1, 0) }
            assertFalse(evidence.baselineReady)
        }
    }
    @Test fun incompleteProbeStaysStatic() {
        val evidence = baseline()
        repeat(MatrixGpuEvidence.probeCount - 1) { evidence.probe(1) }
        assertFalse(evidence.qualified)
    }
    @Test fun badProbePermanentlyInvalidatesWholeRun() {
        for (bad in listOf(-1L, 0L, MatrixGpuEvidence.probeLimit + 1)) {
            val evidence = baseline()
            repeat(MatrixGpuEvidence.probeCount / 2) { evidence.probe(1) }
            assertFalse(evidence.probe(bad))
            repeat(MatrixGpuEvidence.probeCount) { evidence.probe(1) }
            assertFalse(evidence.qualified)
        }
    }
    @Test fun thresholdsAreInclusiveAndSafetyOverridesEvidence() {
        val evidence = MatrixGpuEvidence()
        repeat(MatrixGpuEvidence.baselineCount) {
            evidence.frame(MatrixGpuEvidence.totalLimit, MatrixGpuEvidence.gpuLimit, 0)
        }
        repeat(MatrixGpuEvidence.probeCount) { evidence.probe(MatrixGpuEvidence.probeLimit) }
        assertTrue(evidence.qualified)
        assertEquals(MatrixMaterialQuality.CHEAP, MatrixCapabilities.decide(true, false, 33,
            measuredGpu = evidence.qualified).material)
        assertEquals(MatrixMaterialQuality.CHEAP, MatrixCapabilities.decide(false, true, 33,
            measuredGpu = evidence.qualified).material)
    }
}
