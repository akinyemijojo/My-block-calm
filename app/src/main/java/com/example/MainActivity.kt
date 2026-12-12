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
import com.example.data.remote.AiChatRepository
import com.example.data.remote.EntitlementStatus
import com.example.data.remote.SubscriptionPlan
import com.example.data.remote.SubscriptionRepository
import com.example.ui.components.AdminSubscriptionManagerDialog
import com.example.ui.components.SingleBlockVisualizer
import com.example.ui.components.SubscriptionPaywallDialog
import com.example.ui.components.WallBlockVisualizer
import com.example.ui.components.WelcomePlansDialog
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
import com.example.utils.configureAppCheck
import com.example.utils.safeToDoubleOrNull
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(R.color.splash_background)
        configureAppCheck(this, intent)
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
                                        userEmail = user.email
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
    userEmail: String?
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val textToolbar = LocalTextToolbar.current
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val activeProj by viewModel.activeProject.collectAsStateWithLifecycle()
    val calcs by viewModel.activeProjectCalculations.collectAsStateWithLifecycle()
    val allProjects by viewModel.allProjects.collectAsStateWithLifecycle()
    val currency by viewModel.currencySymbol.collectAsStateWithLifecycle()
    val entitlement by subscriptionViewModel.entitlementStatus.collectAsStateWithLifecycle()
    val pendingAdminCount by subscriptionViewModel.pendingAdminRequestCount.collectAsStateWithLifecycle()
    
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
        bottomBar = {
            // Elegant Navigation bar with custom scale-in animated selection pills
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp,
                windowInsets = WindowInsets.navigationBars
            ) {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { viewModel.setTab(0) },
                    icon = {
                        Icon(
                            imageVector = if (currentTab == 0) Icons.Filled.Dashboard else Icons.Outlined.Dashboard,
                            contentDescription = "Dashboard"
                        )
                    },
                    label = { Text("Dashboard", fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.Black,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("nav_dashboard")
                )

                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { viewModel.setTab(1) },
                    icon = {
                        Icon(
                            imageVector = if (currentTab == 1) Icons.Filled.Calculate else Icons.Outlined.Calculate,
                            contentDescription = "Calculator"
                        )
                    },
                    label = { Text("Calculator", fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("nav_calculator")
                )

                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { viewModel.setTab(2) },
                    icon = {
                        Icon(
                            imageVector = if (currentTab == 2) Icons.Filled.Payments else Icons.Outlined.Payments,
                            contentDescription = "Estimate"
                        )
                    },
                    label = { Text("Estimate", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("nav_estimation")
                )

                NavigationBarItem(
                    selected = currentTab == 3,
                    onClick = { viewModel.setTab(3) },
                    icon = {
                        Icon(
                            imageVector = if (currentTab == 3) Icons.Filled.Share else Icons.Outlined.Share,
                            contentDescription = "Share"
                        )
                    },
                    label = { Text("Share", fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("nav_share")
                )
            }
        },
        floatingActionButton = {
            if (currentTab == 0) {
                FloatingActionButton(
                    onClick = { showFabActionDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    modifier = Modifier.testTag("fab_new_project")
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
                // Animated screen transition
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = {
                        fadeIn(animationSpec = spring()) togetherWith fadeOut(animationSpec = spring())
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
            .padding(16.dp)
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
            PresetCard(width = "4 inch", mm = "100mm size", desc = "Hurd / Light wall", modifier = Modifier.weight(1f))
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
                text = "HISTORIAL SAVED ESTIMATIONS",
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
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = Color.Black)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Create Estimate Now", color = Color.Black, fontWeight = FontWeight.Bold)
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
                    Text(
                        text = "•  ${project.wallCount} Wall(s)",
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
    onUpdateProject: ((BlockProject) -> BlockProject) -> Unit,
    onSaveProject: () -> Unit,
    onResetProject: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        
        // Project ID Title field with "New" calculation option in a horizontal Row
        var tempName by remember(project.id, project.timestamp) { mutableStateOf(project.name) }
        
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

        // Structural Wall Parameter inputs
        Text(
            text = "STRUCTURAL WALL CONFIGURATION",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = if (project.wallCount == 0) "" else project.wallCount.toString(),
                onValueChange = {
                    val v = (it.toIntOrNull() ?: 0).coerceIn(0, 100)
                    onUpdateProject { p ->
                        val currentWalls = p.getWallListScaled(v)
                        val serialized = currentWalls.joinToString("|") { w -> "${w.first},${w.second}" }
                        p.copy(wallCount = v, wallDimensionsText = serialized)
                    }
                },
                label = { Text("No. of Walls") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            )

            if (project.wallCount <= 1) {
                OutlinedTextField(
                    value = if (project.wallLengthM == 0.0) "" else project.wallLengthM.toString(),
                    onValueChange = {
                        val v = it.safeToDoubleOrNull() ?: 0.0
                        onUpdateProject { p -> p.copy(wallLengthM = v) }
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
                        onUpdateProject { p -> p.copy(wallHeightM = v) }
                    },
                    label = { Text("Height H (m)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    placeholder = { Text("3.0") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp)
                )
            }
        }

        Text(
            text = "INDIVIDUAL WALL SPECIFICATIONS (METER & OPENINGS)",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
        )
        val wallsSpec = project.getParsedWalls(project.wallCount)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                wallsSpec.forEachIndexed { idx, wall ->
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
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "${idx + 1}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.Black
                                        )
                                    }
                                }
                                Text(
                                    text = "Wall ${idx + 1}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            
                            Text(
                                text = "L: ${wall.length}m | H: ${wall.height}m | Doors: ${wall.doorCount} | Windows: ${wall.windowCount}",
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
                                    val updatedList = wallsSpec.toMutableList()
                                    updatedList[idx] = wall.copy(length = v)
                                    val serialized = updatedList.joinToString("|") { "${it.length},${it.height},${it.doorCount},${it.windowCount}" }
                                    onUpdateProject { p -> 
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            wallLengthM = if (idx == 0) v else p.wallLengthM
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
                                    val updatedList = wallsSpec.toMutableList()
                                    updatedList[idx] = wall.copy(height = v)
                                    val serialized = updatedList.joinToString("|") { "${it.length},${it.height},${it.doorCount},${it.windowCount}" }
                                    onUpdateProject { p -> 
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            wallHeightM = if (idx == 0) v else p.wallHeightM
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

                        // Openings edit inputs
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = if (wall.doorCount == 0) "0" else wall.doorCount.toString(),
                                onValueChange = { valStr ->
                                    val v = (valStr.toIntOrNull() ?: 0).coerceIn(0, 10)
                                    val updatedList = wallsSpec.toMutableList()
                                    updatedList[idx] = wall.copy(doorCount = v)
                                    val serialized = updatedList.joinToString("|") { "${it.length},${it.height},${it.doorCount},${it.windowCount}" }
                                    onUpdateProject { p -> 
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            doorCount = if (idx == 0) v else p.doorCount
                                        ) 
                                    }
                                },
                                label = { Text("Doors Count", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )

                            OutlinedTextField(
                                value = if (wall.windowCount == 0) "0" else wall.windowCount.toString(),
                                onValueChange = { valStr ->
                                    val v = (valStr.toIntOrNull() ?: 0).coerceIn(0, 10)
                                    val updatedList = wallsSpec.toMutableList()
                                    updatedList[idx] = wall.copy(windowCount = v)
                                    val serialized = updatedList.joinToString("|") { "${it.length},${it.height},${it.doorCount},${it.windowCount}" }
                                    onUpdateProject { p -> 
                                        p.copy(
                                            wallDimensionsText = serialized,
                                            windowCount = if (idx == 0) v else p.windowCount
                                        ) 
                                    }
                                },
                                label = { Text("Windows Count", fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(6.dp)
                            )
                        }
                    }
                }
            }
        }

        // Structural Openings Layout values (Windows & Doors layout parameters)
        Text(
            text = "STANDARD OPENINGS DIMENSIONS (DOORS / WINDOWS)",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = if (project.doorWidthM == 0.0) "" else project.doorWidthM.toString(),
                onValueChange = {
                    val v = it.safeToDoubleOrNull() ?: 0.0
                    onUpdateProject { p -> p.copy(doorWidthM = v) }
                },
                label = { Text("Standard Door Width(m)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            )

            OutlinedTextField(
                value = if (project.doorHeightM == 0.0) "" else project.doorHeightM.toString(),
                onValueChange = {
                    val v = it.safeToDoubleOrNull() ?: 0.0
                    onUpdateProject { p -> p.copy(doorHeightM = v) }
                },
                label = { Text("Standard Door Height(m)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = if (project.windowWidthM == 0.0) "" else project.windowWidthM.toString(),
                onValueChange = {
                    val v = it.safeToDoubleOrNull() ?: 0.0
                    onUpdateProject { p -> p.copy(windowWidthM = v) }
                },
                label = { Text("Standard Window Width(m)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            )

            OutlinedTextField(
                value = if (project.windowHeightM == 0.0) "" else project.windowHeightM.toString(),
                onValueChange = {
                    val v = it.safeToDoubleOrNull() ?: 0.0
                    onUpdateProject { p -> p.copy(windowHeightM = v) }
                },
                label = { Text("Standard Window Height(m)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp)
            )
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
                    value = project.wastageFactorPercent.toFloat(),
                    onValueChange = {
                        onUpdateProject { p -> p.copy(wastageFactorPercent = it.toDouble()) }
                    },
                    valueRange = 0f..25f,
                    steps = 5,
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
                        text = "TOTAL ESTIMATED BLOCKS REQUIRED",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "${calculations.finalBlockCount}",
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
                    Text(
                        text = String.format("%.2f m²", calculations.netWallAreaM2),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Submit Save Floating Button inside calculator screen
        Button(
            onClick = onSaveProject,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_project_button"),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
        ) {
            Icon(
                imageVector = Icons.Default.Save,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "SAVE CALCULATION TO PROJECTS",
                color = Color.Black,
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
            contentColor = if (selected) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.height(44.dp),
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
    onUpdateProject: ((BlockProject) -> BlockProject) -> Unit,
    onSaveAndFinish: () -> Unit,
    onSaveAndShare: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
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
                        Text(
                            text = formatCurrency(calculations.totalBoqCost, currency),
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

        // Adjustable Materials Price Matrix
        Text(
            text = "EDIT UNIT SELLING RATES (₦ NAIRA)",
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
                    value = if (project.pricePerBlockNaira == 0.0) "" else project.pricePerBlockNaira.toInt().toString(),
                    onValueChange = {
                        val v = it.safeToDoubleOrNull() ?: 0.0
                        onUpdateProject { p -> p.copy(pricePerBlockNaira = v) }
                    },
                    label = { Text("Price per Individual Block (₦)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    leadingIcon = { Text("₦ ", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp)) }
                )
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = if (project.transportationCostNaira == 0.0) "" else project.transportationCostNaira.toInt().toString(),
                        onValueChange = {
                            val v = it.safeToDoubleOrNull() ?: 0.0
                            onUpdateProject { p -> p.copy(transportationCostNaira = v) }
                        },
                        label = { Text("Logistics & Transport (₦)", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
            val extraBlocksCount = (calculations.finalBlockCount - calculations.rawBlockCount.toInt()).coerceAtLeast(0)
            
            BoqBreakdownItem(
                title = "Total Concrete hollow blocks required",
                qty = "${calculations.finalBlockCount} blocks",
                rate = "${formatCurrency(project.pricePerBlockNaira, currency)} each",
                total = formatCurrency(calculations.blockCost, currency),
                icon = Icons.Default.Grid4x4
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

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = onSaveAndFinish,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_estimation_finish"),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
        ) {
            Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = Color.Black)
            Spacer(modifier = Modifier.width(8.dp))
            Text("SAVE ESTIMATION & ARCHIVE PROJECT", color = Color.Black, fontWeight = FontWeight.Bold)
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
    icon: ImageVector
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
    val selectedIds by viewModel.selectedShares.collectAsStateWithLifecycle()

    // Aggregate values for all currently selected projects to export as combined report
    val selectedProjects = allProjects.filter { selectedIds.contains(it.id) }
    
    var totalBlocksCombined = 0
    var totalCostCombined = 0.0
    var totalNetAreaCombined = 0.0
    var totalCementBags = 0
    var totalSandTons = 0.0

    selectedProjects.forEach { proj ->
        val metrics = viewModel.calculateProjectMetrics(proj)
        totalBlocksCombined += metrics.finalBlockCount
        totalCostCombined += metrics.totalBoqCost
        totalNetAreaCombined += metrics.netWallAreaM2
        totalCementBags += metrics.cementBagsCount
        totalSandTons += metrics.sandTonnes
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // High Contrast Exporter card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "COMBINED PROJECT MASONRY EXPORT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Choose which saved structures you want to aggregate. Generate a clean social media statement for WhatsApp details or Email quotes instantly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
                
                // Select All toggle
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
                        modifier = Modifier.testTag("select_all_share_toggle")
                    ) {
                        Text(
                            text = if (selectedIds.size == allProjects.size) "Deselect All" else "Select All",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // List of history checkable rows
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
                                Text(
                                    text = "${project.wallLengthM}m × ${project.wallHeightM}m • ${project.blockWidthInches.toInt()}\" Blocks",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Aggregate BOQ statement
        if (selectedProjects.isNotEmpty()) {
            Text(
                text = "COMBINED REPORT SUMMARY STATEMENT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Aggregated Estimates Quote",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Divider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                    
                    SummaryLineMetric(label = "Aggregate Net Wall Area:", value = String.format("%.2f m²", totalNetAreaCombined))
                    SummaryLineMetric(label = "Combined Hollow Blocks Qty:", value = "$totalBlocksCombined pcs")
                    val totalTransportCost = selectedProjects.sumOf { it.transportationCostNaira }
                    SummaryLineMetric(label = "Combined Logistics Fees:", value = formatCurrency(totalTransportCost, currency))
                    
                    Divider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "Combined Grand Total Invoice:", fontWeight = FontWeight.Black)
                        Text(
                            text = formatCurrency(totalCostCombined, currency),
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Quick Social Shortcuts & Intent Exporters
            Text(
                text = "QUICK SOCIAL EXPORT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            val reportText = buildShareableTextReport(
                selectedProjects,
                totalBlocksCombined,
                0,
                0.0,
                totalCostCombined,
                currency
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // WhatsApp button
                Button(
                    onClick = { shareToWhatsApp(context, reportText) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Text("WhatsApp", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                }

                // Instagram button
                Button(
                    onClick = { shareToInstagram(context, reportText) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Text("Instagram", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                }

                // X (Twitter) Button
                Button(
                    onClick = { shareToX(context, reportText) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DA1F2)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Text("X (Twitter)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                }
            }

            // Export Statement Action
            Button(
                onClick = {
                    shareTextIntent(context, reportText)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("share_summary_report"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(imageVector = Icons.Default.Share, contentDescription = null, tint = Color.Black)
                Spacer(modifier = Modifier.width(8.dp))
                Text("SHARE REPORT TO OTHER CHANNELS", color = Color.Black, fontWeight = FontWeight.Bold)
            }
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

private fun buildShareableTextReport(
    projects: List<BlockProject>,
    totalBlocks: Int,
    cementBags: Int,
    sandTonnes: Double,
    totalBoq: Double,
    currencySymbol: String
): String {
    val totalLogistics = projects.sumOf { it.transportationCostNaira }
    var totalNetArea = 0.0
    val sb = java.lang.StringBuilder()
    sb.append("🚧 *CIVIL & CONSTRUCTION SANDCRETE BLOCK ESTIMATES REPORT* 🚧\n")
    sb.append("=========================================\n\n")
    sb.append("*Selected Project Estimates Count:* ${projects.size}\n\n")
    
    projects.forEachIndexed { idx, p ->
        val walls = p.getParsedWalls(p.wallCount)
        val grossArea = walls.sumOf { it.length * it.height }
        val openingsArea = walls.sumOf { w ->
            (w.doorCount * p.doorHeightM * p.doorWidthM) + (w.windowCount * p.windowHeightM * p.windowWidthM)
        }
        val netArea = (grossArea - openingsArea).coerceAtLeast(0.0)
        totalNetArea += netArea
        val totalDoors = walls.sumOf { it.doorCount }
        val totalWindows = walls.sumOf { it.windowCount }
        val totalWallLength = walls.sumOf { it.length }
        val avgHeight = if (walls.isNotEmpty()) walls.map { it.height }.average() else p.wallHeightM
        val unitPrice = p.pricePerBlockNaira
        val wastage = p.wastageFactorPercent
        val logistics = p.transportationCostNaira
        
        sb.append("${idx + 1}. *${p.name.uppercase()}*\n")
        sb.append("   • Walls: ${walls.size} wall(s) • Total Length: ${String.format(Locale.US, "%.1f", totalWallLength)}m × ${String.format(Locale.US, "%.1f", avgHeight)}m H\n")
        sb.append("   • Net Wall Surface Area: ${String.format(Locale.US, "%.2f", netArea)} m²\n")
        sb.append("   • Block Specification: ${String.format(Locale.US, "%.1f", p.blockWidthInches)}\" Sandcrete Hollow Block\n")
        sb.append("   • Cost per Individual Block: ${formatCurrency(unitPrice, currencySymbol)}\n")
        sb.append("   • Wastage Factor Buffer: ${wastage.toInt()}%\n")
        sb.append("   • Logistics / Delivery Fee: ${formatCurrency(logistics, currencySymbol)}\n")
        sb.append("   • Openings: $totalDoors Door(s) (${p.doorWidthM}m×${p.doorHeightM}m), $totalWindows Window(s)\n\n")
    }

    sb.append("-----------------------------------------\n")
    sb.append("📊 *AGGREGATE MATERIALS & LOGISTICS QUOTE:*\n")
    sb.append("-----------------------------------------\n")
    sb.append("• *Total Net Wall Surface Area:* ${String.format(Locale.US, "%.2f", totalNetArea)} m²\n")
    sb.append("• *Total Sandcrete Hollow Blocks:* $totalBlocks pcs\n")
    sb.append("• *Total Logistics & Delivery Fees:* ${formatCurrency(totalLogistics, currencySymbol)}\n")
    sb.append("-----------------------------------------\n")
    sb.append("💰 *GRAND TOTAL ESTIMATE:* ${formatCurrency(totalBoq, currencySymbol)}\n")
    sb.append("_(Formula: [Price/Block × Blocks] + Logistics + Wastage)_\n\n")
    sb.append("_Generated instantly via Block Master Professional Mobile App_ 📱")
    return sb.toString()
}

private fun shareToWhatsApp(context: Context, text: String) {
    try {
        val escapedText = java.net.URLEncoder.encode(text, "UTF-8")
        val webUri = android.net.Uri.parse("https://api.whatsapp.com/send?text=$escapedText")
        
        // Try native package intent first
        val waIntent = Intent(Intent.ACTION_VIEW).apply {
            data = webUri
            `package` = "com.whatsapp"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(waIntent)
        } catch (e: Exception) {
            // Try WhatsApp Business package
            val waBusinessIntent = Intent(Intent.ACTION_VIEW).apply {
                data = webUri
                `package` = "com.whatsapp.w4b"
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(waBusinessIntent)
            } catch (ex: Exception) {
                // Try opening standard browser
                val browserIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            }
        }
    } catch (e: Exception) {
        shareTextIntent(context, text)
    }
}

private fun shareToX(context: Context, text: String) {
    try {
        val escapedText = java.net.URLEncoder.encode(text, "UTF-8")
        val webUri = android.net.Uri.parse("https://twitter.com/intent/tweet?text=$escapedText")
        
        val xIntent = Intent(Intent.ACTION_VIEW).apply {
            data = webUri
            `package` = "com.twitter.android"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(xIntent)
        } catch (e: Exception) {
            val browserIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
        }
    } catch (e: Exception) {
        shareTextIntent(context, text)
    }
}

private fun shareToInstagram(context: Context, text: String) {
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("Masonry Report", text)
        clipboard.setPrimaryClip(clip)
        
        Toast.makeText(context, "Masonry Quote copied! Opening Instagram...", Toast.LENGTH_SHORT).show()

        val pm = context.packageManager
        val igIntent = pm.getLaunchIntentForPackage("com.instagram.android") 
            ?: pm.getLaunchIntentForPackage("com.instagram.lite")
            
        if (igIntent != null) {
            igIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(igIntent)
        } else {
            Toast.makeText(context, "Instagram app not found. Opening standard share...", Toast.LENGTH_LONG).show()
            shareTextIntent(context, text)
        }
    } catch (e: Exception) {
        shareTextIntent(context, text)
    }
}

private fun shareTextIntent(context: Context, text: String) {
    val intent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, text)
        type = "text/plain"
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(intent, "Share Masonry Quote Report")
    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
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
                                        isSettingsAdmin -> "Tap to configure OPay & verify Pro users"
                                        entitlement.isProActive -> "Unlimited 3D Plan Sync, Live AI & Projects"
                                        else -> "₦500/wk • ₦1,500/mo • ₦15,000/yr via Bank Transfer"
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

                // Dark Mode toggle (Clean title "Dark Mode" as requested)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.BrightnessMedium, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(text = "Dark Mode", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    Switch(
                        checked = isDark,
                        onCheckedChange = { viewModel.toggleDarkMode() },
                        colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.testTag("dark_mode_switch")
                    )
                }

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
                                text = "Build Version: v2.1.2026 Pro",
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
                        onClick = { shareToWhatsApp(context, appShareText) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("WhatsApp", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    // Instagram Share App
                    Button(
                        onClick = { shareToInstagram(context, appShareText) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("Instagram", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    // X Twitter Share App
                    Button(
                        onClick = { shareToX(context, appShareText) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1DA1F2)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("X (Twitter)", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Generic General Share System Button
                OutlinedButton(
                    onClick = { shareTextIntent(context, appShareText) },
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(text = "CLOSE SETTINGS", color = Color.Black, fontWeight = FontWeight.Bold)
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("DONE READING", color = Color.Black, fontWeight = FontWeight.Bold)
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
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = notification["title"] ?: "",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = notification["date"] ?: "",
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = notification["content"] ?: "",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val currentVersion = "v2.1.2026 Pro"
                        if (latestVersionCode == currentVersion || latestVersionCode == "Checking...") {
                            Toast.makeText(context, "Your app is fully up-to-date with LASUSTECH servers!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "New Update Available! Please pull $latestVersionCode from developer channel.", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(38.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color.Black)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("CHECK FOR UPDATES", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.Black)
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
                                                    text = "{\n  \"rules\": {\n    \".read\": true,\n    \".write\": true\n  }\n}",
                                                    fontSize = 10.sp,
                                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                                    modifier = Modifier.padding(8.dp),
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(6.dp))
                                            OutlinedButton(
                                                onClick = {
                                                    val rulesText = "{\n  \"rules\": {\n    \".read\": true,\n    \".write\": true\n  }\n}"
                                                    clipboardManager.setText(AnnotatedString(rulesText))
                                                    Toast.makeText(context, "Firebase Database Rules copied to clipboard!", Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier.fillMaxWidth().height(32.dp),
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
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text(text = "CLOSE CABINET", color = Color.Black, fontWeight = FontWeight.Bold)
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
