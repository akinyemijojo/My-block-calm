package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.FirebaseBroadcastManager
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.serializeParsedWalls
import com.example.data.remote.AiChatRepository
import com.example.data.remote.EntitlementStatus
import com.example.data.remote.SubscriptionPlan
import com.example.data.remote.SubscriptionRepository
import com.example.ui.components.AdminSubscriptionManagerDialog
import com.example.ui.components.AnimatedDoubleCountText
import com.example.ui.components.AnimatedIntCountText
import com.example.ui.components.DesignCodeSelectorCard
import com.example.ui.components.EngineeringRuleCheckCard
import com.example.ui.components.EstimateCurrencyControlCard
import com.example.ui.components.FloatingUndoRedoPill
import com.example.ui.components.LiquidGlassBottomBar
import com.example.ui.components.OptionalSiteAddonsCard
import com.example.ui.components.SettingsAppearanceToggleCard
import com.example.ui.components.SettingsCurrencyRow
import com.example.ui.components.SingleBlockVisualizer
import com.example.ui.components.SubscriptionPaywallDialog
import com.example.ui.components.SyncStatusPill
import com.example.ui.components.WallBlockVisualizer
import com.example.ui.components.WelcomePlansDialog
import com.example.utils.CurrencyCatalog
import com.example.utils.EngineeringOptions
import com.example.utils.LocalPriceEstimate
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.tween
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BlockMasterAiScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.AiChatViewModel
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.BlockViewModel
import com.example.ui.viewmodel.SubscriptionViewModel
import com.example.utils.ExportedDocumentResult
import com.example.utils.ReportProjectEntry
import com.example.utils.buildEmailSubject
import com.example.utils.buildNeatShareableReport
import com.example.utils.configureAppCheck
import com.example.utils.exportReportToPdf
import com.example.utils.exportReportToWord
import com.example.utils.openFileUri
import com.example.utils.safeToDoubleOrNull
import com.example.utils.shareFileUri
import com.example.utils.shareTextReport
import com.example.utils.shareToEmailReport
import com.example.utils.shareToInstagramReport
import com.example.utils.shareToWhatsAppReport
import com.example.utils.shareToXReport
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    private val deepLinkPaystackRef = mutableStateOf<String?>(null)
    private val paystackResumeTick = mutableIntStateOf(0)

    private fun extractPaystackRefFromIntent(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (data.scheme.equals("blockmaster", ignoreCase = true) &&
            data.host.equals("payment-return", ignoreCase = true)
        ) {
            val ref = (data.getQueryParameter("reference") ?: data.getQueryParameter("trxref")).orEmpty().trim()
            if (SubscriptionRepository.isValidPaystackReference(ref)) return ref
        }
        return null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
        extractPaystackRefFromIntent(intent)?.let { deepLinkPaystackRef.value = it }
    }

    override fun onResume() {
        super.onResume()
        paystackResumeTick.intValue += 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(R.color.splash_background)
        configureAppCheck(this, intent)
        extractPaystackRefFromIntent(intent)?.let { deepLinkPaystackRef.value = it }
        enableEdgeToEdge()
        setContent {
            val viewModel: BlockViewModel = viewModel()
            val authViewModel: AuthViewModel = viewModel()
            val isDark by viewModel.isDarkMode.collectAsStateWithLifecycle()
            val currentUser by authViewModel.currentUser.collectAsStateWithLifecycle()
            var showSplash by rememberSaveable { mutableStateOf(true) }

            LaunchedEffect(Unit) {
                delay(380L)
                showSplash = false
            }

            LaunchedEffect(currentUser) {
                viewModel.setCurrentUserId(currentUser?.uid)
                if (currentUser != null) {
                    viewModel.syncWithRealtimeDatabase()
                }
            }

            MyApplicationTheme(darkTheme = isDark) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Crossfade(
                        targetState = showSplash,
                        animationSpec = tween(durationMillis = 320),
                        label = "AppLaunchCrossfade"
                    ) { isShowingSplash ->
                        if (isShowingSplash) {
                            SplashScreen()
                        } else {
                            val user = currentUser
                            if (user == null) {
                                AuthScreen(authViewModel = authViewModel)
                            } else {
                                key(user.uid) {
                                    val aiViewModel: AiChatViewModel = viewModel(
                                        key = "ai_${user.uid}",
                                        factory = viewModelFactory {
                                            initializer {
                                                val app = checkNotNull(this[APPLICATION_KEY]) {
                                                    "APPLICATION_KEY missing from CreationExtras"
                                                }
                                                val databaseId = app.getString(R.string.firestore_database_id)
                                                val db = FirebaseFirestore.getInstance(databaseId)
                                                AiChatViewModel(
                                                    repository = AiChatRepository(db),
                                                    subscriptionRepository = SubscriptionRepository(db),
                                                    currentUserId = user.uid
                                                )
                                            }
                                        }
                                    )
                                    val subscriptionViewModel: SubscriptionViewModel = viewModel(
                                        key = "sub_${user.uid}",
                                        factory = viewModelFactory {
                                            initializer {
                                                val app = checkNotNull(this[APPLICATION_KEY]) {
                                                    "APPLICATION_KEY missing from CreationExtras"
                                                }
                                                val databaseId = app.getString(R.string.firestore_database_id)
                                                val db = FirebaseFirestore.getInstance(databaseId)
                                                SubscriptionViewModel(
                                                    repository = SubscriptionRepository(db),
                                                    currentUserId = user.uid
                                                )
                                            }
                                        }
                                    )
                                    MainAppLayout(
                                        viewModel = viewModel,
                                        authViewModel = authViewModel,
                                        aiViewModel = aiViewModel,
                                        subscriptionViewModel = subscriptionViewModel,
                                        userId = user.uid,
                                        userEmail = user.email,
                                        deepLinkPaystackRef = deepLinkPaystackRef.value,
                                        paystackResumeTick = paystackResumeTick.intValue,
                                        onConsumeDeepLinkPaystackRef = { deepLinkPaystackRef.value = null }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppLayout(
    viewModel: BlockViewModel,
    authViewModel: AuthViewModel,
    aiViewModel: AiChatViewModel,
    subscriptionViewModel: SubscriptionViewModel,
    userId: String,
    userEmail: String?,
    deepLinkPaystackRef: String? = null,
    paystackResumeTick: Int = 0,
    onConsumeDeepLinkPaystackRef: () -> Unit = {}
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val textToolbar = LocalTextToolbar.current
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val activeProj by viewModel.activeProject.collectAsStateWithLifecycle()
    val engineeringOptions by viewModel.engineeringOptions.collectAsStateWithLifecycle()
    val calcs by viewModel.activeProjectCalculations.collectAsStateWithLifecycle()
    val allProjects by viewModel.allProjects.collectAsStateWithLifecycle()
    val currency by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val currencyCode by viewModel.currencyCode.collectAsStateWithLifecycle()
    val fxRates by viewModel.fxRates.collectAsStateWithLifecycle()
    val convertOnSwitch by viewModel.convertOnCurrencySwitch.collectAsStateWithLifecycle()
    val isDark by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var isEstimatingAiPrice by remember { mutableStateOf(false) }
    var aiPriceEstimate by remember { mutableStateOf<LocalPriceEstimate?>(null) }
    var aiPriceEstimateError by remember { mutableStateOf<String?>(null) }
    val undoLabel by viewModel.undoLabel.collectAsStateWithLifecycle()
    val redoLabel by viewModel.redoLabel.collectAsStateWithLifecycle()
    val syncBannerState by viewModel.syncBannerState.collectAsStateWithLifecycle()
    val syncBannerMessage by viewModel.syncBannerMessage.collectAsStateWithLifecycle()
    val entitlement by subscriptionViewModel.entitlementStatus.collectAsStateWithLifecycle()
    val pendingAdminCount by subscriptionViewModel.pendingAdminRequestCount.collectAsStateWithLifecycle()
    val paystackBackendUrl by subscriptionViewModel.paystackBackendUrl.collectAsStateWithLifecycle()
    val pendingPaystackRef by subscriptionViewModel.pendingPaystackRef.collectAsStateWithLifecycle()
    val subFeedback by subscriptionViewModel.feedbackMessage.collectAsStateWithLifecycle()
    
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var showFabActionDialog by remember { mutableStateOf(false) }
    var showAiChat by remember { mutableStateOf(false) }
    var upgradeDialogReason by remember { mutableStateOf<String?>(null) }
    var selectedPaywallPlan by remember { mutableStateOf(SubscriptionPlan.MONTHLY) }
    var showAdminSubscriptionsDialog by remember { mutableStateOf(false) }

    val onboardingPrefs = remember(context) {
        context.getSharedPreferences("bm_onboarding_prefs", Context.MODE_PRIVATE)
    }
    val seenPlansKey = "welcome_plans_seen_$userId"
    val isAdminUser = entitlement.isAdmin || AiChatRepository.isAdminEmail(userEmail)
    var showWelcomePlansDialog by remember(userId) {
        mutableStateOf(!isAdminUser && !onboardingPrefs.getBoolean(seenPlansKey, false))
    }

    LaunchedEffect(isAdminUser, entitlement.isProActive) {
        if (isAdminUser || entitlement.isProActive) {
            showWelcomePlansDialog = false
        }
    }

    LaunchedEffect(subFeedback) {
        if (!subFeedback.isNullOrBlank() && upgradeDialogReason == null && !showAdminSubscriptionsDialog) {
            Toast.makeText(context, subFeedback, Toast.LENGTH_LONG).show()
            subscriptionViewModel.clearFeedback()
        }
    }

    LaunchedEffect(userId, paystackBackendUrl) {
        subscriptionViewModel.claimPendingPaystackPaymentsIfReady()
    }

    LaunchedEffect(deepLinkPaystackRef, paystackBackendUrl) {
        val ref = deepLinkPaystackRef
        if (!ref.isNullOrBlank() && SubscriptionRepository.isValidHttpsBackendUrl(paystackBackendUrl)) {
            subscriptionViewModel.verifyPaystackPayment(referenceOverride = ref, silentIfPending = false)
            onConsumeDeepLinkPaystackRef()
        }
    }

    LaunchedEffect(paystackResumeTick, paystackBackendUrl, pendingPaystackRef) {
        if (paystackResumeTick > 0 &&
            pendingPaystackRef.isNotBlank() &&
            !entitlement.isProActive &&
            SubscriptionRepository.isValidHttpsBackendUrl(paystackBackendUrl)
        ) {
            subscriptionViewModel.verifyPaystackPayment(silentIfPending = true)
        }
    }

    LaunchedEffect(currentTab, showAiChat, showSettingsDialog, showNotificationsDialog, showFabActionDialog) {
        textToolbar.hide()
        focusManager.clearFocus()
    }

    if (showAiChat) {
        BlockMasterAiScreen(
            aiViewModel = aiViewModel,
            onBack = { showAiChat = false },
            onApplyPlanToCalculator = { extractedProject ->
                viewModel.loadExtractedPlan(extractedProject)
                showAiChat = false
                Toast.makeText(
                    context,
                    "Plan specs loaded into Block Calculator!",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onRequestUpgrade = { reason ->
                selectedPaywallPlan = SubscriptionPlan.MONTHLY
                upgradeDialogReason = reason
            }
        )
        upgradeDialogReason?.let { reason ->
            SubscriptionPaywallDialog(
                featureReason = reason,
                userEmail = userEmail,
                subscriptionViewModel = subscriptionViewModel,
                initialPlan = selectedPaywallPlan,
                onDismiss = { upgradeDialogReason = null }
            )
        }
        return
    }

    // Floating Action Bar / Layout wrapper
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = { showNotificationsDialog = true },
                        modifier = Modifier.testTag("top_notifications_icon")
                    ) {
                        Box {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = "Notifications Bulletin",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(Color(0xFFE53935), CircleShape)
                                    .align(Alignment.TopEnd)
                            )
                        }
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Construction,
                            contentDescription = "Builder logo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = "BLOCK MASTER",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        )
                    }
                },
                actions = {
                    // Right three stripe bar
                    IconButton(
                        onClick = { showSettingsDialog = true },
                        modifier = Modifier.testTag("three_stripe_menu")
                    ) {
                        Box {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "Settings Menu Drawer",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            if (entitlement.isAdmin && pendingAdminCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(Color(0xFFE53935), CircleShape)
                                        .align(Alignment.TopEnd)
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (currentTab == 0) {
                FloatingActionButton(
                    onClick = { showFabActionDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(bottom = 86.dp)
                        .testTag("fab_new_project")
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = "Create or Ask BlockMaster AI")
                }
            }
        },
        content = { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Smooth tab transition (fade + gentle vertical rise)
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(durationMillis = 220)) +
                            slideInVertically(animationSpec = tween(durationMillis = 220)) { it / 28 }) togetherWith
                            fadeOut(animationSpec = tween(durationMillis = 150))
                    },
                    label = "TabTransitions"
                ) { targetTab ->
                    when (targetTab) {
                        0 -> DashboardScreen(
                            allProjects = allProjects,
                            currency = currency,
                            entitlement = entitlement,
                            onUpgradeClicked = {
                                upgradeDialogReason = "Upgrade to Block Master Pro to unlock unlimited saved projects, 2D Drawing-to-3D Sync, Live Voice AI, and unlimited daily AI requests."
                            },
                            onProjectSelect = {
                                viewModel.loadProjectIntoEditor(it)
                                viewModel.setTab(1) // Open calculator when clicking project
                            },
                            onProjectDelete = { viewModel.deleteProject(it) },
                            onStartCalculation = {
                                viewModel.resetEditor()
                                viewModel.setTab(1)
                            }
                        )
                        1 -> CalculatorScreen(
                            project = activeProj,
                            calculations = calcs,
                            engineeringOptions = engineeringOptions,
                            onSelectDesignCode = { viewModel.setDesignCode(it) },
                            onToggleLayingMortar = { viewModel.toggleLayingMortar(it) },
                            onTogglePlastering = { viewModel.togglePlastering(it) },
                            onToggleLintels = { viewModel.toggleLintels(it) },
                            onUpdateProject = { viewModel.updateActiveProject(it) },
                            onSaveProject = {
                                val isNewLimitReached = activeProj.id == 0 && !entitlement.hasFullAccess && allProjects.size >= entitlement.maxSavedProjects
                                if (isNewLimitReached) {
                                    upgradeDialogReason = "Free plan allows saving up to ${entitlement.maxSavedProjects} projects. Upgrade to Pro (from ₦500/week) to save unlimited projects."
                                } else {
                                    viewModel.saveActiveProject()
                                    Toast.makeText(context, "Calculations saved!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onResetProject = {
                                viewModel.resetEditor()
                            }
                        )
                        2 -> EstimationScreen(
                            project = activeProj,
                            calculations = calcs,
                            currency = currency,
                            currencyCode = currencyCode,
                            fxRates = fxRates,
                            convertOnSwitch = convertOnSwitch,
                            onSelectCurrency = { code ->
                                aiPriceEstimate = null
                                aiPriceEstimateError = null
                                viewModel.selectCurrency(code)
                            },
                            onToggleConvertOnSwitch = { viewModel.setConvertOnCurrencySwitch(it) },
                            onRefreshRates = {
                                viewModel.refreshFxRates { ok ->
                                    Toast.makeText(
                                        context,
                                        if (ok) "Live exchange rates updated" else "Could not refresh rates — using saved rates",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onRequestAiEstimate = { locationHint ->
                                scope.launch {
                                    isEstimatingAiPrice = true
                                    aiPriceEstimateError = null
                                    val result = aiViewModel.estimateLocalMaterialPrice(
                                        currencyCode = currencyCode,
                                        blockWidthMm = activeProj.blockWidthMm,
                                        blockHeightMm = activeProj.blockHeightMm,
                                        blockLengthMm = activeProj.blockLengthMm,
                                        locationHint = locationHint
                                    )
                                    isEstimatingAiPrice = false
                                    result.onSuccess { est ->
                                        aiPriceEstimate = est
                                    }.onFailure { err ->
                                        aiPriceEstimateError = err.localizedMessage ?: "Could not fetch AI price estimate. Check your connection and try again."
                                    }
                                }
                            },
                            isEstimatingAi = isEstimatingAiPrice,
                            aiEstimate = aiPriceEstimate,
                            aiEstimateError = aiPriceEstimateError,
                            onApplyAiEstimate = { est ->
                                viewModel.updateActiveProject { p ->
                                    p.copy(
                                        pricePerBlockNaira = est.unitBlockSuggested,
                                        transportationCostNaira = if (est.transportEstimate > 0.0) est.transportEstimate else p.transportationCostNaira
                                    )
                                }
                                Toast.makeText(context, "Applied AI approximate price for ${est.locationLabel}", Toast.LENGTH_SHORT).show()
                            },
                            onDismissAiEstimate = {
                                aiPriceEstimate = null
                                aiPriceEstimateError = null
                            },
                            onUpdateProject = { viewModel.updateActiveProject(it) },
                            onSaveAndFinish = {
                                val isNewLimitReached = activeProj.id == 0 && !entitlement.hasFullAccess && allProjects.size >= entitlement.maxSavedProjects
                                if (isNewLimitReached) {
                                    upgradeDialogReason = "Free plan allows saving up to ${entitlement.maxSavedProjects} projects. Upgrade to Pro (from ₦500/week) to save unlimited projects."
                                } else {
                                    viewModel.saveAndGoToDashboard()
                                    Toast.makeText(context, "Estimation & project details saved fully!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onSaveAndShare = {
                                val isNewLimitReached = activeProj.id == 0 && !entitlement.hasFullAccess && allProjects.size >= entitlement.maxSavedProjects
                                if (isNewLimitReached) {
                                    upgradeDialogReason = "Free plan allows saving up to ${entitlement.maxSavedProjects} projects. Upgrade to Pro (from ₦500/week) to save & export unlimited projects."
                                } else {
                                    viewModel.saveActiveProject(targetTab = 3)
                                    Toast.makeText(context, "Saved! Select export channel to share.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                        3 -> ShareScreen(
                            allProjects = allProjects,
                            viewModel = viewModel,
                            currency = currency
                        )
                    }
                }

                // Real-time offline & cloud auto-sync status pill
                SyncStatusPill(
                    state = syncBannerState,
                    message = syncBannerMessage,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                )

                // Floating bottom-left Undo/Redo pill on Calculator tab
                if (currentTab == 1) {
                    FloatingUndoRedoPill(
                        undoLabel = undoLabel,
                        redoLabel = redoLabel,
                        onUndo = {
                            val lbl = viewModel.undo()
                            if (lbl != null) {
                                Toast.makeText(context, "Undid: $lbl", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onRedo = {
                            val lbl = viewModel.redo()
                            if (lbl != null) {
                                Toast.makeText(context, "Redid: $lbl", Toast.LENGTH_SHORT).show()
                            }
                        },
                        isDark = isDark,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .navigationBarsPadding()
                            .padding(start = 14.dp, bottom = 90.dp)
                    )
                }

                // Floating liquid-glass bottom navigation bar (iPhone WhatsApp style)
                LiquidGlassBottomBar(
                    currentTab = currentTab,
                    onSelectTab = { viewModel.setTab(it) },
                    isDark = isDark,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    )

    // Engineering Settings side menu sheet/overlay
    if (showSettingsDialog) {
        PremiumSettingsDialog(
            viewModel = viewModel,
            authViewModel = authViewModel,
            entitlement = entitlement,
            pendingAdminCount = pendingAdminCount,
            onOpenUpgrade = {
                showSettingsDialog = false
                selectedPaywallPlan = SubscriptionPlan.MONTHLY
                upgradeDialogReason = "Unlock unlimited projects, 2D Drawing-to-3D Sync, Live Voice AI, and unlimited AI chats."
            },
            onOpenAdminSubscriptions = {
                showSettingsDialog = false
                showAdminSubscriptionsDialog = true
            },
            onDismiss = { showSettingsDialog = false }
        )
    }

    // Top-Left Notifications & Live Updates Bulletin Dialog
    if (showNotificationsDialog) {
        NotificationsCabinetDialog(
            authViewModel = authViewModel,
            onDismiss = { showNotificationsDialog = false }
        )
    }

    if (showWelcomePlansDialog && !isAdminUser && !entitlement.isProActive) {
        WelcomePlansDialog(
            onSubscribe = { chosenPlan ->
                onboardingPrefs.edit().putBoolean(seenPlansKey, true).apply()
                showWelcomePlansDialog = false
                selectedPaywallPlan = chosenPlan
                upgradeDialogReason = "Subscribe to ${chosenPlan.label} to unlock unlimited AI chats, 2D Drawing-to-3D Sync, Live Voice AI, and unlimited saved projects."
            },
            onContinueFree = {
                onboardingPrefs.edit().putBoolean(seenPlansKey, true).apply()
                showWelcomePlansDialog = false
            }
        )
    }

    upgradeDialogReason?.let { reason ->
        SubscriptionPaywallDialog(
            featureReason = reason,
            userEmail = userEmail,
            subscriptionViewModel = subscriptionViewModel,
            initialPlan = selectedPaywallPlan,
            onDismiss = { upgradeDialogReason = null }
        )
    }

    if (showAdminSubscriptionsDialog && entitlement.isAdmin) {
        AdminSubscriptionManagerDialog(
            subscriptionViewModel = subscriptionViewModel,
            onDismiss = { showAdminSubscriptionsDialog = false }
        )
    }

    // Dashboard "+" button chooser: Start New Project or Activate BlockMaster AI
    if (showFabActionDialog) {
        DashboardActionChooserDialog(
            onDismiss = { showFabActionDialog = false },
            onStartNewProject = {
                showFabActionDialog = false
                viewModel.resetEditor()
                viewModel.setTab(1)
            },
            onOpenAiChat = {
                showFabActionDialog = false
                aiViewModel.startNewChat()
                showAiChat = true
            }
        )
    }
}

@Composable
fun DashboardActionChooserDialog(
    onDismiss: () -> Unit,
    onStartNewProject: () -> Unit,
    onOpenAiChat: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.fab_chooser_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fab_choice_new_project")
                        .clickable { onStartNewProject() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.fab_option_new_project),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.fab_option_new_project_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fab_choice_ai_chat")
                        .clickable { onOpenAiChat() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SmartToy,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.fab_option_ai_chat),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.fab_option_ai_chat_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

// FORMATTER Helper
fun formatCurrency(amount: Double, symbol: String): String {
    val formatter = NumberFormat.getNumberInstance(Locale.US)
    formatter.maximumFractionDigits = 2
    formatter.minimumFractionDigits = 2
    return "$symbol${formatter.format(amount)}"
}

// ==========================================
// SCREEN 1: DASHBOARD HISTORY DISPLAY
// ==========================================
@Composable
fun DashboardScreen(
    allProjects: List<BlockProject>,
    currency: String,
    entitlement: EntitlementStatus,
    onUpgradeClicked: () -> Unit,
    onProjectSelect: (BlockProject) -> Unit,
    onProjectDelete: (BlockProject) -> Unit,
    onStartCalculation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 112.dp)
    ) {
        // Engineering Welcome Card banner
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Civil & Construction Suite",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Precision Block Masonry BOQ",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Calculate individual block thicknesses, dimensions, full wall gaps, cement usage, tonnes of sharp sand & generate sharing reports cleanly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // Quick Reference Presets Row
        Text(
            text = "PRESET STANDARD MASONRY SIZES",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PresetCard(width = "9 inch", mm = "225mm size", desc = "Main load bearing", modifier = Modifier.weight(1f))
            PresetCard(width = "6 inch", mm = "150mm size", desc = "Partitioning wall", modifier = Modifier.weight(1f))
            PresetCard(width = "4 inch", mm = "100mm size", desc = "Partition light wall", modifier = Modifier.weight(1f))
        }

        // History list & project tracker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SAVED ESTIMATIONS",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            val badgeText = when {
                entitlement.isAdmin -> "Admin • ${allProjects.size} Saved"
                entitlement.isProActive -> "Pro • ${allProjects.size} Saved"
                else -> "Free: ${allProjects.size}/${entitlement.maxSavedProjects} Saved"
            }
            Badge(
                containerColor = if (entitlement.hasFullAccess) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier.clickable {
                    if (!entitlement.hasFullAccess) onUpgradeClicked()
                }
            ) {
                Text(
                    text = badgeText,
                    color = if (entitlement.hasFullAccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        if (allProjects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Square,
                        contentDescription = "Empty brick stack",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No saved calculations found.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = onStartCalculation,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create Estimate Now", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                allProjects.forEach { project ->
                    SavedProjectItem(
                        project = project,
                        currency = currency,
                        onSelect = { onProjectSelect(project) },
                        onDelete = { onProjectDelete(project) }
                    )
                }
            }
        }
    }
}

@Composable
fun PresetCard(width: String, mm: String, desc: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = width, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(text = mm, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = desc,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SavedProjectItem(
    project: BlockProject,
    currency: String,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    val formattedDate = dateFormat.format(Date(project.timestamp))

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formattedDate,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Badge(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
                        Text(
                            text = "${project.blockWidthInches.toInt()}\" Blocks",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    val effStoreys = project.getEffectiveStoreyCount()
                    Text(
                        text = if (effStoreys > 1) "•  $effStoreys Storeys • ${project.wallCount} Wall(s)" else "•  ${project.wallCount} Wall(s)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Edit project estimation details",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 6.dp)
                )
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete estimation record",
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

// ==========================================
// SCREEN 2: ACTIVE CALCULATOR ENGINE WITH FORM
// ==========================================
@Composable
fun CalculatorScreen(
    project: BlockProject,
    calculations: BlockViewModel.ProjectMetrics,
    engineeringOptions: EngineeringOptions,
    onSelectDesignCode: (String) -> Unit,
    onToggleLayingMortar: (Boolean) -> Unit,
    onTogglePlastering: (Boolean) -> Unit,
    onToggleLintels: (Boolean) -> Unit,
    onUpdateProject: ((BlockProject) -> BlockProject) -> Unit,
    onSaveProject: () -> Unit,
    onResetProject: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 156.dp)
    ) {
        
        // Project ID Title field with "New" calculation option in a horizontal Row
        var tempName by remember(project.id, project.timestamp) { mutableStateOf(project.name) }
        LaunchedEffect(project.name) {
            if (tempName != project.name) {
                tempName = project.name
            }
        }
        
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = tempName,
                onValueChange = {
                    tempName = it
                    onUpdateProject { p -> p.copy(name = it) }
                },
                label = { Text("Project Title") },
                placeholder = { Text("e.g., Fencing Perimeter Wall") },
                leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp)
            )

            // Start New Calculation Draft Button
            Button(
                onClick = {
                    onResetProject()
                    Toast.makeText(context, "New Estimation Draft Created", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(56.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(imageVector = Icons.Default.AddCircleOutline, contentDescription = "New draft", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("New", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        // 3D Canvas visual projections stack first so editing changes reflect interactively!
        SingleBlockVisualizer(
            lengthMm = project.blockLengthMm,
            widthMm = project.blockWidthMm,
            heightMm = project.blockHeightMm,
            widthInches = project.blockWidthInches,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp)
        )

        // Custom block size input in inches with automatic live mm calculation
        var customInchesText by remember(project.id, project.timestamp) {
            val d = project.blockWidthInches
            mutableStateOf(if (d > 0.0) String.format(Locale.US, "%.1f", d) else "")
        }

        OutlinedTextField(
            value = customInchesText,
            onValueChange = { input ->
                customInchesText = input
                val inches = input.safeToDoubleOrNull() ?: 0.0
                val mmWidth = inches * 25.4
                onUpdateProject { p ->
                    p.copy(
                        blockWidthInches = inches,
                        blockWidthMm = mmWidth
                    )
                }
            },
            label = { Text("Enter Block Width in Inches (Autoconverted to mm)") },
            placeholder = { Text("e.g., 9, 6, 4 or custom like 5, 8.5") },
            leadingIcon = { Icon(Icons.Default.SquareFoot, contentDescription = "Custom Inches Tool", tint = MaterialTheme.colorScheme.primary) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            shape = RoundedCornerShape(10.dp)
        )

        // Masonry Block presets dropdown selector
        Text(
            text = "SELECT STANDARD PRESET TYPE",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BlockTypeSelectBtn(
                title = "9 inch Block",
                selected = project.blockWidthInches == 9.0,
                onClick = {
                    customInchesText = "9.0"
                    onUpdateProject { p ->
                        p.copy(
                            blockWidthInches = 9.0,
                            blockWidthMm = 225.0,
                            blockHeightMm = 225.0,
                            blockLengthMm = 450.0
                        )
                    }
                },
                modifier = Modifier.weight(1f)
            )

            BlockTypeSelectBtn(
                title = "6 inch Block",
                selected = project.blockWidthInches == 6.0,
                onClick = {
                    customInchesText = "6.0"
                    onUpdateProject { p ->
                        p.copy(
                            blockWidthInches = 6.0,
                            blockWidthMm = 150.0,
                            blockHeightMm = 225.0,
                            blockLengthMm = 450.0
                        )
                    }
                },
                modifier = Modifier.weight(1f)
            )

            BlockTypeSelectBtn(
                title = "4 inch Block",
                selected = project.blockWidthInches == 4.0,
                onClick = {
                    customInchesText = "4.0"
                    onUpdateProject { p ->
                        p.copy(
                            blockWidthInches = 4.0,
                            blockWidthMm = 100.0,
                            blockHeightMm = 225.0,
                            blockLengthMm = 450.0
                        )
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }

        // Custom dimension editing expander
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f))
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = "Custom Dimensions Override (mm)",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = if (project.blockWidthMm == 0.0) "" else project.blockWidthMm.toInt().toString(),
                        onValueChange = {
                            val v = it.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(blockWidthMm = v, blockWidthInches = v / 25.4) }
                        },
                        label = { Text("Width", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )

                    OutlinedTextField(
                        value = if (project.blockHeightMm == 0.0) "" else project.blockHeightMm.toInt().toString(),
                        onValueChange = {
                            val v = it.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(blockHeightMm = v) }
                        },
                        label = { Text("Height", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )

                    OutlinedTextField(
                        value = if (project.blockLengthMm == 0.0) "" else project.blockLengthMm.toInt().toString(),
                        onValueChange = {
                            val v = it.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(blockLengthMm = v) }
                        },
                        label = { Text("Length", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }
            }
        }

        // Structural Wall & Storey Parameter inputs
        Text(
            text = "BUILDING STOREYS & WALL CONFIGURATION",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        val effectiveStoreys = project.getEffectiveStoreyCount()
        var activeEditorStorey by remember(project.id, project.timestamp) { mutableStateOf(0) }
        val safeEditorStorey = activeEditorStorey.coerceIn(0, effectiveStoreys - 1)
        LaunchedEffect(effectiveStoreys) {
            if (activeEditorStorey >= effectiveStoreys) {
                activeEditorStorey = (effectiveStoreys - 1).coerceAtLeast(0)
            }
        }

        val allWallsSpec = project.getParsedWalls(project.wallCount.coerceAtLeast(1))
        val floorWallIndices = allWallsSpec.indices.filter { allWallsSpec[it].floorIndex == safeEditorStorey }
        val activeFloorWallCount = floorWallIndices.size.coerceAtLeast(1)

        var storeyCountText by remember(project.id, project.timestamp) {
            mutableStateOf(effectiveStoreys.toString())
        }
        LaunchedEffect(effectiveStoreys) {
            val parsed = storeyCountText.toIntOrNull()
            if (parsed != null && parsed != effectiveStoreys) {
                storeyCountText = effectiveStoreys.toString()
            }
        }

        var floorWallCountText by remember(project.id, project.timestamp, safeEditorStorey) {
            mutableStateOf(activeFloorWallCount.toString())
        }
        LaunchedEffect(activeFloorWallCount, safeEditorStorey) {
            val parsed = floorWallCountText.toIntOrNull()
            if (parsed != null && parsed != activeFloorWallCount) {
                floorWallCountText = activeFloorWallCount.toString()
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = storeyCountText,
                onValueChange = { raw ->
                    val digitsOnly = raw.filter { ch -> ch.isDigit() }.take(2)
                    storeyCountText = digitsOnly
                    val v = digitsOnly.toIntOrNull()
                    if (v != null && v in 1..20) {
                        onUpdateProject { p -> p.withStoreyCountUpdated(v) }
                    }
                },
                label = { Text("No. of Storeys (Floors)") },
                placeholder = { Text("1") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("storey_count_input"),
                shape = RoundedCornerShape(8.dp)
            )

            OutlinedTextField(
                value = floorWallCountText,
                onValueChange = { raw ->
                    val digitsOnly = raw.filter { ch -> ch.isDigit() }.take(2)
                    floorWallCountText = digitsOnly
                    val v = digitsOnly.toIntOrNull()
                    if (v != null && v in 1..60) {
                        onUpdateProject { p -> p.withWallCountForStorey(safeEditorStorey, v) }
                    }
                },
                label = { Text(if (effectiveStoreys > 1) "Walls (${BlockProject.formatStoreyName(safeEditorStorey)})" else "No. of Walls") },
                placeholder = { Text("1") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("floor_wall_count_input"),
                shape = RoundedCornerShape(8.dp)
            )
        }

        // Independent Storey Selector Strip (each floor manages its own walls & openings smoothly)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (f in 0 until effectiveStoreys) {
                val fCount = allWallsSpec.count { it.floorIndex == f }
                val isSelectedFloor = safeEditorStorey == f
                FilterChip(
                    selected = isSelectedFloor,
                    onClick = { activeEditorStorey = f },
                    label = {
                        Text(
                            text = "${BlockProject.formatStoreyShort(f)} ($fCount)",
                            fontSize = 11.sp,
                            fontWeight = if (isSelectedFloor) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                )
            }
            if (safeEditorStorey > 0) {
                OutlinedButton(
                    onClick = {
                        onUpdateProject { p -> p.withStoreyCopiedFrom(safeEditorStorey - 1, safeEditorStorey) }
                        Toast.makeText(
                            context,
                            "Copied ${BlockProject.formatStoreyName(safeEditorStorey - 1)} walls to ${BlockProject.formatStoreyName(safeEditorStorey)}",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("Copy Floor Below", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (allWallsSpec.size == 1 && effectiveStoreys == 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = if (project.wallLengthM == 0.0) "" else project.wallLengthM.toString(),
                    onValueChange = {
                        val v = it.safeToDoubleOrNull() ?: 0.0
                        onUpdateProject { p ->
                            if (p.wallDimensionsText.isNotEmpty()) {
                                val updated = p.getParsedWalls(1).mapIndexed { i, w -> if (i == 0) w.copy(length = v) else w }
                                p.copy(wallLengthM = v, wallDimensionsText = serializeParsedWalls(updated))
                            } else {
                                p.copy(wallLengthM = v)
                            }
                        }
                    },
                    label = { Text("Length L (m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    placeholder = { Text("15.0") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp)
                )

                OutlinedTextField(
                    value = if (project.wallHeightM == 0.0) "" else project.wallHeightM.toString(),
                    onValueChange = {
                        val v = it.safeToDoubleOrNull() ?: 0.0
                        onUpdateProject { p ->
                            if (p.wallDimensionsText.isNotEmpty()) {
                                val updated = p.getParsedWalls(1).mapIndexed { i, w -> if (i == 0) w.copy(height = v) else w }
                                p.copy(wallHeightM = v, wallDimensionsText = serializeParsedWalls(updated))
                            } else {
                                p.copy(wallHeightM = v)
                            }
                        }
                    },
                    label = { Text("Height H (m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    placeholder = { Text("3.0") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp)
                )
            }
        }

        val layoutsList = remember(project.wallLayoutJson) { project.getParsedWallLayouts() }
        Text(
            text = if (effectiveStoreys > 1) {
                "${BlockProject.formatStoreyName(safeEditorStorey).uppercase(Locale.US)} — WALLS & OPENINGS (${floorWallIndices.size} walls)"
            } else {
                "INDIVIDUAL WALL SPECIFICATIONS (METER & OPENINGS)"
            },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
        )
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                floorWallIndices.forEachIndexed { localIdx, globalIdx ->
                    val wall = allWallsSpec[globalIdx]
                    val wallCustomLabel = layoutsList.getOrNull(globalIdx)?.label?.takeIf { it.isNotBlank() }

                    var doorWText by remember(project.id, project.timestamp, globalIdx) {
                        mutableStateOf(if (wall.doorWidthM == 0.0) "" else wall.doorWidthM.toString())
                    }
                    var doorHText by remember(project.id, project.timestamp, globalIdx) {
                        mutableStateOf(if (wall.doorHeightM == 0.0) "" else wall.doorHeightM.toString())
                    }
                    var winWText by remember(project.id, project.timestamp, globalIdx) {
                        mutableStateOf(if (wall.windowWidthM == 0.0) "" else wall.windowWidthM.toString())
                    }
                    var winHText by remember(project.id, project.timestamp, globalIdx) {
                        mutableStateOf(if (wall.windowHeightM == 0.0) "" else wall.windowHeightM.toString())
                    }

                    LaunchedEffect(wall.doorWidthM) {
                        val parsed = doorWText.safeToDoubleOrNull() ?: 0.0
                        if (kotlin.math.abs(parsed - wall.doorWidthM) > 1e-6) {
                            doorWText = if (wall.doorWidthM == 0.0) "" else wall.doorWidthM.toString()
                        }
                    }
                    LaunchedEffect(wall.doorHeightM) {
                        val parsed = doorHText.safeToDoubleOrNull() ?: 0.0
                        if (kotlin.math.abs(parsed - wall.doorHeightM) > 1e-6) {
                            doorHText = if (wall.doorHeightM == 0.0) "" else wall.doorHeightM.toString()
                        }
                    }
                    LaunchedEffect(wall.windowWidthM) {
                        val parsed = winWText.safeToDoubleOrNull() ?: 0.0
                        if (kotlin.math.abs(parsed - wall.windowWidthM) > 1e-6) {
                            winWText = if (wall.windowWidthM == 0.0) "" else wall.windowWidthM.toString()
                        }
                    }
                    LaunchedEffect(wall.windowHeightM) {
                        val parsed = winHText.safeToDoubleOrNull() ?: 0.0
                        if (kotlin.math.abs(parsed - wall.windowHeightM) > 1e-6) {
                            winHText = if (wall.windowHeightM == 0.0) "" else wall.windowHeightM.toString()
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${localIdx + 1}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                                Text(
                                    text = wallCustomLabel ?: "Wall ${localIdx + 1}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Text(
                                text = "L: ${wall.length}m | H: ${wall.height}m | ${wall.doorCount}D | ${wall.windowCount}W",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }

                        // Dimensions edit inputs
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = if (wall.length == 0.0) "" else wall.length.toString(),
                                onValueChange = { valStr ->
                                    val v = valStr.safeToDoubleOrNull() ?: 0.0
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(length = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            wallLengthM = if (globalIdx == 0) v else p.wallLengthM
                                        )
                                    }
                                },
                                label = { Text("Length L (m)", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                placeholder = { Text("15.0") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )

                            OutlinedTextField(
                                value = if (wall.height == 0.0) "" else wall.height.toString(),
                                onValueChange = { valStr ->
                                    val v = valStr.safeToDoubleOrNull() ?: 0.0
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(height = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            wallHeightM = if (globalIdx == 0) v else p.wallHeightM
                                        )
                                    }
                                },
                                label = { Text("Height H (m)", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                placeholder = { Text("3.0") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )
                        }

                        // Doors row: Count + Door W (m) + Door H (m)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = if (wall.doorCount == 0) "0" else wall.doorCount.toString(),
                                onValueChange = { valStr ->
                                    val v = (valStr.toIntOrNull() ?: 0).coerceIn(0, 20)
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(doorCount = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            doorCount = updatedList.sumOf { it.doorCount }
                                        )
                                    }
                                },
                                label = { Text("Doors", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(0.9f),
                                shape = RoundedCornerShape(6.dp)
                            )

                            OutlinedTextField(
                                value = doorWText,
                                onValueChange = { valStr ->
                                    doorWText = valStr
                                    val v = valStr.safeToDoubleOrNull() ?: 0.0
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(doorWidthM = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            doorWidthM = if (globalIdx == 0 && v > 0.0) v else p.doorWidthM
                                        )
                                    }
                                },
                                label = { Text("Door W(m)", fontSize = 11.sp) },
                                placeholder = { Text("0.9") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )

                            OutlinedTextField(
                                value = doorHText,
                                onValueChange = { valStr ->
                                    doorHText = valStr
                                    val v = valStr.safeToDoubleOrNull() ?: 0.0
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(doorHeightM = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            doorHeightM = if (globalIdx == 0 && v > 0.0) v else p.doorHeightM
                                        )
                                    }
                                },
                                label = { Text("Door H(m)", fontSize = 11.sp) },
                                placeholder = { Text("2.1") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )
                        }

                        // Windows row: Count + Win W (m) + Win H (m)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = if (wall.windowCount == 0) "0" else wall.windowCount.toString(),
                                onValueChange = { valStr ->
                                    val v = (valStr.toIntOrNull() ?: 0).coerceIn(0, 30)
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(windowCount = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            windowCount = updatedList.sumOf { it.windowCount }
                                        )
                                    }
                                },
                                label = { Text("Windows", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(0.9f),
                                shape = RoundedCornerShape(6.dp)
                            )

                            OutlinedTextField(
                                value = winWText,
                                onValueChange = { valStr ->
                                    winWText = valStr
                                    val v = valStr.safeToDoubleOrNull() ?: 0.0
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(windowWidthM = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            windowWidthM = if (globalIdx == 0 && v > 0.0) v else p.windowWidthM
                                        )
                                    }
                                },
                                label = { Text("Win W(m)", fontSize = 11.sp) },
                                placeholder = { Text("1.2") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )

                            OutlinedTextField(
                                value = winHText,
                                onValueChange = { valStr ->
                                    winHText = valStr
                                    val v = valStr.safeToDoubleOrNull() ?: 0.0
                                    val updatedList = allWallsSpec.toMutableList()
                                    updatedList[globalIdx] = wall.copy(windowHeightM = v)
                                    val serialized = serializeParsedWalls(updatedList)
                                    onUpdateProject { p ->
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            windowHeightM = if (globalIdx == 0 && v > 0.0) v else p.windowHeightM
                                        )
                                    }
                                },
                                label = { Text("Win H(m)", fontSize = 11.sp) },
                                placeholder = { Text("1.2") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )
                        }
                    }
                }
            }
        }

        // Wastage margin slider
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Masonry Wastage Buffer Factor",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${project.wastageFactorPercent.toInt()}%",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Slider(
                    value = project.wastageFactorPercent.toFloat().coerceIn(0f, 25f),
                    onValueChange = {
                        onUpdateProject { p -> p.copy(wastageFactorPercent = kotlin.math.round(it).toDouble()) }
                    },
                    valueRange = 0f..25f,
                    steps = 4,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }

        // Live premium 3D Wall visualization component displaying openings inside!
        WallBlockVisualizer(
            totalBlocks = calculations.finalBlockCount,
            wallHeight = project.wallHeightM,
            wallLength = project.wallLengthM,
            wallCount = project.wallCount,
            doorCount = project.doorCount,
            windowCount = project.windowCount,
            project = project,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        )

        // Metrics Quick Summary Overlay Block
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (calculations.storeyCount > 1) {
                            "TOTAL BLOCKS REQUIRED (${calculations.storeyCount} STOREYS)"
                        } else {
                            "TOTAL ESTIMATED BLOCKS REQUIRED"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        AnimatedIntCountText(
                            targetValue = calculations.finalBlockCount,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = " pcs",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp, start = 2.dp)
                        )
                    }
                }
                
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Net Area",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AnimatedDoubleCountText(
                        targetValue = calculations.netWallAreaM2,
                        formatter = { String.format(Locale.US, "%.2f m²", it) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Sandcrete Block Molding Materials Calculation (Nigerian NIS 87 Volume Method)
        val mixCTextInit = if (project.mixCementParts % 1.0 == 0.0) project.mixCementParts.toInt().toString() else project.mixCementParts.toString()
        val mixSTextInit = if (project.mixSandParts % 1.0 == 0.0) project.mixSandParts.toInt().toString() else project.mixSandParts.toString()
        var mixCementText by remember(project.id) { mutableStateOf(mixCTextInit) }
        var mixSandText by remember(project.id) { mutableStateOf(mixSTextInit) }

        LaunchedEffect(project.mixCementParts) {
            val parsed = mixCementText.safeToDoubleOrNull() ?: 0.0
            if (kotlin.math.abs(parsed - project.mixCementParts) > 1e-6) {
                mixCementText = if (project.mixCementParts % 1.0 == 0.0) project.mixCementParts.toInt().toString() else project.mixCementParts.toString()
            }
        }
        LaunchedEffect(project.mixSandParts) {
            val parsed = mixSandText.safeToDoubleOrNull() ?: 0.0
            if (kotlin.math.abs(parsed - project.mixSandParts) > 1e-6) {
                mixSandText = if (project.mixSandParts % 1.0 == 0.0) project.mixSandParts.toInt().toString() else project.mixSandParts.toString()
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "SANDCRETE BLOCK MOLDING MATERIALS (BY VOLUME)",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Nigeria NIS 87 volume method for making the calculated blocks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                )

                // Preset Mix Ratio chips + custom ratio inputs
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5.0, 6.0, 7.0, 8.0).forEach { sandPreset ->
                        val isSelected = kotlin.math.abs(project.mixCementParts - 1.0) < 0.01 &&
                            kotlin.math.abs(project.mixSandParts - sandPreset) < 0.01
                        OutlinedButton(
                            onClick = {
                                mixCementText = "1"
                                mixSandText = sandPreset.toInt().toString()
                                onUpdateProject { p -> p.copy(mixCementParts = 1.0, mixSandParts = sandPreset) }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent,
                                contentColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            ),
                            border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        ) {
                            Text("1:${sandPreset.toInt()}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = mixCementText,
                        onValueChange = { valStr ->
                            mixCementText = valStr
                            val v = valStr.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(mixCementParts = v) }
                        },
                        label = { Text("Cement Part", fontSize = 11.sp) },
                        placeholder = { Text("1") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                    Text(":", fontWeight = FontWeight.Black, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = mixSandText,
                        onValueChange = { valStr ->
                            mixSandText = valStr
                            val v = valStr.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(mixSandParts = v) }
                        },
                        label = { Text("Sharp Sand Part", fontSize = 11.sp) },
                        placeholder = { Text("6") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp)
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

                val totalParts = calculations.mixCementParts + calculations.mixSandParts
                val cFmt = if (calculations.mixCementParts % 1.0 == 0.0) calculations.mixCementParts.toInt().toString() else String.format(Locale.US, "%.1f", calculations.mixCementParts)
                val sFmt = if (calculations.mixSandParts % 1.0 == 0.0) calculations.mixSandParts.toInt().toString() else String.format(Locale.US, "%.1f", calculations.mixSandParts)
                val pFmt = if (totalParts % 1.0 == 0.0) totalParts.toInt().toString() else String.format(Locale.US, "%.1f", totalParts)

                Text(
                    text = String.format(
                        Locale.US,
                        "Dry mix vol: %d pcs × %.4f m³ × 1.25 = %.2f m³ (Mix %s:%s)",
                        calculations.finalBlockCount,
                        calculations.solidVolumePerBlockM3,
                        calculations.dryMixVolumeM3,
                        cFmt,
                        sFmt
                    ),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Cement (50kg bags @ 1440 kg/m³)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s/%s × %.2f m³ = %.3f m³ ÷ 0.0347 = %.2f",
                                cFmt,
                                pFmt,
                                calculations.dryMixVolumeM3,
                                calculations.cementVolumeM3,
                                calculations.exactCementBags
                            ),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedIntCountText(
                        targetValue = calculations.cementBagsCount,
                        formatter = { "$it bag(s)" },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sharp Sand (@ 1600 kg/m³)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s/%s × %.2f m³ = %.2f m³ × 1.60 t/m³",
                                sFmt,
                                pFmt,
                                calculations.dryMixVolumeM3,
                                calculations.sandVolumeM3
                            ),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedDoubleCountText(
                        targetValue = calculations.sandTonnes,
                        formatter = { String.format(Locale.US, "%.2f tonnes", it) },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        DesignCodeSelectorCard(
            selectedCodeId = engineeringOptions.designCodeId,
            onSelectCode = onSelectDesignCode
        )

        OptionalSiteAddonsCard(
            options = engineeringOptions,
            layingMortar = calculations.layingMortar,
            plastering = calculations.plastering,
            lintels = calculations.lintels,
            onToggleMortar = onToggleLayingMortar,
            onTogglePlastering = onTogglePlastering,
            onToggleLintels = onToggleLintels
        )

        EngineeringRuleCheckCard(
            designCodeShort = calculations.designCodeShort,
            summary = calculations.ruleCheck
        )

        // Submit Save Floating Button inside calculator screen
        Button(
            onClick = onSaveProject,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_project_button"),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = Icons.Default.Save,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "SAVE CALCULATION TO PROJECTS",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
fun BlockTypeSelectBtn(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.heightIn(min = 48.dp),
        border = if (!selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)) else null
    ) {
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// SCREEN 3: DETAILED ESTIMATION MODULE (BOQ)
// ==========================================
@Composable
fun EstimationScreen(
    project: BlockProject,
    calculations: BlockViewModel.ProjectMetrics,
    currency: String,
    currencyCode: String,
    fxRates: com.example.utils.FxRatesState,
    convertOnSwitch: Boolean,
    onSelectCurrency: (String) -> Unit,
    onToggleConvertOnSwitch: (Boolean) -> Unit,
    onRefreshRates: () -> Unit,
    onRequestAiEstimate: (String) -> Unit,
    isEstimatingAi: Boolean,
    aiEstimate: LocalPriceEstimate?,
    aiEstimateError: String?,
    onApplyAiEstimate: (LocalPriceEstimate) -> Unit,
    onDismissAiEstimate: () -> Unit,
    onUpdateProject: ((BlockProject) -> BlockProject) -> Unit,
    onSaveAndFinish: () -> Unit,
    onSaveAndShare: () -> Unit
) {
    val activeCurrencyInfo = CurrencyCatalog.byCode(currencyCode)
    val symLabel = activeCurrencyInfo.symbol.trim()
    var blockPriceText by remember(project.id, currencyCode) {
        mutableStateOf(CurrencyCatalog.formatEditableAmount(project.pricePerBlockNaira))
    }
    var transportText by remember(project.id, currencyCode) {
        mutableStateOf(CurrencyCatalog.formatEditableAmount(project.transportationCostNaira))
    }
    LaunchedEffect(project.pricePerBlockNaira) {
        val parsed = blockPriceText.safeToDoubleOrNull() ?: 0.0
        if (kotlin.math.abs(parsed - project.pricePerBlockNaira) > 0.005) {
            blockPriceText = CurrencyCatalog.formatEditableAmount(project.pricePerBlockNaira)
        }
    }
    LaunchedEffect(project.transportationCostNaira) {
        val parsed = transportText.safeToDoubleOrNull() ?: 0.0
        if (kotlin.math.abs(parsed - project.transportationCostNaira) > 0.005) {
            transportText = CurrencyCatalog.formatEditableAmount(project.transportationCostNaira)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 112.dp)
    ) {
        
        // BOQ Card details header
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "ESTIMATION OVERVIEW - BILL OF QUANTITIES",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(12.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Grand Total BoQ (incl. Materials & Logistics)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AnimatedDoubleCountText(
                            targetValue = calculations.totalBoqCost,
                            formatter = { formatCurrency(it, currency) },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Payments,
                        contentDescription = "Bill detail report icon",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        modifier = Modifier.size(44.dp)
                    )
                }
            }
        }

        // Currency selector + live FX conversion + BlockMaster AI local price estimator
        EstimateCurrencyControlCard(
            currencyCode = currencyCode,
            fxRates = fxRates,
            convertOnSwitch = convertOnSwitch,
            onSelectCurrency = onSelectCurrency,
            onToggleConvertOnSwitch = onToggleConvertOnSwitch,
            onRefreshRates = onRefreshRates,
            onRequestAiEstimate = onRequestAiEstimate,
            isEstimatingAi = isEstimatingAi,
            aiEstimate = aiEstimate,
            aiEstimateError = aiEstimateError,
            onApplyAiEstimate = onApplyAiEstimate,
            onDismissAiEstimate = onDismissAiEstimate,
            formatMoney = { amt, sym -> formatCurrency(amt, sym) }
        )

        // Adjustable Materials Price Matrix
        Text(
            text = "EDIT UNIT SELLING RATES ($symLabel ${activeCurrencyInfo.code})",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = blockPriceText,
                    onValueChange = { raw ->
                        blockPriceText = raw
                        val v = raw.safeToDoubleOrNull() ?: 0.0
                        onUpdateProject { p -> p.copy(pricePerBlockNaira = v) }
                    },
                    label = { Text("Price per Individual Block ($symLabel)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    leadingIcon = { Text("$symLabel ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp)) }
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = transportText,
                        onValueChange = { raw ->
                            transportText = raw
                            val v = raw.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(transportationCostNaira = v) }
                        },
                        label = { Text("Logistics & Transport ($symLabel)", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        leadingIcon = { Icon(imageVector = Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )

                    OutlinedTextField(
                        value = if (project.wastageFactorPercent == 0.0) "" else project.wastageFactorPercent.toInt().toString(),
                        onValueChange = {
                            val v = it.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(wastageFactorPercent = v) }
                        },
                        label = { Text("Wastage Buffer (%)", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        leadingIcon = { Icon(imageVector = Icons.Default.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    )
                }
            }
        }

        // Bill item detail breakdown list
        Text(
            text = "BILL ITEM DETAILS BREAKDOWN",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val baseBlocksCount = if (calculations.rawBlockCount <= 0.0) 0 else kotlin.math.ceil(calculations.rawBlockCount - 1e-9).toInt()
            val extraBlocksCount = (calculations.finalBlockCount - baseBlocksCount).coerceAtLeast(0)
            
            BoqBreakdownItem(
                title = "Total Concrete hollow blocks required",
                qty = "${calculations.finalBlockCount} blocks",
                rate = "${formatCurrency(project.pricePerBlockNaira, currency)} each",
                total = formatCurrency(calculations.blockCost, currency),
                icon = Icons.Default.Grid4x4,
                animatedTotal = calculations.blockCost,
                currency = currency
            )

            BoqBreakdownItem(
                title = "Wastage Buffer allowance",
                qty = "${project.wastageFactorPercent.toInt()}% buffer size",
                rate = "+$extraBlocksCount blocks buffer (included above)",
                total = formatCurrency(extraBlocksCount * project.pricePerBlockNaira, currency),
                icon = Icons.Default.TrendingUp
            )

            BoqBreakdownItem(
                title = "Transportation, Logistics & Flat Delivery",
                qty = "1 Lump sum",
                rate = "${formatCurrency(project.transportationCostNaira, currency)} flat fee",
                total = formatCurrency(project.transportationCostNaira, currency),
                icon = Icons.Default.LocalShipping
            )
        }

        if (calculations.storeyBreakdown.size > 1) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "STOREY-BY-STOREY MASONRY BREAKDOWN (${calculations.storeyCount} FLOORS)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    calculations.storeyBreakdown.forEach { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(st.floorName, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(
                                    text = "${st.wallCount} walls • ${String.format(Locale.US, "%.2f m²", st.netAreaM2)} net (${st.doorCount}D, ${st.windowCount}W)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${st.standaloneBlockCount} blocks",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onSaveAndFinish,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_estimation_finish"),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            )
        ) {
            Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = Color.White)
            Spacer(modifier = Modifier.width(8.dp))
            Text("SAVE ESTIMATION & ARCHIVE PROJECT", color = Color.White, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onSaveAndShare,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("save_estimation_share"),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        ) {
            Icon(imageVector = Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(8.dp))
            Text("SAVE & GO TO SHARE REPORT", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        
        Spacer(modifier = Modifier.height(40.dp))
    }
}

@Composable
fun BoqBreakdownItem(
    title: String,
    qty: String,
    rate: String,
    total: String,
    icon: ImageVector,
    animatedTotal: Double? = null,
    currency: String = "₦"
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Qty: $qty  @  Rate: $rate",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
            if (animatedTotal != null) {
                AnimatedDoubleCountText(
                    targetValue = animatedTotal,
                    formatter = { formatCurrency(it, currency) },
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End
                )
            } else {
                Text(
                    text = total,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

// ==========================================
// SCREEN 4: COMBINED MULTI-PROJECT SHARE MODULE
// ==========================================
@Composable
fun ShareScreen(
    allProjects: List<BlockProject>,
    viewModel: BlockViewModel,
    currency: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selectedIds by viewModel.selectedShares.collectAsStateWithLifecycle()

    val selectedProjects = remember(allProjects, selectedIds) {
        allProjects.filter { selectedIds.contains(it.id) }
    }
    val reportEntries = remember(selectedProjects) {
        selectedProjects.map { proj ->
            ReportProjectEntry(proj, viewModel.calculateProjectMetrics(proj))
        }
    }

    val totalBlocksCombined = reportEntries.sumOf { it.metrics.finalBlockCount }
    val totalCostCombined = reportEntries.sumOf { it.metrics.totalBoqCost }
    val totalNetAreaCombined = reportEntries.sumOf { it.metrics.netWallAreaM2 }
    val totalCementBags = reportEntries.sumOf { it.metrics.cementBagsCount }
    val totalSandTons = reportEntries.sumOf { it.metrics.sandTonnes }
    val totalTransportCost = selectedProjects.sumOf { it.transportationCostNaira }

    val clipboardManager = LocalClipboardManager.current
    var isExportingPdf by remember { mutableStateOf(false) }
    var isExportingWord by remember { mutableStateOf(false) }
    var lastExportedDoc by remember(selectedIds) { mutableStateOf<ExportedDocumentResult?>(null) }
    var showNeatReportPreview by remember(selectedIds) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 112.dp)
    ) {
        // Header card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "SHARE & DOCUMENT EXPORT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Select saved calculations to share cleanly on WhatsApp, Email, or X, or export a formatted PDF or Word (.docx) document.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Projects selected: ${selectedIds.size} of ${allProjects.size}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(
                        onClick = { viewModel.selectAllForShare(allProjects.map { it.id }) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("select_all_share_toggle")
                    ) {
                        Text(
                            text = if (selectedIds.size == allProjects.size && allProjects.isNotEmpty()) "Deselect All" else "Select All",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Selectable saved project list
        if (allProjects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No saved structures yet to aggregate.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(
                modifier = Modifier.padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                allProjects.forEach { project ->
                    val isChecked = selectedIds.contains(project.id)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleShareSelection(project.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isChecked) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { viewModel.toggleShareSelection(project.id) },
                                colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                val sc = project.getEffectiveStoreyCount()
                                Text(
                                    text = "${if (sc > 1) "$sc Storeys • " else ""}${project.blockWidthInches.toInt()}\" Blocks • ${project.wallCount} wall(s)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        if (reportEntries.isNotEmpty()) {
            Text(
                text = "COMPLETE REPORT SUMMARY",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Aggregated Masonry & Cost Quote",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                    val mixTags = reportEntries.map { e ->
                        val c = e.metrics.mixCementParts
                        val s = e.metrics.mixSandParts
                        "${if (c % 1.0 == 0.0) c.toInt() else String.format(Locale.US, "%.1f", c)}:${if (s % 1.0 == 0.0) s.toInt() else String.format(Locale.US, "%.1f", s)}"
                    }.distinct()
                    val cementSummaryLabel = if (mixTags.size == 1) "Estimated Cement (${mixTags.first()}):" else "Estimated Cement:"
                    SummaryLineMetric(label = "Net Wall Surface Area:", value = String.format(Locale.US, "%.2f m²", totalNetAreaCombined))
                    SummaryLineMetric(label = "Total Hollow Blocks:", value = "$totalBlocksCombined pcs")
                    SummaryLineMetric(label = cementSummaryLabel, value = "$totalCementBags bag(s)")
                    SummaryLineMetric(label = "Estimated Sharp Sand:", value = String.format(Locale.US, "%.2f tonnes", totalSandTons))
                    SummaryLineMetric(label = "Logistics & Delivery:", value = formatCurrency(totalTransportCost, currency))

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = "Grand Total Estimate:", fontWeight = FontWeight.Black)
                        Text(
                            text = formatCurrency(totalCostCombined, currency),
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            val reportText = remember(reportEntries, currency) {
                buildNeatShareableReport(reportEntries, currency)
            }
            val emailSubject = remember(reportEntries) {
                buildEmailSubject(reportEntries)
            }

            // First 3 Primary Channels: WhatsApp, Email, X
            Text(
                text = "QUICK SHARE (WHATSAPP • EMAIL • X)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { shareToWhatsAppReport(context, reportText) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_whatsapp_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                ) {
                    Icon(imageVector = Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("WhatsApp", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }

                Button(
                    onClick = { shareToEmailReport(context, emailSubject, reportText) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_email_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                ) {
                    Icon(imageVector = Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Email", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }

                Button(
                    onClick = { shareToXReport(context, reportText) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_x_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1E293B),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
                ) {
                    Text("X", color = Color.White, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Post", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }

            // Document Export Section: PDF & Word (.docx)
            Text(
                text = "SAVE OR SHARE DOCUMENT (PDF / WORD)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (isExportingPdf) return@Button
                        isExportingPdf = true
                        scope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    exportReportToPdf(context, reportEntries, currency)
                                }
                                lastExportedDoc = res
                                Toast.makeText(context, res.savedLocationMessage, Toast.LENGTH_LONG).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not save PDF: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isExportingPdf = false
                            }
                        }
                    },
                    enabled = !isExportingPdf,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_pdf_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFDC2626),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    if (isExportingPdf) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(imageVector = Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(17.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save PDF", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isExportingPdf) return@OutlinedButton
                        isExportingPdf = true
                        scope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    exportReportToPdf(context, reportEntries, currency)
                                }
                                lastExportedDoc = res
                                shareFileUri(context, res.shareUri, res.mimeType, emailSubject)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not share PDF: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isExportingPdf = false
                            }
                        }
                    },
                    enabled = !isExportingPdf,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_pdf_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFDC2626))
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFFDC2626))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share PDF", color = Color(0xFFDC2626), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (isExportingWord) return@Button
                        isExportingWord = true
                        scope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    exportReportToWord(context, reportEntries, currency)
                                }
                                lastExportedDoc = res
                                Toast.makeText(context, res.savedLocationMessage, Toast.LENGTH_LONG).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not save Word file: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isExportingWord = false
                            }
                        }
                    },
                    enabled = !isExportingWord,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_word_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF1D4ED8),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    if (isExportingWord) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(imageVector = Icons.Default.Description, contentDescription = null, modifier = Modifier.size(17.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Word", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isExportingWord) return@OutlinedButton
                        isExportingWord = true
                        scope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    exportReportToWord(context, reportEntries, currency)
                                }
                                lastExportedDoc = res
                                shareFileUri(context, res.shareUri, res.mimeType, emailSubject)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not share Word file: ${e.message}", Toast.LENGTH_SHORT).show()
                            } finally {
                                isExportingWord = false
                            }
                        }
                    },
                    enabled = !isExportingWord,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_word_button"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF1D4ED8))
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF1D4ED8))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share Word", color = Color(0xFF1D4ED8), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            lastExportedDoc?.let { exported ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF10B981).copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = exported.savedLocationMessage,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { openFileUri(context, exported.shareUri, exported.mimeType) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("open_exported_doc_button")
                            ) {
                                Text("Open", fontWeight = FontWeight.Bold, color = Color(0xFF10B981))
                            }
                            TextButton(
                                onClick = { shareToEmailReport(context, emailSubject, reportText, exported.shareUri, exported.mimeType) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("email_exported_doc_button")
                            ) {
                                Text("Email File", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { shareToInstagramReport(context, reportText) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("share_instagram_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFE1306C),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Instagram", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = { shareTextReport(context, reportText) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1.4f)
                        .heightIn(min = 48.dp)
                        .testTag("share_summary_report"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("More Channels", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            FilledTonalButton(
                onClick = { showNeatReportPreview = !showNeatReportPreview },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("preview_neat_report_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = if (showNeatReportPreview) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (showNeatReportPreview) "Hide Formatted Preview" else "Preview Neat Text Report",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            if (showNeatReportPreview) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("neat_report_preview_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "NEAT TEXT REPORT",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Long-press text to select or tap Copy",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(reportText))
                                    Toast.makeText(context, "Neat report copied to clipboard!", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("copy_neat_report_button"),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copy neat text report",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Report", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        SelectionContainer {
                            Text(
                                text = reportText,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 16.5.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun SummaryLineMetric(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

// ==========================================
// RIGHT SIDE MODAL SHEET: APP SETTINGS & DETAILS
// ==========================================
@Composable
fun PremiumSettingsDialog(
    viewModel: BlockViewModel,
    authViewModel: AuthViewModel,
    entitlement: EntitlementStatus,
    pendingAdminCount: Int,
    onOpenUpgrade: () -> Unit,
    onOpenAdminSubscriptions: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val settingsCurrencyCode by viewModel.currencyCode.collectAsStateWithLifecycle()
    val currentUser by authViewModel.currentUser.collectAsStateWithLifecycle()
    
    var showHandbookDialog by remember { mutableStateOf(false) }
    var showAboutDrawer by remember { mutableStateOf(false) }
    var showBlocksDrawer by remember { mutableStateOf(false) }
    var showOwnerDrawer by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "App Settings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close dialog")
                    }
                }
                Divider(modifier = Modifier.padding(vertical = 4.dp))

                // Firebase Active Session Display with Sign Out Action
                currentUser?.let { user ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val firstChar = if (user.name.isNotBlank()) user.name.take(1).uppercase() else (user.email?.take(1)?.uppercase() ?: "U")
                                    Text(
                                        text = firstChar,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontSize = 16.sp
                                    )
                                }
                                Column {
                                    val displayName = if (user.name.isNotBlank()) user.name else "Active Cloud Account"
                                    Text(
                                        text = displayName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = user.email ?: "",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    onDismiss()
                                    authViewModel.logout(context)
                                },
                                modifier = Modifier.testTag("auth_signout_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Logout,
                                    contentDescription = "Sign Out Account",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                val isSettingsAdmin = entitlement.isAdmin || AiChatRepository.isAdminEmail(currentUser?.email)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable {
                            if (isSettingsAdmin) {
                                onOpenAdminSubscriptions()
                            } else {
                                onOpenUpgrade()
                            }
                        }
                        .testTag("settings_subscription_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (entitlement.hasFullAccess) {
                            Color(0xFF10B981).copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        }
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (entitlement.hasFullAccess) Color(0xFF10B981).copy(alpha = 0.4f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WorkspacePremium,
                                contentDescription = null,
                                tint = if (entitlement.hasFullAccess) Color(0xFF10B981) else MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = when {
                                        isSettingsAdmin -> "Admin • Full Feature Access"
                                        entitlement.isProActive -> "Pro Active (${entitlement.activePlanId.uppercase()})"
                                        else -> "Free Plan • Upgrade to Pro"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        isSettingsAdmin && pendingAdminCount > 0 ->
                                            "Verify $pendingAdminCount pending OPay payment(s)"
                                        isSettingsAdmin -> "Tap to configure OPay, Paystack & verify Pro users"
                                        entitlement.isProActive -> "Unlimited 3D Plan Sync, Live AI & Projects"
                                        else -> "$1/$2/$15 USD (Paystack) • ₦500/₦1,500/₦15,000 (OPay)"
                                    },
                                    fontSize = 10.5.sp,
                                    color = if (isSettingsAdmin && pendingAdminCount > 0) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(imageVector = Icons.Default.ChevronRight, contentDescription = null)
                    }
                }

                if (!isSettingsAdmin) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(
                        onClick = onOpenUpgrade,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("menu_subscribe_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WorkspacePremium,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (entitlement.isProActive) "Manage / Renew Subscription" else "Subscribe to Pro",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Upgraded Appearance toggle card (dynamically shows "Dark Mode" / "Light Mode")
                SettingsAppearanceToggleCard(
                    isDark = isDark,
                    onToggle = { viewModel.toggleDarkMode() }
                )

                // Synced Default Currency picker
                SettingsCurrencyRow(
                    currencyCode = settingsCurrencyCode,
                    onSelectCurrency = { viewModel.selectCurrency(it) }
                )

                // Reference guidelines handbook - CLICKABLE BUTTON as requested!
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .clickable { showHandbookDialog = true }
                        .testTag("civil_handbook_button"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Default.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(text = "CIVIL HANDBOOK", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(text = "Tap to open masonry & civil handbook specs", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Icon(imageVector = Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                }

                // Expandable about app drawer
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { showAboutDrawer = !showAboutDrawer },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "ABOUT THIS APP", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Icon(
                                imageVector = if (showAboutDrawer) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (showAboutDrawer) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Block Master is a premium civil engineering suite tailored for professional masons, quantity surveyors, civil draftsmen, and builders. It facilitates live 3D sandcrete block representation modeling, wall layout openings exclusions, custom thickness sizing in inches, and unified structural project sharing.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 15.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Build Version: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Expandable about blocks drawer
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { showBlocksDrawer = !showBlocksDrawer },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.Category, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "ABOUT BLOCKS & MASONRY", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Icon(
                                imageVector = if (showBlocksDrawer) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (showBlocksDrawer) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Blocks are fundamental masonry units utilized in structural framing. Having detailed configuration saves materials on site:",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            HandbookLine(bullet = "•", text = "Different Sizes: Commonly 9-inch (225mm) for structural external load walls, 6-inch (150mm) for internal partitions, and 4-inch (100mm) for lightweight separations.")
                            HandbookLine(bullet = "•", text = "Shapes: Hollow blocks have internal cores that reduce dead load weight, provide superior thermal/noise insulation, and allow space for steel reinforcement and concrete filling. Solid blocks provide absolute compressive load strength.")
                            HandbookLine(bullet = "•", text = "Main Types: Sandcrete is the primary type in West Africa (Nigeria), molded from fine sand, Portland cement, and water. True concrete blocks feature coarse gravel aggregate for heavier civil loading. Compressed Earth Blocks offer eco-friendly thermal stability.")
                            HandbookLine(bullet = "•", text = "Mix Precision: Standard sand-cement ratio is 1:6 or 1:8 depending on structural spec. Overwatering reduces block strength dramatically.")
                        }
                    }
                }

                // Expandable about creator/owner drawer
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { showOwnerDrawer = !showOwnerDrawer },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.Engineering, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = "ABOUT THE CREATOR/OWNER", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Icon(
                                imageVector = if (showOwnerDrawer) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        if (showOwnerDrawer) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = "Creator Name Icon", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                }
                                Column {
                                    Text(
                                        text = "AKINYEMI JOSEPH OLUSEGUN",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Civil & Construction Engineering Undergraduate",
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "LASUSTECH (Lagos State University of Science & Tech)",
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "A student designer striving to make daily construction and design workflows cleaner, safer, and infinitely more efficient for site engineers, quantity surveyors, and builders. Centralizing engineering estimates and 3D modeling through software.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                // SHARE APP UTILITY SECTION
                Text(
                    text = "SHARE APP WITH FRIENDS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )

                val appShareText = "Check out *Block Master*! The free premium civil engineering suite for 3D sandcrete block hollow modeling, project estimates, wastage buffer configurations, and instant WhatsApp/IG quotes! 📱🚧"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // WhatsApp Share App
                    Button(
                        onClick = { shareToWhatsAppReport(context, appShareText) },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("WhatsApp", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    // Instagram Share App
                    Button(
                        onClick = { shareToInstagramReport(context, appShareText) },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("Instagram", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    // X Twitter Share App
                    Button(
                        onClick = { shareToXReport(context, appShareText) },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("X (Twitter)", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Generic General Share System Button
                OutlinedButton(
                    onClick = { shareTextReport(context, appShareText) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Icon(imageVector = Icons.Default.Share, contentDescription = "Share", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("MORE SHARING OPTIONS", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    )
                ) {
                    Text(text = "CLOSE SETTINGS", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showHandbookDialog) {
        CivilHandbookDialog(onDismiss = { showHandbookDialog = false })
    }
}

// ==========================================
// CIVIL HANDBOOK DIALOG (MODAL WINDOW)
// ==========================================
@Composable
fun CivilHandbookDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.School,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "CIVIL HANDBOOK",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close handbook")
                    }
                }

                Divider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                Text(
                    text = "Masonry & Structural Standards",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))

                HandbookLine(bullet = "•", text = "Nigeria Standard Block Sizes: 9-inch (225mm) for structural external load-bearing walls, 6-inch (150mm) for internal partition walls, and 4-inch (100mm) for lightweight duct/corridor separation.")
                HandbookLine(bullet = "•", text = "Standard Door Size: Standard single door opening size is 0.9m width by 2.1m height.")
                HandbookLine(bullet = "•", text = "Unit Conversion: This tool performs automatic live conversions from inches input directly to millimeters.")
                HandbookLine(bullet = "•", text = "Sandcrete vs Concrete: Sandcrete blocks are formed from clean sharp sand, Portland cement, and water. True concrete blocks incorporate coarse gravel aggregate.")
                HandbookLine(bullet = "•", text = "Wastage Buffer: A 5% to 10% allowance is standard civil practice to account for transit breakages, corner cutting, and mortar bed levelling.")
                HandbookLine(bullet = "•", text = "Mortar Joint Thickness: Standard horizontal and vertical bed joints are specified at 10mm to 12mm.")
                HandbookLine(bullet = "•", text = "Grand Total Formula: (pricePerIndividualBlock × numberOfBlocks) + logistics + wastage.")

                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    )
                ) {
                    Text("DONE READING", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ==========================================
// TOP-LEFT NOTIFICATIONS CABINET & BROADCAST STUDIO
// ==========================================
@Composable
fun NotificationsCabinetDialog(
    authViewModel: AuthViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val currentUser by authViewModel.currentUser.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current

    var latestVersionInfo by remember { mutableStateOf("Checking...") }
    var latestVersionCode by remember { mutableStateOf("v2.1.2026 Pro") }
    var notificationsList by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var isLoadingNotifications by remember { mutableStateOf(false) }

    var showDevPanel by remember { mutableStateOf(false) }
    var showRulesGuide by remember { mutableStateOf(false) }
    var showUpdateCabinetGuide by remember { mutableStateOf(false) }
    var devTitle by remember { mutableStateOf("") }
    var devContent by remember { mutableStateOf("") }
    var devDate by remember { mutableStateOf("June 2026") }
    var devVersionInput by remember { mutableStateOf("v2.1.2026 Pro") }
    var isSendingDevNotification by remember { mutableStateOf(false) }
    var isUpdatingDevVersion by remember { mutableStateOf(false) }
    var editingNotifId by remember { mutableStateOf<String?>(null) }
    var editOriginalTitle by remember { mutableStateOf("") }
    var editOriginalContent by remember { mutableStateOf("") }
    var editTitleInput by remember { mutableStateOf("") }
    var editDateInput by remember { mutableStateOf("") }
    var editContentInput by remember { mutableStateOf("") }
    var deletingNotifId by remember { mutableStateOf<String?>(null) }
    var isSavingNotifAction by remember { mutableStateOf(false) }

    val refreshNotifications = {
        isLoadingNotifications = true
        FirebaseBroadcastManager.fetchAppVersion(context) { latest ->
            latestVersionCode = latest
            latestVersionInfo = "Latest: $latest"
            devVersionInput = latest
        }
        FirebaseBroadcastManager.fetchNotifications(context) { list ->
            notificationsList = list
            isLoadingNotifications = false
        }
    }

    LaunchedEffect(Unit) {
        refreshNotifications()
    }

    val fbUser = remember(currentUser) { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser }
    val userEmailLower = (fbUser?.email ?: currentUser?.email).orEmpty().trim().lowercase()
    val isDeveloper = fbUser?.isEmailVerified == true &&
        AiChatRepository.isAdminEmail(fbUser.email)

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(Color.Red, CircleShape)
                                    .align(Alignment.TopEnd)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "NOTIFICATIONS & UPDATES",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Divider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.surfaceVariant)

                Text(
                    text = "App Broadcast Bulletin Feed",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Current App Version: v2.1.2026 Pro ($latestVersionInfo)",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                
                if (isLoadingNotifications) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                } else if (notificationsList.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No bulletin messages yet.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    notificationsList.forEach { notification ->
                        val notifId = notification["id"] ?: ""
                        val notifTitle = notification["title"] ?: ""
                        val notifContent = notification["content"] ?: ""
                        val notifDate = notification["date"] ?: ""
                        val canManage = isDeveloper && notifId.isNotBlank() && notifId != "welcome_1"

                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                if (canManage && editingNotifId == notifId) {
                                    Text(
                                        text = "Edit Broadcast Message",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    OutlinedTextField(
                                        value = editTitleInput,
                                        onValueChange = { editTitleInput = it },
                                        label = { Text("Bulletin Title", fontSize = 9.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = TextStyle(fontSize = 11.sp)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    OutlinedTextField(
                                        value = editDateInput,
                                        onValueChange = { editDateInput = it },
                                        label = { Text("Display Date", fontSize = 9.sp) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = TextStyle(fontSize = 11.sp)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    OutlinedTextField(
                                        value = editContentInput,
                                        onValueChange = { editContentInput = it },
                                        label = { Text("Bulletin Description", fontSize = 9.sp) },
                                        modifier = Modifier.fillMaxWidth(),
                                        minLines = 2,
                                        textStyle = TextStyle(fontSize = 11.sp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { editingNotifId = null },
                                            enabled = !isSavingNotifAction,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cancel_edit_broadcast"),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text("Cancel", fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = {
                                                if (editTitleInput.trim().isEmpty() || editContentInput.trim().isEmpty()) {
                                                    Toast.makeText(context, "Title and description cannot be empty.", Toast.LENGTH_SHORT).show()
                                                    return@Button
                                                }
                                                isSavingNotifAction = true
                                                FirebaseBroadcastManager.updateNotification(
                                                    context = context,
                                                    id = notifId,
                                                    oldTitle = editOriginalTitle,
                                                    oldContent = editOriginalContent,
                                                    newTitle = editTitleInput,
                                                    newContent = editContentInput,
                                                    newDate = editDateInput
                                                ) { _, msg ->
                                                    isSavingNotifAction = false
                                                    editingNotifId = null
                                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                    refreshNotifications()
                                                }
                                            },
                                            enabled = !isSavingNotifAction,
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_edit_broadcast"),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            if (isSavingNotifAction) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                            } else {
                                                Text("Save", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = notifTitle,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                                        )
                                        Text(
                                            text = notifDate,
                                            fontSize = 9.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = notifContent,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        lineHeight = 14.sp
                                    )
                                    if (canManage) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    deletingNotifId = null
                                                    editingNotifId = notifId
                                                    editOriginalTitle = notifTitle
                                                    editOriginalContent = notifContent
                                                    editTitleInput = notifTitle
                                                    editDateInput = notifDate
                                                    editContentInput = notifContent
                                                },
                                                modifier = Modifier.testTag("edit_broadcast_$notifId")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "Edit broadcast",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    editingNotifId = null
                                                    deletingNotifId = if (deletingNotifId == notifId) null else notifId
                                                },
                                                modifier = Modifier.testTag("delete_broadcast_$notifId")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "Delete broadcast",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        if (deletingNotifId == notifId) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "Delete for all users?",
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.error,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                OutlinedButton(
                                                    onClick = { deletingNotifId = null },
                                                    enabled = !isSavingNotifAction,
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                ) {
                                                    Text("Cancel", fontSize = 10.sp)
                                                }
                                                Button(
                                                    onClick = {
                                                        isSavingNotifAction = true
                                                        FirebaseBroadcastManager.deleteNotification(
                                                            context = context,
                                                            id = notifId,
                                                            title = notifTitle,
                                                            content = notifContent
                                                        ) { _, msg ->
                                                            isSavingNotifAction = false
                                                            deletingNotifId = null
                                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                            refreshNotifications()
                                                        }
                                                    },
                                                    enabled = !isSavingNotifAction,
                                                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_delete_broadcast_$notifId"),
                                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                                ) {
                                                    Text("Delete", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val currentVersion = "v2.1.2026 Pro"
                        if (latestVersionCode == currentVersion || latestVersionCode == "Checking...") {
                            Toast.makeText(context, "Your app is fully up-to-date with Block Master servers!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "New Update Available! Please pull $latestVersionCode from developer channel.", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("CHECK FOR UPDATES", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }

                Spacer(modifier = Modifier.height(6.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showUpdateCabinetGuide = !showUpdateCabinetGuide },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("HOW UPDATES WORK", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                            Icon(
                                imageVector = if (showUpdateCabinetGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        if (showUpdateCabinetGuide) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "• Notification Bulletins: When the developer broadcasts an announcement, it posts directly to Firebase and shows in this bulletin feed on all user devices automatically.\n• App Version Updates: When a new app version is released, updating the version in Firebase will alert all users when they check for updates or launch the app.",
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }

                // DEVELOPER LIVE BROADCAST STUDIO (Only visible to Developer)
                if (isDeveloper) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showDevPanel = !showDevPanel },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Engineering, 
                                        contentDescription = null, 
                                        tint = MaterialTheme.colorScheme.tertiary, 
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "DEVELOPER BROADCAST STUDIO", 
                                        fontSize = 11.sp, 
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                                Icon(
                                    imageVector = if (showDevPanel) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            
                            if (showDevPanel) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Hello Joseph! You are logged in as developer ($userEmailLower). You can broadcast notifications and update app versions across all user devices.",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )

                                Text(
                                    text = "1. LIVE APP VERSION CONTROL", 
                                    fontSize = 9.sp, 
                                    fontWeight = FontWeight.Bold, 
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = devVersionInput,
                                        onValueChange = { devVersionInput = it },
                                        label = { Text("Version String", fontSize = 9.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f).height(48.dp),
                                        textStyle = TextStyle(fontSize = 11.sp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                                            unfocusedBorderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                                        )
                                    )
                                    Button(
                                        onClick = {
                                            if (devVersionInput.trim().isEmpty()) return@Button
                                            isUpdatingDevVersion = true
                                            FirebaseBroadcastManager.updateAppVersion(context, devVersionInput) { _, msg ->
                                                isUpdatingDevVersion = false
                                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                                refreshNotifications()
                                            }
                                        },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                                    ) {
                                        if (isUpdatingDevVersion) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = Color.Black)
                                        } else {
                                            Text("Set Update", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                        }
                                    }
                                }
                                
                                Spacer(modifier = Modifier.height(12.dp))
                                
                                Text(
                                    text = "2. BROADCAST LIVE BULLETIN MESSAGE", 
                                    fontSize = 9.sp, 
                                    fontWeight = FontWeight.Bold, 
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                
                                OutlinedTextField(
                                    value = devTitle,
                                    onValueChange = { devTitle = it },
                                    label = { Text("Bulletin Title", fontSize = 9.sp) },
                                    placeholder = { Text("e.g. Sandcrete mix ratio update", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                    textStyle = TextStyle(fontSize = 11.sp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                                    )
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = devDate,
                                    onValueChange = { devDate = it },
                                    label = { Text("Display Date", fontSize = 9.sp) },
                                    placeholder = { Text("e.g. June 2026", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                    textStyle = TextStyle(fontSize = 11.sp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                                    )
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = devContent,
                                    onValueChange = { devContent = it },
                                    label = { Text("Bulletin Description", fontSize = 9.sp) },
                                    placeholder = { Text("Type block or mix updates here...", fontSize = 10.sp) },
                                    modifier = Modifier.fillMaxWidth().height(80.dp),
                                    textStyle = TextStyle(fontSize = 11.sp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                                    )
                                )
                                
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        if (devTitle.trim().isEmpty() || devContent.trim().isEmpty()) {
                                            Toast.makeText(context, "Please enter both Title and description first.", Toast.LENGTH_SHORT).show()
                                            return@Button
                                        }
                                        isSendingDevNotification = true
                                        FirebaseBroadcastManager.publishNotification(
                                            context = context,
                                            title = devTitle.trim(),
                                            content = devContent.trim(),
                                            date = devDate.trim()
                                        ) { success, msg ->
                                            isSendingDevNotification = false
                                            if (success) {
                                                devTitle = ""
                                                devContent = ""
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                            refreshNotifications()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(38.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                                ) {
                                    if (isSendingDevNotification) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.5.dp, color = Color.White)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Send, 
                                            contentDescription = null, 
                                            modifier = Modifier.size(14.dp), 
                                            tint = Color.Black
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("PUBLISH BROADCAST LIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showRulesGuide = !showRulesGuide },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("FIREBASE RULES HELPER (1-TAP COPY)", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            }
                                            Icon(
                                                imageVector = if (showRulesGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        if (showRulesGuide) {
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = "Paste this rule in Firebase Console -> Realtime Database -> Rules:",
                                                fontSize = 9.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                lineHeight = 13.sp
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Card(
                                                modifier = Modifier.fillMaxWidth(),
                                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                            ) {
                                                Text(
                                                    text = "{\n  \"rules\": {\n    \"notifications\": {\n      \".read\": true,\n      \".write\": \"auth != null && auth.token.email_verified == true && auth.token.email == 'akinyemijoseph2947080@gmail.com'\"\n    },\n    \"app_meta\": {\n      \".read\": true,\n      \".write\": \"auth != null && auth.token.email_verified == true && auth.token.email == 'akinyemijoseph2947080@gmail.com'\"\n    }\n  }\n}",
                                                    fontSize = 9.sp,
                                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                                    modifier = Modifier.padding(8.dp),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            OutlinedButton(
                                                onClick = {
                                                    val rulesText = "{\n  \"rules\": {\n    \"users\": {\n      \"\$uid\": {\n        \".read\": \"auth != null && auth.uid == \$uid\",\n        \".write\": \"auth != null && auth.uid == \$uid\"\n      }\n    },\n    \"notifications\": {\n      \".read\": true,\n      \".write\": \"auth != null && auth.token.email_verified == true && auth.token.email == 'akinyemijoseph2947080@gmail.com'\"\n    },\n    \"app_meta\": {\n      \".read\": true,\n      \".write\": \"auth != null && auth.token.email_verified == true && auth.token.email == 'akinyemijoseph2947080@gmail.com'\"\n    }\n  }\n}"
                                                    clipboardManager.setText(AnnotatedString(rulesText))
                                                    Toast.makeText(context, "Firebase Database Rules copied to clipboard!", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("COPY RULES JSON TO CLIPBOARD", fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    )
                ) {
                    Text(text = "CLOSE CABINET", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun HandbookLine(bullet: String, text: String) {
    Row(
        modifier = Modifier.padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(text = bullet, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 6.dp), fontSize = 11.sp)
        Text(text = text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 14.sp)
    }
}
