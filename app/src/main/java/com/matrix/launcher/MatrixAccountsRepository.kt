package com.matrix.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class SimklListChoice(val id: String, val title: String, val count: Int)

/** One client and lock shared with Search: auth, quota and cache state cannot diverge.
 * The SIMKL lock (D-03) is separate from Home's lock — a sign-in poll or list
 * read must not stall Home load. Lock order stays home -> SIMKL -> client monitor. */
internal class MatrixAccountsRepository(private val client: SimklClient, private val simklGate: Mutex) {
    val connected get() = client.connected()
    val name get() = client.name()
    val clientId get() = client.clientId()
    suspend fun saveClientId(value: String) = withContext(Dispatchers.IO) { simklGate.withLock { client.clientId(value.trim()) } }
    fun usage() = client.usageSummary()
    suspend fun begin(): SimklClient.Pin = withContext(Dispatchers.IO) { simklGate.withLock { client.begin() } }
    suspend fun poll(pin: SimklClient.Pin, active: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        simklGate.withLock { client.poll(pin, active) }
    }
    suspend fun disconnect() = withContext(Dispatchers.IO) { simklGate.withLock { client.disconnect() } }
    suspend fun lists(forceRefresh: Boolean = false): List<SimklListChoice> = withContext(Dispatchers.IO) { simklGate.withLock {
        if (forceRefresh) client.refreshListsOnNextRead()
        val array = client.index().optJSONArray("lists") ?: return@withLock emptyList()
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id", "").trim()
                if (id.isEmpty() || !id.all(Char::isDigit)) continue
                val title = item.optString("name", "Untitled").trim().ifEmpty { "Untitled" }
                val count = item.optJSONObject("counts")?.optInt("items", 0) ?: 0
                add(SimklListChoice(id, title, count))
            }
        }
    } }
    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) { simklGate.withLock {
        try {
            if (!client.connected()) return@withLock Result.failure(IllegalStateException("SIMKL is not connected. Connect via QR code first."))
            val userName = client.name().ifBlank { "Connected user" }
            val index = client.index()
            val listCount = index.optJSONArray("lists")?.length() ?: 0
            Result.success("Success: Connected to SIMKL as $userName ($listCount custom lists available)")
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val detail = friendlySimklListError(e)
            Result.failure(Exception("SIMKL test failed: $detail"))
        }
    } }
}

/** Maps SIMKL custom list API error codes into clear, actionable TV copy. */
internal fun friendlySimklListError(error: Throwable): String {
    val code = when (error) {
        is SimklClient.ApiException -> error.code.trim().lowercase()
        is java.util.concurrent.ExecutionException -> (error.cause as? SimklClient.ApiException)?.code?.trim()?.lowercase().orEmpty()
        else -> ""
    }
    return when {
        code == "premium_only" ->
            "SIMKL Custom Lists require a Simkl PRO or VIP account. Library rows (Watching, Plan to watch, Completed) still work on Free."
        code == "oauth2_token_required" ->
            "SIMKL Custom Lists require AUTH V2. Disconnect and reconnect with a V2 Client ID."
        code == "user_token_required" || code == "expired_token" || code == "invalid_token" || code == "invalid_grant" ->
            "SIMKL sign-in expired or missing. Disconnect and reconnect in Settings → Integrations → SIMKL."
        code == "private_list" ->
            "This SIMKL list is private and only visible to its owner or collaborators."
        code == "rate_limit" || code == "user_limit_exceeded" || code == "app_limit_exceeded" ->
            "SIMKL daily request limit reached. Try again later; cached lists remain available."
        code == "http_400" || code == "list_error" ->
            "This SIMKL list cannot be loaded via the API (for example, auto lists set to random order)."
        code == "http_404" || code == "url_failed" ->
            "SIMKL list not found. Check the numeric list ID and try again."
        code.startsWith("http_5") || code == "connection_unavailable" ->
            "SIMKL is temporarily unavailable ($code). Try again in a moment."
        code.isNotEmpty() ->
            "SIMKL returned \"$code\". Check account access in Settings → Integrations → SIMKL."
        else ->
            "Lists unavailable. Check your network and SIMKL connection."
    }
}

internal fun friendlySimklHomeStatus(error: Throwable): String {
    val code = when (error) {
        is SimklClient.ApiException -> error.code.trim().lowercase()
        is java.util.concurrent.ExecutionException -> (error.cause as? SimklClient.ApiException)?.code?.trim()?.lowercase().orEmpty()
        else -> ""
    }
    return when (code) {
        "premium_only" -> "Custom lists require Simkl PRO/VIP"
        "oauth2_token_required" -> "Custom lists require AUTH V2 reconnect"
        "user_token_required", "expired_token", "invalid_token" -> "Reconnect SIMKL in Settings"
        "rate_limit", "user_limit_exceeded", "app_limit_exceeded" -> "Daily quota reached"
        else -> "Some lists could not be refreshed"
    }
}
