package com.matrix.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.DataSpace
import android.hardware.HardwareBuffer
import android.media.ImageReader
import androidx.annotation.RequiresApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Renders one AGSL lens pass per held crop. Only the panel-sized RGBA target and
 * readback are created. Driver, fence and layout failures return to shared frost.
 */
@RequiresApi(33)
internal suspend fun renderAgslToolbarWarp(frost: Bitmap, geometry: ToolbarWarpGeometry): Bitmap? {
    if (!HardwareRenderer.isDrawingEnabled()) return null
    var bitmap: Bitmap? = null
    try {
        readAgslToolbarWarp(frost, geometry) { bitmap = it }
        return bitmap
    } catch (failure: Throwable) {
        // Image, renderer or reader teardown may fail after the software raster was written.
        bitmap?.recycle()
        throw failure
    }
}

@RequiresApi(33)
private suspend inline fun readAgslToolbarWarp(
    frost: Bitmap, geometry: ToolbarWarpGeometry, keep: (Bitmap) -> Unit,
) {
    val (width, height) = geometry.width to geometry.height
    val reader = ImageReader.Builder(width, height)
        .setDefaultHardwareBufferFormat(HardwareBuffer.RGBA_8888)
        .setDefaultDataSpace(DataSpace.DATASPACE_SRGB)
        .setMaxImages(1)
        .setUsage(HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_CPU_READ_OFTEN)
        .build()
    reader.use {
        val node = RenderNode("Matrix toolbar lens")
        val renderer = HardwareRenderer()
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            node.setPosition(0, 0, width, height)
            val shader = RuntimeShader(toolbarLensShader).apply {
                val input = BitmapShader(frost, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                input.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
                setInputShader("frost", input)
                setFloatUniform("outputPixel", geometry.pixelWidth, geometry.pixelHeight)
                setFloatUniform("halfPanel", geometry.crop.width * .5f, geometry.crop.height * .5f)
                setFloatUniform("lens", geometry.radius, geometry.rim, geometry.strength)
            }
            val paint = Paint().apply { this.shader = shader }
            val canvas = node.beginRecording()
            try {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            } finally {
                node.endRecording()
            }
            val deadline = ReadbackDeadline(toolbarReadbackNanos)
            val status = renderer.createRenderRequest().setWaitForPresent(false).syncAndDraw()
            coroutineContext.ensureActive()
            if (status != HardwareRenderer.SYNC_OK || !deadline.hasTime()) return

            var image = reader.acquireNextImage()
            while (image == null && deadline.hasTime()) {
                delay(1)
                if (!deadline.hasTime()) return
                image = reader.acquireNextImage()
            }
            image?.use { output ->
                if (!deadline.hasTime() || output.width != width || output.height != height ||
                    output.format != PixelFormat.RGBA_8888 ||
                    (output.dataSpace != DataSpace.DATASPACE_SRGB && output.dataSpace != DataSpace.DATASPACE_UNKNOWN)) return
                if (!readbackFenceReady(deadline, { output.fence }, { it.isValid }) { fence, timeout ->
                        fence.await(timeout)
                    }) return
                coroutineContext.ensureActive()
                val bitmap = readbackRaster(deadline,
                    mapPlane = {
                        val plane = output.planes.singleOrNull() ?: return@readbackRaster null
                        val buffer = plane.buffer.order(ByteOrder.BIG_ENDIAN)
                        val stride = plane.rowStride
                        if (plane.pixelStride != 4 || stride < width * 4 ||
                            stride.toLong() * (height - 1) + width * 4 > buffer.limit()) return@readbackRaster null
                        buffer to stride
                    },
                    copyRaster = { (buffer, stride) ->
                        writeToolbarRaster(geometry) { y, row ->
                            for (x in row.indices) {
                                val rgba = buffer.getInt(y * stride + x * 4)
                                row[x] = HomeGlassPolicy.black or Integer.rotateRight(rgba, 8)
                            }
                        }
                    },
                    recycle = Bitmap::recycle,
                )
                if (bitmap != null) keep(bitmap)
            }
        } finally {
            try {
                renderer.destroy()
            } finally {
                node.discardDisplayList()
            }
        }
    }
}

internal const val toolbarReadbackNanos = 100_000_000L

// Pixel centers, rounded-box normal, hairline Fresnel rim and corner-weighted
// chromatic dispersion aligned with ToolbarWarpGeometry.
private const val toolbarLensShader = """
    uniform shader frost;
    uniform float2 outputPixel;
    uniform float2 halfPanel;
    uniform float3 lens;

    half4 main(float2 pixel) {
        float2 p = pixel * outputPixel;
        float2 local = p - halfPanel;
        float2 q = abs(local) - (halfPanel - lens.x);
        float2 arc = max(q, 0.0);
        float arcLength = length(arc);
        float distance = arcLength + min(max(q.x, q.y), 0.0) - lens.x;
        float weight = clamp(1.0 + distance / lens.y, 0.0, 1.0);
        if (weight <= 0.0) {
            return frost.eval(p / outputPixel);
        }
        float2 normal = q.x >= q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
        if (arcLength > 0.0) normal = arc / arcLength;
        float2 dir = normal * sign(local);
        float w2 = weight * weight;
        // Blended circular meniscus curve gives rounded optical edge curvature without folding.
        float meniscus = 1.0 - sqrt(max(1.0 - w2, 0.0));
        float curve = mix(w2, meniscus, 0.45);
        float2 refractOffset = -dir * (lens.z * curve);
        float2 baseCoord = p + refractOffset;

        // Subtle corner-weighted prismatic dispersion (flat sides stay clean).
        float cornerFactor = abs((local.x * local.y) / max(halfPanel.x * halfPanel.y, 1.0));
        float disp = min(lens.y * 0.055 * w2 * cornerFactor, 1.4 * outputPixel.x);
        half4 centerSample = frost.eval(baseCoord / outputPixel);
        half3 rgb = centerSample.rgb;
        if (disp > 0.08 * outputPixel.x) {
            float2 dispVec = dir * disp;
            rgb.r = frost.eval((baseCoord - dispVec) / outputPixel).r;
            rgb.b = frost.eval((baseCoord + dispVec) / outputPixel).b;
        }

        // Crisp hairline Fresnel highlight (weight^8) + delicate inner bevel shadow.
        float fresnel = w2 * w2;
        float sharpRim = fresnel * fresnel;
        float topLeft = max(dot(dir, float2(-0.5145, -0.8575)), 0.0);
        float bottomRight = max(dot(dir, float2(0.5145, 0.8575)), 0.0);
        float sheen = sharpRim * (0.22 * topLeft * topLeft + 0.11 * bottomRight * bottomRight);
        float innerShade = smoothstep(0.55, 0.98, weight) * bottomRight * 0.06;
        return half4(clamp(rgb + half3(sheen - innerShade), 0.0, 1.0), centerSample.a);
    }
"""
