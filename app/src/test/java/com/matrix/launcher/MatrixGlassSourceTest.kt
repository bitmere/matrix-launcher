package com.matrix.launcher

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
        val job = launch {
            source.loadWallpaper(ready, load = { delay(10_000); 1 }, publish = { published++ })
        }
        delay(100)
        source.changeWork(source.work.trim(true))
        runCatching { job.join() }
        assertTrue(job.isCancelled)
        assertEquals(0, published)
        // Recovery is the stop/resume cycle: the same wallpaper publishes again.
        source.changeWork(source.work.stop())
        source.changeWork(source.work.resume())
        val recovered = source.work
        assertTrue(recovered.allowed)
        source.loadWallpaper(recovered, load = { 1 }, publish = { published++ })
        assertEquals(1, published)
    }
}
