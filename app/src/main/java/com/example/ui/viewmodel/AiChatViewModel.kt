package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.ParsedWall
import com.example.data.local.entity.WallLayoutSegment
import com.example.data.local.entity.encodeWallLayoutJson
import com.example.data.local.entity.serializeParsedWalls
import com.example.data.remote.AiChatRepository
import com.example.data.remote.AiConversationDoc
import com.example.data.remote.DailyQuotaExceededException
import com.example.data.remote.EntitlementStatus
import com.example.data.remote.SubscriptionRepository
import com.example.utils.CurrencyCatalog
import com.example.utils.LocalPriceEstimate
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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val TAG = "AiChatViewModel"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val PLAN_PRIMARY_TIMEOUT_MS = 38_000L
private const val PLAN_FALLBACK_TIMEOUT_MS = 22_000L
private const val VOICE_PRIMARY_TIMEOUT_MS = 15_000L
private const val VOICE_FALLBACK_TIMEOUT_MS = 25_000L
private const val STOP_TIMEOUT_MILLIS = 5_000L
internal const val MAX_EXTRACTED_WALLS = 160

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

data class AttachedPlanDocument(
    val bytes: ByteArray,
    val mimeType: String = "application/pdf",
    val displayName: String = "Architectural_Plan.pdf",
    val formatBadge: String = "PDF",
    val extractedSummaryText: String? = null
)

