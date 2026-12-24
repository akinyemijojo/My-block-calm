package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.utils.DesignCodeCatalog
import com.example.utils.DesignCodeSpec
import com.example.utils.EngineeringOptions
import com.example.utils.LintelMetrics
import com.example.utils.LayingMortarMetrics
import com.example.utils.PlasteringMetrics
import com.example.utils.RuleCheckItem
import com.example.utils.RuleCheckLevel
import com.example.utils.RuleCheckSummary
import java.util.Locale

private val StatusPassColor = Color(0xFF16A34A)
private val StatusWarnColor = Color(0xFFD97706)
private val StatusFailColor = Color(0xFFDC2626)

@Composable
fun DesignCodeSelectorCard(
    selectedCodeId: String,
    onSelectCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeCode = remember(selectedCodeId) { DesignCodeCatalog.byId(selectedCodeId) }
    var showPicker by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "DESIGN CODE",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Sets mortar joint thickness, slenderness & lintel rules",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("design_code_selector_button")
                    .clickable { showPicker = true },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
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
                            text = activeCode.shortLabel,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeCode.label,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = "Choose design code",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CodeSpecBadge(
                    label = "JOINT",
                    value = String.format(Locale.US, "%.1f mm", activeCode.mortarJointMm),
                    modifier = Modifier.weight(1f)
                )
                CodeSpecBadge(
                    label = "MAX h/t",
                    value = "${activeCode.slenderMax.toInt()}",
                    modifier = Modifier.weight(1f)
                )
                CodeSpecBadge(
                    label = "BEARING",
                    value = "${activeCode.lintelBearingMm.toInt()} mm",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showPicker) {
        DesignCodePickerDialog(
            selectedCodeId = activeCode.id,
            onDismiss = { showPicker = false },
            onPick = { code ->
                onSelectCode(code.id)
                showPicker = false
            }
        )
    }
}

@Composable
private fun CodeSpecBadge(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun DesignCodePickerDialog(
    selectedCodeId: String,
    onDismiss: () -> Unit,
    onPick: (DesignCodeSpec) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select Design Code",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close design code picker"
                        )
                    }
                }
                Text(
                    text = "Core block formula stays identical; joint thickness & engineering checks follow the selected code.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(DesignCodeCatalog.ALL, key = { it.id }) { spec ->
                        val isSelected = spec.id == selectedCodeId
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .testTag("design_code_option_${spec.id.lowercase(Locale.US)}")
                                .clickable { onPick(spec) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = spec.shortLabel,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = spec.label,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "Joint: %.1fmm · Max h/t: %d · Bearing: %dmm · %s",
                                            spec.mortarJointMm,
                                            spec.slenderMax.toInt(),
                                            spec.lintelBearingMm.toInt(),
                                            spec.lintelMixLabel
                                        ),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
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

@Composable
fun OptionalSiteAddonsCard(
    options: EngineeringOptions,
    layingMortar: LayingMortarMetrics,
    plastering: PlasteringMetrics,
    lintels: LintelMetrics,
    onToggleMortar: (Boolean) -> Unit,
    onTogglePlastering: (Boolean) -> Unit,
    onToggleLintels: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "OPTIONAL SITE ADD-ONS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Keep core block count clean — enable only the extras you need on site",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
            )

            AddonToggleRow(
                title = "Laying Mortar (1:6 Mix)",
                subtitle = "Bedding & vertical joints for calculated walls",
                checked = options.includeLayingMortar,
                onCheckedChange = onToggleMortar,
                testTag = "toggle_laying_mortar"
            ) {
                AddonResultStrip(
                    items = listOf(
                        "Wet Vol" to String.format(Locale.US, "%.2f m³", layingMortar.wetVolM3),
                        "Cement" to "${layingMortar.cementBags} bags",
                        "Sharp Sand" to String.format(Locale.US, "%.2f t", layingMortar.sandTonnes)
                    )
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f)
            )

            AddonToggleRow(
                title = "Plastering / Rendering (1:4 Both Sides)",
                subtitle = "12.5mm plaster coat on interior + exterior faces",
                checked = options.includePlastering,
                onCheckedChange = onTogglePlastering,
                testTag = "toggle_plastering"
            ) {
                AddonResultStrip(
                    items = listOf(
                        "Area (2×)" to String.format(Locale.US, "%.1f m²", plastering.areaM2),
                        "Cement" to "${plastering.cementBags} bags",
                        "Sharp Sand" to String.format(Locale.US, "%.2f t", plastering.sandTonnes)
                    )
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f)
            )

            AddonToggleRow(
                title = "RC Lintels (${lintels.mixLabel})",
                subtitle = "${lintels.openingCount} opening(s) · ${lintels.depthMm.toInt()}mm deep · ${lintels.bearingMm.toInt()}mm bearing each side",
                checked = options.includeLintels,
                onCheckedChange = onToggleLintels,
                testTag = "toggle_lintels"
            ) {
                if (lintels.openingCount == 0) {
                    Text(
                        text = "Add doors or windows on any wall to compute RC lintel materials.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AddonResultStrip(
                            items = listOf(
                                "Total Len" to String.format(Locale.US, "%.2f m", lintels.totalLengthM),
                                "Cement" to "${lintels.cementBags} bags",
                                "Sand" to String.format(Locale.US, "%.2f t", lintels.sandTonnes)
                            )
                        )
                        AddonResultStrip(
                            items = listOf(
                                "Granite" to String.format(Locale.US, "%.2f t", lintels.graniteTonnes),
                                "Y12 Rebar" to String.format(Locale.US, "%.1f m", lintels.rebarY12LengthM),
                                "Concrete" to String.format(Locale.US, "%.2f m³", lintels.concreteVolM3)
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddonToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onCheckedChange(!checked) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
        AnimatedVisibility(visible = checked) {
            Box(modifier = Modifier.padding(top = 6.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun AddonResultStrip(items: List<Pair<String, String>>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (label, value) ->
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(
                        text = label,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = value,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun EngineeringRuleCheckCard(
    designCodeShort: String,
    summary: RuleCheckSummary,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(true) }
    val statusColor = when (summary.status) {
        RuleCheckLevel.PASS -> StatusPassColor
        RuleCheckLevel.WARN -> StatusWarnColor
        RuleCheckLevel.FAIL -> StatusFailColor
    }
    val statusLabel = when (summary.status) {
        RuleCheckLevel.PASS -> "PASS"
        RuleCheckLevel.WARN -> "CHECK"
        RuleCheckLevel.FAIL -> "FAIL"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 20.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("engineering_rule_check_header")
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ENGINEERING RULE CHECK",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "$designCodeShort · ${summary.passedCount} pass, ${summary.warnCount} warn, ${summary.failCount} fail",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = statusLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse rule checks" else "Expand rule checks",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    summary.checks.forEach { item ->
                        RuleCheckRow(item = item)
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleCheckRow(item: RuleCheckItem) {
    val accent = when (item.level) {
        RuleCheckLevel.PASS -> StatusPassColor
        RuleCheckLevel.WARN -> StatusWarnColor
        RuleCheckLevel.FAIL -> StatusFailColor
    }
    val icon = when (item.level) {
        RuleCheckLevel.PASS -> Icons.Default.CheckCircle
        RuleCheckLevel.WARN -> Icons.Default.Warning
        RuleCheckLevel.FAIL -> Icons.Default.Error
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.24f))
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = icon,
                contentDescription = item.level.name,
                tint = accent,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = item.detail,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
                Text(
                    text = item.code,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}
