package com.matrix.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject


internal fun isTerminalHttpError(code: Int): Boolean = code == 401 || code == 402 || code == 403 || code == 429

internal fun extractApiError(response: String, fallbackLimit: Int = 120): String =
    runCatching { JSONObject(response).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } }.getOrNull()
        ?: response.take(fallbackLimit)

internal fun extractGeminiPartsText(parts: JSONArray?, fallback: String): String {
    val nonThought = (0 until (parts?.length() ?: 0))
        .mapNotNull { parts?.optJSONObject(it)?.takeIf { part -> !part.optBoolean("thought", false) }?.optString("text") }
        .firstOrNull { it.isNotBlank() }
    if (nonThought != null) return nonThought
    return (0 until (parts?.length() ?: 0))
        .mapNotNull { parts?.optJSONObject(it)?.optString("text") }
        .firstOrNull { it.isNotBlank() } ?: fallback
}

private val TITLE_FIELD_REGEX = Regex(""""title"\s*:""")

private class StreamProgressReporter(
    private val expectedCount: Int,
    private val label: String,
    private val onProgress: ((String) -> Unit)?,
    private val minIntervalMs: Long = 350L,
) {
    private var lastReportAt = 0L
    private var lastTitles = -1
    private var lastReasoningBucket = -1
    private var lastCharsBucket = -1

    fun onReasoning(chars: Int) {
        val bucket = chars / 200
        val now = System.currentTimeMillis()
        if (bucket > 0 && bucket != lastReasoningBucket && now - lastReportAt >= minIntervalMs) {
            lastReasoningBucket = bucket
            lastReportAt = now
            onProgress?.invoke("Reasoning with $label… ($chars chars)")
        }
    }

    fun onContent(accumulated: String) {
        val titles = TITLE_FIELD_REGEX.findAll(accumulated).count()
        val now = System.currentTimeMillis()
        if (titles > 0 && titles != lastTitles && (now - lastReportAt >= minIntervalMs || titles >= expectedCount)) {
            lastTitles = titles
            lastReportAt = now
            val cap = expectedCount.coerceAtLeast(titles)
            onProgress?.invoke("Streaming picks · $titles/$cap titles…")
        } else if (titles == 0) {
            val bucket = accumulated.length / 250
            if (bucket > 0 && bucket != lastCharsBucket && now - lastReportAt >= minIntervalMs) {
                lastCharsBucket = bucket
                lastReportAt = now
                onProgress?.invoke("Drafting recommendations… (${accumulated.length} chars)")
            }
        }
    }
}

private class StreamedToolCall(
    var id: String = "",
    var name: String = "",
    val args: StringBuilder = StringBuilder(),
)

/** Keep one tool name across SSE deltas. Repeated full names must not concatenate. */
internal fun mergeStreamedToolName(current: String, incoming: String): String {
    if (incoming.isBlank()) return current
    if (current.isBlank() || current == incoming || incoming.startsWith(current)) return incoming
    if (current.endsWith(incoming)) return current
    return current + incoming
}

private data class OpenAiStreamTurn(
    val code: Int,
    val content: String,
    val reasoning: String,
    val toolCalls: List<Triple<String, String, JSONObject>>,
    val rawMessage: JSONObject?,
    val errorBody: String = "",
)

