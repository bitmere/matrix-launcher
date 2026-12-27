package com.matrix.launcher

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Disk/network operations never run in composition or on the main thread. */
internal class MatrixWallpaperRepository(context: Context, private val prefs: SharedPreferences) {
    private val store by lazy { PersonalWallpapers(context.applicationContext, prefs) }
    companion object {
        private val gate = Mutex()
        private val refreshGate = Mutex()
    }
    suspend fun current(next: Boolean = false) = withContext(Dispatchers.IO) { gate.withLock { store.current(next)?.absolutePath } }
    data class Selection(val path: String, val stamp: String?)

    /** Resolve the selection and its fast identity before returning to the UI. */
    suspend fun currentSelection(): Selection? = withContext(Dispatchers.IO) {
        gate.withLock {
            store.current(false)?.let { file ->
                Selection(file.absolutePath, if (file.isFile) "${file.length()}:${file.lastModified()}" else null)
            }
        }
    }

    /** Polling is cheap in retained memory; byte identity detects same-path rewrites, even with equal mtime/length. */
    suspend fun contentIdentity(path: String?): String? = withContext(Dispatchers.IO) {
        if (path == null) return@withContext null
        try {
            val job = currentCoroutineContext()
            ApkDownload.sha256Hex(java.io.File(path)) { job.ensureActive() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: java.io.IOException) { null }
    }
    suspend fun import(uris: List<Uri>) = withContext(Dispatchers.IO) {
        gate.withLock { store.initialize() }
        val job = currentCoroutineContext()
        val staged = store.stageImports(uris) { job.isActive }
        try {
            job.ensureActive()
            gate.withLock { store.finishImports(staged) }
        } finally {
            staged.forEach { it.delete() }
        }
    }
    suspend fun collection(): List<java.io.File> = withContext(Dispatchers.IO) { gate.withLock { store.collection() } }
    suspend fun select(path: String): Boolean = withContext(Dispatchers.IO) { gate.withLock { store.select(path) } }
    suspend fun credits(): List<WallpaperCredit> = withContext(Dispatchers.IO) { gate.withLock { store.initialize(); CommonsWallpapers.credits(store.downloaded) } }
    suspend fun importImageUrl(rawUrl: String): String = withContext(Dispatchers.IO) {
        val dir = gate.withLock { store.initialize(); store.local }
        val job = currentCoroutineContext()
        CustomWallpapers.downloadSingleImage(dir, rawUrl, prefs, setCurrent = true) { job.isActive }
            .also { prefs.edit { putString(MatrixPrefs.WALLPAPER_CUSTOM_STATUS, it) } }
    }
    suspend fun importRssFeed(rssUrl: String): String = withContext(Dispatchers.IO) {
        val dir = gate.withLock { store.initialize(); store.local }
        val job = currentCoroutineContext()
        CustomWallpapers.downloadRssFeed(dir, rssUrl, prefs) { job.isActive }
            .also { prefs.edit { putString(MatrixPrefs.WALLPAPER_CUSTOM_STATUS, it) } }
    }
    suspend fun downloadFromApi(provider: String, apiKey: String, query: String): String = withContext(Dispatchers.IO) {
        val dir = gate.withLock { store.initialize(); store.local }
        val job = currentCoroutineContext()
        CustomWallpapers.downloadFromApi(dir, provider, apiKey, query, prefs) { job.isActive }
            .also { prefs.edit { putString(MatrixPrefs.WALLPAPER_CUSTOM_STATUS, it) } }
    }
    suspend fun refresh(force: Boolean): String? = withContext(Dispatchers.IO) {
        if (!refreshGate.tryLock()) return@withContext "A Commons download is already running. Saved images still rotate offline."
        try {
            val downloadDir = gate.withLock {
                store.initialize()
                val now = System.currentTimeMillis()
                val elapsed = now - prefs.getLong("commons_attempt", 0)
                if (!force && (!prefs.getBoolean("commons_enabled", false) || elapsed in 0 until 24L * 60 * 60 * 1000)) return@withLock null
                if (force && elapsed in 0 until 60_000L) return@withLock null to "Recently checked Commons. Try again in one minute; saved images still rotate offline."
                prefs.edit { putLong("commons_attempt", now) }
                store.downloaded to null
            } ?: return@withContext null
            val (dir, cooldownMessage) = downloadDir
            if (dir == null || cooldownMessage != null) return@withContext cooldownMessage
            val job = currentCoroutineContext()
            try {
                CommonsWallpapers.refresh(dir, prefs) { job.isActive }.also {
                    job.ensureActive()
                    prefs.edit { putString("commons_status", it) }
                }
            } finally {
                // Already-saved images still need bounded retention if the user
                // leaves mid-download. Serialize pruning with selection, not I/O.
                withContext(NonCancellable) {
                    gate.withLock {
                        CommonsWallpapers.trim(dir, prefs.getString("wallpaper_current", "").orEmpty())
                    }
                }
            }
        } finally { refreshGate.unlock() }
    }
}
