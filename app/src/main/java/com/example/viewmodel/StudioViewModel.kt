package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiProviderPreferencesStore
import com.example.ai.ExternalAiClient
import com.example.ai.GeminiAgentService
import com.example.ai.LocalAiProviderConfig
import com.example.data.ContextMemoryEngine
import com.example.data.ProjectRepository
import com.example.github.GitHubActionsRepository
import com.example.model.AgentMessage
import com.example.model.AgentRole
import com.example.model.AiModelCatalogItem
import com.example.model.AiProviderType
import com.example.model.BuildLogEntry
import com.example.model.BuildStepStatus
import com.example.model.CoArchitectTurn
import com.example.model.CodeEditProposal
import com.example.model.ContextMemoryItem
import com.example.model.ContextPacket
import com.example.model.DevProject
import com.example.model.DirectVoiceTurn
import com.example.model.GeminiModelOption
import com.example.model.GitHubArtifactItem
import com.example.model.GitHubRepoSummary
import com.example.model.GitHubUserProfile
import com.example.model.GitHubWorkflowRunItem
import com.example.model.InteractionMode
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.PlatformType
import com.example.model.ProjectFile
import com.example.model.ProviderStatus
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.ValidationState
import com.example.storage.LocalProjectLocation
import com.example.storage.LocalWorkspaceManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "StudioViewModel"

enum class StudioTab(val label: String) {
    HUB("Hub"),
    AGENT("Agent"),
    IDE("Code"),
    MEMORY("Memory"),
    ACTIONS("Actions")
}

data class ConsoleEntry(
    val level: String,
    val message: String
)

