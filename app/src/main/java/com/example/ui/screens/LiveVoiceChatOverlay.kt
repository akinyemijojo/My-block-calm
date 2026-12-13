package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.VolumeOff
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
import com.example.ui.viewmodel.AiVoiceGender
import java.util.Locale
import java.util.UUID

enum class LiveVoicePhase {
    LISTENING,
    THINKING,
    SPEAKING,
    PAUSED,
    ERROR
}

private const val VOICE_PREFS = "bm_voice_prefs"
private const val VOICE_GENDER_KEY = "preferred_voice_gender"

private val KNOWN_MALE_VOICE_HINTS = listOf(
    "#male", "male", "-male", "_male", "man",
    "tpd", "iom", "iol", "gbd", "gbb", "rjs", "sfb", "aen", "smd",
    "wavenet-b", "wavenet-d", "neural2-b", "neural2-d", "neural2-i", "neural2-j",
    "studio-m", "journey-d", "casual-m", "daniel", "arthur", "oliver", "ryan", "guy", "davis", "brian"
)

private val KNOWN_FEMALE_VOICE_HINTS = listOf(
    "#female", "female", "-female", "_female", "woman",
    "sfg", "tpf", "tpc", "iob", "gba", "gbc", "fis", "nna", "sba",
    "wavenet-a", "wavenet-c", "wavenet-e", "wavenet-f",
    "neural2-a", "neural2-c", "neural2-e", "neural2-f", "neural2-g", "neural2-h",
    "studio-o", "journey-f", "samantha", "karen", "serena", "aria", "jenny", "sonia", "libby"
)

