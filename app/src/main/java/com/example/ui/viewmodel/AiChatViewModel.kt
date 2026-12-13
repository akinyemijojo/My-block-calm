package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.ParsedWall
import com.example.data.local.entity.WallLayoutSegment
import com.example.data.local.entity.encodeWallLayoutJson
import com.example.data.remote.AiChatRepository
import com.example.data.remote.AiConversationDoc
import com.example.data.remote.DailyQuotaExceededException
import com.example.data.remote.EntitlementStatus
import com.example.data.remote.SubscriptionRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val TAG = "AiChatViewModel"
private const val PRIMARY_TIMEOUT_MS = 40_000L
private const val FALLBACK_TIMEOUT_MS = 40_000L
private const val VOICE_PRIMARY_TIMEOUT_MS = 15_000L
private const val VOICE_FALLBACK_TIMEOUT_MS = 25_000L
private const val STOP_TIMEOUT_MILLIS = 5_000L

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

enum class AiVoiceGender(val label: String) {
    FEMALE("Female"),
    MALE("Male")
}

data class AiConversationSummary(
    val id: String,
    val title: String,
    val previewText: String,
    val updatedAtMs: Long
)

data class AiChatMessage(
    val id: String,
    val text: String,
    val isUser: Boolean,
    val seqTimeMs: Long = 0L,
    val imageBitmap: Bitmap? = null,
    val voiceNotePath: String? = null,
    val voiceNoteDurationSec: Int = 0
)

data class AiQuotaStatus(
    val isAdmin: Boolean = false,
    val isProActive: Boolean = false,
    val usedToday: Int = 0,
    val dailyLimit: Int = AiChatRepository.DAILY_USER_REQUEST_LIMIT
) {
    val hasFullAccess: Boolean
        get() = isAdmin || isProActive

    val remainingToday: Int
        get() = if (hasFullAccess) Int.MAX_VALUE else (dailyLimit - usedToday).coerceAtLeast(0)

    val isLimitReached: Boolean
        get() = !hasFullAccess && usedToday >= dailyLimit
}

