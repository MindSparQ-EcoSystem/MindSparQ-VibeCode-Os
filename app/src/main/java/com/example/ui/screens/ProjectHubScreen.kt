package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CoArchitectTurn
import com.example.model.DevProject
import com.example.model.GeminiModelOption
import com.example.model.PlatformType
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.storage.LocalProjectLocation
import com.example.ui.components.BuildPipelineCard
import com.example.ui.components.MindSparQBrandCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.StudioTab
import com.example.viewmodel.StudioTransientUiState
import com.example.voice.VoiceConversationController
import com.example.voice.VoiceLocaleOption
import com.example.voice.cleanSpokenTranscript

private enum class HubBuilderMode(val label: String) {
    CO_ARCHITECT("Co-Architect"),
    DIRECT_BUILD("Direct Build")
}

private fun PlatformType.shortLabel(): String = when (this) {
    PlatformType.ANDROID_APP -> "Android"
    PlatformType.WEB_PWA -> "Web PWA"
    PlatformType.FULLSTACK_API -> "Full-Stack"
    PlatformType.FLUTTER_APP -> "Cross-Plat"
}

private fun formatCoArchitectTurnForCopy(turn: CoArchitectTurn): String {
    if (turn.isUser) return turn.text
    return buildString {
        if (turn.feasibilityNote.isNotBlank()) {
            appendLine("Feasibility: ${turn.feasibilityNote}")
            appendLine()
        }
        if (turn.text.isNotBlank()) {
            appendLine(turn.text)
        }
        if (turn.beyondIdeas.isNotEmpty()) {
            appendLine()
            appendLine("Think Beyond (Pro Upgrades):")
            turn.beyondIdeas.forEach { appendLine("• $it") }
        }
        if (turn.architecturePoints.isNotEmpty()) {
            appendLine()
            appendLine("Architecture & Stack:")
            turn.architecturePoints.forEach { appendLine("• $it") }
        }
        if (turn.questions.isNotEmpty()) {
            appendLine()
            appendLine("Clarifying Questions:")
            turn.questions.forEachIndexed { i, q -> appendLine("${i + 1}. $q") }
        }
    }.trim()
}

