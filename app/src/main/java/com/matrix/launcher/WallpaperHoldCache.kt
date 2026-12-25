package com.matrix.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Last Home wallpaper frame, restored on cold start so the first paint is not black. */
internal object WallpaperHoldCache {
    private const val imageName = "home-wallpaper-hold.jpg"
    private const val metaName = "home-wallpaper-hold.txt"

    fun save(context: Context, identity: String, bitmap: Bitmap) {
        if (identity.isBlank() || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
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
            meta.writeText("$identity\n${bitmap.width}\n${bitmap.height}\n")
        }.onFailure {
            temporary.delete()
        }
    }

    fun load(context: Context, identity: String): Bitmap? {
        if (identity.isBlank()) return null
        val directory = context.cacheDir ?: return null
        val image = File(directory, imageName)
        val meta = File(directory, metaName)
        if (!image.isFile || !meta.isFile) return null
        val lines = runCatching { meta.readLines() }.getOrNull() ?: return null
        if (lines.firstOrNull() != identity) return null
        val bitmap = BitmapFactory.decodeFile(image.absolutePath) ?: return null
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            bitmap.recycle()
            return null
        }
        bitmap.setHasAlpha(false)
        return bitmap
    }
}
