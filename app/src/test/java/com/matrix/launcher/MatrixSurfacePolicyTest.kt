package com.matrix.launcher

import org.junit.Assert.*
import org.junit.Test

class MatrixSurfacePolicyTest {
    @Test fun toolbarWarpNeedsHeldFrostAndUsesTheBackendForItsApi() {
        for ((sdk, expected) in listOf(26 to ToolbarWarpBackend.CPU, 29 to ToolbarWarpBackend.CPU,
            30 to ToolbarWarpBackend.CPU, 31 to ToolbarWarpBackend.CPU, 32 to ToolbarWarpBackend.CPU,
            33 to ToolbarWarpBackend.AGSL, 37 to ToolbarWarpBackend.AGSL)) {
            val qualified = MatrixCapabilities.decide(false, false, sdk, measuredGpu = true)
            val failedProbe = MatrixCapabilities.decide(false, false, sdk, measuredGpu = false)
            val lowRam = MatrixCapabilities.decide(false, true, sdk, measuredGpu = true)
            assertEquals(expected, toolbarWarpBackend(qualified.material, sdk))
            // Cached CPU refraction remains available on every API 26+ device
            // with held frost. Only the AGSL enhancement needs API 33+ qualification.
            assertEquals(ToolbarWarpBackend.CPU, toolbarWarpBackend(failedProbe.material, sdk))
            assertEquals(HeaderTreatment.FROST, homeFrostTreatment(failedProbe.material, wallpaperReady = true))
            assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(failedProbe.material, wallpaperReady = false))
            assertNull(toolbarWarpBackend(lowRam.material, sdk))
            assertEquals(HeaderTreatment.SOLID, homeFrostTreatment(lowRam.material, wallpaperReady = true))
        }
        assertEquals(ToolbarWarpBackend.CPU, toolbarWarpBackend(MatrixMaterialQuality.FULL, 30))
        assertEquals(ToolbarWarpBackend.CPU, toolbarWarpBackend(MatrixMaterialQuality.STATIC, 26))
        assertNull(toolbarWarpBackend(MatrixMaterialQuality.CHEAP, 26))
    }

    @Test fun toolbarFallsBackToVerifiedFrostThenSolid() {
        for (backend in ToolbarWarpBackend.entries) {
            assertEquals(backend.treatment, homeChromeTreatment(backend, frostVerified = true))
            assertEquals(HeaderTreatment.FROST, homeChromeTreatment(backend, frostVerified = true, active = false))
            assertEquals(HeaderTreatment.SOLID, homeChromeTreatment(backend, frostVerified = false, active = false))
            assertEquals(HeaderTreatment.SOLID, homeChromeTreatment(backend, frostVerified = true, scrolling = true))
        }
        assertEquals(HeaderTreatment.FROST, homeChromeTreatment(null, frostVerified = true))
        assertEquals(HeaderTreatment.SOLID, homeChromeTreatment(null, frostVerified = false))
        assertEquals(HeaderTreatment.SOLID, homeChromeTreatment(null, frostVerified = true, scrolling = true))
    }
    @Test fun supportLossDisablesDialogEnhancementAtEveryTier() {
        MatrixMaterialQuality.entries.forEach { tier ->
            assertFalse(dialogBlurEnabled(tier, false))
            assertEquals(tier == MatrixMaterialQuality.FULL, dialogBlurEnabled(tier, true))
        }
    }
    @Test fun pressAndFocusLossRestoreLibraryRestingTarget() {
        assertEquals(1f, MatrixFocusMotion.target(true, true, 1.015f))
        assertEquals(1f, MatrixFocusMotion.target(false, true, 1.015f))
        assertEquals(1f, MatrixFocusMotion.target(false, false, 1.015f))
        assertEquals(1.015f, MatrixFocusMotion.target(true, false, 1.015f))
    }
    @Test fun themeFocusScaleIsPreservedIncludingDisabledScale() {
        for (scale in listOf(1f, 1.015f, 1.1f)) {
            assertEquals(scale, MatrixFocusMotion.target(true, false, scale))
            assertEquals(1f, MatrixFocusMotion.target(true, true, scale))
        }
    }
}