@Composable
fun ProjectHubScreen(
    userProfileState: UiState<UserProfile?>,
    projectsState: UiState<List<DevProject>>,
    activeProject: DevProject?,
    ui: StudioTransientUiState,
    voiceController: VoiceConversationController,
    locationProvider: (DevProject) -> LocalProjectLocation,
    onOpenDrawer: () -> Unit,
    onOpenApiKeys: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    onSendCoArchitect: (String, PlatformType) -> Unit,
    onClearCoArchitect: () -> Unit,
    onGenerateWithGemini: (String, PlatformType) -> Unit,
    onCreateStarter: (String, String, PlatformType) -> Unit,
    onSelectProject: (String, StudioTab) -> Unit,
    onInstallProject: (DevProject) -> Unit,
    onOpenProjectFolder: (DevProject) -> Unit,
    onExportProject: (DevProject) -> Unit,
    onDeleteProject: (String) -> Unit,
    onSendToChat: (String) -> Unit,
    onConsumePendingDraft: () -> Unit,
    onShowCopyFeedback: (String) -> Unit,
    onClearBuildPipeline: () -> Unit,
    onOpenMindSparQ: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val profile = (userProfileState as? UiState.Success)?.data
    val selectedModelId = if (!ui.providerConfig.hasManualModelOverride) {
        GeminiModelOption.AUTO_FAST.modelId
    } else {
        profile?.preferredModel ?: GeminiModelOption.AUTO_FAST.modelId
    }
    val selectedModelName = ui.modelCatalog.firstOrNull { it.id == selectedModelId }?.displayName
        ?: selectedModelId.substringAfterLast('/')

    var builderMode by remember { mutableStateOf(HubBuilderMode.CO_ARCHITECT) }
    var ideaPrompt by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf(PlatformType.ANDROID_APP) }
    var showBlankDialog by remember { mutableStateOf(false) }

    // If Send-to-Chat routed text while no project is active, prefill cleanly here
    LaunchedEffect(ui.pendingAgentChatDraft) {
        if (ui.pendingAgentChatDraft.isNotBlank() && activeProject == null) {
            ideaPrompt = ui.pendingAgentChatDraft
            onConsumePendingDraft()
        }
    }

    val hasAnyCustomKey = ui.providerConfig.geminiApiKey.isNotBlank() ||
        ui.providerConfig.openRouterApiKey.isNotBlank()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Minimal, Uncluttered Top Bar: Drawer | Brand | Upfront API Keys | Model | Live Voice
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onOpenDrawer,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("open_drawer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = "Open Project Folders Drawer",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "VibeCode",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = if (hasAnyCustomKey) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (hasAnyCustomKey) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .clickable(onClick = onOpenApiKeys)
                            .testTag("upfront_api_keys_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = "API Keys",
                                tint = if (hasAnyCustomKey) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Keys",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hasAnyCustomKey) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clickable(onClick = onOpenModelPicker)
                            .testTag("model_hub_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Select AI Model",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = selectedModelName.removePrefix("Gemini ").removePrefix("OpenCode ").take(10),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .clickable(onClick = onOpenLiveVoice)
                            .testTag("open_live_voice_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = "Direct Live Voice Conversation",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(7.dp).size(16.dp)
                        )
                    }
                }
            }
        }

        // 2. INTERACTIVE AI CO-ARCHITECT PANEL + PROMPT CONTAINER
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HubBuilderMode.entries.forEach { mode ->
                            val selected = builderMode == mode
                            Surface(
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(9.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { builderMode = mode }
                                    .testTag("hub_mode_${mode.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (mode == HubBuilderMode.CO_ARCHITECT) {
                                            Icons.Filled.Psychology
                                        } else {
                                            Icons.Filled.Bolt
                                        },
                                        contentDescription = null,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Show Co-Architect Discussion Card ONLY when active (zero empty black placeholder clutter)
                AnimatedVisibility(
                    visible = builderMode == HubBuilderMode.CO_ARCHITECT &&
                        (ui.coArchitectTurns.isNotEmpty() || ui.isCoArchitectThinking)
                ) {
                    CoArchitectPanel(
                        turns = ui.coArchitectTurns,
                        isThinking = ui.isCoArchitectThinking,
                        isGenerating = ui.isGeneratingProject,
                        readyToBuild = ui.coArchitectReadyToBuild,
                        confirmedSpec = ui.coArchitectConfirmedSpec,
                        recommendedPlatform = ui.coArchitectRecommendedPlatform ?: selectedPlatform,
                        onCopyTurn = { formatted ->
                            clipboard.setText(AnnotatedString(formatted))
                            onShowCopyFeedback("Copied to clipboard")
                        },
                        onSendTurnToChat = onSendToChat,
                        onQuickReply = { chip ->
                            if (chip.equals("Build Now", ignoreCase = true)) {
                                val spec = ui.coArchitectConfirmedSpec.ifBlank {
                                    ui.coArchitectTurns.filter { it.isUser }.joinToString(" | ") { it.text }
                                }
                                if (spec.isNotBlank()) {
                                    onGenerateWithGemini(spec, ui.coArchitectRecommendedPlatform ?: selectedPlatform)
                                    onClearCoArchitect()
                                }
                            } else {
                                onSendCoArchitect(chip, selectedPlatform)
                            }
                        },
                        onBuildConfirmed = {
                            val spec = ui.coArchitectConfirmedSpec.ifBlank {
                                ui.coArchitectTurns.filter { it.isUser }.joinToString(" | ") { it.text }
                            }
                            if (spec.isNotBlank()) {
                                onGenerateWithGemini(spec, ui.coArchitectRecommendedPlatform ?: selectedPlatform)
                                onClearCoArchitect()
                            }
                        },
                        onReset = onClearCoArchitect
                    )
                }

                // Clean Minimal Prompt & Build Card with Multilingual Voice Selector
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Platform Pills + Multilingual Voice Locale Pill
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                PlatformType.entries.forEach { platform ->
                                    val selected = selectedPlatform == platform
                                    Surface(
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.background
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .clickable { selectedPlatform = platform }
                                            .testTag("platform_pill_${platform.name.lowercase()}")
                                    ) {
                                        Text(
                                            text = platform.shortLabel(),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.width(6.dp))

                            // Voice Language Selector (Auto / EN / नेपाली / हिन्दी)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .clickable {
                                        val nextIdx = (VoiceLocaleOption.entries.indexOf(voiceController.selectedLocale) + 1) %
                                            VoiceLocaleOption.entries.size
                                        voiceController.selectedLocale = VoiceLocaleOption.entries[nextIdx]
                                    }
                                    .testTag("hub_voice_locale_pill")
                            ) {
                                Text(
                                    text = voiceController.selectedLocale.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // Input Box + Deduplicated Multilingual Voice Mic Button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = if (voiceController.isListening && voiceController.partialText.isNotBlank()) {
                                    voiceController.partialText
                                } else ideaPrompt,
                                onValueChange = { ideaPrompt = it },
                                placeholder = {
                                    Text(
                                        text = if (voiceController.isListening) {
                                            "Listening (${voiceController.selectedLocale.label})..."
                                        } else if (builderMode == HubBuilderMode.CO_ARCHITECT) {
                                            if (ui.coArchitectTurns.isEmpty()) {
                                                "Speak or type your app idea (EN / नेपाली / हिन्दी)..."
                                            } else {
                                                "Reply to Co-Architect (language, audience, pro features)..."
                                            }
                                        } else {
                                            "Describe the flagship app to build immediately..."
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                minLines = 2,
                                maxLines = 3,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("project_idea_input")
                            )

                            IconButton(
                                onClick = {
                                    if (voiceController.isListening) {
                                        voiceController.stopListening()
                                    } else {
                                        voiceController.startListening { spoken ->
                                            val clean = cleanSpokenTranscript(spoken)
                                            if (clean.isNotBlank()) {
                                                val current = ideaPrompt.trim()
                                                ideaPrompt = when {
                                                    current.isBlank() -> clean
                                                    current.endsWith(clean, ignoreCase = true) -> current
                                                    else -> cleanSpokenTranscript("$current $clean")
                                                }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(
                                        color = if (voiceController.isListening) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .testTag("hub_voice_mic_button")
                            ) {
                                Icon(
                                    imageVector = if (voiceController.isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                    contentDescription = if (voiceController.isListening) "Stop voice input" else "Dictate idea",
                                    tint = if (voiceController.isListening) {
                                        MaterialTheme.colorScheme.onError
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                        }

                        if (!voiceController.voiceError.isNullOrBlank()) {
                            Text(
                                text = voiceController.voiceError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        // Primary Action Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isBusy = ui.isGeneratingProject || ui.isCoArchitectThinking
                            Button(
                                onClick = {
                                    val clean = ideaPrompt.trim()
                                    if (clean.isNotBlank()) {
                                        if (builderMode == HubBuilderMode.CO_ARCHITECT) {
                                            onSendCoArchitect(clean, selectedPlatform)
                                        } else {
                                            onGenerateWithGemini(clean, selectedPlatform)
                                        }
                                        ideaPrompt = ""
                                    }
                                },
                                enabled = !isBusy && ideaPrompt.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("generate_app_button")
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (ui.isCoArchitectThinking) "Analyzing..." else "Building...",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (builderMode == HubBuilderMode.CO_ARCHITECT) {
                                            Icons.AutoMirrored.Filled.Send
                                        } else {
                                            Icons.Filled.Bolt
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (builderMode == HubBuilderMode.CO_ARCHITECT) {
                                            if (ui.coArchitectTurns.isEmpty()) "Analyze & Plan" else "Reply"
                                        } else {
                                            "Build Pro App"
                                        },
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = { showBlankDialog = true },
                                enabled = !ui.isGeneratingProject,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .height(46.dp)
                                    .testTag("new_starter_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Blank Starter", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Blank", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        // 4. Live Build Pipeline Container
        if (ui.isGeneratingProject || ui.buildPipelineLogs.isNotEmpty()) {
            item(key = "central_build_pipeline") {
                BuildPipelineCard(
                    summary = ui.activeBuildSummary,
                    logs = ui.buildPipelineLogs,
                    isRunning = ui.isGeneratingProject || ui.isStreamingAgent,
                    onDismiss = onClearBuildPipeline
                )
            }
        }

        // 5. Compact Projects Section Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Your Apps",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.width(6.dp))
                    val count = (projectsState as? UiState.Success)?.data?.size ?: 0
                    Text(
                        text = "($count)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "Folders ☰",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onOpenDrawer)
                )
            }
        }

        when (projectsState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = projectsState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                val projects = projectsState.data
                if (projects.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Code,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Start with Co-Architect above or tap the Live Voice icon to brainstorm and build a flagship app.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(projects, key = { it.id }) { project ->
                        val loc = remember(project.id, project.name, project.fileCount) {
                            locationProvider(project)
                        }
                        CompactProjectCard(
                            project = project,
                            location = loc,
                            isActive = project.id == activeProject?.id,
                            onOpenCode = { onSelectProject(project.id, StudioTab.IDE) },
                            onInstall = { onInstallProject(project) },
                            onOpenFolder = { onOpenProjectFolder(project) },
                            onExport = { onExportProject(project) },
                            onOpenAgent = { onSelectProject(project.id, StudioTab.AGENT) },
                            onDelete = { onDeleteProject(project.id) }
                        )
                    }
                }
            }
        }

        // 6. MindSparQ Education and Technology Showcase & Contact Card
        item(key = "mindsparq_company_card") {
            Spacer(Modifier.height(4.dp))
            MindSparQBrandCard(onOpenDetails = onOpenMindSparQ)
        }
    }

    if (showBlankDialog) {
        var starterName by remember { mutableStateOf("") }
        var starterDesc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBlankDialog = false },
            title = { Text("New Blank Workspace") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = starterName,
                        onValueChange = { starterName = it },
                        label = { Text("Project Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = starterDesc,
                        onValueChange = { starterDesc = it },
                        label = { Text("Short Description") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateStarter(
                            starterName.ifBlank { "Mobile Studio App" },
                            starterDesc.ifBlank { "Real-time mobile app workspace" },
                            selectedPlatform
                        )
                        showBlankDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showBlankDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CoArchitectPanel(
    turns: List<CoArchitectTurn>,
    isThinking: Boolean,
    isGenerating: Boolean,
    readyToBuild: Boolean,
    confirmedSpec: String,
    recommendedPlatform: PlatformType,
    onCopyTurn: (String) -> Unit,
    onSendTurnToChat: (String) -> Unit,
    onQuickReply: (String) -> Unit,
    onBuildConfirmed: () -> Unit,
    onReset: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "AI Co-Architect • Think Beyond",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (turns.isNotEmpty()) {
                    IconButton(onClick = onReset, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reset discussion",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            if (turns.isEmpty()) {
                Text(
                    text = "Share any idea in English, Nepali, or Hindi. I'll think beyond your prompt, suggest flagship WOW features, give candid feasibility advice, and ask smart clarifying questions before building.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    turns.takeLast(4).forEach { turn ->
                        val fullFormatted = remember(turn) { formatCoArchitectTurnForCopy(turn) }
                        Surface(
                            color = if (turn.isUser) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.40f)
                            } else {
                                MaterialTheme.colorScheme.background
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (turn.isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(11.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = if (turn.isUser) "Your Query" else "Co-Architect • ${turn.modelUsed.substringAfterLast('/')}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (turn.isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                )

                                // 1. Candid Feasibility Badge
                                if (!turn.isUser && turn.feasibilityNote.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Verified,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = turn.feasibilityNote,
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }

                                // 2. Executive Summary / Query Text
                                Text(
                                    text = turn.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                // 3. Categorized "Think Beyond" Pro Upgrades Section
                                if (!turn.isUser && turn.beyondIdeas.isNotEmpty()) {
                                    StructuredInsightSection(
                                        icon = Icons.Filled.Lightbulb,
                                        title = "THINK BEYOND • PRO UPGRADES",
                                        accentColor = MaterialTheme.colorScheme.tertiary,
                                        items = turn.beyondIdeas,
                                        numbered = false
                                    )
                                }

                                // 4. Categorized Architecture & Stack Section
                                if (!turn.isUser && turn.architecturePoints.isNotEmpty()) {
                                    StructuredInsightSection(
                                        icon = Icons.Filled.Architecture,
                                        title = "ARCHITECTURE & STACK",
                                        accentColor = MaterialTheme.colorScheme.primary,
                                        items = turn.architecturePoints,
                                        numbered = false
                                    )
                                }

                                // 5. Numbered Clarifying Questions Section
                                if (!turn.isUser && turn.questions.isNotEmpty()) {
                                    StructuredInsightSection(
                                        icon = Icons.Filled.HelpOutline,
                                        title = "CLARIFYING QUESTIONS",
                                        accentColor = MaterialTheme.colorScheme.secondary,
                                        items = turn.questions,
                                        numbered = true
                                    )
                                }

                                // 6. Footer Actions on BOTH Query and Response: Copy & Send to Chat
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CompactCardFooterButton(
                                        icon = Icons.Filled.ContentCopy,
                                        label = "Copy",
                                        onClick = { onCopyTurn(fullFormatted) }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    CompactCardFooterButton(
                                        icon = Icons.AutoMirrored.Filled.Send,
                                        label = "Send to Chat",
                                        highlight = true,
                                        onClick = { onSendTurnToChat(fullFormatted) }
                                    )
                                }
                            }
                        }
                    }

                    val latestAi = turns.lastOrNull { !it.isUser }
                    if (latestAi != null && latestAi.quickReplies.isNotEmpty() && !isThinking) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            latestAi.quickReplies.forEach { chip ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                    modifier = Modifier.clickable { onQuickReply(chip) }
                                ) {
                                    Text(
                                        text = chip,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (turns.any { !it.isUser } && !isThinking) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Button(
                            onClick = onBuildConfirmed,
                            enabled = !isGenerating && confirmedSpec.isNotBlank(),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .testTag("build_confirmed_spec_button")
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (readyToBuild) {
                                    "Build Flagship ${recommendedPlatform.shortLabel()} App"
                                } else {
                                    "Build Now with Pro Blueprint"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StructuredInsightSection(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    accentColor: androidx.compose.ui.graphics.Color,
    items: List<String>,
    numbered: Boolean
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(9.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = accentColor
                )
            }
            items.forEachIndexed { idx, line ->
                val prefix = if (numbered) "${idx + 1}. " else "• "
                Text(
                    text = "$prefix$line",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
internal fun CompactCardFooterButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(7.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CompactProjectCard(
    project: DevProject,
    location: LocalProjectLocation,
    isActive: Boolean,
    onOpenCode: () -> Unit,
    onInstall: () -> Unit,
    onOpenFolder: () -> Unit,
    onExport: () -> Unit,
    onOpenAgent: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = if (isActive) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isActive) 1.2.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenCode() }
            .testTag("project_card_${project.id}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        MiniBadge(text = project.platform.shortLabel())
                        MiniBadge(text = "${project.fileCount}f")
                        if (project.hasGithubLink) {
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = "GitHub linked",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = location.publicDocumentsPath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete project",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenCode,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Run", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }
                OutlinedButton(
                    onClick = onInstall,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) {
                    Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Install", style = MaterialTheme.typography.labelSmall)
                }
                // Small icon-only Folder, Export & AI Chat buttons
                IconButton(
                    onClick = onOpenFolder,
                    modifier = Modifier
                        .size(36.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(9.dp))
                ) {
                    Icon(
                        imageVector = Icons.Filled.FolderOpen,
                        contentDescription = "Open project folder",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onExport,
                    modifier = Modifier
                        .size(36.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(9.dp))
                ) {
                    Icon(
                        imageVector = Icons.Filled.IosShare,
                        contentDescription = "Export project",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
                IconButton(
                    onClick = onOpenAgent,
                    modifier = Modifier
                        .size(36.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(9.dp))
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "AI Chat",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniBadge(text: String, highlight: Boolean = false) {
    Surface(
        color = if (highlight) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.background
        },
        shape = RoundedCornerShape(5.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}
