package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class PlatformType(val label: String, val defaultStack: String) {
    ANDROID_APP("Android App", "Kotlin, Jetpack Compose, HTML5 Live Preview"),
    WEB_PWA("Mobile Web / PWA", "HTML5, CSS3, Modern JavaScript"),
    FULLSTACK_API("Full-Stack App", "Mobile UI, REST API, Cloud Firestore"),
    FLUTTER_APP("Cross-Platform", "Dart / Flutter + Live Mobile Prototype");

    companion object {
        fun fromRaw(raw: String?): PlatformType =
            entries.firstOrNull { it.name == raw } ?: ANDROID_APP
    }
}

enum class MemoryCategory(val label: String) {
    ARCHITECTURE("Architecture"),
    DECISION("Decision"),
    API_CONTRACT("API Contract"),
    BUG_FIX("Bug Fix"),
    RULE("Coding Rule"),
    FILE_INDEX("File Index");

    companion object {
        fun fromRaw(raw: String?): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: ARCHITECTURE
    }
}

enum class AgentRole(val label: String, val specialty: String) {
    ORCHESTRATOR("Orchestrator", "Full-project planning, delegation, and clean multi-file code"),
    ARCHITECT("Architect", "System design, data schemas, and modular architecture"),
    MOBILE_DEV("Mobile Dev", "Android Compose, responsive mobile apps, and live HTML/JS apps"),
    UI_DESIGNER("UI Designer", "High-craft interfaces, typography, micro-interactions, and CSS"),
    DEVOPS("DevOps CI", "GitHub Actions workflows, Gradle APK builds, and release automation"),
    DEBUGGER("Debugger", "Root-cause diagnostics, console error analysis, and safe patches");

    companion object {
        fun fromRaw(raw: String?): AgentRole =
            entries.firstOrNull { it.name == raw } ?: ORCHESTRATOR
    }
}

enum class InteractionMode(val label: String, val hint: String) {
    AGENT("Agent", "Build features & output ready-to-apply code files"),
    PLAN("Plan", "Create architecture & step-by-step spec before coding"),
    EDIT("Edit", "Targeted refactor on the currently open file"),
    ASK("Ask", "Explain code or answer questions without file edits");

    companion object {
        fun fromRaw(raw: String?): InteractionMode =
            entries.firstOrNull { it.name == raw } ?: AGENT
    }
}

enum class MessageRole {
    USER, ASSISTANT, SYSTEM;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: ASSISTANT
    }
}

enum class AiProviderType(val label: String, val badge: String) {
    FIREBASE_GEMINI("Gemini Cloud", "Built-in"),
    GEMINI_API_KEY("Gemini API Key", "BYOK"),
    OPENROUTER("OpenRouter OSS", "Free Daily"),
    OPENCODE("OpenCode / Custom", "OSS Free")
}

data class AiModelCatalogItem(
    val id: String,
    val displayName: String,
    val provider: AiProviderType,
    val badge: String,
    val description: String,
    val isFree: Boolean = true
)

enum class ValidationState {
    IDLE, VALIDATING, VALID, INVALID
}

data class ProviderStatus(
    val state: ValidationState = ValidationState.IDLE,
    val message: String = ""
)

enum class BuildStepStatus {
    RUNNING, DONE, SWITCHED, FAILED
}

data class BuildLogEntry(
    val id: String,
    val title: String,
    val detail: String = "",
    val status: BuildStepStatus = BuildStepStatus.RUNNING
)

data class CoArchitectTurn(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val feasibilityNote: String = "",
    val beyondIdeas: List<String> = emptyList(),
    val architecturePoints: List<String> = emptyList(),
    val questions: List<String> = emptyList(),
    val quickReplies: List<String> = emptyList(),
    val readyToBuild: Boolean = false,
    val confirmedSpec: String = "",
    val recommendedPlatform: PlatformType? = null,
    val modelUsed: String = ""
)

data class CoArchitectReply(
    val message: String,
    val feasibilityVerdict: String,
    val beyondIdeas: List<String>,
    val architecturePoints: List<String>,
    val questions: List<String>,
    val quickReplies: List<String>,
    val readyToBuild: Boolean,
    val confirmedSpec: String,
    val recommendedPlatform: PlatformType,
    val modelUsed: String,
    val failoverNote: String? = null
)

