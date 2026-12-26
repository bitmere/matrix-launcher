package com.matrix.launcher

import java.io.IOException
import java.time.Duration
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

internal class ReadbackDeadline(budgetNanos: Long, private val nanoTime: () -> Long = System::nanoTime) {
    private val deadline = nanoTime() + budgetNanos

    fun hasTime(): Boolean = deadline - nanoTime() > 0L
}

internal suspend fun <F : AutoCloseable> readbackFenceReady(
    deadline: ReadbackDeadline,
    acquire: () -> F,
    isValid: (F) -> Boolean,
    acceptEmpty: Boolean = true,
    pause: suspend () -> Unit = { delay(1) },
    await: (F, Duration) -> Boolean,
): Boolean = try {
    val ready = deadline.hasTime() && acquire().use { fence ->
        // AOSP API 33 and 34 return false from await on an empty fence.
        if (!isValid(fence)) return@use acceptEmpty
        while (deadline.hasTime()) {
            coroutineContext.ensureActive()
            // The native wait can interpret a nonzero nanosecond timeout as milliseconds.
            if (await(fence, Duration.ZERO)) return@use true
            if (deadline.hasTime()) pause()
        }
        false
    }
    ready && deadline.hasTime()
} catch (_: IOException) {
    false
}

internal inline fun <P : Any, R : Any> readbackRaster(
    deadline: ReadbackDeadline,
    mapPlane: () -> P?,
    copyRaster: (P) -> R,
    recycle: (R) -> Unit,
): R? {
    val plane = mapPlane() ?: return null
    if (!deadline.hasTime()) return null
    val raster = copyRaster(plane)
    if (deadline.hasTime()) return raster
    recycle(raster)
    return null
}
