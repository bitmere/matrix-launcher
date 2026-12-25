package com.matrix.launcher

import org.junit.Assert.*
import org.junit.Test

class MatrixCapabilitiesTest {
    @Test fun unmeasuredGpuDefaultsToStatic() {
        assertEquals(MatrixCapabilities.STATIC, MatrixCapabilities.decide(false, false, 37))
    }
    @Test fun measuredModernGpuGetsFull() {
        assertEquals(MatrixCapabilities.FULL, MatrixCapabilities.decide(false, false, 31, measuredGpu = true))
    }
    @Test fun measuredGpuGetsFullOnApi31And32() {
        // Locks in the API 31/32 enablement: the GPU qualification may now
        // produce measuredGpu on 31/32 (fence-less probe), so decide() must
        // grant FULL there, not just on 33+.
        assertEquals(MatrixCapabilities.FULL, MatrixCapabilities.decide(false, false, 31, measuredGpu = true))
        assertEquals(MatrixCapabilities.FULL, MatrixCapabilities.decide(false, false, 32, measuredGpu = true))
    }
    @Test fun cheapVariantWhenSafeMode() {
        assertEquals(MatrixCapabilities.CHEAP, MatrixCapabilities.decide(true, false, 31))
    }
    @Test fun cheapVariantWhenLowRam() {
        assertEquals(MatrixCapabilities.CHEAP, MatrixCapabilities.decide(false, true, 31))
    }
    @Test fun cheapVariantWhenBoth() {
        assertEquals(MatrixCapabilities.CHEAP, MatrixCapabilities.decide(true, true, 31))
    }
    @Test fun liveBlurEligibilityMatrixRetainsOldSdkAndMemoryCoverage() {
        for (sdk in listOf(26, 30, 31, 32, 34, 37)) for (safe in listOf(false, true))
            for (ram in listOf(false, true)) for (measured in listOf(false, true)) {
                val value = MatrixCapabilities.decide(safe, ram, sdk, measured)
                assertEquals("sdk=$sdk safe=$safe lowRam=$ram measured=$measured",
                    sdk >= 31 && measured && !safe && !ram, value.liveBlur)
                assertEquals(!safe && !ram, value.wallpaper)
                assertEquals(value.liveBlur, value.animations)
                assertEquals(!safe && !ram, value.transitions)
            }
    }
    @Test fun failureAndUserLowEffectsOverrideMeasuredGpu() {
        assertEquals(MatrixCapabilities.CHEAP, MatrixCapabilities.decide(false, false, 37, true, allocationFailed = true))
        assertEquals(MatrixCapabilities.CHEAP, MatrixCapabilities.decide(false, false, 37, true, lowEffects = true))
    }

    @Test fun wallpaperWorkStartsStoppedAndResumes() {
        val stopped = WallpaperWorkState.Stopped
        assertFalse(stopped.allowed)
        assertTrue(stopped.keepsHeldWallpaper)
        val ready = stopped.resume()
        assertTrue(ready.allowed)
        assertFalse(ready.keepsHeldWallpaper)
        assertFalse(ready.trim(true).keepsHeldWallpaper)
        assertTrue(ready.accepts(ready))
        assertFalse(stopped.accepts(stopped))
    }

    @Test fun foregroundTrimParksWorkUntilStopAndResume() {
        val ready = WallpaperWorkState.Stopped.resume()
        val pressured = ready.trim(true)
        assertFalse(pressured.allowed)
        // A repeated trim neither restarts work nor churns the epoch.
        assertEquals(pressured, pressured.trim(true))
        // Resume alone does not recover foregrounded work; the defined
        // recovery point is the stop/resume cycle.
        assertEquals(pressured, pressured.resume())
        val stopped = pressured.stop()
        assertFalse(stopped.allowed)
        assertTrue(stopped.resume().allowed)
        // A background trim stops work directly.
        assertFalse(ready.trim(false).allowed)
        assertTrue(ready.trim(false).resume().allowed)
    }

    @Test fun failedWallpaperWorkIsSticky() {
        val failed = WallpaperWorkState.Stopped.resume().fail()
        assertFalse(failed.allowed)
        assertEquals(failed, failed.resume())
        assertEquals(failed, failed.stop())
        assertEquals(failed, failed.trim(true))
        assertEquals(failed, failed.trim(false))
        assertEquals(failed, failed.recoverFromPressure())
    }

    @Test fun recoverFromPressureRestoresOnlyPressuredWork() {
        val stopped = WallpaperWorkState.Stopped
        assertFalse(stopped.pressured)
        assertEquals(stopped, stopped.recoverFromPressure())

        val ready = stopped.resume()
        assertFalse(ready.pressured)
        assertEquals(ready, ready.recoverFromPressure())

        val pressured = ready.trim(true)
        assertTrue(pressured.pressured)
        assertFalse(pressured.allowed)

        val recovered = pressured.recoverFromPressure()
        assertTrue(recovered.allowed)
        assertFalse(recovered.pressured)
        assertTrue(recovered.accepts(recovered))
        assertFalse(recovered.accepts(ready))
    }

    @Test fun wallpaperWorkAcceptsOnlyItsOwnEpoch() {
        val first = WallpaperWorkState.Stopped.resume()
        val parked = first.trim(true)
        assertFalse(parked.accepts(first))
        val recovered = parked.stop().resume()
        assertTrue(recovered.accepts(recovered))
        assertFalse(recovered.accepts(first))
    }

    @Test fun withWallpaperWorkDemotesOnlyWhenWorkIsNotAllowed() {
        val ready = WallpaperWorkState.Stopped.resume()
        assertEquals(MatrixCapabilities.FULL, MatrixCapabilities.FULL.withWallpaperWork(ready))
        val pressured = ready.trim(true)
        val demoted = MatrixCapabilities.FULL.withWallpaperWork(pressured)
        assertEquals(MatrixMaterialQuality.CHEAP, demoted.material)
        assertFalse(demoted.wallpaper)
        assertFalse(demoted.liveBlur)
        assertEquals(MatrixMotionPolicy.NORMAL, demoted.motion)
        assertEquals(MatrixMaterialQuality.CHEAP,
            MatrixCapabilities.STATIC.withWallpaperWork(WallpaperWorkState.Stopped).material)
    }
    @Test fun motionPolicyIsIndependentOfMaterial() {
        val value = MatrixCapabilities.decide(false, false, 31, true, reducedMotion = true)
        assertTrue(value.liveBlur); assertFalse(value.transitions); assertFalse(value.animations)
        assertEquals(MatrixMotionPolicy.REDUCED, value.motion)
        val static = MatrixCapabilities.decide(false, false, 31, reducedMotion = false)
        assertFalse(static.liveBlur); assertTrue(static.transitions); assertFalse(static.animations)
    }
}