data class DirectVoiceTurn(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val modelUsed: String = ""
)

enum class GeminiModelOption(
    val modelId: String,
    val displayName: String,
    val badge: String,
    val description: String
) {
    AUTO_FAST(
        modelId = "auto-fastest",
        displayName = "Auto (Fastest)",
        badge = "Auto • Fastest",
        description = "Auto-selects the lowest-latency model (Gemini 3.5 Flash-Lite MINIMAL) with smart failover"
    ),
    FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        displayName = "Gemini 3.5 Flash-Lite",
        badge = "Ultra-Fast",
        description = "Lowest-latency model for live voice, instant chat, quick edits & fast app builds"
    ),
    HYDROGEN(
        modelId = "gemini-4-hydrogen",
        displayName = "Gemini 4 Hydrogen",
        badge = "Flagship",
        description = "High-intelligence flagship coding model with automatic fast failover"
    ),
    FLASH_38(
        modelId = "gemini-3.8-flash",
        displayName = "Gemini 3.8 Flash",
        badge = "Balanced",
        description = "Strong general-purpose coding and architecture planning"
    ),
    ARGON(
        modelId = "gemini-4-argon",
        displayName = "Gemini 4 Argon",
        badge = "Deep Pro",
        description = "Advanced reasoning & complex multi-file architecture (Blaze/BYOK)"
    );

    companion object {
        fun fromModelId(id: String?): GeminiModelOption =
            entries.firstOrNull { it.modelId == id } ?: AUTO_FAST

        fun defaultCatalog(): List<AiModelCatalogItem> = listOf(
            // --- Auto-Fastest Low-Latency Router + Latest Google Gemini Models ---
            AiModelCatalogItem(
                id = AUTO_FAST.modelId,
                displayName = AUTO_FAST.displayName,
                provider = AiProviderType.FIREBASE_GEMINI,
                badge = "Auto • Low Latency",
                description = AUTO_FAST.description
            ),
            AiModelCatalogItem(
                id = FLASH_LITE.modelId,
                displayName = FLASH_LITE.displayName,
                provider = AiProviderType.FIREBASE_GEMINI,
                badge = "Ultra-Fast • Free",
                description = FLASH_LITE.description
            ),
            AiModelCatalogItem(
                id = HYDROGEN.modelId,
                displayName = HYDROGEN.displayName,
                provider = AiProviderType.FIREBASE_GEMINI,
                badge = "Flagship • Free",
                description = HYDROGEN.description
            ),
            AiModelCatalogItem(
                id = FLASH_38.modelId,
                displayName = FLASH_38.displayName,
                provider = AiProviderType.FIREBASE_GEMINI,
                badge = "Balanced",
                description = FLASH_38.description
            ),
            AiModelCatalogItem(
                id = ARGON.modelId,
                displayName = ARGON.displayName,
                provider = AiProviderType.FIREBASE_GEMINI,
                badge = "Pro Reasoning",
                description = ARGON.description,
                isFree = false
            ),
            AiModelCatalogItem(
                id = "gemini-2.5-pro",
                displayName = "Gemini 2.5 Pro (API Key)",
                provider = AiProviderType.GEMINI_API_KEY,
                badge = "BYOK Pro",
                description = "Deep coding & architecture via your personal Gemini API key"
            ),
            AiModelCatalogItem(
                id = "gemini-2.5-flash",
                displayName = "Gemini 2.5 Flash (API Key)",
                provider = AiProviderType.GEMINI_API_KEY,
                badge = "BYOK Fast",
                description = "High-throughput coding & chat via your personal Gemini API key"
            ),

            // --- OpenRouter Daily Free Open-Source Models (Live-synced every 24h) ---
            AiModelCatalogItem(
                id = "openrouter/free",
                displayName = "OpenRouter Free Auto-Router",
                provider = AiProviderType.OPENROUTER,
                badge = "Daily Auto Free",
                description = "Automatically picks the best live free open-source model every day"
            ),
            AiModelCatalogItem(
                id = "qwen/qwen3-coder:free",
                displayName = "Qwen3 Coder 480B (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Coding OSS",
                description = "Flagship open-source coding & agentic refactor model on OpenRouter"
            ),
            AiModelCatalogItem(
                id = "qwen/qwen3-235b-a22b:free",
                displayName = "Qwen3 235B A22B (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "MoE Free",
                description = "Large mixture-of-experts open-source reasoning & coding model"
            ),
            AiModelCatalogItem(
                id = "qwen/qwen-2.5-coder-32b-instruct:free",
                displayName = "Qwen 2.5 Coder 32B (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Coding OSS",
                description = "Fast 32B specialist for Kotlin, JS, HTML/CSS & bug fixes"
            ),
            AiModelCatalogItem(
                id = "deepseek/deepseek-r1:free",
                displayName = "DeepSeek R1 (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Reasoning OSS",
                description = "Top open-source chain-of-thought debugging & architecture model"
            ),
            AiModelCatalogItem(
                id = "deepseek/deepseek-r1-0528:free",
                displayName = "DeepSeek R1 0528 (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Latest R1",
                description = "Updated DeepSeek R1 release with stronger code synthesis"
            ),
            AiModelCatalogItem(
                id = "deepseek/deepseek-chat-v3-0324:free",
                displayName = "DeepSeek V3 0324 (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Coding V3",
                description = "High-speed general coding & UI generation open-weights model"
            ),
            AiModelCatalogItem(
                id = "meta-llama/llama-4-maverick:free",
                displayName = "Llama 4 Maverick (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Meta Latest",
                description = "Meta's latest multimodal MoE open-weights coding model"
            ),
            AiModelCatalogItem(
                id = "meta-llama/llama-4-scout:free",
                displayName = "Llama 4 Scout (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Long Context",
                description = "Ultra-long context open-weights model for big repositories"
            ),
            AiModelCatalogItem(
                id = "meta-llama/llama-3.3-70b-instruct:free",
                displayName = "Llama 3.3 70B Instruct (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Meta OSS",
                description = "Fast, reliable 70B open-source instruction & code model"
            ),
            AiModelCatalogItem(
                id = "mistralai/devstral-small:free",
                displayName = "Mistral Devstral Small (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Agentic Code",
                description = "Purpose-built software engineering & repo editing OSS model"
            ),
            AiModelCatalogItem(
                id = "mistralai/mistral-small-3.1-24b-instruct:free",
                displayName = "Mistral Small 3.1 24B (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Mistral OSS",
                description = "Low-latency multilingual & coding model on OpenRouter free tier"
            ),
            AiModelCatalogItem(
                id = "google/gemma-3-27b-it:free",
                displayName = "Gemma 3 27B IT (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Google OSS",
                description = "Open-weights Gemma 3 27B instruction model via OpenRouter"
            ),
            AiModelCatalogItem(
                id = "nvidia/llama-3.1-nemotron-ultra-253b-v1:free",
                displayName = "Nemotron Ultra 253B (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "NVIDIA OSS",
                description = "253B open-source model tuned for complex coding & logic"
            ),
            AiModelCatalogItem(
                id = "moonshotai/kimi-vl-a3b-thinking:free",
                displayName = "Kimi VL Thinking (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Thinking Free",
                description = "Compact thinking open-source model for rapid coding steps"
            ),
            AiModelCatalogItem(
                id = "nousresearch/deephermes-3-llama-3-8b-preview:free",
                displayName = "DeepHermes 3 8B (Free)",
                provider = AiProviderType.OPENROUTER,
                badge = "Fast OSS",
                description = "Ultra-lightweight open-source model for instant responses"
            ),

            // --- OpenCode Zen Daily Free Open-Source Models (Live-synced every 24h) ---
            AiModelCatalogItem(
                id = "opencode/big-pickle",
                displayName = "OpenCode Big Pickle (Free)",
                provider = AiProviderType.OPENCODE,
                badge = "OpenCode Free",
                description = "OpenCode Zen flagship free stealth coding model"
            ),
            AiModelCatalogItem(
                id = "opencode/gpt-5-nano",
                displayName = "OpenCode GPT-5 Nano (Free)",
                provider = AiProviderType.OPENCODE,
                badge = "OpenCode Fast",
                description = "Fast free coding model via OpenCode Zen endpoint"
            ),
            AiModelCatalogItem(
                id = "opencode/grok-code",
                displayName = "OpenCode Grok Code (Free)",
                provider = AiProviderType.OPENCODE,
                badge = "OpenCode Code",
                description = "Specialized code-generation model on OpenCode Zen"
            ),
            AiModelCatalogItem(
                id = "opencode/kimi-k2.5-free",
                displayName = "OpenCode Kimi K2.5 (Free)",
                provider = AiProviderType.OPENCODE,
                badge = "Daily OSS",
                description = "Agentic open-source coding model on OpenCode Zen free tier"
            ),
            AiModelCatalogItem(
                id = "opencode/glm-4.7-free",
                displayName = "OpenCode GLM 4.7 (Free)",
                provider = AiProviderType.OPENCODE,
                badge = "Daily OSS",
                description = "Multilingual open-source engineering model via OpenCode"
            ),
            AiModelCatalogItem(
                id = "opencode/minimax-m2.5-free",
                displayName = "OpenCode MiniMax M2.5 (Free)",
                provider = AiProviderType.OPENCODE,
                badge = "Daily OSS",
                description = "Fast free coding & tool-use model on OpenCode Zen"
            )
        )
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Developer",
    val email: String? = null,
    val photoUrl: String? = null,
    val preferredModel: String = GeminiModelOption.AUTO_FAST.modelId,
    val tokensSavedTotal: Long = 0L,
    val tokensUsedTotal: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DevProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val platformType: String = PlatformType.ANDROID_APP.name,
    val techStack: String = PlatformType.ANDROID_APP.defaultStack,
    val githubOwner: String? = null,
    val githubRepo: String? = null,
    val githubBranch: String? = null,
    val memorySummary: String = "",
    val architectureRules: String = "",
    val estimatedFullTokens: Long = 0L,
    val compressedMemoryTokens: Long = 0L,
    val fileCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val platform: PlatformType get() = PlatformType.fromRaw(platformType)
    val hasGithubLink: Boolean get() = !githubOwner.isNullOrBlank() && !githubRepo.isNullOrBlank()
    val tokenSavingsPercent: Int
        get() {
            if (estimatedFullTokens <= 0L) return 0
            val saved = (estimatedFullTokens - compressedMemoryTokens).coerceAtLeast(0L)
            return ((saved * 100L) / estimatedFullTokens).toInt().coerceIn(0, 99)
        }
}

