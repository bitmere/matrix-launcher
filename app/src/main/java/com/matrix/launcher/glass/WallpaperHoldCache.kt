package com.matrix.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Last Home wallpaper frame, restored on cold start so the first paint is not black. */
internal object WallpaperHoldCache {
    private const val imageName = "home-wallpaper-hold.jpg"
    private const val metaName = "home-wallpaper-hold.txt"

    /** Fast local file stamp so same-path rewrites never reuse a stale cached frame. */
    fun stamp(identity: String): String? {
        if (identity.isBlank() || identity.startsWith("cinema:")) return null
        val file = File(identity)
        return if (file.isFile) "${file.length()}:${file.lastModified()}" else null
    }

    fun save(context: Context, identity: String, bitmap: Bitmap, fileStamp: String? = stamp(identity)) {
        if (identity.isBlank() || fileStamp.isNullOrBlank() || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        val directory = context.cacheDir ?: return
        val image = File(directory, imageName)
        val meta = File(directory, metaName)
        val temporary = File(directory, "$imageName.tmp")
        runCatching {
            temporary.outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output))
            }
            if (!temporary.renameTo(image)) {
                temporary.copyTo(image, overwrite = true)
                temporary.delete()
            }
            meta.writeText("$identity\n$fileStamp\n${bitmap.width}\n${bitmap.height}\n")
        }.onFailure {
            temporary.delete()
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
        val bitmap = BitmapFactory.decodeFile(image.absolutePath) ?: return null
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            bitmap.recycle()
            return null
        }
        bitmap.setHasAlpha(false)
        return bitmap
    }
}