private suspend fun MatrixAiClient.runOpenAiTurn(
    endpoint: String,
    authHeader: String,
    body: JSONObject,
    model: String,
    expectedCount: Int,
    onProgress: ((String) -> Unit)?,
): OpenAiStreamTurn {
    val contentBuf = StringBuilder()
    val reasoningBuf = StringBuilder()
    val callsByIndex = sortedMapOf<Int, StreamedToolCall>()
    val announcedTools = mutableSetOf<Int>()
    val reporter = StreamProgressReporter(expectedCount, model, onProgress)
    val streamBody = JSONObject(body.toString()).put("stream", true)

    fun parseNonStreamJson(code: Int, raw: String): OpenAiStreamTurn {
        val json = runCatching { JSONObject(raw) }.getOrNull()
        val msg = json?.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        val content = msg?.optString("content", "") ?: ""
        val reasoning = msg?.optString("reasoning_content", "") ?: ""
        val tcArr = msg?.optJSONArray("tool_calls")
        val calls = if (tcArr != null) (0 until tcArr.length()).mapNotNull { i ->
            val tc = tcArr.optJSONObject(i) ?: return@mapNotNull null
            val callId = tc.optString("id", "call_$i")
            val func = tc.optJSONObject("function") ?: return@mapNotNull null
            val funcName = func.optString("name")
            val argsStr = func.optString("arguments", "{}")
            val args = runCatching { JSONObject(argsStr) }.getOrDefault(JSONObject())
            Triple(callId, funcName, args)
        } else emptyList()
        return OpenAiStreamTurn(code, content, reasoning, calls, msg)
    }

    val res = postProviderStream(endpoint, authHeader, streamBody) { event ->
        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: return@postProviderStream
        val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return@postProviderStream
        val rChunk = delta.optString("reasoning_content", "")
        if (rChunk.isNotEmpty() && !delta.isNull("reasoning_content")) {
            reasoningBuf.append(rChunk)
            reporter.onReasoning(reasoningBuf.length)
        }
        val cChunk = delta.optString("content", "")
        if (cChunk.isNotEmpty() && !delta.isNull("content")) {
            contentBuf.append(cChunk)
            reporter.onContent(contentBuf.toString())
        }
        val tcDeltas = delta.optJSONArray("tool_calls")
        if (tcDeltas != null) {
            for (i in 0 until tcDeltas.length()) {
                val tc = tcDeltas.optJSONObject(i) ?: continue
                val idx = tc.optInt("index", i)
                val acc = callsByIndex.getOrPut(idx) { StreamedToolCall() }
                tc.optString("id").takeIf { it.isNotBlank() && !tc.isNull("id") }?.let { acc.id = it }
                val fn = tc.optJSONObject("function")
                if (fn != null) {
                    fn.optString("name").takeIf { it.isNotBlank() && !fn.isNull("name") }?.let {
                        acc.name = mergeStreamedToolName(acc.name, it)
                    }
                    fn.optString("arguments").takeIf { it.isNotEmpty() && !fn.isNull("arguments") }?.let { acc.args.append(it) }
                    if (acc.name.isNotBlank() && announcedTools.add(idx)) {
                        onProgress?.invoke("AI requested tool: ${acc.name}…")
                    }
                }
            }
        }
    }

    return when (res) {
        is AiStreamResponse.JsonBody -> parseNonStreamJson(res.code, res.body)
        is AiStreamResponse.Error -> {
            // Fall back once to non-streaming if a custom OpenAI-compatible server rejects stream:true.
            if (!isTerminalHttpError(res.code) && res.code in listOf(400, 422, 501)) {
                val fallbackBody = JSONObject(body.toString()).put("stream", false)
                val (code, raw) = postProviderJson(endpoint, authHeader, fallbackBody)
                if (code in 200..299) parseNonStreamJson(code, raw)
                else OpenAiStreamTurn(code, "", "", emptyList(), null, raw)
            } else {
                OpenAiStreamTurn(res.code, "", "", emptyList(), null, res.body)
            }
        }
        is AiStreamResponse.Streamed -> {
            val content = contentBuf.toString()
            val reasoning = reasoningBuf.toString()
            val matchedEntries = callsByIndex.entries.filter { it.value.name.isNotBlank() }
            val calls = matchedEntries.map { (idx, tc) ->
                val callId = tc.id.ifBlank { "call_$idx" }
                val args = runCatching { JSONObject(tc.args.toString().ifBlank { "{}" }) }.getOrDefault(JSONObject())
                Triple(callId, tc.name, args)
            }
            val msgObj = JSONObject().apply {
                put("role", "assistant")
                if (calls.isNotEmpty()) {
                    put("tool_calls", JSONArray().apply {
                        matchedEntries.forEachIndexed { i, (_, tc) ->
                            val (id, name, _) = calls[i]
                            val rawArgs = tc.args.toString().ifBlank { "{}" }
                            put(JSONObject().apply {
                                put("id", id)
                                put("type", "function")
                                put("function", JSONObject().apply {
                                    put("name", name)
                                    put("arguments", rawArgs)
                                })
                            })
                        }
                    })
                }
                if (content.isNotEmpty()) put("content", content)
                if (reasoning.isNotEmpty()) put("reasoning_content", reasoning)
            }
            OpenAiStreamTurn(res.code, content, reasoning, calls, msgObj)
        }
    }
}

