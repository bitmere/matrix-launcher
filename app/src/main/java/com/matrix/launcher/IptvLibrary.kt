package com.matrix.launcher

import android.content.Context
import android.net.Uri
import com.matrix.launcher.core.IptvPlaylist
import com.matrix.launcher.core.IptvSources
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** Loads a user playlist off the main thread and keeps the last parse in memory. */
internal object IptvLibrary {
    private const val FILE_NAME = "iptv-playlist.m3u"
    private const val MAX_REDIRECTS = 4

    @Volatile private var cachedKey = ""
    @Volatile private var cached: IptvPlaylist? = null

    fun savedUrl(context: Context): String =
        context.getSharedPreferences(MatrixPrefs.FILE, Context.MODE_PRIVATE).getString(MatrixPrefs.IPTV_PLAYLIST_URL, "").orEmpty()

    fun hasFile(context: Context): Boolean = playlistFile(context).isFile

    fun sourceLabel(context: Context): String {
        val url = savedUrl(context)
        IptvSources.match(url)?.let { return it.title }
        if (IptvPlaylist.playlistAddress(url)) return IptvPlaylist.playlistLabel(url)
        if (hasFile(context)) return "Playlist file"
        return ""
    }

    fun saveUrl(context: Context, url: String) {
        val trimmed = url.trim()
        require(IptvPlaylist.playlistAddress(trimmed)) { "Enter an http or https playlist address." }
        context.getSharedPreferences(MatrixPrefs.FILE, Context.MODE_PRIVATE).edit()
            .putString(MatrixPrefs.IPTV_PLAYLIST_URL, trimmed)
            .apply()
        playlistFile(context).delete()
        clearCache()
    }

    fun saveFile(context: Context, uri: Uri) {
        val text = context.contentResolver.openInputStream(uri)?.use { BoundedInput.readText(it, IptvPlaylist.MAX_TEXT_CHARS) }
            ?: throw IOException("Cannot open that playlist file.")
        val playlist = IptvPlaylist.parse(text)
        if (playlist.channels.isEmpty()) throw IOException("That file has no playable channels.")
        BoundedInput.replace(playlistFile(context), text)
        context.getSharedPreferences(MatrixPrefs.FILE, Context.MODE_PRIVATE).edit()
            .remove(MatrixPrefs.IPTV_PLAYLIST_URL)
            .apply()
        cachedKey = "file"
        cached = playlist
    }

    fun clear(context: Context) {
        context.getSharedPreferences(MatrixPrefs.FILE, Context.MODE_PRIVATE).edit()
            .remove(MatrixPrefs.IPTV_PLAYLIST_URL)
            .apply()
        playlistFile(context).delete()
        clearCache()
    }

    fun load(context: Context, reload: Boolean = false): IptvPlaylist {
        val url = savedUrl(context)
        val key = when {
            IptvPlaylist.playlistAddress(url) -> "url:$url"
            hasFile(context) -> "file"
            else -> ""
        }
        if (key.isEmpty()) return IptvPlaylist.parse("")
        if (!reload && key == cachedKey) cached?.let { return it }
        val text = if (key.startsWith("url:")) download(url) else playlistFile(context).readText()
        val playlist = IptvPlaylist.parse(text)
        if (playlist.channels.isEmpty()) throw IOException("That playlist has no playable channels.")
        cachedKey = key
        cached = playlist
        return playlist
    }

    private fun download(start: String): String {
        var current = start.trim()
        repeat(MAX_REDIRECTS + 1) { hop ->
            if (!IptvPlaylist.playlistAddress(current)) throw IOException("Playlist address must be http or https.")
            val connection = PersonalImages.connect(current, null, false, 12000, 20000)
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: throw IOException("Playlist redirect is missing.")
                    current = URI(current).resolve(location).toString()
                    if (hop == MAX_REDIRECTS) throw IOException("Playlist redirected too many times.")
                } else {
                    if (code != HttpURLConnection.HTTP_OK) throw IOException("Playlist download failed ($code).")
                    val length = connection.contentLengthLong
                    if (length > IptvPlaylist.MAX_TEXT_CHARS) throw IOException("Playlist is too large.")
                    return connection.inputStream.use { BoundedInput.readText(it, IptvPlaylist.MAX_TEXT_CHARS) }
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Playlist redirected too many times.")
    }

    private fun playlistFile(context: Context) = File(context.filesDir, FILE_NAME)

    private fun clearCache() {
        cachedKey = ""
        cached = null
    }
}
