package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.DirectVoiceTurn
import com.example.voice.VoiceCaptureEngine
import com.example.voice.VoiceConversationController
import com.example.voice.VoiceLocaleOption
import kotlinx.coroutines.delay

@Composable
fun VoiceLiveModal(
    activeModelName: String,
    turns: List<DirectVoiceTurn>,
    streamingReplyText: String,
    lastLatencyMs: Long,
    lastModelUsed: String,
    isThinking: Boolean,
    continuousTalk: Boolean,
    voiceController: VoiceConversationController,
    onToggleContinuousTalk: (Boolean) -> Unit,
    onSendSpokenTurn: (
        spokenText: String,
        localeLabel: String,
        onSentenceReady: (String) -> Unit,
        onStreamComplete: () -> Unit
    ) -> Unit,
    onSendAudioTurn: (
        audioBytes: ByteArray,
        localeLabel: String,
        onSentenceReady: (String) -> Unit,
        onStreamComplete: () -> Unit
    ) -> Unit,
    onCancelVoiceTurn: () -> Unit,
    onSwitchModelClick: () -> Unit,
    onSendIdeaToCoArchitect: (String) -> Unit,
    onSendTurnToChat: (String) -> Unit,
    onShowCopyFeedback: (String) -> Unit,
    onClearSession: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()

    // Autonomous Live Session state — stays active across turns until paused/closed
    var liveSessionActive by remember { mutableStateOf(continuousTalk) }
    val latestLiveActive by rememberUpdatedState(liveSessionActive)
    val latestContinuous by rememberUpdatedState(continuousTalk)
    val latestThinking by rememberUpdatedState(isThinking)

    // Core autonomous listen launcher: picks Gemini Native Ear (Nepali/EN/Hindi audio) or Device STT
    lateinit var startAutonomousListen: () -> Unit
    startAutonomousListen = {
        if (latestLiveActive && !latestThinking) {
            when (voiceController.captureEngine) {
                VoiceCaptureEngine.GEMINI_NATIVE_AUDIO -> {
                    voiceController.startNativeAudioCapture(
                        continuousLive = latestContinuous,
                        onNoSpeechRetry = {
                            if (latestLiveActive && latestContinuous && !latestThinking) {
                                startAutonomousListen()
                            }
                        },
                        onAudioReady = { audioBytes ->
                            // Begin streaming speech queue BEFORE Gemini sends first sentence!
                            voiceController.beginStreamingSpeech {
                                if (latestLiveActive && latestContinuous) {
                                    startAutonomousListen()
                                }
                            }
                            onSendAudioTurn(
                                audioBytes,
                                voiceController.selectedLocale.label,
                                { sentence -> voiceController.enqueueStreamingSentence(sentence) },
                                { voiceController.markStreamingSpeechComplete() }
                            )
                        }
                    )
                }

                VoiceCaptureEngine.SYSTEM_STT -> {
                    voiceController.startListening(
                        continuousLive = latestContinuous,
                        onNoSpeechRetry = {
                            if (latestLiveActive && latestContinuous && !latestThinking) {
                                startAutonomousListen()
                            }
                        },
                        onFinalResult = { spoken ->
                            voiceController.beginStreamingSpeech {
                                if (latestLiveActive && latestContinuous) {
                                    startAutonomousListen()
                                }
                            }
                            onSendSpokenTurn(
                                spoken,
                                voiceController.selectedLocale.label,
                                { sentence -> voiceController.enqueueStreamingSentence(sentence) },
                                { voiceController.markStreamingSpeechComplete() }
                            )
                        }
                    )
                }
            }
        }
    }

    // Auto-start autonomous live listening when Voice Studio opens if permission is granted
    LaunchedEffect(Unit) {
        if (continuousTalk && voiceController.hasAudioPermission()) {
            delay(300L)
            if (liveSessionActive && !voiceController.isListening && !voiceController.isSpeaking && !isThinking) {
                startAutonomousListen()
            }
        }
    }

    // Cleanly release active mic & TTS when modal closes
    DisposableEffect(Unit) {
        onDispose {
            liveSessionActive = false
            onCancelVoiceTurn()
            voiceController.stopAll()
        }
    }

    // Keep live transcript auto-scrolled as words stream in
    LaunchedEffect(turns.size, streamingReplyText.length) {
        val totalItems = turns.size + if (streamingReplyText.isNotBlank()) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "voice_orb_pulse")
    val idlePulse by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (voiceController.isListening || voiceController.isSpeaking) 1.15f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(620),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_scale"
    )
    val dynamicOrbScale = if (voiceController.isListening) {
        1.0f + (voiceController.voiceAmplitude * 0.28f)
    } else idlePulse

    val latencyTag = if (lastLatencyMs > 0L) {
        val sec = lastLatencyMs / 1000.0
        String.format(java.util.Locale.US, "%.1fs", sec)
    } else "Ultra-Fast"

    Dialog(
        onDismissRequest = {
            liveSessionActive = false
            onCancelVoiceTurn()
            voiceController.stopAll()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(
                1.dp,
                if (liveSessionActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 650.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header: Live Status + Latency + Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(
                                    color = if (liveSessionActive) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Gemini Live Voice",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (liveSessionActive) {
                                    "Autonomous Live • Writes & speaks together ($latencyTag)"
                                } else {
                                    "Paused • Tap orb to resume live talk"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            liveSessionActive = false
                            onCancelVoiceTurn()
                            voiceController.stopAll()
                            onDismiss()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close Voice Studio")
                    }
                }

                Spacer(Modifier.height(9.dp))

                // Compact Controls Row: Fast Model | Capture Engine (Gemini Ear vs STT) | Language (Auto/नेपाली/EN/हिन्दी)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = onSwitchModelClick)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Switch model",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (lastModelUsed.isNotBlank() && activeModelName.startsWith("Auto")) {
                                    "Auto • ${lastModelUsed.removePrefix("gemini-").take(11)}"
                                } else {
                                    activeModelName.take(14)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Gemini Native Ear (Raw Audio -> Gemini for true Nepali) vs Device STT
                    Surface(
                        color = if (voiceController.captureEngine == VoiceCaptureEngine.GEMINI_NATIVE_AUDIO) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(9.dp),
                        border = BorderStroke(
                            1.dp,
                            if (voiceController.captureEngine == VoiceCaptureEngine.GEMINI_NATIVE_AUDIO) {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                            } else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .clickable {
                                voiceController.cancelListeningSilently()
                                voiceController.captureEngine =
                                    if (voiceController.captureEngine == VoiceCaptureEngine.GEMINI_NATIVE_AUDIO) {
                                        VoiceCaptureEngine.SYSTEM_STT
                                    } else {
                                        VoiceCaptureEngine.GEMINI_NATIVE_AUDIO
                                    }
                                if (liveSessionActive && !isThinking && !voiceController.isSpeaking) {
                                    startAutonomousListen()
                                }
                            }
                            .testTag("voice_engine_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (voiceController.captureEngine == VoiceCaptureEngine.GEMINI_NATIVE_AUDIO) {
                                    Icons.Filled.Hearing
                                } else Icons.Filled.RecordVoiceOver,
                                contentDescription = "Switch voice engine",
                                tint = if (voiceController.captureEngine == VoiceCaptureEngine.GEMINI_NATIVE_AUDIO) {
                                    MaterialTheme.colorScheme.secondary
                                } else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = voiceController.captureEngine.label,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (voiceController.captureEngine == VoiceCaptureEngine.GEMINI_NATIVE_AUDIO) {
                                    MaterialTheme.colorScheme.secondary
                                } else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Language Switcher: Auto नेपाली/EN | नेपाली | EN | हिन्दी
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier
                            .clickable {
                                val nextIdx = (VoiceLocaleOption.entries.indexOf(voiceController.selectedLocale) + 1) %
                                    VoiceLocaleOption.entries.size
                                voiceController.selectedLocale = VoiceLocaleOption.entries[nextIdx]
                            }
                            .testTag("live_voice_locale_pill")
                    ) {
                        Text(
                            text = voiceController.selectedLocale.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(Modifier.height(9.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))

                // Live Simultaneous Transcript Feed (Past Turns + Real-Time Streaming Bubble)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (turns.isEmpty() && streamingReplyText.isBlank()) {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "नेपाली, English, वा हिन्दीमा सिधै बोल्नुहोस्",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Gemini Ear hears Nepali & multilingual speech natively, streams text live while speaking each sentence aloud, and automatically listens for your next turn.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(turns, key = { it.id }) { turn ->
                                VoiceTurnBubble(
                                    turn = turn,
                                    onCopy = {
                                        clipboard.setText(AnnotatedString(turn.text))
                                        onShowCopyFeedback("Copied to clipboard")
                                    },
                                    onSendToChat = {
                                        liveSessionActive = false
                                        onCancelVoiceTurn()
                                        voiceController.stopAll()
                                        onSendTurnToChat(turn.text)
                                        onDismiss()
                                    }
                                )
                            }

                            // Real-time streaming bubble appearing WHILE Gemini speaks aloud!
                            if (streamingReplyText.isNotBlank()) {
                                item(key = "live_streaming_reply") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Start
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f),
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)),
                                            modifier = Modifier.fillMaxWidth(0.92f)
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = "Speaking & Writing Live...",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.secondary
                                                )
                                                Spacer(Modifier.height(3.dp))
                                                Text(
                                                    text = streamingReplyText,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Live Audio Wave Bars + Status Line
                val statusLabel = when {
                    voiceController.isRecordingNativeAudio ->
                        "Listening natively (${voiceController.selectedLocale.label}) — pause to auto-send or tap orb"
                    voiceController.isListening ->
                        voiceController.partialText.ifBlank { "Listening (${voiceController.selectedLocale.label})..." }
                    isThinking && voiceController.isSpeaking ->
                        "Streaming & speaking simultaneously..."
                    isThinking ->
                        "Gemini Flash-Lite processing..."
                    voiceController.isSpeaking ->
                        "Speaking reply aloud — tap orb to interrupt"
                    !voiceController.voiceError.isNullOrBlank() ->
                        voiceController.voiceError.orEmpty()
                    liveSessionActive ->
                        "Autonomous Live ready — tap orb to talk"
                    else ->
                        "Live Voice paused — tap orb to start"
                }

                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (!voiceController.voiceError.isNullOrBlank() && !voiceController.isListening) {
                        MaterialTheme.colorScheme.error
                    } else if (voiceController.isSpeaking) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(8.dp))

                // Central Interactive Live Orb (Start / Send Early / Instant Barge-In)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Pause / Resume Autonomous Session button
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(44.dp)
                            .clickable {
                                if (liveSessionActive) {
                                    liveSessionActive = false
                                    onCancelVoiceTurn()
                                    voiceController.stopAll()
                                } else {
                                    liveSessionActive = true
                                    startAutonomousListen()
                                }
                            }
                            .testTag("live_voice_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (liveSessionActive) Icons.Filled.Pause else Icons.Filled.Mic,
                                contentDescription = if (liveSessionActive) "Pause live session" else "Resume live session",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Main Amplitude-Reactive Pulsing Orb
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(82.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(74.dp)
                                .scale(dynamicOrbScale)
                                .background(
                                    color = when {
                                        voiceController.isListening -> MaterialTheme.colorScheme.error.copy(alpha = 0.24f)
                                        voiceController.isSpeaking -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
                                        isThinking -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    },
                                    shape = CircleShape
                                )
                        )
                        Surface(
                            color = when {
                                voiceController.isListening -> MaterialTheme.colorScheme.error
                                voiceController.isSpeaking -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.primary
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .size(60.dp)
                                .clickable {
                                    when {
                                        // Tap while listening -> send immediately!
                                        voiceController.isListening -> {
                                            voiceController.stopListening()
                                        }
                                        // Instant Barge-In while AI is speaking or streaming!
                                        voiceController.isSpeaking || isThinking -> {
                                            onCancelVoiceTurn()
                                            voiceController.stopSpeaking()
                                            liveSessionActive = true
                                            startAutonomousListen()
                                        }
                                        // Start live listening
                                        else -> {
                                            liveSessionActive = true
                                            startAutonomousListen()
                                        }
                                    }
                                }
                                .testTag("live_voice_orb_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isThinking && !voiceController.isSpeaking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.5.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = when {
                                            voiceController.isListening -> Icons.Filled.Stop
                                            voiceController.isSpeaking -> Icons.Filled.GraphicEq
                                            else -> Icons.Filled.Mic
                                        },
                                        contentDescription = "Live voice orb",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Quick Plan App button if conversation has turns
                    Surface(
                        color = if (turns.isNotEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(44.dp)
                            .clickable(enabled = turns.isNotEmpty()) {
                                val summary = turns.filter { it.isUser }.joinToString(" ") { it.text }.take(500)
                                liveSessionActive = false
                                onCancelVoiceTurn()
                                voiceController.stopAll()
                                onSendIdeaToCoArchitect(summary)
                                onDismiss()
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = "Send voice idea to Co-Architect",
                                tint = if (turns.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Bottom Bar: Autonomous Loop Toggle + Clear + Plan App
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Autonomous Live",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = continuousTalk,
                            onCheckedChange = { enabled ->
                                onToggleContinuousTalk(enabled)
                                liveSessionActive = enabled
                                if (!enabled) {
                                    voiceController.cancelListeningSilently()
                                } else if (!voiceController.isListening && !voiceController.isSpeaking && !isThinking) {
                                    startAutonomousListen()
                                }
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (turns.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    onClearSession()
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = {
                                    val summary = turns.filter { it.isUser }.joinToString(" ") { it.text }.take(500)
                                    liveSessionActive = false
                                    onCancelVoiceTurn()
                                    voiceController.stopAll()
                                    onSendIdeaToCoArchitect(summary)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Plan App", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceTurnBubble(
    turn: DirectVoiceTurn,
    onCopy: () -> Unit,
    onSendToChat: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (turn.isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (turn.isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.background
            },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (turn.isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant
            ),
            modifier = Modifier.fillMaxWidth(0.90f)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                if (!turn.isUser && turn.modelUsed.isNotBlank()) {
                    Text(
                        text = turn.modelUsed.substringAfterLast('/'),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    text = turn.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (turn.isUser) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable(onClick = onCopy)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Copy",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text("Copy", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable(onClick = onSendToChat)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send to Chat",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                "Chat",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
