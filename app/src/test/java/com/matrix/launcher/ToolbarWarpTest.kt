package com.matrix.launcher

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.time.Duration
import kotlin.math.sqrt

class ToolbarWarpTest {
    private val key = GlassSourceKey("wallpaper", 1, 160, 120, 160, 120, 1f, GlassCrop(), 18f,
        HomeGlassPolicy.black, GlassDim(0f, 0f, 0f))
    private val crop = HomeCrop(20f, 36f, 116f, 84f)
    private val request = ToolbarWarpRequest(HomeFrostPublication(key), crop, 12f, ToolbarWarpBackend.CPU)

    @Test fun emptyFenceSkipsWaitingAndCloses() = runBlocking {
        var closed = false
        val fence = AutoCloseable { closed = true }
        assertTrue(readbackFenceReady(ReadbackDeadline(toolbarReadbackNanos) { 0L }, { fence }, { false }) { _, _ ->
            error("An empty fence must never be awaited")
        })
        assertTrue(closed)
    }

    @Test fun qualificationRejectsAnEmptyFenceWithoutWaitingAndClosesIt() = runBlocking {
        var closed = false
        val fence = AutoCloseable { closed = true }
        assertFalse(readbackFenceReady(ReadbackDeadline(toolbarReadbackNanos) { 0L }, { fence }, { false },
            acceptEmpty = false) { _, _ -> error("An empty fence must never be awaited") })
        assertTrue(closed)
    }

    @Test fun planeMappingThatUsesTheRemainingBudgetSkipsTheRasterCopy() {
        var clock = 0L
        val deadline = ReadbackDeadline(toolbarReadbackNanos) { clock }
        assertNull(readbackRaster(deadline,
            mapPlane = { clock = toolbarReadbackNanos; Unit },
            copyRaster = { error("Late plane should never be copied") },
            recycle = { _: Unit -> error("No raster was allocated") },
        ))
    }

    @Test fun aLateRasterIsRecycledAndAnOnTimeRasterIsReturned() {
        for (elapsed in listOf(toolbarReadbackNanos - 1, toolbarReadbackNanos)) {
            var clock = 0L
            val deadline = ReadbackDeadline(toolbarReadbackNanos) { clock }
            val raster = Any()
            val recycled = mutableListOf<Any>()
            val result = readbackRaster(deadline,
                mapPlane = { Unit },
                copyRaster = { clock = elapsed; raster },
                recycle = { recycled.add(it) },
            )
            if (elapsed < toolbarReadbackNanos) {
                assertSame(raster, result)
                assertTrue(recycled.isEmpty())
            } else {
                assertNull(result)
                assertSame(raster, recycled.single())
            }
        }
    }

    @Test fun validFenceMustSignalBeforeReadback() = runBlocking {
        for (signalTime in listOf(99_000_000L, toolbarReadbackNanos)) {
            var clock = 0L
            var closed = false
            val fence = AutoCloseable { closed = true }
            val ready = readbackFenceReady(ReadbackDeadline(toolbarReadbackNanos) { clock }, { fence }, { true }) { _, timeout ->
                assertEquals(Duration.ZERO, timeout)
                clock = signalTime
                true
            }
            assertEquals(signalTime < toolbarReadbackNanos, ready)
            assertTrue(closed)
        }
    }

    @Test fun fenceCancellationPropagates() = runBlocking {
        val cancelled = CancellationException("Superseded toolbar")
        var closed = false
        val fence = AutoCloseable { closed = true }
        val failure = runCatching {
            readbackFenceReady(ReadbackDeadline(toolbarReadbackNanos) { 0L }, { fence }, { true }, pause = { throw cancelled }) { _, _ -> false }
        }.exceptionOrNull()
        assertSame(cancelled, failure)
        assertTrue(closed)
    }

