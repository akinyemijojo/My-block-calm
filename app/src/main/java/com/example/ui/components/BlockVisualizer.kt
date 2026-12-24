package com.example.ui.components

import android.graphics.Paint
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.ParsedWall
import com.example.data.local.entity.WallLayoutSegment
import com.example.ui.theme.PremiumDeepBlack
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Renders an interactive, futuristic isometric 3D representation of a single hollow concrete block.
 */
@Composable
fun SingleBlockVisualizer(
    lengthMm: Double,
    widthMm: Double,
    heightMm: Double,
    widthInches: Double,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "3D Interactive Hollow Block Model",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${lengthMm.toInt()}×${widthMm.toInt()}×${heightMm.toInt()} mm",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(16.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
            ) {
                val canvasWidth = size.width
                val canvasHeight = size.height
                val centerX = canvasWidth / 2f
                val centerY = canvasHeight / 2f + 25f

                val baseScale = 0.38f
                val l = (lengthMm * baseScale).toFloat()
                val w = (widthMm * baseScale * 1.6f).toFloat()
                val h = (heightMm * baseScale).toFloat()

                val cos30 = cos(Math.toRadians(30.0)).toFloat()
                val sin30 = sin(Math.toRadians(30.0)).toFloat()

                val p0 = Offset(centerX, centerY)
                val p1 = Offset(centerX + (l * cos30), centerY - (l * sin30))
                val p2 = Offset(centerX - (w * cos30), centerY - (w * sin30))
                val p3 = Offset(centerX, centerY - h)
                val p4 = Offset(p1.x, p1.y - h)
                val p5 = Offset(p2.x, p2.y - h)
                val p6 = Offset(centerX + (l * cos30) - (w * cos30), centerY - (l * sin30) - (w * sin30))
                val p7 = Offset(p6.x, p6.y - h)

                val leftFaceColor = Color(0xFF2E384E)
                val rightFaceColor = Color(0xFF1B2230)
                val topFaceColor = Color(0xFF475569)
                val wireframePrimary = Color(0xFF3B82F6)
                val wireframeSecondary = Color(0xFF94A3B8)
                val shadowColor = Color(0x33000000)

                val floorShadow = Path().apply {
                    moveTo(p0.x, p0.y + 10f)
                    lineTo(p1.x + 10f, p1.y + 10f)
                    lineTo(p6.x, p6.y + 10f)
                    lineTo(p2.x - 10f, p2.y + 10f)
                    close()
                }
                drawPath(floorShadow, color = shadowColor)

                val leftFace = Path().apply {
                    moveTo(p0.x, p0.y)
                    lineTo(p2.x, p2.y)
                    lineTo(p5.x, p5.y)
                    lineTo(p3.x, p3.y)
                    close()
                }
                drawPath(leftFace, color = leftFaceColor)

                val rightFace = Path().apply {
                    moveTo(p0.x, p0.y)
                    lineTo(p1.x, p1.y)
                    lineTo(p4.x, p4.y)
                    lineTo(p3.x, p3.y)
                    close()
                }
                drawPath(rightFace, color = rightFaceColor)

                val topFace = Path().apply {
                    moveTo(p3.x, p3.y)
                    lineTo(p4.x, p4.y)
                    lineTo(p7.x, p7.y)
                    lineTo(p5.x, p5.y)
                    close()
                }
                drawPath(topFace, color = topFaceColor)

                val getPoint = { u: Float, v: Float ->
                    Offset(
                        p3.x + u * (p5.x - p3.x) + v * (p4.x - p3.x),
                        p3.y + u * (p5.y - p3.y) + v * (p4.y - p3.y)
                    )
                }

                val c1TL = getPoint(0.24f, 0.15f)
                val c1TR = getPoint(0.24f, 0.44f)
                val c1BR = getPoint(0.76f, 0.44f)
                val c1BL = getPoint(0.76f, 0.15f)

                val hollowCore1 = Path().apply {
                    moveTo(c1TL.x, c1TL.y)
                    lineTo(c1TR.x, c1TR.y)
                    lineTo(c1BR.x, c1BR.y)
                    lineTo(c1BL.x, c1BL.y)
                    close()
                }
                drawPath(hollowCore1, color = PremiumDeepBlack)

                val c2TL = getPoint(0.24f, 0.56f)
                val c2TR = getPoint(0.24f, 0.85f)
                val c2BR = getPoint(0.76f, 0.85f)
                val c2BL = getPoint(0.76f, 0.56f)

                val hollowCore2 = Path().apply {
                    moveTo(c2TL.x, c2TL.y)
                    lineTo(c2TR.x, c2TR.y)
                    lineTo(c2BR.x, c2BR.y)
                    lineTo(c2BL.x, c2BL.y)
                    close()
                }
                drawPath(hollowCore2, color = PremiumDeepBlack)

                val shadowDepth = 18f
                val hollowCoreShadow1 = Path().apply {
                    moveTo(c1TL.x, c1TL.y)
                    lineTo(c1TR.x, c1TR.y)
                    lineTo(c1TR.x, c1TR.y + shadowDepth)
                    lineTo(c1TL.x, c1TL.y + shadowDepth)
                    close()
                }
                drawPath(hollowCoreShadow1, color = Color(0xFF0F172A))

                val hollowCoreShadow2 = Path().apply {
                    moveTo(c2TL.x, c2TL.y)
                    lineTo(c2TR.x, c2TR.y)
                    lineTo(c2TR.x, c2TR.y + shadowDepth)
                    lineTo(c2TL.x, c2TL.y + shadowDepth)
                    close()
                }
                drawPath(hollowCoreShadow2, color = Color(0xFF0F172A))

                drawPath(leftFace, color = wireframePrimary, style = Stroke(width = 3f))
                drawPath(rightFace, color = wireframePrimary, style = Stroke(width = 3f))
                drawPath(topFace, color = wireframeSecondary, style = Stroke(width = 2f))

                drawLine(color = Color.White, start = p3, end = p0, strokeWidth = 2.5f)
                drawLine(color = Color.White, start = p3, end = p5, strokeWidth = 1.5f)
                drawLine(color = Color.White, start = p3, end = p4, strokeWidth = 1.5f)

                val annotColor = Color(0xFF3B82F6)
                drawLine(color = annotColor, start = Offset(p0.x + 8f, p0.y + 8f), end = Offset(p1.x + 8f, p1.y + 8f), strokeWidth = 1.5f)
                drawLine(color = annotColor, start = Offset(p2.x - 8f, p2.y + 8f), end = Offset(p0.x - 8f, p0.y + 8f), strokeWidth = 1.5f)
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                DimensionBadge(label = "Length", value = "${lengthMm.toInt()}mm")
                DimensionBadge(label = "Thickness", value = "${widthMm.toInt()}mm (${widthInches.toInt()}\")")
                DimensionBadge(label = "Height", value = "${heightMm.toInt()}mm")
            }
        }
    }
}

private data class Point3D(val x: Float, val y: Float, val z: Float)

private data class WallConfig(
    val index: Int,
    val label: String,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val height: Float,
    val length: Float,
    val isExterior: Boolean,
    val floorIndex: Int = 0,
    val baseZ: Float = 0f,
    val doorCount: Int = 0,
    val windowCount: Int = 0,
    val doorTs: List<Float> = emptyList(),
    val windowTs: List<Float> = emptyList(),
    val doorWidthM: Float = 0.9f,
    val doorHeightM: Float = 2.1f,
    val windowWidthM: Float = 1.2f,
    val windowHeightM: Float = 1.2f
)

private fun resolveOpeningPositions(
    count: Int,
    explicit: List<Double>,
    marginMin: Float,
    marginMax: Float
): List<Float> {
    if (count <= 0) return emptyList()
    if (explicit.size >= count) {
        return explicit.take(count).map { it.toFloat().coerceIn(0.06f, 0.94f) }.sorted()
    }
    if (count == 1) return listOf((marginMin + marginMax) / 2f)
    return List(count) { idx ->
        val frac = idx.toFloat() / (count - 1).toFloat()
        marginMin + frac * (marginMax - marginMin)
    }
}

