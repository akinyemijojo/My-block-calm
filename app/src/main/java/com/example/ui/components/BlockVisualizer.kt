package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import com.example.data.local.entity.BlockProject
import android.graphics.Paint
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.atan2
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import kotlinx.coroutines.delay
import com.example.data.local.entity.ParsedWall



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

                // Scale down actual millimeters to fit inside canvas gracefully
                val baseScale = 0.38f
                val l = (lengthMm * baseScale).toFloat()
                val w = (widthMm * baseScale * 1.6f).toFloat() // emphasize width for 3D visibility
                val h = (heightMm * baseScale).toFloat()

                // Perspective angles (Standard Isometric 30 degrees)
                val cos30 = cos(Math.toRadians(30.0)).toFloat()
                val sin30 = sin(Math.toRadians(30.0)).toFloat()

                // Calculate 3D points
                val p0 = Offset(centerX, centerY) // Bottom-Center
                val p1 = Offset(centerX + (l * cos30), centerY - (l * sin30)) // Bottom-Right (rotated mathematically)
                val p2 = Offset(centerX - (w * cos30), centerY - (w * sin30)) // Bottom-Left
                val p3 = Offset(centerX, centerY - h) // Top-Center
                val p4 = Offset(p1.x, p1.y - h) // Top-Right
                val p5 = Offset(p2.x, p2.y - h) // Top-Left
                val p6 = Offset(centerX + (l * cos30) - (w * cos30), centerY - (l * sin30) - (w * sin30)) // Bottom-Back
                val p7 = Offset(p6.x, p6.y - h) // Top-Back

                // Modern tech slate blue palette
                val leftFaceColor = Color(0xFF2E384E)       // Deeper slate blue-black for left face
                val rightFaceColor = Color(0xFF1B2230)      // Midnight black-blue shadow for right face
                val topFaceColor = Color(0xFF475569)        // Sleek metallic grey for top face
                val wireframePrimary = Color(0xFF3B82F6)    // Glowing electric blue for outline edge
                val wireframeSecondary = Color(0xFF94A3B8)  // Light Slate Grey
                val shadowColor = Color(0x33000000)

                // 0. Floor Projection Shadow
                val floorShadow = Path().apply {
                    moveTo(p0.x, p0.y + 10f)
                    lineTo(p1.x + 10f, p1.y + 10f)
                    lineTo(p6.x, p6.y + 10f)
                    lineTo(p2.x - 10f, p2.y + 10f)
                    close()
                }
                drawPath(floorShadow, color = shadowColor)

                // 1. Draw Left Face
                val leftFace = Path().apply {
                    moveTo(p0.x, p0.y)
                    lineTo(p2.x, p2.y)
                    lineTo(p5.x, p5.y)
                    lineTo(p3.x, p3.y)
                    close()
                }
                drawPath(leftFace, color = leftFaceColor)

                // 2. Draw Right Face
                val rightFace = Path().apply {
                    moveTo(p0.x, p0.y)
                    lineTo(p1.x, p1.y)
                    lineTo(p4.x, p4.y)
                    lineTo(p3.x, p3.y)
                    close()
                }
                drawPath(rightFace, color = rightFaceColor)

                // 3. Draw Top Face
                val topFace = Path().apply {
                    moveTo(p3.x, p3.y)
                    lineTo(p4.x, p4.y)
                    lineTo(p7.x, p7.y)
                    lineTo(p5.x, p5.y)
                    close()
                }
                drawPath(topFace, color = topFaceColor)

                // 4. Draw Hollow Cores using coordinate-mapped isometric perspective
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

                // Inner core shadows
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

                // 5. Draw Glowing Wireframe highlights
                drawPath(leftFace, color = wireframePrimary, style = Stroke(width = 3f))
                drawPath(rightFace, color = wireframePrimary, style = Stroke(width = 3f))
                drawPath(topFace, color = wireframeSecondary, style = Stroke(width = 2f))
                
                // Draw white highlights
                drawLine(color = Color.White, start = p3, end = p0, strokeWidth = 2.5f)
                drawLine(color = Color.White, start = p3, end = p5, strokeWidth = 1.5f)
                drawLine(color = Color.White, start = p3, end = p4, strokeWidth = 1.5f)

                // Annotations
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

