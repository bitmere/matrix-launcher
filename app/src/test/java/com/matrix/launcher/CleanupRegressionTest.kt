package com.matrix.launcher

import android.content.SharedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files

class CleanupRegressionTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun aiProviderErrorAndGeminiPartHelpers() {
        assertTrue(isTerminalHttpError(401))
        assertTrue(isTerminalHttpError(402))
        assertTrue(isTerminalHttpError(403))
        assertTrue(isTerminalHttpError(429))
        assertFalse(isTerminalHttpError(500))
        assertFalse(isTerminalHttpError(400))

        assertEquals("quota exceeded", extractApiError("""{"error":{"message":"quota exceeded"}}"""))
        assertEquals(120, extractApiError("x".repeat(500)).length)

        val parts = JSONArray()
            .put(JSONObject().put("thought", true).put("text", "internal reasoning"))
            .put(JSONObject().put("thought", false).put("text", "final answer"))
        assertEquals("final answer", extractGeminiPartsText(parts, "fallback"))
        assertEquals("fallback", extractGeminiPartsText(null, "fallback"))
    }

    @Test fun aotOptimizationHelpersFilterPackagesAndParseStatus() {
        assertTrue(AotOptimizationManager.isTrackedPackage("com.matrix.launcher"))
        assertTrue(AotOptimizationManager.isTrackedPackage("com.stremio.one"))
        assertTrue(AotOptimizationManager.isTrackedPackage("com.nuvio.tv"))
        assertFalse(AotOptimizationManager.isTrackedPackage("com.example.other"))
        assertFalse(AotOptimizationManager.isTrackedPackage(null))

        assertEquals("speed", AotOptimizationManager.parseDexoptStatus("[status=speed] [reason=bg-dexopt]"))
        assertEquals("verify", AotOptimizationManager.parseDexoptStatus("arm64: [status=verify]"))
        assertEquals("unknown", AotOptimizationManager.parseDexoptStatus("no status field"))
    }

    @Test fun backupFilesPruneOverflowBeyondMaxFilesOnSave() {
        val store = MatrixBackupFiles(null, temporary.root)
        val payload = MatrixBackup.encode(mapOf("list_columns" to 5), null)
        val created = (0 until MatrixBackupFiles.MAX_FILES + 4).map { index ->
            store.save(payload).also { file ->
                file.setLastModified(1_700_000_000_000L + index * 2_000L)
            }
        }
        val dir = File(temporary.root, "backups")
        val remaining = dir.listFiles { file -> file.isFile && file.extension == "json" }.orEmpty()
        assertEquals(MatrixBackupFiles.MAX_FILES, remaining.size)
        assertTrue(created.last().exists())
        assertFalse(created.first().exists())
    }

    @Test fun updateCheckControllerKeepsCachedApkOnDisposeAndReturnsAvailableOnUserCancel() = runBlocking {
        val cachedApk = Files.createTempFile("cached-verified", ".apk").toFile()
        val release = LatestRelease(
            "3.1.0", 210, "$TEST_RELEASE_DOWNLOAD/$UPDATE_APK", 3,
            "$TEST_RELEASE_DOWNLOAD/$UPDATE_CHECKSUM", "", ""
        )
        val started = CompletableDeferred<Unit>()
        val backend = object : UpdateBackend {
            override val installedName = "3.0.5"
            override fun canInstall() = true
            override fun openSettings() = true
            override suspend fun check() = UpdateCheckResult.Available(release)
            override suspend fun download(release: LatestRelease, progress: (Long, Long?) -> Unit): File {
                started.complete(Unit)
                delay(10_000)
                return cachedApk
            }
            override fun install(file: File, release: LatestRelease, operation: String) =
                InstallOutcome.Error("unused")
        }
        val scope = CoroutineScope(coroutineContext + Job())
        val controller = UpdateCheckController(null, scope, backend)
        try {
            controller.check()
            repeat(3) { scope.coroutineContext[Job]!!.children.toList().joinAll() }
            assertTrue(controller.uiState is UpdateUiState.Available)

            controller.download()
            started.await()
            controller.cancelDownload()
            repeat(3) { scope.coroutineContext[Job]!!.children.toList().joinAll() }
            assertTrue(controller.uiState is UpdateUiState.Available)
            assertTrue(cachedApk.exists())
        } finally {
            controller.dispose()
            scope.cancel()
            cachedApk.delete()
        }
    }

    @Test fun updateCheckDoesNotWriteStateAfterDispose() = runBlocking {
        val release = LatestRelease(
            "3.1.0", 210, "$TEST_RELEASE_DOWNLOAD/$UPDATE_APK", 3,
            "$TEST_RELEASE_DOWNLOAD/$UPDATE_CHECKSUM", "", ""
        )
        val started = CompletableDeferred<Unit>()
        val releaseCheck = CompletableDeferred<Unit>()
        val backend = object : UpdateBackend {
            override val installedName = "3.0.5"
            override fun canInstall() = true
            override fun openSettings() = true
            override suspend fun check(): UpdateCheckResult {
                started.complete(Unit)
                releaseCheck.await()
                return UpdateCheckResult.Available(release)
            }
            override suspend fun download(release: LatestRelease, progress: (Long, Long?) -> Unit): File =
                error("unused")
            override fun install(file: File, release: LatestRelease, operation: String) =
                InstallOutcome.Error("unused")
        }
        val scope = CoroutineScope(coroutineContext + Job())
        val controller = UpdateCheckController(null, scope, backend)
        try {
            controller.check()
            started.await()
            controller.dispose()
            releaseCheck.complete(Unit)
            repeat(3) { scope.coroutineContext[Job]!!.children.toList().joinAll() }
            assertTrue(controller.uiState is UpdateUiState.Checking)
        } finally {
            releaseCheck.complete(Unit)
            controller.dispose()
            scope.cancel()
        }
    }

    @Test fun settingsStateUnregisterStopsNotifications() {
        var registered: SharedPreferences.OnSharedPreferenceChangeListener? = null
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "registerOnSharedPreferenceChangeListener" -> {
                    registered = args!![0] as SharedPreferences.OnSharedPreferenceChangeListener
                    null
                }
                "unregisterOnSharedPreferenceChangeListener" -> {
                    if (registered === args!![0]) registered = null
                    null
                }
                else -> error("Unexpected call: ${method.name}")
            }
        } as SharedPreferences

        val state = MatrixSettingsState(prefs)
        assertEquals(0L, state.snapshot.value.revision)
        registered!!.onSharedPreferenceChanged(prefs, "list_columns")
        assertEquals(1L, state.snapshot.value.revision)
        state.unregister()
        assertEquals(null, registered)
    }

    @Test fun simklDefaultSectionsRemainStable() {
        assertEquals(
            listOf("shows:watching", "movies:plantowatch", "shows:plantowatch", "anime:watching"),
            SimklClient.DEFAULT_SECTIONS
        )
    }
}