data class StudioTransientUiState(
    val selectedTab: StudioTab = StudioTab.HUB,
    val tabBackStack: List<StudioTab> = emptyList(),
    val activeProjectId: String? = null,
    val activeFileId: String? = null,
    val editorDraft: String = "",
    val editorUndoSnapshot: String? = null,
    val hasUnsavedChanges: Boolean = false,
    val showLivePreview: Boolean = false,
    val previewRefreshNonce: Int = 0,
    val consoleLogs: List<ConsoleEntry> = emptyList(),
    val selectedAgentRole: AgentRole = AgentRole.MOBILE_DEV,
    val selectedMode: InteractionMode = InteractionMode.AGENT,
    val isGeneratingProject: Boolean = false,
    val isStreamingAgent: Boolean = false,
    val streamingReplyText: String = "",
    val lastContextPacket: ContextPacket? = null,
    val buildPipelineLogs: List<BuildLogEntry> = emptyList(),
    val activeBuildSummary: String = "",
    val modelCatalog: List<AiModelCatalogItem> = GeminiModelOption.defaultCatalog(),
    val isSyncingOpenRouterModels: Boolean = false,
    val isSyncingOpenCodeModels: Boolean = false,
    val providerConfig: LocalAiProviderConfig = LocalAiProviderConfig(),
    val geminiKeyStatus: ProviderStatus = ProviderStatus(),
    val openRouterKeyStatus: ProviderStatus = ProviderStatus(),
    val openCodeStatus: ProviderStatus = ProviderStatus(),
    val voiceConversationMode: Boolean = false,
    val latestSpokenReply: Pair<Long, String>? = null,
    val coArchitectTurns: List<CoArchitectTurn> = emptyList(),
    val isCoArchitectThinking: Boolean = false,
    val coArchitectConfirmedSpec: String = "",
    val coArchitectRecommendedPlatform: PlatformType? = null,
    val coArchitectReadyToBuild: Boolean = false,
    val directVoiceTurns: List<DirectVoiceTurn> = emptyList(),
    val directVoiceStreamingText: String = "",
    val directVoiceLatencyMs: Long = 0L,
    val directVoiceLastModel: String = "",
    val isDirectVoiceThinking: Boolean = false,
    val directVoiceContinuous: Boolean = true,
    val directVoiceLatestReply: Pair<Long, String>? = null,
    val pendingAgentChatDraft: String = "",
    val standaloneProjectId: String? = null,
    val isCompressingMemory: Boolean = false,
    val githubUser: GitHubUserProfile? = null,
    val githubRepos: List<GitHubRepoSummary> = emptyList(),
    val githubRuns: List<GitHubWorkflowRunItem> = emptyList(),
    val githubArtifacts: List<GitHubArtifactItem> = emptyList(),
    val isGitHubBusy: Boolean = false,
    val statusBanner: String? = null,
    val errorBanner: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModel(
    private val projectRepository: ProjectRepository,
    private val geminiAgentService: GeminiAgentService,
    private val githubRepository: GitHubActionsRepository,
    private val aiProviderStore: AiProviderPreferencesStore,
    private val localWorkspaceManager: LocalWorkspaceManager,
    private val externalAiClient: ExternalAiClient = ExternalAiClient(),
    val currentUserId: String,
    private val initialDisplayName: String,
    private val initialEmail: String?,
    private val initialPhotoUrl: String?
) : ViewModel() {

    private val _ui = MutableStateFlow(StudioTransientUiState())
    val ui: StateFlow<StudioTransientUiState> = _ui.asStateFlow()
    private var activeVoiceJob: Job? = null

    private fun effectiveSelectedModelId(): String {
        val cfg = _ui.value.providerConfig
        if (!cfg.hasManualModelOverride) return GeminiModelOption.AUTO_FAST.modelId
        return (userProfileState.value as? UiState.Success)?.data?.preferredModel
            ?.ifBlank { GeminiModelOption.AUTO_FAST.modelId }
            ?: GeminiModelOption.AUTO_FAST.modelId
    }

    val userProfileState: StateFlow<UiState<UserProfile?>> =
        projectRepository.observeUserProfile(currentUserId)
            .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing profile", root)
                emit(UiState.Error(root.message ?: "Failed to load developer profile"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val projectsState: StateFlow<UiState<List<DevProject>>> =
        projectRepository.observeProjects(currentUserId)
            .map<List<DevProject>, UiState<List<DevProject>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing projects", root)
                emit(UiState.Error(root.message ?: "Failed to load projects"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val activeProject: StateFlow<DevProject?> = combine(
        projectsState,
        _ui.map { it.activeProjectId }
    ) { state, selectedId ->
        val list = (state as? UiState.Success)?.data.orEmpty()
        list.firstOrNull { it.id == selectedId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val projectFilesState: StateFlow<UiState<List<ProjectFile>>> = activeProject
        .flatMapLatest { project ->
            if (project == null || project.id.isBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                projectRepository.observeProjectFiles(currentUserId, project.id)
                    .map<List<ProjectFile>, UiState<List<ProjectFile>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load files"))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val projectMemoriesState: StateFlow<UiState<List<ContextMemoryItem>>> = activeProject
        .flatMapLatest { project ->
            if (project == null || project.id.isBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                projectRepository.observeProjectMemories(currentUserId, project.id)
                    .map<List<ContextMemoryItem>, UiState<List<ContextMemoryItem>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load memory"))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val projectMessagesState: StateFlow<UiState<List<AgentMessage>>> = activeProject
        .flatMapLatest { project ->
            if (project == null || project.id.isBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                projectRepository.observeProjectMessages(currentUserId, project.id)
                    .map<List<AgentMessage>, UiState<List<AgentMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        emit(UiState.Error((firestoreError ?: error).message ?: "Failed to load chat"))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val activeFile: StateFlow<ProjectFile?> = combine(
        projectFilesState,
        _ui.map { it.activeFileId }
    ) { state, selectedFileId ->
        val files = (state as? UiState.Success)?.data.orEmpty()
        files.firstOrNull { it.id == selectedFileId } ?: files.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    init {
        viewModelScope.launch {
            projectRepository.ensureUserProfile(initialDisplayName, initialEmail, initialPhotoUrl)
        }
        // Observe local BYOK AI provider keys, daily caches & settings
        viewModelScope.launch {
            aiProviderStore.configFlow.collect { cfg ->
                _ui.update { state ->
                    state.copy(
                        providerConfig = cfg,
                        modelCatalog = mergeDynamicCatalog(state.modelCatalog, cfg)
                    )
                }
            }
        }
        // Automatic 24-hour daily refresh for BOTH OpenRouter Free OSS and OpenCode Zen models
        viewModelScope.launch {
            val cfg = aiProviderStore.getConfig()
            val oneDayMs = 24L * 60L * 60L * 1000L
            val now = System.currentTimeMillis()
            if (cfg.cachedOpenRouterModels.isEmpty() || now - cfg.openRouterLastSyncedMs >= oneDayMs) {
                refreshOpenRouterFreeModels(silent = true)
            }
            if (cfg.cachedOpenCodeModels.isEmpty() || now - cfg.openCodeLastSyncedMs >= oneDayMs) {
                refreshOpenCodeModels(silent = true)
            }
        }
        viewModelScope.launch {
            val savedToken = githubRepository.getSavedToken()
            if (savedToken.isNotBlank()) {
                githubRepository.saveAndVerifyToken(savedToken).onSuccess { user ->
                    _ui.update { it.copy(githubUser = user) }
                    refreshGitHubReposInternal()
                }
            }
        }
        // Keep editor buffer synced when switching files if there are no unsaved edits
        viewModelScope.launch {
            activeFile.collect { file ->
                if (file != null) {
                    _ui.update { current ->
                        if (current.activeFileId != file.id || !current.hasUnsavedChanges) {
                            current.copy(
                                activeFileId = file.id,
                                editorDraft = file.content,
                                hasUnsavedChanges = false
                            )
                        } else current
                    }
                }
            }
        }
        // Automatically mirror active project files into local device folder so files stay up-to-date on phone
        viewModelScope.launch {
            combine(activeProject, projectFilesState) { project, filesUi ->
                project to (filesUi as? UiState.Success)?.data.orEmpty()
            }.collect { (project, files) ->
                if (project != null && files.isNotEmpty()) {
                    localWorkspaceManager.syncProjectToDevice(project, files)
                }
            }
        }
    }

    private fun mergeDynamicCatalog(
        existing: List<AiModelCatalogItem>,
        cfg: LocalAiProviderConfig
    ): List<AiModelCatalogItem> {
        val defaultAll = GeminiModelOption.defaultCatalog()
        val geminiPart = defaultAll.filter {
            it.provider == AiProviderType.FIREBASE_GEMINI || it.provider == AiProviderType.GEMINI_API_KEY
        }
        val liveOr = existing.filter { it.provider == AiProviderType.OPENROUTER }
        val openRouterPart = when {
            cfg.cachedOpenRouterModels.isNotEmpty() -> cfg.cachedOpenRouterModels
            liveOr.size > 10 -> liveOr
            else -> defaultAll.filter { it.provider == AiProviderType.OPENROUTER }
        }
        val liveOc = existing.filter { it.provider == AiProviderType.OPENCODE }
        val baseOpenCode = when {
            cfg.cachedOpenCodeModels.isNotEmpty() -> cfg.cachedOpenCodeModels
            liveOc.size > 2 -> liveOc
            else -> defaultAll.filter { it.provider == AiProviderType.OPENCODE }
        }
        val customId = "opencode/${cfg.openCodeModelId}"
        val openCodePart = if (baseOpenCode.any { it.id == customId }) {
            baseOpenCode
        } else {
            listOf(
                AiModelCatalogItem(
                    id = customId,
                    displayName = "OpenCode • ${cfg.openCodeModelId}",
                    provider = AiProviderType.OPENCODE,
                    badge = "Configured OSS",
                    description = "Endpoint: ${cfg.openCodeBaseUrl}"
                )
            ) + baseOpenCode
        }
        return (geminiPart + openRouterPart + openCodePart).distinctBy { it.id }
    }

    // --- Navigation & Smart Back Stack ---

    fun selectTab(tab: StudioTab) {
        _ui.update { state ->
            if (state.selectedTab == tab) return@update state
            val nextStack = (state.tabBackStack + state.selectedTab).takeLast(8)
            state.copy(
                selectedTab = tab,
                tabBackStack = nextStack
            )
        }
    }

    /**
     * Handles system Back intelligently:
     * 1) If in Live Preview inside Code IDE -> first exits preview back to Code Editor
     * 2) If on a secondary tab -> pops backstack (or returns to Hub Dashboard)
     * 3) Returns false ONLY when already on Hub Dashboard so MainActivity runs double-back guard.
     */
    fun handleInAppBack(): Boolean {
        val current = _ui.value
        if (current.selectedTab == StudioTab.IDE && current.showLivePreview) {
            _ui.update { it.copy(showLivePreview = false) }
            return true
        }
        if (current.selectedTab != StudioTab.HUB) {
            val prev = current.tabBackStack.lastOrNull() ?: StudioTab.HUB
            val remaining = if (current.tabBackStack.isNotEmpty()) {
                current.tabBackStack.dropLast(1)
            } else emptyList()
            _ui.update {
                it.copy(
                    selectedTab = prev,
                    tabBackStack = remaining
                )
            }
            return true
        }
        return false
    }

    fun clearBanners() {
        _ui.update { it.copy(statusBanner = null, errorBanner = null) }
    }

    fun showTransientBanner(msg: String) {
        _ui.update { it.copy(statusBanner = msg) }
    }

    // --- Live Build Pipeline Progress Feed ---

    private fun resetBuildPipeline(summary: String) {
        _ui.update {
            it.copy(
                activeBuildSummary = summary,
                buildPipelineLogs = listOf(
                    BuildLogEntry(
                        id = "step_${System.nanoTime()}",
                        title = "Starting Pipeline",
                        detail = summary,
                        status = BuildStepStatus.RUNNING
                    )
                )
            )
        }
    }

    private fun appendBuildStep(title: String, detail: String, status: BuildStepStatus) {
        _ui.update { state ->
            val updatedPrev = state.buildPipelineLogs.mapIndexed { idx, entry ->
                if (idx == state.buildPipelineLogs.lastIndex &&
                    entry.status == BuildStepStatus.RUNNING &&
                    entry.title != title
                ) {
                    entry.copy(status = BuildStepStatus.DONE)
                } else entry
            }
            val lastSame = updatedPrev.lastOrNull()?.title == title
            val nextList = if (lastSame) {
                updatedPrev.dropLast(1) + updatedPrev.last().copy(detail = detail, status = status)
            } else {
                (updatedPrev + BuildLogEntry(
                    id = "step_${System.nanoTime()}",
                    title = title,
                    detail = detail,
                    status = status
                )).takeLast(10)
            }
            state.copy(buildPipelineLogs = nextList)
        }
    }

    fun clearBuildPipelineLogs() {
        _ui.update { it.copy(buildPipelineLogs = emptyList(), activeBuildSummary = "") }
    }

    // --- Multi-Provider Model Hub, Key Validation & Daily OpenRouter Sync ---

    fun updatePreferredModelId(modelId: String) {
        viewModelScope.launch {
            val isAutoFast = modelId == GeminiModelOption.AUTO_FAST.modelId
            aiProviderStore.setManualModelOverride(!isAutoFast)
            projectRepository.updatePreferredModel(modelId)
                .onSuccess {
                    val label = _ui.value.modelCatalog.firstOrNull { it.id == modelId }?.displayName ?: modelId
                    _ui.update { it.copy(statusBanner = "Active model: $label") }
                }
                .onFailure { e ->
                    _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Could not update model") }
                }
        }
    }

    fun setAutoFailoverEnabled(enabled: Boolean) {
        viewModelScope.launch {
            aiProviderStore.setAutoFailover(enabled)
            _ui.update {
                it.copy(
                    statusBanner = if (enabled) {
                        "Auto-Failover ON: switches automatically on rate limits or errors"
                    } else {
                        "Auto-Failover OFF"
                    }
                )
            }
        }
    }

    fun saveAndValidateGeminiKey(rawKey: String) {
        viewModelScope.launch {
            val trimmed = rawKey.trim()
            if (trimmed.isBlank()) {
                aiProviderStore.saveGeminiApiKey("")
                _ui.update {
                    it.copy(
                        geminiKeyStatus = ProviderStatus(ValidationState.IDLE, "Cleared local Gemini key (built-in Gemini Cloud active)"),
                        statusBanner = "Cleared custom Gemini key; built-in Gemini Cloud remains active"
                    )
                }
                return@launch
            }
            _ui.update { it.copy(geminiKeyStatus = ProviderStatus(ValidationState.VALIDATING, "Validating Gemini API key...")) }
            externalAiClient.validateGeminiApiKey(trimmed)
                .onSuccess { msg ->
                    // Strictly saved ONLY after live HTTP validation succeeds
                    aiProviderStore.saveGeminiApiKey(trimmed)
                    _ui.update {
                        it.copy(
                            geminiKeyStatus = ProviderStatus(ValidationState.VALID, msg),
                            statusBanner = "Gemini API Key: $msg"
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update {
                        it.copy(
                            geminiKeyStatus = ProviderStatus(
                                ValidationState.INVALID,
                                "Not saved — ${err.localizedMessage ?: "Validation failed"}"
                            )
                        )
                    }
                }
        }
    }

    fun saveAndValidateOpenRouterKey(rawKey: String) {
        viewModelScope.launch {
            val trimmed = rawKey.trim()
            if (trimmed.isBlank()) {
                aiProviderStore.saveOpenRouterApiKey("")
                _ui.update {
                    it.copy(
                        openRouterKeyStatus = ProviderStatus(ValidationState.IDLE, "OpenRouter key cleared"),
                        statusBanner = "Cleared local OpenRouter key"
                    )
                }
                return@launch
            }
            _ui.update { it.copy(openRouterKeyStatus = ProviderStatus(ValidationState.VALIDATING, "Validating OpenRouter API key...")) }
            externalAiClient.validateOpenRouterKey(trimmed)
                .onSuccess { msg ->
                    // Strictly saved ONLY after live HTTP validation succeeds
                    aiProviderStore.saveOpenRouterApiKey(trimmed)
                    _ui.update {
                        it.copy(
                            openRouterKeyStatus = ProviderStatus(ValidationState.VALID, msg),
                            statusBanner = "OpenRouter: $msg"
                        )
                    }
                    refreshOpenRouterFreeModels(silent = false)
                }
                .onFailure { err ->
                    _ui.update {
                        it.copy(
                            openRouterKeyStatus = ProviderStatus(
                                ValidationState.INVALID,
                                "Not saved — ${err.localizedMessage ?: "Invalid OpenRouter key"}"
                            )
                        )
                    }
                }
        }
    }

    fun saveAndValidateOpenCode(baseUrl: String, apiKey: String, modelId: String) {
        viewModelScope.launch {
            _ui.update { it.copy(openCodeStatus = ProviderStatus(ValidationState.VALIDATING, "Validating OpenCode / OSS endpoint...")) }
            externalAiClient.validateOpenCodeEndpoint(baseUrl, apiKey)
                .onSuccess { (msg, liveModels) ->
                    // Strictly saved ONLY after live endpoint validation succeeds
                    aiProviderStore.saveOpenCodeSettings(baseUrl, apiKey, modelId)
                    if (liveModels.isNotEmpty()) {
                        aiProviderStore.saveOpenCodeDailyCache(liveModels, System.currentTimeMillis())
                    }
                    _ui.update {
                        it.copy(
                            openCodeStatus = ProviderStatus(ValidationState.VALID, msg),
                            statusBanner = "OpenCode: $msg"
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update {
                        it.copy(
                            openCodeStatus = ProviderStatus(
                                ValidationState.INVALID,
                                "Not saved — ${err.localizedMessage ?: "Endpoint validation failed"}"
                            )
                        )
                    }
                }
        }
    }

    fun refreshOpenRouterFreeModels(silent: Boolean = false) {
        viewModelScope.launch {
            _ui.update { it.copy(isSyncingOpenRouterModels = true) }
            val key = aiProviderStore.getConfig().openRouterApiKey
            externalAiClient.fetchOpenRouterFreeModels(key.ifBlank { null })
                .onSuccess { freeModels ->
                    aiProviderStore.saveOpenRouterDailyCache(freeModels, System.currentTimeMillis())
                    _ui.update { state ->
                        val updatedConfig = state.providerConfig.copy(
                            cachedOpenRouterModels = freeModels,
                            openRouterLastSyncedMs = System.currentTimeMillis()
                        )
                        state.copy(
                            isSyncingOpenRouterModels = false,
                            providerConfig = updatedConfig,
                            modelCatalog = mergeDynamicCatalog(state.modelCatalog, updatedConfig),
                            statusBanner = if (silent) state.statusBanner else "Daily Sync: ${freeModels.size} live free OpenRouter OSS models updated"
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update { state ->
                        state.copy(
                            isSyncingOpenRouterModels = false,
                            errorBanner = if (silent) state.errorBanner else (err.localizedMessage ?: "Failed to sync OpenRouter daily models")
                        )
                    }
                }
        }
    }

    fun refreshOpenCodeModels(silent: Boolean = false) {
        viewModelScope.launch {
            _ui.update { it.copy(isSyncingOpenCodeModels = true) }
            val cfg = aiProviderStore.getConfig()
            externalAiClient.fetchOpenCodeModels(cfg.openCodeBaseUrl, cfg.openCodeApiKey)
                .onSuccess { liveModels ->
                    if (liveModels.isNotEmpty()) {
                        aiProviderStore.saveOpenCodeDailyCache(liveModels, System.currentTimeMillis())
                    }
                    _ui.update { state ->
                        val updatedConfig = state.providerConfig.copy(
                            cachedOpenCodeModels = if (liveModels.isNotEmpty()) liveModels else state.providerConfig.cachedOpenCodeModels,
                            openCodeLastSyncedMs = System.currentTimeMillis()
                        )
                        state.copy(
                            isSyncingOpenCodeModels = false,
                            providerConfig = updatedConfig,
                            modelCatalog = mergeDynamicCatalog(state.modelCatalog, updatedConfig),
                            statusBanner = if (silent) state.statusBanner else "Daily Sync: ${liveModels.size} live OpenCode models updated"
                        )
                    }
                }
                .onFailure { err ->
                    _ui.update { state ->
                        state.copy(
                            isSyncingOpenCodeModels = false,
                            errorBanner = if (silent) state.errorBanner else (err.localizedMessage ?: "Failed to sync OpenCode models")
                        )
                    }
                }
        }
    }

    // --- Voice Conversation Controls ---

    fun toggleVoiceConversationMode(enabled: Boolean) {
        _ui.update { it.copy(voiceConversationMode = enabled) }
        viewModelScope.launch {
            aiProviderStore.setVoiceAutoSpeak(enabled)
        }
    }

    // --- Workspace Selection & Editor ---

    fun selectProject(projectId: String, switchToTab: StudioTab? = null) {
        _ui.update { state ->
            val targetTab = switchToTab ?: state.selectedTab
            val nextStack = if (targetTab != state.selectedTab) {
                (state.tabBackStack + state.selectedTab).takeLast(8)
            } else state.tabBackStack
            state.copy(
                activeProjectId = projectId,
                activeFileId = null,
                editorDraft = "",
                hasUnsavedChanges = false,
                consoleLogs = emptyList(),
                showLivePreview = (switchToTab == StudioTab.IDE),
                selectedTab = targetTab,
                tabBackStack = nextStack
            )
        }
    }

    fun selectFile(file: ProjectFile) {
        _ui.update {
            it.copy(
                activeFileId = file.id,
                editorDraft = file.content,
                editorUndoSnapshot = file.content,
                hasUnsavedChanges = false,
                showLivePreview = false
            )
        }
    }

    fun updateEditorDraft(newText: String) {
        _ui.update {
            it.copy(
                editorDraft = newText,
                hasUnsavedChanges = true
            )
        }
    }

    fun insertEditorSnippet(snippet: String) {
        _ui.update {
            it.copy(
                editorUndoSnapshot = it.editorDraft,
                editorDraft = it.editorDraft + snippet,
                hasUnsavedChanges = true
            )
        }
    }

    fun undoEditorDraft() {
        val snap = _ui.value.editorUndoSnapshot ?: return
        _ui.update {
            it.copy(
                editorDraft = snap,
                hasUnsavedChanges = true,
                statusBanner = "Reverted editor to previous checkpoint"
            )
        }
    }

    fun toggleLivePreview(show: Boolean) {
        _ui.update {
            it.copy(
                showLivePreview = show,
                previewRefreshNonce = if (show) it.previewRefreshNonce + 1 else it.previewRefreshNonce
            )
        }
    }

    fun refreshLivePreview() {
        _ui.update { it.copy(previewRefreshNonce = it.previewRefreshNonce + 1) }
    }

    fun appendConsoleLog(level: String, message: String) {
        _ui.update { state ->
            val updated = (state.consoleLogs + ConsoleEntry(level, message)).takeLast(40)
            state.copy(consoleLogs = updated)
        }
    }

    fun clearConsoleLogs() {
        _ui.update { it.copy(consoleLogs = emptyList()) }
    }

    fun setAgentRole(role: AgentRole) {
        _ui.update { it.copy(selectedAgentRole = role) }
    }

    fun setInteractionMode(mode: InteractionMode) {
        _ui.update { it.copy(selectedMode = mode) }
    }

    // --- Project Creation (Instant Template OR AI App Generator with Live Pipeline) ---

    fun createQuickStarterProject(
        name: String,
        description: String,
        platformType: PlatformType
    ) {
        viewModelScope.launch {
            _ui.update { it.copy(isGeneratingProject = true, errorBanner = null) }
            resetBuildPipeline("Creating starter workspace '$name'")
            appendBuildStep("Generating Starter Files", "index.html, styles.css, app.js, Compose & GitHub CI", BuildStepStatus.RUNNING)
            val files = ContextMemoryEngine.starterTemplateFiles(name, description, platformType)
            val memories = listOf(
                Triple(
                    MemoryCategory.ARCHITECTURE,
                    "Mobile-First Entry",
                    "index.html + styles.css + app.js drive instant live preview; MainAppScreen.kt mirrors native Compose UI."
                ),
                Triple(
                    MemoryCategory.RULE,
                    "Token Efficiency",
                    "Reuse file summaries and modify only targeted files via // FILE: blocks."
                )
            )
            appendBuildStep("Syncing Cloud Workspace", "Saving ${files.size} files & compressed memory", BuildStepStatus.RUNNING)
            projectRepository.createProject(
                name = name,
                description = description,
                platformType = platformType,
                techStack = platformType.defaultStack,
                memorySummary = "$name (${platformType.label}): $description. Includes live WebView app, Compose screen, and Android APK GitHub Actions workflow.",
                architectureRules = "Keep code modular, dark obsidian aesthetic, responsive touch targets >= 48px.",
                starterFiles = files,
                starterMemories = memories
            ).onSuccess { newId ->
                appendBuildStep("Workspace Ready", "Opening live app preview for '$name'", BuildStepStatus.DONE)
                _ui.update { state ->
                    state.copy(
                        isGeneratingProject = false,
                        activeProjectId = newId,
                        tabBackStack = (state.tabBackStack + state.selectedTab).takeLast(8),
                        selectedTab = StudioTab.IDE,
                        showLivePreview = true,
                        statusBanner = "Workspace '$name' ready!"
                    )
                }
            }.onFailure { e ->
                appendBuildStep("Creation Failed", e.localizedMessage ?: "Firestore error", BuildStepStatus.FAILED)
                _ui.update {
                    it.copy(
                        isGeneratingProject = false,
                        errorBanner = e.localizedMessage ?: "Failed to create project"
                    )
                }
            }
        }
    }

    fun generateAppWithGemini(
        ideaPrompt: String,
        platformType: PlatformType
    ) {
        if (ideaPrompt.isBlank()) return
        val selectedModelId = effectiveSelectedModelId()

        viewModelScope.launch {
            _ui.update {
                it.copy(
                    isGeneratingProject = true,
                    errorBanner = null,
                    statusBanner = null
                )
            }
            resetBuildPipeline("Building: ${ideaPrompt.take(70)}")

            try {
                val cfg = aiProviderStore.getConfig()
                val scaffold = geminiAgentService.generateProjectFromPrompt(
                    ideaPrompt = ideaPrompt,
                    platformType = platformType,
                    selectedModelId = selectedModelId,
                    catalog = _ui.value.modelCatalog,
                    providerConfig = cfg,
                    onProgress = { title, detail, status ->
                        appendBuildStep(title, detail, status)
                    }
                )

                appendBuildStep(
                    "Saving to Cloud Vault",
                    "Persisting ${scaffold.files.size} files & ${scaffold.memories.size} compressed facts...",
                    BuildStepStatus.RUNNING
                )

                projectRepository.createProject(
                    name = scaffold.name,
                    description = scaffold.description,
                    platformType = platformType,
                    techStack = scaffold.techStack,
                    memorySummary = scaffold.memorySummary,
                    architectureRules = scaffold.architectureRules,
                    starterFiles = scaffold.files,
                    starterMemories = scaffold.memories
                ).onSuccess { newId ->
                    appendBuildStep(
                        "Build Complete ✓",
                        "Launching '${scaffold.name}' (${scaffold.modelUsed})",
                        BuildStepStatus.DONE
                    )
                    val note = scaffold.failoverNote?.let { " • Auto-switched ($it)" }.orEmpty()
                    _ui.update { state ->
                        state.copy(
                            isGeneratingProject = false,
                            activeProjectId = newId,
                            tabBackStack = (state.tabBackStack + state.selectedTab).takeLast(8),
                            selectedTab = StudioTab.IDE,
                            showLivePreview = true,
                            statusBanner = "Built '${scaffold.name}' (${scaffold.files.size} files)$note"
                        )
                    }
                }.onFailure { e ->
                    appendBuildStep("Save Failed", e.localizedMessage ?: "Cloud error", BuildStepStatus.FAILED)
                    _ui.update {
                        it.copy(
                            isGeneratingProject = false,
                            errorBanner = e.localizedMessage ?: "Could not save generated project"
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                appendBuildStep("Timed Out", "All providers exceeded timeout window", BuildStepStatus.FAILED)
                _ui.update {
                    it.copy(
                        isGeneratingProject = false,
                        errorBanner = "Generation timed out. Retry or switch to Flash-Lite / OpenRouter Free."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI app generation failed", e)
                appendBuildStep("Build Error", e.localizedMessage ?: "Unknown failure", BuildStepStatus.FAILED)
                _ui.update {
                    it.copy(
                        isGeneratingProject = false,
                        errorBanner = e.localizedMessage ?: "AI app generation failed"
                    )
                }
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            projectRepository.deleteProject(projectId)
                .onSuccess {
                    _ui.update {
                        it.copy(
                            activeProjectId = if (it.activeProjectId == projectId) null else it.activeProjectId,
                            statusBanner = "Project deleted"
                        )
                    }
                }
                .onFailure { e ->
                    _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to delete project") }
                }
        }
    }

    // --- File Editor Operations ---

    fun saveCurrentFile() {
        val project = activeProject.value ?: return
        val file = activeFile.value ?: return
        val draft = _ui.value.editorDraft
        viewModelScope.launch {
            projectRepository.upsertProjectFile(
                projectId = project.id,
                existingFileId = file.id,
                filePath = file.path,
                language = file.language,
                content = draft
            ).onSuccess {
                _ui.update {
                    it.copy(
                        editorUndoSnapshot = draft,
                        hasUnsavedChanges = false,
                        previewRefreshNonce = it.previewRefreshNonce + 1,
                        statusBanner = "Saved ${file.path} & synced live preview"
                    )
                }
                recalculateProjectTokenStats(project)
            }.onFailure { e ->
                _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to save file") }
            }
        }
    }

    fun createNewFile(path: String, initialContent: String = "") {
        val project = activeProject.value ?: return
        val cleanPath = path.trim()
        if (cleanPath.isBlank()) return
        viewModelScope.launch {
            val lang = ContextMemoryEngine.inferLanguageFromPath(cleanPath)
            projectRepository.upsertProjectFile(
                projectId = project.id,
                existingFileId = null,
                filePath = cleanPath,
                language = lang,
                content = initialContent
            ).onSuccess { fileId ->
                _ui.update {
                    it.copy(
                        activeFileId = fileId,
                        editorDraft = initialContent,
                        hasUnsavedChanges = false,
                        showLivePreview = false,
                        statusBanner = "Created $cleanPath"
                    )
                }
                recalculateProjectTokenStats(project)
            }.onFailure { e ->
                _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to create file") }
            }
        }
    }

    fun deleteFile(file: ProjectFile) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            projectRepository.deleteProjectFile(project.id, file.id)
                .onSuccess {
                    _ui.update {
                        it.copy(
                            activeFileId = if (it.activeFileId == file.id) null else it.activeFileId,
                            statusBanner = "Deleted ${file.path}"
                        )
                    }
                    recalculateProjectTokenStats(project)
                }
                .onFailure { e ->
                    _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to delete file") }
                }
        }
    }

    // --- Multi-Provider AI Agent Chat + Voice + Live Pipeline ---

    fun sendAgentPrompt(promptText: String, fromVoice: Boolean = false) {
        val cleanPrompt = promptText.trim()
        val project = activeProject.value
        if (cleanPrompt.isBlank() || project == null || _ui.value.isStreamingAgent) return

        val files = (projectFilesState.value as? UiState.Success)?.data.orEmpty()
        val memories = (projectMemoriesState.value as? UiState.Success)?.data.orEmpty()
        val messages = (projectMessagesState.value as? UiState.Success)?.data.orEmpty()
        val currentFile = activeFile.value
        val role = _ui.value.selectedAgentRole
        val mode = _ui.value.selectedMode
        val selectedModelId = effectiveSelectedModelId()

        viewModelScope.launch {
            _ui.update {
                it.copy(
                    isStreamingAgent = true,
                    streamingReplyText = "",
                    errorBanner = null
                )
            }
            resetBuildPipeline("${role.label} (${mode.label}): ${cleanPrompt.take(55)}")

            projectRepository.addAgentMessage(
                projectId = project.id,
                role = MessageRole.USER,
                agentRole = role,
                mode = mode,
                content = cleanPrompt,
                modelUsed = selectedModelId,
                tokensUsed = ContextMemoryEngine.estimateTokens(cleanPrompt),
                tokensSaved = 0L
            )

            try {
                val cfg = aiProviderStore.getConfig()
                val result = geminiAgentService.streamAgentReply(
                    project = project,
                    files = files,
                    memories = memories,
                    recentMessages = messages,
                    activeFile = currentFile,
                    userPrompt = cleanPrompt,
                    agentRole = role,
                    mode = mode,
                    selectedModelId = selectedModelId,
                    catalog = _ui.value.modelCatalog,
                    providerConfig = cfg,
                    onProgress = { title, detail, status ->
                        appendBuildStep(title, detail, status)
                    }
                ) { partial ->
                    _ui.update { it.copy(streamingReplyText = partial) }
                }

                val totalTurnTokens = result.contextPacket.compressedTokens +
                    ContextMemoryEngine.estimateTokens(result.fullText)

                projectRepository.addAgentMessage(
                    projectId = project.id,
                    role = MessageRole.ASSISTANT,
                    agentRole = role,
                    mode = mode,
                    content = result.fullText,
                    modelUsed = result.modelUsed,
                    tokensUsed = totalTurnTokens,
                    tokensSaved = result.contextPacket.tokensSaved
                )
                projectRepository.recordTokenMetrics(
                    tokensUsedDelta = totalTurnTokens,
                    tokensSavedDelta = result.contextPacket.tokensSaved
                )

                val shouldSpeak = fromVoice || _ui.value.voiceConversationMode
                _ui.update {
                    it.copy(
                        isStreamingAgent = false,
                        streamingReplyText = "",
                        lastContextPacket = result.contextPacket,
                        latestSpokenReply = if (shouldSpeak) System.currentTimeMillis() to result.fullText else it.latestSpokenReply,
                        statusBanner = result.failoverNote?.let { note -> "Auto-switched to ${result.modelUsed} ($note)" } ?: it.statusBanner
                    )
                }
            } catch (e: TimeoutCancellationException) {
                appendBuildStep("Timed Out", "Try compressing memory or switching provider", BuildStepStatus.FAILED)
                _ui.update {
                    it.copy(
                        isStreamingAgent = false,
                        streamingReplyText = "",
                        errorBanner = "AI agent timed out across all fallback routes. Please retry."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent turn failed", e)
                appendBuildStep("Agent Error", e.localizedMessage ?: "Request failed", BuildStepStatus.FAILED)
                _ui.update {
                    it.copy(
                        isStreamingAgent = false,
                        streamingReplyText = "",
                        errorBanner = e.localizedMessage ?: "AI request failed"
                    )
                }
            }
        }
    }

    fun askAiToFixConsoleError(errorText: String) {
        _ui.update { state ->
            state.copy(
                selectedAgentRole = AgentRole.DEBUGGER,
                selectedMode = InteractionMode.EDIT,
                tabBackStack = (state.tabBackStack + state.selectedTab).takeLast(8),
                selectedTab = StudioTab.AGENT
            )
        }
        sendAgentPrompt("Fix this runtime error from Live Preview and output the updated file block:\n$errorText")
    }

    fun applyCodeProposal(proposal: CodeEditProposal, sourceMessageId: String? = null) {
        val project = activeProject.value ?: return
        val existingFiles = (projectFilesState.value as? UiState.Success)?.data.orEmpty()
        val match = existingFiles.firstOrNull { it.path.equals(proposal.path, ignoreCase = true) }

        viewModelScope.launch {
            projectRepository.upsertProjectFile(
                projectId = project.id,
                existingFileId = match?.id,
                filePath = proposal.path,
                language = proposal.language,
                content = proposal.content
            ).onSuccess { fileId ->
                if (!sourceMessageId.isNullOrBlank()) {
                    projectRepository.markMessageApplied(project.id, sourceMessageId, proposal.path)
                }
                _ui.update {
                    it.copy(
                        activeFileId = fileId,
                        editorDraft = proposal.content,
                        hasUnsavedChanges = false,
                        previewRefreshNonce = it.previewRefreshNonce + 1,
                        statusBanner = "Applied ${proposal.path} to live workspace"
                    )
                }
                recalculateProjectTokenStats(project)
            }.onFailure { e ->
                _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to apply code edit") }
            }
        }
    }

    // --- Context Memory Operations ---

    fun compressMemoryWithGemini() {
        val project = activeProject.value ?: return
        val files = (projectFilesState.value as? UiState.Success)?.data.orEmpty()
        val memories = (projectMemoriesState.value as? UiState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _ui.update { it.copy(isCompressingMemory = true, errorBanner = null) }
            try {
                val compressed = geminiAgentService.compressProjectMemory(project, files, memories)
                val fullTokens = files.sumOf { ContextMemoryEngine.estimateTokens(it.content) }
                val memTokens = ContextMemoryEngine.estimateTokens(
                    compressed.memorySummary + "\n" + compressed.architectureRules
                ) + memories.sumOf { it.tokenCost }

                projectRepository.updateProjectMemoryDigest(
                    projectId = project.id,
                    memorySummary = compressed.memorySummary,
                    architectureRules = compressed.architectureRules,
                    estimatedFullTokens = fullTokens,
                    compressedMemoryTokens = memTokens,
                    fileCount = files.size.toLong()
                )
                compressed.newFacts.forEach { (cat, title, fact) ->
                    val duplicate = memories.any { it.title.equals(title, ignoreCase = true) }
                    if (!duplicate) {
                        projectRepository.addMemoryItem(project.id, cat, title, fact, pinned = true)
                    }
                }
                _ui.update {
                    it.copy(
                        isCompressingMemory = false,
                        statusBanner = "Context Memory compressed! Future AI turns use ~${
                            if (fullTokens > 0) ((fullTokens - memTokens).coerceAtLeast(0) * 100 / fullTokens) else 0
                        }% fewer tokens."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Memory compression failed", e)
                _ui.update {
                    it.copy(
                        isCompressingMemory = false,
                        errorBanner = e.localizedMessage ?: "Failed to compress project memory"
                    )
                }
            }
        }
    }

    fun addManualMemory(category: MemoryCategory, title: String, fact: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            projectRepository.addMemoryItem(project.id, category, title, fact, pinned = true)
                .onSuccess {
                    _ui.update { it.copy(statusBanner = "Saved '$title' to persistent project memory") }
                    recalculateProjectTokenStats(project)
                }
                .onFailure { e ->
                    _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Could not save memory fact") }
                }
        }
    }

    fun toggleMemoryPin(item: ContextMemoryItem) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            projectRepository.toggleMemoryPin(project.id, item.id, !item.pinned)
        }
    }

    fun deleteMemory(item: ContextMemoryItem) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            projectRepository.deleteMemoryItem(project.id, item.id)
                .onSuccess { recalculateProjectTokenStats(project) }
        }
    }

    private fun recalculateProjectTokenStats(project: DevProject) {
        viewModelScope.launch {
            val files = (projectFilesState.value as? UiState.Success)?.data.orEmpty()
            val memories = (projectMemoriesState.value as? UiState.Success)?.data.orEmpty()
            val fullTokens = files.sumOf { ContextMemoryEngine.estimateTokens(it.content) }
            val compressedTokens = ContextMemoryEngine.estimateTokens(
                project.memorySummary + "\n" + project.architectureRules
            ) + memories.filter { it.pinned }.sumOf { it.tokenCost } + files.size * 18L

            projectRepository.updateProjectMemoryDigest(
                projectId = project.id,
                memorySummary = project.memorySummary,
                architectureRules = project.architectureRules,
                estimatedFullTokens = fullTokens,
                compressedMemoryTokens = compressedTokens,
                fileCount = files.size.toLong()
            )
        }
    }

    // --- GitHub Actions CI/CD Operations ---

    fun connectGitHubToken(token: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isGitHubBusy = true, errorBanner = null) }
            githubRepository.saveAndVerifyToken(token)
                .onSuccess { user ->
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            githubUser = user,
                            statusBanner = "Connected GitHub account @${user.login}"
                        )
                    }
                    refreshGitHubReposInternal()
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            errorBanner = e.localizedMessage ?: "GitHub connection failed"
                        )
                    }
                }
        }
    }

    fun disconnectGitHub() {
        viewModelScope.launch {
            githubRepository.disconnectGitHub()
            _ui.update {
                it.copy(
                    githubUser = null,
                    githubRepos = emptyList(),
                    githubRuns = emptyList(),
                    githubArtifacts = emptyList(),
                    statusBanner = "Disconnected local GitHub token"
                )
            }
        }
    }

    private suspend fun refreshGitHubReposInternal() {
        githubRepository.fetchUserRepos().onSuccess { repos ->
            _ui.update { it.copy(githubRepos = repos) }
        }
    }

    fun linkGitHubRepo(owner: String, repo: String, branch: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            projectRepository.updateProjectGithubLink(project.id, owner, repo, branch)
                .onSuccess {
                    _ui.update { it.copy(statusBanner = "Linked $owner/$repo ($branch)") }
                    refreshGitHubActionsRuns(owner, repo)
                }
                .onFailure { e ->
                    _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Could not save GitHub repo link") }
                }
        }
    }

    fun pushWorkspaceAndTriggerBuild(commitMessage: String = "Update from VibeCode OS Mobile IDE") {
        val project = activeProject.value ?: return
        val owner = project.githubOwner.orEmpty()
        val repo = project.githubRepo.orEmpty()
        val branch = project.githubBranch?.ifBlank { "main" } ?: "main"
        val files = (projectFilesState.value as? UiState.Success)?.data.orEmpty()

        if (owner.isBlank() || repo.isBlank()) {
            _ui.update { it.copy(errorBanner = "Link a GitHub repository first.") }
            return
        }

        viewModelScope.launch {
            _ui.update { it.copy(isGitHubBusy = true, errorBanner = null) }
            val hasWorkflow = files.any { it.path.endsWith(".yml") && it.path.contains(".github/workflows/") }
            val filesToPush = if (hasWorkflow) files else {
                val wfContent = ContextMemoryEngine.defaultAndroidWorkflowYaml(project.name)
                projectRepository.upsertProjectFile(
                    projectId = project.id,
                    existingFileId = null,
                    filePath = ".github/workflows/android-build.yml",
                    language = "yaml",
                    content = wfContent
                )
                files + ProjectFile(
                    path = ".github/workflows/android-build.yml",
                    language = "yaml",
                    content = wfContent
                )
            }

            githubRepository.pushFilesToRepo(owner, repo, branch, filesToPush, commitMessage)
                .onSuccess { count ->
                    githubRepository.triggerAndroidBuildWorkflow(owner, repo, branch)
                        .onSuccess {
                            _ui.update {
                                it.copy(
                                    isGitHubBusy = false,
                                    statusBanner = "Pushed $count files & triggered GitHub Actions Android APK build!"
                                )
                            }
                            refreshGitHubActionsRuns(owner, repo)
                        }
                        .onFailure { dispatchErr ->
                            _ui.update {
                                it.copy(
                                    isGitHubBusy = false,
                                    statusBanner = "Pushed $count files to $owner/$repo ($branch). ${dispatchErr.localizedMessage.orEmpty()}"
                                )
                            }
                            refreshGitHubActionsRuns(owner, repo)
                        }
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            errorBanner = e.localizedMessage ?: "Failed to push workspace to GitHub"
                        )
                    }
                }
        }
    }

    fun triggerBuildOnly() {
        val project = activeProject.value ?: return
        val owner = project.githubOwner.orEmpty()
        val repo = project.githubRepo.orEmpty()
        val branch = project.githubBranch?.ifBlank { "main" } ?: "main"
        if (owner.isBlank() || repo.isBlank()) return

        viewModelScope.launch {
            _ui.update { it.copy(isGitHubBusy = true, errorBanner = null) }
            githubRepository.triggerAndroidBuildWorkflow(owner, repo, branch)
                .onSuccess {
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            statusBanner = "Triggered android-build.yml on $owner/$repo ($branch)"
                        )
                    }
                    refreshGitHubActionsRuns(owner, repo)
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            errorBanner = e.localizedMessage ?: "Workflow dispatch failed"
                        )
                    }
                }
        }
    }

    fun refreshGitHubActionsRuns(ownerOverride: String? = null, repoOverride: String? = null) {
        val project = activeProject.value
        val owner = ownerOverride ?: project?.githubOwner.orEmpty()
        val repo = repoOverride ?: project?.githubRepo.orEmpty()
        if (owner.isBlank() || repo.isBlank()) return

        viewModelScope.launch {
            _ui.update { it.copy(isGitHubBusy = true, errorBanner = null) }
            githubRepository.fetchWorkflowRunsAndArtifacts(owner, repo)
                .onSuccess { (runs, artifacts) ->
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            githubRuns = runs,
                            githubArtifacts = artifacts
                        )
                    }
                }
                .onFailure { e ->
                    _ui.update {
                        it.copy(
                            isGitHubBusy = false,
                            errorBanner = e.localizedMessage ?: "Could not refresh GitHub Actions runs"
                        )
                    }
                }
        }
    }

    // --- Honest AI Co-Architect (Pre-Build Interactive Discovery) ---

    fun sendCoArchitectMessage(message: String, currentPlatform: PlatformType) {
        val clean = message.trim()
        if (clean.isBlank() || _ui.value.isCoArchitectThinking) return

        val selectedModelId = effectiveSelectedModelId()

        val userTurn = CoArchitectTurn(
            id = "ca_u_${System.nanoTime()}",
            isUser = true,
            text = clean
        )
        val priorHistory = _ui.value.coArchitectTurns
        _ui.update {
            it.copy(
                coArchitectTurns = priorHistory + userTurn,
                isCoArchitectThinking = true,
                errorBanner = null
            )
        }

        viewModelScope.launch {
            try {
                val cfg = aiProviderStore.getConfig()
                val reply = geminiAgentService.consultCoArchitect(
                    userMessage = clean,
                    history = priorHistory,
                    currentPlatform = currentPlatform,
                    selectedModelId = selectedModelId,
                    catalog = _ui.value.modelCatalog,
                    providerConfig = cfg
                )
                val aiTurn = CoArchitectTurn(
                    id = "ca_a_${System.nanoTime()}",
                    isUser = false,
                    text = reply.message,
                    feasibilityNote = reply.feasibilityVerdict,
                    beyondIdeas = reply.beyondIdeas,
                    architecturePoints = reply.architecturePoints,
                    questions = reply.questions,
                    quickReplies = reply.quickReplies,
                    readyToBuild = reply.readyToBuild,
                    confirmedSpec = reply.confirmedSpec,
                    recommendedPlatform = reply.recommendedPlatform,
                    modelUsed = reply.modelUsed
                )
                _ui.update { state ->
                    state.copy(
                        coArchitectTurns = state.coArchitectTurns + aiTurn,
                        isCoArchitectThinking = false,
                        coArchitectConfirmedSpec = reply.confirmedSpec,
                        coArchitectRecommendedPlatform = reply.recommendedPlatform,
                        coArchitectReadyToBuild = reply.readyToBuild,
                        statusBanner = reply.failoverNote?.let { "Auto-switched to ${reply.modelUsed} ($it)" }
                            ?: state.statusBanner
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Co-Architect error", e)
                _ui.update {
                    it.copy(
                        isCoArchitectThinking = false,
                        errorBanner = e.localizedMessage ?: "Co-Architect request failed"
                    )
                }
            }
        }
    }

    fun clearCoArchitectSession() {
        _ui.update {
            it.copy(
                coArchitectTurns = emptyList(),
                isCoArchitectThinking = false,
                coArchitectConfirmedSpec = "",
                coArchitectRecommendedPlatform = null,
                coArchitectReadyToBuild = false
            )
        }
    }

    // --- Autonomous Continuous Multi-Model Live Voice Conversation ---

    fun setDirectVoiceContinuous(enabled: Boolean) {
        _ui.update { it.copy(directVoiceContinuous = enabled) }
    }

    fun cancelDirectVoiceTurn() {
        activeVoiceJob?.cancel()
        activeVoiceJob = null
        _ui.update {
            it.copy(
                isDirectVoiceThinking = false,
                directVoiceStreamingText = ""
            )
        }
    }

    fun clearDirectVoiceSession() {
        cancelDirectVoiceTurn()
        _ui.update {
            it.copy(
                directVoiceTurns = emptyList(),
                directVoiceStreamingText = "",
                directVoiceLatencyMs = 0L,
                directVoiceLastModel = "",
                directVoiceLatestReply = null
            )
        }
    }

    fun sendDirectVoiceMessage(
        spokenText: String,
        preferredLocaleLabel: String,
        onSentenceReady: (String) -> Unit,
        onStreamComplete: () -> Unit
    ) {
        val clean = spokenText.trim()
        if (clean.isBlank()) {
            onStreamComplete()
            return
        }
        activeVoiceJob?.cancel()

        val selectedModelId = effectiveSelectedModelId()
        val userTurn = DirectVoiceTurn(
            id = "dv_u_${System.nanoTime()}",
            isUser = true,
            text = clean
        )
        val priorHistory = _ui.value.directVoiceTurns
        _ui.update {
            it.copy(
                directVoiceTurns = priorHistory + userTurn,
                directVoiceStreamingText = "",
                isDirectVoiceThinking = true,
                errorBanner = null
            )
        }

        activeVoiceJob = viewModelScope.launch {
            try {
                val cfg = aiProviderStore.getConfig()
                val result = geminiAgentService.streamDirectVoiceTurn(
                    spokenText = clean,
                    preferredLocaleLabel = preferredLocaleLabel,
                    history = priorHistory,
                    selectedModelId = selectedModelId,
                    catalog = _ui.value.modelCatalog,
                    providerConfig = cfg,
                    onDelta = { partial ->
                        _ui.update { it.copy(directVoiceStreamingText = partial) }
                    },
                    onSentenceReady = onSentenceReady
                )
                val aiTurn = DirectVoiceTurn(
                    id = "dv_a_${System.nanoTime()}",
                    isUser = false,
                    text = result.replyText,
                    modelUsed = result.modelUsed
                )
                _ui.update { state ->
                    state.copy(
                        directVoiceTurns = state.directVoiceTurns + aiTurn,
                        directVoiceStreamingText = "",
                        directVoiceLatencyMs = result.latencyMs,
                        directVoiceLastModel = result.modelUsed,
                        isDirectVoiceThinking = false,
                        directVoiceLatestReply = System.currentTimeMillis() to result.replyText,
                        statusBanner = result.failoverNote?.let { "Voice auto-switched to ${result.modelUsed} ($it)" }
                            ?: state.statusBanner
                    )
                }
                onStreamComplete()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Direct voice error", e)
                _ui.update {
                    it.copy(
                        isDirectVoiceThinking = false,
                        directVoiceStreamingText = "",
                        errorBanner = e.localizedMessage ?: "Live Voice failed"
                    )
                }
                onStreamComplete()
            }
        }
    }

    /**
     * Native Multimodal Gemini Live Audio turn: sends raw microphone audio directly to
     * Gemini 3.5 Flash-Lite for native Nepali, Nepanglish, English & Hindi understanding,
     * updating the user transcript live while streaming + speaking Gemini's reply simultaneously.
     */
    fun sendDirectVoiceAudio(
        audioBytes: ByteArray,
        preferredLocaleLabel: String,
        onSentenceReady: (String) -> Unit,
        onStreamComplete: () -> Unit
    ) {
        if (audioBytes.isEmpty()) {
            onStreamComplete()
            return
        }
        activeVoiceJob?.cancel()

        val placeholderId = "dv_u_${System.nanoTime()}"
        val placeholderTurn = DirectVoiceTurn(
            id = placeholderId,
            isUser = true,
            text = "🎤 Listening..."
        )
        val priorHistory = _ui.value.directVoiceTurns
        _ui.update {
            it.copy(
                directVoiceTurns = priorHistory + placeholderTurn,
                directVoiceStreamingText = "",
                isDirectVoiceThinking = true,
                errorBanner = null
            )
        }

        activeVoiceJob = viewModelScope.launch {
            try {
                val result = geminiAgentService.streamDirectVoiceAudioTurn(
                    audioBytes = audioBytes,
                    preferredLocaleLabel = preferredLocaleLabel,
                    history = priorHistory,
                    onUserTranscript = { heard ->
                        _ui.update { state ->
                            state.copy(
                                directVoiceTurns = state.directVoiceTurns.map { t ->
                                    if (t.id == placeholderId) t.copy(text = heard) else t
                                }
                            )
                        }
                    },
                    onDelta = { partial ->
                        _ui.update { it.copy(directVoiceStreamingText = partial) }
                    },
                    onSentenceReady = onSentenceReady
                )
                val aiTurn = DirectVoiceTurn(
                    id = "dv_a_${System.nanoTime()}",
                    isUser = false,
                    text = result.replyText,
                    modelUsed = result.modelUsed
                )
                _ui.update { state ->
                    val updatedTurns = state.directVoiceTurns.map { t ->
                        if (t.id == placeholderId) t.copy(text = result.userTranscript) else t
                    } + aiTurn
                    state.copy(
                        directVoiceTurns = updatedTurns,
                        directVoiceStreamingText = "",
                        directVoiceLatencyMs = result.latencyMs,
                        directVoiceLastModel = result.modelUsed,
                        isDirectVoiceThinking = false,
                        directVoiceLatestReply = System.currentTimeMillis() to result.replyText,
                        statusBanner = result.failoverNote?.let { "Voice switched to ${result.modelUsed}" }
                            ?: state.statusBanner
                    )
                }
                onStreamComplete()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Direct native audio voice error", e)
                _ui.update { state ->
                    state.copy(
                        directVoiceTurns = state.directVoiceTurns.filterNot { it.id == placeholderId },
                        directVoiceStreamingText = "",
                        isDirectVoiceThinking = false,
                        errorBanner = e.localizedMessage ?: "Live Voice audio failed"
                    )
                }
                onStreamComplete()
            }
        }
    }

    // --- Local Project Folders, Drawer Navigation & App Installation ---

    fun getProjectLocation(project: DevProject): LocalProjectLocation =
        localWorkspaceManager.getDisplayLocation(project)

    fun openProjectFileFromDrawer(project: DevProject, file: ProjectFile) {
        _ui.update { state ->
            val nextStack = if (state.selectedTab != StudioTab.IDE) {
                (state.tabBackStack + state.selectedTab).takeLast(8)
            } else state.tabBackStack
            state.copy(
                activeProjectId = project.id,
                activeFileId = file.id,
                editorDraft = file.content,
                editorUndoSnapshot = file.content,
                hasUnsavedChanges = false,
                showLivePreview = false,
                selectedTab = StudioTab.IDE,
                tabBackStack = nextStack
            )
        }
    }

    private suspend fun resolveFilesForProject(project: DevProject): List<ProjectFile> {
        if (activeProject.value?.id == project.id) {
            val loaded = (projectFilesState.value as? UiState.Success)?.data.orEmpty()
            if (loaded.isNotEmpty()) return loaded
        }
        return withTimeoutOrNull(8000L) {
            projectRepository.observeProjectFiles(currentUserId, project.id).first()
        }.orEmpty()
    }

    fun openProjectFolderOnDevice(project: DevProject) {
        viewModelScope.launch {
            val files = resolveFilesForProject(project)
            if (files.isEmpty()) {
                _ui.update { it.copy(errorBanner = "No files found yet for '${project.name}'.") }
                return@launch
            }
            localWorkspaceManager.exportToPublicDocuments(project, files)
                .onSuccess { exportedPath ->
                    localWorkspaceManager.openProjectFolderInFiles(project)
                        .onSuccess { msg ->
                            _ui.update { it.copy(statusBanner = msg) }
                        }
                        .onFailure { fallback ->
                            _ui.update {
                                it.copy(statusBanner = "Synced to $exportedPath (${files.size} files)")
                            }
                            Log.d(TAG, "System folder open fallback: ${fallback.message}")
                        }
                }
                .onFailure { e ->
                    _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Failed to sync local project folder") }
                }
        }
    }

    fun installProjectToHomeScreen(project: DevProject) {
        viewModelScope.launch {
            val files = resolveFilesForProject(project)
            if (files.isNotEmpty()) {
                localWorkspaceManager.syncProjectToDevice(project, files)
            }
            localWorkspaceManager.installAppToHomeScreen(project)
                .onSuccess { msg -> _ui.update { it.copy(statusBanner = msg) } }
                .onFailure { e -> _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Home screen install unavailable") } }
        }
    }

    fun openProjectInBrowser(project: DevProject) {
        viewModelScope.launch {
            val files = resolveFilesForProject(project)
            if (files.isEmpty()) {
                _ui.update { it.copy(errorBanner = "No files ready yet for '${project.name}'.") }
                return@launch
            }
            localWorkspaceManager.openStandaloneWebApp(project, files)
                .onSuccess { msg -> _ui.update { it.copy(statusBanner = msg) } }
                .onFailure { e -> _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Could not open standalone web app") } }
        }
    }

    fun exportProjectAsZip(project: DevProject) {
        viewModelScope.launch {
            val files = resolveFilesForProject(project)
            if (files.isEmpty()) {
                _ui.update { it.copy(errorBanner = "No files ready to export.") }
                return@launch
            }
            localWorkspaceManager.shareProjectZip(project, files)
                .onSuccess { msg -> _ui.update { it.copy(statusBanner = msg) } }
                .onFailure { e -> _ui.update { it.copy(errorBanner = e.localizedMessage ?: "Could not export ZIP") } }
        }
    }

    fun launchStandaloneShortcut(projectId: String) {
        _ui.update {
            it.copy(
                activeProjectId = projectId,
                standaloneProjectId = projectId,
                selectedTab = StudioTab.IDE,
                showLivePreview = true
            )
        }
    }

    fun exitStandaloneMode() {
        _ui.update { it.copy(standaloneProjectId = null) }
    }

    /**
     * Routes any query or AI response directly into the AI Agent Chat composer (or executes it
     * if a workspace is open), giving seamless Copy & Send-to-Chat workflow everywhere.
     */
    fun sendTextToAgentChat(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        if (activeProject.value != null) {
            _ui.update { state ->
                val nextStack = if (state.selectedTab != StudioTab.AGENT) {
                    (state.tabBackStack + state.selectedTab).takeLast(8)
                } else state.tabBackStack
                state.copy(
                    pendingAgentChatDraft = clean,
                    selectedTab = StudioTab.AGENT,
                    tabBackStack = nextStack,
                    statusBanner = "Sent to AI Agent Chat"
                )
            }
        } else {
            // No active project yet — send into Co-Architect discussion cleanly
            _ui.update {
                it.copy(
                    pendingAgentChatDraft = clean,
                    statusBanner = "Loaded into Co-Architect — create/open a workspace to chat in Agent tab"
                )
            }
        }
    }

    fun consumePendingAgentChatDraft() {
        _ui.update { it.copy(pendingAgentChatDraft = "") }
    }
}
