package com.matrix.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** Last Home wallpaper frame and prepared frost/bounds, restored on cold start so frame 0 is seamless. */
internal object WallpaperHoldCache {
    private const val imageName = "home-wallpaper-hold.jpg"
    private const val metaName = "home-wallpaper-hold.txt"
    private const val frostImageName = "home-wallpaper-frost.jpg"
    private const val frostBoundsName = "home-wallpaper-bounds.bin"
    private const val frostMetaName = "home-wallpaper-frost.txt"
    private const val boundsMagic = 0x4D574231 // "MWB1"

    internal data class HeldFrost(
        val blur: Bitmap,
        val analysis: WallpaperAnalysis,
        val bounds: HomeWallpaperBounds,
    )

    /** Fast local file stamp so same-path rewrites never reuse a stale cached frame. */
    fun stamp(identity: String): String? {
        if (identity.isBlank() || identity.startsWith("cinema:")) return null
        val file = File(identity)
        return if (file.isFile) "${file.length()}:${file.lastModified()}" else null
    }

    fun frostMetaKey(key: GlassSourceKey): String =
        "${key.displayWidth}x${key.displayHeight}|${key.width}x${key.height}|${key.radiusDp}|${key.theme}|${key.dim.stops.joinToString(",")}"

    fun hasMatchingSharp(context: Context, identity: String, fileStamp: String? = stamp(identity)): Boolean {
        if (identity.isBlank() || fileStamp.isNullOrBlank()) return false
        val directory = context.cacheDir ?: return false
        val image = File(directory, imageName)
        val meta = File(directory, metaName)
        if (!image.isFile || !meta.isFile) return false
        val lines = runCatching { meta.readLines() }.getOrNull() ?: return false
        return lines.size >= 4 && lines[0] == identity && lines[1] == fileStamp
    }

    private fun writeAtomically(target: File, write: (File) -> Unit) {
        val temporary = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            write(temporary)
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
        }.onFailure {
            temporary.delete()
        }
    }

    fun save(context: Context, identity: String, bitmap: Bitmap, fileStamp: String? = stamp(identity)) {
        if (identity.isBlank() || fileStamp.isNullOrBlank() || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        val directory = context.cacheDir ?: return
        val image = File(directory, imageName)
        val meta = File(directory, metaName)
        writeAtomically(image) { temporary ->
            temporary.outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output))
            }
        }
        if (image.isFile) {
            runCatching { meta.writeText("$identity\n$fileStamp\n${bitmap.width}\n${bitmap.height}\n") }
        }
    }

    fun load(context: Context, identity: String, fileStamp: String? = stamp(identity)): Bitmap? {
        if (identity.isBlank() || fileStamp.isNullOrBlank()) return null
        val directory = context.cacheDir ?: return null
        val image = File(directory, imageName)
        val meta = File(directory, metaName)
        if (!image.isFile || !meta.isFile) return null
        val lines = runCatching { meta.readLines() }.getOrNull() ?: return null
        if (lines.size < 4 || lines[0] != identity || lines[1] != fileStamp) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > 1920 || bounds.outHeight / sample > 1080) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(image.absolutePath, options) ?: return null
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            bitmap.recycle()
            return null
        }
        bitmap.setHasAlpha(false)
        return bitmap
    }

    fun saveFrost(
        context: Context,
        key: GlassSourceKey,
        fileStamp: String?,
        blur: Bitmap,
        analysis: WallpaperAnalysis,
        bounds: HomeWallpaperBounds,
    ) {
        if (key.identity.isBlank() || fileStamp.isNullOrBlank() || blur.isRecycled || blur.width <= 0 || blur.height <= 0) return
        val directory = context.cacheDir ?: return
        val frostImage = File(directory, frostImageName)
        val frostBounds = File(directory, frostBoundsName)
        val frostMeta = File(directory, frostMetaName)
        writeAtomically(frostImage) { temporary ->
            temporary.outputStream().use { output ->
                check(blur.compress(Bitmap.CompressFormat.JPEG, 90, output))
            }
        }
        writeAtomically(frostBounds) { temporary ->
            DataOutputStream(BufferedOutputStream(temporary.outputStream())).use { out ->
                out.writeInt(boundsMagic)
                out.writeInt(bounds.columns)
                out.writeInt(bounds.rows)
                for (value in bounds.darkest) out.writeInt(value)
                for (value in bounds.brightest) out.writeInt(value)
            }
        }
        if (frostImage.isFile && frostBounds.isFile) {
            runCatching {
                frostMeta.writeText(
                    "${key.identity}\n$fileStamp\n${frostMetaKey(key)}\n${analysis.tint}\n${analysis.luminance}\n"
                )
            }
        }
    }

    fun loadFrost(context: Context, key: GlassSourceKey, fileStamp: String?): HeldFrost? {
        if (key.identity.isBlank() || fileStamp.isNullOrBlank()) return null
        val directory = context.cacheDir ?: return null
        val frostImage = File(directory, frostImageName)
        val frostBounds = File(directory, frostBoundsName)
        val frostMeta = File(directory, frostMetaName)
        if (!frostImage.isFile || !frostBounds.isFile || !frostMeta.isFile) return null
        val lines = runCatching { frostMeta.readLines() }.getOrNull() ?: return null
        if (lines.size < 5 || lines[0] != key.identity || lines[1] != fileStamp || lines[2] != frostMetaKey(key)) return null
        val tint = lines[3].toIntOrNull() ?: return null
        val luminance = lines[4].toDoubleOrNull() ?: return null
        val bounds = runCatching {
            DataInputStream(BufferedInputStream(frostBounds.inputStream())).use { input ->
                if (input.readInt() != boundsMagic) return@use null
                val columns = input.readInt()
                val rows = input.readInt()
                if (columns <= 0 || rows <= 0 || columns > 512 || rows > 512) return@use null
                val count = columns * rows
                val darkest = IntArray(count) { input.readInt() }
                val brightest = IntArray(count) { input.readInt() }
                HomeWallpaperBounds.fromRaw(columns, rows, darkest, brightest)
            }
        }.getOrNull() ?: return null
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = false
        }
        val blur = BitmapFactory.decodeFile(frostImage.absolutePath, options) ?: return null
        if (blur.width != key.width || blur.height != key.height || blur.allocationByteCount > GlassBudget.outputBytes) {
            blur.recycle()
            return null
        }
        blur.setHasAlpha(false)
        return HeldFrost(blur, WallpaperAnalysis(tint, luminance), bounds)
    }
}
