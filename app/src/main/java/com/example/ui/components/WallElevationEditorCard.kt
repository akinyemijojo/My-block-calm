package com.example.ui.components

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.WallOpening
import com.example.data.local.entity.buildLegacyOpeningPositions
import com.example.data.local.entity.clampOpeningToWall
import com.example.data.local.entity.encodeWallLayoutJson
import com.example.data.local.entity.ensureWallLayoutForProject
import com.example.data.local.entity.inferOpeningSill
import com.example.data.local.entity.resolveWallOpenings
import com.example.data.local.entity.round2
import com.example.data.local.entity.serializeParsedWalls
import com.example.data.local.entity.syncWallSummaryFromOpenings
import com.example.utils.safeToDoubleOrNull
import java.util.Locale
import kotlin.math.abs

/**
 * Interactive 2D Wall Elevation & Opening Positions editor matching the Web App/PWA:
 * lets users add/remove windows & doors and control exact horizontal offset (from left corner)
 * and vertical sill height (from floor slab), updating the 3D wall model live.
 */
@Composable
fun WallElevationEditorCard(
    project: BlockProject,
    onUpdateProject: ((BlockProject) -> BlockProject) -> Unit,
    modifier: Modifier = Modifier
) {
    val walls = remember(project.wallDimensionsText, project.wallCount, project.wallLengthM, project.wallHeightM, project.doorCount, project.windowCount) {
        project.getAllWalls()
    }
    if (walls.isEmpty()) return

    val layouts = remember(project.wallLayoutJson, walls.size) {
        project.getParsedWallLayouts()
    }
    var selectedWallIdx by remember { mutableIntStateOf(0) }
    val safeWallIdx = selectedWallIdx.coerceIn(0, walls.lastIndex)
    val wall = walls[safeWallIdx]
    val seg = layouts.getOrNull(safeWallIdx)
    val openings = remember(wall, seg) { resolveWallOpenings(wall, seg) }

    var selectedOpIdx by remember(safeWallIdx) { mutableIntStateOf(0) }
    val safeOpIdx = if (openings.isEmpty()) -1 else selectedOpIdx.coerceIn(0, openings.lastIndex)
    val selOp = openings.getOrNull(safeOpIdx)

    fun applyOpenings(nextRaw: List<WallOpening>, nextSelectedIdx: Int? = null) {
        onUpdateProject { current ->
            val curWalls = current.getAllWalls().toMutableList()
            if (safeWallIdx !in curWalls.indices) return@onUpdateProject current
            val curLayouts = ensureWallLayoutForProject(current).toMutableList()
            val w = curWalls[safeWallIdx]
            val clamped = nextRaw.map { clampOpeningToWall(it, w.length, w.height) }
            val (doors, wins) = buildLegacyOpeningPositions(clamped, w.length)
            curLayouts[safeWallIdx] = curLayouts[safeWallIdx].copy(
                openings = clamped,
                doorPositions = doors,
                windowPositions = wins
            )
            curWalls[safeWallIdx] = syncWallSummaryFromOpenings(w, clamped)
            current.copy(
                wallLayoutJson = encodeWallLayoutJson(curLayouts),
                wallDimensionsText = serializeParsedWalls(curWalls),
                doorCount = curWalls.sumOf { it.doorCount },
                windowCount = curWalls.sumOf { it.windowCount }
            )
        }
        if (nextSelectedIdx != null) {
            selectedOpIdx = nextSelectedIdx
        }
    }

    fun addOpening(type: String) {
        val isDoor = type == "door"
        val defW = (if (isDoor) 0.9 else 1.2).coerceAtMost(wall.length)
        val defH = (if (isDoor) 2.1 else 1.2).coerceAtMost(wall.height)
        val existingCount = openings.count { it.type.lowercase() == type }
        val tag = "${if (isDoor) "D" else "W"}${existingCount + 1}"
        val defSill = if (isDoor) 0.0 else inferOpeningSill("window", tag, wall.height, seg?.label.orEmpty())
        var startOff = 0.4
        openings.sortedBy { it.offsetM }.forEach { ex ->
            if (startOff + defW <= ex.offsetM - 0.05) return@forEach
            startOff = maxOf(startOff, ex.offsetM + ex.widthM + 0.15)
        }
        if (startOff + defW > wall.length) startOff = maxOf(0.0, wall.length - defW)
        val next = openings + clampOpeningToWall(
            WallOpening(
                type = type,
                tag = tag,
                offsetM = round2(startOff),
                widthM = round2(defW),
                heightM = round2(defH),
                sillM = round2(defSill),
                inferred = false
            ),
            wall.length,
            wall.height
        )
        applyOpenings(next, next.lastIndex)
    }

    val warnings = remember(openings, wall.length, wall.height) {
        buildList {
            for (i in openings.indices) {
                val a = openings[i]
                for (j in i + 1 until openings.size) {
                    val b = openings[j]
                    val hOv = a.offsetM < b.offsetM + b.widthM - 0.03 && a.offsetM + a.widthM > b.offsetM + 0.03
                    val vOv = a.sillM < b.sillM + b.heightM - 0.03 && a.sillM + a.heightM > b.sillM + 0.03
                    if (hOv && vOv) {
                        add("${a.tag} overlaps ${b.tag} — adjust horizontal offset or sill height.")
                    }
                }
            }
            if (openings.any { it.inferred }) {
                add("Some positions are estimated from counts — drag sliders to set exact site positions.")
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Wall Elevation & Opening Positions",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "W${safeWallIdx + 1}: ${String.format(Locale.US, "%.2f", wall.length)}m × ${String.format(Locale.US, "%.2f", wall.height)}m · ${openings.size} opening(s)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { addOpening("window") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("elev_add_window_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("Win", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    OutlinedButton(
                        onClick = { addOpening("door") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("elev_add_door_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFFF59E0B))
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = Color(0xFFF59E0B))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("Door", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF59E0B))
                    }
                }
            }

            if (walls.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    walls.indices.forEach { gi ->
                        val active = gi == safeWallIdx
                        val lbl = layouts.getOrNull(gi)?.label?.take(10)?.ifBlank { "W${gi + 1}" } ?: "W${gi + 1}"
                        FilterChip(
                            selected = active,
                            onClick = { selectedWallIdx = gi },
                            label = { Text(lbl, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            warnings.forEach { msg ->
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF59E0B).copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(msg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live 2D Wall Elevation Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(165.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0F172A))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(10.dp))
                    .padding(8.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val padL = 24f
                    val padR = 24f
                    val padT = 18f
                    val padB = 26f
                    val availW = (size.width - padL - padR).coerceAtLeast(40f)
                    val availH = (size.height - padT - padB).coerceAtLeast(40f)
                    val wLen = wall.length.toFloat().coerceAtLeast(0.3f)
                    val wH = wall.height.toFloat().coerceAtLeast(0.5f)
                    val scale = minOf(availW / wLen, availH / wH)
                    val drawW = wLen * scale
                    val drawH = wH * scale
                    val x0 = (size.width - drawW) / 2f
                    val y0 = padT + (availH - drawH) / 2f

                    // Wall outline
                    drawRect(
                        color = Color(0xFF1E293B),
                        topLeft = Offset(x0, y0),
                        size = Size(drawW, drawH)
                    )
                    drawRect(
                        color = Color(0xFF38BDF8),
                        topLeft = Offset(x0, y0),
                        size = Size(drawW, drawH),
                        style = Stroke(width = 2.2f)
                    )

                    // Floor datum line
                    drawLine(
                        color = Color(0xFF64748B),
                        start = Offset(x0 - 12f, y0 + drawH),
                        end = Offset(x0 + drawW + 12f, y0 + drawH),
                        strokeWidth = 2.5f
                    )

                    // Subtle block courses
                    val courseStep = 0.225f
                    var z = courseStep
                    while (z < wH - 0.05f) {
                        val cy = y0 + (wH - z) * scale
                        drawLine(
                            color = Color(0xFF38BDF8).copy(alpha = 0.14f),
                            start = Offset(x0, cy),
                            end = Offset(x0 + drawW, cy),
                            strokeWidth = 1f
                        )
                        z += courseStep
                    }

                    val textPaint = Paint().apply {
                        isAntiAlias = true
                        textAlign = Paint.Align.CENTER
                        textSize = 24f
                        isFakeBoldText = true
                    }

                    // Openings
                    openings.forEachIndexed { idx, op ->
                        val isSel = idx == safeOpIdx
                        val isDoor = op.type.lowercase() == "door"
                        val rx = x0 + op.offsetM.toFloat() * scale
                        val rw = (op.widthM.toFloat() * scale).coerceAtLeast(10f)
                        val ry = y0 + (wH - op.sillM.toFloat() - op.heightM.toFloat()) * scale
                        val rh = (op.heightM.toFloat() * scale).coerceAtLeast(10f)

                        val fillCol = if (isDoor) Color(0xFFF59E0B).copy(alpha = if (isSel) 0.48f else 0.26f)
                        else Color(0xFF38BDF8).copy(alpha = if (isSel) 0.48f else 0.24f)
                        val strokeCol = if (isSel) Color.White else if (isDoor) Color(0xFFFBBF24) else Color(0xFF7DD3FC)

                        drawRoundRect(
                            color = fillCol,
                            topLeft = Offset(rx, ry),
                            size = Size(rw, rh),
                            cornerRadius = CornerRadius(3f, 3f)
                        )
                        drawRoundRect(
                            color = strokeCol,
                            topLeft = Offset(rx, ry),
                            size = Size(rw, rh),
                            cornerRadius = CornerRadius(3f, 3f),
                            style = Stroke(width = if (isSel) 3.2f else 1.8f)
                        )
                        textPaint.color = android.graphics.Color.WHITE
                        drawContext.canvas.nativeCanvas.drawText(
                            op.tag,
                            rx + rw / 2f,
                            ry + rh / 2f + 8f,
                            textPaint
                        )
                    }

                    // Selected opening horizontal offset & vertical sill dimension lines
                    if (selOp != null) {
                        val sx = x0 + selOp.offsetM.toFloat() * scale
                        val sy = y0 + (wH - selOp.sillM.toFloat()) * scale
                        val midY = sy - (selOp.heightM.toFloat() * scale) / 2f
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))

                        if (selOp.offsetM > 0.05) {
                            drawLine(
                                color = Color(0xFF93C5FD),
                                start = Offset(x0, midY),
                                end = Offset(sx, midY),
                                strokeWidth = 2f,
                                pathEffect = dash
                            )
                            textPaint.color = android.graphics.Color.parseColor("#93C5FD")
                            textPaint.textSize = 22f
                            drawContext.canvas.nativeCanvas.drawText(
                                "${String.format(Locale.US, "%.2f", selOp.offsetM)}m",
                                (x0 + sx) / 2f,
                                midY - 6f,
                                textPaint
                            )
                        }
                        if (selOp.sillM > 0.05) {
                            val midX = sx + (selOp.widthM.toFloat() * scale) / 2f
                            drawLine(
                                color = Color(0xFFFBBF24),
                                start = Offset(midX, y0 + drawH),
                                end = Offset(midX, sy),
                                strokeWidth = 2f,
                                pathEffect = dash
                            )
                        }
                    }

                    // Bottom wall length caption
                    textPaint.color = android.graphics.Color.parseColor("#94A3B8")
                    textPaint.textSize = 22f
                    drawContext.canvas.nativeCanvas.drawText(
                        "Length: ${String.format(Locale.US, "%.2f", wLen)}m  •  Height: ${String.format(Locale.US, "%.2f", wH)}m",
                        size.width / 2f,
                        size.height - 6f,
                        textPaint
                    )
                }
            }

            if (openings.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Solid wall — tap + Win or + Door to place an opening anywhere horizontally or vertically.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    openings.forEachIndexed { idx, op ->
                        val active = idx == safeOpIdx
                        FilterChip(
                            selected = active,
                            onClick = { selectedOpIdx = idx },
                            label = {
                                Text(
                                    "${op.tag} (${op.widthM}×${op.heightM})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("elev_opening_chip_$idx")
                        )
                    }
                }

                if (selOp != null && safeOpIdx in openings.indices) {
                    val maxOffset = (wall.length - selOp.widthM).coerceAtLeast(0.0).toFloat()
                    val maxSill = (wall.height - selOp.heightM).coerceAtLeast(0.0).toFloat()

                    var offsetText by remember(safeWallIdx, safeOpIdx, selOp.offsetM) {
                        mutableStateOf(String.format(Locale.US, "%.2f", selOp.offsetM))
                    }
                    var sillText by remember(safeWallIdx, safeOpIdx, selOp.sillM) {
                        mutableStateOf(String.format(Locale.US, "%.2f", selOp.sillM))
                    }
                    var widthText by remember(safeWallIdx, safeOpIdx, selOp.widthM) {
                        mutableStateOf(String.format(Locale.US, "%.2f", selOp.widthM))
                    }
                    var heightText by remember(safeWallIdx, safeOpIdx, selOp.heightM) {
                        mutableStateOf(String.format(Locale.US, "%.2f", selOp.heightM))
                    }
                    var tagText by remember(safeWallIdx, safeOpIdx, selOp.tag) {
                        mutableStateOf(selOp.tag)
                    }

                    fun updateSel(transform: (WallOpening) -> WallOpening) {
                        val updated = openings.toMutableList()
                        updated[safeOpIdx] = transform(selOp).copy(inferred = false)
                        applyOpenings(updated, safeOpIdx)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = tagText,
                                    onValueChange = {
                                        tagText = it.take(12)
                                        if (it.isNotBlank()) updateSel { o -> o.copy(tag = it.take(12)) }
                                    },
                                    label = { Text("Tag", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.width(86.dp),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                FilterChip(
                                    selected = selOp.type.lowercase() == "window",
                                    onClick = {
                                        updateSel { o ->
                                            o.copy(
                                                type = "window",
                                                sillM = if (o.type == "door") inferOpeningSill("window", o.tag, wall.height, seg?.label.orEmpty()) else o.sillM
                                            )
                                        }
                                    },
                                    label = { Text("Win", fontSize = 11.sp) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                FilterChip(
                                    selected = selOp.type.lowercase() == "door",
                                    onClick = {
                                        updateSel { o -> o.copy(type = "door", sillM = 0.0) }
                                    },
                                    label = { Text("Door", fontSize = 11.sp) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        val next = openings.toMutableList().apply { removeAt(safeOpIdx) }
                                        applyOpenings(next, (safeOpIdx - 1).coerceAtLeast(0))
                                    },
                                    modifier = Modifier.testTag("elev_remove_opening_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Remove opening",
                                        tint = Color(0xFFDC2626)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            // Horizontal Offset (X) from left corner
                            Text(
                                text = "Horizontal Offset from Left Corner (m)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = offsetText,
                                    onValueChange = { txt ->
                                        offsetText = txt
                                        val parsed = txt.safeToDoubleOrNull()
                                        if (parsed != null && abs(parsed - selOp.offsetM) > 1e-4) {
                                            updateSel { o -> o.copy(offsetM = parsed) }
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                    singleLine = true,
                                    modifier = Modifier
                                        .width(96.dp)
                                        .testTag("elev_offset_input"),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                Slider(
                                    value = selOp.offsetM.toFloat().coerceIn(0f, maxOffset.coerceAtLeast(0.01f)),
                                    onValueChange = { v ->
                                        offsetText = String.format(Locale.US, "%.2f", v)
                                        updateSel { o -> o.copy(offsetM = v.toDouble()) }
                                    },
                                    valueRange = 0f..maxOffset.coerceAtLeast(0.01f),
                                    enabled = maxOffset > 0.01f,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            // Vertical Sill Height (Y) from floor slab
                            Text(
                                text = "Vertical Sill Height from Floor (m)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = sillText,
                                    onValueChange = { txt ->
                                        sillText = txt
                                        val parsed = txt.safeToDoubleOrNull()
                                        if (parsed != null && abs(parsed - selOp.sillM) > 1e-4) {
                                            updateSel { o -> o.copy(sillM = parsed) }
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                    singleLine = true,
                                    modifier = Modifier
                                        .width(96.dp)
                                        .testTag("elev_sill_input"),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                Slider(
                                    value = selOp.sillM.toFloat().coerceIn(0f, maxSill.coerceAtLeast(0.01f)),
                                    onValueChange = { v ->
                                        sillText = String.format(Locale.US, "%.2f", v)
                                        updateSel { o -> o.copy(sillM = v.toDouble()) }
                                    },
                                    valueRange = 0f..maxSill.coerceAtLeast(0.01f),
                                    enabled = maxSill > 0.01f,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "Floor (0.0m)" to 0.0,
                                    "Std Sill (0.9m)" to 0.9,
                                    "High WC (1.6m)" to 1.6
                                ).forEach { (label, valM) ->
                                    AssistChip(
                                        onClick = { updateSel { o -> o.copy(sillM = valM) } },
                                        label = { Text(label, fontSize = 11.sp) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = widthText,
                                    onValueChange = { txt ->
                                        widthText = txt
                                        val parsed = txt.safeToDoubleOrNull()
                                        if (parsed != null && parsed >= 0.25) {
                                            updateSel { o -> o.copy(widthM = parsed) }
                                        }
                                    },
                                    label = { Text("Width (m)", fontSize = 10.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                OutlinedTextField(
                                    value = heightText,
                                    onValueChange = { txt ->
                                        heightText = txt
                                        val parsed = txt.safeToDoubleOrNull()
                                        if (parsed != null && parsed >= 0.25) {
                                            updateSel { o -> o.copy(heightM = parsed) }
                                        }
                                    },
                                    label = { Text("Height (m)", fontSize = 10.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