private data class GeminiStreamResult(
    val code: Int,
    val finishReason: String,
    val text: String,
    val funcCalls: List<JSONObject>,
    val assistantContent: JSONObject?,
    val errorBody: String = "",
)

private suspend fun MatrixAiClient.runGeminiTurn(
    baseEndpoint: String,
    geminiAuth: String,
    body: JSONObject,
    model: String,
    expectedCount: Int,
    onProgress: ((String) -> Unit)?,
): GeminiStreamResult {
    val sseEndpoint = "$baseEndpoint:streamGenerateContent?alt=sse"
    val stdEndpoint = "$baseEndpoint:generateContent"
    val textBuf = StringBuilder()
    val thoughtBuf = StringBuilder()
    val funcCalls = mutableListOf<JSONObject>()
    val mergedParts = mutableListOf<JSONObject>()
    var finishReason = ""
    val reporter = StreamProgressReporter(expectedCount, model, onProgress)

    fun parseNonStream(code: Int, raw: String): GeminiStreamResult {
        val json = runCatching { JSONObject(raw) }.getOrNull()
        val candidate = json?.optJSONArray("candidates")?.optJSONObject(0)
        val fr = candidate?.optString("finishReason", "") ?: ""
        val contentObj = candidate?.optJSONObject("content")
        val parts = contentObj?.optJSONArray("parts")
        val fcs = (0 until (parts?.length() ?: 0))
            .mapNotNull { parts?.optJSONObject(it)?.optJSONObject("functionCall") }
        val text = extractGeminiPartsText(parts, raw)
        return GeminiStreamResult(code, fr, text, fcs, contentObj)
    }

    val res = postProviderStream(sseEndpoint, geminiAuth, body) { event ->
        val candidate = event.optJSONArray("candidates")?.optJSONObject(0) ?: return@postProviderStream
        candidate.optString("finishReason").takeIf { it.isNotBlank() }?.let { finishReason = it }
        val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: return@postProviderStream
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val fc = part.optJSONObject("functionCall")
            if (fc != null) {
                funcCalls.add(fc)
                mergedParts.add(part)
                onProgress?.invoke("Gemini requested tool: ${fc.optString("name")}…")
                continue
            }
            val chunk = part.optString("text", "")
            if (chunk.isNotEmpty() && !part.optBoolean("thought", false)) {
                textBuf.append(chunk)
                reporter.onContent(textBuf.toString())
            } else if (chunk.isNotEmpty()) {
                thoughtBuf.append(chunk)
                reporter.onReasoning(thoughtBuf.length)
            }
        }
    }

    return when (res) {
        is AiStreamResponse.JsonBody -> parseNonStream(res.code, res.body)
        is AiStreamResponse.Error -> {
            if (!isTerminalHttpError(res.code) && res.code in listOf(400, 404, 405, 501)) {
                val (code, raw) = postProviderJson(stdEndpoint, geminiAuth, body)
                if (code in 200..299) parseNonStream(code, raw)
                else GeminiStreamResult(code, "", "", emptyList(), null, raw)
            } else {
                GeminiStreamResult(res.code, "", "", emptyList(), null, res.body)
            }
        }
        is AiStreamResponse.Streamed -> {
            val streamedText = textBuf.toString().ifBlank { thoughtBuf.toString() }
            val contentObj = if (mergedParts.isNotEmpty() || streamedText.isNotEmpty()) {
                JSONObject().apply {
                    put("role", "model")
                    put("parts", JSONArray().apply {
                        mergedParts.forEach { put(it) }
                        if (streamedText.isNotEmpty()) put(JSONObject().apply { put("text", streamedText) })
                    })
                }
            } else null
            GeminiStreamResult(res.code, finishReason, streamedText, funcCalls, contentObj)
        }
    }
}

