package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.local.entity.BlockProject
import com.example.ui.viewmodel.AiChatMessage
import com.example.ui.viewmodel.AiChatUiState
import com.example.ui.viewmodel.AiChatViewModel
import com.example.ui.viewmodel.AiConversationSummary
import com.example.ui.viewmodel.AttachedPlanDocument
import com.example.ui.viewmodel.StructuralFileParser
import com.example.utils.getDebugAppCheckSecret
import com.example.utils.resolveDebugAppCheckSecret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BlockMasterAiScreen(
    aiViewModel: AiChatViewModel,
    onBack: () -> Unit,
    onApplyPlanToCalculator: (BlockProject) -> Unit = {},
    onRequestUpgrade: (String) -> Unit = {}
) {
    val messages by aiViewModel.messages.collectAsStateWithLifecycle()
    val conversations by aiViewModel.conversations.collectAsStateWithLifecycle()
    val activeConversationId by aiViewModel.activeConversationId.collectAsStateWithLifecycle()
    val uiState by aiViewModel.uiState.collectAsStateWithLifecycle()
    val quotaStatus by aiViewModel.quotaStatus.collectAsStateWithLifecycle()
    val isExtractingPlan by aiViewModel.isExtractingPlan.collectAsStateWithLifecycle()
    val activePlanBitmap by aiViewModel.activePlanBitmap.collectAsStateWithLifecycle()
    val activePlanDocument by aiViewModel.activePlanDocument.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var attachedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var attachedDocument by remember { mutableStateOf<AttachedPlanDocument?>(null) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showLiveVoiceOverlay by remember { mutableStateOf(false) }

    // WhatsApp-style Voice Note recording & playback state
    var isRecordingVoiceNote by remember { mutableStateOf(false) }
    var recordingElapsedSec by remember { mutableIntStateOf(0) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var mediaRecorderRef by remember { mutableStateOf<MediaRecorder?>(null) }
    var pendingMicAction by remember { mutableStateOf<String?>(null) } // "live" or "note"
    var playingVoiceNoteId by remember { mutableStateOf<String?>(null) }
    var voiceMediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val listState = rememberLazyListState()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val textToolbar = LocalTextToolbar.current

    fun stopVoicePlayback() {
        try {
            voiceMediaPlayer?.stop()
            voiceMediaPlayer?.release()
        } catch (_: Exception) {
        }
        voiceMediaPlayer = null
        playingVoiceNoteId = null
    }

    fun toggleVoicePlayback(msgId: String, filePath: String) {
        if (playingVoiceNoteId == msgId) {
            stopVoicePlayback()
            return
        }
        stopVoicePlayback()
        try {
            val player = MediaPlayer().apply {
                setDataSource(filePath)
                prepare()
                setOnCompletionListener {
                    playingVoiceNoteId = null
                    try { it.release() } catch (_: Exception) {}
                    if (voiceMediaPlayer === it) voiceMediaPlayer = null
                }
                start()
            }
            voiceMediaPlayer = player
            playingVoiceNoteId = msgId
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to play voice note.", Toast.LENGTH_SHORT).show()
            stopVoicePlayback()
        }
    }

    fun cancelVoiceNoteRecording() {
        try {
            mediaRecorderRef?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaRecorderRef?.release()
        } catch (_: Exception) {
        }
        mediaRecorderRef = null
        isRecordingVoiceNote = false
        recordingElapsedSec = 0
        recordingFile?.delete()
        recordingFile = null
    }

    fun beginVoiceNoteRecording() {
        if (isRecordingVoiceNote) return
        stopVoicePlayback()
        textToolbar.hide()
        focusManager.clearFocus(force = true)
        try {
            val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
            val outFile = File(dir, "vn_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(16_000)
                setAudioEncodingBitRate(32_000)
                setAudioChannels(1)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorderRef = recorder
            recordingFile = outFile
            recordingElapsedSec = 0
            isRecordingVoiceNote = true
        } catch (e: Exception) {
            mediaRecorderRef?.release()
            mediaRecorderRef = null
            isRecordingVoiceNote = false
            Toast.makeText(
                context,
                e.localizedMessage ?: "Unable to access microphone for voice note.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun sendRecordedVoiceNote() {
        if (!isRecordingVoiceNote) return
        val file = recordingFile
        val duration = recordingElapsedSec.coerceAtLeast(1)
        try {
            mediaRecorderRef?.stop()
        } catch (_: Exception) {
            // Short tap stop may throw RuntimeException if < ~200ms
            cancelVoiceNoteRecording()
            Toast.makeText(context, "Voice note too short — hold or speak a second longer.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            mediaRecorderRef?.release()
        } catch (_: Exception) {
        }
        mediaRecorderRef = null
        isRecordingVoiceNote = false
        recordingElapsedSec = 0
        recordingFile = null

        if (file == null || !file.exists() || file.length() < 512L) {
            file?.delete()
            Toast.makeText(context, "No audio captured. Please try speaking again.", Toast.LENGTH_SHORT).show()
            return
        }

        val imageToSend = attachedBitmap
        val docToSend = attachedDocument
        attachedBitmap = null
        attachedDocument = null
        coroutineScope.launch {
            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
            if (bytes.size > 15 * 1024 * 1024) {
                Toast.makeText(context, "Voice note is too large. Keep it under 2 minutes.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            aiViewModel.sendVoiceNote(
                audioFilePath = file.absolutePath,
                audioBytes = bytes,
                durationSec = duration,
                attachedImage = imageToSend,
                attachedDocument = docToSend
            )
        }
    }

    LaunchedEffect(isRecordingVoiceNote) {
        while (isRecordingVoiceNote) {
            delay(1_000L)
            recordingElapsedSec += 1
            if (recordingElapsedSec >= 120) {
                sendRecordedVoiceNote()
                break
            }
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (granted) {
            textToolbar.hide()
            focusManager.clearFocus(force = true)
            if (action == "note") {
                beginVoiceNoteRecording()
            } else {
                showLiveVoiceOverlay = true
            }
        } else {
            Toast.makeText(
                context,
                "Microphone permission is required for voice chat & voice notes.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val hasFullProAccess = quotaStatus.hasFullAccess

    val openLiveVoiceChat = {
        if (!hasFullProAccess) {
            onRequestUpgrade("Live Voice AI Chat is a Pro feature. Subscribe (from ₦500/week) to talk hands-free on site.")
        } else {
            cancelVoiceNoteRecording()
            stopVoicePlayback()
            val hasMicPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMicPerm) {
                textToolbar.hide()
                focusManager.clearFocus(force = true)
                showLiveVoiceOverlay = true
            } else {
                pendingMicAction = "live"
                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val startVoiceNoteFlow = {
        val hasMicPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMicPerm) {
            beginVoiceNoteRecording()
        } else {
            pendingMicAction = "note"
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val decoded = loadScaledBitmapFromUri(context, uri, maxDimensionPx = 2048)
                if (decoded != null) {
                    attachedBitmap = decoded
                    attachedDocument = null
                } else {
                    Toast.makeText(
                        context,
                        "Could not load that image. Please try another picture.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch {
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
                val name = resolveUriDisplayName(context, uri)
                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                val looksImage = mime.startsWith("image/") ||
                    ext in setOf("png", "jpg", "jpeg", "webp", "bmp", "heic", "heif")
                if (looksImage) {
                    val decoded = loadScaledBitmapFromUri(context, uri, maxDimensionPx = 2048)
                    if (decoded != null) {
                        attachedBitmap = decoded
                        attachedDocument = null
                        return@launch
                    }
                }
                val loadedDoc = loadStructuralDocumentFromUri(context, uri, name, mime)
                if (loadedDoc != null) {
                    attachedDocument = loadedDoc
                    attachedBitmap = null
                } else {
                    Toast.makeText(
                        context,
                        "Could not read that file (keep size under 15 MB).",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val dismissEditorAndNavigateBack = {
        cancelVoiceNoteRecording()
        stopVoicePlayback()
        showLiveVoiceOverlay = false
        textToolbar.hide()
        focusManager.clearFocus(force = true)
        aiViewModel.startNewChat()
        onBack()
    }

    BackHandler {
        when {
            isRecordingVoiceNote -> cancelVoiceNoteRecording()
            showLiveVoiceOverlay -> showLiveVoiceOverlay = false
            drawerState.isOpen -> coroutineScope.launch { drawerState.close() }
            else -> dismissEditorAndNavigateBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cancelVoiceNoteRecording()
            stopVoicePlayback()
            textToolbar.hide()
        }
    }

    val isBusy = uiState is AiChatUiState.Loading || uiState is AiChatUiState.Streaming || isExtractingPlan
    val isQuotaBlocked = quotaStatus.isLimitReached
    val hasPendingAttachment = attachedBitmap != null || attachedDocument != null
    val canSend = (inputText.isNotBlank() || hasPendingAttachment) && !isBusy && !isQuotaBlocked

    val sendCurrentMessage = {
        if (canSend) {
            textToolbar.hide()
            val textToSend = inputText
            val imageToSend = attachedBitmap
            val docToSend = attachedDocument
            inputText = ""
            attachedBitmap = null
            attachedDocument = null
            aiViewModel.sendMessage(textToSend, imageToSend, docToSend)
        }
    }

    val showCalculatorCta = (messages.any { !it.isUser } || activePlanBitmap != null || activePlanDocument != null || hasPendingAttachment) && !isBusy && !isQuotaBlocked

    LaunchedEffect(messages.size, uiState, showCalculatorCta) {
        val totalItems = messages.size + (if (showCalculatorCta) 1 else 0) + (if (isBusy) 1 else 0)
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    if (showLiveVoiceOverlay) {
        LiveVoiceChatOverlay(
            aiViewModel = aiViewModel,
            pendingPlanBitmap = attachedBitmap,
            onClose = { showLiveVoiceOverlay = false }
        )
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            AiHistoryDrawerSheet(
                conversations = conversations,
                activeConversationId = activeConversationId,
                onNewChat = {
                    aiViewModel.startNewChat()
                    attachedBitmap = null
                    attachedDocument = null
                    coroutineScope.launch { drawerState.close() }
                },
                onSelectConversation = { convId ->
                    aiViewModel.selectConversation(convId)
                    coroutineScope.launch { drawerState.close() }
                },
                onDeleteConversation = { convId ->
                    aiViewModel.deleteConversation(convId)
                }
            )
        }
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                textToolbar.hide()
                                focusManager.clearFocus()
                                coroutineScope.launch { drawerState.open() }
                            },
                            modifier = Modifier.testTag("ai_history_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = stringResource(R.string.ai_menu_history_cd),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SmartToy,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.blockmaster_ai_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitleText = when {
                                    quotaStatus.isAdmin -> stringResource(R.string.blockmaster_ai_admin_badge)
                                    quotaStatus.isProActive -> "Pro • Unlimited AI requests"
                                    else -> "${quotaStatus.remainingToday} of ${quotaStatus.dailyLimit} free requests left today"
                                }
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isQuotaBlocked) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    },
                    actions = {
                        FilledTonalIconButton(
                            onClick = {
                                if (!isQuotaBlocked && !isBusy) {
                                    openLiveVoiceChat()
                                }
                            },
                            enabled = !isQuotaBlocked && !isBusy,
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("ai_live_voice_button"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = stringResource(R.string.ai_live_voice_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (messages.isNotEmpty() || activeConversationId != null) {
                            IconButton(
                                onClick = {
                                    cancelVoiceNoteRecording()
                                    stopVoicePlayback()
                                    textToolbar.hide()
                                    attachedBitmap = null
                                    attachedDocument = null
                                    aiViewModel.startNewChat()
                                },
                                modifier = Modifier.testTag("ai_top_new_chat_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddComment,
                                    contentDescription = stringResource(R.string.ai_new_chat_cd),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(
                            onClick = dismissEditorAndNavigateBack,
                            modifier = Modifier.testTag("ai_chat_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.ai_back_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val previewBitmap = attachedBitmap
                        val previewDoc = attachedDocument
                        if (previewBitmap != null || previewDoc != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_attached_image_preview")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (previewBitmap != null) {
                                        Image(
                                            bitmap = previewBitmap.asImageBitmap(),
                                            contentDescription = stringResource(R.string.ai_attach_image_cd),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                    } else if (previewDoc != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (previewDoc.formatBadge == "PDF") {
                                                    Icons.Default.PictureAsPdf
                                                } else {
                                                    Icons.Default.Description
                                                },
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (previewDoc != null) {
                                            "${previewDoc.formatBadge}: ${previewDoc.displayName}"
                                        } else {
                                            stringResource(R.string.ai_image_attached_badge)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            attachedBitmap = null
                                            attachedDocument = null
                                        },
                                        modifier = Modifier.testTag("ai_remove_image_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.ai_remove_image_cd),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (isExtractingPlan) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.ai_extracting_plan),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        if (isRecordingVoiceNote) {
                            // WhatsApp-style active voice note recording bar
                            val recPulse = rememberInfiniteTransition(label = "RecDot")
                            val dotAlpha by recPulse.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.25f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(durationMillis = 550),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "RecAlpha"
                            )
                            val durFormatted = String.format(
                                Locale.US,
                                "%d:%02d",
                                recordingElapsedSec / 60,
                                recordingElapsedSec % 60
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_voice_note_recording_bar"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalIconButton(
                                    onClick = { cancelVoiceNoteRecording() },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("ai_voice_note_cancel_button"),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Cancel voice note",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .alpha(dotAlpha)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.error)
                                        )
                                        Text(
                                            text = durFormatted,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Recording voice note…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                FilledIconButton(
                                    onClick = { sendRecordedVoiceNote() },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("ai_voice_note_send_button"),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = Color(0xFF10B981),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send voice note"
                                    )
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilledTonalIconButton(
                                    onClick = {
                                        if (!isQuotaBlocked) {
                                            focusManager.clearFocus()
                                            showAttachMenu = true
                                        }
                                    },
                                    enabled = !isQuotaBlocked && !isBusy,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("ai_attach_plus_button"),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = stringResource(R.string.ai_attach_image_cd),
                                        tint = if (!isQuotaBlocked && !isBusy) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        }
                                    )
                                }

                                OutlinedTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    placeholder = {
                                        Text(
                                            text = if (isQuotaBlocked) {
                                                stringResource(R.string.blockmaster_ai_quota_limit_reached)
                                            } else {
                                                stringResource(R.string.blockmaster_ai_input_hint)
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    maxLines = 4,
                                    enabled = !isQuotaBlocked,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(
                                        onSend = { sendCurrentMessage() }
                                    ),
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("ai_chat_input")
                                )

                                // Workable WhatsApp-style Microphone Voice Note button
                                if (inputText.isBlank()) {
                                    FilledTonalIconButton(
                                        onClick = {
                                            if (!isQuotaBlocked && !isBusy) {
                                                startVoiceNoteFlow()
                                            }
                                        },
                                        enabled = !isQuotaBlocked && !isBusy,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("ai_mic_button"),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = Color(0xFF10B981).copy(alpha = 0.16f)
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Mic,
                                            contentDescription = "Record voice note",
                                            tint = if (!isQuotaBlocked && !isBusy) {
                                                Color(0xFF10B981)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                            }
                                        )
                                    }
                                }

                                if (inputText.isNotBlank() || hasPendingAttachment) {
                                    FilledIconButton(
                                        onClick = { sendCurrentMessage() },
                                        enabled = canSend,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("ai_chat_send_button"),
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Send,
                                            contentDescription = "Send Message"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isQuotaBlocked) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("ai_quota_limit_banner"),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.HourglassBottom,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.blockmaster_ai_quota_limit_reached),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    onRequestUpgrade("Free limit of 3 AI requests/day reached. Upgrade to Pro for unlimited AI chats.")
                                }
                            ) {
                                Text("Upgrade", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (uiState is AiChatUiState.Error) {
                    val errMsg = (uiState as AiChatUiState.Error).message
                    val isAppCheckError = errMsg.contains("app check", ignoreCase = true) ||
                        errMsg.contains("appcheck", ignoreCase = true) ||
                        errMsg.contains("attestation", ignoreCase = true) ||
                        errMsg.contains("403", ignoreCase = true)
                    var debugSecret by remember(errMsg) {
                        mutableStateOf(
                            if (isAppCheckError && BuildConfig.DEBUG) getDebugAppCheckSecret(context) else null
                        )
                    }
                    LaunchedEffect(isAppCheckError, errMsg) {
                        if (isAppCheckError && BuildConfig.DEBUG && debugSecret.isNullOrBlank()) {
                            resolveDebugAppCheckSecret(context) { resolved ->
                                if (!resolved.isNullOrBlank()) {
                                    debugSecret = resolved
                                }
                            }
                        }
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                val displayErrMsg = if (isAppCheckError && !quotaStatus.isAdmin) {
                                    "BlockMaster AI verification could not be completed on this build right now. Please update to the latest APK or contact blockmaster3dbyajo@gmail.com."
                                } else {
                                    errMsg
                                }
                                Text(
                                    text = displayErrMsg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { aiViewModel.dismissError() }) {
                                    Text("Dismiss", fontSize = 12.sp)
                                }
                            }

                            if (isAppCheckError && BuildConfig.DEBUG && quotaStatus.isAdmin) {
                                Text(
                                    text = "Admin tip: Save your 1 registered Firebase App Check debug token under FIREBASE_APPCHECK_DEBUG_TOKEN in AI Studio Secrets (or Firebase Console → App Check → Manage debug tokens) so all APK users work automatically:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val tokenToShow = debugSecret
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = tokenToShow ?: "Fetching phone debug token...",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = if (tokenToShow != null) {
                                                MaterialTheme.colorScheme.onSurface
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        val latestSecret = debugSecret ?: getDebugAppCheckSecret(context)
                                        if (!latestSecret.isNullOrBlank()) {
                                            debugSecret = latestSecret
                                            clipboardManager.setText(AnnotatedString(latestSecret))
                                            Toast.makeText(
                                                context,
                                                "Debug token copied! Add it in Firebase Console → App Check → Manage debug tokens.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            resolveDebugAppCheckSecret(context) { resolved ->
                                                if (!resolved.isNullOrBlank()) {
                                                    debugSecret = resolved
                                                    clipboardManager.setText(AnnotatedString(resolved))
                                                    Toast.makeText(
                                                        context,
                                                        "Debug token copied! Add it in Firebase Console → App Check → Manage debug tokens.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        "Debug token not generated yet. Try sending a prompt once more.",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("copy_app_check_debug_token_button"),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy Phone Debug Token",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Copy Phone Debug Token", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                if (messages.isEmpty() && !isBusy) {
                    AiWelcomeState(
                        promptsEnabled = !isQuotaBlocked,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        onPromptSelected = { prompt ->
                            aiViewModel.sendMessage(prompt)
                        },
                        onUploadPlanClicked = {
                            if (!isQuotaBlocked) {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            }
                        },
                        onUploadPdfClicked = {
                            if (!isQuotaBlocked) {
                                filePickerLauncher.launch(arrayOf("*/*"))
                            }
                        },
                        onStartLiveVoice = {
                            openLiveVoiceChat()
                        }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            ChatBubble(
                                message = msg,
                                isPlayingVoiceNote = playingVoiceNoteId == msg.id,
                                onTogglePlayVoiceNote = { path -> toggleVoicePlayback(msg.id, path) }
                            )
                        }

                        if (showCalculatorCta) {
                            item(key = "send_to_calculator_cta") {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ai_send_to_calculator_button")
                                        .clickable {
                                            if (!hasFullProAccess) {
                                                onRequestUpgrade("2D Drawing-to-3D Wall Sync is a Pro feature. Subscribe from ₦500/week to send plans directly to the 3D Calculator.")
                                            } else {
                                                aiViewModel.extractPlanToCalculator(
                                                    pendingBitmap = attachedBitmap,
                                                    pendingDocument = attachedDocument,
                                                    onExtracted = onApplyPlanToCalculator
                                                )
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Calculate,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (hasFullProAccess) {
                                                    stringResource(R.string.ai_send_to_calculator)
                                                } else {
                                                    "Send to 3D Block Calculator (PRO)"
                                                },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = if (hasFullProAccess) {
                                                    "Calculate blocks, estimate cost & share BOQ"
                                                } else {
                                                    "Tap to unlock 2D Drawing-to-3D Sync (from ₦500/wk)"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        when (val state = uiState) {
                            is AiChatUiState.Loading -> {
                                item(key = "ai_loading") {
                                    AssistantTypingBubble(text = "BlockMaster AI is thinking...")
                                }
                            }
                            is AiChatUiState.Streaming -> {
                                item(key = "ai_streaming") {
                                    ChatBubble(
                                        message = AiChatMessage(
                                            id = "streaming",
                                            text = state.partialText,
                                            isUser = false
                                        )
                                    )
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    if (showAttachMenu) {
        ModalBottomSheet(
            onDismissRequest = { showAttachMenu = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Attach to BlockMaster AI",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_attach_option_pictures")
                            .clickable {
                                showAttachMenu = false
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = "Attach picture or drawing image",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "Pictures",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Floor plans, drawings & site photos",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_attach_option_files")
                            .clickable {
                                showAttachMenu = false
                                filePickerLauncher.launch(arrayOf("*/*"))
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AttachFile,
                                contentDescription = "Attach file from phone storage",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "Files",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Prota, Orion, DXF, IFC, PDF, XLSX, CSV",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

private suspend fun loadScaledBitmapFromUri(
    context: Context,
    uri: Uri,
    maxDimensionPx: Int
): Bitmap? = withContext(Dispatchers.IO) {
    try {
        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use { exifStream ->
                ExifInterface(exifStream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return@withContext null

        var sampleSize = 1
        while (max(origW / sampleSize, origH / sampleSize) > maxDimensionPx * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@withContext null

        val upright = applyExifOrientation(raw, orientation)
        val longest = max(upright.width, upright.height)
        if (longest <= maxDimensionPx) {
            upright
        } else {
            val scale = maxDimensionPx.toFloat() / longest.toFloat()
            val targetW = (upright.width * scale).toInt().coerceAtLeast(1)
            val targetH = (upright.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(upright, targetW, targetH, true)
            if (scaled != upright) upright.recycle()
            scaled
        }
    } catch (_: Exception) {
        null
    }
}

private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        else -> return bitmap
    }
    return try {
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        rotated
    } catch (_: Exception) {
        bitmap
    }
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String {
    var displayName = "Structural_Plan"
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
            }
        }
    } catch (_: Exception) {
    }
    return displayName
}

private suspend fun loadStructuralDocumentFromUri(
    context: Context,
    uri: Uri,
    resolvedName: String,
    resolvedMime: String
): AttachedPlanDocument? = withContext(Dispatchers.IO) {
    try {
        val maxBytes = 15 * 1024 * 1024
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext null
        if (bytes.isEmpty() || bytes.size > maxBytes) return@withContext null
        StructuralFileParser.parseDocument(
            bytes = bytes,
            displayName = resolvedName,
            mimeType = resolvedMime
        )
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun AiHistoryDrawerSheet(
    conversations: List<AiConversationSummary>,
    activeConversationId: String?,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit
) {
    ModalDrawerSheet(
        modifier = Modifier
            .widthIn(max = 320.dp)
            .testTag("ai_history_drawer"),
        drawerContainerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.ai_history_drawer_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Button(
                onClick = onNewChat,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_new_chat_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AddComment,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.ai_new_chat_label),
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = stringResource(R.string.ai_recent_chats_header),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 0.8.sp,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            if (conversations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.ai_no_history_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.ai_no_history_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(conversations, key = { it.id }) { conv ->
                        val isSelected = conv.id == activeConversationId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                            },
                            border = if (isSelected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_history_item_${conv.id}")
                                .clickable { onSelectConversation(conv.id) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = conv.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatHistoryTimestamp(conv.updatedAtMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteConversation(conv.id) },
                                    modifier = Modifier.testTag("ai_history_delete_${conv.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete chat",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatHistoryTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return "Just now"
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = epochMs }
    val sameDay = now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "h:mm a" else "MMM d"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(epochMs))
}

@Composable
private fun AiWelcomeState(
    promptsEnabled: Boolean,
    modifier: Modifier = Modifier,
    onPromptSelected: (String) -> Unit,
    onUploadPlanClicked: () -> Unit,
    onUploadPdfClicked: () -> Unit,
    onStartLiveVoice: () -> Unit
) {
    val starterPrompts = listOf(
        "How many 9-inch blocks are needed for a 10m x 3m wall?",
        "What cement and sharp sand volume is needed for 1,000 9-inch blocks at 1:6 mix?",
        "How much wastage buffer should I include on site?"
    )

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.blockmaster_ai_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.blockmaster_ai_welcome_desc_v2),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))

        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = promptsEnabled) { onUploadPlanClicked() }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Attach Picture",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = promptsEnabled) { onUploadPdfClicked() }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AttachFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Attach CAD / File",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = promptsEnabled) { onStartLiveVoice() }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Talk live with BlockMaster AI (Voice Conversation)",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            starterPrompts.forEach { prompt ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = promptsEnabled) { onPromptSelected(prompt) }
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: AiChatMessage,
    isPlayingVoiceNote: Boolean = false,
    onTogglePlayVoiceNote: (String) -> Unit = {}
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (message.isUser) 16.dp else 4.dp,
                bottomEnd = if (message.isUser) 4.dp else 16.dp
            ),
            color = if (message.isUser) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val bmp = message.imageBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(R.string.ai_attach_image_cd),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                }
                val docLabel = message.pdfDocLabel
                if (!docLabel.isNullOrBlank()) {
                    val docBadge = message.pdfDocBadge ?: "FILE"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.18f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (docBadge == "PDF") {
                                Icons.Default.PictureAsPdf
                            } else {
                                Icons.Default.Description
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "[$docBadge] $docLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val localVoicePath = message.voiceNotePath
                if (localVoicePath != null && File(localVoicePath).exists()) {
                    val durLabel = String.format(
                        Locale.US,
                        "%d:%02d",
                        message.voiceNoteDurationSec / 60,
                        message.voiceNoteDurationSec % 60
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.22f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTogglePlayVoiceNote(localVoicePath) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.92f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlayingVoiceNote) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlayingVoiceNote) "Pause voice note" else "Play voice note",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isPlayingVoiceNote) "Playing Voice Note…" else "Voice Note",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = durLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (message.isUser) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantTypingBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
