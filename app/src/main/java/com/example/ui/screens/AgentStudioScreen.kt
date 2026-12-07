package com.example.ui.screens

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Stop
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
import com.example.data.ContextMemoryEngine
import com.example.model.AgentMessage
import com.example.model.AgentRole
import com.example.model.CodeEditProposal
import com.example.model.ContextPacket
import com.example.model.DevProject
import com.example.model.InteractionMode
import com.example.model.MessageRole
import com.example.model.ProjectFile
import com.example.model.UiState
import com.example.ui.components.BuildPipelineCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.StudioTransientUiState
import com.example.voice.VoiceConversationController
import com.example.voice.VoiceLocaleOption
import com.example.voice.cleanSpokenTranscript

@Composable
fun AgentStudioScreen(
    activeProject: DevProject?,
    activeFile: ProjectFile?,
    messagesState: UiState<List<AgentMessage>>,
    ui: StudioTransientUiState,
    voiceController: VoiceConversationController,
    onSelectAgentRole: (AgentRole) -> Unit,
    onSelectMode: (InteractionMode) -> Unit,
    onToggleVoiceMode: (Boolean) -> Unit,
    onSendPrompt: (String, Boolean) -> Unit,
    onApplyProposal: (CodeEditProposal, String?) -> Unit,
    onConsumePendingDraft: () -> Unit,
    onShowCopyFeedback: (String) -> Unit,
    onClearBuildPipeline: () -> Unit,
    onOpenCodePreview: () -> Unit,
    onGoToHub: () -> Unit
) {
    if (activeProject == null) {
        EmptyWorkspacePrompt(
            title = "Select or Generate a Project",
            subtitle = "Create an app from the Hub first so AI Agents can load its compressed Context Memory and source files.",
            actionLabel = "Open Project Hub",
            onAction = onGoToHub
        )
        return
    }

    val clipboard = LocalClipboardManager.current
    var promptInput by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    // Populate composer when user taps "Send to Chat" from Co-Architect, Voice Studio, or messages
    LaunchedEffect(ui.pendingAgentChatDraft) {
        if (ui.pendingAgentChatDraft.isNotBlank()) {
            promptInput = ui.pendingAgentChatDraft
            onConsumePendingDraft()
        }
    }

    // Speak AI responses automatically when Voice Conversation mode is active
    LaunchedEffect(ui.latestSpokenReply?.first) {
        val reply = ui.latestSpokenReply?.second
        if (!reply.isNullOrBlank() && ui.voiceConversationMode) {
            voiceController.speakReply(reply)
        }
    }

    val quickPrompts = remember {
        listOf(
            "Add a dark-mode stats summary to index.html & styles.css",
            "Refactor app.js to save items in localStorage",
            "Create a GitHub Actions workflow for signed release builds",
            "Explain how this project's architecture works"
        )
    }

    LaunchedEffect(messages.size, ui.streamingReplyText.length, ui.buildPipelineLogs.size) {
        val target = messages.size + if (ui.isStreamingAgent) 1 else 0
        if (target > 0) {
            listState.animateScrollToItem(target - 1)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        // Compact Header + Voice Conversation Toggle + Role/Mode Pills
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${activeProject.name} • AI Agent",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (activeFile != null) {
                                "File: ${activeFile.path}"
                            } else {
                                "${activeProject.fileCount} files indexed"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Voice Conversation Mode Toggle (TTS + Auto-Send Mic)
                        Surface(
                            color = if (ui.voiceConversationMode) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(
                                1.dp,
                                if (ui.voiceConversationMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .clickable {
                                    val next = !ui.voiceConversationMode
                                    onToggleVoiceMode(next)
                                    if (!next) voiceController.stopSpeaking()
                                }
                                .testTag("voice_conversation_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (ui.voiceConversationMode) {
                                        Icons.AutoMirrored.Filled.VolumeUp
                                    } else {
                                        Icons.AutoMirrored.Filled.VolumeOff
                                    },
                                    contentDescription = "Toggle Voice Conversation",
                                    tint = if (ui.voiceConversationMode) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (ui.voiceConversationMode) "Voice ON" else "Voice",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (ui.voiceConversationMode) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        // Locale selector pill (Auto / EN / Nepali)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.clickable {
                                val nextIdx = (VoiceLocaleOption.entries.indexOf(voiceController.selectedLocale) + 1) %
                                    VoiceLocaleOption.entries.size
                                voiceController.selectedLocale = VoiceLocaleOption.entries[nextIdx]
                            }
                        ) {
                            Text(
                                text = voiceController.selectedLocale.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenCodePreview,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.height(32.dp).testTag("agent_open_preview_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Live Preview", modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Run", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Compact Agent Role + Mode Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    AgentRole.entries.forEach { role ->
                        val selected = ui.selectedAgentRole == role
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.clickable { onSelectAgentRole(role) }
                        ) {
                            Text(
                                text = role.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    InteractionMode.entries.forEach { mode ->
                        val selected = ui.selectedMode == mode
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .clickable { onSelectMode(mode) }
                                .testTag("mode_chip_${mode.name.lowercase()}")
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Ultra-Compact Context Token Strip
                ContextInspectorStrip(
                    project = activeProject,
                    lastPacket = ui.lastContextPacket
                )
            }
        }

        // Live Voice Listening / Speaking Banner
        if (voiceController.isListening || voiceController.isSpeaking || !voiceController.voiceError.isNullOrBlank()) {
            Surface(
                color = if (voiceController.isListening) {
                    MaterialTheme.colorScheme.primaryContainer
                } else if (voiceController.isSpeaking) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = if (voiceController.isListening) MaterialTheme.colorScheme.primary
                            else if (voiceController.isSpeaking) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                voiceController.isListening -> voiceController.partialText.ifBlank {
                                    "Listening (${voiceController.selectedLocale.label})... speak your coding request"
                                }
                                voiceController.isSpeaking -> "Gemini is speaking response aloud..."
                                else -> voiceController.voiceError.orEmpty()
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (voiceController.isSpeaking) {
                        Text(
                            text = "STOP",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .clickable { voiceController.stopSpeaking() }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Chat Transcript + Inline Live Build Pipeline + Streaming Response
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (messagesState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                is UiState.Error -> {
                    Text(
                        text = messagesState.message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center).padding(20.dp)
                    )
                }

                is UiState.Success -> {
                    if (messages.isEmpty() && !ui.isStreamingAgent) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "${ui.selectedAgentRole.label} + Voice Ready",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tap the Mic button to talk directly with Gemini in English or Nepali, or type a request below. Compressed Context Memory automatically minimizes token usage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(messages, key = { it.id }) { msg ->
                                AgentMessageCard(
                                    message = msg,
                                    onCopy = { text ->
                                        clipboard.setText(AnnotatedString(text))
                                        onShowCopyFeedback("Copied to clipboard")
                                    },
                                    onSendToChat = { text ->
                                        promptInput = text
                                    },
                                    onApplyProposal = { proposal ->
                                        onApplyProposal(proposal, msg.id)
                                    }
                                )
                            }

                            if (ui.isStreamingAgent && ui.buildPipelineLogs.isNotEmpty()) {
                                item(key = "agent_live_pipeline") {
                                    BuildPipelineCard(
                                        summary = ui.activeBuildSummary,
                                        logs = ui.buildPipelineLogs,
                                        isRunning = true,
                                        onDismiss = onClearBuildPipeline
                                    )
                                }
                            }

                            if (ui.isStreamingAgent) {
                                item(key = "streaming_bubble") {
                                    StreamingAgentBubble(
                                        roleLabel = ui.selectedAgentRole.label,
                                        partialText = ui.streamingReplyText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Prompt Suggestions + Bottom Composer with Mic Button
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickPrompts.forEach { sample ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable { promptInput = sample }
                        ) {
                            Text(
                                text = sample.take(32) + if (sample.length > 32) "..." else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Voice-to-Text Mic Button
                    IconButton(
                        onClick = {
                            if (voiceController.isListening) {
                                voiceController.stopListening()
                            } else {
                                voiceController.startListening { spoken ->
                                    val clean = cleanSpokenTranscript(spoken)
                                    if (clean.isNotBlank()) {
                                        if (ui.voiceConversationMode) {
                                            onSendPrompt(clean, true)
                                        } else {
                                            val cur = promptInput.trim()
                                            promptInput = when {
                                                cur.isBlank() -> clean
                                                cur.endsWith(clean, ignoreCase = true) -> cur
                                                else -> cleanSpokenTranscript("$cur $clean")
                                            }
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
                            .testTag("agent_voice_mic_button")
                    ) {
                        Icon(
                            imageVector = if (voiceController.isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = "Voice to text",
                            tint = if (voiceController.isListening) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }

                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        placeholder = {
                            Text(
                                text = if (ui.voiceConversationMode) "Tap Mic to talk or type..."
                                else "Ask ${ui.selectedAgentRole.label}...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("agent_prompt_input")
                    )

                    IconButton(
                        onClick = {
                            if (promptInput.isNotBlank() && !ui.isStreamingAgent) {
                                onSendPrompt(promptInput, false)
                                promptInput = ""
                            }
                        },
                        enabled = promptInput.isNotBlank() && !ui.isStreamingAgent,
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                color = if (promptInput.isNotBlank() && !ui.isStreamingAgent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .testTag("send_agent_button")
                    ) {
                        if (ui.isStreamingAgent) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send prompt",
                                tint = if (promptInput.isNotBlank()) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextInspectorStrip(
    project: DevProject,
    lastPacket: ContextPacket?
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Filled.Memory,
                    contentDescription = "Context Memory Telemetry",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (lastPacket != null) {
                        "${lastPacket.compressedTokens} vs ${lastPacket.fullRepoTokens} raw tok"
                    } else {
                        "${project.compressedMemoryTokens} compressed vs ${project.estimatedFullTokens} full"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val pct = lastPacket?.savingsPercent ?: project.tokenSavingsPercent
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = "-$pct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AgentMessageCard(
    message: AgentMessage,
    onCopy: (String) -> Unit,
    onSendToChat: (String) -> Unit,
    onApplyProposal: (CodeEditProposal) -> Unit
) {
    val isUser = message.roleEnum == MessageRole.USER
    val proposals = remember(message.id, message.content) {
        if (!isUser) ContextMemoryEngine.extractCodeProposals(message.content) else emptyList()
    }
    // Strip verbose raw fenced code blocks from the narrative when structured File Proposal Cards exist
    val cleanDisplayText = remember(message.id, message.content, proposals.size) {
        if (!isUser && proposals.isNotEmpty()) {
            message.content
                .replace(Regex("```[a-zA-Z0-9_-]*\\n[\\s\\S]*?```"), "")
                .replace(Regex("\\n{3,}"), "\n\n")
                .trim()
                .ifBlank { "Prepared ${proposals.size} categorized file update(s) ready to apply below." }
        } else {
            message.content.trim()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                }
            ),
            border = BorderStroke(
                1.dp,
                if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(if (isUser) 0.90f else 1f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isUser) Icons.Filled.Code else Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (isUser) {
                                "You • ${message.modeEnum.label}"
                            } else {
                                "${message.agentRoleEnum.label} • ${message.modelUsed.substringAfterLast('/').removePrefix("gemini-")}"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                        )
                    }

                    if (!isUser && message.tokensSaved > 0L) {
                        Text(
                            text = "-${message.tokensSaved} tok",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Text(
                    text = cleanDisplayText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )

                if (proposals.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "CODE UPDATES (${proposals.size})",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        proposals.forEach { proposal ->
                            val alreadyApplied = message.appliedFilePath == proposal.path
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (alreadyApplied) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = proposal.path,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${proposal.language} • ${proposal.content.lines().size} lines",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    IconButton(
                                        onClick = { onCopy(proposal.content) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ContentCopy,
                                            contentDescription = "Copy ${proposal.path}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Button(
                                        onClick = { onApplyProposal(proposal) },
                                        shape = RoundedCornerShape(9.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp).testTag("apply_code_button_${proposal.path}")
                                    ) {
                                        if (alreadyApplied) {
                                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Re-Apply", style = MaterialTheme.typography.labelSmall)
                                        } else {
                                            Text("Apply", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Clean Footer Actions on BOTH User Queries and AI Responses: Copy & Send to Chat
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactCardFooterButton(
                        icon = Icons.Filled.ContentCopy,
                        label = "Copy",
                        onClick = { onCopy(message.content) }
                    )
                    Spacer(Modifier.width(8.dp))
                    CompactCardFooterButton(
                        icon = Icons.AutoMirrored.Filled.Send,
                        label = "Send to Chat",
                        highlight = true,
                        onClick = { onSendToChat(cleanDisplayText) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingAgentBubble(
    roleLabel: String,
    partialText: String
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(13.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "$roleLabel streaming...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = partialText.ifBlank { "Analyzing compressed project context..." },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun EmptyWorkspacePrompt(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Filled.FolderOpen,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAction, shape = RoundedCornerShape(12.dp)) {
            Text(actionLabel)
        }
    }
}
