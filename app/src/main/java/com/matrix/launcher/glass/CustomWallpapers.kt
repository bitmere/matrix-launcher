package com.matrix.launcher

import android.content.SharedPreferences
import android.util.Xml
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * User-supplied HTTPS image URL, public XML RSS feed, and official 4K API wallpaper sources.
 * Never scrapes HTML pages or hardcodes third-party wallpaper site scrapers.
 */
internal object CustomWallpapers {
    private const val AGENT = "MatrixLauncher/1.0 (https://github.com/bitmere/matrix-launcher)"
    private const val MAX_IMAGE_BYTES = 15 * 1024 * 1024
    private const val MAX_FEED_BYTES = 2 * 1024 * 1024
    private const val MAX_BATCH = 5
    private const val MAX_LOCAL_WALLPAPERS = 20

    const val PROVIDER_WALLHAVEN = "wallhaven"
    const val PROVIDER_UNSPLASH = "unsplash"
    const val PROVIDER_PEXELS = "pexels"

    private val IMG_SRC_REGEX = Regex("""<img[^>]+src=["'](https://[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val IMAGE_EXT_REGEX = Regex("""\.(jpe?g|png|webp)(\?.*)?$""", RegexOption.IGNORE_CASE)

    internal fun isSafeHttpsUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return runCatching {
            val uri = URI(raw.trim())
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
        }.getOrDefault(false)
    }

    internal fun isLikelyImageUrl(raw: String?): Boolean =
        isSafeHttpsUrl(raw) && IMAGE_EXT_REGEX.containsMatchIn(raw!!.trim())

    /** Extracts unique HTTPS image URLs from RSS/Atom XML (`enclosure`, `media:content`, `media:thumbnail`, `<img src>`). */
    internal fun extractRssImageUrls(xmlText: String, limit: Int = 12): List<String> {
        if (xmlText.isBlank() || limit <= 0) return emptyList()
        val urls = LinkedHashSet<String>()
        runCatching {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                setInput(ByteArrayInputStream(xmlText.toByteArray(StandardCharsets.UTF_8)), "UTF-8")
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && urls.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name?.lowercase(Locale.ROOT).orEmpty()
                        if (tag == "enclosure" || tag == "media:content" || tag == "media:thumbnail" || tag == "content") {
                            val candidate = parser.getAttributeValue(null, "url")?.trim().orEmpty()
                            val type = parser.getAttributeValue(null, "type")?.lowercase(Locale.ROOT).orEmpty()
                            if (isSafeHttpsUrl(candidate) && (type.startsWith("image/") || isLikelyImageUrl(candidate))) {
                                urls.add(candidate)
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text.orEmpty()
                        if (text.contains("<img", ignoreCase = true)) {
                            IMG_SRC_REGEX.findAll(text).forEach { match ->
                                val candidate = match.groupValues[1].trim()
                                if (isSafeHttpsUrl(candidate) && urls.size < limit) urls.add(candidate)
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return urls.toList()
    }

    /** Parses official Wallhaven v1 `/api/v1/search` JSON response into HTTPS image URLs. */
    internal fun parseWallhavenUrls(jsonText: String, limit: Int = MAX_BATCH): List<String> {
        if (jsonText.isBlank() || limit <= 0) return emptyList()
        return runCatching {
            val data = JSONObject(jsonText).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until data.length()) {
                    if (size >= limit) break
                    val item = data.optJSONObject(i) ?: continue
                    val path = item.optString("path").trim()
                    if (isSafeHttpsUrl(path)) add(path)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Parses official Unsplash `/photos/random` JSON array response into HTTPS landscape URLs. */
    internal fun parseUnsplashUrls(jsonText: String, limit: Int = MAX_BATCH): List<String> {
        if (jsonText.isBlank() || limit <= 0) return emptyList()
        return runCatching {
            val trimmed = jsonText.trim()
            val array = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONArray().put(JSONObject(trimmed))
            buildList {
                for (i in 0 until array.length()) {
                    if (size >= limit) break
                    val urls = array.optJSONObject(i)?.optJSONObject("urls") ?: continue
                    val full = urls.optString("raw").takeIf { it.isNotBlank() }?.let { "$it&w=1920&q=85&fm=jpg" }
                        ?: urls.optString("regular").takeIf { it.isNotBlank() }
                        ?: urls.optString("full")
                    if (isSafeHttpsUrl(full)) add(full)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Parses official Pexels `/v1/search` JSON response into HTTPS landscape URLs. */
    internal fun parsePexelsUrls(jsonText: String, limit: Int = MAX_BATCH): List<String> {
        if (jsonText.isBlank() || limit <= 0) return emptyList()
        return runCatching {
            val photos = JSONObject(jsonText).optJSONArray("photos") ?: return emptyList()
            buildList {
                for (i in 0 until photos.length()) {
                    if (size >= limit) break
                    val src = photos.optJSONObject(i)?.optJSONObject("src") ?: continue
                    val url = src.optString("large2x").ifBlank { src.optString("original") }.trim()
                    if (isSafeHttpsUrl(url)) add(url)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun providerLabel(provider: String): String = when (provider.lowercase(Locale.ROOT)) {
        PROVIDER_UNSPLASH -> "Unsplash"
        PROVIDER_PEXELS -> "Pexels"
        else -> "Wallhaven"
    }

    fun downloadSingleImage(
        localDir: File,
        rawUrl: String,
        prefs: SharedPreferences,
        setCurrent: Boolean = true,
        active: () -> Boolean = { true },
    ): String {
        val url = rawUrl.trim()
        if (!isSafeHttpsUrl(url)) return "Enter a valid https:// image URL."
        return try {
            val saved = saveOne(localDir, url, null, active)
                ?: return "Could not download or decode image from that URL."
            if (setCurrent) {
                prefs.edit {
                    putString(MatrixPrefs.WALLPAPER_CURRENT, saved.absolutePath)
                    putLong(MatrixPrefs.WALLPAPER_CHANGED, System.currentTimeMillis())
                    if (prefs.getString(MatrixPrefs.WALLPAPER_MODE, "both") == "off") {
                        putString(MatrixPrefs.WALLPAPER_MODE, "both")
                    }
                }
            }
            PersonalWallpapers.cap(localDir, MAX_LOCAL_WALLPAPERS, prefs.getString(MatrixPrefs.WALLPAPER_CURRENT, ""))
            "Saved wallpaper offline."
        } catch (error: IOException) {
            "Download failed: ${error.message?.take(60) ?: "network error"}"
        }
    }

    fun downloadRssFeed(
        localDir: File,
        rawRssUrl: String,
        prefs: SharedPreferences,
        active: () -> Boolean = { true },
    ): String {
        val rssUrl = rawRssUrl.trim()
        if (!isSafeHttpsUrl(rssUrl)) return "Enter a valid https:// RSS feed URL."
        return try {
            val xml = fetchText(rssUrl, emptyMap(), MAX_FEED_BYTES)
            val candidates = extractRssImageUrls(xml, limit = 15)
            if (candidates.isEmpty()) return "No image entries found in that RSS feed."
            val added = downloadBatch(localDir, candidates, null, prefs, active)
            if (added > 0) "Saved $added wallpaper${if (added == 1) "" else "s"} from RSS feed."
            else "No new downloadable images found in that RSS feed."
        } catch (error: IOException) {
            "RSS feed failed: ${error.message?.take(60) ?: "network error"}"
        }
    }

    fun downloadFromApi(
        localDir: File,
        provider: String,
        apiKey: String,
        rawQuery: String,
        prefs: SharedPreferences,
        active: () -> Boolean = { true },
    ): String {
        val cleanProvider = provider.trim().lowercase(Locale.ROOT)
        val cleanKey = apiKey.trim()
        val query = URLEncoder.encode(rawQuery.trim().ifBlank { "4k landscape" }, StandardCharsets.UTF_8.name())
        return try {
            val (endpoint, headers, parser) = when (cleanProvider) {
                PROVIDER_UNSPLASH -> {
                    if (cleanKey.isBlank()) return "Unsplash requires your free Access Key."
                    Triple(
                        "https://api.unsplash.com/photos/random?orientation=landscape&count=$MAX_BATCH&query=$query",
                        mapOf("Authorization" to "Client-ID $cleanKey"),
                        ::parseUnsplashUrls,
                    )
                }
                PROVIDER_PEXELS -> {
                    if (cleanKey.isBlank()) return "Pexels requires your free API Key."
                    Triple(
                        "https://api.pexels.com/v1/search?orientation=landscape&per_page=8&query=$query",
                        mapOf("Authorization" to cleanKey),
                        ::parsePexelsUrls,
                    )
                }
                else -> {
                    val hdrs = if (cleanKey.isNotBlank()) mapOf("X-API-Key" to cleanKey) else emptyMap()
                    Triple(
                        "https://wallhaven.cc/api/v1/search?q=$query&ratios=16x9&sorting=toplist&purity=100",
                        hdrs,
                        ::parseWallhavenUrls,
                    )
                }
            }
            val json = fetchText(endpoint, headers, MAX_FEED_BYTES)
            val urls = parser(json, 12)
            if (urls.isEmpty()) return "No 16:9 wallpapers returned by ${providerLabel(cleanProvider)}."
            val added = downloadBatch(localDir, urls, headers.takeIf { it.isNotEmpty() }, prefs, active)
            if (added > 0) "Saved $added 4K wallpaper${if (added == 1) "" else "s"} from ${providerLabel(cleanProvider)}."
            else "No new wallpapers saved from ${providerLabel(cleanProvider)}."
        } catch (error: IOException) {
            "${providerLabel(cleanProvider)} failed: ${error.message?.take(60) ?: "network error"}"
        }
    }

    private fun downloadBatch(
        localDir: File,
        candidates: List<String>,
        headers: Map<String, String>?,
        prefs: SharedPreferences,
        active: () -> Boolean,
    ): Int {
        var added = 0
        var lastSaved: File? = null
        for (url in candidates) {
            if (!active() || added >= MAX_BATCH) break
            val targetName = "url-" + PersonalImages.hash(url) + ".jpg"
            if (File(localDir, targetName).exists()) continue
            val saved = runCatching { saveOne(localDir, url, headers, active) }.getOrNull()
            if (saved != null) {
                added++
                lastSaved = saved
            }
        }
        if (lastSaved != null) {
            prefs.edit {
                putString(MatrixPrefs.WALLPAPER_CURRENT, lastSaved.absolutePath)
                putLong(MatrixPrefs.WALLPAPER_CHANGED, System.currentTimeMillis())
                if (prefs.getString(MatrixPrefs.WALLPAPER_MODE, "both") == "off") {
                    putString(MatrixPrefs.WALLPAPER_MODE, "both")
                }
            }
            PersonalWallpapers.cap(localDir, MAX_LOCAL_WALLPAPERS, prefs.getString(MatrixPrefs.WALLPAPER_CURRENT, ""))
        }
        return added
    }

    private fun saveOne(localDir: File, url: String, headers: Map<String, String>?, active: () -> Boolean): File? {
        val target = File(localDir, "url-" + PersonalImages.hash(url) + ".jpg")
        val temp = File.createTempFile("customwp", ".part", localDir)
        return try {
            val connection = PersonalImages.connect(url, null)
            connection.setRequestProperty("User-Agent", AGENT)
            headers?.forEach { (k, v) -> connection.setRequestProperty(k, v) }
            try {
                if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.use { PersonalImages.copy(it, temp, MAX_IMAGE_BYTES, active) }
            } finally {
                connection.disconnect()
            }
            if (!active()) return null
            PersonalWallpapers.saveImage(temp, target)
            if (target.isFile) target else null
        } finally {
            temp.delete()
        }
    }

    private fun fetchText(url: String, headers: Map<String, String>, maxBytes: Int): String {
        val connection = PersonalImages.connect(url, null)
        connection.setRequestProperty("User-Agent", AGENT)
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        return try {
            if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.use { PersonalImages.text(it, maxBytes) }
        } finally {
            connection.disconnect()
        }
    }
}
