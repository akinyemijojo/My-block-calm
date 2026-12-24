package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.viewmodel.BlockViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private data class GlassNavItem(
    val index: Int,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val isBoldLabel: Boolean = false
)

private val glassNavItems = listOf(
    GlassNavItem(0, "Dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    GlassNavItem(1, "Calculator", Icons.Filled.Calculate, Icons.Outlined.Calculate, "nav_calculator"),
    GlassNavItem(2, "Estimate", Icons.Filled.Payments, Icons.Outlined.Payments, "nav_estimation", isBoldLabel = true),
    GlassNavItem(3, "Share", Icons.Filled.Share, Icons.Outlined.Share, "nav_share")
)

/**
 * Floating iPhone WhatsApp-style liquid-glass 4-tab navigation bar.
 * Includes spring-sliding active capsule, liquid stretch during transitions,
 * diagonal specular sheen sweep, bar pulse, icon pop, and press-and-drag scrubbing.
 * Intentionally omits haptics.
 */
@Composable
fun LiquidGlassBottomBar(
    currentTab: Int,
    onSelectTab: (Int) -> Unit,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(currentTab.toFloat()) }
    var innerWidthPx by remember { mutableFloatStateOf(1f) }

    val targetPos = if (isDragging) dragFraction.coerceIn(0f, 3f) else currentTab.toFloat()
    val indicatorPos by animateFloatAsState(
        targetValue = targetPos,
        animationSpec = if (isDragging) {
            spring(stiffness = 900f, dampingRatio = 0.85f)
        } else {
            spring(stiffness = 380f, dampingRatio = 0.68f)
        },
        label = "glassIndicatorPos"
    )

    // Liquid stretch + sheen sweep + gentle bar pulse on tab change
    val stretchAnim = remember { Animatable(0f) }
    val sheenAnim = remember { Animatable(0f) }
    val barPulseAnim = remember { Animatable(1f) }
    var lastTab by remember { mutableStateOf(currentTab) }

    LaunchedEffect(currentTab) {
        if (currentTab != lastTab) {
            lastTab = currentTab
            launch {
                stretchAnim.snapTo(1f)
                stretchAnim.animateTo(0f, animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing))
            }
            launch {
                sheenAnim.snapTo(0f)
                sheenAnim.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing))
            }
            launch {
                barPulseAnim.snapTo(0.985f)
                barPulseAnim.animateTo(1f, animationSpec = spring(stiffness = 420f, dampingRatio = 0.52f))
            }
        }
    }

    val velocityStretch = (abs(indicatorPos - targetPos) * 0.22f).coerceAtMost(0.20f)
    val stretchFactor = maxOf(stretchAnim.value * 0.14f, velocityStretch, if (isDragging) 0.10f else 0f)

    val glassTop = if (isDark) Color(0xCC1E293B) else Color(0xD9FFFFFF)
    val glassBottom = if (isDark) Color(0xBA0F172A) else Color(0xC2F1F5F9)
    val outerBorderBrush = Brush.verticalGradient(
        colors = if (isDark) {
            listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.16f))
        } else {
            listOf(Color.White.copy(alpha = 0.95f), Color(0xFF94A3B8).copy(alpha = 0.28f), Color.White.copy(alpha = 0.70f))
        }
    )
    val innerRimColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.75f)
    val pillShape = RoundedCornerShape(34.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .height(66.dp)
                .graphicsLayer {
                    scaleX = barPulseAnim.value
                    scaleY = barPulseAnim.value
                }
                .shadow(
                    elevation = if (isDark) 20.dp else 14.dp,
                    shape = pillShape,
                    ambientColor = primary.copy(alpha = 0.28f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.22f)
                )
                .clip(pillShape)
                .background(Brush.verticalGradient(listOf(glassTop, glassBottom)))
                .border(BorderStroke(1.2.dp, outerBorderBrush), pillShape)
                .drawBehind {
                    // Subtle top specular highlight band like iPhone liquid glass
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isDark) 0.15f else 0.62f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.42f
                        )
                    )
                    // Travelling diagonal sheen sweep on tab switch
                    val p = sheenAnim.value
                    if (p > 0.01f && p < 0.99f) {
                        val sheenX = -size.width * 0.35f + (size.width * 1.7f * p)
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = if (isDark) 0.22f else 0.55f),
                                    Color.Transparent
                                ),
                                start = Offset(sheenX - 70f, 0f),
                                end = Offset(sheenX + 70f, size.height)
                            )
                        )
                    }
                }
                .padding(5.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { innerWidthPx = it.width.coerceAtLeast(1).toFloat() }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                val slotW = innerWidthPx / 4f
                                dragFraction = ((offset.x / slotW) - 0.5f).coerceIn(0f, 3f)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val slotW = innerWidthPx / 4f
                                dragFraction = ((change.position.x / slotW) - 0.5f).coerceIn(0f, 3f)
                            },
                            onDragEnd = {
                                val target = dragFraction.roundToInt().coerceIn(0, 3)
                                isDragging = false
                                scope.launch {
                                    stretchAnim.snapTo(0.85f)
                                    stretchAnim.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
                                }
                                onSelectTab(target)
                            },
                            onDragCancel = {
                                isDragging = false
                            }
                        )
                    }
            ) {
                val slotWidthDp = maxWidth / 4f
                val slotWidthPx = with(density) { slotWidthDp.toPx() }
                val indicatorHeightDp = maxHeight

                // Sliding liquid-glass active capsule
                Box(
                    modifier = Modifier
                        .width(slotWidthDp)
                        .height(indicatorHeightDp)
                        .offset { IntOffset((indicatorPos * slotWidthPx).roundToInt(), 0) }
                        .graphicsLayer {
                            scaleX = 1f + stretchFactor
                            scaleY = 1f - (stretchFactor * 0.35f)
                            transformOrigin = TransformOrigin.Center
                        }
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    primary.copy(alpha = if (isDark) 0.94f else 0.96f),
                                    primary.copy(alpha = if (isDark) 0.78f else 0.86f)
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.52f),
                                    Color.White.copy(alpha = 0.14f)
                                )
                            ),
                            shape = RoundedCornerShape(28.dp)
                        )
                        .drawBehind {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.24f),
                                        Color.Transparent
                                    ),
                                    startY = 0f,
                                    endY = size.height * 0.52f
                                )
                            )
                        }
                )

                // Crisp inner glass rim outline
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(0.6.dp, innerRimColor, RoundedCornerShape(29.dp))
                )

                // Tab buttons
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activeVisualIdx = if (isDragging) dragFraction.roundToInt().coerceIn(0, 3) else currentTab
                    glassNavItems.forEach { item ->
                        val selected = activeVisualIdx == item.index
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 1.0f,
                            animationSpec = spring(stiffness = 500f, dampingRatio = 0.52f),
                            label = "navIconPop_${item.index}"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = when {
                                selected -> Color.White
                                isDark -> Color(0xFFCBD5E1)
                                else -> Color(0xFF334155)
                            },
                            animationSpec = tween(180),
                            label = "navColor_${item.index}"
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelectTab(item.index) }
                                )
                                .testTag(item.testTag),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = contentColor,
                                    modifier = Modifier
                                        .size(21.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.label,
                                    color = contentColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (selected || item.isBoldLabel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Floating bottom-left frosted-glass Undo/Redo pill for the Calculator screen.
 * Shows short human-readable labels describing what will be undone or redone.
 */
@Composable
fun FloatingUndoRedoPill(
    undoLabel: String?,
    redoLabel: String?,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val visible = undoLabel != null || redoLabel != null
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { it / 2 } + scaleIn(tween(200), initialScale = 0.92f),
        exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { it / 2 } + scaleOut(tween(160), targetScale = 0.92f),
        modifier = modifier
    ) {
        val pillShape = RoundedCornerShape(26.dp)
        val bgColor = if (isDark) Color(0xD91E293B) else Color(0xE8FFFFFF)
        val borderBrush = Brush.verticalGradient(
            if (isDark) {
                listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.10f))
            } else {
                listOf(Color.White, Color(0xFF94A3B8).copy(alpha = 0.35f))
            }
        )
        val primary = MaterialTheme.colorScheme.primary
        val activeText = if (isDark) Color.White else Color(0xFF0F172A)
        val disabledTint = if (isDark) Color(0xFF64748B) else Color(0xFF94A3B8)

        Row(
            modifier = Modifier
                .shadow(
                    elevation = if (isDark) 14.dp else 10.dp,
                    shape = pillShape,
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.55f else 0.18f)
                )
                .clip(pillShape)
                .background(bgColor)
                .border(BorderStroke(1.dp, borderBrush), pillShape)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (undoLabel != null) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .clickable(onClick = onUndo)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("floating_undo_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Undo $undoLabel",
                        tint = primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Undo · $undoLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = activeText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 132.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp)
                        .alpha(0.5f),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "Nothing to undo",
                        tint = disabledTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (undoLabel != null && redoLabel != null) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(if (isDark) Color.White.copy(alpha = 0.14f) else Color(0xFFCBD5E1))
                )
            }

            if (redoLabel != null) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .clickable(onClick = onRedo)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("floating_redo_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = "Redo $redoLabel",
                        tint = primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Redo · $redoLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = activeText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 132.dp)
                    )
                }
            }
        }
    }
}

