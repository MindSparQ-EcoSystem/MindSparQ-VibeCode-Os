package com.example.ai

import android.util.Log
import com.example.data.ContextMemoryEngine
import com.example.model.AgentMessage
import com.example.model.AgentRole
import com.example.model.AiModelCatalogItem
import com.example.model.AiProviderType
import com.example.model.BuildStepStatus
import com.example.model.CoArchitectReply
import com.example.model.CoArchitectTurn
import com.example.model.ContextMemoryItem
import com.example.model.ContextPacket
import com.example.model.DevProject
import com.example.model.DirectVoiceTurn
import com.example.model.GeminiModelOption
import com.example.model.InteractionMode
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.PlatformType
import com.example.model.ProjectFile
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiAgentService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class GeneratedProjectScaffold(
    val name: String,
    val description: String,
    val techStack: String,
    val memorySummary: String,
    val architectureRules: String,
    val files: List<Triple<String, String, String>>,
    val memories: List<Triple<MemoryCategory, String, String>>,
    val modelUsed: String = "gemini-4-hydrogen",
    val failoverNote: String? = null
)

data class CompressedMemoryResult(
    val memorySummary: String,
    val architectureRules: String,
    val newFacts: List<Triple<MemoryCategory, String, String>>
)

data class AgentStreamResult(
    val fullText: String,
    val modelUsed: String,
    val contextPacket: ContextPacket,
    val failoverNote: String? = null
)

data class VoiceTurnStreamResult(
    val userTranscript: String,
    val replyText: String,
    val modelUsed: String,
    val latencyMs: Long,
    val failoverNote: String? = null
)

private data class FailoverRoute(
    val provider: AiProviderType,
    val modelId: String,
    val label: String
)