/**
 * Beautiful, interactive CAD mockup architectural visualizer for stacked/individual walls.
 * Renders blueprints complete with dynamic measured hatch marks and dimensions on-canvas.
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
    // Keep track of which wall we are visualizing
    var activeWallTab by remember { mutableStateOf(0) } // 0 = Completed Building Frame, 1+ = Closeup of Wall 1, Wall 2...

    // 3D Orbit Camera angles
    var yawAngle by remember { mutableStateOf(45f) }
    var pitchAngle by remember { mutableStateOf(30f) }
    var isAutoRotating by remember { mutableStateOf(true) }

    // Interactive CAD zoom scaling factor (with dynamic anim)
    var zoomFactor by remember { mutableStateOf(1.0f) }
    val animatedZoom by animateFloatAsState(
        targetValue = zoomFactor,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "zoomAnim"
    )

    // Keeps track of physical interactions to trigger auto-rotation on idling (5 sec inactivity)
    var lastInteractionTime by remember { mutableStateOf(System.currentTimeMillis()) }

    val walls = project?.getParsedWalls(wallCount) ?: List(wallCount) { idx ->
        ParsedWall(
            length = if (wallLength > 0.0) wallLength else 15.0,
            height = if (wallHeight > 0.0) wallHeight else 3.0,
            doorCount = if (idx == 0) doorCount else 0,
            windowCount = if (idx == 0) windowCount else 0
        )
    }

    // Auto-rotation idle observer. Restarts spinning after 5 seconds of absolute silence!
    LaunchedEffect(lastInteractionTime) {
        delay(5000)
        isAutoRotating = true
    }

    // Auto Rotation Controller
    LaunchedEffect(isAutoRotating) {
        if (isAutoRotating) {
            while (true) {
                withFrameMillis {
                    yawAngle = (yawAngle + 0.35f) % 360f
                }
            }
        }
    }

    // 3D structural layout geometry math helper
    data class Point3D(val x: Float, val y: Float, val z: Float)

    fun projectPoint(p: Point3D, yaw: Float, pitch: Float, scale: Float, cx: Float, cy: Float): Offset {
        val yawRad = Math.toRadians(yaw.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitch.toDouble()).toFloat()

        // 1. Rotate around Z-axis (Yaw rotation)
        val xRot = p.x * cos(yawRad) - p.y * sin(yawRad)
        val yRot = p.x * sin(yawRad) + p.y * cos(yawRad)

        // 2. Rotate around X-axis (Pitch / Tilt rotation)
        val zRot = p.z
        val yDoubleRot = yRot * cos(pitchRad) - zRot * sin(pitchRad)
        val zDoubleRot = yRot * sin(pitchRad) + zRot * cos(pitchRad)

        return Offset(
            cx + xRot * scale,
            cy - zDoubleRot * scale
        )
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0F172A)) // High-contrast rich AutoCAD midnight obsidian background
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Title and badge info
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Orion/Prota BIM 3D Structural View",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "Swipe design canvas below to orbit/spin structure",
                        fontSize = 10.sp,
                        color = Color.White.copy(alpha = 0.5f)
                    )
                }
                
                // Active walls count
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF10B981).copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${walls.size} Structural Elements",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF34D399)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Professional CAD Control Bar (Presets & Spin Controls)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Isometric preset view
                    Button(
                        onClick = {
                            yawAngle = 45f
                            pitchAngle = 30f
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
                        Text("📐 3D Isometric", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }

                    // Top plan preset view
                    Button(
                        onClick = {
                            yawAngle = 0f
                            pitchAngle = 80f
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

                    // Front Elevation preset view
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
                        Text("🏢 Front Elevation", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Auto-Rotation Toggle Chip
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
            
            // Wall view structural tabs
            if (walls.size > 1) {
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
                        label = "🏠 Enclosed Framework View",
                        onClick = { activeWallTab = 0 }
                    )
                    
                    walls.forEachIndexed { idx, pair ->
                        CustomWallTabChip(
                            selected = activeWallTab == idx + 1,
                            label = "🧱 Wall ${idx + 1} (${pair.length}x${pair.height}m)",
                            onClick = { activeWallTab = idx + 1 }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // The main interactive 3D WebGL-style architectural viewport card!
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        // Support direct dragging and pinching to zoom on the viewport!
                        .pointerInput(Unit) {
                            detectTransformGestures { centroid, pan, zoom, rotation ->
                                isAutoRotating = false
                                lastInteractionTime = System.currentTimeMillis()
                                yawAngle = (yawAngle + pan.x * 0.45f) % 360f
                                pitchAngle = (pitchAngle - pan.y * 0.45f).coerceIn(4f, 86f)
                                zoomFactor = (zoomFactor * zoom).coerceIn(0.2f, 5.0f)
                            }
                        }
                ) {
                val canvasWidth = size.width
                val canvasHeight = size.height
                val centerX = canvasWidth / 2f
                val centerY = canvasHeight / 2f + 10f

                // Find maximum architectural dimensions for automated proportional screen fitting
                val wallMaxL = walls.maxOfOrNull { it.length } ?: 12.0
                val wallMaxH = walls.maxOfOrNull { it.height } ?: 3.0
                val roomDepthD = (wallMaxL * 0.55).coerceIn(3.0, 7.0) // opposite walls spacing

                // Standard bounds
                val boundX = (wallMaxL / 2.0).toFloat()
                val boundY = (roomDepthD / 2.0).toFloat()
                val boundZ = wallMaxH.toFloat()

                // Adaptive scale: Fits the entire multi-wall structure inside the user screen, scaled by animated zoom factor
                val maxSpatialVal = maxOf(boundX * 1.8f, boundY * 1.8f, boundZ)
                val scale = ((canvasWidth * 0.38f) / maxSpatialVal) * animatedZoom

                // Render background CAD Grid in 3D perspective plane
                val gridAlpha = 0.08f
                val gridPaint = Paint().apply {
                    color = android.graphics.Color.DKGRAY
                    strokeWidth = 1f
                }
                
                // Draw 3D floor layout grid lines below the structure
                val gridSize = maxOf(boundX * 1.5f, 5f)
                val idealGridStep = if (gridSize > 0) (gridSize * 2f / 20f) else 1.0f
                val gridStep = when {
                    idealGridStep <= 1.0f -> 1.0f
                    idealGridStep <= 5.0f -> 5.0f
                    idealGridStep <= 10.0f -> 10.0f
                    idealGridStep <= 50.0f -> 50.0f
                    idealGridStep <= 100.0f -> 100.0f
                    idealGridStep <= 500.0f -> 500.0f
                    idealGridStep <= 1000.0f -> 1000.0f
                    else -> kotlin.math.ceil(idealGridStep / 1000f) * 1000f
                }
                
                // Grid lines parallel to X
                var gi = -gridSize
                while (gi <= gridSize) {
                    val pStart = Point3D(gi, -gridSize, 0f)
                    val pEnd = Point3D(gi, gridSize, 0f)
                    val off1 = projectPoint(pStart, yawAngle, pitchAngle, scale, centerX, centerY)
                    val off2 = projectPoint(pEnd, yawAngle, pitchAngle, scale, centerX, centerY)
                    drawLine(color = Color(0xFF0EA5E9).copy(alpha = gridAlpha), start = off1, end = off2, strokeWidth = 1f)
                    
                    // Grid lines parallel to Y
                    val pStart2 = Point3D(-gridSize, gi, 0f)
                    val pEnd2 = Point3D(gridSize, gi, 0f)
                    val off3 = projectPoint(pStart2, yawAngle, pitchAngle, scale, centerX, centerY)
                    val off4 = projectPoint(pEnd2, yawAngle, pitchAngle, scale, centerX, centerY)
                    drawLine(color = Color(0xFF0EA5E9).copy(alpha = gridAlpha), start = off3, end = off4, strokeWidth = 1f)
                    
                    gi += gridStep
                }

                // Draw Floor Concrete Base slab Outline
                val slabC1 = Point3D(-boundX - 0.2f, -boundY - 0.2f, 0f)
                val slabC2 = Point3D(boundX + 0.2f, -boundY - 0.2f, 0f)
                val slabC3 = Point3D(boundX + 0.2f, boundY + 0.2f, 0f)
                val slabC4 = Point3D(-boundX - 0.2f, boundY + 0.2f, 0f)

                val s1 = projectPoint(slabC1, yawAngle, pitchAngle, scale, centerX, centerY)
                val s2 = projectPoint(slabC2, yawAngle, pitchAngle, scale, centerX, centerY)
                val s3 = projectPoint(slabC3, yawAngle, pitchAngle, scale, centerX, centerY)
                val s4 = projectPoint(slabC4, yawAngle, pitchAngle, scale, centerX, centerY)

                val slabPath = Path().apply {
                    moveTo(s1.x, s1.y)
                    lineTo(s2.x, s2.y)
                    lineTo(s3.x, s3.y)
                    lineTo(s4.x, s4.y)
                    close()
                }
                drawPath(slabPath, color = Color(0xFF38BDF8).copy(alpha = 0.05f))
                drawPath(slabPath, color = Color(0xFF0284C7).copy(alpha = 0.2f), style = Stroke(width = 1.5f))

                // Determine walls to render based on active tab
                // Each wall defined by start point, end point, height in coordinate meters
                data class WallConfig(
                    val index: Int,
                    val x1: Float, val y1: Float,
                    val x2: Float, val y2: Float,
                    val height: Float,
                    val length: Float,
                    val isActive: Boolean,
                    val doorCount: Int = 0,
                    val windowCount: Int = 0
                )

                val wallsToDraw = mutableListOf<WallConfig>()

                if (activeWallTab == 0 && walls.size > 1) {
                    // COMBINED ENCLOSED BUILDING FRAME VIEW!
                    // This creates opposing walls exactly as requested:
                    // Wall 1 configured on front (opposite to Wall 2 at back)
                    // Wall 3 and 4 configured on left/right sides to close the box beautifully!
                    walls.forEachIndexed { i, wall ->
                        val lengthVal = wall.length.toFloat()
                        val heightVal = wall.height.toFloat()
                        val hX = lengthVal / 2f
                        val dc = wall.doorCount
                        val wc = wall.windowCount

                        when (i) {
                            0 -> { // Front facade
                                wallsToDraw.add(WallConfig(i, -hX, -boundY, hX, -boundY, heightVal, lengthVal, true, dc, wc))
                            }
                            1 -> { // Opposite parallel back facade! Perfect structural layout
                                wallsToDraw.add(WallConfig(i, hX, boundY, -hX, boundY, heightVal, lengthVal, true, dc, wc))
                            }
                            2 -> { // Left connecting wall
                                wallsToDraw.add(WallConfig(i, -boundX, boundY, -boundX, -boundY, heightVal, lengthVal, true, dc, wc))
                            }
                            3 -> { // Right connecting wall
                                wallsToDraw.add(WallConfig(i, boundX, -boundY, boundX, boundY, heightVal, lengthVal, true, dc, wc))
                            }
                            else -> { // Internal structural partition wall
                                val partitionOffsetZ = -boundY * 0.3f
                                wallsToDraw.add(WallConfig(i, -hX, partitionOffsetZ, hX, partitionOffsetZ, heightVal, lengthVal, true, dc, wc))
                            }
                        }
                    }

                    // Render Orion Green corner pillars (Columns) to give structural design feeling!
                    val corners = listOf(
                        Point3D(-boundX, -boundY, 0f),
                        Point3D(boundX, -boundY, 0f),
                        Point3D(boundX, boundY, 0f),
                        Point3D(-boundX, boundY, 0f)
                    )

                    corners.forEach { cc ->
                        val pillarH = boundZ
                        val colW = 0.20f // 200mm square column size

                        // Calculate points for top and bottom of corner column
                        val b0 = projectPoint(Point3D(cc.x - colW, cc.y - colW, 0f), yawAngle, pitchAngle, scale, centerX, centerY)
                        val b1 = projectPoint(Point3D(cc.x + colW, cc.y - colW, 0f), yawAngle, pitchAngle, scale, centerX, centerY)
                        val b2 = projectPoint(Point3D(cc.x + colW, cc.y + colW, 0f), yawAngle, pitchAngle, scale, centerX, centerY)
                        val b3 = projectPoint(Point3D(cc.x - colW, cc.y + colW, 0f), yawAngle, pitchAngle, scale, centerX, centerY)

                        val t0 = projectPoint(Point3D(cc.x - colW, cc.y - colW, pillarH), yawAngle, pitchAngle, scale, centerX, centerY)
                        val t1 = projectPoint(Point3D(cc.x + colW, cc.y - colW, pillarH), yawAngle, pitchAngle, scale, centerX, centerY)
                        val t2 = projectPoint(Point3D(cc.x + colW, cc.y + colW, pillarH), yawAngle, pitchAngle, scale, centerX, centerY)
                        val t3 = projectPoint(Point3D(cc.x - colW, cc.y + colW, pillarH), yawAngle, pitchAngle, scale, centerX, centerY)

                        // Draw emerald concrete column bodies (Structure indicators!)
                        val columnPath = Path().apply {
                            moveTo(b0.x, b0.y)
                            lineTo(b1.x, b1.y)
                            lineTo(b2.x, b2.y)
                            lineTo(b3.x, b3.y)
                            close()
                        }
                        
                        // Vertical pillar edges
                        drawLine(color = Color(0xFF10B981), start = b0, end = t0, strokeWidth = 2f)
                        drawLine(color = Color(0xFF10B981), start = b1, end = t1, strokeWidth = 2f)
                        drawLine(color = Color(0xFF10B981), start = b2, end = t2, strokeWidth = 2f)
                        drawLine(color = Color(0xFF10B981), start = b3, end = t3, strokeWidth = 2f)

                        // Top beam link slab connection
                        drawLine(color = Color(0xFF10B981), start = t0, end = t1, strokeWidth = 1.5f)
                        drawLine(color = Color(0xFF10B981), start = t1, end = t2, strokeWidth = 1.5f)
                        drawLine(color = Color(0xFF10B981), start = t2, end = t3, strokeWidth = 1.5f)
                        drawLine(color = Color(0xFF10B981), start = t3, end = t0, strokeWidth = 1.5f)
                    }

                } else {
                    // SINGLE FOCUS WALL VIEW (Closeup, detail schematic!)
                    val selectedIdx = if (walls.isEmpty()) {
                        0
                    } else if (walls.size == 1) {
                        0
                    } else {
                        (activeWallTab - 1).coerceIn(0, maxOf(0, walls.size - 1))
                    }
                    if (walls.isNotEmpty() && selectedIdx < walls.size) {
                        val focusedWall = walls[selectedIdx]
                        val len = focusedWall.length.toFloat()
                        val h = focusedWall.height.toFloat()
                        wallsToDraw.add(WallConfig(selectedIdx, -len/2, 0f, len/2, 0f, h, len, true, focusedWall.doorCount, focusedWall.windowCount))
                    }
                }

                // Painter's algorithm simple depth sorting to display overlapping walls correctly!
                // Sort walls by their midpoint distance to camera
                val sortedWalls = wallsToDraw.sortedByDescending { wc ->
                    val midX = (wc.x1 + wc.x2) / 2f
                    val midY = (wc.y1 + wc.y2) / 2f
                    val midZ = wc.height / 2f
                    
                    val yawRad = Math.toRadians(yawAngle.toDouble()).toFloat()
                    val pitchRad = Math.toRadians(pitchAngle.toDouble()).toFloat()
                    
                    // Rotated depth position Y coordinate relative to camera projection planes
                    val rotatedY = midX * sin(yawRad) + midY * cos(yawRad)
                    rotatedY
                }

                // Paint values for measurements & symbols
                val whiteTextPaint = Paint().apply {
                    color = android.graphics.Color.WHITE
                    textSize = 24f
                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }

                val cyanTextPaint = Paint().apply {
                    color = android.graphics.Color.CYAN
                    textSize = 24f
                    typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }

                // Render each wall in order
                sortedWalls.forEach { wc ->
                    // Standard masonry concrete block proportions
                    val blockLength = (project?.blockLengthMm?.toFloat()?.div(1000f)) ?: 0.45f
                    val blockHeight = (project?.blockHeightMm?.toFloat()?.div(1000f)) ?: 0.225f
                    val blockWidth = (project?.blockWidthMm?.toFloat()?.div(1000f)) ?: 0.225f

                    val cols = (wc.length / blockLength + 0.5f).toInt().coerceIn(4, 50)
                    val rows = (wc.height / blockHeight + 0.5f).toInt().coerceIn(3, 25)

                    val visualBlockLength = (wc.length / cols).toFloat()
                    val visualBlockHeight = (wc.height / rows).toFloat()
                    val visualBlockWidth = blockWidth

                    val wallAngle = atan2(wc.y2 - wc.y1, wc.x2 - wc.x1)

                    // Retrieve exact physical dimensions of openings
                    val doorW = (project?.doorWidthM?.toFloat()) ?: 1.2f
                    val doorH = (project?.doorHeightM?.toFloat()) ?: 2.1f
                    val windowW = (project?.windowWidthM?.toFloat()) ?: 1.2f
                    val windowH = (project?.windowHeightM?.toFloat()) ?: 1.2f
                    val sillHeight = 0.9f

                    // Calculate precise normalized T coordinate boundaries along the wall length for openings
                    val doorMinT = 0.50f - (doorW / wc.length) / 2f
                    val doorMaxT = 0.50f + (doorW / wc.length) / 2f

                    val winMinT1 = 0.20f - (windowW / wc.length) / 2f
                    val winMaxT1 = 0.20f + (windowW / wc.length) / 2f

                    val winMinT2 = 0.80f - (windowW / wc.length) / 2f
                    val winMaxT2 = 0.80f + (windowW / wc.length) / 2f

                    // Draw concrete masonry blocks
                    for (r in 0 until rows) {
                        val isOddRow = r % 2 == 1
                        val activeCols = if (isOddRow) cols + 1 else cols
                        val blockZ = (r + 0.5f) * visualBlockHeight

                        for (c in 0 until activeCols) {
                            // Calculate normal-spaced horizontal coordinate fraction along the wall
                            val tNorm = if (isOddRow) {
                                when (c) {
                                    0 -> 0.25f / cols
                                    cols -> (cols - 0.25f) / cols
                                    else -> c.toFloat() / cols
                                }
                            } else {
                                (c + 0.5f) / cols
                            }

                            // Detect structural openings based on precise spatial coordinates of the wall!
                            val isDoorSpace = wc.doorCount > 0 && (tNorm in doorMinT..doorMaxT && blockZ <= doorH)
                            val isWindowRange1 = wc.windowCount > 0 && (tNorm in winMinT1..winMaxT1 && blockZ >= sillHeight && blockZ <= sillHeight + windowH)
                            val isWindowRange2 = wc.windowCount > 1 && (tNorm in winMinT2..winMaxT2 && blockZ >= sillHeight && blockZ <= sillHeight + windowH)

                            if (isDoorSpace || isWindowRange1 || isWindowRange2) {
                                continue
                            }

                            // Calculate block center 3D position
                            val bx = wc.x1 + tNorm * (wc.x2 - wc.x1)
                            val by = wc.y1 + tNorm * (wc.y2 - wc.y1)
                            val bz = blockZ

                            // Vector math offsets for drawing 3D cuboid blocks in depth spaces
                            // Snug realistic mortar joint of 1.5mm for real-world wall feeling
                            val hw = (if (isOddRow && (c == 0 || c == cols)) visualBlockLength / 4f else visualBlockLength / 2f) - 0.0015f
                            val ht = visualBlockWidth / 2f
                            val hh = visualBlockHeight / 2f - 0.0015f

                            val cosTh = cos(wallAngle)
                            val sinTh = sin(wallAngle)

                            // Generate 8 projected coordinates
                            val cornersOffsets3D = arrayOf(
                                Point3D(bx - hw * cosTh + ht * sinTh, by - hw * sinTh - ht * cosTh, bz - hh), // bottom-left
                                Point3D(bx + hw * cosTh + ht * sinTh, by + hw * sinTh - ht * cosTh, bz - hh), // bottom-right
                                Point3D(bx + hw * cosTh - ht * sinTh, by + hw * sinTh + ht * cosTh, bz - hh), // bottom-back-right
                                Point3D(bx - hw * cosTh - ht * sinTh, by - hw * sinTh + ht * cosTh, bz - hh), // bottom-back-left
                                Point3D(bx - hw * cosTh + ht * sinTh, by - hw * sinTh - ht * cosTh, bz + hh), // top-left
                                Point3D(bx + hw * cosTh + ht * sinTh, by + hw * sinTh - ht * cosTh, bz + hh), // top-right
                                Point3D(bx + hw * cosTh - ht * sinTh, by + hw * sinTh + ht * cosTh, bz + hh), // top-back-right
                                Point3D(bx - hw * cosTh - ht * sinTh, by - hw * sinTh + ht * cosTh, bz + hh)  // top-back-left
                            )

                            val projPoints = cornersOffsets3D.map { p ->
                                projectPoint(p, yawAngle, pitchAngle, scale, centerX, centerY)
                            }

                            // Define visible faces for rendering
                            val topFace = Path().apply {
                                moveTo(projPoints[4].x, projPoints[4].y)
                                drawLineTo(projPoints[5])
                                drawLineTo(projPoints[6])
                                drawLineTo(projPoints[7])
                                close()
                            }

                            val frontFace = Path().apply {
                                moveTo(projPoints[0].x, projPoints[0].y)
                                drawLineTo(projPoints[1])
                                drawLineTo(projPoints[5])
                                drawLineTo(projPoints[4])
                                close()
                            }

                            val sideFace = Path().apply {
                                moveTo(projPoints[1].x, projPoints[1].y)
                                drawLineTo(projPoints[2])
                                drawLineTo(projPoints[6])
                                drawLineTo(projPoints[5])
                                close()
                            }

                            // Beautiful, solid, opaque concrete block color scheme (glowing CAD blueprint style)
                            val solidFillColor = if (wc.index == 0) Color(0xFF1E293B) else Color(0xFF334155)
                            val edgeColor = if (wc.index == 0) Color(0xFF38BDF8) else Color(0xFF64748B)

                            // Apply solid, 100% opaque faces to avoid see-through/empty gap look
                            val frontColor = solidFillColor
                            val sideColor = Color(
                                red = (solidFillColor.red * 0.8f).coerceIn(0f, 1f),
                                green = (solidFillColor.green * 0.8f).coerceIn(0f, 1f),
                                blue = (solidFillColor.blue * 0.8f).coerceIn(0f, 1f),
                                alpha = 1f
                            )
                            val topColor = Color(
                                red = (solidFillColor.red * 1.1f).coerceIn(0f, 1f),
                                green = (solidFillColor.green * 1.1f).coerceIn(0f, 1f),
                                blue = (solidFillColor.blue * 1.1f).coerceIn(0f, 1f),
                                alpha = 1f
                            )

                            drawPath(frontFace, color = frontColor)
                            drawPath(sideFace, color = sideColor)
                            drawPath(topFace, color = topColor)

                            // Draw glowing skeleton highlight lines
                            drawPath(frontFace, color = edgeColor, style = Stroke(width = 1f))
                            drawPath(topFace, color = edgeColor, style = Stroke(width = 0.7f))

                            // If scale/zoom is big enough, draw 2 hollow block cells (hollow concrete block style!)
                            if (scale >= 25.0f && hw > visualBlockLength / 3f) {
                                val c1_3d = Point3D(
                                    (bx - hw * 0.45f * cosTh).toFloat(),
                                    (by - hw * 0.45f * sinTh).toFloat(),
                                    (bz + hh).toFloat()
                                )
                                val c2_3d = Point3D(
                                    (bx + hw * 0.45f * cosTh).toFloat(),
                                    (by + hw * 0.45f * sinTh).toFloat(),
                                    (bz + hh).toFloat()
                                )

                                val cw = hw * 0.25f
                                val ct = ht * 0.50f
                                val cell1Offsets = arrayOf(
                                    Point3D(c1_3d.x - cw * cosTh + ct * sinTh, c1_3d.y - cw * sinTh - ct * cosTh, c1_3d.z),
                                    Point3D(c1_3d.x + cw * cosTh + ct * sinTh, c1_3d.y + cw * sinTh - ct * cosTh, c1_3d.z),
                                    Point3D(c1_3d.x + cw * cosTh - ct * sinTh, c1_3d.y + cw * sinTh + ct * cosTh, c1_3d.z),
                                    Point3D(c1_3d.x - cw * cosTh - ct * sinTh, c1_3d.y - cw * sinTh + ct * cosTh, c1_3d.z)
                                ).map { p -> projectPoint(p, yawAngle, pitchAngle, scale, centerX, centerY) }

                                val cell2Offsets = arrayOf(
                                    Point3D(c2_3d.x - cw * cosTh + ct * sinTh, c2_3d.y - cw * sinTh - ct * cosTh, c2_3d.z),
                                    Point3D(c2_3d.x + cw * cosTh + ct * sinTh, c2_3d.y + cw * sinTh - ct * cosTh, c2_3d.z),
                                    Point3D(c2_3d.x + cw * cosTh - ct * sinTh, c2_3d.y + cw * sinTh + ct * cosTh, c2_3d.z),
                                    Point3D(c2_3d.x - cw * cosTh - ct * sinTh, c2_3d.y - cw * sinTh + ct * cosTh, c2_3d.z)
                                ).map { p -> projectPoint(p, yawAngle, pitchAngle, scale, centerX, centerY) }

                                val cellPath1 = Path().apply {
                                    moveTo(cell1Offsets[0].x, cell1Offsets[0].y)
                                    cell1Offsets.forEach { lineTo(it.x, it.y) }
                                    close()
                                }

                                val cellPath2 = Path().apply {
                                    moveTo(cell2Offsets[0].x, cell2Offsets[0].y)
                                    cell2Offsets.forEach { lineTo(it.x, it.y) }
                                    close()
                                }

                                drawPath(cellPath1, color = Color(0xFF0F172A))
                                drawPath(cellPath2, color = Color(0xFF0F172A))
                                drawPath(cellPath1, color = edgeColor.copy(alpha = 0.5f), style = Stroke(width = 0.5f))
                                drawPath(cellPath2, color = edgeColor.copy(alpha = 0.5f), style = Stroke(width = 0.5f))
                            }
                        }
                    }

                    // Render wood frames for structural openings perfectly aligned off-ground
                    if (wc.doorCount > 0) {
                        draw3DOpeningFrame(
                            startX = wc.x1 + 0.50f * (wc.x2 - wc.x1),
                            startY = wc.y1 + 0.50f * (wc.y2 - wc.y1),
                            baseZ = 0f,
                            height = doorH,
                            width = doorW,
                            theta = wallAngle,
                            isDoor = true,
                            yaw = yawAngle, pitch = pitchAngle, scale = scale, cx = centerX, cy = centerY,
                            drawScope = this
                        )
                    }
                    if (wc.windowCount > 0) {
                        draw3DOpeningFrame(
                            startX = wc.x1 + 0.20f * (wc.x2 - wc.x1),
                            startY = wc.y1 + 0.20f * (wc.y2 - wc.y1),
                            baseZ = sillHeight,
                            height = windowH,
                            width = windowW,
                            theta = wallAngle,
                            isDoor = false,
                            yaw = yawAngle, pitch = pitchAngle, scale = scale, cx = centerX, cy = centerY,
                            drawScope = this
                        )
                    }
                    if (wc.windowCount > 1) {
                        draw3DOpeningFrame(
                            startX = wc.x1 + 0.80f * (wc.x2 - wc.x1),
                            startY = wc.y1 + 0.80f * (wc.y2 - wc.y1),
                            baseZ = sillHeight,
                            height = windowH,
                            width = windowW,
                            theta = wallAngle,
                            isDoor = false,
                            yaw = yawAngle, pitch = pitchAngle, scale = scale, cx = centerX, cy = centerY,
                            drawScope = this
                        )
                    }

                    // Draw floating architectural label above each wall
                    val textPt = projectPoint(Point3D((wc.x1+wc.x2)/2f, (wc.y1+wc.y2)/2f, wc.height + 0.4f), yawAngle, pitchAngle, scale, centerX, centerY)
                    drawContext.canvas.nativeCanvas.drawText(
                        "WALL ${wc.index + 1}: ${wc.length}m x ${wc.height}m",
                        textPt.x,
                        textPt.y,
                        if (wc.index == 0) cyanTextPaint else whiteTextPaint
                    )

                    // Draw elegant CAD Dimension Line directly on-canvas for individual walls
                    if (activeWallTab > 0) {
                        // Drawing precise base measurement lines
                        val rulerZ = -0.3f
                        val drStart = projectPoint(Point3D(wc.x1, wc.y1, rulerZ), yawAngle, pitchAngle, scale, centerX, centerY)
                        val drEnd = projectPoint(Point3D(wc.x2, wc.y2, rulerZ), yawAngle, pitchAngle, scale, centerX, centerY)

                        drawLine(color = Color(0xFF34D399), start = drStart, end = drEnd, strokeWidth = 2f)
                        drawLine(color = Color(0xFF34D399), start = Offset(drStart.x, drStart.y-10f), end = Offset(drStart.x, drStart.y+10f), strokeWidth = 3f)
                        drawLine(color = Color(0xFF34D399), start = Offset(drEnd.x, drEnd.y-10f), end = Offset(drEnd.x, drEnd.y+10f), strokeWidth = 3f)

                        val midX = (drStart.x + drEnd.x)/2
                        val midY = (drStart.y + drEnd.y)/2 + 25f
                        drawContext.canvas.nativeCanvas.drawText("Dimension L: ${wc.length}m", midX, midY, cyanTextPaint)
                    }
                }

                // DRAW THE AUTOCAD VIEWPORT COMPASS (X-Y-Z orientation indicator)
                // Positioned nicely in the bottom left corner for that true civil engineering tool look
                val compassX = 55f
                val compassY = canvasHeight - 55f
                val compassScale = 35f

                val oPt = Offset(compassX, compassY)
                val xPt = projectPoint(Point3D(1f, 0f, 0f), yawAngle, pitchAngle, compassScale, 0f, 0f)
                val yPt = projectPoint(Point3D(0f, 1f, 0f), yawAngle, pitchAngle, compassScale, 0f, 0f)
                val zPt = projectPoint(Point3D(0f, 0f, 1f), yawAngle, pitchAngle, compassScale, 0f, 0f)

                // Red X-Axis Arrow
                drawLine(color = Color(0xFFEF4444), start = oPt, end = Offset(compassX + xPt.x, compassY + xPt.y), strokeWidth = 3f)
                drawContext.canvas.nativeCanvas.drawText("X", compassX + xPt.x + 12f, compassY + xPt.y + 6f, Paint().apply {
                    color = android.graphics.Color.RED
                    textSize = 18f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })

                // Green Y-Axis Arrow
                drawLine(color = Color(0xFF22C55E), start = oPt, end = Offset(compassX + yPt.x, compassY + yPt.y), strokeWidth = 3f)
                drawContext.canvas.nativeCanvas.drawText("Y", compassX + yPt.x + 12f, compassY + yPt.y - 6f, Paint().apply {
                    color = android.graphics.Color.GREEN
                    textSize = 18f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })

                // Sky Blue Z-Axis (Vertical direction) Arrow
                drawLine(color = Color(0xFF06B6D4), start = oPt, end = Offset(compassX + zPt.x, compassY + zPt.y), strokeWidth = 3f)
                drawContext.canvas.nativeCanvas.drawText("Z", compassX + zPt.x - 4f, compassY + zPt.y - 12f, Paint().apply {
                    color = android.graphics.Color.CYAN
                    textSize = 18f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
            }

            // Sleek CAD Float Zoom Panel on overlay bottom-right!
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
                        zoomFactor = (zoomFactor + 0.15f).coerceIn(0.2f, 5.0f) 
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
                        zoomFactor = (zoomFactor - 0.15f).coerceIn(0.2f, 5.0f) 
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
                        yawAngle = 45f
                        pitchAngle = 30f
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

            // Color Coded Legend Badges mimicking Prota Structural drawings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendBadge(name = "Concrete Block Unit (${totalBlocks} Units)", color = Color(0xFF38BDF8))
                LegendBadge(name = "Slab Anchor Base", color = Color(0xFF0284C7).copy(alpha = 0.5f))
                if (doorCount > 0) LegendBadge(name = "Lintel Wood Frame", color = Color(0xFFFBBF24))
                if (windowCount > 0) LegendBadge(name = "Corner Column (C1)", color = Color(0xFF10B981))
            }
        }
    }
}

// Extension to cleanly chain paths
private fun Path.drawLineTo(offset: Offset) {
    lineTo(offset.x, offset.y)
}

// Renders an opening boundary framework under full 3D coordinates system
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
    // Math coordinates for the 3D opening bounding box
    val hW = width / 2f
    val cosTh = cos(theta)
    val sinTh = sin(theta)

    val yawRad = Math.toRadians(yaw.toDouble()).toFloat()
    val pitchRad = Math.toRadians(pitch.toDouble()).toFloat()

    val projectPt = { x: Float, y: Float, z: Float ->
        val xRot = x * cos(yawRad) - y * sin(yawRad)
        val yRot = x * sin(yawRad) + y * cos(yawRad)
        val yDoubleRot = yRot * cos(pitchRad) - z * sin(pitchRad)
        val zDoubleRot = yRot * sin(pitchRad) + z * cos(pitchRad)
        Offset(cx + xRot * scale, cy - zDoubleRot * scale)
    }

    // 4 Corners of opening base
    val x1 = startX - hW * cosTh
    val y1 = startY - hW * sinTh
    val x2 = startX + hW * cosTh
    val y2 = startY + hW * sinTh

    val pBaseLeft = projectPt(x1, y1, baseZ)
    val pBaseRight = projectPt(x2, y2, baseZ)
    val pTopLeft = projectPt(x1, y1, baseZ + height)
    val pTopRight = projectPt(x2, y2, baseZ + height)

    // Wood opening framing color
    val frameColor = if (isDoor) Color(0xFFFBBF24) else Color(0xFFF59E0B)

    // Draw frame lines on canvas
    drawScope.drawLine(color = frameColor, start = pBaseLeft, end = pTopLeft, strokeWidth = 3f)
    drawScope.drawLine(color = frameColor, start = pBaseRight, end = pTopRight, strokeWidth = 3f)
    drawScope.drawLine(color = frameColor, start = pTopLeft, end = pTopRight, strokeWidth = 3.5f)

    if (isDoor) {
        // Draw standard double door leaf outline inside for architectural finish
        val leafPt = projectPt(startX, startY, baseZ + height)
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