/** Per-provider request/response handling, extracted from [MatrixAiClient.discover] (P0/P1 split).
 * Each workflow uses bounded SSE streaming when supported so tool requests, reasoning progress,
 * and recommendation drafts stream live into the AI Discovery orb UI. */
internal suspend fun MatrixAiClient.discoverWithGemini(ctx: AiDiscoverContext): AiDiscovery = withContext(Dispatchers.IO) {
    val key = ctx.key
    val model = ctx.model
    val maxTokens = ctx.maxTokens
    val explicitYear = ctx.explicitYear
    val systemPrompt = ctx.systemPrompt
    val userPrompt = ctx.userPrompt
    val finalInstruct = ctx.finalInstruct
    val onProgress = ctx.onProgress
        // --- 1. GOOGLE GEMINI MCP WORKFLOW ---
        val base = activeUrl.trim().removeSuffix("/")
        val encodedModel = java.net.URLEncoder.encode(model, "UTF-8")
        val baseEndpoint = "$base/models/$encodedModel"
        val geminiAuth = if (key.isNotBlank()) "x-goog-api-key:$key" else ""
        val contents = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", "$systemPrompt\n\n$userPrompt") })
                })
            })
        }

        if (webSearch) {
            val geminiBody = JSONObject().apply {
                put("contents", contents)
                put("tools", MatrixMcpEngine.geminiToolsSchema())
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.4)
                    put("maxOutputTokens", maxTokens)
                })
            }
            onProgress?.invoke("Consulting Gemini ($model) with in-app MCP tools…")
            val turn1 = runGeminiTurn(baseEndpoint, geminiAuth, geminiBody, model, ctx.count, onProgress)
            if (turn1.code in 200..299) {
                if (turn1.finishReason.equals("SAFETY", ignoreCase = true)) {
                    throw IllegalStateException("Google Gemini safety filter blocked query.")
                }
                if (turn1.funcCalls.isNotEmpty()) {
                    onProgress?.invoke("Executing ${turn1.funcCalls.size} in-app MCP tool(s) in parallel…")
                    val toolResults = executeGeminiMcpTools(turn1.funcCalls, ctx, onToolComplete = onProgress)

                    turn1.assistantContent?.let { contents.put(it) }
                    contents.put(JSONObject().apply {
                        put("role", "function")
                        put("parts", JSONArray().apply {
                            toolResults.forEach { (funcName, toolResult) ->
                                put(JSONObject().apply {
                                    put("functionResponse", JSONObject().apply {
                                        put("name", funcName)
                                        put("response", JSONObject().apply { put("output", toolResult) })
                                    })
                                })
                            }
                        })
                    })
                    contents.put(JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", finalInstruct) })
                        })
                    })

                    onProgress?.invoke("Live facts retrieved. Generating recommendations with Gemini ($model)…")
                    val turn2Body = JSONObject().apply {
                        put("contents", contents)
                        put("generationConfig", JSONObject().apply {
                            put("responseMimeType", "application/json")
                            put("temperature", 0.4)
                            put("maxOutputTokens", maxTokens)
                        })
                    }
                    val turn2 = runGeminiTurn(baseEndpoint, geminiAuth, turn2Body, model, ctx.count, onProgress)
                    if (turn2.code in 200..299) {
                        return@withContext parseDiscovery(turn2.text, ctx.query, explicitYear, ctx.isRecency)
                    } else {
                        throw IllegalStateException("Google Gemini error (${turn2.code}): ${extractApiError(turn2.errorBody)}")
                    }
                } else {
                    return@withContext parseDiscovery(turn1.text, ctx.query, explicitYear, ctx.isRecency)
                }
            } else if (isTerminalHttpError(turn1.code)) {
                throw IllegalStateException("Google Gemini error (${turn1.code}): ${extractApiError(turn1.errorBody)}")
            }
        }

        // Gemini fallback / direct mode
        val directBody = JSONObject().apply {
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.4)
                put("maxOutputTokens", maxTokens)
            })
        }
        onProgress?.invoke("Generating recommendations with Gemini ($model)…")
        val direct = runGeminiTurn(baseEndpoint, geminiAuth, directBody, model, ctx.count, onProgress)
        if (direct.code in 200..299) {
            if (direct.finishReason.equals("SAFETY", ignoreCase = true)) {
                throw IllegalStateException("Google Gemini safety filter blocked query.")
            }
            return@withContext parseDiscovery(direct.text, ctx.query, explicitYear, ctx.isRecency)
        } else {
            throw IllegalStateException("Google Gemini error (${direct.code}): ${extractApiError(direct.errorBody)}")
        }
}