class GeminiAgentService(
    private val externalAiClient: ExternalAiClient = ExternalAiClient()
) {

    private val projectGeneratorSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Short app name under 30 chars"),
            "description" to Schema.string(description = "1-2 sentence app summary"),
            "techStack" to Schema.string(description = "Comma-separated tech stack"),
            "memorySummary" to Schema.string(description = "Ultra-compact architectural digest under 300 chars"),
            "architectureRules" to Schema.string(description = "2-3 short coding rules for this project"),
            "indexHtml" to Schema.string(description = "Complete mobile-responsive HTML5 page referencing styles.css and app.js"),
            "stylesCss" to Schema.string(description = "Polished modern dark-mode mobile CSS3"),
            "appJs" to Schema.string(description = "Working interactive JavaScript implementing all core app features"),
            "kotlinScreen" to Schema.string(description = "Matching Jetpack Compose MainAppScreen.kt snippet"),
            "memoryFacts" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "category" to Schema.enumeration(
                            values = MemoryCategory.entries.map { it.name },
                            description = "Memory category"
                        ),
                        "title" to Schema.string(description = "Short 2-4 word title"),
                        "fact" to Schema.string(description = "Concise factual architectural memory")
                    )
                ),
                description = "3-4 compact persistent memory facts"
            )
        )
    )

    private val memoryCompressorSchema = Schema.obj(
        properties = mapOf(
            "memorySummary" to Schema.string(description = "Ultra-compact project digest under 350 chars"),
            "architectureRules" to Schema.string(description = "Key persistent coding conventions under 250 chars"),
            "facts" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "category" to Schema.enumeration(
                            values = MemoryCategory.entries.map { it.name },
                            description = "Fact category"
                        ),
                        "title" to Schema.string(description = "Short memory title"),
                        "fact" to Schema.string(description = "Compact factual summary saving future tokens")
                    )
                ),
                description = "Up to 3 distilled memory facts"
            )
        )
    )

    private val primaryGeneratorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = projectGeneratorSchema
                maxOutputTokens = 16384
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackGeneratorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = projectGeneratorSchema
                maxOutputTokens = 16384
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private val memoryCompressorModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = memoryCompressorSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun createFirebaseChatModel(modelId: String, systemText: String): GenerativeModel {
        val level = if (modelId == GeminiModelOption.FLASH_LITE.modelId) {
            ThinkingLevel.MINIMAL
        } else {
            // gemini-4-hydrogen, gemini-3.8-flash, gemini-4-argon reject MINIMAL with HTTP 400
            ThinkingLevel.LOW
        }
        return Firebase.ai.generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content { text(systemText) }
        )
    }

    private fun isTransientFirebaseFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private fun resolveProviderForModel(
        selectedModelId: String,
        catalog: List<AiModelCatalogItem>,
        config: LocalAiProviderConfig
    ): FailoverRoute {
        if (selectedModelId == GeminiModelOption.AUTO_FAST.modelId || selectedModelId.isBlank()) {
            return FailoverRoute(
                provider = AiProviderType.FIREBASE_GEMINI,
                modelId = GeminiModelOption.FLASH_LITE.modelId,
                label = "Auto • Gemini 3.5 Flash-Lite"
            )
        }
        val match = catalog.firstOrNull { it.id == selectedModelId }
        if (match != null) {
            val effectiveProvider = when {
                match.provider == AiProviderType.FIREBASE_GEMINI && config.geminiApiKey.isNotBlank() &&
                    match.id == GeminiModelOption.ARGON.modelId -> AiProviderType.GEMINI_API_KEY
                else -> match.provider
            }
            val effectiveId = if (effectiveProvider == AiProviderType.OPENCODE) {
                match.id.removePrefix("opencode/").ifBlank { config.openCodeModelId }
            } else {
                match.id
            }
            return FailoverRoute(effectiveProvider, effectiveId, match.displayName)
        }
        return when {
            selectedModelId.startsWith("opencode/") -> {
                val rawId = selectedModelId.removePrefix("opencode/").ifBlank { config.openCodeModelId }
                FailoverRoute(AiProviderType.OPENCODE, rawId, "OpenCode ($rawId)")
            }
            selectedModelId.contains("/") || selectedModelId.endsWith(":free") -> FailoverRoute(
                AiProviderType.OPENROUTER,
                selectedModelId,
                selectedModelId
            )
            else -> {
                val opt = GeminiModelOption.fromModelId(selectedModelId)
                val targetId = if (opt == GeminiModelOption.AUTO_FAST) {
                    GeminiModelOption.FLASH_LITE.modelId
                } else opt.modelId
                FailoverRoute(
                    AiProviderType.FIREBASE_GEMINI,
                    targetId,
                    if (opt == GeminiModelOption.AUTO_FAST) "Auto • Gemini 3.5 Flash-Lite" else opt.displayName
                )
            }
        }
    }

    private fun buildFailoverChain(
        primary: FailoverRoute,
        config: LocalAiProviderConfig
    ): List<FailoverRoute> {
        val chain = mutableListOf(primary)
        if (!config.autoFailoverEnabled) return chain

        fun addUnique(route: FailoverRoute) {
            if (chain.none { it.provider == route.provider && it.modelId == route.modelId }) {
                chain.add(route)
            }
        }

        // 1. Lowest-latency built-in Firebase Gemini chain first (Flash-Lite MINIMAL -> Hydrogen LOW -> Flash 3.8)
        addUnique(FailoverRoute(AiProviderType.FIREBASE_GEMINI, GeminiModelOption.FLASH_LITE.modelId, "Gemini 3.5 Flash-Lite (Fastest)"))
        addUnique(FailoverRoute(AiProviderType.FIREBASE_GEMINI, GeminiModelOption.HYDROGEN.modelId, "Gemini 4 Hydrogen (Cloud)"))
        addUnique(FailoverRoute(AiProviderType.FIREBASE_GEMINI, GeminiModelOption.FLASH_38.modelId, "Gemini 3.8 Flash (Cloud)"))

        // 2. If user entered a Gemini API Key, cascade across BYOK Gemini routes
        if (config.geminiApiKey.isNotBlank()) {
            addUnique(FailoverRoute(AiProviderType.GEMINI_API_KEY, "gemini-2.5-flash", "Gemini Key (2.5 Flash)"))
            addUnique(FailoverRoute(AiProviderType.GEMINI_API_KEY, "gemini-2.5-pro", "Gemini Key (2.5 Pro)"))
        }
        // 3. If user entered an OpenRouter key, cascade through OpenRouter Free Auto-Router + top OSS coder
        if (config.openRouterApiKey.isNotBlank()) {
            addUnique(FailoverRoute(AiProviderType.OPENROUTER, "openrouter/free", "OpenRouter Free Auto"))
            addUnique(FailoverRoute(AiProviderType.OPENROUTER, "qwen/qwen3-coder:free", "Qwen3 Coder (Free)"))
            addUnique(FailoverRoute(AiProviderType.OPENROUTER, "deepseek/deepseek-chat-v3-0324:free", "DeepSeek V3 (Free)"))
        }
        // 4. If OpenCode Zen endpoint is configured, include free OpenCode route
        if (config.openCodeBaseUrl.isNotBlank()) {
            val ocModel = config.openCodeModelId.ifBlank { "big-pickle" }
            addUnique(FailoverRoute(AiProviderType.OPENCODE, ocModel, "OpenCode ($ocModel)"))
        }
        return chain
    }

    private fun extractJsonObject(raw: String): JSONObject {
        val trimmed = raw.trim()
        runCatching { return JSONObject(trimmed) }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return JSONObject(trimmed.substring(start, end + 1))
        }
        throw IllegalStateException("Model response did not contain valid JSON.")
    }

    suspend fun streamAgentReply(
        project: DevProject,
        files: List<ProjectFile>,
        memories: List<ContextMemoryItem>,
        recentMessages: List<AgentMessage>,
        activeFile: ProjectFile?,
        userPrompt: String,
        agentRole: AgentRole,
        mode: InteractionMode,
        selectedModelId: String,
        catalog: List<AiModelCatalogItem>,
        providerConfig: LocalAiProviderConfig,
        onProgress: (String, String, BuildStepStatus) -> Unit = { _, _, _ -> },
        onDelta: (String) -> Unit
    ): AgentStreamResult {
        onProgress("Loading Context Memory", "Compressing ${files.size} files & ${memories.size} project facts", BuildStepStatus.RUNNING)
        val packet = ContextMemoryEngine.buildContextPacket(
            project = project,
            files = files,
            memories = memories,
            recentMessages = recentMessages,
            activeFile = activeFile,
            userPrompt = userPrompt,
            agentRole = agentRole,
            mode = mode
        )
        onProgress(
            "Context Ready (-${packet.savingsPercent}% tokens)",
            "Sending ${packet.compressedTokens} tok instead of ${packet.fullRepoTokens} raw tok",
            BuildStepStatus.DONE
        )

        val primaryRoute = resolveProviderForModel(selectedModelId, catalog, providerConfig)
        val chain = buildFailoverChain(primaryRoute, providerConfig)

        val firebaseHistory = recentMessages.takeLast(4).mapNotNull { msg ->
            when (msg.roleEnum) {
                MessageRole.USER -> content("user") { text(msg.content.take(3000)) }
                MessageRole.ASSISTANT -> content("model") { text(msg.content.take(3000)) }
                MessageRole.SYSTEM -> null
            }
        }
        val openAiHistory = recentMessages.takeLast(4).mapNotNull { msg ->
            when (msg.roleEnum) {
                MessageRole.USER -> "user" to msg.content.take(3000)
                MessageRole.ASSISTANT -> "assistant" to msg.content.take(3000)
                MessageRole.SYSTEM -> null
            }
        }

        var lastError: Exception? = null
        var failoverNote: String? = null

        for ((index, route) in chain.withIndex()) {
            val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
            onProgress(
                if (index == 0) "Running ${agentRole.label} on ${route.label}" else "Auto-switched to ${route.label}",
                if (index == 0) "${mode.label} mode active" else (failoverNote ?: "Continuing seamlessly"),
                if (index == 0) BuildStepStatus.RUNNING else BuildStepStatus.SWITCHED
            )
            try {
                val replyText = withTimeout(timeoutMs) {
                    when (route.provider) {
                        AiProviderType.FIREBASE_GEMINI -> {
                            val model = createFirebaseChatModel(route.modelId, packet.systemPrompt)
                            val chat = model.startChat(history = firebaseHistory)
                            val buffer = StringBuilder()
                            chat.sendMessageStream(userPrompt).collect { chunk ->
                                val delta = chunk.text
                                if (!delta.isNullOrEmpty()) {
                                    buffer.append(delta)
                                    onDelta(buffer.toString())
                                }
                            }
                            buffer.toString()
                        }

                        AiProviderType.GEMINI_API_KEY -> {
                            val text = externalAiClient.callGeminiWithUserKey(
                                apiKey = providerConfig.geminiApiKey,
                                modelId = route.modelId,
                                systemPrompt = packet.systemPrompt,
                                userPrompt = userPrompt,
                                jsonMode = false
                            )
                            onDelta(text)
                            text
                        }

                        AiProviderType.OPENROUTER -> {
                            if (providerConfig.openRouterApiKey.isBlank()) {
                                throw ExternalAiHttpException(401, "OpenRouter API key not configured")
                            }
                            val text = externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = "https://openrouter.ai/api/v1",
                                apiKey = providerConfig.openRouterApiKey,
                                modelId = route.modelId,
                                systemPrompt = packet.systemPrompt,
                                historyTurns = openAiHistory,
                                userPrompt = userPrompt,
                                extraHeaders = mapOf(
                                    "HTTP-Referer" to "https://vibecode-os.app",
                                    "X-Title" to "VibeCode OS Mobile Studio"
                                )
                            )
                            onDelta(text)
                            text
                        }

                        AiProviderType.OPENCODE -> {
                            val text = externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = providerConfig.openCodeBaseUrl,
                                apiKey = providerConfig.openCodeApiKey,
                                modelId = route.modelId,
                                systemPrompt = packet.systemPrompt,
                                historyTurns = openAiHistory,
                                userPrompt = userPrompt
                            )
                            onDelta(text)
                            text
                        }
                    }
                }

                onProgress("Response Complete", "Generated via ${route.label}", BuildStepStatus.DONE)
                return AgentStreamResult(
                    fullText = replyText.ifBlank { "No response returned by model." },
                    modelUsed = route.modelId,
                    contextPacket = packet,
                    failoverNote = failoverNote
                )
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                failoverNote = "${route.label} timed out"
                Log.w(TAG, "Route ${route.label} timed out; trying next fallback", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val isFirebaseNonTransient = route.provider == AiProviderType.FIREBASE_GEMINI &&
                    !isTransientFirebaseFailure(e) && index == chain.lastIndex
                if (isFirebaseNonTransient) throw e
                failoverNote = "${route.label} unavailable (${e.localizedMessage?.take(48) ?: "error"})"
                Log.w(TAG, "Route ${route.label} failed: ${e.message}; switching to fallback", e)
            }
        }

        throw lastError ?: IllegalStateException("All configured AI providers failed.")
    }

    suspend fun generateProjectFromPrompt(
        ideaPrompt: String,
        platformType: PlatformType,
        selectedModelId: String,
        catalog: List<AiModelCatalogItem>,
        providerConfig: LocalAiProviderConfig,
        onProgress: (String, String, BuildStepStatus) -> Unit = { _, _, _ -> }
    ): GeneratedProjectScaffold {
        onProgress("Analyzing App Specification", "Designing ${platformType.label} architecture", BuildStepStatus.RUNNING)
        val prompt = """
            You are a Principal Mobile Product Designer & Staff Engineer building a FLAGSHIP, App-Store-grade mobile application.
            User Request (may be in English, Nepali, Hindi, Romanized Nepali/Hindi, or any language):
            Idea: "$ideaPrompt"
            Target Platform: ${platformType.label}

            CRITICAL "THINK BEYOND" EXCELLENCE MANDATE:
            - NEVER generate a basic toy demo or bare-minimum widget! Even if the user gave a short 2-word idea (e.g. "Calculator app", "Todo app", "Expense tracker"), THINK BEYOND their prompt and surprise them with a truly WOW-level, complete, production-grade product.
            - For example, if asked for a Calculator: build a flagship multi-mode suite with (1) Standard + Scientific mode toggle (sin, cos, tan, log, ln, sqrt, π, e, ^, %, parentheses, Deg/Rad), (2) Real-time live expression preview + instant result, (3) Memory bar (MC, MR, M+, M-, MS), (4) Interactive History drawer with timestamps & tap-to-reuse/copy, (5) Built-in Unit & Loan/EMI Converter tab, (6) Tactile button feedback, keyboard support & persistent localStorage.
            - Apply that exact same flagship "Think Beyond" depth to WHATEVER domain the user requested: multi-tab mobile navigation, rich interactive state, smart utilities/analytics, search/filter, smooth CSS transitions, persistent localStorage, zero dead buttons, zero alert() popups.

            Return a single valid JSON object with these exact string/array keys:
            "name", "description", "techStack", "memorySummary", "architectureRules", "indexHtml", "stylesCss", "appJs", "kotlinScreen",
            and "memoryFacts": [{"category":"ARCHITECTURE","title":"...","fact":"..."}].

            Technical Requirements:
            - indexHtml, stylesCss, and appJs MUST work immediately inside an offline mobile WebView with ZERO external CDN links or missing icons (use crisp inline SVGs).
            - Use refined dark obsidian + electric accent aesthetic, clean spacing, generous >= 48px touch targets, clear visual hierarchy, and clean modular JS organized into clear sections (State, Engine, UI Render, Persistence, Events).
            - Produce a well-structured Jetpack Compose MainAppScreen.kt matching the app's screens and ViewModel state.
            - Produce an ultra-compact memorySummary and 3-4 memoryFacts so future AI coding turns spend far fewer tokens.
        """.trimIndent()

        val primaryRoute = resolveProviderForModel(selectedModelId, catalog, providerConfig)
        val chain = buildFailoverChain(primaryRoute, providerConfig)

        var lastError: Exception? = null
        var failoverNote: String? = null
        var rawJson = ""
        var usedModelId = primaryRoute.modelId

        for ((index, route) in chain.withIndex()) {
            val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
            onProgress(
                if (index == 0) "Implementing UI & Logic (${route.label})" else "Auto-switched to ${route.label}",
                if (index == 0) "Streaming HTML5, CSS3, JavaScript & Kotlin Compose..." else (failoverNote ?: "Recovering automatically..."),
                if (index == 0) BuildStepStatus.RUNNING else BuildStepStatus.SWITCHED
            )
            try {
                rawJson = withTimeout(timeoutMs) {
                    when (route.provider) {
                        AiProviderType.FIREBASE_GEMINI -> {
                            val model = if (route.modelId == GeminiModelOption.FLASH_LITE.modelId) {
                                fallbackGeneratorModel
                            } else {
                                primaryGeneratorModel
                            }
                            val buffer = StringBuilder()
                            var lastMilestone = 0
                            model.generateContentStream(prompt).collect { chunk ->
                                val delta = chunk.text.orEmpty()
                                if (delta.isNotEmpty()) {
                                    buffer.append(delta)
                                    val len = buffer.length
                                    if (len - lastMilestone >= 1400) {
                                        lastMilestone = len
                                        onProgress(
                                            "Generating Source Code",
                                            "Synthesized ${len / 1000}.${(len % 1000) / 100} KB of interactive app code...",
                                            BuildStepStatus.RUNNING
                                        )
                                    }
                                }
                            }
                            buffer.toString()
                        }

                        AiProviderType.GEMINI_API_KEY -> {
                            externalAiClient.callGeminiWithUserKey(
                                apiKey = providerConfig.geminiApiKey,
                                modelId = route.modelId,
                                systemPrompt = "Return strictly valid JSON only.",
                                userPrompt = prompt,
                                jsonMode = true
                            )
                        }

                        AiProviderType.OPENROUTER -> {
                            if (providerConfig.openRouterApiKey.isBlank()) {
                                throw ExternalAiHttpException(401, "OpenRouter API key not configured")
                            }
                            externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = "https://openrouter.ai/api/v1",
                                apiKey = providerConfig.openRouterApiKey,
                                modelId = route.modelId,
                                systemPrompt = "Return strictly valid JSON matching the requested schema.",
                                historyTurns = emptyList(),
                                userPrompt = prompt,
                                extraHeaders = mapOf(
                                    "HTTP-Referer" to "https://vibecode-os.app",
                                    "X-Title" to "VibeCode OS Mobile Studio"
                                ),
                                jsonMode = true
                            )
                        }

                        AiProviderType.OPENCODE -> {
                            externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = providerConfig.openCodeBaseUrl,
                                apiKey = providerConfig.openCodeApiKey,
                                modelId = route.modelId,
                                systemPrompt = "Return strictly valid JSON matching the requested schema.",
                                historyTurns = emptyList(),
                                userPrompt = prompt,
                                jsonMode = true
                            )
                        }
                    }
                }
                usedModelId = route.modelId
                if (rawJson.isNotBlank()) break
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                failoverNote = "${route.label} timed out"
                Log.w(TAG, "Generator route ${route.label} timed out; failing over", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                failoverNote = "${route.label} failed (${e.localizedMessage?.take(42) ?: "error"})"
                Log.w(TAG, "Generator route ${route.label} failed: ${e.message}", e)
            }
        }

        if (rawJson.isBlank()) {
            throw lastError ?: IllegalStateException("Could not generate application scaffold.")
        }

        onProgress("Assembling Workspace Files", "Parsing HTML, CSS, JS, Compose & CI workflow", BuildStepStatus.RUNNING)

        val json = extractJsonObject(rawJson)
        val name = json.optString("name", "Mobile Studio App").trim().ifBlank { "Mobile Studio App" }.take(60)
        val description = json.optString("description", ideaPrompt.take(180)).trim()
        val techStack = json.optString("techStack", platformType.defaultStack).trim()
        val memorySummary = json.optString("memorySummary", "Mobile app: $name").trim()
        val architectureRules = json.optString(
            "architectureRules",
            "Keep UI responsive for mobile screens; modular JS functions; dark accessible contrast."
        ).trim()

        val indexHtml = json.optString("indexHtml", "").trim()
        val stylesCss = json.optString("stylesCss", "").trim()
        val appJs = json.optString("appJs", "").trim()
        val kotlinScreen = json.optString("kotlinScreen", "").trim()

        val files = mutableListOf<Triple<String, String, String>>()
        if (indexHtml.isNotBlank()) files.add(Triple("index.html", "html", indexHtml))
        if (stylesCss.isNotBlank()) files.add(Triple("styles.css", "css", stylesCss))
        if (appJs.isNotBlank()) files.add(Triple("app.js", "javascript", appJs))
        if (kotlinScreen.isNotBlank()) {
            files.add(Triple("app/src/main/java/MainAppScreen.kt", "kotlin", kotlinScreen))
        }
        files.add(
            Triple(
                ".github/workflows/android-build.yml",
                "yaml",
                ContextMemoryEngine.defaultAndroidWorkflowYaml(name)
            )
        )

        val memories = mutableListOf<Triple<MemoryCategory, String, String>>()
        val factsArray = json.optJSONArray("memoryFacts")
        if (factsArray != null) {
            for (i in 0 until factsArray.length()) {
                val obj = factsArray.optJSONObject(i) ?: continue
                val cat = MemoryCategory.fromRaw(obj.optString("category"))
                val title = obj.optString("title").trim()
                val fact = obj.optString("fact").trim()
                if (title.isNotBlank() && fact.isNotBlank()) {
                    memories.add(Triple(cat, title, fact))
                }
            }
        }

        val finalFiles = if (files.size <= 1) {
            ContextMemoryEngine.starterTemplateFiles(name, description, platformType)
        } else files

        onProgress("Context Memory Indexed", "Prepared ${finalFiles.size} files & ${memories.size} memory facts", BuildStepStatus.DONE)

        return GeneratedProjectScaffold(
            name = name,
            description = description,
            techStack = techStack,
            memorySummary = memorySummary,
            architectureRules = architectureRules,
            files = finalFiles,
            memories = memories,
            modelUsed = usedModelId,
            failoverNote = failoverNote
        )
    }

    suspend fun compressProjectMemory(
        project: DevProject,
        files: List<ProjectFile>,
        existingMemories: List<ContextMemoryItem>
    ): CompressedMemoryResult {
        val fileOverview = files.joinToString("\n") { f ->
            "FILE ${f.path} (${f.language}, ~${f.tokenEstimate} tok): ${f.content.take(700)}"
        }
        val existingFacts = existingMemories.joinToString("\n") { "- [${it.category}] ${it.title}: ${it.fact}" }

        val prompt = """
            Distill this project into an ultra-compact Context Memory digest so future coding prompts use 70%+ fewer tokens.
            Project: ${project.name} (${project.platform.label})
            Existing facts:
            $existingFacts

            Current source excerpts:
            $fileOverview
        """.trimIndent()

        val rawJson = withTimeout(FALLBACK_TIMEOUT_MS) {
            val buffer = StringBuilder()
            memoryCompressorModel.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        val json = extractJsonObject(rawJson)
        val summary = json.optString("memorySummary", project.memorySummary).trim()
        val rules = json.optString("architectureRules", project.architectureRules).trim()
        val newFacts = mutableListOf<Triple<MemoryCategory, String, String>>()
        val arr = json.optJSONArray("facts")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val cat = MemoryCategory.fromRaw(item.optString("category"))
                val title = item.optString("title").trim()
                val fact = item.optString("fact").trim()
                if (title.isNotBlank() && fact.isNotBlank()) {
                    newFacts.add(Triple(cat, title, fact))
                }
            }
        }
        return CompressedMemoryResult(
            memorySummary = summary,
            architectureRules = rules,
            newFacts = newFacts
        )
    }

    /**
     * Honest, non-yes-man Co-Architect consultation BEFORE building an app.
     * Asks smart clarifying questions (language/stack, target audience, platform, scope),
     * evaluates real-world feasibility, suggests better design choices, and builds a confirmed spec.
     */
    suspend fun consultCoArchitect(
        userMessage: String,
        history: List<CoArchitectTurn>,
        currentPlatform: PlatformType,
        selectedModelId: String,
        catalog: List<AiModelCatalogItem>,
        providerConfig: LocalAiProviderConfig
    ): CoArchitectReply {
        val systemPrompt = """
            You are VibeCode Co-Architect — a world-class Principal Product & Mobile Architect.
            STRICT PERSONALITY & QUALITY RULES:
            - NEVER be a blind "yes-man". Give candid, high-craft product & engineering advice.
            - THINK BEYOND THE USER'S PROMPT: Even if the user asks for something small (e.g. "calculator app"), proactively propose 3 genuinely WOW, high-utility upgrades that elevate it from basic to flagship professional quality.
            - MULTILINGUAL MASTERY: Fluently understand English, Nepali (नेपाली), Hindi (हिन्दी), Romanized Nepali/Hindi, or any language, and respond cleanly in the user's language with professional structure and zero repeated/garbled words.
            - Before setting readyToBuild=true, ask 2-3 crisp, specific clarifying questions covering: preferred language/stack, target audience, platform (Android Native / Web PWA / Cross-Platform / Full-Stack), and must-have pro features.

            Return ONLY a valid JSON object with these EXACT keys:
            {
              "message": "1-2 sentence sharp executive summary of your recommendation (clean, no markdown clutter)",
              "feasibilityVerdict": "1-line candid feasibility & trade-off verdict",
              "beyondIdeas": [
                "WOW upgrade #1 beyond basic expectations",
                "WOW upgrade #2 that delights users",
                "WOW upgrade #3 for pro-grade utility"
              ],
              "architecturePoints": [
                "Stack & Platform: recommended language/framework and why",
                "UX & Structure: clean screen/tab hierarchy & key flow",
                "Data & Offline: local persistence vs cloud sync strategy"
              ],
              "questions": [
                "Clarifying question 1 (e.g., Target users & primary use case?)",
                "Clarifying question 2 (e.g., Preferred language/platform: Android Kotlin, Web PWA, or Cross-Platform?)",
                "Clarifying question 3 (e.g., Which pro features should be included in v1?)"
              ],
              "quickReplies": ["Short tap choice 1", "Short tap choice 2", "Short tap choice 3", "Build Now"],
              "readyToBuild": false,
              "confirmedSpec": "Comprehensive, flagship build-ready technical specification incorporating all Think-Beyond features & user answers",
              "recommendedPlatform": "ANDROID_APP | WEB_PWA | FULLSTACK_API | FLUTTER_APP"
            }
        """.trimIndent()

        val conversationSummary = buildString {
            appendLine("Current selected platform: ${currentPlatform.name}")
            if (history.isNotEmpty()) {
                appendLine("Previous discussion:")
                history.takeLast(6).forEach { turn ->
                    appendLine("${if (turn.isUser) "USER" else "CO-ARCHITECT"}: ${turn.text.take(450)}")
                }
            }
            appendLine("LATEST USER INPUT: $userMessage")
        }

        val primaryRoute = resolveProviderForModel(selectedModelId, catalog, providerConfig)
        val chain = buildFailoverChain(primaryRoute, providerConfig)

        var lastError: Exception? = null
        var failoverNote: String? = null

        for ((index, route) in chain.withIndex()) {
            val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
            try {
                val raw = withTimeout(timeoutMs) {
                    when (route.provider) {
                        AiProviderType.FIREBASE_GEMINI -> {
                            val model = Firebase.ai.generativeModel(
                                modelName = route.modelId,
                                generationConfig = generationConfig {
                                    responseMimeType = "application/json"
                                    maxOutputTokens = 3072
                                    thinkingConfig = thinkingConfig {
                                        thinkingLevel = if (route.modelId == GeminiModelOption.FLASH_LITE.modelId) {
                                            ThinkingLevel.MINIMAL
                                        } else {
                                            ThinkingLevel.LOW
                                        }
                                    }
                                },
                                systemInstruction = content { text(systemPrompt) }
                            )
                            val buf = StringBuilder()
                            model.generateContentStream(conversationSummary).collect { chunk ->
                                buf.append(chunk.text.orEmpty())
                            }
                            buf.toString()
                        }

                        AiProviderType.GEMINI_API_KEY -> {
                            externalAiClient.callGeminiWithUserKey(
                                apiKey = providerConfig.geminiApiKey,
                                modelId = route.modelId,
                                systemPrompt = systemPrompt,
                                userPrompt = conversationSummary,
                                jsonMode = true
                            )
                        }

                        AiProviderType.OPENROUTER -> {
                            if (providerConfig.openRouterApiKey.isBlank()) {
                                throw ExternalAiHttpException(401, "OpenRouter API key not configured")
                            }
                            externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = "https://openrouter.ai/api/v1",
                                apiKey = providerConfig.openRouterApiKey,
                                modelId = route.modelId,
                                systemPrompt = systemPrompt,
                                historyTurns = emptyList(),
                                userPrompt = conversationSummary,
                                extraHeaders = mapOf(
                                    "HTTP-Referer" to "https://vibecode-os.app",
                                    "X-Title" to "VibeCode OS Mobile Studio"
                                ),
                                jsonMode = true
                            )
                        }

                        AiProviderType.OPENCODE -> {
                            externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = providerConfig.openCodeBaseUrl,
                                apiKey = providerConfig.openCodeApiKey,
                                modelId = route.modelId,
                                systemPrompt = systemPrompt,
                                historyTurns = emptyList(),
                                userPrompt = conversationSummary,
                                jsonMode = true
                            )
                        }
                    }
                }

                val json = extractJsonObject(raw)
                val msg = json.optString("message", "").trim().ifBlank { raw.trim().take(500) }
                val verdict = json.optString("feasibilityVerdict", "").trim()
                val ready = json.optBoolean("readyToBuild", history.size >= 3)
                val spec = json.optString("confirmedSpec", userMessage).trim().ifBlank { userMessage }
                val platform = PlatformType.fromRaw(json.optString("recommendedPlatform", currentPlatform.name))

                fun parseStringList(key: String, maxItems: Int, maxChars: Int): List<String> {
                    val out = mutableListOf<String>()
                    val arr = json.optJSONArray(key) ?: return out
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i).trim()
                        if (item.isNotBlank()) out.add(item.take(maxChars))
                    }
                    return out.take(maxItems)
                }

                val beyond = parseStringList("beyondIdeas", 4, 140)
                val arch = parseStringList("architecturePoints", 4, 150)
                val questions = parseStringList("questions", 4, 150)
                val replies = parseStringList("quickReplies", 4, 42).ifEmpty {
                    listOf("Android Native (Kotlin)", "Web PWA (Installable)", "Include Pro Features", "Build Now")
                }

                return CoArchitectReply(
                    message = msg,
                    feasibilityVerdict = verdict,
                    beyondIdeas = beyond,
                    architecturePoints = arch,
                    questions = questions,
                    quickReplies = replies,
                    readyToBuild = ready,
                    confirmedSpec = spec,
                    recommendedPlatform = platform,
                    modelUsed = route.modelId,
                    failoverNote = failoverNote
                )
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                failoverNote = "${route.label} timed out"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                failoverNote = "${route.label} failed (${e.localizedMessage?.take(36) ?: "error"})"
                Log.w(TAG, "Co-Architect route ${route.label} failed, switching to fallback", e)
            }
        }
        throw lastError ?: IllegalStateException("Co-Architect unavailable across all models.")
    }

    /**
     * Extracts complete spoken sentences (English, Nepali '।', Hindi '।', '!', '?', newline)
     * from a growing streaming buffer so TTS speaks IMMEDIATELY while text is still streaming!
     */
    private fun drainReadySentences(
        buffer: StringBuilder,
        onSentenceReady: (String) -> Unit
    ) {
        while (true) {
            var cutIndex = -1
            for (i in 0 until buffer.length) {
                val c = buffer[i]
                if (c == '।' || c == '!' || c == '?' || c == '\n' ||
                    (c == '.' && (i == buffer.lastIndex || buffer[i + 1].isWhitespace()))
                ) {
                    if (i >= 12 || c == '\n') {
                        cutIndex = i + 1
                        break
                    }
                }
            }
            if (cutIndex == -1) break
            val sentence = buffer.substring(0, cutIndex).trim()
            buffer.delete(0, cutIndex)
            if (sentence.isNotBlank()) {
                onSentenceReady(sentence)
            }
        }
    }

    /**
     * Direct simultaneous Live Voice streaming (text input from STT) — writes text live
     * AND triggers sentence-by-sentence TTS at the exact same time for Gemini Live feel.
     */
    suspend fun streamDirectVoiceTurn(
        spokenText: String,
        preferredLocaleLabel: String,
        history: List<DirectVoiceTurn>,
        selectedModelId: String,
        catalog: List<AiModelCatalogItem>,
        providerConfig: LocalAiProviderConfig,
        onDelta: (String) -> Unit,
        onSentenceReady: (String) -> Unit
    ): VoiceTurnStreamResult {
        val systemPrompt = """
            You are VibeCode Live Voice AI having a continuous, natural real-time spoken conversation with an app creator.
            STRICT LIVE VOICE RULES:
            - Preferred language context: $preferredLocaleLabel. Fluently understand Nepali (नेपाली), Romanized Nepali, mixed Nepanglish, English, and Hindi.
            - ALWAYS reply naturally in the SAME language the user just spoke (if they spoke Nepali or Nepanglish, reply in crisp natural Nepali).
            - Keep replies lively, concise, conversational (2-3 short natural sentences max, NO markdown, NO bullet symbols, NO asterisks, NO code blocks).
            - Think beyond their idea, propose one sharp WOW insight or honest feasibility check, and end with 1 quick conversational follow-up question.
        """.trimIndent()

        // For live voice, ALWAYS favor lowest-latency Gemini 3.5 Flash-Lite when Auto-Fast is selected
        val primaryRoute = resolveProviderForModel(selectedModelId, catalog, providerConfig)
        val chain = buildFailoverChain(primaryRoute, providerConfig)

        val firebaseHistory = history.takeLast(6).map { turn ->
            content(if (turn.isUser) "user" else "model") { text(turn.text.take(500)) }
        }
        val openAiHistory = history.takeLast(6).map { turn ->
            (if (turn.isUser) "user" else "assistant") to turn.text.take(500)
        }

        var lastError: Exception? = null
        var failoverNote: String? = null

        for ((index, route) in chain.withIndex()) {
            val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
            val startedMs = System.currentTimeMillis()
            try {
                val sentenceBuf = StringBuilder()
                val reply = withTimeout(timeoutMs) {
                    when (route.provider) {
                        AiProviderType.FIREBASE_GEMINI -> {
                            val model = createFirebaseChatModel(route.modelId, systemPrompt)
                            val chat = model.startChat(history = firebaseHistory)
                            val fullBuf = StringBuilder()
                            chat.sendMessageStream(spokenText).collect { chunk ->
                                val delta = chunk.text.orEmpty()
                                if (delta.isNotEmpty()) {
                                    fullBuf.append(delta)
                                    sentenceBuf.append(delta)
                                    onDelta(fullBuf.toString())
                                    drainReadySentences(sentenceBuf, onSentenceReady)
                                }
                            }
                            fullBuf.toString()
                        }

                        AiProviderType.GEMINI_API_KEY -> {
                            val promptWithHistory = buildString {
                                openAiHistory.forEach { (r, t) -> appendLine("$r: $t") }
                                appendLine("user: $spokenText")
                            }
                            val text = externalAiClient.callGeminiWithUserKey(
                                apiKey = providerConfig.geminiApiKey,
                                modelId = route.modelId,
                                systemPrompt = systemPrompt,
                                userPrompt = promptWithHistory,
                                jsonMode = false
                            )
                            onDelta(text)
                            sentenceBuf.append(text)
                            drainReadySentences(sentenceBuf, onSentenceReady)
                            text
                        }

                        AiProviderType.OPENROUTER -> {
                            if (providerConfig.openRouterApiKey.isBlank()) {
                                throw ExternalAiHttpException(401, "OpenRouter API key not configured")
                            }
                            val text = externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = "https://openrouter.ai/api/v1",
                                apiKey = providerConfig.openRouterApiKey,
                                modelId = route.modelId,
                                systemPrompt = systemPrompt,
                                historyTurns = openAiHistory,
                                userPrompt = spokenText,
                                extraHeaders = mapOf(
                                    "HTTP-Referer" to "https://vibecode-os.app",
                                    "X-Title" to "VibeCode OS Mobile Studio"
                                )
                            )
                            onDelta(text)
                            sentenceBuf.append(text)
                            drainReadySentences(sentenceBuf, onSentenceReady)
                            text
                        }

                        AiProviderType.OPENCODE -> {
                            val text = externalAiClient.callOpenAiCompatibleChat(
                                baseUrl = providerConfig.openCodeBaseUrl,
                                apiKey = providerConfig.openCodeApiKey,
                                modelId = route.modelId,
                                systemPrompt = systemPrompt,
                                historyTurns = openAiHistory,
                                userPrompt = spokenText
                            )
                            onDelta(text)
                            sentenceBuf.append(text)
                            drainReadySentences(sentenceBuf, onSentenceReady)
                            text
                        }
                    }
                }
                val trailing = sentenceBuf.toString().trim()
                if (trailing.isNotBlank()) onSentenceReady(trailing)

                val elapsed = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
                return VoiceTurnStreamResult(
                    userTranscript = spokenText,
                    replyText = reply.trim().ifBlank { "I heard you. Tell me more about your app idea." },
                    modelUsed = route.modelId,
                    latencyMs = elapsed,
                    failoverNote = failoverNote
                )
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                failoverNote = "${route.label} timed out"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                failoverNote = "${route.label} failed (${e.localizedMessage?.take(36) ?: "error"})"
                Log.w(TAG, "Direct voice route ${route.label} failed, failing over", e)
            }
        }
        throw lastError ?: IllegalStateException("Voice AI unavailable across all configured models.")
    }

    /**
     * Native Multimodal Gemini Live Audio Turn — sends raw microphone audio (audio/mp4 AAC)
     * directly to Gemini 3.5 Flash-Lite (MINIMAL thinking) for accurate Nepali, Nepanglish,
     * Hindi & English speech understanding, live transcript extraction, AND simultaneous
     * streaming text + sentence-by-sentence speech!
     */
    suspend fun streamDirectVoiceAudioTurn(
        audioBytes: ByteArray,
        preferredLocaleLabel: String,
        history: List<DirectVoiceTurn>,
        onUserTranscript: (String) -> Unit,
        onDelta: (String) -> Unit,
        onSentenceReady: (String) -> Unit
    ): VoiceTurnStreamResult {
        val systemPrompt = """
            You are VibeCode Live Voice AI having a continuous real-time spoken conversation.
            The user is speaking to you via microphone audio. They may speak Nepali (नेपाली), mixed Nepali-English (Nepanglish), English, or Hindi.
            Language hint: $preferredLocaleLabel.

            STRICT OUTPUT FORMAT (FOLLOW EXACTLY):
            Line 1: USER_HEARD: <exact concise transcript of what the user said in their spoken language (use Devanagari for Nepali/Hindi, Latin for English)>
            Line 2+: Your natural spoken reply in the EXACT SAME language the user spoke (2-3 crisp conversational sentences, NO markdown, NO bullets, NO asterisks, NO code blocks). Think beyond their idea, give candid advice, and end with 1 natural follow-up question.
        """.trimIndent()

        val firebaseHistory = history.takeLast(6).map { turn ->
            content(if (turn.isUser) "user" else "model") { text(turn.text.take(500)) }
        }

        // Native multimodal audio runs ultra-fast on gemini-3.5-flash-lite (MINIMAL) with automatic failover to gemini-4-hydrogen (LOW)
        val audioModels = listOf(
            GeminiModelOption.FLASH_LITE.modelId to "Gemini 3.5 Flash-Lite",
            GeminiModelOption.HYDROGEN.modelId to "Gemini 4 Hydrogen"
        )

        var lastError: Exception? = null
        var failoverNote: String? = null

        for ((index, pair) in audioModels.withIndex()) {
            val (modelId, label) = pair
            val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
            val startedMs = System.currentTimeMillis()
            try {
                var parsedTranscript = ""
                var headerParsed = false
                val rawBuf = StringBuilder()
                val replyBuf = StringBuilder()
                val sentenceBuf = StringBuilder()

                withTimeout(timeoutMs) {
                    val model = createFirebaseChatModel(modelId, systemPrompt)
                    val chat = model.startChat(history = firebaseHistory)
                    val audioPrompt = content("user") {
                        inlineData(audioBytes, "audio/mp4")
                        text("Listen carefully to this voice clip and reply following the exact format.")
                    }

                    chat.sendMessageStream(audioPrompt).collect { chunk ->
                        val delta = chunk.text.orEmpty()
                        if (delta.isEmpty()) return@collect
                        if (!headerParsed) {
                            rawBuf.append(delta)
                            val rawStr = rawBuf.toString()
                            val newlineIdx = rawStr.indexOf('\n')
                            if (newlineIdx >= 0) {
                                val firstLine = rawStr.substring(0, newlineIdx).trim()
                                val rest = rawStr.substring(newlineIdx + 1)
                                if (firstLine.startsWith("USER_HEARD:", ignoreCase = true)) {
                                    parsedTranscript = firstLine.substringAfter(":").trim()
                                    if (parsedTranscript.isNotBlank()) {
                                        onUserTranscript(parsedTranscript)
                                    }
                                    headerParsed = true
                                    if (rest.isNotEmpty()) {
                                        replyBuf.append(rest)
                                        sentenceBuf.append(rest)
                                        onDelta(replyBuf.toString().trimStart())
                                        drainReadySentences(sentenceBuf, onSentenceReady)
                                    }
                                } else {
                                    // Model skipped prefix — treat entire output as reply
                                    headerParsed = true
                                    replyBuf.append(rawStr)
                                    sentenceBuf.append(rawStr)
                                    onDelta(replyBuf.toString().trimStart())
                                    drainReadySentences(sentenceBuf, onSentenceReady)
                                }
                            } else if (rawStr.length > 180 && !rawStr.startsWith("USER_HEARD", ignoreCase = true)) {
                                headerParsed = true
                                replyBuf.append(rawStr)
                                sentenceBuf.append(rawStr)
                                onDelta(replyBuf.toString().trimStart())
                                drainReadySentences(sentenceBuf, onSentenceReady)
                            }
                        } else {
                            replyBuf.append(delta)
                            sentenceBuf.append(delta)
                            onDelta(replyBuf.toString().trimStart())
                            drainReadySentences(sentenceBuf, onSentenceReady)
                        }
                    }
                }

                if (!headerParsed && rawBuf.isNotEmpty()) {
                    val fallbackText = rawBuf.toString().removePrefix("USER_HEARD:").trim()
                    replyBuf.append(fallbackText)
                    sentenceBuf.append(fallbackText)
                    onDelta(replyBuf.toString().trimStart())
                }
                val trailing = sentenceBuf.toString().trim()
                if (trailing.isNotBlank()) onSentenceReady(trailing)

                val finalReply = replyBuf.toString().trim().ifBlank {
                    "मैले सुनें। कृपया अलि विस्तृतमा भन्नुहोस् न।"
                }
                val elapsed = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
                return VoiceTurnStreamResult(
                    userTranscript = parsedTranscript.ifBlank { "🎤 Voice message" },
                    replyText = finalReply,
                    modelUsed = modelId,
                    latencyMs = elapsed,
                    failoverNote = failoverNote
                )
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                failoverNote = "$label timed out"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                failoverNote = "$label audio fallback (${e.localizedMessage?.take(34) ?: "error"})"
                Log.w(TAG, "Native audio route $label failed, failing over", e)
            }
        }
        throw lastError ?: IllegalStateException("Live Voice audio failed across Gemini models.")
    }
}
