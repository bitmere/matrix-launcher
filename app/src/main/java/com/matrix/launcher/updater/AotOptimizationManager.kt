package com.matrix.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

internal object AotOptimizationManager {
    private val compilation = Mutex()
    private val pending = mutableSetOf<String>()
    private val keyPairLock = Any()
    private val STATUS_REGEX = Regex("""\[status=([a-zA-Z0-9_-]+)\]""")
    val TRACKED_PACKAGES = mapOf(
        "com.matrix.launcher" to "Matrix Launcher",
        "com.stremio.one" to "Stremio",
        "com.nuvio.tv" to "Nuvio"
    )
    private val selfCompileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
        Log.w("MatrixAot", "Background self AOT compile failed", error)
    })

    @JvmStatic
    fun scheduleSelfCompileAsync(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        selfCompileScope.launch {
            compileSelfIfNeeded(app, force)
        }
    }

    /** Auto-compiles Matrix Launcher to AOT speed mode once per updated version when local ADB is authorized. */
    suspend fun compileSelfIfNeeded(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        val pkg = context.packageName
        if (pkg !in TRACKED_PACKAGES) return@withContext
        val prefs = context.getSharedPreferences(MatrixPrefs.FILE, Context.MODE_PRIVATE)
        val versionCode = runCatching {
            val info = context.packageManager.getPackageInfo(pkg, 0)
            if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(-1L)
        if (!force && versionCode > 0L && prefs.getLong(MatrixPrefs.AOT_SELF_LAST_VERSION, -1L) == versionCode) {
            return@withContext
        }
        val status = checkStatus(context, pkg)
        if (status == "speed" || status == "speed-profile") {
            if (versionCode > 0L) prefs.edit().putLong(MatrixPrefs.AOT_SELF_LAST_VERSION, versionCode).apply()
            return@withContext
        }
        if (status == "unauthorized / offline") return@withContext
        val result = compilePackage(context, pkg)
        if (result.isSuccess && (result.getOrNull()?.contains("Success") == true || result.getOrNull()?.isBlank() == true)) {
            if (versionCode > 0L) prefs.edit().putLong(MatrixPrefs.AOT_SELF_LAST_VERSION, versionCode).apply()
            Log.i("MatrixAot", "Auto-compiled $pkg (v$versionCode) to AOT speed mode")
        }
    }

    private fun getKeyPair(context: Context): AdbKeyPair = synchronized(keyPairLock) {
        val priv = File(context.filesDir, "matrix_adbkey")
        val pub = File(context.filesDir, "matrix_adbkey.pub")
        if (!priv.exists() || !pub.exists()) {
            AdbKeyPair.generate(priv, pub)
        }
        AdbKeyPair.read(priv, pub)
    }

    suspend fun runShell(context: Context, command: String, port: Int = 5555): Result<String> = withContext(Dispatchers.IO) {
        try {
            val keyPair = getKeyPair(context)
            Dadb.create("127.0.0.1", port, keyPair).use { dadb ->
                val response = dadb.shell(command)
                Result.success(response.allOutput.trim())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun compilePackage(context: Context, packageName: String): Result<String> {
        require(packageName in TRACKED_PACKAGES)
        if (!synchronized(pending) { pending.add(packageName) }) {
            return Result.failure(IllegalStateException("This app is already queued for optimization."))
        }
        return try {
            compilation.withLock { runShell(context, "cmd package compile -m speed -f $packageName") }
        } finally {
            synchronized(pending) { pending.remove(packageName) }
        }
    }

    internal fun parseDexoptStatus(output: String): String =
        STATUS_REGEX.find(output)?.groupValues?.get(1) ?: "unknown"

    internal fun isTrackedPackage(packageName: String?): Boolean =
        packageName != null && packageName in TRACKED_PACKAGES

    suspend fun checkStatus(context: Context, packageName: String): String = withContext(Dispatchers.IO) {
        val res = runShell(context, "dumpsys package $packageName")
        val output = res.getOrNull() ?: return@withContext "unauthorized / offline"
        parseDexoptStatus(output)
    }

    suspend fun compileAllTracked(context: Context): Map<String, String> = withContext(Dispatchers.IO) {
        val map = mutableMapOf<String, String>()
        for ((pkg, label) in TRACKED_PACKAGES) {
            val installed = try {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
            if (installed) {
                val res = compilePackage(context, pkg)
                if (res.isSuccess && (res.getOrNull()?.contains("Success") == true || res.getOrNull()?.isBlank() == true)) {
                    map[label] = "Success (speed)"
                } else {
                    map[label] = res.exceptionOrNull()?.message ?: res.getOrDefault("Error")
                }
            } else {
                map[label] = "Not installed"
            }
        }
        map
    }
}

/**
 * Automatically catches Stremio and Nuvio app updates and compiles them to AOT speed in the background.
 */
class AotPackageUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_PACKAGE_REPLACED || intent.action == Intent.ACTION_PACKAGE_ADDED) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (AotOptimizationManager.isTrackedPackage(pkg)) {
                val pending = goAsync()
                val handler = CoroutineExceptionHandler { _, error ->
                    Log.w("MatrixAot", "Background AOT compile failed for $pkg", error)
                }
                // Finish the broadcast immediately. A speed compile routinely outlives the
                // goAsync() timeout and would otherwise ANR or kill the launcher process.
                CoroutineScope(SupervisorJob() + Dispatchers.IO + handler).launch {
                    AotOptimizationManager.compilePackage(context.applicationContext, pkg)
                }
                pending.finish()
            }
        }
    }
}
