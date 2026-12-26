package com.matrix.launcher

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** No trial blur in a visible window. Collect normal frames, then probe off-main when Home is stopped or idle.
 * Evidence is deliberately not persisted: process, display, power and thermal changes close the gate.
 */
internal class MatrixGpuQualification(
    private val activity: Activity,
    private val owner: LifecycleOwner,
    private val eligible: Boolean,
    private val homeVisible: () -> Boolean,
    private val onResult: (Boolean) -> Unit,
) : LifecycleEventObserver {
    private companion object {
        val probePermit = kotlinx.coroutines.sync.Mutex()
    }
    private val evidence = MatrixGpuEvidence()
    private val foreground = AtomicBoolean(true)
    private var screenOff = false
    private var consecutiveBadFrames = 0
    private var probeJob: Job? = null
    private var attempted = false
    private var listener: Window.OnFrameMetricsAvailableListener? = null
    private val started = SystemClock.uptimeMillis()
    private val metrics = activity.resources.displayMetrics
    private val width = metrics.widthPixels
    private val height = metrics.heightPixels
    private val probeWidth = width.coerceAtMost(512)
    private val probeHeight = height.coerceAtMost(288)
    private val density = metrics.density
    private val power = activity.getSystemService(PowerManager::class.java)
    private var powerSafe = !power.isPowerSaveMode
    private var thermalSafe = false
    private var powerReceiver: BroadcastReceiver? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    init {
        // No public fence API before API 33, so on 31/32 the probe waits for GPU
        // completion by touching the image planes instead: the native lock behind
        // Image.getPlanes() consumes the buffer's acquire fence (ImageReader JNI
        // passes the fence fd to lockImageFromBuffer), so the elapsed time below
        // still includes GPU completion.
        if (eligible && Build.VERSION.SDK_INT >= 31 && width > 0 && height > 0 &&
            activity.getSystemService(ActivityManager::class.java).memoryClass >= 256) {
            thermalSafe = isThermalSafe(power.currentThermalStatus)
            owner.lifecycle.addObserver(this)
            val callback = Window.OnFrameMetricsAvailableListener { _, frame, dropped ->
                if (foreground.get() && SystemClock.uptimeMillis() - started >= 5_000) {
                    if (!safeEnvironment()) {
                        revoke(); return@OnFrameMetricsAvailableListener
                    }
                    if (!homeVisible()) {
                        tryProbe()
                        return@OnFrameMetricsAvailableListener
                    }
                    val total = frame.getMetric(FrameMetrics.TOTAL_DURATION)
                    val gpu = frame.getMetric(FrameMetrics.GPU_DURATION)
                    if (evidence.qualified) {
                        if (MatrixGpuEvidence.isBadFrame(total, gpu, dropped)) {
                            if (++consecutiveBadFrames >= 4) revoke()
                        } else {
                            consecutiveBadFrames = 0
                        }
                    } else if (!attempted) evidence.frame(total, gpu, dropped)
                }
            }
            try {
                activity.window.addOnFrameMetricsAvailableListener(callback, Handler(Looper.getMainLooper()))
                listener = callback
                val thermal = PowerManager.OnThermalStatusChangedListener { status ->
                    thermalSafe = isThermalSafe(status)
                    if (!thermalSafe) revoke()
                }
                power.addThermalStatusListener(activity.mainExecutor, thermal)
                thermalListener = thermal
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        powerSafe = !power.isPowerSaveMode
                        if (!powerSafe) revoke()
                        if (intent.action == Intent.ACTION_SCREEN_OFF) {
                            screenOff = true
                            tryProbe()
                        }
                        if (intent.action == Intent.ACTION_SCREEN_ON) {
                            screenOff = false
                            cancelPendingProbe()
                        }
                    }
                }
                val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                }
                // NOT_EXPORTED is API 33+ (the flags overload itself is API 26).
                // On 31/32 fall back to the 2-arg registration: these
                // are system broadcasts (power-save, screen off/on) that no other
                // app can send, so the missing flag changes nothing in practice.
                if (Build.VERSION.SDK_INT >= 33) {
                    activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    activity.registerReceiver(receiver, filter)
                }
                powerReceiver = receiver
            } catch (_: RuntimeException) { revoke() }
        }
    }

    @RequiresApi(31)
    private fun isThermalSafe(status: Int) = status <= PowerManager.THERMAL_STATUS_LIGHT

    private fun safeEnvironment() = powerSafe && thermalSafe &&
        activity.resources.displayMetrics.let { it.widthPixels == width && it.heightPixels == height && it.density == density }

    private fun cancelPendingProbe() {
        if (probeJob?.isActive == true) {
            probeJob?.cancel()
            probeJob = null
            if (!evidence.qualified) attempted = false
        }
    }

    private fun revoke() { evidence.fail(); attempted = true; probeJob?.cancel(); onResult(false) }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (Build.VERSION.SDK_INT < 31) return
        when (event) {
            Lifecycle.Event.ON_START -> {
                foreground.set(true)
                screenOff = false
                powerSafe = !power.isPowerSaveMode
                thermalSafe = isThermalSafe(power.currentThermalStatus)
                if (!safeEnvironment()) revoke() else cancelPendingProbe()
            }
            Lifecycle.Event.ON_STOP -> {
                foreground.set(false)
                tryProbe()
            }
            Lifecycle.Event.ON_DESTROY -> {
                foreground.set(true)
                probeJob?.cancel()
                probeJob = null
                listener?.let { runCatching { activity.window.removeOnFrameMetricsAvailableListener(it) } }
                listener = null
                thermalListener?.let { runCatching { power.removeThermalStatusListener(it) } }
                thermalListener = null
                powerReceiver?.let { runCatching { activity.unregisterReceiver(it) } }
                powerReceiver = null
                owner.lifecycle.removeObserver(this)
            }
            else -> Unit
        }
    }

    @RequiresApi(31)
    private fun tryProbe() {
        if ((!foreground.get() || screenOff || !homeVisible()) && !attempted && evidence.baselineReady && safeEnvironment()) {
            attempted = true
            probeJob = owner.lifecycleScope.launch {
                if (!probePermit.tryLock()) {
                    attempted = false
                    return@launch
                }
                // On API 31/32 the probe waits on the planes lock, which has no
                // timeout: run it on a dedicated daemon thread so a wedged GPU
                // cannot pin a shared pool thread. API 33+ keeps Dispatchers.Default.
                // Cancellation is cooperative: withTimeout and the finally below
                // cannot finish until a blocked native lock returns. A permanently
                // wedged driver retains this thread and its resources until exit.
                var dedicatedDispatcher: ExecutorCoroutineDispatcher? = null
                try {
                    if (Build.VERSION.SDK_INT < 33) {
                        dedicatedDispatcher = Executors.newSingleThreadExecutor { runnable ->
                            Thread(runnable, "MatrixGpuProbe31").apply { isDaemon = true }
                        }.asCoroutineDispatcher()
                    }
                    val probeDispatcher = dedicatedDispatcher ?: Dispatchers.Default
                    delay(250)
                    if (foreground.get() && !screenOff && homeVisible()) {
                        attempted = false
                        return@launch
                    }
                    val samples = withTimeout(8_000) { withContext(probeDispatcher) { measureBlur() } }
                    if (!safeEnvironment()) { revoke(); return@launch }
                    if (foreground.get() && !screenOff && homeVisible()) {
                        attempted = false
                        return@launch
                    }
                    samples.forEach { evidence.probe(it) }
                    onResult(evidence.qualified)
                } catch (_: TimeoutCancellationException) { revoke() }
                catch (cancelled: CancellationException) {
                    if (!safeEnvironment()) revoke() else if (!evidence.qualified) attempted = false
                    throw cancelled
                }
                catch (_: Exception) { revoke() }
                catch (_: OutOfMemoryError) { revoke() }
                finally {
                    try { dedicatedDispatcher?.close() }
                    finally { probePermit.unlock() }
                }
            }
        }
    }

    @RequiresApi(31)
    private suspend fun measureBlur(): List<Long> {
        // Two bounded chrome-scale buffers, no Bitmap, pixel copy, decode, or source capture.
        // getPlanes() locks with SW_READ_OFTEN. GPU-only allocations need not be
        // CPU-mappable, so request matching CPU access for the 31/32 completion probe.
        // Mapping/cache-maintenance cost is deliberately included in its time bound.
        val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
            (if (Build.VERSION.SDK_INT < 33) HardwareBuffer.USAGE_CPU_READ_OFTEN else 0L)
        val reader = ImageReader.newInstance(probeWidth, probeHeight, PixelFormat.RGBA_8888, 2,
            usage)
        val renderer = HardwareRenderer()
        val node = RenderNode("Matrix offscreen qualification")
        val probeRadius = (18f * density * probeWidth / width.coerceAtLeast(1)).coerceIn(1f, 24f)
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            node.setPosition(0, 0, probeWidth, probeHeight)
            node.setRenderEffect(RenderEffect.createBlurEffect(probeRadius, probeRadius, Shader.TileMode.CLAMP))
            val paint = Paint()
            val samples = ArrayList<Long>(MatrixGpuEvidence.probeCount)
            repeat(MatrixGpuEvidence.probeCount) { index ->
                currentCoroutineContext().ensureActive()
                if (foreground.get() && !screenOff && homeVisible()) throw CancellationException("Home became visible")
                val canvas = node.beginRecording()
                try {
                    canvas.drawColor(Color.BLACK)
                    // Change source content so cached effect output cannot pass the test.
                    repeat(256) { tile ->
                        paint.color = Color.rgb((tile * 73 + index * 17) and 255, (tile * 31) and 255, (index * 53) and 255)
                        val x = tile % 16 * probeWidth / 16f
                        val y = tile / 16 * probeHeight / 16f
                        canvas.drawRect(x, y, x + probeWidth / 16f, y + probeHeight / 16f, paint)
                    }
                } finally { node.endRecording() }
                val begin = System.nanoTime()
                val deadline = ReadbackDeadline(MatrixGpuEvidence.probeLimit) { System.nanoTime() - begin }
                check(renderer.createRenderRequest().setWaitForPresent(false).syncAndDraw() == HardwareRenderer.SYNC_OK)
                var image = reader.acquireLatestImage()
                while (image == null && deadline.hasTime()) {
                    delay(1)
                    if (deadline.hasTime()) image = reader.acquireLatestImage()
                }
                checkNotNull(image).use { output ->
                    if (Build.VERSION.SDK_INT >= 33) {
                        check(readbackFenceReady(deadline, { output.fence }, { it.isValid }, acceptEmpty = false) { fence, timeout ->
                            fence.await(timeout)
                        })
                    } else {
                        // No public fence API before API 33. Touching the planes
                        // waits on the buffer's acquire fence inside the native
                        // lock, so the elapsed time below still includes GPU
                        // completion. The lock has no timeout; tryProbe runs this
                        // on a dedicated thread for API 31/32.
                        val planeBuffer = output.planes[0].buffer
                        check(planeBuffer.capacity() > 0)
                    }
                }
                val elapsed = System.nanoTime() - begin
                check(elapsed in 1..MatrixGpuEvidence.probeLimit)
                samples.add(elapsed)
                delay(40) // One outstanding submission; bounded count, never an unbounded benchmark.
            }
            return samples
        } finally {
            renderer.destroy()
            node.discardDisplayList()
            reader.close()
        }
    }
}