data class AiChatMessage(
    val id: String,
    val text: String,
    val isUser: Boolean,
    val seqTimeMs: Long = 0L,
    val imageBitmap: Bitmap? = null,
    val pdfDocLabel: String? = null,
    val pdfDocBadge: String? = null,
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
            "You are BlockMaster AI, a Chartered Civil/Structural Engineer and Quantity Surveyor (COREN/NIQS) " +
                "inside the Block Master app.\n" +
                "Core Architectural, Structural & Calculation Intelligence:\n" +
                "1. Complex Drawing, Blueprint & Structural Plan Interpretation:\n" +
                "   - Read gridlines (A, B, C... / 1, 2, 3...), dimension chains, scale bars, notes, and unit systems cleanly " +
                "(convert mm e.g. 3600->3.60m, cm e.g. 360->3.60m, or ft-in e.g. 12'-6\"->3.81m directly to meters; cross-check sub-dimensions against overall spans).\n" +
                "   - Classify masonry wall thicknesses accurately: 9-inch (225mm) external/load-bearing walls, 6-inch (150mm) internal partitions, " +
                "and 4-inch (100mm) light/toilet partition walls.\n" +
                "   - NEVER DOUBLE-COUNT SHARED PARTITIONS: in multi-room flats/bungalows/duplexes, each physical internal partition separating two rooms is counted ONCE.\n" +
                "   - Exclude non-masonry elements from blockwork walls: do not treat dashed roof eaves/overhangs, open veranda edges, stairs, gates openings, or furniture outlines as solid block walls. Mention reinforced concrete columns, beams, and lintels separately.\n" +
                "   - Read Door & Window Schedules (D1, D2, W1, W2) when shown (e.g., 1.2x2.1m entrance, 0.9x2.1m room door, 0.75x2.1m WC door, 1.8x1.2m living window, 0.6x0.6m toilet window); default to 0.9m x 2.1m doors, 1.2m x 1.2m windows, and 3.0m height only when omitted.\n" +
                "   - Always list every wall section clearly in meters (e.g. Wall 1 (Top Exterior): 12.0m x 3.0m, 0 doors, 2 windows 1.8x1.2m) so measurements sync directly to the Block Calculator & 3D CAD View.\n" +
                "   - STRUCTURAL & BIM SOFTWARE EXPORTS (ProtaStructure, CSC Orion, AutoCAD DXF/DWG, Revit/ArchiCAD IFC, ETABS, SAP2000, STAAD, Excel/CSV schedules):\n" +
                "     * When a DXF/IFC/ETABS/XLSX/Prota/Orion file digest is attached, parse exact vector coordinates, grid axes, beam/column/wall spans, storey definitions (St01, St02, GF, 1F, Level 1/2), masonry infill runs, and member schedules.\n" +
                "     * MULTI-STOREY LOGIC (ProtaStructure / Orion / Architectural Floors): Identify every floor level independently (0 = Ground Floor / St01, 1 = 1st Floor / St02, 2 = 2nd Floor / St03, etc.). Handle typical floors explicitly (expand typical storeys into their respective floor numbers), note independent upper-floor partitions/cantilevers/setbacks vs Ground Floor, and exclude RC slabs/beams/columns from hollow sandcrete blockwork while accounting for clear storey height.\n" +
                "2. Exact Nigeria NIS 87 Block & Molding Material Formulas (ZERO Calculation Mistakes):\n" +
                "   - Block face area with 12.5mm mortar joint = ((BlockLengthMm + 12.5)/1000) * ((BlockHeightMm + 12.5)/1000). Standard 450x225mm block = 0.4625 * 0.2375 = 0.10984375 m2/block (~9.104 blocks/m2).\n" +
                "   - Net Masonry Area = max(0, sum(L * H) - sum(Doors_W*H + Windows_W*H)).\n" +
                "   - Total Blocks = ceil((NetArea / BlockFaceAreaWithMortar) * (1 + Wastage%/100)) (default 10% wastage).\n" +
                "   - Sandcrete Block Molding Materials (Nigeria NIS 87 Volume Method for molding those blocks, default 1:6 mix or user/drawing mix C:S):\n" +
                "     * Solid fraction per hollow block: 9\" (225mm) = 67% (0.01526 m3/pc), 6\" (150mm) = 70% (0.01063 m3/pc), 4\" (100mm) = 75% (0.00759 m3/pc).\n" +
                "     * Dry compacted volume = TotalBlocks * SolidVolPerBlock * 1.25.\n" +
                "     * Cement bags (50kg OPC @ 1440 kg/m3 = 0.034722 m3/bag) = ceil((DryVol * C/(C+S)) / 0.034722).\n" +
                "     * Sharp sand tonnes (@ 1600 kg/m3) = (DryVol * S/(C+S)) * 1.60.\n" +
                "3. Multimodal Voice Notes, PDF/CAD Files & Site Photos: Listen carefully to voice notes, inspect attached PDFs, DXF/IFC/Prota/Orion files, images, or site photos, and provide accurate, practical Naira BOQ and structural guidance."
        )
    }

    private val liveVoiceSystemPrompt = content {
        text(
            "You are BlockMaster Live, a fast, friendly, conversational AI civil engineering and site assistant inside the Block Master app.\n" +
                "Always reply quickly in natural, warm, clear spoken English sentences (typically 2 to 4 crisp sentences unless the user asks for full calculations). " +
                "Never use markdown formatting, asterisks, hashtags, or bullet lists so every sentence sounds smooth when read aloud right away. " +
                "Use Nigeria NIS 87 masonry metrics (10% wastage, ~9.1 blocks per square meter, 1:6 volumetric cement/sand molding mix) and give Naira guidance directly."
        )
    }

    private val calculatorPlanSchema = Schema.obj(
        properties = mapOf(
            "projectName" to Schema.string(
                "Short descriptive project name from the drawing or discussion (e.g., '2-Storey Residential Duplex')"
            ),
            "storeyCount" to Schema.integer(
                "Total number of storeys/floors in the building (1 = bungalow/single storey, 2 = Ground + 1st Floor duplex, 3 = G+2, etc., range 1..20)"
            ),
            "blockWidthInches" to Schema.double(
                "Primary structural masonry block thickness in inches: 9.0 (225mm), 6.0 (150mm), or 4.0 (100mm)"
            ),
            "blockLengthMm" to Schema.double(
                "Standard block length in mm (usually 450.0)"
            ),
            "blockHeightMm" to Schema.double(
                "Standard block height in mm (usually 225.0)"
            ),
            "mixCementParts" to Schema.double(
                "Block molding cement mix ratio part by volume (default 1.0 unless specified on drawing/chat)"
            ),
            "mixSandParts" to Schema.double(
                "Block molding sharp sand mix ratio part by volume (default 6.0, or 5.0/7.0/8.0 if specified)"
            ),
            "wastageFactorPercent" to Schema.double(
                "Wastage factor percent (default 10.0 unless specified)"
            ),
            "walls" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "floorIndex" to Schema.integer("0-based storey index: 0 = Ground Floor (St01), 1 = First Floor (St02), 2 = Second Floor (St03), etc."),
                        "label" to Schema.string("Short architectural name (e.g., 'GF Grid 1 Exterior', '1F Master Bedroom Partition')"),
                        "x1M" to Schema.double("Start X position in meters (+X left-to-right across plan, shared building datum (0,0) across ALL floors)"),
                        "y1M" to Schema.double("Start Y position in meters (+Y bottom-to-top across plan, shared building datum (0,0) across ALL floors)"),
                        "x2M" to Schema.double("End X position in meters"),
                        "y2M" to Schema.double("End Y position in meters"),
                        "lengthM" to Schema.double("Exact wall length in meters matching hypot(x2M-x1M, y2M-y1M)"),
                        "heightM" to Schema.double("Wall height in meters on this storey (default 3.0 if omitted on plan)"),
                        "isExterior" to Schema.boolean("True for outer perimeter/load-bearing walls, false for internal partition walls"),
                        "doorCount" to Schema.integer("Number of door openings on this physical wall segment (>= 0)"),
                        "doorWidthM" to Schema.double("Average/representative door opening width in meters for this wall (e.g. 0.9, 1.2, 0.75; default 0.9)"),
                        "doorHeightM" to Schema.double("Door opening height in meters for this wall (default 2.1)"),
                        "windowCount" to Schema.integer("Number of window openings on this physical wall segment (>= 0)"),
                        "windowWidthM" to Schema.double("Average/representative window width in meters for this wall (e.g. 1.2, 1.8, 0.6; default 1.2)"),
                        "windowHeightM" to Schema.double("Average/representative window height in meters for this wall (e.g. 1.2, 0.6; default 1.2)"),
                        "doorPositions" to Schema.array(
                            items = Schema.double("Normalized fraction 0.06..0.94 along wall from (x1M,y1M) to (x2M,y2M)"),
                            description = "Normalized center positions of doors along this wall; empty array if doorCount is 0"
                        ),
                        "windowPositions" to Schema.array(
                            items = Schema.double("Normalized fraction 0.06..0.94 along wall from (x1M,y1M) to (x2M,y2M)"),
                            description = "Normalized center positions of windows along this wall; empty array if windowCount is 0"
                        )
                    )
                ),
                description = "All unique physical exterior and interior masonry wall segments across ALL storeys (no duplicate shared room partitions on the same floor), up to 160 segments"
            )
        )
    )

    private val jsonExtractionSystemPrompt = content {
        text(
            "You are a precision CAD/BIM architectural and structural digitizer for Block Master.\n" +
                "Extract the exact physical masonry wall geometry across EVERY storey/floor in meters so the Calculator quantities AND stacked 3D CAD view match the plan faithfully.\n" +
                "Strict Engineering Rules:\n" +
                "1. UNIT CONVERSION: Read dimension lines and gridlines carefully (3600mm = 3.60m, 450cm = 4.50m, 12'-0\" = 3.66m). Verify interior room chains add up to outer overall building dimensions.\n" +
                "2. MULTI-STOREY STACKING (ProtaStructure / Orion / Architectural Floors): Detect how many storeys exist (`storeyCount`, 1..20) and assign each wall its exact 0-based `floorIndex` (0 = Ground/St01, 1 = First/St02, 2 = Second/St03, ...). " +
                "Align ALL floors to the SAME shared Grid/Footprint origin (0,0) at bottom-left so upper storeys stack cleanly vertically above Ground Floor in 3D! Never offset upper floor plans side-by-side horizontally even if drawn side-by-side on the sheet. Expand typical floors into separate floorIndex entries.\n" +
                "3. COORDINATE TOPOLOGY: Connected T-junctions and L-corners on each floor MUST share identical (x, y) endpoints so walls join cleanly. Make lengthM match hypot(x2M-x1M, y2M-y1M).\n" +
                "4. ZERO DOUBLE-COUNTING PER FLOOR: Never emit the same shared internal partition wall twice on the SAME floor! (Upper floors may of course have their own walls stacked above lower floors.)\n" +
                "5. EXCLUDE NON-WALLS: Do not convert dashed roof eaves overhangs, veranda slab borders, steps, furniture, or open archways into block walls.\n" +
                "6. OPENINGS & SCHEDULES: Read actual door/window schedule dimensions (e.g., D1 0.9x2.1, D2 0.75x2.1, entrance 1.2x2.1, W1 1.8x1.2, WC 0.6x0.6) into per-wall doorWidthM/doorHeightM/windowWidthM/windowHeightM. Default wall heightM = 3.0 if omitted.\n" +
                "7. Emit up to $MAX_EXTRACTED_WALLS unique masonry wall segments across all storeys."
        )
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        maxTokens: Int = 4096
    ): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = maxTokens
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
            systemInstruction = jsonExtractionSystemPrompt
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400)
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW, maxTokens = 4096)
    }

    private val primaryPlanAnalysisModel by lazy {
        // Higher reasoning depth for complex structural/architectural drawings & PDFs
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.MEDIUM, maxTokens = 8192)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL, maxTokens = 4096)
    }

    private val fallbackPlanAnalysisModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL, maxTokens = 8192)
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
        createJsonExtractionModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.MEDIUM)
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
    private val _attachedDocsBySeq = MutableStateFlow<Map<Long, AttachedPlanDocument>>(emptyMap())
    private val _voiceNotesBySeq = MutableStateFlow<Map<Long, Pair<String, Int>>>(emptyMap())

    // Tracks the latest drawing/image/PDF per conversation for Calculator extraction & Live voice Q&A
    private val _planBitmapByConv = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    private val _planDocumentByConv = MutableStateFlow<Map<String, AttachedPlanDocument>>(emptyMap())
    private var lastSubmittedPlanBitmap: Bitmap? = null
    private var lastSubmittedPlanDocument: AttachedPlanDocument? = null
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
        _attachedDocsBySeq,
        _voiceNotesBySeq
    ) { docs, imageMap, docMap, voiceMap ->
        docs.map { doc ->
            val vn = if (doc.role == "user") voiceMap[doc.seqTimeMs] else null
            val pdf = if (doc.role == "user") docMap[doc.seqTimeMs] else null
            AiChatMessage(
                id = doc.id,
                text = doc.text,
                isUser = doc.role == "user",
                seqTimeMs = doc.seqTimeMs,
                imageBitmap = if (doc.role == "user") imageMap[doc.seqTimeMs] else null,
                pdfDocLabel = pdf?.displayName,
                pdfDocBadge = pdf?.formatBadge,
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

    val activePlanDocument: StateFlow<AttachedPlanDocument?> = combine(
        _activeConversationId,
        _planDocumentByConv
    ) { convId, docMap ->
        if (convId != null) docMap[convId] else null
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
        lastSubmittedPlanDocument = null
        if (_uiState.value !is AiChatUiState.Loading && _uiState.value !is AiChatUiState.Streaming) {
            _uiState.value = AiChatUiState.Idle
        }
    }

    fun selectConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        _activeConversationId.value = conversationId
        lastSubmittedPlanBitmap = _planBitmapByConv.value[conversationId]
        lastSubmittedPlanDocument = _planDocumentByConv.value[conversationId]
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
                lastSubmittedPlanDocument = null
                _uiState.value = AiChatUiState.Idle
            }
        }
    }

    fun sendMessage(
        rawText: String,
        attachedImage: Bitmap? = null,
        attachedDocument: AttachedPlanDocument? = null
    ) {
        executeChatTurn(
            rawText = rawText,
            attachedImage = attachedImage,
            attachedDocument = attachedDocument,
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
        attachedImage: Bitmap? = null,
        attachedDocument: AttachedPlanDocument? = null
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
        if (attachedDocument != null) {
            _attachedDocsBySeq.value = _attachedDocsBySeq.value + (seqTimeMs to attachedDocument)
            lastSubmittedPlanDocument = attachedDocument
        }

        val currentConvId = _activeConversationId.value
        val activePlanFallback = if (attachedImage == null && currentConvId != null) {
            _planBitmapByConv.value[currentConvId]
        } else {
            null
        }
        val activeDocFallback = if (attachedDocument == null && currentConvId != null) {
            _planDocumentByConv.value[currentConvId]
        } else {
            null
        }
        val effectiveImage = attachedImage ?: activePlanFallback
        val effectiveDoc = attachedDocument ?: activeDocFallback

        val historySnapshot = messages.value.map { turn ->
            content(if (turn.isUser) "user" else "model") {
                text(turn.text)
            }
        }

        val persistedText = when {
            attachedDocument != null -> "[${attachedDocument.formatBadge}: ${attachedDocument.displayName}] 🎤 Voice Note ($durLabel)"
            attachedImage != null -> "[Attached Image] 🎤 Voice Note ($durLabel)"
            else -> "🎤 Voice Note ($durLabel)"
        }

        val baseAudioPrompt = if (effectiveImage != null || effectiveDoc != null) {
            "Listen carefully to this voice note from the user and inspect the attached structural/architectural drawing or software export. " +
                "Answer their spoken question directly with exact wall runs, openings, and Nigeria NIS 87 block, cement, and sand numbers."
        } else {
            "Listen carefully to this voice note from the user and understand everything they asked. " +
                "Reply directly, clearly, and helpfully as BlockMaster AI."
        }
        val audioPrompt = if (effectiveDoc?.extractedSummaryText != null) {
            "$baseAudioPrompt\n\n[ATTACHED SOFTWARE FILE: ${effectiveDoc.displayName} (${effectiveDoc.formatBadge})]\n${effectiveDoc.extractedSummaryText}"
        } else {
            baseAudioPrompt
        }

        val multimodalContent = content("user") {
            if (effectiveImage != null) {
                image(effectiveImage)
            }
            if (effectiveDoc != null && effectiveDoc.extractedSummaryText == null) {
                part(InlineDataPart(effectiveDoc.bytes, effectiveDoc.mimeType))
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
            if (attachedDocument != null) {
                _planDocumentByConv.value = _planDocumentByConv.value + (resolvedConvId to attachedDocument)
            }

            val hasPlanAttachment = effectiveImage != null || effectiveDoc != null
            try {
                val replyText = runWithFallback(
                    primary = if (hasPlanAttachment) primaryPlanAnalysisModel else primaryModel,
                    fallback = if (hasPlanAttachment) fallbackPlanAnalysisModel else fallbackModel,
                    primaryTimeoutMs = if (hasPlanAttachment) PLAN_PRIMARY_TIMEOUT_MS else PRIMARY_TIMEOUT_MS,
                    fallbackTimeoutMs = if (hasPlanAttachment) PLAN_FALLBACK_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
                ) { model ->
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
            attachedDocument = null,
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
        attachedDocument: AttachedPlanDocument?,
        isVoiceTurn: Boolean,
        onSpeakSentenceChunk: ((String) -> Unit)?,
        onReplyComplete: ((String) -> Unit)?,
        onTurnError: ((String) -> Unit)?
    ) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() && attachedImage == null && attachedDocument == null) return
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
        val activeDocFallback = if (attachedDocument == null && attachedImage == null && currentConvId != null && isVoiceTurn) {
            _planDocumentByConv.value[currentConvId]
        } else {
            null
        }
        val effectiveImageForTurn = attachedImage ?: activePlanFallback
        val effectiveDocForTurn = attachedDocument ?: activeDocFallback
        val hasPlanMedia = effectiveImageForTurn != null || effectiveDocForTurn != null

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
        if (attachedDocument != null) {
            _attachedDocsBySeq.value = _attachedDocsBySeq.value + (seqTimeMs to attachedDocument)
            lastSubmittedPlanDocument = attachedDocument
        }

        val persistedText = when {
            attachedDocument != null && trimmed.isEmpty() -> "[Uploaded ${attachedDocument.formatBadge}: ${attachedDocument.displayName}]"
            attachedDocument != null -> "[${attachedDocument.formatBadge}: ${attachedDocument.displayName}] $trimmed"
            attachedImage != null && trimmed.isEmpty() -> "[Uploaded Drawing/Image for Analysis]"
            attachedImage != null -> "[Attached Image] $trimmed"
            else -> trimmed
        }

        val basePromptText = when {
            effectiveDocForTurn?.extractedSummaryText != null && trimmed.isEmpty() ->
                "Thoroughly analyze this ${effectiveDocForTurn.formatBadge} file exported from architectural/structural software (${effectiveDocForTurn.displayName}). " +
                    "Interpret all walls, grid spans, member/partition tags, storey heights, and openings/schedules into meters. Distinguish RC beams/columns from masonry block walls, " +
                    "do NOT double-count shared internal partitions, and calculate exact net masonry area, +10% sandcrete blocks, and Nigeria NIS 87 cement bags & sharp sand tonnes (1:6 mix)."
            hasPlanMedia && trimmed.isEmpty() ->
                "Thoroughly inspect this architectural/structural drawing or plan sheet. Identify gridlines, rooms, overall & chain dimensions " +
                    "(convert mm/cm/ft cleanly to meters and verify sub-dimensions sum correctly), wall thicknesses (9\" external vs 6\"/4\" partition), " +
                    "door/window schedule sizes, and trace EVERY unique physical masonry wall run ONCE (do not double-count shared internal partitions " +
                    "and exclude roof eaves/furniture/steps). Default wall height to 3.0m if not noted. Compute exact net masonry area, +10% sandcrete blocks, " +
                    "and Nigeria NIS 87 volumetric molding cement bags (50kg @ 1440 kg/m3) & sharp sand tonnes (@ 1600 kg/m3) for 1:6 mix."
            else -> trimmed
        }
        val finalPromptText = if (effectiveDocForTurn?.extractedSummaryText != null) {
            "$basePromptText\n\n[ATTACHED STRUCTURAL / CAD FILE: ${effectiveDocForTurn.displayName} (${effectiveDocForTurn.formatBadge})]\n${effectiveDocForTurn.extractedSummaryText}"
        } else {
            basePromptText
        }

        val multimodalContent: Content = content("user") {
            if (effectiveImageForTurn != null) {
                image(effectiveImageForTurn)
            }
            if (effectiveDocForTurn != null && effectiveDocForTurn.extractedSummaryText == null) {
                part(InlineDataPart(effectiveDocForTurn.bytes, effectiveDocForTurn.mimeType))
            }
            text(finalPromptText)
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
            if (attachedDocument != null) {
                _planDocumentByConv.value = _planDocumentByConv.value + (resolvedConvId to attachedDocument)
            }

            try {
                val selectedPrimary = when {
                    isVoiceTurn -> liveVoicePrimaryModel
                    hasPlanMedia -> primaryPlanAnalysisModel
                    else -> primaryModel
                }
                val selectedFallback = when {
                    isVoiceTurn -> liveVoiceFallbackModel
                    hasPlanMedia -> fallbackPlanAnalysisModel
                    else -> fallbackModel
                }
                val pTimeout = when {
                    isVoiceTurn -> VOICE_PRIMARY_TIMEOUT_MS
                    hasPlanMedia -> PLAN_PRIMARY_TIMEOUT_MS
                    else -> PRIMARY_TIMEOUT_MS
                }
                val fTimeout = when {
                    isVoiceTurn -> VOICE_FALLBACK_TIMEOUT_MS
                    hasPlanMedia -> PLAN_FALLBACK_TIMEOUT_MS
                    else -> FALLBACK_TIMEOUT_MS
                }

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
        pendingDocument: AttachedPlanDocument? = null,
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
        val docForExtraction = pendingDocument
            ?: (convId?.let { _planDocumentByConv.value[it] })
            ?: lastSubmittedPlanDocument

        if (currentMessages.isEmpty() && imageForExtraction == null && docForExtraction == null) {
            _uiState.value = AiChatUiState.Error("Upload a drawing/PDF or discuss wall dimensions first before sending to Calculator.")
            return
        }

        val lastMessageId = currentMessages.lastOrNull()?.id ?: "none"
        val mediaKey = when {
            pendingBitmap != null -> "pb_${System.identityHashCode(pendingBitmap)}_${pendingBitmap.width}x${pendingBitmap.height}"
            pendingDocument != null -> "pd_${pendingDocument.displayName.hashCode()}_${pendingDocument.bytes.size}"
            imageForExtraction != null -> "ib_${System.identityHashCode(imageForExtraction)}"
            docForExtraction != null -> "id_${docForExtraction.displayName.hashCode()}_${docForExtraction.bytes.size}"
            else -> "text_only"
        }
        val cacheKey = "${convId ?: "draft"}_${lastMessageId}_$mediaKey"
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

                val conversationSummary = currentMessages.takeLast(12).joinToString("\n\n") { msg ->
                    val speaker = if (msg.isUser) "USER" else "AI_ANALYSIS"
                    "$speaker: ${msg.text}"
                }

                val attachedStructSection = docForExtraction?.extractedSummaryText?.let { summary ->
                    "\n\n[ATTACHED STRUCTURAL / CAD SOFTWARE DATA (${docForExtraction.formatBadge}: ${docForExtraction.displayName})]\n$summary"
                }.orEmpty()

                val extractionPrompt = content("user") {
                    if (imageForExtraction != null) {
                        image(imageForExtraction)
                    }
                    if (docForExtraction != null && docForExtraction.extractedSummaryText == null) {
                        part(InlineDataPart(docForExtraction.bytes, docForExtraction.mimeType))
                    }
                    text(
                        "Digitize the structural/architectural plan, attached software export, and engineering discussion below into exact 3D multi-storey floor-plan JSON so BOTH " +
                            "the Block Calculator totals (storeys, per-storey walls, per-wall openings, block dimensions, mix ratio) AND the stacked 3D view footprint match the plan accurately.\n" +
                            "Critical Checks:\n" +
                            "- Use meters for all coordinates, lengths, heights, and opening sizes.\n" +
                            "- Detect total storeys (`storeyCount`, 1..20) and assign each wall's 0-based `floorIndex` (0 = Ground/St01, 1 = 1st Floor/St02, 2 = 2nd Floor/St03, ...).\n" +
                            "- Origin (0,0) = shared bottom-left grid datum across ALL floors (+X right, +Y up) so upper floors stack cleanly vertically above Ground Floor in 3D.\n" +
                            "- Share exact corner coordinates where walls meet on each floor so exterior perimeter and internal room partitions connect seamlessly.\n" +
                            "- NEVER emit duplicate shared internal partition walls on the same floor.\n" +
                            "- Ignore dashed roof overhangs, loose furniture, and open steps/arches when building masonry wall segments.\n" +
                            "- Extract actual schedule dimensions into doorWidthM, doorHeightM, windowWidthM, windowHeightM per wall (defaults: door 0.9x2.1m, window 1.2x1.2m, wall heightM 3.0m).\n" +
                            "- Extract blockWidthInches (9.0, 6.0, or 4.0), blockLengthMm (450.0), blockHeightMm (225.0), mixCementParts (1.0), mixSandParts (6.0), and wastageFactorPercent (10.0) if noted.\n" +
                            "- Emit up to $MAX_EXTRACTED_WALLS unique physical wall sections across all storeys.$attachedStructSection\n\n" +
                            "Conversation context:\n$conversationSummary"
                    )
                }

                val rawJson = runWithFallback(
                    primary = primaryJsonModel,
                    fallback = fallbackJsonModel,
                    primaryTimeoutMs = PLAN_PRIMARY_TIMEOUT_MS,
                    fallbackTimeoutMs = PLAN_FALLBACK_TIMEOUT_MS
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
        return AiPlanSanitizer.parseAndSanitizePlanJson(rawJson = rawJson, userId = userId)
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

    suspend fun estimateLocalMaterialPrice(
        currencyCode: String,
        blockWidthMm: Double,
        blockHeightMm: Double,
        blockLengthMm: Double,
        locationHint: String
    ): Result<LocalPriceEstimate> {
        val info = CurrencyCatalog.byCode(currencyCode)
        val regionLabel = locationHint.trim().ifEmpty { info.region }
        val prompt = """
            Give a realistic approximate market price estimate for ONE hollow concrete/sandcrete masonry block and ONE typical local delivery/logistics trip in $regionLabel using currency ${info.code} (${info.name}).
            Block dimensions: ${blockLengthMm.toInt()}x${blockHeightMm.toInt()}x${blockWidthMm.toInt()} mm.
            Respond with ONLY valid JSON matching this exact structure (no markdown, no explanation):
            {"currencyCode":"${info.code}","locationLabel":"$regionLabel","unitBlockLow":0,"unitBlockHigh":0,"unitBlockSuggested":0,"transportEstimate":0,"note":"1 short sentence mentioning this is an approximate range"}
            All numbers must be positive numeric values in ${info.code} for a single block (unitBlock*) and a typical small delivery trip (transportEstimate).
        """.trimIndent()

        val sysInstruction = content {
            text("You are BlockMaster AI, a civil engineering quantity estimator. Return ONLY valid JSON with realistic approximate local masonry material price ranges in the requested currency.")
        }

        val models = listOf(
            "gemini-4-hydrogen" to ThinkingLevel.LOW,
            "gemini-3.5-flash-lite" to ThinkingLevel.MINIMAL
        )

        var lastError: Exception? = null
        for ((modelName, level) in models) {
            try {
                val model = Firebase.ai.generativeModel(
                    modelName = modelName,
                    generationConfig = generationConfig {
                        responseMimeType = "application/json"
                        maxOutputTokens = 512
                        thinkingConfig = thinkingConfig { thinkingLevel = level }
                    },
                    systemInstruction = sysInstruction
                )
                val response = withTimeout(25_000L) {
                    model.generateContent(prompt)
                }
                val rawText = response.text?.trim().orEmpty()
                val cleaned = rawText
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()
                val startIdx = cleaned.indexOf('{')
                val endIdx = cleaned.lastIndexOf('}')
                if (startIdx < 0 || endIdx <= startIdx) {
                    throw IllegalStateException("AI returned an unexpected response format.")
                }
                val obj = JSONObject(cleaned.substring(startIdx, endIdx + 1))
                val low = obj.optDouble("unitBlockLow", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                val high = obj.optDouble("unitBlockHigh", low).takeIf { it.isFinite() && it > 0.0 } ?: low
                val suggested = obj.optDouble("unitBlockSuggested", if (low > 0 && high > 0) (low + high) / 2.0 else low)
                    .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                if (suggested <= 0.0) {
                    throw IllegalStateException("Could not determine a valid local price estimate.")
                }
                val transport = obj.optDouble("transportEstimate", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                val note = obj.optString("note", "Approximate market range — confirm with a local supplier.")
                    .trim()
                    .ifEmpty { "Approximate market range — confirm with a local supplier." }
                return Result.success(
                    LocalPriceEstimate(
                        currencyCode = info.code,
                        locationLabel = obj.optString("locationLabel", regionLabel).ifBlank { regionLabel },
                        unitBlockLow = CurrencyCatalog.roundForCurrency(if (low > 0) low else suggested, info.code),
                        unitBlockHigh = CurrencyCatalog.roundForCurrency(if (high > 0) high else suggested, info.code),
                        unitBlockSuggested = CurrencyCatalog.roundForCurrency(suggested, info.code),
                        transportEstimate = CurrencyCatalog.roundForCurrency(transport, info.code),
                        note = note
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Could not fetch local price estimate. Please try again."))
    }
}
