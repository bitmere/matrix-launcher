package com.matrix.launcher

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "v2.7.6"
internal const val TEST_RELEASE_DOWNLOAD = "https://github.com/$UPDATE_REPO/releases/download/$TAG"

class UpdateCheckTest {
    private fun asset(name: String, size: Number, digest: Any? = null) = JSONObject()
        .put("name", name).put("size", size).put("state", "uploaded")
        .put("browser_download_url", "$TEST_RELEASE_DOWNLOAD/$name")
        .apply { if (digest != null) put("digest", digest) }

    private fun document() = document(body = "Reviewed notes\n\nAndroid-Version-Code: 155")

    private fun document(body: String, sidecar: Boolean = true, digest: Any? = null) = JSONObject()
        .put("tag_name", TAG).put("name", "Matrix Launcher $TAG")
        .put("html_url", "https://github.com/$UPDATE_REPO/releases/tag/$TAG")
        .put("draft", false).put("prerelease", false)
        .put("body", body)
        .put("assets", JSONArray().put(asset(UPDATE_APK, 3, digest))
            .apply { if (sidecar) put(asset(UPDATE_CHECKSUM, CHECKSUM_BYTES)) })

    @Test fun parsesStableRelease() {
        assertEquals(
            LatestRelease("2.7.6", 155, "$TEST_RELEASE_DOWNLOAD/$UPDATE_APK", 3,
                "$TEST_RELEASE_DOWNLOAD/$UPDATE_CHECKSUM", "Reviewed notes", ""),
            UpdateCheck.parseRelease(document().toString())
        )
    }

    @Test fun parsesDigestAndOptionalSidecarIndependently() {
        val hash = "a".repeat(64)
        val body = "Reviewed notes\nSHA-256: ${"b".repeat(64)}\nAndroid-Version-Code: 155"
        for (hasDigest in listOf(false, true)) {
            for (hasSidecar in listOf(false, true)) {
                val release = UpdateCheck.parseRelease(
                    document(body, hasSidecar, if (hasDigest) "sha256:$hash" else null).toString())
                assertEquals(if (hasDigest) hash else "", release.sha256)
                assertEquals(if (hasSidecar) "$TEST_RELEASE_DOWNLOAD/$UPDATE_CHECKSUM" else "", release.checksumUrl)
                assertEquals(body.substringBeforeLast("\n"), release.notes)
            }
        }
    }

    @Test fun rejectsMalformedDigestsEvenWithSidecar() {
        val hash = "a".repeat(64)
        for (digest in listOf(hash, "sha256:${hash.uppercase()}", "sha256:${hash.dropLast(1)}",
            "sha256:$hash ", "sha256:${hash}junk", 123, JSONObject.NULL)) {
            assertThrows(org.json.JSONException::class.java) {
                UpdateCheck.parseRelease(document("Notes\nAndroid-Version-Code: 155", digest = digest).toString())
            }
        }
    }

    @Test fun notesHashLinesAreInertDisplayText() {
        val line = "SHA-256: ${"a".repeat(64)}"
        for (notes in listOf("$line\n$line", "$line\nMore notes", line.uppercase(),
            "$line \nMore notes", "$line ", " $line", "SHA-256:", line.dropLast(1))) {
            val release = UpdateCheck.parseRelease(document("$notes\nAndroid-Version-Code: 155").toString())
            assertEquals("", release.sha256)
            assertEquals(notes, release.notes)
        }
    }

    @Test fun rejectsWrongSidecarSizeEvenWithDigest() {
        val assets = JSONArray().put(asset(UPDATE_APK, 3, "sha256:${"a".repeat(64)}"))
            .put(asset(UPDATE_CHECKSUM, CHECKSUM_BYTES - 1))
        assertThrows(java.io.IOException::class.java) {
            UpdateCheck.parseRelease(document().put("assets", assets).toString())
        }
    }

    @Test fun rejectsInvalidReleaseMetadata() {
        val invalid = listOf(
            document().put("draft", true),
            document().put("prerelease", true),
            document().put("tag_name", "v2.7.6-beta.1"),
            document().put("html_url", "https://example.invalid/releases/tag/$TAG"),
            document().put("body", "No trailer"),
            document().put("body", "Android-Version-Code: 155\nAndroid-Version-Code: 155"),
            document().put("body", "Android-Version-Code: abc"),
            document().put("body", "Android-Version-Code: 155\nMore notes")
        )
        for (release in invalid) {
            assertThrows(org.json.JSONException::class.java) { UpdateCheck.parseRelease(release.toString()) }
        }
    }

