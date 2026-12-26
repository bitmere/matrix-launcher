package com.matrix.launcher

import android.content.ContentResolver
import android.content.ContentValues
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.IOException

/** User-requested copy outside Matrix's uninstall lifetime. Call on IO. */
@RequiresApi(29)
internal fun copyBackupToDownloads(resolver: ContentResolver, name: String, bytes: ByteArray): String {
    val directory = "${Environment.DIRECTORY_DOWNLOADS}/Matrix/"
    val columns = MediaStore.MediaColumns.DISPLAY_NAME
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(columns, name)
        put(MediaStore.MediaColumns.RELATIVE_PATH, directory)
        put(MediaStore.MediaColumns.MIME_TYPE, MatrixBackup.MIME_TYPE)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }) ?: throw IOException("Cannot create the Downloads copy")
    var displayName = name
    publishPendingBackup(uri, write = {
        val descriptor = resolver.openFileDescriptor(it, "w") ?: throw IOException("Cannot write the Downloads copy")
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        displayName = resolver.query(it, arrayOf(columns), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: throw IOException("Cannot find the Downloads copy")
    }, publish = {
        val updated = resolver.update(it, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        if (updated != 1) throw IOException("Cannot finish the Downloads copy")
    }, remove = { resolver.delete(it, null, null) })
    return directory + displayName
}