    @Test fun unsignaledAgslFenceStopsAtTheReadbackDeadlineAndReleasesTheSlot() = runBlocking {
        val worker = ToolbarAgslWorker<Int>(waitMillis = 4_000) { error("Unexpected output $it") }
        var clock = 0L
        var polls = 0
        var closed = false
        val fence = AutoCloseable { closed = true }
        assertNull(worker.prepare {
            if (readbackFenceReady(ReadbackDeadline(toolbarReadbackNanos) { clock }, { fence }, { true }, pause = { clock += 1_000_000L }) { _, timeout ->
                    assertEquals(Duration.ZERO, timeout)
                    assertTrue(clock < toolbarReadbackNanos)
                    polls++
                    false
                }) 1 else null
        })
        assertEquals(toolbarReadbackNanos, clock)
        assertEquals(100, polls)
        assertTrue(closed)
        assertEquals(2, worker.prepare { 2 })
    }

    @Test fun flatRimDisplacementFadesQuadraticallyAndLeavesTheCentreUnchanged() {
        val geometry = requireNotNull(ToolbarWarpGeometry.create(request))
        val x = crop.width / 2f
        fun sampleY(y: Float) = Float.fromBits(geometry.sample(x, y) { sx, sy ->
            assertEquals(crop.left + x, sx, 0f)
            sy.toRawBits()
        })

        for (step in 1..32) {
            check(sampleY(geometry.rim * step / 32f) > sampleY(geometry.rim * (step - 1) / 32f))
        }
        assertEquals(crop.top + geometry.strength, sampleY(0f), 0f)
        assertEquals(crop.top + geometry.rim / 2f + geometry.strength / 4f, sampleY(geometry.rim / 2f), 0f)
        assertEquals(crop.top + geometry.rim, sampleY(geometry.rim), 0f)
        assertEquals(crop.top + geometry.rim + 1f, sampleY(geometry.rim + 1f), 0f)
        assertEquals(crop.top + crop.height / 2f, sampleY(crop.height / 2f), 0f)
        assertEquals(crop.bottom - geometry.strength, sampleY(crop.height), 0f)
    }

    @Test fun roundedCornerPushesAlongTheDiagonalAndSamplesStayInsideTheCrop() {
        val geometry = requireNotNull(ToolbarWarpGeometry.create(request))
        val onArc = geometry.radius * (1f - 1f / sqrt(2f))
        val offset = onArc + geometry.strength / sqrt(2f)
        geometry.sample(onArc, onArc) { sx, sy ->
            assertEquals(crop.left + offset, sx, .0001f)
            assertEquals(crop.top + offset, sy, .0001f)
            0
        }
        val row = IntArray(geometry.width)
        repeat(geometry.height) { y ->
            geometry.sampleRow(y, row) { sx, sy ->
                assertTrue(sx in crop.left..crop.right)
                assertTrue(sy in crop.top..crop.bottom)
                0
            }
        }
    }

    @Test fun oversizedGeometryIsCappedAndCornerRadiusFitsTheShortSide() {
        val large = key.copy(width = 854, height = 480, displayWidth = 1920, displayHeight = 1080)
        val full = HomeCrop(0f, 0f, 1920f, 1080f)
        val geometry = requireNotNull(ToolbarWarpGeometry.create(
            request.copy(publication = HomeFrostPublication(large), crop = full, cornerPx = 1000f)))
        assertTrue(geometry.width in 1..large.width)
        assertTrue(geometry.height in 1..large.height)
        assertTrue(geometry.width * geometry.height <= 65_536)
        assertEquals(full.height / 2f, geometry.radius, 0f)
    }

    @Test fun invalidGeometryRejectsWarp() {
        val invalidCrops = listOf(crop.copy(left = -1f), crop.copy(right = 161f), crop.copy(top = -1f),
            crop.copy(bottom = 121f), crop.copy(right = crop.left), crop.copy(bottom = Float.NaN))
        for (invalid in invalidCrops) {
            assertNull(ToolbarWarpGeometry.create(request.copy(crop = invalid)))
        }
        assertNull(ToolbarWarpGeometry.create(request.copy(publication = HomeFrostPublication(key.copy(width = 0)))))
    }

