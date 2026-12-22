package com.matrix.launcher

import com.matrix.launcher.core.SimklCachePolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.ExecutionException

class SimklCustomListsTest {
    @Test fun listFetchSucceedsEvenWhenIndexFails() {
        val dir = Files.createTempDirectory("simkl-list-fallback").toFile()
        try {
            val prefs = mapBackedPrefs().apply {
                edit().putString("user_id", "999").apply()
            }
            val client = SimklClient(prefs, mapBackedPrefs(), dir) { path, _, _ ->
                when {
                    path == "/sync/activities" -> JSONObject("""{"all":"2026-12-22T00:00:00Z","custom_lists":{"all":"2026-12-22T00:00:00Z"}}""")
                    path.startsWith("/lists/user/") -> throw SimklClient.ApiException("http_500")
                    path.startsWith("/lists/42?") -> JSONObject("""{"id":42,"name":"Sci-Fi","media_type":"movies","items":[]}""")
                    else -> throw AssertionError("Unexpected path: $path")
                }
            }
            val opened = client.list("42", 1)
            assertEquals("Sci-Fi", opened.getString("name"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun emptyCachedUserIdRefetchesUsersSettingsAndUsesLimit500() {
        val dir = Files.createTempDirectory("simkl-user-id").toFile()
        val paths = mutableListOf<String>()
        try {
            val prefs = mapBackedPrefs().apply {
                edit().putString("user_id", "").apply()
            }
            val client = SimklClient(prefs, mapBackedPrefs(), dir) { path, _, _ ->
                paths.add(path)
                when {
                    path == "/sync/activities" -> JSONObject("""{"all":"2026-12-22T00:00:00Z"}""")
                    path == "/users/settings" -> JSONObject("""{"account":{"id":12345},"user":{"name":"Alex"}}""")
                    path.startsWith("/lists/user/12345?") -> {
                        assertTrue(path.contains("limit=500"))
                        assertTrue(path.contains("followed=true"))
                        assertTrue(path.contains("collaborants=true"))
                        JSONObject("""{"lists":[]}""")
                    }
                    else -> throw AssertionError("Unexpected path: $path")
                }
            }
            client.index()
            assertTrue(paths.contains("/users/settings"))
            assertEquals("12345", prefs.getString("user_id", ""))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun refreshListsOnNextReadForcesFreshIndex() {
        val dir = Files.createTempDirectory("simkl-refresh-lists").toFile()
        var indexCalls = 0
        try {
            val prefs = mapBackedPrefs().apply {
                edit().putString("user_id", "777").apply()
            }
            val client = SimklClient(prefs, mapBackedPrefs(), dir) { path, _, _ ->
                when {
                    path == "/sync/activities" -> JSONObject("""{"all":"t1","custom_lists":{"all":"t1"}}""")
                    path.startsWith("/lists/user/777?") -> {
                        indexCalls++
                        JSONObject().put("lists", JSONArray().put(JSONObject().put("id", 10 + indexCalls).put("name", "List $indexCalls")))
                    }
                    else -> throw AssertionError("Unexpected path: $path")
                }
            }
            assertEquals(11, client.index().getJSONArray("lists").getJSONObject(0).getInt("id"))
            assertEquals(1, indexCalls)
            assertEquals(11, client.index().getJSONArray("lists").getJSONObject(0).getInt("id"))
            assertEquals(1, indexCalls)

            client.refreshListsOnNextRead()
            assertEquals(12, client.index().getJSONArray("lists").getJSONObject(0).getInt("id"))
            assertEquals(2, indexCalls)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun listStampHandlesNullIndexSafely() {
        val activity = JSONObject("""{"all":"t0","custom_lists":{"all":"t1"}}""")
        assertEquals("{\"all\":\"t1\"}", SimklCachePolicy.listStamp(activity, null, "42"))
    }

    @Test fun friendlySimklListErrorExplainsPlanAuthAndApiErrors() {
        assertTrue(friendlySimklListError(SimklClient.ApiException("premium_only")).contains("PRO or VIP"))
        assertTrue(friendlySimklListError(ExecutionException(SimklClient.ApiException("premium_only"))).contains("PRO or VIP"))
        assertTrue(friendlySimklListError(SimklClient.ApiException("oauth2_token_required")).contains("AUTH V2"))
        assertTrue(friendlySimklListError(SimklClient.ApiException("private_list")).contains("private"))
        assertTrue(friendlySimklListError(SimklClient.ApiException("rate_limit")).contains("limit"))
        assertEquals("Custom lists require Simkl PRO/VIP", friendlySimklHomeStatus(ExecutionException(SimklClient.ApiException("premium_only"))))
    }
}
