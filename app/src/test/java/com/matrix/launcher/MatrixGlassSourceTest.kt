package com.matrix.launcher

import android.content.ComponentCallbacks2
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** JVM-only tests for the glass worker's trim cancellation and stop/resume recovery. */
class MatrixGlassSourceTest {

    @Test fun parkedWorkDoesNotLoadOrPublish() = runBlocking {
        val source = MatrixGlassSource()
        val ready = WallpaperWorkState.Stopped.resume()
        source.changeWork(ready)
        source.changeWork(source.work.trim(true))
        assertFalse(source.work.allowed)
        var loaded = false
        var published = false
        source.loadWallpaper(ready, load = { loaded = true; 1 }, publish = { published = true })
        assertFalse(loaded)
        assertFalse(published)
    }

    @Test fun trimCancelsInFlightLoadAndStopResumeRecovers() = runBlocking {
        val source = MatrixGlassSource()
        val ready = WallpaperWorkState.Stopped.resume()
        source.changeWork(ready)
        var published = 0
        val started = CompletableDeferred<Unit>()
        val job = launch {
            source.loadWallpaper(ready, load = { started.complete(Unit); delay(10_000); 1 }, publish = { published++ })
        }
        started.await()
        source.changeWork(source.work.trim(true))
        runCatching { job.join() }
        assertTrue(job.isCancelled)
        assertEquals(0, published)
        // Recovery is the stop/resume cycle: the same wallpaper publishes again.
        source.changeWork(source.work.stop())
        assertTrue(source.work.keepsHeldWallpaper)
        source.changeWork(source.work.resume())
        val recovered = source.work
        assertTrue(recovered.allowed)
        source.loadWallpaper(recovered, load = { 1 }, publish = { published++ })
        assertEquals(1, published)
    }

    @Suppress("DEPRECATION")
    @Test fun trimLevelsDistinguishModerateLowUiHiddenBackgroundAndCritical() = runBlocking {
        val source = MatrixGlassSource()
        val ready = WallpaperWorkState.Stopped.resume()
        source.changeWork(ready)

        // Moderate and foreground running-low trim do not park into pressure.
        source.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, foreground = true)
        assertEquals(ready, source.work)
        source.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, foreground = true)
        assertEquals(ready, source.work)

        // UI-hidden and background trims stop work so ON_RESUME restores READY.
        source.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, foreground = true)
        assertFalse(source.work.allowed)
        assertFalse(source.work.pressured)
        assertTrue(source.work.keepsHeldWallpaper)
        source.changeWork(source.work.resume())
        assertTrue(source.work.allowed)

        source.trimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, foreground = false)
        assertFalse(source.work.allowed)
        assertFalse(source.work.pressured)
        source.changeWork(source.work.resume())
        assertTrue(source.work.allowed)

        // Running-critical in foreground enters PRESSURE and can recover cleanly.
        val beforeCritical = source.work
        var published = 0
        val started = CompletableDeferred<Unit>()
        val job = launch {
            source.loadWallpaper(beforeCritical, load = { started.complete(Unit); delay(10_000); 1 }, publish = { published++ })
        }
        started.await()
        source.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, foreground = true)
        runCatching { job.join() }
        assertTrue(job.isCancelled)
        assertTrue(source.work.pressured)
        assertFalse(source.work.allowed)
        assertEquals(0, published)

        source.changeWork(source.work.recoverFromPressure())
        assertTrue(source.work.allowed)
        assertFalse(source.work.pressured)
        source.loadWallpaper(source.work, load = { 1 }, publish = { published++ })
        assertEquals(1, published)
    }

    @Test fun pressureRecoveryStartsFastAndBacksOffOnRepeatedTrims() {
        assertEquals(800L, pressureRecoveryWaitMs(attempt = 0, recentRecoveries = 0))
        assertEquals(2_000L, pressureRecoveryWaitMs(attempt = 1, recentRecoveries = 0))
        assertEquals(2_000L, pressureRecoveryWaitMs(attempt = 0, recentRecoveries = 1))
        assertEquals(4_000L, pressureRecoveryWaitMs(attempt = 1, recentRecoveries = 1))
        assertEquals(15_000L, pressureRecoveryWaitMs(attempt = 5, recentRecoveries = 2))
    }

    @Test fun matchesSourceTracksWallpaperIdentityAndGenerationAcrossParkAndClear() {
        val source = MatrixGlassSource()
        val first = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            source.publishDecoded(first, identity = "/tmp/old.jpg", generation = 1L)
            assertTrue(source.matchesSource("/tmp/old.jpg", 1L))
            assertFalse(source.matchesSource("/tmp/new.jpg", 1L))
            assertFalse(source.matchesSource("/tmp/old.jpg", 2L))

            source.parkHeldWallpaper()
            assertSame(first, source.decoded)
            assertTrue(source.matchesSource("/tmp/old.jpg", 1L))
            assertFalse(source.matchesSource("/tmp/new.jpg", 2L))

            source.clear()
            assertNull(source.decoded)
            assertFalse(source.matchesSource("/tmp/old.jpg", 1L))
        } finally {
            first.recycle()
        }
    }
}