    @Test fun contrastUsesTheCpuRasterAndItsFilterBounds() {
        val geometry = requireNotNull(ToolbarWarpGeometry.create(request))
        val black = HomeGlassPolicy.black
        val white = HomeGlassPolicy.white
        fun heldPixel(x: Float, y: Float) =
            if (x - crop.left in 32f..64f && y - crop.top in 0f..2f) white else black

        val raster = BufferedImage(key.width, key.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until raster.height) for (x in 0 until raster.width) {
            raster.setRGB(x, y, heldPixel(x + .5f, y + .5f))
        }
        val frostBounds = HomeWallpaperBounds.collect(key.width, key.height, 20, 15) { y, row ->
            raster.getRGB(0, y, row.size, 1, row, 0, row.size)
        }
        val frost = HomeChromeSamples(HomeCrop(0f, 0f, 160f, 120f), key.displayHeight, key.dim, frostBounds)
        val pixels = raster.getRGB(crop.left.toInt(), crop.top.toInt(), geometry.width,
            geometry.height, null, 0, geometry.width)
        val warpedRaster = BufferedImage(geometry.width, geometry.height, BufferedImage.TYPE_INT_ARGB)
        val outputRow = IntArray(geometry.width)
        for (y in 0 until geometry.height) {
            sampleLensRow(geometry, pixels, y, outputRow)
            warpedRaster.setRGB(0, y, geometry.width, 1, outputRow, 0, geometry.width)
        }
        val warped = measureToolbarWarp(request, geometry.width, geometry.height) { y, row ->
            warpedRaster.getRGB(0, y, row.size, 1, row, 0, row.size)
        }
        assertEquals(white, frost.samples(crop).maxBy { GlassContrast.luminance(it.brightest) }.brightest)
        // The white stripe is excluded by refraction. Only the directional reflection
        // can brighten the black patch, by at most 24% of a channel.
        val peak = warpedRaster.getRGB(0, 0, geometry.width, geometry.height, null, 0, geometry.width)
            .maxOf { it and 255 }
        assertTrue("Peak reflection was $peak", peak in 1..61)
        // HomeChromeSamples pads each filtered channel by two levels.
        assertEquals(peak + 2, warped.samples(crop).maxOf { it.brightest and 255 })
        assertEquals(black, warpedRaster.getRGB(geometry.width / 2, geometry.height / 2))
        val frostTone = requireNotNull(frost.chromeTone(crop, white, white, black))
        val warpedTone = requireNotNull(warped.chromeTone(crop, white, white, black))
        assertEquals(white, warpedTone.foreground)
        assertTrue(warpedTone.fillAlpha < frostTone.fillAlpha)
        for (range in warped.samples(crop)) {
            val panel = GlassContrast.over(warpedTone.fill, warpedTone.fillAlpha, range.brightest)
            assertTrue(GlassContrast.ratio(warpedTone.foreground, panel) >= GlassContrast.text)
            val face = GlassContrast.over(warpedTone.foreground, matrixButtonFaceAlpha.toDouble(), panel)
            val glyph = GlassContrast.over(warpedTone.foreground, HomeGlassPolicy.glyphAlpha.toDouble(), face)
            assertTrue(GlassContrast.ratio(glyph, face) >= GlassContrast.largeTextAndBoundary)
        }
        assertNull(warped.chromeTone(crop.copy(left = crop.left - 1f), white, white, black))
    }

