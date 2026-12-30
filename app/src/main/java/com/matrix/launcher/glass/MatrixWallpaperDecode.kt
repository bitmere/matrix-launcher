package com.matrix.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.ensureActive
import java.io.FileInputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** Decode a local wallpaper once, then draw its oriented crop onto the opaque Home base. */
internal suspend fun decodeMatrixWallpaper(key: GlassSourceKey): Bitmap = FileInputStream(key.identity).use { file ->
    val descriptor = file.fd
    val options = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        inScaled = false
    }
    BitmapFactory.decodeFileDescriptor(descriptor, null, options)
    check(options.outWidth > 0 && options.outHeight > 0) { "Invalid wallpaper dimensions" }
    val (width, height) = GlassBudget.decodeSize(key.displayWidth, key.displayHeight, 4)
    val (config, bytesPerPixel) = when {
        options.outConfig == Bitmap.Config.RGBA_F16 -> Bitmap.Config.RGBA_F16 to 8
        options.outMimeType == "image/jpeg" -> Bitmap.Config.RGB_565 to 2
        else -> Bitmap.Config.ARGB_8888 to 4
    }
    val orientation = try {
        ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val rotation = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }
    val swapped = rotation == 90 || rotation == 270
    val flipped = orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL ||
        orientation == ExifInterface.ORIENTATION_TRANSPOSE || orientation == ExifInterface.ORIENTATION_TRANSVERSE
    val sourceWidth = if (swapped) options.outHeight else options.outWidth
    val sourceHeight = if (swapped) options.outWidth else options.outHeight
    options.inSampleSize = GlassBudget.sampleSize(sourceWidth, sourceHeight, bytesPerPixel, width, height)
    options.inPreferredConfig = config
    options.inJustDecodeBounds = false
    coroutineContext.ensureActive()
    file.channel.position(0)
    val decoded = checkNotNull(BitmapFactory.decodeFileDescriptor(descriptor, null, options)) { "Invalid wallpaper image" }
    try {
        if (decoded.allocationByteCount > GlassBudget.decodedBytes)
            throw OutOfMemoryError("Wallpaper decode exceeded the bounded source budget")
        coroutineContext.ensureActive()
        val targetConfig = if (android.graphics.Color.alpha(key.theme) == 255) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val bitmap = createBitmap(width, height, targetConfig)
        check(bitmap.allocationByteCount <= GlassBudget.decodedBytes)
        val orientedWidth = if (swapped) decoded.height else decoded.width
        val orientedHeight = if (swapped) decoded.width else decoded.height
        val scale = maxOf(width.toFloat() / orientedWidth, height.toFloat() / orientedHeight)
        val scaledWidth = orientedWidth * scale
        val scaledHeight = orientedHeight * scale
        val halfWidth = decoded.width * scale / 2f
        val halfHeight = decoded.height * scale / 2f
        Canvas(bitmap).apply {
            drawColor(key.theme)
            translate((width - scaledWidth) * key.crop.x + scaledWidth / 2f,
                (height - scaledHeight) * key.crop.y + scaledHeight / 2f)
            if (flipped) scale(-1f, 1f)
            rotate(rotation.toFloat())
            drawBitmap(decoded, null, RectF(-halfWidth, -halfHeight, halfWidth, halfHeight), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
        }
        if (android.graphics.Color.alpha(key.theme) == 255) bitmap.setHasAlpha(false)
        bitmap
    } finally {
        decoded.recycle()
    }
}