sealed interface AiChatUiState {
    data object Idle : AiChatUiState
    data object Loading : AiChatUiState
    data class Streaming(val partialText: String) : AiChatUiState
    data class Error(val message: String) : AiChatUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AiChatViewModel(
    private val repository: AiChatRepository,
    private val subscriptionRepository: SubscriptionRepository,
    private val currentUserId: String
) : ViewModel() {

    private val systemPrompt = content {
        text(
            "You are BlockMaster AI, an expert civil/structural engineering quantity surveyor, " +
                "architectural plan reader, and versatile problem-solving assistant inside the Block Master app.\n" +
                "Core capabilities & intelligence:\n" +
                "1. Architectural & Structural Drawing Analysis: When given a floor plan, elevation, foundation layout, " +
                "site sketch, or structural drawing, carefully read room labels, gridlines, scale/dimensions (convert mm, cm, " +
                "ft/in cleanly to meters), external vs internal wall thicknesses (9-inch/225mm load-bearing, 6-inch/150mm " +
                "partition, 4-inch/100mm light walls), doors, windows, and columns.\n" +
                "   - Always list the extracted wall runs/sections clearly in meters (e.g., Wall 1: 12.0m x 3.0m, 2 doors, 3 windows) " +
                "and state any reasonable engineering assumptions clearly (e.g., standard 3.0m wall height, 0.9m x 2.1m doors, " +
                "1.2m x 1.2m windows) so the measurements can be sent straight to the app's Block Calculator.\n" +
                "   - Compute gross wall area, openings deduction, net masonry area, net & +10% wastage sandcrete blocks, " +
                "cement bags (standard 1:6 mortar: ~50 pcs per bag for 9\", ~65 pcs/bag for 6\", ~80 pcs/bag for 4\"), " +
                "and sharp sand (~0.35 tonnes per cement bag).\n" +
                "2. Voice Notes & Multimodal Help: When the user sends a spoken voice note audio file, listen attentively, " +
                "understand every question or wall dimension stated in the voice note, and reply directly and thoroughly.\n" +
                "3. General Vision & Site Photos: Accurately inspect construction photos, block quality, site layouts, " +
                "BOQs, invoices, or any everyday photo uploaded by the user.\n" +
                "4. Smart General & Engineering Intelligence: Give direct, practical, accurate answers on construction " +
                "methods, mix ratios, lintels/pillars, cost optimization, and everyday questions without unnecessary fluff."
        )
    }

    private val liveVoiceSystemPrompt = content {
        text(
            "You are BlockMaster Live, a fast, friendly, conversational AI civil engineering and site assistant inside the Block Master app.\n" +
                "Always reply quickly in natural, warm, clear spoken English sentences (typically 2 to 4 crisp sentences unless the user asks for full calculations). " +
                "Never use markdown formatting, asterisks, hashtags, or bullet lists so every sentence sounds smooth when read aloud right away. " +
                "Give exact masonry numbers (blocks, cement bags, sharp sand tonnes, and Naira tips) directly."
        )
    }

    private val calculatorPlanSchema = Schema.obj(
        properties = mapOf(
            "projectName" to Schema.string(
                "Short descriptive project name from the drawing or discussion (e.g., '3-Bedroom Bungalow Walls')"
            ),
            "blockWidthInches" to Schema.double(
                "Primary masonry block thickness in inches: usually 9.0, 6.0, or 4.0"
            ),
            "walls" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "label" to Schema.string("Short architectural name of this wall (e.g., 'Top Exterior', 'Left Exterior', 'Bedroom Partition')"),
                        "x1M" to Schema.double("Start X position in meters (+X goes left-to-right across the drawing, origin 0 at bottom-left)"),
                        "y1M" to Schema.double("Start Y position in meters (+Y goes bottom-to-top up the drawing, origin 0 at bottom-left)"),
                        "x2M" to Schema.double("End X position in meters"),
                        "y2M" to Schema.double("End Y position in meters"),
                        "lengthM" to Schema.double("Wall length in meters matching hypot(x2M-x1M, y2M-y1M)"),
                        "heightM" to Schema.double("Wall height in meters (default 3.0 if omitted)"),
                        "isExterior" to Schema.boolean("True for outer perimeter/load-bearing walls, false for internal partition walls"),
                        "doorCount" to Schema.integer("Number of door openings in this wall (>= 0)"),
                        "windowCount" to Schema.integer("Number of window openings in this wall (>= 0)"),
                        "doorPositions" to Schema.array(
                            items = Schema.double("Normalized fraction 0.08..0.92 along the wall from (x1M,y1M) to (x2M,y2M)"),
                            description = "Normalized center positions of doors along this wall; empty array if doorCount is 0"
                        ),
                        "windowPositions" to Schema.array(
                            items = Schema.double("Normalized fraction 0.08..0.92 along the wall from (x1M,y1M) to (x2M,y2M)"),
                            description = "Normalized center positions of windows along this wall; empty array if windowCount is 0"
                        )
                    )
                ),
                description = "All exterior perimeter walls and interior partition walls in exact 2D plan coordinates (meters)"
            )
        )
    )

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )

    private fun createJsonExtractionModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = calculatorPlanSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are an expert architectural CAD/BIM digitizer for Block Master.\n" +
                        "Given a floor plan, structural drawing, or wall description, reconstruct the EXACT 2D geometry in meters " +
                        "so the 3D view model reproduces the drawing's exact shape, wall count, lengths, corners, interior partitions, " +
                        "and door/window placements.\n" +
                        "Coordinate rules:\n" +
                        "1. Origin (0,0) is bottom-left of the building footprint; +X goes RIGHT, +Y goes UP (top of drawing has largest yM).\n" +
                        "2. Connected corners MUST share identical (x, y) coordinates so walls join cleanly (L-shapes, U-shapes, rectangles, partitions).\n" +
                        "3. Convert mm/cm/ft to meters accurately (e.g., 4500mm = 4.5m, 12ft = 3.66m) and ensure hypot(x2M-x1M, y2M-y1M) matches lengthM.\n" +
                        "4. Include every exterior wall segment AND every interior room partition wall (up to 36 segments total) plus exact normalized " +
                        "doorPositions and windowPositions along each wall from (x1M,y1M) to (x2M,y2M)."
                )
            }
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400)
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    // Ultra-fast interactive Live Voice primary model (MINIMAL thinking = near-instant TTFT)
    private val liveVoicePrimaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                maxOutputTokens = 450
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = liveVoiceSystemPrompt
        )
    }

    private val liveVoiceFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                maxOutputTokens = 550
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = liveVoiceSystemPrompt
        )
    }

    private val primaryJsonModel by lazy {
        createJsonExtractionModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackJsonModel by lazy {
        createJsonExtractionModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private val _uiState = MutableStateFlow<AiChatUiState>(AiChatUiState.Idle)
    val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

    private val _isExtractingPlan = MutableStateFlow(false)
    val isExtractingPlan: StateFlow<Boolean> = _isExtractingPlan.asStateFlow()

    // Always starts as null on launch so users open onto a fresh chat page
    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    // In-memory attachment caches keyed by seqTimeMs
    private val _attachedImagesBySeq = MutableStateFlow<Map<Long, Bitmap>>(emptyMap())
    private val _voiceNotesBySeq = MutableStateFlow<Map<Long, Pair<String, Int>>>(emptyMap())

    // Tracks the latest drawing/image bitmap per conversation for Calculator extraction & Live voice Q&A
    private val _planBitmapByConv = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    private var lastSubmittedPlanBitmap: Bitmap? = null
    private val extractedPlanCache = mutableMapOf<String, BlockProject>()

    val conversations: StateFlow<List<AiConversationSummary>> = repository.observeConversations(currentUserId)
        .map { docs -> docs.map { it.toSummary() } }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing AI conversation history", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val messages: StateFlow<List<AiChatMessage>> = combine(
        _activeConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                repository.observeConversationMessages(currentUserId, convId)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing AI chat messages", rootError)
                        _uiState.value = AiChatUiState.Error(
                            rootError.localizedMessage ?: "Failed to load saved AI chat history."
                        )
                        emit(emptyList())
                    }
            }
        },
        _attachedImagesBySeq,
        _voiceNotesBySeq
    ) { docs, imageMap, voiceMap ->
        docs.map { doc ->
            val vn = if (doc.role == "user") voiceMap[doc.seqTimeMs] else null
            AiChatMessage(
                id = doc.id,
                text = doc.text,
                isUser = doc.role == "user",
                seqTimeMs = doc.seqTimeMs,
                imageBitmap = if (doc.role == "user") imageMap[doc.seqTimeMs] else null,
                voiceNotePath = vn?.first,
                voiceNoteDurationSec = vn?.second ?: 0
            )
        }
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val activePlanBitmap: StateFlow<Bitmap?> = combine(
        _activeConversationId,
        _planBitmapByConv
    ) { convId, bitmapMap ->
        if (convId != null) bitmapMap[convId] else null
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null
        )

    val quotaStatus: StateFlow<AiQuotaStatus> = combine(
        repository.observeTodayQuota(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing AI daily quota", firestoreError ?: error)
                emit(0)
            },
        subscriptionRepository.observeEntitlement(currentUserId)
            .catch { emit(EntitlementStatus(isAdmin = repository.isCurrentUserVerifiedAdmin())) }
    ) { usedCount, entitlement ->
        AiQuotaStatus(
            isAdmin = entitlement.isAdmin,
            isProActive = entitlement.isProActive,
            usedToday = usedCount,
            dailyLimit = AiChatRepository.DAILY_USER_REQUEST_LIMIT
        )
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = AiQuotaStatus(
                isAdmin = repository.isCurrentUserVerifiedAdmin(),
                isProActive = false,
                usedToday = 0,
                dailyLimit = AiChatRepository.DAILY_USER_REQUEST_LIMIT
            )
        )

    private fun AiConversationDoc.toSummary(): AiConversationSummary {
        val timestampMs = updatedAt?.toDate()?.time ?: seqTimeMs
        return AiConversationSummary(
            id = id,
            title = title.ifBlank { "Untitled Chat" },
            previewText = previewText,
            updatedAtMs = timestampMs
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryModel,
        fallback: GenerativeModel = fallbackModel,
        primaryTimeoutMs: Long = PRIMARY_TIMEOUT_MS,
        fallbackTimeoutMs: Long = FALLBACK_TIMEOUT_MS,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(fallbackTimeoutMs) { block(fallback) }
    }

    fun startNewChat() {
        _activeConversationId.value = null
        lastSubmittedPlanBitmap = null
        if (_uiState.value !is AiChatUiState.Loading && _uiState.value !is AiChatUiState.Streaming) {
            _uiState.value = AiChatUiState.Idle
        }
    }

    fun selectConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        _activeConversationId.value = conversationId
        lastSubmittedPlanBitmap = _planBitmapByConv.value[conversationId]
        if (_uiState.value is AiChatUiState.Error) {
            _uiState.value = AiChatUiState.Idle
        }
    }

    fun deleteConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        viewModelScope.launch {
            val result = repository.deleteConversation(currentUserId, conversationId)
            if (result.isFailure) {
                _uiState.value = AiChatUiState.Error(
                    result.exceptionOrNull()?.localizedMessage ?: "Failed to delete saved conversation."
                )
            } else if (_activeConversationId.value == conversationId) {
                _activeConversationId.value = null
                lastSubmittedPlanBitmap = null
                _uiState.value = AiChatUiState.Idle
            }
        }
    }

    fun sendMessage(rawText: String, attachedImage: Bitmap? = null) {
        executeChatTurn(
            rawText = rawText,
            attachedImage = attachedImage,
            isVoiceTurn = false,
            onSpeakSentenceChunk = null,
            onReplyComplete = null,
            onTurnError = null
        )
    }

    fun sendVoiceNote(
        audioFilePath: String,
        audioBytes: ByteArray,
        durationSec: Int,
        attachedImage: Bitmap? = null
    ) {
        if (audioBytes.isEmpty()) return
        if (_uiState.value is AiChatUiState.Loading || _uiState.value is AiChatUiState.Streaming) {
            return
        }

        val quota = quotaStatus.value
        if (!quota.hasFullAccess && quota.isLimitReached) {
            _uiState.value = AiChatUiState.Error(
                "Daily limit reached (${quota.dailyLimit}/${quota.dailyLimit} free requests used today). Upgrade to Pro for unlimited AI."
            )
            return
        }

        val seqTimeMs = System.currentTimeMillis()
        val mins = durationSec / 60
        val secs = durationSec % 60
        val durLabel = String.format(Locale.US, "%d:%02d", mins, secs)
        _voiceNotesBySeq.value = _voiceNotesBySeq.value + (seqTimeMs to (audioFilePath to durationSec))
        if (attachedImage != null) {
            _attachedImagesBySeq.value = _attachedImagesBySeq.value + (seqTimeMs to attachedImage)
            lastSubmittedPlanBitmap = attachedImage
        }

        val currentConvId = _activeConversationId.value
        val activePlanFallback = if (attachedImage == null && currentConvId != null) {
            _planBitmapByConv.value[currentConvId]
        } else {
            null
        }
        val effectiveImage = attachedImage ?: activePlanFallback

        val historySnapshot = messages.value.map { turn ->
            content(if (turn.isUser) "user" else "model") {
                text(turn.text)
            }
        }

        val persistedText = if (attachedImage != null) {
            "[Attached Image] 🎤 Voice Note ($durLabel)"
        } else {
            "🎤 Voice Note ($durLabel)"
        }

        val audioPrompt = if (effectiveImage != null) {
            "Listen carefully to this voice note from the user and look at the attached drawing/image. " +
                "Answer their spoken question directly and thoroughly with accurate engineering metrics and costs."
        } else {
            "Listen carefully to this voice note from the user and understand everything they asked. " +
                "Reply directly, clearly, and helpfully as BlockMaster AI."
        }

        val multimodalContent = content("user") {
            if (effectiveImage != null) {
                image(effectiveImage)
            }
            part(InlineDataPart(audioBytes, "audio/mp4"))
            text(audioPrompt)
        }

        _uiState.value = AiChatUiState.Loading

        viewModelScope.launch {
            val reserveResult = repository.reserveRequestAndSaveUserMessage(
                userId = currentUserId,
                conversationId = currentConvId,
                text = persistedText,
                seqTimeMs = seqTimeMs
            )
            if (reserveResult.isFailure) {
                val err = reserveResult.exceptionOrNull()
                val msg = when (err) {
                    is DailyQuotaExceededException -> err.message
                    else -> err?.localizedMessage ?: "Unable to verify daily AI quota. Please check your connection."
                } ?: "Unable to send voice note."
                _uiState.value = AiChatUiState.Error(msg)
                return@launch
            }

            val resolvedConvId = reserveResult.getOrThrow().conversationId
            if (_activeConversationId.value != resolvedConvId) {
                _activeConversationId.value = resolvedConvId
            }
            if (attachedImage != null) {
                _planBitmapByConv.value = _planBitmapByConv.value + (resolvedConvId to attachedImage)
            }

            try {
                val replyText = runWithFallback { model ->
                    _uiState.value = AiChatUiState.Loading
                    val chat = model.startChat(history = historySnapshot)
                    val accumulatedText = StringBuilder()
                    chat.sendMessageStream(multimodalContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            accumulatedText.append(delta)
                            _uiState.value = AiChatUiState.Streaming(accumulatedText.toString())
                        }
                    }
                    accumulatedText.toString()
                }

                if (replyText.isNotBlank()) {
                    val saveResult = repository.saveModelMessage(
                        userId = currentUserId,
                        conversationId = resolvedConvId,
                        text = replyText.trim(),
                        seqTimeMs = System.currentTimeMillis()
                    )
                    if (saveResult.isFailure) {
                        _uiState.value = AiChatUiState.Error(
                            saveResult.exceptionOrNull()?.localizedMessage
                                ?: "Response received, but saving chat history failed."
                        )
                    } else {
                        _uiState.value = AiChatUiState.Idle
                    }
                } else {
                    _uiState.value = AiChatUiState.Error("BlockMaster AI could not hear a question in that voice note. Please try recording again clearly.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Voice note request timed out", e)
                _uiState.value = AiChatUiState.Error("Voice note request timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice note AI generation failed", e)
                _uiState.value = AiChatUiState.Error(e.localizedMessage ?: "Failed to process voice note.")
            }
        }
    }

    fun sendVoiceTurn(
        spokenText: String,
        attachedImage: Bitmap? = null,
        onSpeakSentenceChunk: (String) -> Unit = {},
        onReplyForSpeech: (String) -> Unit,
        onFailure: (String) -> Unit
    ) {
        executeChatTurn(
            rawText = spokenText,
            attachedImage = attachedImage,
            isVoiceTurn = true,
            onSpeakSentenceChunk = { chunk -> onSpeakSentenceChunk(cleanTextForSpeech(chunk)) },
            onReplyComplete = { reply -> onReplyForSpeech(cleanTextForSpeech(reply)) },
            onTurnError = onFailure
        )
    }

    private fun findSentenceFlushBoundary(text: String, startIndex: Int): Int {
        if (text.length <= startIndex) return -1
        for (i in startIndex until text.length) {
            val ch = text[i]
            if (ch == '\n') return i + 1
            if (ch == '.' || ch == '!' || ch == '?') {
                val nextIsBoundary = (i + 1 < text.length && text[i + 1].isWhitespace())
                if (nextIsBoundary) return i + 1
            }
        }
        // If clause grows long without punctuation, flush smoothly on comma or space
        if (text.length - startIndex >= 135) {
            val commaIdx = text.lastIndexOf(", ", text.length - 1)
            if (commaIdx > startIndex + 40) return commaIdx + 1
            val spaceIdx = text.lastIndexOf(' ', text.length - 1)
            if (spaceIdx > startIndex + 60) return spaceIdx + 1
        }
        return -1
    }

    private fun executeChatTurn(
        rawText: String,
        attachedImage: Bitmap?,
        isVoiceTurn: Boolean,
        onSpeakSentenceChunk: ((String) -> Unit)?,
        onReplyComplete: ((String) -> Unit)?,
        onTurnError: ((String) -> Unit)?
    ) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() && attachedImage == null) return
        if (_uiState.value is AiChatUiState.Loading || _uiState.value is AiChatUiState.Streaming) {
            onTurnError?.invoke("Please wait for the current response to finish.")
            return
        }

        val quota = quotaStatus.value
        if (!quota.hasFullAccess && quota.isLimitReached) {
            val limitMsg = "Daily limit reached (${quota.dailyLimit}/${quota.dailyLimit} free requests used today). Upgrade to Pro for unlimited AI."
            _uiState.value = AiChatUiState.Error(limitMsg)
            onTurnError?.invoke(limitMsg)
            return
        }

        val currentConvId = _activeConversationId.value
        val activePlanFallback = if (attachedImage == null && currentConvId != null && isVoiceTurn) {
            _planBitmapByConv.value[currentConvId]
        } else {
            null
        }
        val effectiveImageForTurn = attachedImage ?: activePlanFallback

        val historyLimit = if (isVoiceTurn) 8 else 20
        val historySnapshot = messages.value.takeLast(historyLimit).map { turn ->
            content(if (turn.isUser) "user" else "model") {
                text(turn.text)
            }
        }

        val seqTimeMs = System.currentTimeMillis()
        if (attachedImage != null) {
            _attachedImagesBySeq.value = _attachedImagesBySeq.value + (seqTimeMs to attachedImage)
            lastSubmittedPlanBitmap = attachedImage
        }

        val persistedText = when {
            attachedImage != null && trimmed.isEmpty() -> "[Uploaded Drawing/Image for Analysis]"
            attachedImage != null -> "[Attached Image] $trimmed"
            else -> trimmed
        }

        val basePrompt = when {
            attachedImage != null && trimmed.isEmpty() ->
                "Analyze this architectural/structural drawing or image clearly. If it is a floor plan or wall layout, " +
                    "identify the rooms, dimensions in meters, wall thickness (9\", 6\", or 4\"), door/window counts, " +
                    "state assumed standard wall height (e.g., 3.0m) if omitted, and list each wall run with total blocks, " +
                    "cement bags, and sharp sand."
            else -> trimmed
        }

        val multimodalContent: Content = content("user") {
            if (effectiveImageForTurn != null) {
                image(effectiveImageForTurn)
            }
            text(basePrompt)
        }

        _uiState.value = AiChatUiState.Loading

        viewModelScope.launch {
            val reserveResult = repository.reserveRequestAndSaveUserMessage(
                userId = currentUserId,
                conversationId = currentConvId,
                text = persistedText,
                seqTimeMs = seqTimeMs
            )
            if (reserveResult.isFailure) {
                val err = reserveResult.exceptionOrNull()
                val msg = when (err) {
                    is DailyQuotaExceededException -> err.message
                    else -> err?.localizedMessage ?: "Unable to verify daily AI quota. Please ensure you are signed in and online."
                } ?: "Unable to send message."
                _uiState.value = AiChatUiState.Error(msg)
                onTurnError?.invoke(msg)
                return@launch
            }

            val resolvedConvId = reserveResult.getOrThrow().conversationId
            if (_activeConversationId.value != resolvedConvId) {
                _activeConversationId.value = resolvedConvId
            }
            if (attachedImage != null) {
                _planBitmapByConv.value = _planBitmapByConv.value + (resolvedConvId to attachedImage)
            }

            try {
                val selectedPrimary = if (isVoiceTurn) liveVoicePrimaryModel else primaryModel
                val selectedFallback = if (isVoiceTurn) liveVoiceFallbackModel else fallbackModel
                val pTimeout = if (isVoiceTurn) VOICE_PRIMARY_TIMEOUT_MS else PRIMARY_TIMEOUT_MS
                val fTimeout = if (isVoiceTurn) VOICE_FALLBACK_TIMEOUT_MS else FALLBACK_TIMEOUT_MS

                val replyText = runWithFallback(
                    primary = selectedPrimary,
                    fallback = selectedFallback,
                    primaryTimeoutMs = pTimeout,
                    fallbackTimeoutMs = fTimeout
                ) { model ->
                    _uiState.value = AiChatUiState.Loading
                    val chat = model.startChat(history = historySnapshot)
                    val accumulatedText = StringBuilder()
                    var spokenCursor = 0

                    chat.sendMessageStream(multimodalContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            accumulatedText.append(delta)
                            val fullSoFar = accumulatedText.toString()
                            _uiState.value = AiChatUiState.Streaming(fullSoFar)

                            if (isVoiceTurn && onSpeakSentenceChunk != null) {
                                while (true) {
                                    val cutEnd = findSentenceFlushBoundary(fullSoFar, spokenCursor)
                                    if (cutEnd <= spokenCursor) break
                                    val sentence = fullSoFar.substring(spokenCursor, cutEnd).trim()
                                    spokenCursor = cutEnd
                                    if (sentence.isNotEmpty()) {
                                        onSpeakSentenceChunk(sentence)
                                    }
                                }
                            }
                        }
                    }

                    val finalStr = accumulatedText.toString()
                    if (isVoiceTurn && onSpeakSentenceChunk != null && spokenCursor < finalStr.length) {
                        val tail = finalStr.substring(spokenCursor).trim()
                        if (tail.isNotEmpty()) {
                            onSpeakSentenceChunk(tail)
                        }
                    }
                    finalStr
                }

                if (replyText.isNotBlank()) {
                    val trimmedReply = replyText.trim()
                    if (isVoiceTurn) {
                        // Release Live Voice UI immediately without blocking on Firestore write
                        _uiState.value = AiChatUiState.Idle
                        onReplyComplete?.invoke(trimmedReply)
                        viewModelScope.launch {
                            repository.saveModelMessage(
                                userId = currentUserId,
                                conversationId = resolvedConvId,
                                text = trimmedReply,
                                seqTimeMs = System.currentTimeMillis()
                            )
                        }
                    } else {
                        val saveResult = repository.saveModelMessage(
                            userId = currentUserId,
                            conversationId = resolvedConvId,
                            text = trimmedReply,
                            seqTimeMs = System.currentTimeMillis()
                        )
                        if (saveResult.isFailure) {
                            val saveErr = saveResult.exceptionOrNull()?.localizedMessage
                                ?: "Response received, but saving chat history failed."
                            _uiState.value = AiChatUiState.Error(saveErr)
                            onTurnError?.invoke(saveErr)
                        } else {
                            _uiState.value = AiChatUiState.Idle
                            onReplyComplete?.invoke(trimmedReply)
                        }
                    }
                } else {
                    val emptyErr = "BlockMaster AI returned an empty response. Please try again."
                    _uiState.value = AiChatUiState.Error(emptyErr)
                    onTurnError?.invoke(emptyErr)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "BlockMaster AI request timed out after fallback attempt", e)
                val timeoutMsg = "Request timed out. Please check your connection and try again."
                _uiState.value = AiChatUiState.Error(timeoutMsg)
                onTurnError?.invoke(timeoutMsg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "BlockMaster AI generation failed", e)
                val failMsg = e.localizedMessage ?: "Failed to get a response from BlockMaster AI."
                _uiState.value = AiChatUiState.Error(failMsg)
                onTurnError?.invoke(failMsg)
            }
        }
    }

    fun extractPlanToCalculator(
        pendingBitmap: Bitmap? = null,
        onExtracted: (BlockProject) -> Unit
    ) {
        if (_isExtractingPlan.value || _uiState.value is AiChatUiState.Loading || _uiState.value is AiChatUiState.Streaming) {
            return
        }
        val currentMessages = messages.value
        val convId = _activeConversationId.value
        val imageForExtraction = pendingBitmap
            ?: currentMessages.lastOrNull { it.imageBitmap != null }?.imageBitmap
            ?: (convId?.let { _planBitmapByConv.value[it] })
            ?: lastSubmittedPlanBitmap

        if (currentMessages.isEmpty() && imageForExtraction == null) {
            _uiState.value = AiChatUiState.Error("Upload a drawing or discuss wall dimensions first before sending to Calculator.")
            return
        }

        val lastMessageId = currentMessages.lastOrNull()?.id ?: "img_${imageForExtraction?.hashCode() ?: 0}"
        val cacheKey = "${convId ?: "draft"}_$lastMessageId"
        extractedPlanCache[cacheKey]?.let { cached ->
            onExtracted(cached.copy(timestamp = System.currentTimeMillis()))
            return
        }

        val quota = quotaStatus.value
        if (!quota.hasFullAccess && quota.isLimitReached) {
            _uiState.value = AiChatUiState.Error(
                "Daily limit reached (${quota.dailyLimit}/${quota.dailyLimit}). Upgrade to Pro to extract drawings anytime."
            )
            return
        }

        _isExtractingPlan.value = true

        viewModelScope.launch {
            try {
                val quotaCheck = repository.reserveQuotaOnly(currentUserId)
                if (quotaCheck.isFailure) {
                    val err = quotaCheck.exceptionOrNull()
                    _uiState.value = AiChatUiState.Error(
                        err?.localizedMessage ?: "Unable to verify AI quota before Calculator import."
                    )
                    return@launch
                }

                val conversationSummary = currentMessages.takeLast(8).joinToString("\n\n") { msg ->
                    val speaker = if (msg.isUser) "USER" else "AI_ANALYSIS"
                    "$speaker: ${msg.text}"
                }

                val extractionPrompt = content("user") {
                    if (imageForExtraction != null) {
                        image(imageForExtraction)
                    }
                    text(
                        "Digitize the structural/architectural drawing and conversation below into exact 2D floor-plan JSON so both " +
                            "the Block Calculator counts AND the 3D view model match the drawing's exact wall count, positions, corners, " +
                            "dimensions, and openings.\n" +
                            "Rules:\n" +
                            "- Use meters for all coordinates, lengths, and heights.\n" +
                            "- Origin (0,0) = bottom-left of plan; +X goes right, +Y goes up toward top of drawing.\n" +
                            "- Share exact corner coordinates between meeting walls so exterior shells and interior room partitions lock together.\n" +
                            "- If wall height wasn't shown, default heightM = 3.0.\n" +
                            "- Snap blockWidthInches to 9.0 (225mm), 6.0 (150mm), or 4.0 (100mm) (default 9.0 if unclear).\n" +
                            "- List 1 to 36 wall sections covering all sides & internal partitions with accurate door/window counts and positions.\n\n" +
                            "Conversation context:\n$conversationSummary"
                    )
                }

                val rawJson = runWithFallback(
                    primary = primaryJsonModel,
                    fallback = fallbackJsonModel
                ) { model ->
                    val sb = StringBuilder()
                    model.generateContentStream(extractionPrompt).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            sb.append(delta)
                        }
                    }
                    sb.toString().trim()
                }

                val project = parseExtractedProjectJson(rawJson, currentUserId)
                extractedPlanCache[cacheKey] = project
                onExtracted(project)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Plan extraction timed out", e)
                _uiState.value = AiChatUiState.Error("Drawing extraction timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to extract plan for Calculator", e)
                _uiState.value = AiChatUiState.Error(
                    e.localizedMessage ?: "Could not extract wall measurements for the Block Calculator."
                )
            } finally {
                _isExtractingPlan.value = false
            }
        }
    }

    private fun parseExtractedProjectJson(rawJson: String, userId: String): BlockProject {
        val json = JSONObject(rawJson)
        val projectName = json.optString("projectName", "Drawing Plan Estimate")
            .trim()
            .ifEmpty { "Drawing Plan Estimate" }
            .take(80)

        val rawInches = json.optDouble("blockWidthInches", 9.0)
        val snappedInches = when {
            rawInches.isNaN() || rawInches <= 0.0 -> 9.0
            rawInches >= 7.5 -> 9.0
            rawInches >= 5.0 -> 6.0
            else -> 4.0
        }
        val widthMm = when (snappedInches) {
            9.0 -> 225.0
            6.0 -> 150.0
            else -> 100.0
        }

        val wallsJson = json.optJSONArray("walls")
        val parsedWalls = mutableListOf<ParsedWall>()
        val rawLayouts = mutableListOf<WallLayoutSegment>()
        if (wallsJson != null) {
            val count = wallsJson.length().coerceAtMost(36)
            for (i in 0 until count) {
                val obj = wallsJson.optJSONObject(i) ?: continue
                val x1 = obj.optDouble("x1M", Double.NaN)
                val y1 = obj.optDouble("y1M", Double.NaN)
                val x2 = obj.optDouble("x2M", Double.NaN)
                val y2 = obj.optDouble("y2M", Double.NaN)
                val declaredLen = obj.optDouble("lengthM", 0.0)
                val hasValidCoords = !x1.isNaN() && !y1.isNaN() && !x2.isNaN() && !y2.isNaN() &&
                    hypot(x2 - x1, y2 - y1) >= 0.25

                val rawLength = when {
                    declaredLen > 0.25 && (!hasValidCoords || kotlin.math.abs(declaredLen - hypot(x2 - x1, y2 - y1)) <= 0.35) -> declaredLen
                    hasValidCoords -> hypot(x2 - x1, y2 - y1)
                    else -> declaredLen
                }
                val len = ((rawLength * 100.0).roundToInt() / 100.0).coerceIn(0.4, 500.0)
                val height = ((obj.optDouble("heightM", 3.0) * 100.0).roundToInt() / 100.0)
                    .let { if (it <= 0.2) 3.0 else it }
                    .coerceIn(0.5, 25.0)
                val doors = obj.optInt("doorCount", 0).coerceIn(0, 20)
                val windows = obj.optInt("windowCount", 0).coerceIn(0, 30)
                val isExt = obj.optBoolean("isExterior", true)
                val label = obj.optString("label", "Wall ${i + 1}").trim()

                val doorPositions = buildList {
                    val arr = obj.optJSONArray("doorPositions")
                    if (arr != null) {
                        for (j in 0 until arr.length()) {
                            val v = arr.optDouble(j, -1.0)
                            if (v in 0.05..0.95) add((v * 100.0).roundToInt() / 100.0)
                        }
                    }
                }
                val windowPositions = buildList {
                    val arr = obj.optJSONArray("windowPositions")
                    if (arr != null) {
                        for (j in 0 until arr.length()) {
                            val v = arr.optDouble(j, -1.0)
                            if (v in 0.05..0.95) add((v * 100.0).roundToInt() / 100.0)
                        }
                    }
                }

                parsedWalls.add(ParsedWall(len, height, doors, windows))
                if (hasValidCoords) {
                    rawLayouts.add(
                        WallLayoutSegment(
                            label = label,
                            x1M = (x1 * 100.0).roundToInt() / 100.0,
                            y1M = (y1 * 100.0).roundToInt() / 100.0,
                            x2M = (x2 * 100.0).roundToInt() / 100.0,
                            y2M = (y2 * 100.0).roundToInt() / 100.0,
                            isExterior = isExt,
                            doorPositions = doorPositions,
                            windowPositions = windowPositions
                        )
                    )
                }
            }
        }

        val finalWalls = if (parsedWalls.isEmpty()) {
            listOf(ParsedWall(length = 15.0, height = 3.0, doorCount = 1, windowCount = 2))
        } else {
            parsedWalls
        }

        val layoutJson = if (rawLayouts.size == parsedWalls.size && rawLayouts.isNotEmpty()) {
            val minX = rawLayouts.minOf { kotlin.math.min(it.x1M, it.x2M) }
            val minY = rawLayouts.minOf { kotlin.math.min(it.y1M, it.y2M) }
            val normalized = rawLayouts.map { seg ->
                seg.copy(
                    x1M = ((seg.x1M - minX) * 100.0).roundToInt() / 100.0,
                    y1M = ((seg.y1M - minY) * 100.0).roundToInt() / 100.0,
                    x2M = ((seg.x2M - minX) * 100.0).roundToInt() / 100.0,
                    y2M = ((seg.y2M - minY) * 100.0).roundToInt() / 100.0
                )
            }
            encodeWallLayoutJson(normalized)
        } else {
            ""
        }

        val serialized = finalWalls.joinToString("|") {
            "${it.length},${it.height},${it.doorCount},${it.windowCount}"
        }

        return BlockProject(
            id = 0,
            name = projectName,
            timestamp = System.currentTimeMillis(),
            userId = userId,
            blockWidthInches = snappedInches,
            blockWidthMm = widthMm,
            blockHeightMm = 225.0,
            blockLengthMm = 450.0,
            wallHeightM = finalWalls.first().height,
            wallLengthM = finalWalls.first().length,
            wallCount = finalWalls.size,
            wallDimensionsText = serialized,
            wallLayoutJson = layoutJson,
            doorCount = finalWalls.sumOf { it.doorCount },
            windowCount = finalWalls.sumOf { it.windowCount }
        )
    }

    private fun cleanTextForSpeech(text: String): String {
        return text
            .replace(Regex("[*#`~_]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1800)
    }

    fun dismissError() {
        if (_uiState.value is AiChatUiState.Error) {
            _uiState.value = AiChatUiState.Idle
        }
    }
}
