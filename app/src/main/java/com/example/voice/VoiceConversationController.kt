package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "VoiceController"

enum class VoiceLocaleOption(val label: String, val languageTag: String?) {
    AUTO("Auto • नेपाली/EN", null),
    NEPALI("नेपाली", "ne-NP"),
    ENGLISH("EN", "en-US"),
    HINDI("हिन्दी", "hi-IN")
}

enum class VoiceCaptureEngine(val label: String) {
    GEMINI_NATIVE_AUDIO("Gemini Ear"),
    SYSTEM_STT("Device STT")
}

/**
 * Cleans SpeechRecognizer output across English, Nepali, Hindi & any Unicode language:
 * strips duplicate consecutive words ("क्यालकुलेटर क्यालकुलेटर" -> "क्यालकुलेटर")
 * and repeated 2-3 word stuttering phrases.
 */
fun cleanSpokenTranscript(raw: String): String {
    val normalized = raw.trim().replace(Regex("\\s+"), " ")
    if (normalized.isBlank()) return ""
    val tokens = normalized.split(" ")
    if (tokens.size <= 1) return normalized

    val singleDedup = mutableListOf<String>()
    for (token in tokens) {
        val prev = singleDedup.lastOrNull()
        if (prev == null || !prev.equals(token, ignoreCase = true)) {
            singleDedup.add(token)
        }
    }

    val result = mutableListOf<String>()
    var i = 0
    while (i < singleDedup.size) {
        var skipped = false
        for (phraseLen in 3 downTo 2) {
            if (i + phraseLen * 2 <= singleDedup.size) {
                val first = singleDedup.subList(i, i + phraseLen)
                val second = singleDedup.subList(i + phraseLen, i + phraseLen * 2)
                if (first.zip(second).all { (a, b) -> a.equals(b, ignoreCase = true) }) {
                    result.addAll(first)
                    i += phraseLen * 2
                    skipped = true
                    break
                }
            }
        }
        if (!skipped) {
            result.add(singleDedup[i])
            i++
        }
    }
    return result.joinToString(" ").trim()
}

