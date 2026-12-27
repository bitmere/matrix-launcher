package com.matrix.launcher

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.core.net.toUri
import com.matrix.launcher.core.IptvEpg
import com.matrix.launcher.core.IptvPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal data class IptvLoadResult(
    val source: IptvPlaylist.Source?,
    val channels: List<IptvPlaylist.Channel>,
    val fromCache: Boolean,
    val status: String,
)

/** Fetches, caches, and persists legal free-to-air and custom M3U playlists off the main thread. */
internal class IptvRepository(
    context: Context,
    private val prefs: SharedPreferences,
) {
    private val cacheDir = File(context.applicationContext.cacheDir, "iptv")
    private val epgRepository = IptvEpgRepository(File(cacheDir, "epg"))
    private val parsedMemoryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<IptvPlaylist.Channel>>>()

    companion object {
        private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
    }

    var activeSourceId: String
        get() {
            val saved = prefs.getString(MatrixPrefs.IPTV_ACTIVE_SOURCE, null)
            val enabled = enabledSourceIds()
            return when {
                saved == IptvPlaylist.ALL_ENABLED_SOURCE_ID && enabled.size > 1 -> IptvPlaylist.ALL_ENABLED_SOURCE_ID
                !saved.isNullOrBlank() && saved in enabled && allSources().any { it.id == saved } -> saved
                IptvPlaylist.DEFAULT_SOURCE_ID in enabled -> IptvPlaylist.DEFAULT_SOURCE_ID
                else -> enabledSources().firstOrNull()?.id ?: IptvPlaylist.DEFAULT_SOURCE_ID
            }
        }
        set(value) { prefs.edit { putString(MatrixPrefs.IPTV_ACTIVE_SOURCE, value) } }

    fun enabledSourceIds(): Set<String> {
        val valid = allSources().mapTo(HashSet()) { it.id }
        val saved = if (prefs.contains(MatrixPrefs.IPTV_ENABLED_SOURCES)) {
            prefs.getStringSet(MatrixPrefs.IPTV_ENABLED_SOURCES, emptySet()).orEmpty()
        } else {
            IptvPlaylist.DEFAULT_ENABLED_SOURCE_IDS
        }
        return saved.filterTo(LinkedHashSet()) { it in valid }
    }

    fun isSourceEnabled(id: String): Boolean = id in enabledSourceIds()

    fun setSourceEnabled(id: String, enabled: Boolean) {
        val next = enabledSourceIds().toMutableSet()
        if (enabled) next.add(id) else next.remove(id)
        prefs.edit { putStringSet(MatrixPrefs.IPTV_ENABLED_SOURCES, next) }
        if (!enabled && prefs.getString(MatrixPrefs.IPTV_ACTIVE_SOURCE, null) == id) {
            val fallback = allSources().firstOrNull { it.id in next }?.id ?: IptvPlaylist.DEFAULT_SOURCE_ID
            prefs.edit { putString(MatrixPrefs.IPTV_ACTIVE_SOURCE, fallback) }
        }
    }

    fun toggleSourceEnabled(id: String): Boolean {
        val next = !isSourceEnabled(id)
        setSourceEnabled(id, next)
        return next
    }

    fun enabledSources(): List<IptvPlaylist.Source> {
        val enabled = enabledSourceIds()
        return allSources().filter { it.id in enabled }
    }

    var lastChannelUrl: String
        get() = prefs.getString(MatrixPrefs.IPTV_LAST_CHANNEL, "").orEmpty()
        set(value) { prefs.edit { putString(MatrixPrefs.IPTV_LAST_CHANNEL, value) } }

    /** Preferred subtitle language tag (e.g. "en", "te", "hi"); empty string means Off. */
    var preferredSubtitleLang: String
        get() = prefs.getString(MatrixPrefs.IPTV_SUBTITLE_LANG, "").orEmpty()
        set(value) { prefs.edit { putString(MatrixPrefs.IPTV_SUBTITLE_LANG, value) } }

    /** Preferred audio language tag (e.g. "te", "hi", "en"); empty string means Auto/default. */
    var preferredAudioLang: String
        get() = prefs.getString(MatrixPrefs.IPTV_AUDIO_LANG, "").orEmpty()
        set(value) { prefs.edit { putString(MatrixPrefs.IPTV_AUDIO_LANG, value) } }

    /** Whether to fetch lightweight XMLTV EPG "Now / Next" guide data in the background. */
    var epgEnabled: Boolean
        get() = prefs.getBoolean(MatrixPrefs.IPTV_EPG_ENABLED, true)
        set(value) { prefs.edit { putBoolean(MatrixPrefs.IPTV_EPG_ENABLED, value) } }

    fun currentEpg(): Map<String, List<IptvEpg.Program>> = epgRepository.snapshot()

    suspend fun loadEpgForChannels(
        channels: List<IptvPlaylist.Channel>,
        sourceIds: Collection<String>,
        forceRefresh: Boolean = false,
    ): Map<String, List<IptvEpg.Program>> {
        if (!epgEnabled || channels.isEmpty()) return emptyMap()
        val feedUrls = buildList {
            for (id in sourceIds) {
                addAll(IptvEpg.defaultEpgUrlsForSource(id))
                val fromHeader = playlistEpgUrl(id)
                if (fromHeader.isNotBlank()) add(fromHeader)
            }
        }
        return epgRepository.loadForChannels(channels, feedUrls, allowHttpStreams, forceRefresh)
    }

    private fun playlistEpgUrl(sourceId: String): String = runCatching {
        val file = cacheFile(sourceId)
        if (!file.isFile) return@runCatching ""
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            val first = reader.readLine()?.removePrefix("\uFEFF").orEmpty()
            IptvEpg.extractEpgUrl(first)
        }
    }.getOrDefault("")

    /** Channel sort order; defaults to highest clarity (4K/1080p/720p/HD) first. */
    var sortMode: IptvPlaylist.SortMode
        get() = IptvPlaylist.SortMode.fromPref(prefs.getString(MatrixPrefs.IPTV_SORT_MODE, null))
        set(value) { prefs.edit { putString(MatrixPrefs.IPTV_SORT_MODE, value.prefValue) } }

    /** When true, hides cleartext http:// and [Geo-blocked] streams from the channel list. */
    var hideUnplayable: Boolean
        get() = prefs.getBoolean(MatrixPrefs.IPTV_HIDE_UNPLAYABLE, false)
        set(value) { prefs.edit { putBoolean(MatrixPrefs.IPTV_HIDE_UNPLAYABLE, value) } }

    /** Opt-in flag allowing unencrypted http:// IPTV streams and playlists to load in Matrix. */
    var allowHttpStreams: Boolean
        get() = prefs.getBoolean(MatrixPrefs.IPTV_ALLOW_HTTP, false)
        set(value) { prefs.edit { putBoolean(MatrixPrefs.IPTV_ALLOW_HTTP, value) } }

    fun customSources(): List<IptvPlaylist.Source> {
        val raw = prefs.getString(MatrixPrefs.IPTV_CUSTOM_SOURCES, "[]").orEmpty()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val name = obj.optString("name")
                    val url = obj.optString("url")
                    if (id.isNotBlank() && name.isNotBlank() && IptvPlaylist.isValidSourceUrl(url)) {
                        add(IptvPlaylist.Source(id, name, url, "Custom M3U playlist", false))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun allSources(): List<IptvPlaylist.Source> = IptvPlaylist.BUILT_IN_SOURCES + customSources()

    fun activeSource(): IptvPlaylist.Source =
        allSources().firstOrNull { it.id == activeSourceId } ?: IptvPlaylist.BUILT_IN_SOURCES.first()

    fun addCustomSource(name: String, url: String): IptvPlaylist.Source? {
        val cleanName = name.trim()
        val cleanUrl = url.trim()
        if (cleanName.isBlank() || !IptvPlaylist.isValidSourceUrl(cleanUrl)) return null
        val source = IptvPlaylist.Source(
            IptvPlaylist.sourceIdFromName(cleanName),
            cleanName,
            cleanUrl,
            "Custom M3U playlist",
            false,
        )
        val updated = customSources().filterNot { it.url.equals(cleanUrl, ignoreCase = true) } + source
        saveCustomSources(updated)
        setSourceEnabled(source.id, true)
        activeSourceId = source.id
        return source
    }

    fun removeCustomSource(id: String) {
        val updated = customSources().filterNot { it.id == id }
        saveCustomSources(updated)
        val nextEnabled = enabledSourceIds().toMutableSet().apply { remove(id) }
        prefs.edit { putStringSet(MatrixPrefs.IPTV_ENABLED_SOURCES, nextEnabled) }
        runCatching { cacheFile(id).delete() }
        parsedMemoryCache.remove(id)
        if (activeSourceId == id) activeSourceId = IptvPlaylist.DEFAULT_SOURCE_ID
    }

    private fun saveCustomSources(sources: List<IptvPlaylist.Source>) {
        val array = JSONArray()
        for (source in sources) {
            array.put(
                JSONObject()
                    .put("id", source.id)
                    .put("name", source.name)
                    .put("url", source.url)
            )
        }
        prefs.edit { putString(MatrixPrefs.IPTV_CUSTOM_SOURCES, array.toString()) }
    }

    fun favorites(): Set<String> = prefs.getStringSet(MatrixPrefs.IPTV_FAVORITES, emptySet()).orEmpty().toSet()

    fun isFavorite(streamUrl: String): Boolean = streamUrl in favorites()

    fun toggleFavorite(channel: IptvPlaylist.Channel): Boolean {
        val next = favorites().toMutableSet()
        val added = if (channel.streamUrl in next) {
            next.remove(channel.streamUrl)
            false
        } else {
            next.add(channel.streamUrl)
            true
        }
        prefs.edit { putStringSet(MatrixPrefs.IPTV_FAVORITES, next) }
        return added
    }

    /** Most-recently-watched channel URLs (MRU order, capped at 20) for DTH Recall & Recent tab. */
    fun recentUrls(): List<String> {
        val raw = prefs.getString(MatrixPrefs.IPTV_RECENT_CHANNELS, "[]").orEmpty()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val url = array.optString(i)
                    if (url.isNotBlank()) add(url)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordRecent(streamUrl: String) {
        val clean = streamUrl.trim()
        if (clean.isEmpty()) return
        val updated = (listOf(clean) + recentUrls().filterNot { it == clean }).take(20)
        val array = JSONArray()
        for (url in updated) array.put(url)
        prefs.edit { putString(MatrixPrefs.IPTV_RECENT_CHANNELS, array.toString()) }
    }

    /** Reads only already-cached enabled playlists off disk (zero network I/O) for Home rows. */
    fun loadCachedHomeRows(maxPerRow: Int = 12): Triple<List<IptvPlaylist.Channel>, List<IptvPlaylist.Channel>, Map<String, String>> {
        val enabled = enabledSources()
        if (enabled.isEmpty()) return Triple(emptyList(), emptyList(), emptyMap())
        val sourceNames = allSources().associate { it.id to it.name }
        val byUrl = LinkedHashMap<String, IptvPlaylist.Channel>()
        val hideHttp = !allowHttpStreams
        for (src in enabled) {
            val file = cacheFile(src.id)
            if (!file.isFile) continue
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            if (text.isBlank()) continue
            for (ch in IptvPlaylist.parse(text, src.id, 400)) {
                if (hideHttp && ch.isCleartextHttp) continue
                val existing = byUrl[ch.streamUrl]
                if (existing == null || ch.resolutionRank > existing.resolutionRank) {
                    byUrl[ch.streamUrl] = ch
                }
            }
        }
        val all = byUrl.values.toList()
        if (all.isEmpty()) return Triple(emptyList(), emptyList(), sourceNames)
        val favSet = favorites()
        val favChannels = all.filter { it.streamUrl in favSet }
            .let { IptvPlaylist.sort(it, IptvPlaylist.SortMode.CLARITY, favSet) }
            .take(maxPerRow)
        val hdChannels = all.filter { it.isHd && !it.geoBlocked }
            .let { IptvPlaylist.sort(it, IptvPlaylist.SortMode.CLARITY, favSet) }
            .ifEmpty { IptvPlaylist.sort(all.filterNot { it.geoBlocked }, IptvPlaylist.SortMode.CLARITY, favSet) }
            .take(maxPerRow)
        return Triple(favChannels, hdChannels, sourceNames)
    }

    private fun cacheFile(sourceId: String): File {
        val safe = sourceId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(cacheDir, "$safe.m3u")
    }

    suspend fun loadAllEnabledChannels(sources: List<IptvPlaylist.Source>, forceRefresh: Boolean = false): IptvLoadResult =
        withContext(Dispatchers.IO) {
            if (sources.isEmpty()) {
                return@withContext IptvLoadResult(null, emptyList(), false, "No IPTV sources enabled.")
            }
            val results = coroutineScope {
                sources.map { src -> async { loadChannels(src, forceRefresh) } }.awaitAll()
            }
            val seen = HashMap<String, IptvPlaylist.Channel>()
            var anyFresh = false
            var loadedSources = 0
            for (result in results) {
                if (result.channels.isNotEmpty()) {
                    loadedSources++
                    if (!result.fromCache) anyFresh = true
                }
                for (ch in result.channels) {
                    val existing = seen[ch.streamUrl]
                    if (existing == null || ch.resolutionRank > existing.resolutionRank) {
                        seen[ch.streamUrl] = ch
                    }
                }
            }
            val combined = seen.values.toList()
            val status = if (combined.isEmpty()) {
                "No playable streams loaded from ${sources.size} enabled sources."
            } else {
                val hdCount = combined.count { it.isHd }
                val hdPart = if (hdCount > 0) " · $hdCount HD/1080p+" else ""
                "${combined.size} channels · $loadedSources/${sources.size} sources$hdPart"
            }
            IptvLoadResult(null, combined, !anyFresh, status)
        }

    suspend fun loadChannels(source: IptvPlaylist.Source = activeSource(), forceRefresh: Boolean = false): IptvLoadResult =
        withContext(Dispatchers.IO) {
            if (source.url.startsWith("http://", ignoreCase = true) && !allowHttpStreams) {
                return@withContext IptvLoadResult(
                    source,
                    emptyList(),
                    false,
                    "HTTP is off. Enable HTTP streams in IPTV sources to load ${source.name}.",
                )
            }
            val cached = cacheFile(source.id)
            val cacheMtime = if (cached.isFile) cached.lastModified() else -1L
            val cacheFresh = cacheMtime >= 0L && (System.currentTimeMillis() - cacheMtime) in 0 until CACHE_TTL_MS
            if (!forceRefresh && cacheFresh) {
                parsedMemoryCache[source.id]?.takeIf { it.first == cacheMtime && it.second.isNotEmpty() }?.let { hit ->
                    return@withContext IptvLoadResult(source, hit.second, true, statusFor(hit.second, "cached"))
                }
                val text = runCatching { cached.readText(Charsets.UTF_8) }.getOrNull()
                if (!text.isNullOrBlank()) {
                    val parsed = IptvPlaylist.parse(text, source.id)
                    if (parsed.isNotEmpty()) {
                        parsedMemoryCache[source.id] = cacheMtime to parsed
                        return@withContext IptvLoadResult(source, parsed, true, statusFor(parsed, "cached"))
                    }
                }
            }
            try {
                val downloaded = downloadPlaylist(source.url)
                val parsed = IptvPlaylist.parse(downloaded, source.id)
                if (parsed.isEmpty()) {
                    return@withContext IptvLoadResult(
                        source,
                        emptyList(),
                        false,
                        "No playable streams found in ${source.name}.",
                    )
                }
                writeCache(cached, downloaded)
                parsedMemoryCache[source.id] = cached.lastModified() to parsed
                IptvLoadResult(source, parsed, false, statusFor(parsed, "updated"))
            } catch (error: Exception) {
                val stale = if (cached.isFile) runCatching { cached.readText(Charsets.UTF_8) }.getOrNull() else null
                if (!stale.isNullOrBlank()) {
                    val parsed = IptvPlaylist.parse(stale, source.id)
                    if (parsed.isNotEmpty()) {
                        parsedMemoryCache[source.id] = cached.lastModified() to parsed
                        return@withContext IptvLoadResult(
                            source,
                            parsed,
                            true,
                            statusFor(parsed, "offline cache"),
                        )
                    }
                }
                val reason = error.message?.take(80)?.takeIf { it.isNotBlank() } ?: "Could not reach playlist"
                IptvLoadResult(source, emptyList(), false, "Unable to load ${source.name}: $reason")
            }
        }

    private fun statusFor(channels: List<IptvPlaylist.Channel>, freshness: String): String {
        val hdCount = channels.count { it.isHd }
        val hdPart = if (hdCount > 0) " · $hdCount HD/1080p+" else ""
        return "${channels.size} channels$hdPart · $freshness"
    }

    private fun writeCache(target: File, text: String) {
        runCatching {
            if (!cacheDir.isDirectory && !cacheDir.mkdirs()) return
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    private fun downloadPlaylist(rawUrl: String): String {
        val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MatrixLauncher/IPTV")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            connection.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > IptvPlaylist.MAX_PLAYLIST_BYTES) break
                    out.write(buffer, 0, read)
                }
            }
            out.toString(Charsets.UTF_8.name())
        } finally {
            connection.disconnect()
        }
    }

    fun externalPlayerIntent(channel: IptvPlaylist.Channel): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(channel.streamUrl.toUri(), "video/*")
            putExtra("title", channel.displayName)
            if (channel.userAgent.isNotBlank()) putExtra("http-user-agent", channel.userAgent)
            if (channel.referrer.isNotBlank()) putExtra("http-referrer", channel.referrer)
            val headers = buildList {
                if (channel.userAgent.isNotBlank()) { add("User-Agent"); add(channel.userAgent) }
                if (channel.referrer.isNotBlank()) { add("Referer"); add(channel.referrer) }
            }
            if (headers.isNotEmpty()) putExtra("headers", headers.toTypedArray())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
