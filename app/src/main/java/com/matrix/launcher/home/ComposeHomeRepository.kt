package com.matrix.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Existing provider/cache/auth policies stay outside composition. Never reads the installed app's private data. */
internal class ComposeHomeRepository(private val context: Context) {
    val prefs = context.getSharedPreferences(MatrixPrefs.FILE, Context.MODE_PRIVATE)
    var safeMode: Boolean = MatrixSafeMode.isOn(prefs)
    val settingsState = MatrixSettingsState(prefs)
    private val simkl = SimklClient(context)
    private val artwork = HomeArtwork(context)
    /** Local reads and SIMKL requests have separate locks, never held together. */
    private val homeGate = Mutex()
    private val simklGate = Mutex()
    val accounts = MatrixAccountsRepository(simkl, simklGate)
    val search = MatrixSearchRepository(prefs, simkl, simklGate, context).also { it.ai.safeMode = { safeMode } }
    val wallpapers = MatrixWallpaperRepository(context, prefs)
    val iptv = IptvRepository(context, prefs)
    @Volatile private var homeLiveTvByLink: Map<String, Pair<List<com.matrix.launcher.core.IptvPlaylist.Channel>, Map<String, String>>> = emptyMap()
    private val colors = android.util.LruCache<String, ArtworkPalette>(128)
    private val appGeneration = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var appCatalogue: Pair<Int, List<LaunchApp>>? = null
    fun invalidateApps() { appGeneration.incrementAndGet(); appCatalogue = null; artwork.clear(); TvFeed.clearAppNameCache() }
    private fun installedApps(): List<LaunchApp> {
        val generation = appGeneration.get()
        appCatalogue?.takeIf { it.first == generation }?.let { return it.second }
        val pm = context.packageManager
        val intents = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
        return intents.flatMap { category -> pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0) }
            .map { it.activityInfo.packageName }.distinct().filter { it != context.packageName }
            .map { LaunchApp(it, TvFeed.appName(context, it)) }.sortedBy { it.title.lowercase() }.also { appCatalogue = generation to it }
    }
    suspend fun searchApps(query: String): List<LaunchApp> = withContext(Dispatchers.IO) { filterApps(installedApps(), query) }
    suspend fun palette(uri: String): ArtworkPalette? = withContext(Dispatchers.IO) {
        if (uri.isBlank()) return@withContext null
        colors.get(uri)?.let { return@withContext it }
        val request = coil.request.ImageRequest.Builder(context).data(uri).size(32).allowHardware(false).build()
        val result = coil.Coil.imageLoader(context).execute(request)
        if (result is coil.request.SuccessResult) ArtworkColor.ambientColors(result.drawable).let { ArtworkPalette(it[0], it[1]) }.also { colors.put(uri, it) } else null
    }

    private val startupCacheFile = File(context.cacheDir, "home-startup-favorites.json")

    /** Fast cold-start restore of saved favorites + labels without touching PackageManager or TV providers. */
    suspend fun loadCachedFavorites(): HomeSnapshot? = withContext(Dispatchers.IO) {
        if (!startupCacheFile.isFile) return@withContext null
        runCatching {
            val root = JSONObject(startupCacheFile.readText())
            val items = root.optJSONArray("favorites") ?: return@runCatching null
            if (items.length() == 0) return@runCatching null
            val apps = ArrayList<LaunchApp>(items.length())
            val ids = ArrayList<String>(items.length())
            for (index in 0 until items.length()) {
                val entry = items.optJSONObject(index) ?: continue
                val id = entry.optString("id")
                val title = entry.optString("title")
                if (id.isNotBlank() && title.isNotBlank()) {
                    apps.add(LaunchApp(id, title))
                    ids.add(id)
                }
            }
            if (apps.isEmpty()) null else HomeSnapshot(apps = apps, favorites = ids, status = "Loading Home…")
        }.getOrNull()
    }

    private fun saveStartupFavorites(apps: List<LaunchApp>, favorites: List<String>) {
        if (favorites.isEmpty()) {
            runCatching { startupCacheFile.delete() }
            return
        }
        val byId = apps.associateBy { it.id }
        val array = JSONArray()
        for (id in favorites) {
            val app = byId[id] ?: continue
            array.put(JSONObject().put("id", app.id).put("title", app.title))
        }
        runCatching {
            val tmp = File(startupCacheFile.parentFile, "${startupCacheFile.name}.tmp")
            tmp.writeText(JSONObject().put("favorites", array).toString())
            if (!tmp.renameTo(startupCacheFile)) {
                tmp.copyTo(startupCacheFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    /** Pre-warms cached favorite banners from disk in parallel (zero PackageManager/ApkAssets I/O). */
    suspend fun preloadCachedFavoriteArtwork(ids: List<String>): List<String> = coroutineScope {
        val missing = java.util.concurrent.CopyOnWriteArrayList<String>()
        ids.distinct().map { id ->
            async(Dispatchers.IO) {
                if (artwork.loadDiskOnly(id) == null) missing.add(id)
            }
        }.awaitAll()
        missing.toList()
    }

    /** Decodes any missing favorite banners in parallel off the main thread. */
    suspend fun warmFavoriteArtwork(ids: List<String>) = coroutineScope {
        ids.distinct().map { id ->
            async(Dispatchers.IO) { artwork.get(id) }
        }.awaitAll()
    }

    suspend fun load(force: Boolean, publishLocal: suspend (HomeSnapshot) -> Unit): HomeSnapshot = withContext(Dispatchers.IO) {
        val (apps, favorites, result) = homeGate.withLock {
            val apps = installedApps()
            if (!prefs.contains(MatrixPrefs.FAVORITES)) saveFavorites(apps.take(4).map { it.id })
            val installedIds = apps.mapTo(HashSet()) { it.id }
            val favorites = runCatching {
                val array = JSONArray(prefs.getString(MatrixPrefs.FAVORITES, "[]"))
                List(array.length()) { array.getString(it) }
            }.getOrDefault(emptyList()).filter { it in installedIds }
            saveStartupFavorites(apps, favorites)
            val result = TvFeed.read(context, prefs.getStringSet(MatrixPrefs.SOURCES, emptySet()).orEmpty())
            if (!safeMode && prefs.getBoolean(MatrixPrefs.HOME_LIVE_TV_ROWS_ENABLED, true)) {
                appendLiveTvRows(result)
            } else {
                homeLiveTvByLink = emptyMap()
            }
            Triple(apps, favorites, result)
        }
        fun snapshot() = HomeSnapshot(apps, favorites, HomeRows.visible(result, prefs).map(::row),
            HomeRows.orderedRows(result, prefs).map(::row), result.status)
        val local = snapshot()
        if (!safeMode && simkl.connected() && prefs.getBoolean(MatrixPrefs.SIMKL_HOME_ENABLED, false)) {
            publishLocal(local)
            try {
                simklGate.withLock {
                    kotlinx.coroutines.runInterruptible {
                        if (force) simkl.refreshOnNextRead()
                        HomeFeedSource.append(result, prefs, simkl)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                result.status += " · SIMKL: sync unavailable; app rows remain usable"
            }
            return@withContext snapshot()
        }
        local
    }
    fun withNowPlaying(snapshot: HomeSnapshot, item: NowPlayingItem? = NowPlayingMedia.state.value): HomeSnapshot {
        val content = snapshot.rows.filterNot { it.id == MatrixPrefs.NOW_PLAYING_ROW }
        val shown = MatrixPrefs.NOW_PLAYING_ROW !in prefs.getStringSet(MatrixPrefs.HIDDEN_ROWS, emptySet()).orEmpty()
        val row = item?.takeIf { shown }?.let {
            MediaRow(MatrixPrefs.NOW_PLAYING_ROW, context.getString(R.string.now_playing_title), emptyList(), it)
        }
        return snapshot.copy(rows = listOfNotNull(row) + content)
    }

    private fun row(value: TvFeed.Row) = MediaRow(value.key, value.title, value.items.map {
        MediaCard(
            id = it.pkg + ":" + it.intent,
            title = it.title.orEmpty(),
            image = it.poster.orEmpty(),
            backdrop = it.backdrop.orEmpty(),
            logo = it.logo.orEmpty(),
            link = it.intent.orEmpty(),
            source = it.pkg.orEmpty(),
            portrait = it.portrait,
            position = it.position,
            duration = it.duration,
            metadata = it.metadata.orEmpty(),
            mediaType = it.mediaType.orEmpty(),
            summary = it.summary.orEmpty(),
            simklReference = it.simklReference.orEmpty(),
        )
    }.distinctBy { it.id })
    suspend fun banner(pkg: String): Pair<Bitmap, Int>? = withContext(Dispatchers.IO) {
        artwork.get(pkg)?.let { it.bitmap to it.accent }
    }
    fun cachedBanner(pkg: String?): Pair<Bitmap, Int>? = pkg?.let { artwork.peek(it)?.let { art -> art.bitmap to art.accent } }
    fun saveFavorites(ids: List<String>) {
        prefs.edit { putString(MatrixPrefs.FAVORITES, JSONArray(ids).toString()) }
        appCatalogue?.second?.let { saveStartupFavorites(it, ids) }
    }
    fun saveSimklRows(key: String, ids: Set<String>, prefix: String) {
        val hidden = prefs.getStringSet(MatrixPrefs.HIDDEN_ROWS, emptySet()).orEmpty() - ids.map { prefix + it }.toSet()
        prefs.edit { putStringSet(key, ids); putStringSet(MatrixPrefs.HIDDEN_ROWS, hidden); putBoolean(MatrixPrefs.SIMKL_HOME_ENABLED, true) }
    }
    fun rowShown(id: String, shown: Boolean) {
        val hidden = prefs.getStringSet(MatrixPrefs.HIDDEN_ROWS, emptySet()).orEmpty().toMutableSet()
        if (shown) hidden.remove(id) else hidden.add(id)
        prefs.edit { putStringSet(MatrixPrefs.HIDDEN_ROWS, hidden) }
    }
    fun saveOrder(key: String, ids: List<String>) { prefs.edit { putString(key, JSONArray(ids).toString()) } }
    suspend fun list(destination: String, page: Int): Pair<MediaRow, Boolean> = withContext(Dispatchers.IO) { simklGate.withLock {
        if (destination.startsWith("simkl-library:")) {
            val parts = destination.removePrefix("simkl-library:").split(':')
            require(parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) { "Invalid SIMKL library destination." }
            val full = simkl.library(parts[0], parts[1], page); row(full) to full.hasMore
        } else if (destination.startsWith("simkl-list:")) {
            val data = simkl.list(destination.removePrefix("simkl-list:"), page)
            val full = TvFeed.Row(data.optString("name", "SIMKL list"))
            val items = data.optJSONArray("items")
            full.items.addAll(SimklClient.mediaItems(items, data.optString("media_type"), 24))
            val pagination = data.optJSONObject("pagination")
            val hasMore = if (pagination != null) {
                page < pagination.optInt("total_pages", 1)
            } else {
                val topPages = data.optInt("total_pages", 0)
                if (topPages > 0) page < topPages else (items?.length() ?: 0) >= 24
            }
            row(full) to hasMore
        } else {
            throw IllegalArgumentException("Unsupported SIMKL list destination.")
        }
    } }
    suspend fun inputs(): List<InputTarget> = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(TvInputManager::class.java)
        val inputs = manager?.tvInputList.orEmpty().filter { it.isPassthroughInput && !it.isHidden(context) }
        val parents = inputs.mapNotNull { it.parentId }.toSet()
        val targets = inputs.filter { it.id !in parents }.map {
            InputTarget(it.id, (it.loadCustomLabel(context)?.takeIf { s -> s.isNotBlank() } ?: it.loadLabel(context)).toString(),
                Intent(Intent.ACTION_VIEW).setDataAndType(TvContract.buildChannelUriForPassthroughInput(it.id), TvContract.Channels.CONTENT_ITEM_TYPE))
        }.sortedBy { it.title }.toMutableList()
        val liveTv = context.getString(R.string.live_tv_package)
        if (liveTv.isNotBlank()) appIntent(liveTv)?.let { targets.add(InputTarget("live-tv", "Live TV", it)) }
        targets
    }
    suspend fun appIntent(pkg: String): Intent? = withContext(Dispatchers.IO) {
        (context.packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: context.packageManager.getLaunchIntentForPackage(pkg))?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    val media = MatrixMediaRouter(context, prefs) { type, id, reference ->
        if (reference.isNotBlank()) simklGate.withLock { simkl.imdb(reference) }
        else if (id.startsWith("tmdb:")) search.imdbId(type, id.removePrefix("tmdb:"))
        else ""
    }
    suspend fun publishedChannelCounts(): Map<String, Int>? = withContext(Dispatchers.IO) {
        TvFeed.publishedCounts(context)
    }

    fun liveTvPlaybackFor(card: MediaCard): Triple<List<com.matrix.launcher.core.IptvPlaylist.Channel>, Int, Map<String, String>>? {
        if (card.source != "matrix-iptv") return null
        val (queue, sourceNames) = homeLiveTvByLink[card.link] ?: return null
        val index = queue.indexOfFirst { it.streamUrl == card.link }
        return if (index >= 0) Triple(queue, index, sourceNames) else null
    }

    private fun appendLiveTvRows(result: TvFeed.Result) {
        val (favChannels, hdChannels, sourceNames) = iptv.loadCachedHomeRows(12)
        val byLink = HashMap<String, Pair<List<com.matrix.launcher.core.IptvPlaylist.Channel>, Map<String, String>>>()
        val epg = iptv.currentEpg()
        val nowMs = System.currentTimeMillis()
        fun buildRow(key: String, title: String, channels: List<com.matrix.launcher.core.IptvPlaylist.Channel>): TvFeed.Row {
            val row = TvFeed.Row(title, key)
            for (ch in channels) {
                byLink.putIfAbsent(ch.streamUrl, channels to sourceNames)
                val item = TvFeed.Item()
                item.pkg = "matrix-iptv"
                item.title = ch.displayName
                item.poster = ch.logoUrl
                item.backdrop = ch.logoUrl
                item.intent = ch.streamUrl
                item.mediaType = "LIVE"
                val srcName = sourceNames[ch.sourceId].orEmpty()
                val nowProg = com.matrix.launcher.core.IptvEpg.lookup(epg, ch, nowMs)?.now
                item.metadata = listOfNotNull(
                    ch.qualityLabel.takeIf { it.isNotBlank() },
                    ch.group.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                item.summary = nowProg?.title?.takeIf { it.isNotBlank() }
                    ?: if (srcName.isNotBlank()) "Live · $srcName" else "Live TV"
                item.portrait = false
                row.items.add(item)
            }
            return row
        }
        if (favChannels.isNotEmpty()) {
            result.rows.add(buildRow(MatrixPrefs.LIVE_TV_FAVORITES_ROW, "Live TV · Favorites", favChannels))
        }
        if (hdChannels.isNotEmpty()) {
            result.rows.add(buildRow(MatrixPrefs.LIVE_TV_HD_ROW, "Live TV · Featured HD", hdChannels))
        }
        homeLiveTvByLink = byLink
    }

    suspend fun mediaIntent(card: MediaCard): Intent = media.intent(card)
    fun clear() { settingsState.unregister(); artwork.clear() }
}

internal fun filterApps(apps: List<LaunchApp>, query: String): List<LaunchApp> {
    val clean = query.trim()
    if (clean.isBlank()) return emptyList()
    return apps.filter { it.title.contains(clean, ignoreCase = true) }
        .sortedWith(
            compareByDescending<LaunchApp> { it.title.equals(clean, ignoreCase = true) }
                .thenByDescending { it.title.startsWith(clean, ignoreCase = true) }
                .thenBy { it.title.lowercase() }
        )
}