    @Test fun rasterRestartsOnlyForAChangedRequestAndDoesNotPublishCancelledWork() = runBlocking {
        withTimeout(5_000) {
            val requested = mutableStateOf<ToolbarWarpRequest?>(request)
            val scrolling = mutableStateOf(false)
            val focused = mutableStateOf(false)
            val clock = mutableStateOf(0)
            val changedWallpaper = request.copy(publication = HomeFrostPublication(key.copy(generation = 2)))
            val changedPublication = changedWallpaper.copy(publication = HomeFrostPublication(changedWallpaper.source))
            val changedCrop = changedPublication.copy(crop = crop.copy(left = crop.left + 1f))
            val changedBackend = changedCrop.copy(backend = ToolbarWarpBackend.AGSL)
            val attempts = Channel<ToolbarWarpRequest>(Channel.UNLIMITED)
            val publications = Channel<ToolbarWarpRequest?>(Channel.UNLIMITED)
            val discarded = Channel<ToolbarWarpRequest>(Channel.UNLIMITED)
            val collector = launch {
                collectToolbarWarps(request = {
                    // Simulate recomputing the request across unrelated UI snapshots.
                    scrolling.value
                    focused.value
                    clock.value
                    requested.value?.copy()
                }, prepare = { next ->
                    attempts.send(next)
                    if (next == request) {
                        try {
                            awaitCancellation()
                        } catch (_: CancellationException) {
                            // Simulate a renderer that finishes after the request was cancelled.
                        }
                    }
                    next
                }, discard = { discarded.trySend(it).getOrThrow() }, publish = { publications.trySend(it).getOrThrow() })
            }
            assertNull(publications.receive())
            assertEquals(request, attempts.receive())
            Snapshot.withMutableSnapshot { requested.value = changedWallpaper }
            assertEquals(request, discarded.receive())
            assertNull(publications.receive())
            assertEquals(changedWallpaper, attempts.receive())
            assertEquals(changedWallpaper, publications.receive())

            Snapshot.withMutableSnapshot {
                scrolling.value = true
                focused.value = true
                clock.value++
            }
            yield()
            assertTrue(attempts.tryReceive().isFailure)
            for (next in listOf(changedPublication, changedCrop, changedBackend)) {
                Snapshot.withMutableSnapshot { requested.value = next }
                assertNull(publications.receive())
                assertEquals(next, attempts.receive())
                assertEquals(next, publications.receive())
            }
            Snapshot.withMutableSnapshot { requested.value = null }
            assertNull(publications.receive())
            assertTrue(attempts.tryReceive().isFailure)
            collector.cancelAndJoin()
            assertTrue(discarded.tryReceive().isFailure)
        }
    }

    @Test fun sameKeyRepublicationDiscardsCompletedWorkBeforeTheCollectorObservesTheChange() = runBlocking {
        withTimeout(5_000) {
            val replacement = request.copy(publication = HomeFrostPublication(key))
            val requested = mutableStateOf(request)
            val discarded = Channel<ToolbarWarpRequest>(Channel.UNLIMITED)
            val publications = Channel<ToolbarWarpRequest?>(Channel.UNLIMITED)
            val collector = launch {
                collectToolbarWarps({ requested.value }, prepare = { next ->
                    // Update synchronously so the old result reaches the stale-request check before cancellation.
                    if (next == request) Snapshot.withMutableSnapshot { requested.value = replacement }
                    next
                }, discard = { discarded.trySend(it).getOrThrow() }, publish = { publications.trySend(it).getOrThrow() })
            }
            assertEquals(request.source, replacement.source)
            assertNull(publications.receive())
            assertEquals(request, discarded.receive())
            assertNull(publications.receive())
            assertEquals(replacement, publications.receive())
            collector.cancelAndJoin()
            assertTrue(discarded.tryReceive().isFailure)
        }
    }

    @Test fun agslTimeoutAndCancellationFreeTheCallerButKeepTheNativeSlotOccupied() = runBlocking {
        withTimeout(5_000) {
            for (cancel in listOf(false, true)) {
                val started = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val discarded = Channel<Int>(Channel.UNLIMITED)
                val worker = ToolbarAgslWorker<Int>(waitMillis = 750) { discarded.trySend(it).getOrThrow() }
                val first = async {
                    worker.prepare {
                        withContext(NonCancellable) {
                            started.complete(Unit)
                            release.await()
                        }
                        1
                    }
                }
                try {
                    started.await()
                    if (cancel) first.cancelAndJoin() else assertNull(first.await())
                    repeat(3) { assertNull(worker.prepare { error("The stalled AGSL job still owns the slot") }) }
                } finally {
                    release.complete(Unit)
                }
                assertEquals(1, discarded.receive())
                assertEquals(2, worker.prepare { 2 })
                assertTrue(discarded.tryReceive().isFailure)
            }
        }
    }