internal suspend fun MatrixAiClient.discoverWithPerplexity(ctx: AiDiscoverContext): AiDiscovery = withContext(Dispatchers.IO) {
    val key = ctx.key
    val model = ctx.model
    val explicitYear = ctx.explicitYear
    val systemPrompt = ctx.systemPrompt
    val userPrompt = ctx.userPrompt
    val onProgress = ctx.onProgress
        // --- 2. PERPLEXITY WORKFLOW ---
        val base = activeUrl.trim().removeSuffix("/")
        val endpoint = if (base.endsWith("/v1")) "$base/responses" else "$base/v1/responses"
        val perpBody = JSONObject().apply {
            put("model", model)
            put("input", "$systemPrompt\n\n$userPrompt")
            put("instructions", "You are a concise JSON-only media discovery assistant.")
            put("stream", false)
        }
        onProgress?.invoke("Searching live web with Perplexity ($model)…")
        val (pCode, pResponse) = postProviderJson(endpoint, "Bearer $key", perpBody)
        if (pCode in 200..299) {
            val json = runCatching { JSONObject(pResponse) }.getOrNull()
            val text = json?.optString("output")?.takeIf { it.isNotBlank() }
                ?: json?.optString("output_text")?.takeIf { it.isNotBlank() }
                ?: pResponse
            return@withContext parseDiscovery(text, ctx.query, explicitYear, ctx.isRecency)
        } else {
            throw IllegalStateException("Perplexity error ($pCode): ${extractApiError(pResponse)}")
        }
}

