package com.matrix.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets

internal sealed class AiStreamResponse {
    /** Provider streamed SSE `data: {...}` events incrementally (already delivered via `onEvent`). */
    data class Streamed(val code: Int) : AiStreamResponse()
    /** Provider responded with a standard non-streaming JSON body. */
    data class JsonBody(val code: Int, val body: String) : AiStreamResponse()
    /** Provider returned a non-2xx HTTP error response. */
    data class Error(val code: Int, val body: String) : AiStreamResponse()
}

internal suspend fun MatrixAiClient.postProviderJson(endpoint: String, authHeader: String, body: JSONObject): Pair<Int, String> =
    runInterruptible(Dispatchers.IO) { postJson(endpoint, authHeader, body) }

internal suspend fun MatrixAiClient.postProviderStream(
    endpoint: String,
    authHeader: String,
    body: JSONObject,
    onEvent: (JSONObject) -> Unit,
): AiStreamResponse {
    val ctx = currentCoroutineContext()
    return runInterruptible(Dispatchers.IO) {
        postStream(endpoint, authHeader, body, onEvent = {
            ctx.ensureActive()
            onEvent(it)
        })
    }
}

private fun configureAiConnection(conn: HttpURLConnection, authHeader: String, acceptSse: Boolean) {
    conn.connectTimeout = 12000
    conn.readTimeout = 45000
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("Content-Type", "application/json")
    if (acceptSse) conn.setRequestProperty("Accept", "text/event-stream, application/json")
    if (authHeader.isNotBlank()) {
        if (authHeader.startsWith("x-goog-api-key:")) {
            conn.setRequestProperty("x-goog-api-key", authHeader.substringAfter(":").trim())
        } else {
            conn.setRequestProperty("Authorization", authHeader)
        }
    }
    conn.setRequestProperty("User-Agent", "MatrixLauncher (Android TV)")
}

/** HTTP transport for the AI client (P0/P1 split). [MatrixAiClient.postJson] was a private
 * member of MatrixAiClient; it is now an internal extension on MatrixAiClient (same body) so the
 * extracted provider workflows in MatrixAiProviders.kt can use it. */
internal fun MatrixAiClient.postJson(endpoint: String, authHeader: String, body: JSONObject,
    connect: (String) -> HttpURLConnection = { PersonalImages.connect(it, null, false, 12000, 30000) }
): Pair<Int, String> {
    val conn = connect(endpoint).apply {
        connectTimeout = 12000
        readTimeout = 30000
        requestMethod = "POST"
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        if (authHeader.isNotBlank()) {
            if (authHeader.startsWith("x-goog-api-key:")) {
                setRequestProperty("x-goog-api-key", authHeader.substringAfter(":").trim())
            } else {
                setRequestProperty("Authorization", authHeader)
            }
        }
        setRequestProperty("User-Agent", "MatrixLauncher (Android TV)")
    }
    return try {
        conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.use { BoundedInput.readText(it, 1024 * 1024) }.orEmpty()
        code to text
    } finally {
        conn.disconnect()
    }
}

/**
 * Bounded SSE streaming POST helper for OpenAI-compatible and Gemini `?alt=sse` endpoints.
 * Falls back transparently to [AiStreamResponse.JsonBody] when a server ignores `stream: true`
 * and returns a regular JSON payload instead of `text/event-stream`.
 */
internal fun MatrixAiClient.postStream(
    endpoint: String,
    authHeader: String,
    body: JSONObject,
    maxBytes: Int = 1024 * 1024,
    connect: (String) -> HttpURLConnection = { PersonalImages.connect(it, null, false, 12000, 45000) },
    onEvent: (JSONObject) -> Unit,
): AiStreamResponse {
    val conn = connect(endpoint).apply { configureAiConnection(this, authHeader, acceptSse = true) }
    return try {
        conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.use { BoundedInput.readText(it, maxBytes) }.orEmpty()
            return AiStreamResponse.Error(code, err)
        }
        val contentType = conn.contentType.orEmpty().lowercase()
        val stream = conn.inputStream ?: return AiStreamResponse.JsonBody(code, "")
        if (!contentType.contains("text/event-stream")) {
            val raw = stream.use { BoundedInput.readText(it, maxBytes) }
            // Some proxies omit text/event-stream header while still sending SSE `data:` lines.
            if (!raw.trimStart().startsWith("data:")) {
                return AiStreamResponse.JsonBody(code, raw)
            }
            parseSseText(raw, onEvent)
            return AiStreamResponse.Streamed(code)
        }
        stream.use { input ->
            val reader = BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8))
            var totalBytes = 0
            val dataBuffer = StringBuilder()
            fun flushData() {
                if (dataBuffer.isEmpty()) return
                val payload = dataBuffer.toString().trim()
                dataBuffer.setLength(0)
                if (payload.isEmpty() || payload == "[DONE]") return
                runCatching { JSONObject(payload) }.getOrNull()?.let(onEvent)
            }
            while (true) {
                if (Thread.currentThread().isInterrupted) {
                    conn.disconnect()
                    throw java.io.InterruptedIOException("AI stream cancelled")
                }
                val line = reader.readLine() ?: break
                totalBytes += line.length + 1
                if (totalBytes > maxBytes) throw java.io.IOException("Stream response exceeded size limit")
                if (line.isEmpty()) {
                    flushData()
                    continue
                }
                if (line.startsWith(":")) continue // SSE keep-alive comment
                if (line.startsWith("data:")) {
                    val value = line.substring(5).trimStart()
                    if (value == "[DONE]") {
                        dataBuffer.setLength(0)
                        break
                    }
                    if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                    dataBuffer.append(value)
                }
            }
            flushData()
        }
        AiStreamResponse.Streamed(code)
    } finally {
        conn.disconnect()
    }
}

internal fun parseSseText(raw: String, onEvent: (JSONObject) -> Unit) {
    val dataBuffer = StringBuilder()
    fun flushData() {
        if (dataBuffer.isEmpty()) return
        val payload = dataBuffer.toString().trim()
        dataBuffer.setLength(0)
        if (payload.isEmpty() || payload == "[DONE]") return
        runCatching { JSONObject(payload) }.getOrNull()?.let(onEvent)
    }
    raw.lineSequence().forEach { line ->
        if (line.isEmpty()) {
            flushData()
        } else if (line.startsWith("data:")) {
            val value = line.substring(5).trimStart()
            if (value == "[DONE]") {
                dataBuffer.setLength(0)
                return
            }
            if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
            dataBuffer.append(value)
        }
    }
    flushData()
}