private fun projectPoint3D(
    p: Point3D,
    yaw: Float,
    pitch: Float,
    scale: Float,
    cx: Float,
    cy: Float
): Offset {
    val yawRad = Math.toRadians(yaw.toDouble()).toFloat()
    val pitchRad = Math.toRadians(pitch.toDouble()).toFloat()
    val xRot = p.x * cos(yawRad) - p.y * sin(yawRad)
    val yRot = p.x * sin(yawRad) + p.y * cos(yawRad)
    val zDoubleRot = yRot * sin(pitchRad) + p.z * cos(pitchRad)
    return Offset(cx + xRot * scale, cy - zDoubleRot * scale)
}

/**
 * Interactive CAD/BIM 3D visualizer.
 * When AI extracts exact 2D floor-plan wall coordinates (`wallLayoutJson`), renders every wall,
 * side, length, corner column, interior partition, and opening in the exact geometry of the drawing.
 */
@Composable
fun WallBlockVisualizer(
    totalBlocks: Int,
    wallHeight: Double,
    wallLength: Double,
    wallCount: Int,
    doorCount: Int,
    windowCount: Int,
    modifier: Modifier = Modifier,
    project: BlockProject? = null
) {
    var activeStoreyTab by remember { mutableStateOf(-1) } // -1 = All Storeys, 0..N-1 = specific storey
    var activeWallTab by remember { mutableStateOf(0) }

    var yawAngle by remember { mutableStateOf(35f) }
    var pitchAngle by remember { mutableStateOf(36f) }
    var isAutoRotating by remember { mutableStateOf(true) }

    var zoomFactor by remember { mutableStateOf(1.0f) }
    val animatedZoom by animateFloatAsState(
        targetValue = zoomFactor,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "zoomAnim"
    )

    var lastInteractionTime by remember { mutableStateOf(System.currentTimeMillis()) }

    val walls = project?.getParsedWalls(wallCount) ?: List(wallCount) { idx ->
        ParsedWall(
            length = if (wallLength > 0.0) wallLength else 15.0,
            height = if (wallHeight > 0.0) wallHeight else 3.0,
            doorCount = if (idx == 0) doorCount else 0,
            windowCount = if (idx == 0) windowCount else 0
        )
    }

    val effectiveStoreys = maxOf(
        project?.getEffectiveStoreyCount() ?: 1,
        (walls.maxOfOrNull { it.floorIndex } ?: 0) + 1
    ).coerceIn(1, 20)

    val planLayouts: List<WallLayoutSegment> = remember(project?.wallLayoutJson) {
        project?.getParsedWallLayouts().orEmpty()
    }
    val hasSpatialPlan = planLayouts.isNotEmpty()

    LaunchedEffect(effectiveStoreys) {
        if (activeStoreyTab >= effectiveStoreys) {
            activeStoreyTab = -1
        }
        if (effectiveStoreys <= 1) {
            activeStoreyTab = -1
        }
    }

    val filteredWallIndices = remember(walls, activeStoreyTab) {
        if (activeStoreyTab < 0) {
            walls.indices.toList()
        } else {
            walls.indices.filter { walls[it].floorIndex == activeStoreyTab }
        }
    }

    LaunchedEffect(walls.size, activeStoreyTab) {
        if (activeWallTab > 0 && activeWallTab - 1 !in filteredWallIndices) {
            activeWallTab = 0
        }
    }

    LaunchedEffect(project?.timestamp, hasSpatialPlan, effectiveStoreys) {
        if (hasSpatialPlan || effectiveStoreys > 1) {
            yawAngle = 25f
            pitchAngle = if (effectiveStoreys > 1) 28f else 42f
            zoomFactor = 1.0f
        }
    }

    LaunchedEffect(lastInteractionTime) {
        delay(5000)
        isAutoRotating = true
    }

    LaunchedEffect(isAutoRotating) {
        if (isAutoRotating) {
            while (true) {
                withFrameMillis {
                    yawAngle = (yawAngle + 0.35f) % 360f
                }
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0F172A))
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            effectiveStoreys > 1 && hasSpatialPlan -> "3D Multi-Storey Plan ($effectiveStoreys Storeys)"
                            effectiveStoreys > 1 -> "3D Multi-Storey View ($effectiveStoreys Storeys)"
                            hasSpatialPlan -> "3D Plan View (Matched to Drawing)"
                            else -> "3D View"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = if (hasSpatialPlan || effectiveStoreys > 1) {
                            "$effectiveStoreys storey(s) • ${walls.size} walls • Drag to orbit, pinch to zoom"
                        } else {
                            "Swipe design canvas below to orbit/spin structure"
                        },
                        fontSize = 10.sp,
                        color = Color.White.copy(alpha = 0.58f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // CAD Control Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(
                        onClick = {
                            yawAngle = if (hasSpatialPlan) 25f else 45f
                            pitchAngle = if (hasSpatialPlan) 40f else 30f
                            isAutoRotating = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.08f),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text("📐 3D Iso", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            yawAngle = 0f
                            pitchAngle = 86f
                            isAutoRotating = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.08f),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text("🗺️ Top Plan", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            yawAngle = 0f
                            pitchAngle = 5f
                            isAutoRotating = false
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White.copy(alpha = 0.08f),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(26.dp)
                    ) {
                        Text("🏢 Front", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Button(
                    onClick = { isAutoRotating = !isAutoRotating },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAutoRotating) Color(0xFF2563EB) else Color.White.copy(alpha = 0.08f),
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text(
                        text = if (isAutoRotating) "🔄 Spinning" else "⏸️ Paused",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (effectiveStoreys > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CustomWallTabChip(
                        selected = activeStoreyTab == -1,
                        label = "🏢 All Storeys ($effectiveStoreys)",
                        onClick = {
                            activeStoreyTab = -1
                            activeWallTab = 0
                        }
                    )
                    for (f in 0 until effectiveStoreys) {
                        CustomWallTabChip(
                            selected = activeStoreyTab == f,
                            label = BlockProject.formatStoreyShort(f),
                            onClick = {
                                activeStoreyTab = f
                                activeWallTab = 0
                            }
                        )
                    }
                }
            }

            if (filteredWallIndices.size > 1) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CustomWallTabChip(
                        selected = activeWallTab == 0,
                        label = when {
                            activeStoreyTab >= 0 -> "🏠 ${BlockProject.formatStoreyName(activeStoreyTab)} (${filteredWallIndices.size})"
                            hasSpatialPlan -> "🏠 Full Drawing 3D (${filteredWallIndices.size})"
                            else -> "🏠 Enclosed Frame"
                        },
                        onClick = { activeWallTab = 0 }
                    )

                    filteredWallIndices.forEachIndexed { localIdx, globalIdx ->
                        val pair = walls[globalIdx]
                        val customLabel = planLayouts.getOrNull(globalIdx)?.label?.takeIf { it.isNotBlank() }
                        val chipTitle = if (customLabel != null) {
                            "🧱 $customLabel (${pair.length}m)"
                        } else {
                            "🧱 W${localIdx + 1} (${pair.length}×${pair.height}m)"
                        }
                        CustomWallTabChip(
                            selected = activeWallTab == globalIdx + 1,
                            label = chipTitle,
                            onClick = { activeWallTab = globalIdx + 1 }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Main 3D Architectural Viewport
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (effectiveStoreys > 1 && activeStoreyTab < 0 && activeWallTab == 0) 340.dp else 300.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                isAutoRotating = false
                                lastInteractionTime = System.currentTimeMillis()
                                yawAngle = (yawAngle + pan.x * 0.45f) % 360f
                                pitchAngle = (pitchAngle - pan.y * 0.45f).coerceIn(4f, 88f)
                                zoomFactor = (zoomFactor * zoom).coerceIn(0.25f, 5.0f)
                            }
                        }
                ) {
                    val canvasWidth = size.width
                    val canvasHeight = size.height
                    val centerX = canvasWidth / 2f
                    val centerY = canvasHeight / 2f + 10f

                    val slabThicknessM = 0.15f
                    val floorBaseZ = mutableMapOf<Int, Float>()
                    var runningZ = 0f
                    for (f in 0 until effectiveStoreys) {
                        floorBaseZ[f] = runningZ
                        val fMaxH = walls.filter { it.floorIndex == f }
                            .maxOfOrNull { it.height.toFloat().coerceAtLeast(0.5f) } ?: 3.0f
                        runningZ += fMaxH + slabThicknessM
                    }

                    // Build centered WallConfigs either from exact spatial plan OR fallback polygon per floor
                    val uncenteredWalls = mutableListOf<WallConfig>()
                    if (activeWallTab == 0 && filteredWallIndices.isNotEmpty()) {
                        val isolatedFloorShift = if (activeStoreyTab >= 0) (floorBaseZ[activeStoreyTab] ?: 0f) else 0f
                        val byFloor = filteredWallIndices.groupBy { walls[it].floorIndex }

                        byFloor.keys.sorted().forEach { floorIdx ->
                            val floorIndices = byFloor[floorIdx].orEmpty()
                            val fBaseZ = (floorBaseZ[floorIdx] ?: 0f) - isolatedFloorShift

                            if (hasSpatialPlan) {
                                floorIndices.forEachIndexed { localIdx, globalIdx ->
                                    val wall = walls[globalIdx]
                                    val seg = planLayouts.getOrNull(globalIdx)
                                    val lengthVal = wall.length.toFloat().coerceAtLeast(0.3f)
                                    val heightVal = wall.height.toFloat().coerceAtLeast(0.5f)
                                    val dc = wall.doorCount
                                    val wc = wall.windowCount
                                    val dTs = resolveOpeningPositions(dc, seg?.doorPositions.orEmpty(), 0.2f, 0.8f)
                                    val wTs = resolveOpeningPositions(wc, seg?.windowPositions.orEmpty(), 0.18f, 0.82f)
                                    val dw = (if (wall.doorWidthM > 0.0) wall.doorWidthM else 0.9).toFloat()
                                    val dh = (if (wall.doorHeightM > 0.0) wall.doorHeightM else 2.1).toFloat()
                                    val ww = (if (wall.windowWidthM > 0.0) wall.windowWidthM else 1.2).toFloat()
                                    val wh = (if (wall.windowHeightM > 0.0) wall.windowHeightM else 1.2).toFloat()

                                    if (seg != null && seg.geometricLengthM >= 0.2) {
                                        val x1 = seg.x1M.toFloat()
                                        val y1 = seg.y1M.toFloat()
                                        var x2 = seg.x2M.toFloat()
                                        var y2 = seg.y2M.toFloat()
                                        val geoLen = hypot(x2 - x1, y2 - y1)
                                        if (geoLen > 0.1f && abs(geoLen - lengthVal) > 0.12f) {
                                            val ratio = lengthVal / geoLen
                                            x2 = x1 + (x2 - x1) * ratio
                                            y2 = y1 + (y2 - y1) * ratio
                                        }
                                        uncenteredWalls.add(
                                            WallConfig(
                                                index = globalIdx,
                                                label = seg.label.ifBlank { "W${globalIdx + 1}" },
                                                x1 = x1,
                                                y1 = y1,
                                                x2 = x2,
                                                y2 = y2,
                                                height = heightVal,
                                                length = lengthVal,
                                                isExterior = seg.isExterior,
                                                floorIndex = floorIdx,
                                                baseZ = fBaseZ,
                                                doorCount = dc,
                                                windowCount = wc,
                                                doorTs = dTs,
                                                windowTs = wTs,
                                                doorWidthM = dw,
                                                doorHeightM = dh,
                                                windowWidthM = ww,
                                                windowHeightM = wh
                                            )
                                        )
                                    } else {
                                        val fallbackY = -2.0f - (localIdx * 1.6f)
                                        uncenteredWalls.add(
                                            WallConfig(
                                                index = globalIdx,
                                                label = "W${globalIdx + 1}",
                                                x1 = -lengthVal / 2f,
                                                y1 = fallbackY,
                                                x2 = lengthVal / 2f,
                                                y2 = fallbackY,
                                                height = heightVal,
                                                length = lengthVal,
                                                isExterior = false,
                                                floorIndex = floorIdx,
                                                baseZ = fBaseZ,
                                                doorCount = dc,
                                                windowCount = wc,
                                                doorTs = dTs,
                                                windowTs = wTs,
                                                doorWidthM = dw,
                                                doorHeightM = dh,
                                                windowWidthM = ww,
                                                windowHeightM = wh
                                            )
                                        )
                                    }
                                }
                            } else if (floorIndices.size == 1) {
                                val globalIdx = floorIndices.first()
                                val wall = walls[globalIdx]
                                val len = wall.length.toFloat().coerceAtLeast(0.3f)
                                val h = wall.height.toFloat().coerceAtLeast(0.5f)
                                uncenteredWalls.add(
                                    WallConfig(
                                        index = globalIdx,
                                        label = "W${globalIdx + 1}",
                                        x1 = -len / 2f,
                                        y1 = 0f,
                                        x2 = len / 2f,
                                        y2 = 0f,
                                        height = h,
                                        length = len,
                                        isExterior = true,
                                        floorIndex = floorIdx,
                                        baseZ = fBaseZ,
                                        doorCount = wall.doorCount,
                                        windowCount = wall.windowCount,
                                        doorTs = resolveOpeningPositions(wall.doorCount, emptyList(), 0.2f, 0.8f),
                                        windowTs = resolveOpeningPositions(wall.windowCount, emptyList(), 0.18f, 0.82f),
                                        doorWidthM = (if (wall.doorWidthM > 0.0) wall.doorWidthM else 0.9).toFloat(),
                                        doorHeightM = (if (wall.doorHeightM > 0.0) wall.doorHeightM else 2.1).toFloat(),
                                        windowWidthM = (if (wall.windowWidthM > 0.0) wall.windowWidthM else 1.2).toFloat(),
                                        windowHeightM = (if (wall.windowHeightM > 0.0) wall.windowHeightM else 1.2).toFloat()
                                    )
                                )
                            } else {
                                val wallMaxL = floorIndices.maxOfOrNull { walls[it].length } ?: 12.0
                                val roomDepthD = (wallMaxL * 0.55).coerceIn(3.0, 7.0)
                                val fBoundX = (wallMaxL / 2.0).toFloat()
                                val fBoundY = (roomDepthD / 2.0).toFloat()

                                floorIndices.forEachIndexed { localIdx, globalIdx ->
                                    val wall = walls[globalIdx]
                                    val lengthVal = wall.length.toFloat().coerceAtLeast(0.3f)
                                    val heightVal = wall.height.toFloat().coerceAtLeast(0.5f)
                                    val hX = lengthVal / 2f
                                    val dc = wall.doorCount
                                    val wc = wall.windowCount
                                    val dTs = resolveOpeningPositions(dc, emptyList(), 0.2f, 0.8f)
                                    val wTs = resolveOpeningPositions(wc, emptyList(), 0.2f, 0.8f)
                                    val dw = (if (wall.doorWidthM > 0.0) wall.doorWidthM else 0.9).toFloat()
                                    val dh = (if (wall.doorHeightM > 0.0) wall.doorHeightM else 2.1).toFloat()
                                    val ww = (if (wall.windowWidthM > 0.0) wall.windowWidthM else 1.2).toFloat()
                                    val wh = (if (wall.windowHeightM > 0.0) wall.windowHeightM else 1.2).toFloat()

                                    when (localIdx) {
                                        0 -> uncenteredWalls.add(WallConfig(globalIdx, "W${globalIdx + 1}", -hX, -fBoundY, hX, -fBoundY, heightVal, lengthVal, true, floorIdx, fBaseZ, dc, wc, dTs, wTs, dw, dh, ww, wh))
                                        1 -> uncenteredWalls.add(WallConfig(globalIdx, "W${globalIdx + 1}", hX, fBoundY, -hX, fBoundY, heightVal, lengthVal, true, floorIdx, fBaseZ, dc, wc, dTs, wTs, dw, dh, ww, wh))
                                        2 -> uncenteredWalls.add(WallConfig(globalIdx, "W${globalIdx + 1}", -fBoundX, fBoundY, -fBoundX, -fBoundY, heightVal, lengthVal, true, floorIdx, fBaseZ, dc, wc, dTs, wTs, dw, dh, ww, wh))
                                        3 -> uncenteredWalls.add(WallConfig(globalIdx, "W${globalIdx + 1}", fBoundX, -fBoundY, fBoundX, fBoundY, heightVal, lengthVal, true, floorIdx, fBaseZ, dc, wc, dTs, wTs, dw, dh, ww, wh))
                                        else -> {
                                            val extraCount = (floorIndices.size - 4).coerceAtLeast(1)
                                            val frac = (localIdx - 3).toFloat() / (extraCount + 1).toFloat()
                                            val partitionY = -fBoundY + frac * (2f * fBoundY)
                                            uncenteredWalls.add(WallConfig(globalIdx, "W${globalIdx + 1}", -hX, partitionY, hX, partitionY, heightVal, lengthVal, false, floorIdx, fBaseZ, dc, wc, dTs, wTs, dw, dh, ww, wh))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val selectedIdx = if (walls.isEmpty() || walls.size == 1) {
                            0
                        } else {
                            (activeWallTab - 1).coerceIn(0, walls.size - 1)
                        }
                        if (walls.isNotEmpty() && selectedIdx < walls.size) {
                            val focusedWall = walls[selectedIdx]
                            val seg = planLayouts.getOrNull(selectedIdx)
                            val len = focusedWall.length.toFloat().coerceAtLeast(0.3f)
                            val h = focusedWall.height.toFloat().coerceAtLeast(0.5f)
                            val dTs = resolveOpeningPositions(focusedWall.doorCount, seg?.doorPositions.orEmpty(), 0.2f, 0.8f)
                            val wTs = resolveOpeningPositions(focusedWall.windowCount, seg?.windowPositions.orEmpty(), 0.18f, 0.82f)
                            val dw = (if (focusedWall.doorWidthM > 0.0) focusedWall.doorWidthM else 0.9).toFloat()
                            val dh = (if (focusedWall.doorHeightM > 0.0) focusedWall.doorHeightM else 2.1).toFloat()
                            val ww = (if (focusedWall.windowWidthM > 0.0) focusedWall.windowWidthM else 1.2).toFloat()
                            val wh = (if (focusedWall.windowHeightM > 0.0) focusedWall.windowHeightM else 1.2).toFloat()
                            uncenteredWalls.add(
                                WallConfig(
                                    index = selectedIdx,
                                    label = seg?.label?.ifBlank { "Wall ${selectedIdx + 1}" } ?: "Wall ${selectedIdx + 1}",
                                    x1 = -len / 2f,
                                    y1 = 0f,
                                    x2 = len / 2f,
                                    y2 = 0f,
                                    height = h,
                                    length = len,
                                    isExterior = seg?.isExterior ?: true,
                                    floorIndex = focusedWall.floorIndex,
                                    baseZ = 0f,
                                    doorCount = focusedWall.doorCount,
                                    windowCount = focusedWall.windowCount,
                                    doorTs = dTs,
                                    windowTs = wTs,
                                    doorWidthM = dw,
                                    doorHeightM = dh,
                                    windowWidthM = ww,
                                    windowHeightM = wh
                                )
                            )
                        }
                    }

                    // Center geometry cleanly in X, Y and vertical elevation Z
                    val minX = uncenteredWalls.minOfOrNull { min(it.x1, it.x2) } ?: -5f
                    val maxX = uncenteredWalls.maxOfOrNull { max(it.x1, it.x2) } ?: 5f
                    val minY = uncenteredWalls.minOfOrNull { min(it.y1, it.y2) } ?: -3f
                    val maxY = uncenteredWalls.maxOfOrNull { max(it.y1, it.y2) } ?: 3f
                    val maxTopZ = uncenteredWalls.maxOfOrNull { it.baseZ + it.height } ?: 3f
                    val shiftX = (minX + maxX) / 2f
                    val shiftY = (minY + maxY) / 2f
                    val shiftZ = maxTopZ / 2f

                    val wallsToDraw = uncenteredWalls.map { wc ->
                        wc.copy(
                            x1 = wc.x1 - shiftX,
                            y1 = wc.y1 - shiftY,
                            x2 = wc.x2 - shiftX,
                            y2 = wc.y2 - shiftY,
                            baseZ = wc.baseZ - shiftZ
                        )
                    }

                    val boundX = ((maxX - minX) / 2f).coerceAtLeast(1.5f)
                    val boundY = ((maxY - minY) / 2f).coerceAtLeast(1.5f)
                    val boundZ = (maxTopZ / 2f).coerceAtLeast(1.5f)

                    val maxSpatialVal = maxOf(boundX * 1.40f, boundY * 1.40f, boundZ * 1.35f)
                    val scale = ((min(canvasWidth, canvasHeight * 1.10f) * 0.40f) / maxSpatialVal) * animatedZoom

                    // CAD Floor Reference Grid at ground datum
                    val gridBaseZ = -shiftZ
                    val gridAlpha = 0.08f
                    val gridSize = maxOf(boundX * 1.35f, boundY * 1.35f, 5f)
                    val idealGridStep = (gridSize * 2f / 18f).coerceAtLeast(1f)
                    val gridStep = when {
                        idealGridStep <= 1.0f -> 1.0f
                        idealGridStep <= 2.0f -> 2.0f
                        idealGridStep <= 5.0f -> 5.0f
                        idealGridStep <= 10.0f -> 10.0f
                        else -> kotlin.math.ceil(idealGridStep / 5f) * 5f
                    }

                    var gi = -gridSize
                    while (gi <= gridSize) {
                        val off1 = projectPoint3D(Point3D(gi, -gridSize, gridBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        val off2 = projectPoint3D(Point3D(gi, gridSize, gridBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        drawLine(color = Color(0xFF0EA5E9).copy(alpha = gridAlpha), start = off1, end = off2, strokeWidth = 1f)

                        val off3 = projectPoint3D(Point3D(-gridSize, gi, gridBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        val off4 = projectPoint3D(Point3D(gridSize, gi, gridBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        drawLine(color = Color(0xFF0EA5E9).copy(alpha = gridAlpha), start = off3, end = off4, strokeWidth = 1f)

                        gi += gridStep
                    }

                    val whiteTextPaint = Paint().apply {
                        color = android.graphics.Color.WHITE
                        textSize = if (wallsToDraw.size > 6) 18f else 22f
                        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }

                    val cyanTextPaint = Paint().apply {
                        color = android.graphics.Color.CYAN
                        textSize = if (wallsToDraw.size > 6) 19f else 22f
                        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }

                    val floorBadgePaint = Paint().apply {
                        color = android.graphics.Color.rgb(125, 211, 252)
                        textSize = 19f
                        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                        textAlign = Paint.Align.LEFT
                    }

                    val yawRad = Math.toRadians(yawAngle.toDouble()).toFloat()
                    val blockLength = (project?.blockLengthMm?.toFloat()?.div(1000f)) ?: 0.45f
                    val blockHeight = (project?.blockHeightMm?.toFloat()?.div(1000f)) ?: 0.225f
                    val baseBlockWidth = (project?.blockWidthMm?.toFloat()?.div(1000f)) ?: 0.225f
                    val sillHeight = 0.9f

                    val visibleFloors = wallsToDraw.groupBy { it.floorIndex }
                    val visibleFloorCount = visibleFloors.size.coerceAtLeast(1)
                    val useFullPlanPanels = (activeWallTab == 0 && (wallsToDraw.size > 4 || visibleFloorCount > 1))
                    val skipDenseBondLines = false

                    // Render strictly bottom-to-top per storey: Slab -> RC Columns -> Back-to-Front Walls & Openings
                    visibleFloors.keys.sorted().forEach { floorIdx ->
                        val floorWalls = visibleFloors[floorIdx].orEmpty()
                        if (floorWalls.isEmpty()) return@forEach

                        val fMinX = floorWalls.minOf { min(it.x1, it.x2) }
                        val fMaxX = floorWalls.maxOf { max(it.x1, it.x2) }
                        val fMinY = floorWalls.minOf { min(it.y1, it.y2) }
                        val fMaxY = floorWalls.maxOf { max(it.y1, it.y2) }
                        val fBaseZ = floorWalls.first().baseZ
                        val slabMargin = 0.25f

                        // 1. Concrete floor slab (with visible 3D thickness edge for suspended floors)
                        val sTop1 = projectPoint3D(Point3D(fMinX - slabMargin, fMinY - slabMargin, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        val sTop2 = projectPoint3D(Point3D(fMaxX + slabMargin, fMinY - slabMargin, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        val sTop3 = projectPoint3D(Point3D(fMaxX + slabMargin, fMaxY + slabMargin, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        val sTop4 = projectPoint3D(Point3D(fMinX - slabMargin, fMaxY + slabMargin, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)

                        val slabPath = Path().apply {
                            moveTo(sTop1.x, sTop1.y)
                            lineTo(sTop2.x, sTop2.y)
                            lineTo(sTop3.x, sTop3.y)
                            lineTo(sTop4.x, sTop4.y)
                            close()
                        }
                        val slabFillAlpha = if (floorIdx > 0 && visibleFloorCount > 1) 0.14f else 0.06f
                        drawPath(slabPath, color = Color(0xFF38BDF8).copy(alpha = slabFillAlpha))
                        drawPath(slabPath, color = Color(0xFF0284C7).copy(alpha = if (floorIdx > 0) 0.48f else 0.26f), style = Stroke(width = 1.6f))

                        if (floorIdx > 0 && activeWallTab == 0 && activeStoreyTab < 0) {
                            val sBot1 = projectPoint3D(Point3D(fMinX - slabMargin, fMinY - slabMargin, fBaseZ - slabThicknessM), yawAngle, pitchAngle, scale, centerX, centerY)
                            val sBot2 = projectPoint3D(Point3D(fMaxX + slabMargin, fMinY - slabMargin, fBaseZ - slabThicknessM), yawAngle, pitchAngle, scale, centerX, centerY)
                            val sBot3 = projectPoint3D(Point3D(fMaxX + slabMargin, fMaxY + slabMargin, fBaseZ - slabThicknessM), yawAngle, pitchAngle, scale, centerX, centerY)
                            val sBot4 = projectPoint3D(Point3D(fMinX - slabMargin, fMaxY + slabMargin, fBaseZ - slabThicknessM), yawAngle, pitchAngle, scale, centerX, centerY)
                            drawLine(color = Color(0xFF64748B).copy(alpha = 0.55f), start = sBot1, end = sBot2, strokeWidth = 1.4f)
                            drawLine(color = Color(0xFF64748B).copy(alpha = 0.55f), start = sBot2, end = sBot3, strokeWidth = 1.4f)
                            drawLine(color = Color(0xFF64748B).copy(alpha = 0.55f), start = sBot3, end = sBot4, strokeWidth = 1.4f)
                            drawLine(color = Color(0xFF64748B).copy(alpha = 0.55f), start = sBot4, end = sBot1, strokeWidth = 1.4f)
                        }

                        if (visibleFloorCount > 1 && activeWallTab == 0) {
                            drawContext.canvas.nativeCanvas.drawText(
                                BlockProject.formatStoreyShort(floorIdx),
                                sTop4.x + 6f,
                                sTop4.y - 6f,
                                floorBadgePaint
                            )
                        }

                        // 2. Structural Corner & Junction RC Columns for this storey
                        if (activeWallTab == 0 && floorWalls.size > 1) {
                            val cornerPoints = mutableListOf<Point3D>()
                            val endpointThreshold = 0.22f
                            val exteriorEndpoints = floorWalls
                                .filter { it.isExterior }
                                .ifEmpty { floorWalls }
                                .flatMap { listOf(Triple(it.x1, it.y1, it.height), Triple(it.x2, it.y2, it.height)) }

                            exteriorEndpoints.forEach { (ex, ey, eh) ->
                                val alreadyAdded = cornerPoints.any { c ->
                                    hypot(c.x - ex, c.y - ey) < endpointThreshold
                                }
                                if (!alreadyAdded) {
                                    cornerPoints.add(Point3D(ex, ey, eh))
                                }
                            }

                            cornerPoints.forEach { cc ->
                                val pillarTopZ = fBaseZ + cc.z
                                val colW = 0.14f
                                val b0 = projectPoint3D(Point3D(cc.x - colW, cc.y - colW, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val b1 = projectPoint3D(Point3D(cc.x + colW, cc.y - colW, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val b2 = projectPoint3D(Point3D(cc.x + colW, cc.y + colW, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val b3 = projectPoint3D(Point3D(cc.x - colW, cc.y + colW, fBaseZ), yawAngle, pitchAngle, scale, centerX, centerY)

                                val t0 = projectPoint3D(Point3D(cc.x - colW, cc.y - colW, pillarTopZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val t1 = projectPoint3D(Point3D(cc.x + colW, cc.y - colW, pillarTopZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val t2 = projectPoint3D(Point3D(cc.x + colW, cc.y + colW, pillarTopZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val t3 = projectPoint3D(Point3D(cc.x - colW, cc.y + colW, pillarTopZ), yawAngle, pitchAngle, scale, centerX, centerY)

                                drawLine(color = Color(0xFF10B981), start = b0, end = t0, strokeWidth = 2f)
                                drawLine(color = Color(0xFF10B981), start = b1, end = t1, strokeWidth = 2f)
                                drawLine(color = Color(0xFF10B981), start = b2, end = t2, strokeWidth = 2f)
                                drawLine(color = Color(0xFF10B981), start = b3, end = t3, strokeWidth = 2f)

                                drawLine(color = Color(0xFF10B981), start = t0, end = t1, strokeWidth = 1.5f)
                                drawLine(color = Color(0xFF10B981), start = t1, end = t2, strokeWidth = 1.5f)
                                drawLine(color = Color(0xFF10B981), start = t2, end = t3, strokeWidth = 1.5f)
                                drawLine(color = Color(0xFF10B981), start = t3, end = t0, strokeWidth = 1.5f)
                            }
                        }

                        // 3. Back-to-front depth sort for walls on this floor
                        val sortedFloorWalls = floorWalls.sortedByDescending { wc ->
                            val midX = (wc.x1 + wc.x2) / 2f
                            val midY = (wc.y1 + wc.y2) / 2f
                            midX * sin(yawRad) + midY * cos(yawRad)
                        }

                        sortedFloorWalls.forEach { wc ->
                            val wallAngle = atan2(wc.y2 - wc.y1, wc.x2 - wc.x1)
                            val wallWidthM = if (wc.isExterior) baseBlockWidth else min(baseBlockWidth, 0.15f)
                            val doorW = wc.doorWidthM
                            val doorH = wc.doorHeightM
                            val windowW = wc.windowWidthM
                            val windowH = wc.windowHeightM

                            if (useFullPlanPanels) {
                                drawArchitecturalWallPanel3D(
                                    wc = wc,
                                    wallThicknessM = wallWidthM,
                                    blockLengthM = blockLength,
                                    blockHeightM = blockHeight,
                                    wallAngle = wallAngle,
                                    doorW = doorW,
                                    doorH = doorH,
                                    windowW = windowW,
                                    windowH = windowH,
                                    sillHeight = sillHeight,
                                    yaw = yawAngle,
                                    pitch = pitchAngle,
                                    scale = scale,
                                    cx = centerX,
                                    cy = centerY,
                                    skipBondLines = skipDenseBondLines
                                )
                            } else {
                                val cols = (wc.length / blockLength + 0.5f).toInt().coerceIn(4, 42)
                                val rows = (wc.height / blockHeight + 0.5f).toInt().coerceIn(3, 18)

                                val visualBlockLength = wc.length / cols
                                val visualBlockHeight = wc.height / rows
                                val cosTh = cos(wallAngle)
                                val sinTh = sin(wallAngle)

                                val halfDoorT = (doorW / wc.length) / 2f
                                val halfWinT = (windowW / wc.length) / 2f

                                for (r in 0 until rows) {
                                    val isOddRow = r % 2 == 1
                                    val activeCols = if (isOddRow) cols + 1 else cols
                                    val localZ = (r + 0.5f) * visualBlockHeight
                                    val blockZ = wc.baseZ + localZ

                                    for (c in 0 until activeCols) {
                                        val tNorm = if (isOddRow) {
                                            when (c) {
                                                0 -> 0.25f / cols
                                                cols -> (cols - 0.25f) / cols
                                                else -> c.toFloat() / cols
                                            }
                                        } else {
                                            (c + 0.5f) / cols
                                        }

                                        val inDoor = wc.doorTs.any { dt ->
                                            tNorm in (dt - halfDoorT)..(dt + halfDoorT) && localZ <= doorH
                                        }
                                        val inWindow = wc.windowTs.any { wt ->
                                            tNorm in (wt - halfWinT)..(wt + halfWinT) &&
                                                localZ >= sillHeight && localZ <= sillHeight + windowH
                                        }
                                        if (inDoor || inWindow) continue

                                        val bx = wc.x1 + tNorm * (wc.x2 - wc.x1)
                                        val by = wc.y1 + tNorm * (wc.y2 - wc.y1)
                                        val bz = blockZ

                                        val hw = (if (isOddRow && (c == 0 || c == cols)) visualBlockLength / 4f else visualBlockLength / 2f) - 0.0015f
                                        val ht = wallWidthM / 2f
                                        val hh = visualBlockHeight / 2f - 0.0015f

                                        val corners3D = arrayOf(
                                            Point3D(bx - hw * cosTh + ht * sinTh, by - hw * sinTh - ht * cosTh, bz - hh),
                                            Point3D(bx + hw * cosTh + ht * sinTh, by + hw * sinTh - ht * cosTh, bz - hh),
                                            Point3D(bx + hw * cosTh - ht * sinTh, by + hw * sinTh + ht * cosTh, bz - hh),
                                            Point3D(bx - hw * cosTh - ht * sinTh, by - hw * sinTh + ht * cosTh, bz - hh),
                                            Point3D(bx - hw * cosTh + ht * sinTh, by - hw * sinTh - ht * cosTh, bz + hh),
                                            Point3D(bx + hw * cosTh + ht * sinTh, by + hw * sinTh - ht * cosTh, bz + hh),
                                            Point3D(bx + hw * cosTh - ht * sinTh, by + hw * sinTh + ht * cosTh, bz + hh),
                                            Point3D(bx - hw * cosTh - ht * sinTh, by - hw * sinTh + ht * cosTh, bz + hh)
                                        )

                                        val proj = corners3D.map { projectPoint3D(it, yawAngle, pitchAngle, scale, centerX, centerY) }

                                        val topFace = Path().apply {
                                            moveTo(proj[4].x, proj[4].y)
                                            drawLineTo(proj[5]); drawLineTo(proj[6]); drawLineTo(proj[7]); close()
                                        }
                                        val frontFace = Path().apply {
                                            moveTo(proj[0].x, proj[0].y)
                                            drawLineTo(proj[1]); drawLineTo(proj[5]); drawLineTo(proj[4]); close()
                                        }
                                        val sideFace = Path().apply {
                                            moveTo(proj[1].x, proj[1].y)
                                            drawLineTo(proj[2]); drawLineTo(proj[6]); drawLineTo(proj[5]); close()
                                        }

                                        val solidFill = if (wc.isExterior) {
                                            if (wc.index == 0) Color(0xFF1E293B) else Color(0xFF283548)
                                        } else {
                                            Color(0xFF334155)
                                        }
                                        val edgeColor = if (wc.isExterior) Color(0xFF38BDF8) else Color(0xFF94A3B8)

                                        drawPath(frontFace, color = solidFill)
                                        drawPath(
                                            sideFace,
                                            color = Color(solidFill.red * 0.8f, solidFill.green * 0.8f, solidFill.blue * 0.8f, 1f)
                                        )
                                        drawPath(
                                            topFace,
                                            color = Color(
                                                (solidFill.red * 1.15f).coerceIn(0f, 1f),
                                                (solidFill.green * 1.15f).coerceIn(0f, 1f),
                                                (solidFill.blue * 1.15f).coerceIn(0f, 1f),
                                                1f
                                            )
                                        )

                                        drawPath(frontFace, color = edgeColor, style = Stroke(width = 1f))
                                        drawPath(topFace, color = edgeColor, style = Stroke(width = 0.7f))

                                        if (scale >= 25.0f && hw > visualBlockLength / 3f) {
                                            val c1_3d = Point3D(bx - hw * 0.45f * cosTh, by - hw * 0.45f * sinTh, bz + hh)
                                            val c2_3d = Point3D(bx + hw * 0.45f * cosTh, by + hw * 0.45f * sinTh, bz + hh)
                                            val cw = hw * 0.25f
                                            val ct = ht * 0.50f
                                            val cell1 = arrayOf(
                                                Point3D(c1_3d.x - cw * cosTh + ct * sinTh, c1_3d.y - cw * sinTh - ct * cosTh, c1_3d.z),
                                                Point3D(c1_3d.x + cw * cosTh + ct * sinTh, c1_3d.y + cw * sinTh - ct * cosTh, c1_3d.z),
                                                Point3D(c1_3d.x + cw * cosTh - ct * sinTh, c1_3d.y + cw * sinTh + ct * cosTh, c1_3d.z),
                                                Point3D(c1_3d.x - cw * cosTh - ct * sinTh, c1_3d.y - cw * sinTh + ct * cosTh, c1_3d.z)
                                            ).map { projectPoint3D(it, yawAngle, pitchAngle, scale, centerX, centerY) }
                                            val cell2 = arrayOf(
                                                Point3D(c2_3d.x - cw * cosTh + ct * sinTh, c2_3d.y - cw * sinTh - ct * cosTh, c2_3d.z),
                                                Point3D(c2_3d.x + cw * cosTh + ct * sinTh, c2_3d.y + cw * sinTh - ct * cosTh, c2_3d.z),
                                                Point3D(c2_3d.x + cw * cosTh - ct * sinTh, c2_3d.y + cw * sinTh + ct * cosTh, c2_3d.z),
                                                Point3D(c2_3d.x - cw * cosTh - ct * sinTh, c2_3d.y - cw * sinTh + ct * cosTh, c2_3d.z)
                                            ).map { projectPoint3D(it, yawAngle, pitchAngle, scale, centerX, centerY) }

                                            val cellPath1 = Path().apply {
                                                moveTo(cell1[0].x, cell1[0].y); cell1.forEach { drawLineTo(it) }; close()
                                            }
                                            val cellPath2 = Path().apply {
                                                moveTo(cell2[0].x, cell2[0].y); cell2.forEach { drawLineTo(it) }; close()
                                            }
                                            drawPath(cellPath1, color = Color(0xFF0F172A))
                                            drawPath(cellPath2, color = Color(0xFF0F172A))
                                            drawPath(cellPath1, color = edgeColor.copy(alpha = 0.5f), style = Stroke(width = 0.5f))
                                            drawPath(cellPath2, color = edgeColor.copy(alpha = 0.5f), style = Stroke(width = 0.5f))
                                        }
                                    }
                                }
                            }

                            // Render ALL door frames along this wall
                            wc.doorTs.forEach { dt ->
                                draw3DOpeningFrame(
                                    startX = wc.x1 + dt * (wc.x2 - wc.x1),
                                    startY = wc.y1 + dt * (wc.y2 - wc.y1),
                                    baseZ = wc.baseZ,
                                    height = min(doorH, wc.height - 0.1f).coerceAtLeast(0.4f),
                                    width = min(doorW, wc.length * 0.8f),
                                    theta = wallAngle,
                                    isDoor = true,
                                    yaw = yawAngle,
                                    pitch = pitchAngle,
                                    scale = scale,
                                    cx = centerX,
                                    cy = centerY,
                                    drawScope = this
                                )
                            }

                            // Render ALL window frames along this wall
                            wc.windowTs.forEach { wt ->
                                draw3DOpeningFrame(
                                    startX = wc.x1 + wt * (wc.x2 - wc.x1),
                                    startY = wc.y1 + wt * (wc.y2 - wc.y1),
                                    baseZ = wc.baseZ + sillHeight.coerceAtMost((wc.height - 0.5f).coerceAtLeast(0.1f)),
                                    height = min(windowH, (wc.height - sillHeight).coerceAtLeast(0.3f)),
                                    width = min(windowW, wc.length * 0.75f),
                                    theta = wallAngle,
                                    isDoor = false,
                                    yaw = yawAngle,
                                    pitch = pitchAngle,
                                    scale = scale,
                                    cx = centerX,
                                    cy = centerY,
                                    drawScope = this
                                )
                            }

                            // Wall annotation label (concise on crowded / multi-storey plans)
                            val showLabel = when {
                                activeWallTab > 0 -> true
                                visibleFloorCount > 1 && !wc.isExterior -> false
                                wallsToDraw.size <= 6 -> true
                                else -> wc.isExterior || wc.length >= 2.8f
                            }
                            if (showLabel) {
                                val textPt = projectPoint3D(
                                    Point3D((wc.x1 + wc.x2) / 2f, (wc.y1 + wc.y2) / 2f, wc.baseZ + wc.height + 0.30f),
                                    yawAngle, pitchAngle, scale, centerX, centerY
                                )
                                val labelStr = if (wallsToDraw.size > 6 && activeWallTab == 0) {
                                    "W${wc.index + 1}: ${wc.length}m"
                                } else {
                                    "W${wc.index + 1}: ${wc.length}×${wc.height}m"
                                }
                                drawContext.canvas.nativeCanvas.drawText(
                                    labelStr,
                                    textPt.x,
                                    textPt.y,
                                    if (wc.isExterior) cyanTextPaint else whiteTextPaint
                                )
                            }

                            if (activeWallTab > 0) {
                                val rulerZ = wc.baseZ - 0.3f
                                val drStart = projectPoint3D(Point3D(wc.x1, wc.y1, rulerZ), yawAngle, pitchAngle, scale, centerX, centerY)
                                val drEnd = projectPoint3D(Point3D(wc.x2, wc.y2, rulerZ), yawAngle, pitchAngle, scale, centerX, centerY)

                                drawLine(color = Color(0xFF34D399), start = drStart, end = drEnd, strokeWidth = 2f)
                                drawLine(color = Color(0xFF34D399), start = Offset(drStart.x, drStart.y - 10f), end = Offset(drStart.x, drStart.y + 10f), strokeWidth = 3f)
                                drawLine(color = Color(0xFF34D399), start = Offset(drEnd.x, drEnd.y - 10f), end = Offset(drEnd.x, drEnd.y + 10f), strokeWidth = 3f)

                                val midX = (drStart.x + drEnd.x) / 2
                                val midY = (drStart.y + drEnd.y) / 2 + 25f
                                drawContext.canvas.nativeCanvas.drawText("Dimension L: ${wc.length}m", midX, midY, cyanTextPaint)
                            }
                        }
                    }

                    // AutoCAD Viewport Compass
                    val compassX = 55f
                    val compassY = canvasHeight - 55f
                    val compassScale = 35f

                    val oPt = Offset(compassX, compassY)
                    val xPt = projectPoint3D(Point3D(1f, 0f, 0f), yawAngle, pitchAngle, compassScale, 0f, 0f)
                    val yPt = projectPoint3D(Point3D(0f, 1f, 0f), yawAngle, pitchAngle, compassScale, 0f, 0f)
                    val zPt = projectPoint3D(Point3D(0f, 0f, 1f), yawAngle, pitchAngle, compassScale, 0f, 0f)

                    drawLine(color = Color(0xFFEF4444), start = oPt, end = Offset(compassX + xPt.x, compassY + xPt.y), strokeWidth = 3f)
                    drawContext.canvas.nativeCanvas.drawText("X", compassX + xPt.x + 12f, compassY + xPt.y + 6f, Paint().apply {
                        color = android.graphics.Color.RED; textSize = 18f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                    })

                    drawLine(color = Color(0xFF22C55E), start = oPt, end = Offset(compassX + yPt.x, compassY + yPt.y), strokeWidth = 3f)
                    drawContext.canvas.nativeCanvas.drawText("Y", compassX + yPt.x + 12f, compassY + yPt.y - 6f, Paint().apply {
                        color = android.graphics.Color.GREEN; textSize = 18f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                    })

                    drawLine(color = Color(0xFF06B6D4), start = oPt, end = Offset(compassX + zPt.x, compassY + zPt.y), strokeWidth = 3f)
                    drawContext.canvas.nativeCanvas.drawText("Z", compassX + zPt.x - 4f, compassY + zPt.y - 12f, Paint().apply {
                        color = android.graphics.Color.CYAN; textSize = 18f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                    })
                }

                // Float Zoom Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .background(Color(0xE60F172A), RoundedCornerShape(8.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = {
                            zoomFactor = (zoomFactor + 0.15f).coerceIn(0.25f, 5.0f)
                            lastInteractionTime = System.currentTimeMillis()
                            isAutoRotating = false
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Text("➕", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f), thickness = 1.dp, modifier = Modifier.width(20.dp))
                    IconButton(
                        onClick = {
                            zoomFactor = (zoomFactor - 0.15f).coerceIn(0.25f, 5.0f)
                            lastInteractionTime = System.currentTimeMillis()
                            isAutoRotating = false
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Text("➖", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f), thickness = 1.dp, modifier = Modifier.width(20.dp))
                    IconButton(
                        onClick = {
                            zoomFactor = 1.0f
                            yawAngle = if (hasSpatialPlan) 25f else 45f
                            pitchAngle = if (hasSpatialPlan) 40f else 30f
                            lastInteractionTime = System.currentTimeMillis()
                            isAutoRotating = true
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Text("🔄", color = Color.White, fontSize = 11.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val totalDoors = walls.sumOf { it.doorCount }
            val totalWindows = walls.sumOf { it.windowCount }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendBadge(name = "Blocks ($totalBlocks pcs)", color = Color(0xFF38BDF8))
                if (totalDoors > 0 || totalWindows > 0) {
                    LegendBadge(name = "Doors/Windows", color = Color(0xFFFBBF24))
                }
                if (walls.size > 1) {
                    LegendBadge(name = "Columns", color = Color(0xFF10B981))
                }
            }
        }
    }
}

private fun DrawScope.drawArchitecturalWallPanel3D(
    wc: WallConfig,
    wallThicknessM: Float,
    blockLengthM: Float,
    blockHeightM: Float,
    wallAngle: Float,
    doorW: Float,
    doorH: Float,
    windowW: Float,
    windowH: Float,
    sillHeight: Float,
    yaw: Float,
    pitch: Float,
    scale: Float,
    cx: Float,
    cy: Float,
    skipBondLines: Boolean = false
) {
    val halfT = wallThicknessM / 2f
    val cosTh = cos(wallAngle)
    val sinTh = sin(wallAngle)
    val dx = wc.x2 - wc.x1
    val dy = wc.y2 - wc.y1

    val halfDoorT = ((doorW / wc.length) / 2f).coerceAtMost(0.35f)
    val halfWinT = ((windowW / wc.length) / 2f).coerceAtMost(0.35f)

    // Collect opening bays along normalized t in [0..1]
    data class Bay(val tStart: Float, val tEnd: Float, val zBottom: Float, val zTop: Float)
    val bays = mutableListOf<Bay>()
    wc.doorTs.forEach { dt ->
        bays.add(
            Bay(
                tStart = (dt - halfDoorT).coerceIn(0.02f, 0.98f),
                tEnd = (dt + halfDoorT).coerceIn(0.02f, 0.98f),
                zBottom = 0f,
                zTop = min(doorH, wc.height - 0.1f).coerceAtLeast(0.4f)
            )
        )
    }
    wc.windowTs.forEach { wt ->
        val zBot = sillHeight.coerceAtMost((wc.height - 0.5f).coerceAtLeast(0.1f))
        val zTop = min(zBot + windowH, wc.height - 0.1f).coerceAtLeast(zBot + 0.3f)
        bays.add(
            Bay(
                tStart = (wt - halfWinT).coerceIn(0.02f, 0.98f),
                tEnd = (wt + halfWinT).coerceIn(0.02f, 0.98f),
                zBottom = zBot,
                zTop = zTop
            )
        )
    }

    val sortedBays = bays.sortedBy { it.tStart }

    val solidFill = if (wc.isExterior) Color(0xFF1E293B) else Color(0xFF334155)
    val backFill = Color(solidFill.red * 0.72f, solidFill.green * 0.72f, solidFill.blue * 0.72f, 1f)
    val topFill = Color(
        (solidFill.red * 1.25f).coerceIn(0f, 1f),
        (solidFill.green * 1.25f).coerceIn(0f, 1f),
        (solidFill.blue * 1.25f).coerceIn(0f, 1f),
        1f
    )
    val edgeColor = if (wc.isExterior) Color(0xFF38BDF8) else Color(0xFF94A3B8)
    val bondLineColor = if (wc.isExterior) {
        Color(0xFF7DD3FC).copy(alpha = 0.56f)
    } else {
        Color(0xFFCBD5E1).copy(alpha = 0.48f)
    }

    fun drawBox3D(tA: Float, tB: Float, zA: Float, zB: Float) {
        if (tB - tA <= 0.005f || zB - zA <= 0.05f) return
        val worldZA = wc.baseZ + zA
        val worldZB = wc.baseZ + zB
        val ax = wc.x1 + tA * dx
        val ay = wc.y1 + tA * dy
        val bx = wc.x1 + tB * dx
        val by = wc.y1 + tB * dy

        val p = arrayOf(
            Point3D(ax + halfT * sinTh, ay - halfT * cosTh, worldZA),
            Point3D(bx + halfT * sinTh, by - halfT * cosTh, worldZA),
            Point3D(bx - halfT * sinTh, by + halfT * cosTh, worldZA),
            Point3D(ax - halfT * sinTh, ay + halfT * cosTh, worldZA),
            Point3D(ax + halfT * sinTh, ay - halfT * cosTh, worldZB),
            Point3D(bx + halfT * sinTh, by - halfT * cosTh, worldZB),
            Point3D(bx - halfT * sinTh, by + halfT * cosTh, worldZB),
            Point3D(ax - halfT * sinTh, ay + halfT * cosTh, worldZB)
        ).map { projectPoint3D(it, yaw, pitch, scale, cx, cy) }

        val front = Path().apply { moveTo(p[0].x, p[0].y); drawLineTo(p[1]); drawLineTo(p[5]); drawLineTo(p[4]); close() }
        val back = Path().apply { moveTo(p[3].x, p[3].y); drawLineTo(p[2]); drawLineTo(p[6]); drawLineTo(p[7]); close() }
        val leftEnd = Path().apply { moveTo(p[0].x, p[0].y); drawLineTo(p[3]); drawLineTo(p[7]); drawLineTo(p[4]); close() }
        val rightEnd = Path().apply { moveTo(p[1].x, p[1].y); drawLineTo(p[2]); drawLineTo(p[6]); drawLineTo(p[5]); close() }
        val top = Path().apply { moveTo(p[4].x, p[4].y); drawLineTo(p[5]); drawLineTo(p[6]); drawLineTo(p[7]); close() }

        drawPath(back, color = backFill)
        drawPath(leftEnd, color = backFill)
        drawPath(rightEnd, color = backFill)
        drawPath(front, color = solidFill)
        drawPath(top, color = topFill)

        if (!skipBondLines) {
            val courseStep = when {
                scale >= 11f -> blockHeightM
                scale >= 6.5f -> blockHeightM * 2f
                else -> blockHeightM * 3f
            }
            val vertStep = when {
                scale >= 14f -> blockLengthM
                scale >= 8f -> blockLengthM * 2f
                else -> blockLengthM * 3f
            }
            val segLenM = (tB - tA) * wc.length
            val hStroke = if (scale < 8f) 0.95f else 1.15f
            val vStroke = if (scale < 8f) 0.78f else 0.95f

            fun drawFaceJoints(sign: Float, faceAlpha: Float) {
                val fc = bondLineColor.copy(alpha = bondLineColor.alpha * faceAlpha)
                var courseIdx = 0
                var zCourse = worldZA
                while (zCourse < worldZB - 0.02f) {
                    val zNext = minOf(zCourse + courseStep, worldZB)
                    if (zCourse > worldZA + 0.02f) {
                        val cStart = projectPoint3D(Point3D(ax + sign * halfT * sinTh, ay - sign * halfT * cosTh, zCourse), yaw, pitch, scale, cx, cy)
                        val cEnd = projectPoint3D(Point3D(bx + sign * halfT * sinTh, by - sign * halfT * cosTh, zCourse), yaw, pitch, scale, cx, cy)
                        drawLine(color = fc, start = cStart, end = cEnd, strokeWidth = hStroke)
                    }
                    if (segLenM > vertStep * 0.45f) {
                        val stagger = if (courseIdx % 2 == 1) vertStep * 0.5f else 0f
                        var s = stagger
                        while (s < segLenM - 0.1f) {
                            if (s > 0.1f) {
                                val tFrac = tA + (s / wc.length)
                                val vx = wc.x1 + tFrac * dx
                                val vy = wc.y1 + tFrac * dy
                                val vBot = projectPoint3D(Point3D(vx + sign * halfT * sinTh, vy - sign * halfT * cosTh, zCourse), yaw, pitch, scale, cx, cy)
                                val vTop = projectPoint3D(Point3D(vx + sign * halfT * sinTh, vy - sign * halfT * cosTh, zNext), yaw, pitch, scale, cx, cy)
                                drawLine(color = fc.copy(alpha = fc.alpha * 0.9f), start = vBot, end = vTop, strokeWidth = vStroke)
                            }
                            s += vertStep
                        }
                    }
                    zCourse += courseStep
                    courseIdx++
                }
            }
            // Draw joints on BOTH front and back faces so rotating around multi-storey views always shows mortar lines
            drawFaceJoints(1f, 1.0f)
            drawFaceJoints(-1f, 0.72f)
        }

        drawPath(front, color = edgeColor, style = Stroke(width = 1.25f))
        drawPath(back, color = edgeColor.copy(alpha = 0.62f), style = Stroke(width = 0.95f))
        drawPath(top, color = edgeColor, style = Stroke(width = 1.15f))
    }

    var cursorT = 0f
    sortedBays.forEach { bay ->
        val bayStart = bay.tStart.coerceAtLeast(cursorT)
        val bayEnd = bay.tEnd.coerceAtLeast(bayStart)
        if (bayStart > cursorT + 0.005f) {
            drawBox3D(cursorT, bayStart, 0f, wc.height)
        }
        if (bay.zBottom > 0.05f) {
            drawBox3D(bayStart, bayEnd, 0f, bay.zBottom)
        }
        if (bay.zTop < wc.height - 0.05f) {
            drawBox3D(bayStart, bayEnd, bay.zTop, wc.height)
        }
        cursorT = max(cursorT, bayEnd)
    }
    if (cursorT < 1f - 0.005f) {
        drawBox3D(cursorT, 1f, 0f, wc.height)
    }
}

private fun Path.drawLineTo(offset: Offset) {
    lineTo(offset.x, offset.y)
}

private fun draw3DOpeningFrame(
    startX: Float,
    startY: Float,
    baseZ: Float,
    height: Float,
    width: Float,
    theta: Float,
    isDoor: Boolean,
    yaw: Float,
    pitch: Float,
    scale: Float,
    cx: Float,
    cy: Float,
    drawScope: DrawScope
) {
    val hW = width / 2f
    val cosTh = cos(theta)
    val sinTh = sin(theta)

    val x1 = startX - hW * cosTh
    val y1 = startY - hW * sinTh
    val x2 = startX + hW * cosTh
    val y2 = startY + hW * sinTh

    val pBaseLeft = projectPoint3D(Point3D(x1, y1, baseZ), yaw, pitch, scale, cx, cy)
    val pBaseRight = projectPoint3D(Point3D(x2, y2, baseZ), yaw, pitch, scale, cx, cy)
    val pTopLeft = projectPoint3D(Point3D(x1, y1, baseZ + height), yaw, pitch, scale, cx, cy)
    val pTopRight = projectPoint3D(Point3D(x2, y2, baseZ + height), yaw, pitch, scale, cx, cy)

    val frameColor = if (isDoor) Color(0xFFFBBF24) else Color(0xFFF59E0B)

    drawScope.drawLine(color = frameColor, start = pBaseLeft, end = pTopLeft, strokeWidth = 3f)
    drawScope.drawLine(color = frameColor, start = pBaseRight, end = pTopRight, strokeWidth = 3f)
    drawScope.drawLine(color = frameColor, start = pTopLeft, end = pTopRight, strokeWidth = 3.5f)
    if (!isDoor) {
        drawScope.drawLine(color = frameColor, start = pBaseLeft, end = pBaseRight, strokeWidth = 2.5f)
    } else {
        val leafPt = projectPoint3D(Point3D(startX, startY, baseZ + height), yaw, pitch, scale, cx, cy)
        drawScope.drawLine(color = frameColor.copy(alpha = 0.5f), start = leafPt, end = pBaseLeft, strokeWidth = 1.5f)
        drawScope.drawLine(color = frameColor.copy(alpha = 0.5f), start = leafPt, end = pBaseRight, strokeWidth = 1.5f)
    }
}

@Composable
fun DimensionBadge(label: String, value: String) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp
        )
    }
}

@Composable
fun LegendBadge(name: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Text(
            text = name,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.9f),
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
        )
    }
}

@Composable
fun CustomWallTabChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
            contentColor = if (selected) Color.Black else Color.White
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.padding(horizontal = 2.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text = label, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