internal suspend fun MatrixAiClient.discoverWithOpenAiCompatible(ctx: AiDiscoverContext): AiDiscovery = withContext(Dispatchers.IO) {
    val key = ctx.key
    val model = ctx.model
    val query = ctx.query
    val maxTokens = ctx.maxTokens
    val currentYear = ctx.currentYear
    val isReasoning = ctx.isReasoning
    val explicitYear = ctx.explicitYear
    val isRecency = ctx.isRecency
    val systemPrompt = ctx.systemPrompt
    val userPrompt = ctx.userPrompt
    val finalInstruct = ctx.finalInstruct
    val onProgress = ctx.onProgress
        // --- 3. OPENAI / NEURALWATT / GROQ / OPENROUTER MCP WORKFLOW ---
        val endpoint = activeUrl.trim().removeSuffix("/") + "/chat/completions"
        val authHeader = if (key.isNotBlank()) "Bearer $key" else ""
        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }

        if (webSearch) {
            var currentIteration = 0
            val maxToolTurns = 3
            var currentBody = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("tools", MatrixMcpEngine.openAiToolsSchema())
                put("max_tokens", maxTokens)
                if (!isReasoning) put("temperature", 0.5)
            }

            while (currentIteration < maxToolTurns) {
                currentIteration++
                onProgress?.invoke("Consulting $model (MCP turn $currentIteration)…")
                val turn = runOpenAiTurn(endpoint, authHeader, currentBody, model, ctx.count, onProgress)
                if (turn.code !in 200..299) {
                    if (isTerminalHttpError(turn.code)) {
                        throw IllegalStateException("${provider.label} error (${turn.code}): ${extractApiError(turn.errorBody)}")
                    }
                    break
                }

                val content = turn.content
                // Detect raw DeepSeek DSML tool invocation if model emitted DSML inside content
                val dsmlQuery = if (content.contains("<｜DSML｜ invoke name=\"web_search\">") || content.contains("invoke name=\"web_search\"")) {
                    content.substringAfter("parameter name=\"query\"").substringAfter(">").substringBefore("</").trim()
                        .removePrefix("\"").removeSuffix("\"").trim()
                } else null

                if (turn.toolCalls.isNotEmpty()) {
                    turn.rawMessage?.let { messages.put(it) }
                    onProgress?.invoke("Executing ${turn.toolCalls.size} in-app MCP tool(s) in parallel…")
                    val toolOutputs = executeOpenAiMcpTools(turn.toolCalls, ctx, onToolComplete = onProgress)

                    toolOutputs.forEach { (callId, nameAndResult) ->
                        val (funcName, toolResult) = nameAndResult
                        messages.put(JSONObject().apply {
                            put("role", "tool")
                            put("tool_call_id", callId)
                            put("name", funcName)
                            put("content", toolResult)
                        })
                    }

                    val isFinalTurn = currentIteration >= maxToolTurns - 1
                    if (isFinalTurn) {
                        messages.put(JSONObject().apply {
                            put("role", "user")
                            put("content", finalInstruct)
                        })
                    }

                    currentBody = JSONObject().apply {
                        put("model", model)
                        put("messages", messages)
                        put("max_tokens", maxTokens)
                        if (!isFinalTurn) {
                            put("tools", MatrixMcpEngine.openAiToolsSchema())
                        }
                    }
                } else if (!dsmlQuery.isNullOrBlank()) {
                    onProgress?.invoke("AI researching live details: \"$dsmlQuery\"…")
                    val snippets = MatrixWebSearchEngine.search(dsmlQuery, maxResults = 8, forceRefresh = ctx.forceRefresh)
                    val formatted = MatrixWebSearchEngine.formatPromptContext(snippets)
                    onProgress?.invoke("✓ Web search done: \"$dsmlQuery\" (${snippets.size} hits)")
                    turn.rawMessage?.let { messages.put(it) }
                    messages.put(JSONObject().apply {
                        put("role", "user")
                        put("content", "Live search results for \"$dsmlQuery\":\n$formatted\n$finalInstruct")
                    })
                    currentBody = JSONObject().apply {
                        put("model", model)
                        put("messages", messages)
                        put("max_tokens", maxTokens)
                    }
                } else {
                    val fullContent = content.ifBlank { turn.reasoning }
                    val result = parseDiscovery(fullContent, ctx.query, explicitYear, ctx.isRecency)
                    if (result.recommendations.isNotEmpty()) return@withContext result
                    break
                }
            }
        }

        // --- 4. PRE-SEARCH FALLBACK / STANDARD INFERENCE ---
        val preSearchSnippets = if (webSearch) {
            val searchQ = when {
                explicitYear != null && !query.contains(explicitYear) -> "$query $explicitYear"
                isRecency && !query.contains(currentYear.toString()) -> "$query $currentYear"
                else -> query
            }
            onProgress?.invoke("Searching live web for \"$searchQ\"…")
            MatrixWebSearchEngine.search(searchQ, maxResults = 8, forceRefresh = ctx.forceRefresh)
        } else {
            emptyList()
        }
        val preSearchContext = MatrixWebSearchEngine.formatPromptContext(preSearchSnippets)
        if (preSearchSnippets.isNotEmpty()) {
            onProgress?.invoke("Found ${preSearchSnippets.size} live web facts. Consulting $model…")
        }

        val fallbackMessages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", "$preSearchContext$systemPrompt")
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", userPrompt)
            })
        }

        val directBody = JSONObject().apply {
            put("model", model)
            put("messages", fallbackMessages)
            put("max_tokens", maxTokens)
            if (!isReasoning) put("temperature", 0.6)
        }

        onProgress?.invoke("Generating recommendations with $model…")
        val finalTurn = runOpenAiTurn(endpoint, authHeader, directBody, model, ctx.count, onProgress)
        if (finalTurn.code in 200..299) {
            parseDiscovery(finalTurn.content.ifBlank { finalTurn.reasoning }, ctx.query, explicitYear, ctx.isRecency)
        } else {
            throw IllegalStateException("${provider.label} error (${finalTurn.code}): ${extractApiError(finalTurn.errorBody)}")
        }
}