/**
 * Floating non-blocking connectivity & cloud auto-sync status pill.
 */
@Composable
fun SyncStatusPill(
    state: BlockViewModel.SyncBannerState,
    message: String,
    modifier: Modifier = Modifier
) {
    val visible = state != BlockViewModel.SyncBannerState.HIDDEN
    val infiniteTransition = rememberInfiniteTransition(label = "syncPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "syncDotAlpha"
    )

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it },
        exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it },
        modifier = modifier
    ) {
        val (bgColor, accentColor, icon) = when (state) {
            BlockViewModel.SyncBannerState.OFFLINE -> Triple(Color(0xEE78350F), Color(0xFFFBBF24), Icons.Default.CloudOff)
            BlockViewModel.SyncBannerState.SYNCING -> Triple(Color(0xEE1E3A8A), Color(0xFF60A5FA), null)
            BlockViewModel.SyncBannerState.SYNCED -> Triple(Color(0xEE064E3B), Color(0xFF34D399), Icons.Default.CloudDone)
            BlockViewModel.SyncBannerState.HIDDEN -> Triple(Color.Transparent, Color.Transparent, null)
        }
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
            shadowElevation = 8.dp,
            modifier = Modifier.testTag("sync_status_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state == BlockViewModel.SyncBannerState.SYNCING) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .alpha(pulseAlpha)
                            .background(accentColor, CircleShape)
                    )
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Text(
                    text = message,
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Upgraded Settings Appearance toggle card displaying moon/sun badge, sliding pill switch,
 * and dynamic "Dark Mode" / "Light Mode" label matching the active theme.
 */
@Composable
fun SettingsAppearanceToggleCard(
    isDark: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val containerColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    } else {
        Color(0xFFF1F5F9)
    }
    val borderColor = if (isDark) {
        primary.copy(alpha = 0.35f)
    } else {
        Color(0xFFCBD5E1)
    }
    val badgeBg by animateColorAsState(
        targetValue = if (isDark) Color(0xFF1E3A8A).copy(alpha = 0.45f) else Color(0xFFFEF3C7),
        animationSpec = tween(260),
        label = "themeBadgeBg"
    )
    val badgeTint by animateColorAsState(
        targetValue = if (isDark) Color(0xFF93C5FD) else Color(0xFFD97706),
        animationSpec = tween(260),
        label = "themeBadgeTint"
    )
    val trackColor by animateColorAsState(
        targetValue = if (isDark) primary else Color(0xFFCBD5E1),
        animationSpec = tween(240),
        label = "themeTrackColor"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (isDark) 24.dp else 2.dp,
        animationSpec = spring(stiffness = 460f, dampingRatio = 0.72f),
        label = "themeThumbOffset"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .semantics { role = Role.Switch }
            .testTag("dark_mode_switch"),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDark) Icons.Default.DarkMode else Icons.Default.LightMode,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = if (isDark) "Dark Mode" else "Light Mode",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isDark) "Tap to switch to Light Mode" else "Tap to switch to Dark Mode",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Custom animated sliding pill switch
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(trackColor),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .offset(x = thumbOffset)
                        .size(26.dp)
                        .shadow(2.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDark) Icons.Default.DarkMode else Icons.Default.LightMode,
                        contentDescription = null,
                        tint = if (isDark) primary else Color(0xFFD97706),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AnimatedIntCountText(
    targetValue: Int,
    formatter: (Int) -> String = { it.toString() },
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    modifier: Modifier = Modifier
) {
    val animated by animateIntAsState(
        targetValue = targetValue,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "intCount"
    )
    Text(
        text = formatter(animated),
        style = style,
        color = color,
        fontWeight = fontWeight,
        fontSize = fontSize,
        modifier = modifier
    )
}

@Composable
fun AnimatedDoubleCountText(
    targetValue: Double,
    formatter: (Double) -> String,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null,
    modifier: Modifier = Modifier
) {
    val animated by animateFloatAsState(
        targetValue = targetValue.toFloat(),
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "doubleCount"
    )
    Text(
        text = formatter(animated.toDouble()),
        style = style,
        color = color,
        fontWeight = fontWeight,
        fontSize = fontSize,
        textAlign = textAlign,
        modifier = modifier
    )
}
