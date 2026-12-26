package com.matrix.launcher

import android.util.Xml
import com.matrix.launcher.core.IptvEpg
import com.matrix.launcher.core.IptvPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Lightweight streaming XMLTV EPG fetcher & disk cache.
 *
 * Uses Android's built-in [XmlPullParser] + [GZIPInputStream] (zero extra dependencies) and retains
 * only programmes matching loaded channels inside `[now - 2h, now + 12h]`, capped per channel so
 * even multi-megabyte `.xml.gz` guides stay fast and tiny in RAM on TV hardware.
 */
internal class IptvEpgRepository(
    private val cacheDir: File,
) {
    @Volatile
    private var latestSnapshot: Map<String, List<IptvEpg.Program>> = emptyMap()

    companion object {
        private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 18_000
        private const val MAX_EPG_FEEDS_PER_LOAD = 3
    }

    fun snapshot(): Map<String, List<IptvEpg.Program>> = latestSnapshot

    suspend fun loadForChannels(
        channels: List<IptvPlaylist.Channel>,
        feedUrls: List<String>,
        allowHttp: Boolean,
        forceRefresh: Boolean = false,
    ): Map<String, List<IptvEpg.Program>> = withContext(Dispatchers.IO) {
        if (channels.isEmpty() || feedUrls.isEmpty()) {
            return@withContext emptyMap()
        }
        val safeFeeds = feedUrls
            .asSequence()
            .map { it.trim() }
            .filter { IptvPlaylist.isValidSourceUrl(it) }
            .filter { allowHttp || !it.startsWith("http://", ignoreCase = true) }
            .distinct()
            .take(MAX_EPG_FEEDS_PER_LOAD)
            .toList()
        if (safeFeeds.isEmpty()) return@withContext emptyMap()

        val targetKeys = HashSet<String>(channels.size * 3)
        for (ch in channels) {
            targetKeys.addAll(IptvEpg.keysForChannel(ch))
        }
        if (targetKeys.isEmpty()) return@withContext emptyMap()

        val nowMs = System.currentTimeMillis()
        val merged = HashMap<String, MutableList<IptvEpg.Program>>()

        for (feedUrl in safeFeeds) {
            val cacheFile = cacheFileFor(feedUrl)
            val cacheFresh = cacheFile.isFile && (nowMs - cacheFile.lastModified()) in 0 until CACHE_TTL_MS
            val feedMap = if (!forceRefresh && cacheFresh) {
                readCache(cacheFile, nowMs)
            } else {
                val downloaded = runCatching { fetchAndParseFeed(feedUrl, targetKeys, nowMs) }.getOrNull()
                if (!downloaded.isNullOrEmpty()) {
                    writeCache(cacheFile, downloaded)
                    downloaded
                } else if (cacheFile.isFile) {
                    readCache(cacheFile, nowMs)
                } else {
                    emptyMap()
                }
            }
            for ((key, programs) in feedMap) {
                if (key !in targetKeys) continue
                val bucket = merged.getOrPut(key) { ArrayList() }
                for (p in programs) {
                    if (bucket.none { it.startMs == p.startMs && it.title == p.title }) {
                        bucket.add(p)
                    }
                }
            }
        }

        val finalized = HashMap<String, List<IptvEpg.Program>>(merged.size)
        for ((key, list) in merged) {
            list.sortBy { it.startMs }
            finalized[key] = if (list.size > IptvEpg.MAX_PROGRAMS_PER_CHANNEL) {
                list.subList(0, IptvEpg.MAX_PROGRAMS_PER_CHANNEL).toList()
            } else {
                list
            }
        }
        if (finalized.isNotEmpty()) {
            latestSnapshot = finalized
        }
        finalized
    }

    private fun fetchAndParseFeed(
        feedUrl: String,
        targetKeys: Set<String>,
        nowMs: Long,
    ): Map<String, List<IptvEpg.Program>> {
        val connection = (URL(feedUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MatrixLauncher/IPTV-EPG")
            setRequestProperty("Accept-Encoding", "gzip")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) return emptyMap()
            val buffered = BufferedInputStream(connection.inputStream, 32 * 1024)
            val stream = maybeGunzip(buffered)
            stream.use { input ->
                parseXmltv(input, targetKeys, nowMs)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun maybeGunzip(buffered: BufferedInputStream): InputStream {
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered, 32 * 1024) else buffered
    }

    internal fun parseXmltv(
        input: InputStream,
        targetKeys: Set<String>,
        nowMs: Long,
    ): Map<String, List<IptvEpg.Program>> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, "UTF-8")

        val minTime = nowMs - IptvEpg.LOOKBACK_MS
        val maxTime = nowMs + IptvEpg.LOOKAHEAD_MS
        val idToKeys = HashMap<String, List<String>>()
        val result = HashMap<String, MutableList<IptvEpg.Program>>()

        var currentChannelId = ""
        var inChannel = false
        var inProgramme = false
        var progMatchedKeys: List<String> = emptyList()
        var progStart = 0L
        var progStop = 0L
        var progTitle = ""
        var progDesc = ""
        var textTag: String? = null
        val textBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "channel" -> {
                            inChannel = true
                            currentChannelId = parser.getAttributeValue(null, "id").orEmpty()
                        }
                        "display-name" -> if (inChannel) {
                            textTag = "display-name"
                            textBuf.setLength(0)
                        }
                        "programme" -> {
                            val rawId = parser.getAttributeValue(null, "channel").orEmpty()
                            val start = IptvEpg.parseXmltvTime(parser.getAttributeValue(null, "start"))
                            val stop = IptvEpg.parseXmltvTime(parser.getAttributeValue(null, "stop"))
                            val inWindow = start in 1 until maxTime && (stop == 0L || stop > minTime)
                            if (inWindow && rawId.isNotEmpty()) {
                                val keys = matchedKeysFor(rawId, idToKeys, targetKeys)
                                if (keys.isNotEmpty()) {
                                    inProgramme = true
                                    progMatchedKeys = keys
                                    progStart = start
                                    progStop = stop
                                    progTitle = ""
                                    progDesc = ""
                                } else {
                                    inProgramme = false
                                }
                            } else {
                                inProgramme = false
                            }
                        }
                        "title" -> if (inProgramme && progTitle.isEmpty()) {
                            textTag = "title"
                            textBuf.setLength(0)
                        }
                        "desc" -> if (inProgramme && progDesc.isEmpty()) {
                            textTag = "desc"
                            textBuf.setLength(0)
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (textTag != null) {
                        textBuf.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name
                    if (textTag == tag) {
                        val value = textBuf.toString().trim()
                        when (tag) {
                            "display-name" -> if (inChannel && currentChannelId.isNotEmpty() && value.isNotEmpty()) {
                                val alnum = IptvEpg.alnumKey(value)
                                if (alnum.isNotEmpty() && alnum in targetKeys) {
                                    val existing = idToKeys[currentChannelId]
                                    idToKeys[currentChannelId] = if (existing == null) listOf(alnum) else (existing + alnum).distinct()
                                }
                            }
                            "title" -> if (inProgramme && progTitle.isEmpty()) progTitle = value
                            "desc" -> if (inProgramme && progDesc.isEmpty()) progDesc = value.take(180)
                        }
                        textTag = null
                    }
                    when (tag) {
                        "channel" -> {
                            inChannel = false
                            currentChannelId = ""
                        }
                        "programme" -> {
                            if (inProgramme && progTitle.isNotEmpty()) {
                                val program = IptvEpg.Program(progTitle, progDesc, progStart, progStop)
                                for (k in progMatchedKeys) {
                                    val bucket = result.getOrPut(k) { ArrayList() }
                                    bucket.add(program)
                                }
                            }
                            inProgramme = false
                            progMatchedKeys = emptyList()
                        }
                    }
                }
            }
            event = parser.next()
        }

        val trimmed = HashMap<String, List<IptvEpg.Program>>(result.size)
        for ((k, list) in result) {
            list.sortBy { it.startMs }
            val filtered = list.filter { it.stopMs == 0L || it.stopMs > nowMs }
            trimmed[k] = filtered.take(IptvEpg.MAX_PROGRAMS_PER_CHANNEL)
        }
        return trimmed
    }

    private fun matchedKeysFor(
        rawId: String,
        idToKeys: Map<String, List<String>>,
        targetKeys: Set<String>,
    ): List<String> {
        val exact = rawId.trim().lowercase()
        val norm = IptvEpg.normalizeId(rawId)
        val alnum = IptvEpg.alnumKey(rawId)
        val out = LinkedHashSet<String>(4)
        if (exact in targetKeys) out.add(exact)
        if (norm in targetKeys) out.add(norm)
        if (alnum in targetKeys) out.add(alnum)
        idToKeys[rawId]?.forEach { if (it in targetKeys) out.add(it) }
        return if (out.isEmpty()) emptyList() else ArrayList(out)
    }

    private fun cacheFileFor(feedUrl: String): File {
        val hash = Integer.toHexString(feedUrl.hashCode())
        return File(cacheDir, "epg-$hash.json")
    }

    private fun readCache(file: File, nowMs: Long): Map<String, List<IptvEpg.Program>> = runCatching {
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val out = HashMap<String, List<IptvEpg.Program>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val arr = root.optJSONArray(key) ?: continue
            val list = ArrayList<IptvEpg.Program>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val start = obj.optLong("s")
                val stop = obj.optLong("e")
                if (stop > 0L && stop <= nowMs) continue
                val title = obj.optString("t")
                if (title.isBlank()) continue
                list.add(IptvEpg.Program(title, obj.optString("d"), start, stop))
            }
            if (list.isNotEmpty()) out[key] = list
        }
        out
    }.getOrDefault(emptyMap())

    private fun writeCache(target: File, map: Map<String, List<IptvEpg.Program>>) {
        runCatching {
            if (!cacheDir.isDirectory && !cacheDir.mkdirs()) return
            val root = JSONObject()
            for ((key, programs) in map) {
                val arr = JSONArray()
                for (p in programs) {
                    arr.put(
                        JSONObject()
                            .put("t", p.title)
                            .put("d", p.description)
                            .put("s", p.startMs)
                            .put("e", p.stopMs)
                    )
                }
                root.put(key, arr)
            }
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }
}