@Keep
@IgnoreExtraProperties
data class ProjectFile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val path: String = "",
    val language: String = "text",
    val content: String = "",
    val summary: String = "",
    val tokenEstimate: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ContextMemoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val category: String = MemoryCategory.ARCHITECTURE.name,
    val title: String = "",
    val fact: String = "",
    val pinned: Boolean = true,
    val tokenCost: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val categoryEnum: MemoryCategory get() = MemoryCategory.fromRaw(category)
}

@Keep
@IgnoreExtraProperties
data class AgentMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val role: String = MessageRole.ASSISTANT.name,
    val agentRole: String = AgentRole.ORCHESTRATOR.name,
    val mode: String = InteractionMode.AGENT.name,
    val content: String = "",
    val modelUsed: String = "",
    val tokensUsed: Long = 0L,
    val tokensSaved: Long = 0L,
    val appliedFilePath: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val roleEnum: MessageRole get() = MessageRole.fromRaw(role)
    val agentRoleEnum: AgentRole get() = AgentRole.fromRaw(agentRole)
    val modeEnum: InteractionMode get() = InteractionMode.fromRaw(mode)
}

data class CodeEditProposal(
    val path: String,
    val language: String,
    val content: String
)

data class ContextPacket(
    val systemPrompt: String,
    val fullRepoTokens: Long,
    val compressedTokens: Long,
    val tokensSaved: Long,
    val savingsPercent: Int,
    val includedFiles: List<String>,
    val includedMemoriesCount: Int
)

data class GitHubUserProfile(
    val login: String,
    val name: String?,
    val avatarUrl: String?
)

data class GitHubRepoSummary(
    val id: Long,
    val name: String,
    val fullName: String,
    val ownerLogin: String,
    val defaultBranch: String,
    val isPrivate: Boolean,
    val htmlUrl: String
)

data class GitHubWorkflowRunItem(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val branch: String,
    val commitSha: String,
    val htmlUrl: String,
    val updatedAt: String
)

data class GitHubArtifactItem(
    val id: Long,
    val name: String,
    val sizeInBytes: Long,
    val expired: Boolean,
    val runHtmlUrl: String
)