private fun applyPreferredTtsVoice(tts: TextToSpeech, gender: AiVoiceGender) {
    val audioAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    tts.setAudioAttributes(audioAttrs)

    val voices = try {
        tts.voices?.toList().orEmpty()
    } catch (_: Exception) {
        emptyList()
    }

    val englishVoices = voices.filter { v ->
        v.locale.language.equals("en", ignoreCase = true)
    }
    val candidates = englishVoices.ifEmpty { voices }

    var matchedGenderVoice = false
    val bestVoice: Voice? = candidates.maxByOrNull { v ->
        val nameLower = v.name.lowercase(Locale.US)
        val featuresLower = v.features?.joinToString(" ")?.lowercase(Locale.US).orEmpty()
        val combined = "$nameLower $featuresLower"

        val isExplicitMale = KNOWN_MALE_VOICE_HINTS.any { hint ->
            combined.contains(hint) && !combined.contains("female")
        }
        val isExplicitFemale = KNOWN_FEMALE_VOICE_HINTS.any { hint -> combined.contains(hint) }

        var score = 0
        when (gender) {
            AiVoiceGender.FEMALE -> {
                if (isExplicitFemale) score += 260
                if (isExplicitMale) score -= 240
            }
            AiVoiceGender.MALE -> {
                if (isExplicitMale) score += 260
                if (isExplicitFemale) score -= 240
            }
        }
        // Prefer high-quality on-device / fast voices so playback is instantaneous & crisp
        score += when (v.quality) {
            Voice.QUALITY_VERY_HIGH -> 110
            Voice.QUALITY_HIGH -> 90
            Voice.QUALITY_NORMAL -> 50
            else -> 20
        }
        if (!v.isNetworkConnectionRequired) score += 45
        if (v.locale.country.equals("NG", ignoreCase = true)) score += 35
        else if (v.locale.country.equals("GB", ignoreCase = true) || v.locale.country.equals("US", ignoreCase = true)) score += 30
        score
    }

    if (bestVoice != null) {
        val combined = (bestVoice.name + " " + bestVoice.features?.joinToString(" ").orEmpty()).lowercase(Locale.US)
        matchedGenderVoice = when (gender) {
            AiVoiceGender.FEMALE -> KNOWN_FEMALE_VOICE_HINTS.any { combined.contains(it) }
            AiVoiceGender.MALE -> KNOWN_MALE_VOICE_HINTS.any { combined.contains(it) && !combined.contains("female") }
        }
        tts.voice = bestVoice
    } else {
        tts.language = Locale.getDefault()
    }

    // Use natural pitch when real gender-matched voice is active; crisp fallback tuning otherwise
    val targetPitch = when {
        matchedGenderVoice && gender == AiVoiceGender.MALE -> 0.96f
        matchedGenderVoice && gender == AiVoiceGender.FEMALE -> 1.02f
        gender == AiVoiceGender.MALE -> 0.84f
        else -> 1.06f
    }
    tts.setPitch(targetPitch)
    tts.setSpeechRate(1.04f)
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

    val voicePrefs = remember(context) {
        context.getSharedPreferences(VOICE_PREFS, Context.MODE_PRIVATE)
    }
    var selectedGender by remember {
        val saved = voicePrefs.getString(VOICE_GENDER_KEY, AiVoiceGender.FEMALE.name)
        val initial = runCatching { AiVoiceGender.valueOf(saved ?: AiVoiceGender.FEMALE.name) }
            .getOrDefault(AiVoiceGender.FEMALE)
        mutableStateOf(initial)
    }

    val isMediaMuted = remember(context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        am != null && am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }

    var phase by remember { mutableStateOf(LiveVoicePhase.PAUSED) }
    var isMuted by remember { mutableStateOf(false) }
    var userCaption by remember { mutableStateOf("") }
    var aiCaption by remember { mutableStateOf("Hi! I'm BlockMaster Live. Ask about walls, blocks, cement, or costs.") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var rmsLevel by remember { mutableFloatStateOf(0f) }
    var idleRetryCount by remember { mutableIntStateOf(0) }
    var isDisposed by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }

    // Track sentence-streamed TTS queue state on main looper
    val activeUtteranceIds = remember { mutableSetOf<String>() }
    val streamFinishedRef = remember { mutableStateOf(true) }

    val speechRecognizerRef = remember { mutableStateOf<SpeechRecognizer?>(null) }
    val ttsRef = remember { mutableStateOf<TextToSpeech?>(null) }

    val latestMuted by rememberUpdatedState(isMuted)
    val latestDisposed by rememberUpdatedState(isDisposed)
    val latestEffectivePlan by rememberUpdatedState(effectivePlanBitmap)
    val latestGender by rememberUpdatedState(selectedGender)

    val startListeningRef = remember { mutableStateOf<() -> Unit>({}) }

    fun speakChunkQueued(chunkText: String) {
        val clean = chunkText.trim()
        if (clean.isEmpty() || latestDisposed) return
        val tts = ttsRef.value
        if (ttsReady && tts != null) {
            phase = LiveVoicePhase.SPEAKING
            val uttId = UUID.randomUUID().toString()
            val queueMode = if (activeUtteranceIds.isEmpty()) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            activeUtteranceIds.add(uttId)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            tts.speak(clean, queueMode, params, uttId)
        }
    }

    fun submitSpokenTurn(spoken: String) {
        val cleanSpoken = spoken.trim()
        if (cleanSpoken.isEmpty()) {
            phase = LiveVoicePhase.PAUSED
            return
        }
        userCaption = cleanSpoken
        aiCaption = ""
        errorMessage = null
        activeUtteranceIds.clear()
        streamFinishedRef.value = false
        phase = LiveVoicePhase.THINKING

        aiViewModel.sendVoiceTurn(
            spokenText = cleanSpoken,
            attachedImage = latestEffectivePlan,
            onSpeakSentenceChunk = { sentenceChunk ->
                if (latestDisposed) return@sendVoiceTurn
                speakChunkQueued(sentenceChunk)
            },
            onReplyForSpeech = { fullCleanReply ->
                if (latestDisposed) return@sendVoiceTurn
                aiCaption = fullCleanReply
                streamFinishedRef.value = true

                // If TTS wasn't ready or nothing got queued cleanly, resume listening immediately
                if (!ttsReady || ttsRef.value == null) {
                    phase = if (latestMuted) LiveVoicePhase.PAUSED else LiveVoicePhase.LISTENING
                    if (!latestMuted) {
                        mainHandler.postDelayed({
                            if (!latestDisposed && !latestMuted) {
                                startListeningRef.value()
                            }
                        }, 120L)
                    }
                } else if (activeUtteranceIds.isEmpty() && fullCleanReply.isNotEmpty()) {
                    // Safety fallback if entire reply arrived without hitting a delimiter before end
                    speakChunkQueued(fullCleanReply)
                }
            },
            onFailure = { errMsg ->
                if (latestDisposed) return@sendVoiceTurn
                activeUtteranceIds.clear()
                streamFinishedRef.value = true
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
            activeUtteranceIds.clear()
            streamFinishedRef.value = true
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
                                        }, 200L)
                                    } else {
                                        phase = LiveVoicePhase.PAUSED
                                    }
                                }
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                    mainHandler.postDelayed({
                                        if (!latestDisposed && !latestMuted) {
                                            startListeningRef.value()
                                        }
                                    }, 220L)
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
                                    errorMessage = "Voice recognition paused (code $error). Tap orb to speak."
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
                        // Faster silence endpointing so Live Voice reacts quickly after you finish speaking
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 850L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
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

    fun switchVoiceGender(gender: AiVoiceGender) {
        if (selectedGender == gender) return
        selectedGender = gender
        voicePrefs.edit().putString(VOICE_GENDER_KEY, gender.name).apply()
        val tts = ttsRef.value
        if (ttsReady && tts != null) {
            applyPreferredTtsVoice(tts, gender)
            // Audible instant preview when switching Male/Female voice while not thinking/speaking
            if (phase == LiveVoicePhase.PAUSED || phase == LiveVoicePhase.LISTENING) {
                speechRecognizerRef.value?.cancel()
                activeUtteranceIds.clear()
                streamFinishedRef.value = true
                val sample = if (gender == AiVoiceGender.MALE) {
                    "Male voice selected. Ready when you are."
                } else {
                    "Female voice selected. Ready when you are."
                }
                val uttId = UUID.randomUUID().toString()
                activeUtteranceIds.add(uttId)
                phase = LiveVoicePhase.SPEAKING
                val params = Bundle().apply {
                    putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
                }
                tts.speak(sample, TextToSpeech.QUEUE_FLUSH, params, uttId)
            }
        }
    }

    DisposableEffect(Unit) {
        // Prefer Google TTS engine when available for crisp Gemini-like voices
        val engine = TextToSpeech(context, { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsRef.value?.let { applyPreferredTtsVoice(it, latestGender) }
                ttsReady = true
            }
        }, "com.google.android.tts")

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    if (utteranceId != null) {
                        activeUtteranceIds.remove(utteranceId)
                    }
                    if (!latestDisposed &&
                        phase == LiveVoicePhase.SPEAKING &&
                        streamFinishedRef.value &&
                        activeUtteranceIds.isEmpty()
                    ) {
                        if (!latestMuted) {
                            mainHandler.postDelayed({
                                if (!latestDisposed && !latestMuted && phase == LiveVoicePhase.SPEAKING) {
                                    startListeningRef.value()
                                }
                            }, 120L)
                        } else {
                            phase = LiveVoicePhase.PAUSED
                        }
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    if (utteranceId != null) {
                        activeUtteranceIds.remove(utteranceId)
                    }
                    if (!latestDisposed && activeUtteranceIds.isEmpty()) {
                        phase = LiveVoicePhase.PAUSED
                    }
                }
            }
        })
        ttsRef.value = engine

        // Auto-begin listening right away
        mainHandler.postDelayed({
            if (!latestDisposed && !latestMuted) {
                startListeningRef.value()
            }
        }, 120L)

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
        initialValue = 0.93f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "OrbBreathe"
    )
    val smoothRms by animateFloatAsState(
        targetValue = when (phase) {
            LiveVoicePhase.LISTENING -> rmsLevel
            LiveVoicePhase.SPEAKING -> 0.72f
            LiveVoicePhase.THINKING -> 0.35f
            else -> 0f
        },
        animationSpec = tween(durationMillis = 100),
        label = "SmoothRms"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val orbAccent by animateColorAsState(
        targetValue = when (phase) {
            LiveVoicePhase.LISTENING -> primaryColor
            LiveVoicePhase.THINKING -> Color(0xFF4FC3F7)
            LiveVoicePhase.SPEAKING -> Color(0xFF10B981)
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

                // Male / Female AI Voice Selector Pill
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AiVoiceGender.entries.forEach { gender ->
                            val isSelected = selectedGender == gender
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = if (isSelected) primaryColor else Color.Transparent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable { switchVoiceGender(gender) }
                                    .testTag("live_voice_gender_${gender.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (gender == AiVoiceGender.FEMALE) Icons.Default.Face else Icons.Default.Person,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = gender.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (effectivePlanBitmap != null) {
                Spacer(modifier = Modifier.height(8.dp))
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
                            text = "Floor Plan Loaded in Context",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryColor
                        )
                    }
                }
            }

            if (isMediaMuted) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VolumeOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Phone media volume is muted — turn volume up to hear AI voice.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.55f))

            // Interactive Animated Gemini Live-style Glowing Orb
            Box(
                modifier = Modifier
                    .size(220.dp)
                    .clip(CircleShape)
                    .clickable {
                        when (phase) {
                            LiveVoicePhase.SPEAKING -> {
                                ttsRef.value?.stop()
                                activeUtteranceIds.clear()
                                streamFinishedRef.value = true
                                isMuted = false
                                idleRetryCount = 0
                                mainHandler.postDelayed({
                                    startListeningRef.value()
                                }, 100L)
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
                                orbAccent.copy(alpha = 0.32f),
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
                                orbAccent.copy(alpha = 0.62f)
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
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            val statusLabel = when (phase) {
                LiveVoicePhase.LISTENING -> stringResource(R.string.ai_live_listening)
                LiveVoicePhase.THINKING -> "Responding fast…"
                LiveVoicePhase.SPEAKING -> "Speaking (${selectedGender.label} voice)… tap orb to interrupt"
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
                        else -> "Speak naturally—responses start playing aloud right away."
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

            // Bottom Action Bar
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
                            activeUtteranceIds.clear()
                            streamFinishedRef.value = true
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
