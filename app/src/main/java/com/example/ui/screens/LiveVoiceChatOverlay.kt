package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.viewmodel.AiChatUiState
import com.example.ui.viewmodel.AiChatViewModel
import java.util.Locale
import java.util.UUID

enum class LiveVoicePhase {
    LISTENING,
    THINKING,
    SPEAKING,
    PAUSED,
    ERROR
}

@Composable
fun LiveVoiceChatOverlay(
    aiViewModel: AiChatViewModel,
    pendingPlanBitmap: Bitmap?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val activePlanBitmap by aiViewModel.activePlanBitmap.collectAsStateWithLifecycle()
    val uiState by aiViewModel.uiState.collectAsStateWithLifecycle()
    val effectivePlanBitmap = pendingPlanBitmap ?: activePlanBitmap

    var phase by remember { mutableStateOf(LiveVoicePhase.PAUSED) }
    var isMuted by remember { mutableStateOf(false) }
    var userCaption by remember { mutableStateOf("") }
    var aiCaption by remember { mutableStateOf("Hi! I'm BlockMaster Live. Ask me anything about your plan, blocks, mortar, or costs.") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var rmsLevel by remember { mutableFloatStateOf(0f) }
    var idleRetryCount by remember { mutableIntStateOf(0) }
    var isDisposed by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }

    val speechRecognizerRef = remember { mutableStateOf<SpeechRecognizer?>(null) }
    val ttsRef = remember { mutableStateOf<TextToSpeech?>(null) }

    val latestMuted by rememberUpdatedState(isMuted)
    val latestDisposed by rememberUpdatedState(isDisposed)
    val latestEffectivePlan by rememberUpdatedState(effectivePlanBitmap)

    val startListeningRef = remember { mutableStateOf<() -> Unit>({}) }

    fun submitSpokenTurn(spoken: String) {
        val cleanSpoken = spoken.trim()
        if (cleanSpoken.isEmpty()) {
            phase = LiveVoicePhase.PAUSED
            return
        }
        userCaption = cleanSpoken
        aiCaption = ""
        errorMessage = null
        phase = LiveVoicePhase.THINKING

        aiViewModel.sendVoiceTurn(
            spokenText = cleanSpoken,
            attachedImage = latestEffectivePlan,
            onReplyForSpeech = { spokenReply ->
                if (latestDisposed) return@sendVoiceTurn
                aiCaption = spokenReply
                val tts = ttsRef.value
                if (ttsReady && tts != null) {
                    phase = LiveVoicePhase.SPEAKING
                    val utteranceId = UUID.randomUUID().toString()
                    tts.speak(spokenReply, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                } else {
                    phase = if (latestMuted) LiveVoicePhase.PAUSED else LiveVoicePhase.LISTENING
                    if (!latestMuted) {
                        mainHandler.postDelayed({
                            if (!latestDisposed && !latestMuted) {
                                startListeningRef.value()
                            }
                        }, 300L)
                    }
                }
            },
            onFailure = { errMsg ->
                if (latestDisposed) return@sendVoiceTurn
                errorMessage = errMsg
                phase = LiveVoicePhase.ERROR
            }
        )
    }

    val systemVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                idleRetryCount = 0
                submitSpokenTurn(spoken)
            } else {
                phase = LiveVoicePhase.PAUSED
            }
        } else {
            phase = LiveVoicePhase.PAUSED
        }
    }

    fun launchSystemSpeechDialog() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to BlockMaster Live")
        }
        try {
            systemVoiceLauncher.launch(intent)
        } catch (_: Exception) {
            errorMessage = "No voice recognition app found on this device."
            phase = LiveVoicePhase.ERROR
        }
    }

    startListeningRef.value = {
        if (!latestDisposed && !latestMuted) {
            ttsRef.value?.stop()
            errorMessage = null
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                launchSystemSpeechDialog()
            } else {
                try {
                    speechRecognizerRef.value?.destroy()
                    val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            if (!latestDisposed) {
                                phase = LiveVoicePhase.LISTENING
                                userCaption = ""
                            }
                        }

                        override fun onBeginningOfSpeech() {
                            idleRetryCount = 0
                        }

                        override fun onRmsChanged(rmsdB: Float) {
                            rmsLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        }

                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            rmsLevel = 0f
                        }

                        override fun onError(error: Int) {
                            if (latestDisposed) return
                            rmsLevel = 0f
                            when (error) {
                                SpeechRecognizer.ERROR_NO_MATCH,
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                    if (!latestMuted && idleRetryCount < 1) {
                                        idleRetryCount += 1
                                        mainHandler.postDelayed({
                                            if (!latestDisposed && !latestMuted && phase == LiveVoicePhase.LISTENING) {
                                                startListeningRef.value()
                                            }
                                        }, 350L)
                                    } else {
                                        phase = LiveVoicePhase.PAUSED
                                    }
                                }
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                    mainHandler.postDelayed({
                                        if (!latestDisposed && !latestMuted) {
                                            startListeningRef.value()
                                        }
                                    }, 350L)
                                }
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                    errorMessage = "Microphone permission is required. Please enable it in App Settings."
                                    phase = LiveVoicePhase.ERROR
                                }
                                SpeechRecognizer.ERROR_NETWORK,
                                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                                    errorMessage = "Speech service needs an active connection. Tap Retry or Use Voice Popup."
                                    phase = LiveVoicePhase.ERROR
                                }
                                else -> {
                                    errorMessage = "Voice recognition was interrupted (code $error). Tap the orb to retry or use Voice Popup."
                                    phase = LiveVoicePhase.ERROR
                                }
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            if (latestDisposed) return
                            rmsLevel = 0f
                            val spoken = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.trim()
                            if (!spoken.isNullOrEmpty()) {
                                idleRetryCount = 0
                                submitSpokenTurn(spoken)
                            } else {
                                phase = LiveVoicePhase.PAUSED
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val partial = partialResults
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                ?.trim()
                            if (!partial.isNullOrEmpty()) {
                                userCaption = partial
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    speechRecognizerRef.value = recognizer
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    }
                    phase = LiveVoicePhase.LISTENING
                    recognizer.startListening(intent)
                } catch (e: Exception) {
                    errorMessage = e.localizedMessage ?: "Unable to start microphone."
                    phase = LiveVoicePhase.ERROR
                }
            }
        }
    }

    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsRef.value?.language = Locale.getDefault()
                ttsRef.value?.setSpeechRate(1.03f)
                ttsReady = true
            }
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    if (!latestDisposed && phase == LiveVoicePhase.SPEAKING) {
                        if (!latestMuted) {
                            mainHandler.postDelayed({
                                if (!latestDisposed && !latestMuted) {
                                    startListeningRef.value()
                                }
                            }, 250L)
                        } else {
                            phase = LiveVoicePhase.PAUSED
                        }
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    if (!latestDisposed) {
                        phase = if (latestMuted) LiveVoicePhase.PAUSED else LiveVoicePhase.PAUSED
                    }
                }
            }
        })
        ttsRef.value = engine

        // Auto-begin listening as soon as Live Voice opens
        mainHandler.postDelayed({
            if (!latestDisposed && !latestMuted) {
                startListeningRef.value()
            }
        }, 180L)

        onDispose {
            isDisposed = true
            mainHandler.removeCallbacksAndMessages(null)
            speechRecognizerRef.value?.cancel()
            speechRecognizerRef.value?.destroy()
            speechRecognizerRef.value = null
            ttsRef.value?.stop()
            ttsRef.value?.shutdown()
            ttsRef.value = null
        }
    }

    val closeSafely = {
        isDisposed = true
        speechRecognizerRef.value?.cancel()
        ttsRef.value?.stop()
        onClose()
    }

    BackHandler {
        closeSafely()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "LiveOrbPulse")
    val breathing by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "OrbBreathe"
    )
    val smoothRms by animateFloatAsState(
        targetValue = when (phase) {
            LiveVoicePhase.LISTENING -> rmsLevel
            LiveVoicePhase.SPEAKING -> 0.65f
            LiveVoicePhase.THINKING -> 0.35f
            else -> 0f
        },
        animationSpec = tween(durationMillis = 120),
        label = "SmoothRms"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val orbAccent by animateColorAsState(
        targetValue = when (phase) {
            LiveVoicePhase.LISTENING -> primaryColor
            LiveVoicePhase.THINKING -> Color(0xFF4FC3F7)
            LiveVoicePhase.SPEAKING -> Color(0xFF81C784)
            LiveVoicePhase.ERROR -> MaterialTheme.colorScheme.error
            LiveVoicePhase.PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "OrbAccentColor"
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("live_voice_overlay"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.ai_live_voice_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (effectivePlanBitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = primaryColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Image(
                                bitmap = effectivePlanBitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "Plan Context",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryColor
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.55f))

            // Interactive Animated Gemini Live-style Glowing Orb
            Box(
                modifier = Modifier
                    .size(230.dp)
                    .clip(CircleShape)
                    .clickable {
                        when (phase) {
                            LiveVoicePhase.SPEAKING -> {
                                ttsRef.value?.stop()
                                isMuted = false
                                idleRetryCount = 0
                                mainHandler.postDelayed({
                                    startListeningRef.value()
                                }, 180L)
                            }
                            LiveVoicePhase.LISTENING -> {
                                speechRecognizerRef.value?.stopListening()
                            }
                            LiveVoicePhase.PAUSED, LiveVoicePhase.ERROR -> {
                                isMuted = false
                                idleRetryCount = 0
                                startListeningRef.value()
                            }
                            LiveVoicePhase.THINKING -> Unit
                        }
                    }
                    .testTag("live_voice_orb"),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseRadius = size.minDimension * 0.27f
                    val outerRadius = baseRadius * (1.28f + smoothRms * 0.55f) * breathing
                    val midRadius = baseRadius * (1.08f + smoothRms * 0.30f) * breathing

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                orbAccent.copy(alpha = 0.30f),
                                orbAccent.copy(alpha = 0.0f)
                            ),
                            center = center,
                            radius = outerRadius * 1.15f
                        ),
                        radius = outerRadius * 1.15f,
                        center = center
                    )

                    drawCircle(
                        color = orbAccent.copy(alpha = 0.22f),
                        radius = midRadius,
                        center = center
                    )

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                orbAccent.copy(alpha = 0.95f),
                                orbAccent.copy(alpha = 0.58f)
                            ),
                            center = center,
                            radius = baseRadius
                        ),
                        radius = baseRadius,
                        center = center
                    )
                }

                when (phase) {
                    LiveVoicePhase.THINKING -> {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    LiveVoicePhase.SPEAKING -> {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                    LiveVoicePhase.PAUSED, LiveVoicePhase.ERROR -> {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    LiveVoicePhase.LISTENING -> {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val statusLabel = when (phase) {
                LiveVoicePhase.LISTENING -> stringResource(R.string.ai_live_listening)
                LiveVoicePhase.THINKING -> stringResource(R.string.ai_live_thinking)
                LiveVoicePhase.SPEAKING -> stringResource(R.string.ai_live_speaking)
                LiveVoicePhase.PAUSED -> if (isMuted) stringResource(R.string.ai_live_paused) else stringResource(R.string.ai_live_tap_to_speak)
                LiveVoicePhase.ERROR -> errorMessage ?: "Something went wrong"
            }

            Text(
                text = statusLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (phase == LiveVoicePhase.ERROR) MaterialTheme.colorScheme.error else orbAccent,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Live Captions Card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp, max = 210.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (userCaption.isNotBlank()) {
                        Text(
                            text = "You: $userCaption",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryColor
                        )
                    }
                    val streamingReply = (uiState as? AiChatUiState.Streaming)?.partialText
                    val bodyCaption = when {
                        !streamingReply.isNullOrBlank() -> streamingReply
                        aiCaption.isNotBlank() -> aiCaption
                        else -> "Speak naturally—your voice questions and AI replies save automatically to this chat."
                    }
                    Text(
                        text = bodyCaption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (phase == LiveVoicePhase.ERROR) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { launchSystemSpeechDialog() },
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Use Voice Popup Instead", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Spacer(modifier = Modifier.weight(0.6f))

            // Bottom Gemini-Live Action Bar (Mute/Pause + End)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = {
                        isMuted = !isMuted
                        if (isMuted) {
                            speechRecognizerRef.value?.cancel()
                            if (phase == LiveVoicePhase.LISTENING) {
                                phase = LiveVoicePhase.PAUSED
                            }
                        } else {
                            idleRetryCount = 0
                            if (phase != LiveVoicePhase.THINKING && phase != LiveVoicePhase.SPEAKING) {
                                startListeningRef.value()
                            }
                        }
                    },
                    modifier = Modifier
                        .size(64.dp)
                        .testTag("live_voice_mute_button"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isMuted) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            primaryColor.copy(alpha = 0.2f)
                        }
                    )
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = stringResource(R.string.ai_live_mute_cd),
                        tint = if (isMuted) MaterialTheme.colorScheme.onSurfaceVariant else primaryColor,
                        modifier = Modifier.size(28.dp)
                    )
                }

                if (phase == LiveVoicePhase.SPEAKING) {
                    FilledTonalIconButton(
                        onClick = {
                            ttsRef.value?.stop()
                            isMuted = true
                            phase = LiveVoicePhase.PAUSED
                        },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = "Pause speech",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                FilledIconButton(
                    onClick = closeSafely,
                    modifier = Modifier
                        .size(64.dp)
                        .testTag("live_voice_end_button"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.ai_live_end_cd),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}