    @Test fun rejectsMissingDuplicateOrInvalidAssets() {
        fun checksum() = asset(UPDATE_CHECKSUM, CHECKSUM_BYTES)
        val apk = asset(UPDATE_APK, 3)
        val invalid = listOf(
            JSONArray().put(checksum()),
            JSONArray().put(apk).put(apk).put(checksum()),
            JSONArray().put(asset(UPDATE_APK, 3).put("browser_download_url", "https://example.invalid/$UPDATE_APK")).put(checksum()),
            JSONArray().put(asset(UPDATE_APK, 3).put("state", "starter")).put(checksum()),
            JSONArray().put(asset(UPDATE_APK, 0)).put(checksum()),
            JSONArray().put(asset(UPDATE_APK, ApkDownload.MAX_APK_BYTES + 1)).put(checksum()),
            JSONArray().put(apk).put(asset(UPDATE_CHECKSUM, CHECKSUM_BYTES - 1)),
            JSONArray().put(apk).put(asset(UPDATE_CHECKSUM, CHECKSUM_BYTES + 1))
        )
        for (assets in invalid) {
            assertThrows(java.io.IOException::class.java) {
                UpdateCheck.parseRelease(document().put("assets", assets).toString())
            }
        }
    }

    @Test fun comparesVersionCodes() {
        assertTrue(UpdateCheck.isNewer(155, 154))
        assertFalse(UpdateCheck.isNewer(155, 155))
        assertFalse(UpdateCheck.isNewer(155, 156))
        assertTrue(UpdateCheck.isNewer(Long.MAX_VALUE, Int.MAX_VALUE.toLong()))
    }

    private class Connection(private val status: Int, private val body: String) :
        HttpURLConnection(URL(UPDATE_LATEST_URL)) {
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
    }

    @Test fun checkMapsStatusAndClosesConnection() = runBlocking {
        suspend fun check(status: Int, installed: Long): UpdateCheckResult {
            val connection = Connection(status, document().toString())
            val result = UpdateCheck.check(installed) { url ->
                assertEquals(UPDATE_LATEST_URL, url)
                connection
            }
            assertTrue(connection.closed)
            return result
        }
        assertTrue(check(200, 154) is UpdateCheckResult.Available)
        assertEquals(UpdateCheckResult.UpToDate, check(200, 155))
        for ((status, text) in listOf(403 to "rate-limited", 429 to "rate-limited", 404 to "unavailable", 500 to "HTTP 500")) {
            assertTrue((check(status, 154) as UpdateCheckResult.Error).message.contains(text))
        }
    }

    @Test fun checkOffersDigestReleaseWithoutChecksumFetch() = runBlocking {
        val hash = "a".repeat(64)
        val body = "Reviewed notes\n\nSHA-256: $hash\nAndroid-Version-Code: 155"
        val connection = Connection(200, document(body, sidecar = false, digest = "sha256:$hash").toString())
        val result = UpdateCheck.check(154) { url ->
            assertEquals(UPDATE_LATEST_URL, url)
            connection
        }
        val release = (result as UpdateCheckResult.Available).release
        assertEquals(hash, release.sha256)
        assertEquals("", release.checksumUrl)
        assertTrue(connection.closed)
    }

    @Test fun checkOffersSidecarFallbackRelease() = runBlocking {
        val connection = Connection(200, document().toString())
        val result = UpdateCheck.check(154) { connection }
        val release = (result as UpdateCheckResult.Available).release
        assertEquals("", release.sha256)
        assertEquals("$TEST_RELEASE_DOWNLOAD/$UPDATE_CHECKSUM", release.checksumUrl)
    }

    @Test fun checkRejectsMalformedDigest() = runBlocking {
        val hash = "a".repeat(64)
        val body = "Reviewed notes\n\nSHA-256: ${hash.uppercase()}\nAndroid-Version-Code: 155"
        val connection = Connection(200, document(body, digest = "sha256:${hash.uppercase()}").toString())
        val result = UpdateCheck.check(154) { connection }
        assertTrue((result as UpdateCheckResult.Error).message.contains("malformed"))
    }
}
