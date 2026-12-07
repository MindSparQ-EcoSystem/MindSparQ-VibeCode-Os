package com.example.ai

import com.example.model.AiModelCatalogItem
import com.example.model.AiProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ExternalAiHttpException(
    val statusCode: Int,
    override val message: String
) : IOException("HTTP $statusCode: $message")

/**
 * Real HTTP client for end-user BYOK Gemini API validation/calls, live daily OpenRouter
 * & OpenCode free open-source model discovery, and OpenAI-compatible inference.
 */
class ExternalAiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Fetches the live daily-updated catalog of free open-source models (up to 30) from OpenRouter.
     */
    suspend fun fetchOpenRouterFreeModels(apiKey: String? = null): Result<List<AiModelCatalogItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val reqBuilder = Request.Builder()
                    .url("https://openrouter.ai/api/v1/models")
                    .header("Accept", "application/json")
                    .header("X-Title", "VibeCode OS Mobile IDE")
                if (!apiKey.isNullOrBlank()) {
                    reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw ExternalAiHttpException(resp.code, "OpenRouter catalog error (${resp.code})")
                    }
                    val root = JSONObject(bodyStr)
                    val data = root.optJSONArray("data") ?: JSONArray()
                    val freeModels = mutableListOf<AiModelCatalogItem>()

                    freeModels.add(
                        AiModelCatalogItem(
                            id = "openrouter/free",
                            displayName = "OpenRouter Free Auto-Router",
                            provider = AiProviderType.OPENROUTER,
                            badge = "Live Auto Free",
                            description = "Automatically routes to top available daily free open-source models"
                        )
                    )

                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val id = item.optString("id").trim()
                        if (id.isBlank() || id == "openrouter/free") continue
                        val pricing = item.optJSONObject("pricing")
                        val promptCost = pricing?.optString("prompt")?.toDoubleOrNull()
                        val completionCost = pricing?.optString("completion")?.toDoubleOrNull()
                        val isFreeModel = id.endsWith(":free") ||
                            (promptCost != null && completionCost != null && promptCost == 0.0 && completionCost == 0.0)
                        if (!isFreeModel) continue

                        val name = item.optString("name").ifBlank { id }.removeSuffix(" (free)").trim()
                        val ctx = item.optInt("context_length", 32768)
                        val lower = id.lowercase()
                        val badge = when {
                            "coder" in lower || "devstral" in lower || "code" in lower -> "Coding Free"
                            "r1" in lower || "thinking" in lower || "reason" in lower -> "Reasoning Free"
                            "qwen" in lower || "deepseek" in lower || "llama" in lower -> "Top OSS Free"
                            else -> "Daily Free"
                        }
                        freeModels.add(
                            AiModelCatalogItem(
                                id = id,
                                displayName = name,
                                provider = AiProviderType.OPENROUTER,
                                badge = badge,
                                description = "Live OpenRouter free OSS model (${ctx / 1000}K ctx)",
                                isFree = true
                            )
                        )
                    }

                    val priorityKeywords = listOf(
                        "openrouter/free", "coder", "devstral", "deepseek", "qwen",
                        "llama-4", "llama-3.3", "gemma-3", "mistral", "kimi", "nemotron", "glm"
                    )
                    freeModels.sortedBy { model ->
                        val idx = priorityKeywords.indexOfFirst { kw -> model.id.lowercase().contains(kw) }
                        if (idx == -1) 99 else idx
                    }.take(30)
                }
            }
        }

    /**
     * Fetches the live daily-updated catalog of models from OpenCode Zen (or any OpenAI-compatible /models endpoint).
     */
    suspend fun fetchOpenCodeModels(baseUrl: String, apiKey: String = ""): Result<List<AiModelCatalogItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanBase = baseUrl.trim().trimEnd('/')
                require(cleanBase.startsWith("https://")) { "OpenCode URL must start with https://" }
                val reqBuilder = Request.Builder()
                    .url("$cleanBase/models")
                    .header("Accept", "application/json")
                    .get()
                if (apiKey.isNotBlank()) {
                    reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw ExternalAiHttpException(resp.code, "OpenCode models endpoint error (HTTP ${resp.code})")
                    }
                    val root = JSONObject(bodyStr)
                    val data = root.optJSONArray("data") ?: JSONArray()
                    val models = mutableListOf<AiModelCatalogItem>()
                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val rawId = item.optString("id").trim()
                        if (rawId.isBlank()) continue
                        val lower = rawId.lowercase()
                        val isLikelyFree = "free" in lower || "pickle" in lower || "nano" in lower ||
                            "grok-code" in lower || "qwen" in lower || "glm" in lower || "kimi" in lower ||
                            "minimax" in lower || "llama" in lower || "deepseek" in lower
                        val badge = if ("free" in lower || "pickle" in lower) "OpenCode Free" else "OpenCode Live"
                        models.add(
                            AiModelCatalogItem(
                                id = if (rawId.startsWith("opencode/")) rawId else "opencode/$rawId",
                                displayName = "OpenCode • $rawId",
                                provider = AiProviderType.OPENCODE,
                                badge = badge,
                                description = "Live daily model from $cleanBase",
                                isFree = isLikelyFree
                            )
                        )
                    }
                    models.sortedByDescending { it.isFree }.take(20)
                }
            }
        }

    suspend fun validateGeminiApiKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = apiKey.trim()
            require(trimmed.length >= 16) { "Enter a valid Gemini API key (starts with AIza...)." }
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?key=$trimmed")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(body).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty().ifBlank { "Invalid Gemini API key (HTTP ${resp.code})" }
                    throw ExternalAiHttpException(resp.code, errMsg)
                }
                val count = runCatching { JSONObject(body).optJSONArray("models")?.length() ?: 0 }.getOrDefault(0)
                if (count <= 0) throw ExternalAiHttpException(403, "Key verified but returned 0 accessible models")
                "Validated & Saved ✓ ($count Gemini models unlocked)"
            }
        }
    }

    suspend fun validateOpenRouterKey(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = apiKey.trim()
            require(trimmed.length >= 12) { "Enter a valid OpenRouter API key (starts with sk-or-...)." }
            val req = Request.Builder()
                .url("https://openrouter.ai/api/v1/auth/key")
                .header("Authorization", "Bearer $trimmed")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(body).optJSONObject("error")?.optString("message")
                    }.getOrNull().orEmpty().ifBlank { "OpenRouter rejected key (HTTP ${resp.code})" }
                    throw ExternalAiHttpException(resp.code, errMsg)
                }
                val data = runCatching { JSONObject(body).optJSONObject("data") }.getOrNull()
                val isFreeTier = data?.optBoolean("is_free_tier", true) ?: true
                val label = data?.optString("label").orEmpty().ifBlank { if (isFreeTier) "Free OSS Tier" else "Pro Tier" }
                "Validated & Saved ✓ ($label)"
            }
        }
    }

    suspend fun validateOpenCodeEndpoint(baseUrl: String, apiKey: String): Result<Pair<String, List<AiModelCatalogItem>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanBase = baseUrl.trim().trimEnd('/')
                require(cleanBase.startsWith("https://")) { "Endpoint URL must start with https://" }
                val models = fetchOpenCodeModels(cleanBase, apiKey).getOrThrow()
                val msg = if (models.isNotEmpty()) {
                    "Validated & Saved ✓ (${models.size} live models synced)"
                } else {
                    "Validated & Saved ✓ (Endpoint reachable)"
                }
                msg to models
            }
        }

    /**
     * Calls user-supplied Gemini API key directly over HTTPS v1beta generateContent.
     */
    suspend fun callGeminiWithUserKey(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) throw ExternalAiHttpException(401, "Gemini user API key is empty")

        val bodyJson = JSONObject().apply {
            if (systemPrompt.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                )
            )
            if (jsonMode) {
                put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("maxOutputTokens", 8192)
                )
            }
        }

        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$trimmedKey")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().ifBlank { "Gemini API error HTTP ${resp.code}" }
                throw ExternalAiHttpException(resp.code, errMsg)
            }
            val root = JSONObject(raw)
            val candidates = root.optJSONArray("candidates")
            val first = candidates?.optJSONObject(0)
            val parts = first?.optJSONObject("content")?.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    sb.append(parts.optJSONObject(i)?.optString("text").orEmpty())
                }
            }
            sb.toString().ifBlank { throw IOException("Empty response from Gemini API") }
        }
    }

    /**
     * Calls OpenRouter or OpenCode / OpenAI-compatible chat completions endpoint.
     */
    suspend fun callOpenAiCompatibleChat(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        historyTurns: List<Pair<String, String>>,
        userPrompt: String,
        extraHeaders: Map<String, String> = emptyMap(),
        jsonMode: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val messagesArr = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messagesArr.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        historyTurns.forEach { (role, content) ->
            messagesArr.put(JSONObject().put("role", role).put("content", content))
        }
        messagesArr.put(JSONObject().put("role", "user").put("content", userPrompt))

        val payload = JSONObject().apply {
            put("model", modelId)
            put("messages", messagesArr)
            put("max_tokens", if (jsonMode) 4096 else 2048)
            if (jsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }

        val reqBuilder = Request.Builder()
            .url("$cleanBase/chat/completions")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    JSONObject(raw).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().ifBlank { "Provider returned HTTP ${resp.code}" }
                throw ExternalAiHttpException(resp.code, errMsg)
            }
            val root = JSONObject(raw)
            val choices = root.optJSONArray("choices")
            val content = choices?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            content.ifBlank { throw IOException("Empty response returned by $modelId") }
        }
    }
}
