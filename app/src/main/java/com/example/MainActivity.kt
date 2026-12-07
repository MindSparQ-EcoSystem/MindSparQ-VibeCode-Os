package com.example

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.AiProviderPreferencesStore
import com.example.ai.ExternalAiClient
import com.example.ai.GeminiAgentService
import com.example.auth.authStateFlow
import com.example.auth.signOutFromVibeCode
import com.example.core.configureAppCheck
import com.example.data.ProjectRepository
import com.example.github.GitHubActionsRepository
import com.example.github.GitHubPreferencesStore
import com.example.model.DevProject
import com.example.model.GeminiModelOption
import com.example.model.InteractionMode
import com.example.model.PlatformType
import com.example.model.UiState
import com.example.storage.LocalWorkspaceManager
import com.example.ui.components.InstallAppDialog
import com.example.ui.components.MindSparQCompanyDialog
import com.example.ui.components.ModelHubDialog
import com.example.ui.components.ModelHubTab
import com.example.ui.components.VoiceLiveModal
import com.example.ui.components.WorkspaceDrawerContent
import com.example.ui.screens.AgentStudioScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CodeIdeScreen
import com.example.ui.screens.ContextMemoryScreen
import com.example.ui.screens.GitHubActionsScreen
import com.example.ui.screens.ProjectHubScreen
import com.example.ui.screens.StandaloneAppRunnerScreen
import com.example.ui.theme.VibeCodeTheme
import com.example.viewmodel.StudioTab
import com.example.viewmodel.StudioViewModel
import com.example.voice.rememberVoiceConversationController
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val shortcutProjectIdFlow = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        // Must run before any Firebase AI / Firestore SDK calls
        configureAppCheck(this, intent)
        handleShortcutIntent(intent)

        setContent {
            VibeCodeTheme(darkTheme = true) {
                val launchProjectId by shortcutProjectIdFlow.collectAsStateWithLifecycle()
                VibeCodeRoot(
                    shortcutProjectId = launchProjectId,
                    onConsumeShortcut = { shortcutProjectIdFlow.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        val projectId = intent?.getStringExtra(LocalWorkspaceManager.EXTRA_LAUNCH_PROJECT_ID)
        if (!projectId.isNullOrBlank()) {
            shortcutProjectIdFlow.value = projectId
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun VibeCodeRoot(
    shortcutProjectId: String?,
    onConsumeShortcut: () -> Unit
) {
    val authUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        val currentUser = authUser
        if (currentUser == null) {
            AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
        } else {
            key(currentUser.uid) {
                VibeCodeStudioShell(
                    user = currentUser,
                    shortcutProjectId = shortcutProjectId,
                    onConsumeShortcut = onConsumeShortcut
                )
            }
        }
    }
}

private fun StudioTab.iconVector(): ImageVector = when (this) {
    StudioTab.HUB -> Icons.Filled.Dashboard
    StudioTab.AGENT -> Icons.Filled.AutoAwesome
    StudioTab.IDE -> Icons.Filled.Code
    StudioTab.MEMORY -> Icons.Filled.Memory
    StudioTab.ACTIONS -> Icons.Filled.RocketLaunch
}

@Composable
private fun VibeCodeStudioShell(
    user: FirebaseUser,
    shortcutProjectId: String?,
    onConsumeShortcut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val voiceController = rememberVoiceConversationController()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val viewModel: StudioViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY]!!
                val externalClient = ExternalAiClient()
                StudioViewModel(
                    projectRepository = ProjectRepository(app),
                    geminiAgentService = GeminiAgentService(externalClient),
                    githubRepository = GitHubActionsRepository(GitHubPreferencesStore(app)),
                    aiProviderStore = AiProviderPreferencesStore(app),
                    localWorkspaceManager = LocalWorkspaceManager(app),
                    externalAiClient = externalClient,
                    currentUserId = user.uid,
                    initialDisplayName = user.displayName ?: "Developer",
                    initialEmail = user.email,
                    initialPhotoUrl = user.photoUrl?.toString()
                )
            }
        }
    )

    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val userProfileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val projectFilesState by viewModel.projectFilesState.collectAsStateWithLifecycle()
    val activeFile by viewModel.activeFile.collectAsStateWithLifecycle()
    val projectMemoriesState by viewModel.projectMemoriesState.collectAsStateWithLifecycle()
    val projectMessagesState by viewModel.projectMessagesState.collectAsStateWithLifecycle()

    // Shell-level dialogs: Upfront API Keys / Model Hub, Live Voice Studio, Install App, and MindSparQ Company Profile
    var modelDialogInitialTab by remember { mutableStateOf<ModelHubTab?>(null) }
    var showLiveVoiceModal by remember { mutableStateOf(false) }
    var installDialogProject by remember { mutableStateOf<DevProject?>(null) }
    var showMindSparQDialog by remember { mutableStateOf(false) }

    // Launch fullscreen standalone mode when opened from an installed Home Screen app icon
    LaunchedEffect(shortcutProjectId) {
        if (!shortcutProjectId.isNullOrBlank()) {
            viewModel.launchStandaloneShortcut(shortcutProjectId)
            onConsumeShortcut()
        }
    }

    // Smart Back Navigation: Standalone Mode -> Drawer -> Voice -> Live Preview -> Code -> Previous Tab -> Hub -> Double-Back
    var lastHubBackPressMs by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = true) {
        if (ui.standaloneProjectId != null) {
            viewModel.exitStandaloneMode()
            return@BackHandler
        }
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
            return@BackHandler
        }
        if (voiceController.isListening) {
            voiceController.stopListening()
            return@BackHandler
        }
        val handledInternally = viewModel.handleInAppBack()
        if (!handledInternally) {
            val now = System.currentTimeMillis()
            if (now - lastHubBackPressMs <= 2200L) {
                context.findActivity()?.moveTaskToBack(true)
            } else {
                lastHubBackPressMs = now
                viewModel.showTransientBanner("Press Back again to minimize VibeCode OS")
            }
        }
    }

    LaunchedEffect(ui.statusBanner) {
        if (ui.statusBanner != null) {
            delay(3800L)
            viewModel.clearBanners()
        }
    }

    val handleSignOut: () -> Unit = {
        voiceController.stopSpeaking()
        voiceController.stopListening()
        signOutFromVibeCode(
            credentialManager = credentialManager,
            scope = scope
        )
    }

    // Standalone Installed App Mode (launched from Home Screen pinned icon)
    if (ui.standaloneProjectId != null) {
        StandaloneAppRunnerScreen(
            project = activeProject,
            filesState = projectFilesState,
            refreshNonce = ui.previewRefreshNonce,
            onRefresh = viewModel::refreshLivePreview,
            onOpenInStudio = viewModel::exitStandaloneMode
        )
        return
    }

    val profile = (userProfileState as? UiState.Success)?.data
    val selectedModelId = if (!ui.providerConfig.hasManualModelOverride) {
        GeminiModelOption.AUTO_FAST.modelId
    } else {
        profile?.preferredModel ?: GeminiModelOption.AUTO_FAST.modelId
    }
    val selectedModelName = ui.modelCatalog.firstOrNull { it.id == selectedModelId }?.displayName
        ?: selectedModelId.substringAfterLast('/')
    val allProjects = (projectsState as? UiState.Success)?.data.orEmpty()
    val activeFiles = (projectFilesState as? UiState.Success)?.data.orEmpty()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            WorkspaceDrawerContent(
                userDisplayName = user.displayName ?: "Developer",
                userEmail = user.email,
                projects = allProjects,
                activeProject = activeProject,
                activeProjectFiles = activeFiles,
                locationProvider = viewModel::getProjectLocation,
                onOpenApiKeys = {
                    scope.launch { drawerState.close() }
                    modelDialogInitialTab = ModelHubTab.KEYS
                },
                onOpenVoiceStudio = {
                    scope.launch { drawerState.close() }
                    showLiveVoiceModal = true
                },
                onSelectProjectRun = { proj ->
                    scope.launch { drawerState.close() }
                    viewModel.selectProject(proj.id, StudioTab.IDE)
                },
                onSelectProjectCode = { proj ->
                    viewModel.selectProject(proj.id, null)
                },
                onOpenFileInIde = { proj, file ->
                    scope.launch { drawerState.close() }
                    viewModel.openProjectFileFromDrawer(proj, file)
                },
                onOpenDeviceFolder = { proj ->
                    scope.launch { drawerState.close() }
                    viewModel.openProjectFolderOnDevice(proj)
                },
                onInstallProject = { proj ->
                    scope.launch { drawerState.close() }
                    installDialogProject = proj
                },
                onExportProjectZip = { proj ->
                    scope.launch { drawerState.close() }
                    viewModel.exportProjectAsZip(proj)
                },
                onOpenMindSparQ = {
                    scope.launch { drawerState.close() }
                    showMindSparQDialog = true
                },
                onSignOut = {
                    scope.launch { drawerState.close() }
                    handleSignOut()
                }
            )
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            val activeContent: @Composable (Modifier) -> Unit = { contentModifier ->
                Column(modifier = contentModifier.fillMaxSize()) {
                    AnimatedVisibility(
                        visible = ui.errorBanner != null || ui.statusBanner != null,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        val isError = ui.errorBanner != null
                        val message = ui.errorBanner ?: ui.statusBanner.orEmpty()
                        Surface(
                            color = if (isError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isError) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { viewModel.clearBanners() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Dismiss notification",
                                        tint = if (isError) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        },
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (ui.selectedTab) {
                            StudioTab.HUB -> ProjectHubScreen(
                                userProfileState = userProfileState,
                                projectsState = projectsState,
                                activeProject = activeProject,
                                ui = ui,
                                voiceController = voiceController,
                                locationProvider = viewModel::getProjectLocation,
                                onOpenDrawer = { scope.launch { drawerState.open() } },
                                onOpenApiKeys = { modelDialogInitialTab = ModelHubTab.KEYS },
                                onOpenModelPicker = { modelDialogInitialTab = ModelHubTab.ALL },
                                onOpenLiveVoice = { showLiveVoiceModal = true },
                                onSendCoArchitect = viewModel::sendCoArchitectMessage,
                                onClearCoArchitect = viewModel::clearCoArchitectSession,
                                onGenerateWithGemini = viewModel::generateAppWithGemini,
                                onCreateStarter = viewModel::createQuickStarterProject,
                                onSelectProject = viewModel::selectProject,
                                onInstallProject = { proj -> installDialogProject = proj },
                                onOpenProjectFolder = viewModel::openProjectFolderOnDevice,
                                onExportProject = viewModel::exportProjectAsZip,
                                onDeleteProject = viewModel::deleteProject,
                                onSendToChat = viewModel::sendTextToAgentChat,
                                onConsumePendingDraft = viewModel::consumePendingAgentChatDraft,
                                onShowCopyFeedback = viewModel::showTransientBanner,
                                onClearBuildPipeline = viewModel::clearBuildPipelineLogs,
                                onOpenMindSparQ = { showMindSparQDialog = true }
                            )

                            StudioTab.AGENT -> AgentStudioScreen(
                                activeProject = activeProject,
                                activeFile = activeFile,
                                messagesState = projectMessagesState,
                                ui = ui,
                                voiceController = voiceController,
                                onSelectAgentRole = viewModel::setAgentRole,
                                onSelectMode = viewModel::setInteractionMode,
                                onToggleVoiceMode = viewModel::toggleVoiceConversationMode,
                                onSendPrompt = viewModel::sendAgentPrompt,
                                onApplyProposal = viewModel::applyCodeProposal,
                                onConsumePendingDraft = viewModel::consumePendingAgentChatDraft,
                                onShowCopyFeedback = viewModel::showTransientBanner,
                                onClearBuildPipeline = viewModel::clearBuildPipelineLogs,
                                onOpenCodePreview = {
                                    viewModel.toggleLivePreview(true)
                                    viewModel.selectTab(StudioTab.IDE)
                                },
                                onGoToHub = { viewModel.selectTab(StudioTab.HUB) }
                            )

                            StudioTab.IDE -> CodeIdeScreen(
                                activeProject = activeProject,
                                filesState = projectFilesState,
                                activeFile = activeFile,
                                ui = ui,
                                onSelectFile = viewModel::selectFile,
                                onUpdateDraft = viewModel::updateEditorDraft,
                                onInsertSnippet = viewModel::insertEditorSnippet,
                                onUndoDraft = viewModel::undoEditorDraft,
                                onSaveFile = viewModel::saveCurrentFile,
                                onCreateFile = { path -> viewModel.createNewFile(path) },
                                onDeleteFile = viewModel::deleteFile,
                                onTogglePreview = viewModel::toggleLivePreview,
                                onRefreshPreview = viewModel::refreshLivePreview,
                                onConsoleLog = viewModel::appendConsoleLog,
                                onClearConsole = viewModel::clearConsoleLogs,
                                onFixErrorWithGemini = viewModel::askAiToFixConsoleError,
                                onAskAiEditFile = {
                                    viewModel.setInteractionMode(InteractionMode.EDIT)
                                    viewModel.selectTab(StudioTab.AGENT)
                                },
                                onInstallApp = { proj -> installDialogProject = proj },
                                onOpenFolder = viewModel::openProjectFolderOnDevice,
                                onExportProject = viewModel::exportProjectAsZip,
                                onGoToHub = { viewModel.selectTab(StudioTab.HUB) }
                            )

                            StudioTab.MEMORY -> ContextMemoryScreen(
                                activeProject = activeProject,
                                memoriesState = projectMemoriesState,
                                ui = ui,
                                onCompressWithGemini = viewModel::compressMemoryWithGemini,
                                onAddMemory = viewModel::addManualMemory,
                                onTogglePin = viewModel::toggleMemoryPin,
                                onDeleteMemory = viewModel::deleteMemory,
                                onGoToHub = { viewModel.selectTab(StudioTab.HUB) }
                            )

                            StudioTab.ACTIONS -> GitHubActionsScreen(
                                activeProject = activeProject,
                                ui = ui,
                                onConnectToken = viewModel::connectGitHubToken,
                                onDisconnectToken = viewModel::disconnectGitHub,
                                onLinkRepo = viewModel::linkGitHubRepo,
                                onPushAndBuild = viewModel::pushWorkspaceAndTriggerBuild,
                                onTriggerBuildOnly = viewModel::triggerBuildOnly,
                                onRefreshRuns = { viewModel.refreshGitHubActionsRuns() },
                                onGoToHub = { viewModel.selectTab(StudioTab.HUB) }
                            )
                        }
                    }
                }
            }

            val density = LocalDensity.current
            val isImeVisible = WindowInsets.ime.getBottom(density) > 0
            val isLivePreviewFullBleed = ui.selectedTab == StudioTab.IDE && ui.showLivePreview

            if (useNavigationRail) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                ) {
                    if (!isLivePreviewFullBleed) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            StudioTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = ui.selectedTab == tab,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = {
                                        Icon(
                                            imageVector = tab.iconVector(),
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                    activeContent(Modifier.weight(1f).imePadding())
                }
            } else {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (!isImeVisible && !isLivePreviewFullBleed) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = WindowInsets.navigationBars,
                                tonalElevation = 0.dp
                            ) {
                                StudioTab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = ui.selectedTab == tab,
                                        onClick = { viewModel.selectTab(tab) },
                                        icon = {
                                            Icon(
                                                imageVector = tab.iconVector(),
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    val bottomPad = innerPadding.calculateBottomPadding()
                    val bodyModifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(bottom = bottomPad)
                        .let { mod ->
                            when {
                                isImeVisible -> mod.imePadding()
                                isLivePreviewFullBleed -> mod.navigationBarsPadding()
                                else -> mod
                            }
                        }
                    activeContent(bodyModifier)
                }
            }
        }
    }

    // Upfront API Keys & Model Hub Dialog
    val openTab = modelDialogInitialTab
    if (openTab != null) {
        ModelHubDialog(
            selectedModelId = selectedModelId,
            modelCatalog = ui.modelCatalog,
            isSyncingOpenRouter = ui.isSyncingOpenRouterModels,
            isSyncingOpenCode = ui.isSyncingOpenCodeModels,
            providerConfig = ui.providerConfig,
            geminiKeyStatus = ui.geminiKeyStatus,
            openRouterKeyStatus = ui.openRouterKeyStatus,
            openCodeStatus = ui.openCodeStatus,
            initialTab = openTab,
            onSelectModelId = viewModel::updatePreferredModelId,
            onSyncOpenRouterModels = { viewModel.refreshOpenRouterFreeModels(silent = false) },
            onSyncOpenCodeModels = { viewModel.refreshOpenCodeModels(silent = false) },
            onToggleAutoFailover = viewModel::setAutoFailoverEnabled,
            onSaveValidateGeminiKey = viewModel::saveAndValidateGeminiKey,
            onSaveValidateOpenRouterKey = viewModel::saveAndValidateOpenRouterKey,
            onSaveValidateOpenCode = viewModel::saveAndValidateOpenCode,
            onDismiss = { modelDialogInitialTab = null }
        )
    }

    // Autonomous Gemini Live Voice Conversation Studio Modal
    if (showLiveVoiceModal) {
        VoiceLiveModal(
            activeModelName = selectedModelName,
            turns = ui.directVoiceTurns,
            streamingReplyText = ui.directVoiceStreamingText,
            lastLatencyMs = ui.directVoiceLatencyMs,
            lastModelUsed = ui.directVoiceLastModel,
            isThinking = ui.isDirectVoiceThinking,
            continuousTalk = ui.directVoiceContinuous,
            voiceController = voiceController,
            onToggleContinuousTalk = viewModel::setDirectVoiceContinuous,
            onSendSpokenTurn = viewModel::sendDirectVoiceMessage,
            onSendAudioTurn = viewModel::sendDirectVoiceAudio,
            onCancelVoiceTurn = viewModel::cancelDirectVoiceTurn,
            onSwitchModelClick = { modelDialogInitialTab = ModelHubTab.ALL },
            onSendIdeaToCoArchitect = { idea ->
                viewModel.selectTab(StudioTab.HUB)
                viewModel.sendCoArchitectMessage(idea, PlatformType.ANDROID_APP)
            },
            onSendTurnToChat = viewModel::sendTextToAgentChat,
            onShowCopyFeedback = viewModel::showTransientBanner,
            onClearSession = viewModel::clearDirectVoiceSession,
            onDismiss = { showLiveVoiceModal = false }
        )
    }

    // Real App Install & Local Project Folder Dialog
    val targetInstallProject = installDialogProject
    if (targetInstallProject != null) {
        val loc = remember(targetInstallProject.id, targetInstallProject.name, targetInstallProject.fileCount) {
            viewModel.getProjectLocation(targetInstallProject)
        }
        InstallAppDialog(
            project = targetInstallProject,
            location = loc,
            onInstallToHomeScreen = { viewModel.installProjectToHomeScreen(targetInstallProject) },
            onOpenDeviceFolder = { viewModel.openProjectFolderOnDevice(targetInstallProject) },
            onOpenInBrowser = { viewModel.openProjectInBrowser(targetInstallProject) },
            onExportZip = { viewModel.exportProjectAsZip(targetInstallProject) },
            onBuildApkInActions = {
                viewModel.selectProject(targetInstallProject.id, StudioTab.ACTIONS)
            },
            onDismiss = { installDialogProject = null }
        )
    }

    // MindSparQ Education and Technology Company & Contact Dialog
    if (showMindSparQDialog) {
        MindSparQCompanyDialog(
            onShowFeedback = viewModel::showTransientBanner,
            onDismiss = { showMindSparQDialog = false }
        )
    }
}