@Stable
class VoiceConversationController(
    private val context: Context,
    private val onRequestPermission: () -> Unit
) {
    var isListening by mutableStateOf(false)
        private set
    var isRecordingNativeAudio by mutableStateOf(false)
        private set
    var isSpeaking by mutableStateOf(false)
        private set
    var partialText by mutableStateOf("")
        private set
    var voiceError by mutableStateOf<String?>(null)
        private set
    var voiceAmplitude by mutableFloatStateOf(0f)
        private set
    var selectedLocale by mutableStateOf(VoiceLocaleOption.AUTO)
    var captureEngine by mutableStateOf(VoiceCaptureEngine.GEMINI_NATIVE_AUDIO)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var mediaRecorder: MediaRecorder? = null
    private var nativeAudioFile: File? = null
    private var vadRunnable: Runnable? = null

    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    // Pending permission resume action
    private var pendingPermissionAction: (() -> Unit)? = null

    // STT callbacks
    private var pendingOnResult: ((String) -> Unit)? = null
    private var pendingOnNoSpeechRetry: (() -> Unit)? = null
    private var activeSttContinuousLive = false
    private var hasDeliveredSessionResult = false

    // Native Audio callbacks
    private var pendingOnAudioCaptured: ((ByteArray) -> Unit)? = null
    private var pendingOnAudioNoSpeech: (() -> Unit)? = null
    private var nativeSpeechDetected = false
    private var nativeCaptureStartMs = 0L
    private var nativeLastLoudMs = 0L

    // Streaming Sentence-by-Sentence TTS queue state
    private val utteranceCounter = AtomicInteger(0)
    private var pendingStreamingUtterances = 0
    private var streamingTextFinished = false
    private var onStreamingAllSpoken: (() -> Unit)? = null
    private var pendingSingleSpeakDone: (() -> Unit)? = null

    init {
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) {
                textToSpeech?.setSpeechRate(1.04f)
                textToSpeech?.language = Locale.getDefault()
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        mainHandler.post { isSpeaking = true }
                    }

                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            handleUtteranceCompleted(utteranceId)
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            handleUtteranceCompleted(utteranceId)
                        }
                    }
                })
            }
        }
    }

    private fun handleUtteranceCompleted(utteranceId: String?) {
        if (utteranceId != null && utteranceId.startsWith("stream_")) {
            pendingStreamingUtterances = (pendingStreamingUtterances - 1).coerceAtLeast(0)
            if (pendingStreamingUtterances == 0) {
                isSpeaking = false
                if (streamingTextFinished) {
                    val cb = onStreamingAllSpoken
                    onStreamingAllSpoken = null
                    streamingTextFinished = false
                    cb?.invoke()
                }
            }
        } else {
            isSpeaking = false
            val cb = pendingSingleSpeakDone
            pendingSingleSpeakDone = null
            cb?.invoke()
        }
    }

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun ensurePermissionThen(action: () -> Unit) {
        if (hasAudioPermission()) {
            action()
        } else {
            pendingPermissionAction = action
            onRequestPermission()
        }
    }

    internal fun onPermissionResult(granted: Boolean) {
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted) {
            action?.invoke()
        } else {
            voiceError = "Microphone permission is required for Live Voice."
            isListening = false
            isRecordingNativeAudio = false
        }
    }

    // --- 1. Device Speech-to-Text (Fast Captions, Multilingual) ---

    fun startListening(
        continuousLive: Boolean = false,
        onNoSpeechRetry: (() -> Unit)? = null,
        onFinalResult: (String) -> Unit
    ) {
        voiceError = null
        pendingOnResult = onFinalResult
        pendingOnNoSpeechRetry = onNoSpeechRetry
        activeSttContinuousLive = continuousLive
        hasDeliveredSessionResult = false
        ensurePermissionThen { launchRecognizerInternal() }
    }

    private fun launchRecognizerInternal() {
        stopSpeaking()
        cancelNativeAudioCaptureInternal()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            voiceError = "Device STT unavailable — switch to Gemini Ear."
            return
        }
        try {
            speechRecognizer?.destroy()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer = recognizer
            hasDeliveredSessionResult = false

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    partialText = ""
                    voiceError = null
                }

                override fun onBeginningOfSpeech() {
                    isListening = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    voiceAmplitude = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListening = false
                    voiceAmplitude = 0f
                }

                override fun onError(error: Int) {
                    isListening = false
                    voiceAmplitude = 0f
                    val isSilenceOrNoMatch = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_CLIENT
                    if (activeSttContinuousLive && isSilenceOrNoMatch) {
                        val retry = pendingOnNoSpeechRetry
                        if (retry != null) {
                            voiceError = null
                            mainHandler.postDelayed({ retry.invoke() }, 420L)
                            return
                        }
                    }
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Tap mic or switch to Gemini Ear."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out. Tap mic to speak."
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Network error during speech recognition."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
                        else -> "Voice recognition interrupted (code $error)."
                    }
                    voiceError = msg
                    Log.w(TAG, "SpeechRecognizer error: $error")
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    voiceAmplitude = 0f
                    if (hasDeliveredSessionResult) return
                    hasDeliveredSessionResult = true
                    val rawSpoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    val cleaned = cleanSpokenTranscript(rawSpoken)
                    partialText = ""
                    val callback = pendingOnResult
                    pendingOnResult = null
                    if (cleaned.isNotBlank()) {
                        callback?.invoke(cleaned)
                    } else if (activeSttContinuousLive && pendingOnNoSpeechRetry != null) {
                        val retry = pendingOnNoSpeechRetry
                        mainHandler.postDelayed({ retry?.invoke() }, 420L)
                    } else {
                        voiceError = "No speech detected."
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    val cleaned = cleanSpokenTranscript(partial)
                    if (cleaned.isNotBlank()) {
                        partialText = cleaned
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                val targetTag = selectedLocale.languageTag
                if (targetTag != null) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, targetTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, targetTag)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                } else {
                    // Auto bilingual mode: prefer Nepali + English recognition where supported
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ne-NP")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ne-NP")
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                }
            }
            recognizer.startListening(intent)
            isListening = true
        } catch (e: Exception) {
            isListening = false
            voiceAmplitude = 0f
            voiceError = e.localizedMessage ?: "Could not start voice input."
            Log.e(TAG, "Failed to launch SpeechRecognizer", e)
        }
    }

    // --- 2. Gemini Native Audio Capture (Direct Mic -> Gemini for 100% Nepali/Multilingual Mastery) ---

    fun startNativeAudioCapture(
        continuousLive: Boolean = true,
        onNoSpeechRetry: (() -> Unit)? = null,
        onAudioReady: (ByteArray) -> Unit
    ) {
        voiceError = null
        pendingOnAudioCaptured = onAudioReady
        pendingOnAudioNoSpeech = if (continuousLive) onNoSpeechRetry else null
        ensurePermissionThen { launchNativeAudioInternal(continuousLive) }
    }

    private fun launchNativeAudioInternal(continuousLive: Boolean) {
        stopSpeaking()
        stopSttOnly()
        cancelNativeAudioCaptureInternal()

        try {
            val outFile = File(context.cacheDir, "vibecode_live_turn_${System.currentTimeMillis()}.m4a")
            nativeAudioFile = outFile

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(16_000)
                setAudioEncodingBitRate(32_000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            isListening = true
            isRecordingNativeAudio = true
            nativeSpeechDetected = false
            nativeCaptureStartMs = System.currentTimeMillis()
            nativeLastLoudMs = nativeCaptureStartMs
            partialText = ""
            voiceAmplitude = 0.08f

            val pollTask = object : Runnable {
                override fun run() {
                    val rec = mediaRecorder ?: return
                    if (!isRecordingNativeAudio) return
                    val amp = runCatching { rec.maxAmplitude }.getOrDefault(0)
                    val normalized = (amp / 14_000f).coerceIn(0.05f, 1f)
                    voiceAmplitude = normalized

                    val now = System.currentTimeMillis()
                    if (amp > 950) {
                        nativeSpeechDetected = true
                        nativeLastLoudMs = now
                    }

                    val elapsedTotal = now - nativeCaptureStartMs
                    val silenceSinceSpeech = now - nativeLastLoudMs

                    when {
                        // User spoke and paused for 1.5s -> finalize & stream immediately to Gemini!
                        nativeSpeechDetected && silenceSinceSpeech >= 1_500L && elapsedTotal >= 1_000L -> {
                            finishNativeAudioCapture(deliverAudio = true)
                        }
                        // Safety cap for a single voice turn (24 seconds)
                        elapsedTotal >= 24_000L -> {
                            finishNativeAudioCapture(deliverAudio = nativeSpeechDetected)
                        }
                        // Waiting silently in autonomous live mode for 7s -> gently recycle buffer
                        !nativeSpeechDetected && elapsedTotal >= 7_000L -> {
                            finishNativeAudioCapture(deliverAudio = false)
                            if (continuousLive) {
                                val retry = pendingOnAudioNoSpeech
                                mainHandler.postDelayed({ retry?.invoke() }, 250L)
                            }
                        }
                        else -> {
                            mainHandler.postDelayed(this, 120L)
                        }
                    }
                }
            }
            vadRunnable = pollTask
            mainHandler.postDelayed(pollTask, 140L)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start native audio capture", e)
            cancelNativeAudioCaptureInternal()
            voiceError = "Mic capture unavailable (${e.localizedMessage ?: "error"})"
        }
    }

    /**
     * Stops active native audio recording and immediately delivers audio to Gemini (if user spoke).
     */
    fun finishNativeAudioCapture(deliverAudio: Boolean) {
        vadRunnable?.let { mainHandler.removeCallbacks(it) }
        vadRunnable = null
        val rec = mediaRecorder
        mediaRecorder = null
        val file = nativeAudioFile
        nativeAudioFile = null
        isRecordingNativeAudio = false
        isListening = false
        voiceAmplitude = 0f

        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }

        val callback = pendingOnAudioCaptured
        pendingOnAudioCaptured = null

        if (deliverAudio && file != null && file.exists() && file.length() > 1200L) {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            runCatching { file.delete() }
            if (bytes != null && bytes.isNotEmpty()) {
                callback?.invoke(bytes)
                return
            }
        } else if (file != null) {
            runCatching { file.delete() }
        }
    }

    private fun cancelNativeAudioCaptureInternal() {
        vadRunnable?.let { mainHandler.removeCallbacks(it) }
        vadRunnable = null
        val rec = mediaRecorder
        mediaRecorder = null
        val file = nativeAudioFile
        nativeAudioFile = null
        isRecordingNativeAudio = false
        voiceAmplitude = 0f
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        if (file != null) {
            runCatching { file.delete() }
        }
        pendingOnAudioCaptured = null
        pendingOnAudioNoSpeech = null
    }

    private fun stopSttOnly() {
        activeSttContinuousLive = false
        pendingOnNoSpeechRetry = null
        pendingOnResult = null
        runCatching { speechRecognizer?.stopListening() }
        runCatching { speechRecognizer?.cancel() }
    }

    fun stopListening() {
        if (isRecordingNativeAudio) {
            // If user tapped orb while speaking in Gemini Ear mode, send what they already said!
            finishNativeAudioCapture(deliverAudio = nativeSpeechDetected)
        } else {
            isListening = false
            voiceAmplitude = 0f
            stopSttOnly()
        }
    }

    fun cancelListeningSilently() {
        isListening = false
        voiceAmplitude = 0f
        stopSttOnly()
        cancelNativeAudioCaptureInternal()
    }

    // --- 3. Simultaneous Sentence-by-Sentence Streaming TTS (Nepali + Hindi + English) ---

    private fun selectBestTtsLocale(text: String) {
        val tts = textToSpeech ?: return
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        val candidates = when {
            hasDevanagari && selectedLocale == VoiceLocaleOption.HINDI -> listOf(
                Locale.forLanguageTag("hi-IN"),
                Locale.forLanguageTag("ne-NP")
            )
            hasDevanagari || selectedLocale == VoiceLocaleOption.NEPALI -> listOf(
                // Try Nepali first; if device lacks ne-NP pack, fall back to hi-IN (Devanagari phonetic voice)
                Locale.forLanguageTag("ne-NP"),
                Locale.forLanguageTag("hi-IN")
            )
            selectedLocale == VoiceLocaleOption.HINDI -> listOf(
                Locale.forLanguageTag("hi-IN"),
                Locale.forLanguageTag("ne-NP")
            )
            selectedLocale == VoiceLocaleOption.ENGLISH -> listOf(Locale.US, Locale.UK)
            else -> listOf(Locale.getDefault(), Locale.US)
        }
        for (locale in candidates) {
            val avail = runCatching { tts.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (avail >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = locale
                return
            }
        }
    }

    private fun sanitizeForSpeech(rawText: String): String = rawText
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("[#*_`>•]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun beginStreamingSpeech(onAllFinished: () -> Unit) {
        stopSpeaking()
        pendingStreamingUtterances = 0
        streamingTextFinished = false
        onStreamingAllSpoken = onAllFinished
    }

    fun enqueueStreamingSentence(rawSentence: String) {
        if (!ttsReady) return
        val clean = sanitizeForSpeech(rawSentence)
        if (clean.isBlank()) return
        mainHandler.post {
            runCatching {
                selectBestTtsLocale(clean)
                val queueMode = if (pendingStreamingUtterances == 0) {
                    TextToSpeech.QUEUE_FLUSH
                } else {
                    TextToSpeech.QUEUE_ADD
                }
                pendingStreamingUtterances++
                isSpeaking = true
                val id = "stream_${utteranceCounter.incrementAndGet()}"
                textToSpeech?.speak(clean, queueMode, null, id)
            }.onFailure {
                pendingStreamingUtterances = (pendingStreamingUtterances - 1).coerceAtLeast(0)
            }
        }
    }

    fun markStreamingSpeechComplete() {
        mainHandler.post {
            streamingTextFinished = true
            if (pendingStreamingUtterances <= 0) {
                isSpeaking = false
                val cb = onStreamingAllSpoken
                onStreamingAllSpoken = null
                streamingTextFinished = false
                cb?.invoke()
            }
        }
    }

    /**
     * Speaks a single complete reply (used in Agent Studio screen).
     */
    fun speakReply(rawText: String, onFinished: (() -> Unit)? = null) {
        if (!ttsReady) {
            onFinished?.invoke()
            return
        }
        val cleaned = sanitizeForSpeech(rawText).take(600)
        if (cleaned.isBlank()) {
            onFinished?.invoke()
            return
        }
        pendingSingleSpeakDone = onFinished
        runCatching {
            selectBestTtsLocale(cleaned)
            textToSpeech?.speak(
                cleaned,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "vibecode_reply_${utteranceCounter.incrementAndGet()}"
            )
        }.onFailure {
            pendingSingleSpeakDone = null
            onFinished?.invoke()
        }
    }

    fun stopSpeaking() {
        pendingSingleSpeakDone = null
        onStreamingAllSpoken = null
        pendingStreamingUtterances = 0
        streamingTextFinished = false
        isSpeaking = false
        runCatching { textToSpeech?.stop() }
    }

    fun stopAll() {
        cancelListeningSilently()
        stopSpeaking()
    }

    fun release() {
        stopAll()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
    }
}

@Composable
fun rememberVoiceConversationController(): VoiceConversationController {
    val context = LocalContext.current
    var controllerRef by remember { mutableStateOf<VoiceConversationController?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        controllerRef?.onPermissionResult(granted)
    }

    val controller = remember(context) {
        VoiceConversationController(
            context = context,
            onRequestPermission = {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        ).also { controllerRef = it }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.release()
        }
    }
    return controller
}