    @Test fun lateAgslSuccessCannotReplaceAnAlreadyPublishedFrame() = runBlocking {
        withTimeout(5_000) {
            val agsl = request.copy(backend = ToolbarWarpBackend.AGSL)
            val requested = mutableStateOf(agsl)
            val active = mutableStateOf(false)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val discarded = Channel<ToolbarWarpRequest>(Channel.UNLIMITED)
            val publications = Channel<ToolbarWarpRequest?>(Channel.UNLIMITED)
            val worker = ToolbarAgslWorker<ToolbarWarpRequest>(waitMillis = 4_000) {
                discarded.trySend(it).getOrThrow()
            }
            val collector = launch {
                collectToolbarWarps({ requested.value }, prepare = { next ->
                    if (next == agsl) worker.prepare {
                        withContext(NonCancellable) {
                            started.complete(Unit)
                            release.await()
                        }
                        next
                    } else next
                }, discard = { discarded.trySend(it).getOrThrow() }, canPrepare = { active.value },
                    publish = { publications.trySend(it).getOrThrow() })
            }
            try {
                assertNull(publications.receive())
                assertFalse(started.isCompleted)
                Snapshot.withMutableSnapshot { active.value = true }
                assertNull(publications.receive())
                started.await()
                Snapshot.withMutableSnapshot { requested.value = request }
                assertNull(publications.receive())
                assertEquals(request, publications.receive())

                release.complete(Unit)
                assertEquals(agsl, discarded.receive())
                assertTrue(publications.tryReceive().isFailure)
            } finally {
                release.complete(Unit)
                collector.cancelAndJoin()
            }
        }
    }

    @Test fun transientWarpMissRetriesUntilTheCurrentRequestPublishes() = runBlocking {
        withTimeout(5_000) {
            val requested = mutableStateOf(request)
            val attempts = Channel<ToolbarWarpRequest>(Channel.UNLIMITED)
            val publications = Channel<ToolbarWarpRequest?>(Channel.UNLIMITED)
            var misses = 0
            val collector = launch {
                collectToolbarWarps({ requested.value }, prepare = { next ->
                    attempts.trySend(next)
                    if (misses < 2) {
                        misses++
                        null
                    } else next
                }, discard = {}, publish = { publications.trySend(it).getOrThrow() })
            }
            assertNull(publications.receive())
            assertEquals(request, attempts.receive())
            assertEquals(request, attempts.receive())
            assertEquals(request, attempts.receive())
            assertEquals(request, publications.receive())
            collector.cancelAndJoin()
        }
    }

    @Test fun balanceQuickActionsPreservesSkyChromaWhileCappingBrightLuma() {
        val skyBlue = HomeGlassPolicy.black or (130 shl 16) or (185 shl 8) or 240
        val white = HomeGlassPolicy.white
        val row = intArrayOf(skyBlue, white)
        balanceQuickActions(row)

        val r = row[0] ushr 16 and 255
        val g = row[0] ushr 8 and 255
        val b = row[0] and 255
        val spread = maxOf(r, g, b) - minOf(r, g, b)
        assertTrue("Expected sky blue chroma preserved (spread >= 70), got $spread ($r,$g,$b)", spread >= 70)
        assertTrue("Expected blue channel dominant", b > g && g > r)

        val skyLuma = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val whiteLuma = 0.2126 * (row[1] ushr 16 and 255) + 0.7152 * (row[1] ushr 8 and 255) + 0.0722 * (row[1] and 255)
        assertTrue("Expected sky luma rolled off below 140, got $skyLuma", skyLuma < 140.0)
        assertTrue("Expected white luma rolled off below 145, got $whiteLuma", whiteLuma < 145.0)
    }
}
