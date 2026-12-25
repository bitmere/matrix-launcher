package com.matrix.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.matrix.launcher.core.IptvPlaylist

/** Opens a channel in an installed player. Matrix does not decode the stream. */
internal object IptvPlayer {
    fun intent(context: Context, streamUrl: String): Intent? {
        if (!IptvPlaylist.streamAddress(streamUrl)) return null
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(streamUrl.trim()))
            .addCategory(Intent.CATEGORY_DEFAULT)
        return if (intent.resolveActivity(context.packageManager) != null) intent else null
    }
}
