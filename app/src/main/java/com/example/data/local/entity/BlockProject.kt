package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.utils.safeToDoubleOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot

@Entity(tableName = "block_projects")
data class BlockProject(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val userId: String = "",
    
    // Block size configurations
    val blockWidthInches: Double = 9.0,
    val blockWidthMm: Double = 225.0,
    val blockHeightMm: Double = 225.0,
    val blockLengthMm: Double = 450.0,
    
    // Wall & storey configurations (1 = Ground Floor only; >1 = Multi-storey building)
    val storeyCount: Int = 1,
    val wallHeightM: Double = 3.0,
    val wallLengthM: Double = 15.0,
    val wallCount: Int = 1,
    val wallDimensionsText: String = "", // Serialized: "l,h,doors,windows,dw,dh,ww,wh,floorIdx|..."
    val wallLayoutJson: String = "",     // Optional exact 2D floor-plan coordinates for 3D model

    // Openings
    val doorCount: Int = 1,
    val doorWidthM: Double = 0.9,
    val doorHeightM: Double = 2.1,
    
    val windowCount: Int = 2,
    val windowWidthM: Double = 1.2,
    val windowHeightM: Double = 1.2,
    
    // Wastage and block molding mix ratio (by volume, e.g. 1:6 Nigeria NIS 87)
    val wastageFactorPercent: Double = 10.0,
    val mixCementParts: Double = 1.0,
    val mixSandParts: Double = 6.0,
    
    // Estimation prices (Naira ₦)
    val pricePerBlockNaira: Double = 850.0,
    val pricePerCementBagNaira: Double = 9500.0,
    val pricePerSandTonneNaira: Double = 12000.0,
    val pricePerLaborLayNaira: Double = 250.0,
    val transportationCostNaira: Double = 0.0,
    
    // Detailed estimate result fields populated for Firebase / DB persistence
    val estimatedBlockCount: Int = 0,
    val estimatedCementBags: Int = 0,
    val estimatedSandTonnes: Double = 0.0,
    val estimatedLaborCost: Double = 0.0,
    val estimatedTotalCost: Double = 0.0,
    val estimatedNetWallAreaM2: Double = 0.0,
    val estimatedGrossWallAreaM2: Double = 0.0,
    val estimatedOpeningsAreaM2: Double = 0.0,
    val estimatedBlockCost: Double = 0.0,
    val estimatedCementBagsCost: Double = 0.0,
    val estimatedSandCost: Double = 0.0
) {
    fun getWallList(): List<Pair<Double, Double>> {
        if (wallDimensionsText.isEmpty()) {
            return List(wallCount) { Pair(wallLengthM, wallHeightM) }
        }
        return try {
            wallDimensionsText.split("|").map {
                val parts = it.split(",")
                Pair(parts[0].safeToDoubleOrNull() ?: wallLengthM, parts[1].safeToDoubleOrNull() ?: wallHeightM)
            }
        } catch (e: Exception) {
            List(wallCount) { Pair(wallLengthM, wallHeightM) }
        }
    }

    fun getWallListScaled(intendedSize: Int): List<Pair<Double, Double>> {
        val parsed = getWallList()
        val list = parsed.toMutableList()
        if (list.size < intendedSize) {
            while (list.size < intendedSize) {
                list.add(Pair(wallLengthM, wallHeightM))
            }
        } else if (list.size > intendedSize) {
            return list.take(intendedSize)
        }
        return list
    }

    fun getParsedWalls(intendedSize: Int): List<ParsedWall> {
        val defFirstDoorW = if (doorWidthM > 0.0) doorWidthM else 0.9
        val defFirstDoorH = if (doorHeightM > 0.0) doorHeightM else 2.1
        val defFirstWinW = if (windowWidthM > 0.0) windowWidthM else 1.2
        val defFirstWinH = if (windowHeightM > 0.0) windowHeightM else 1.2
        val list = mutableListOf<ParsedWall>()
        if (wallDimensionsText.isNotEmpty()) {
            try {
                val segments = wallDimensionsText.split("|")
                for (segment in segments) {
                    if (segment.isBlank()) continue
                    val parts = segment.split(",")
                    val length = parts.getOrNull(0)?.safeToDoubleOrNull() ?: wallLengthM
                    val height = parts.getOrNull(1)?.safeToDoubleOrNull() ?: wallHeightM
                    val doors = parts.getOrNull(2)?.toIntOrNull()
                    val windows = parts.getOrNull(3)?.toIntOrNull()
                    val isFirst = list.isEmpty()

                    val finalDoors = doors ?: if (isFirst && intendedSize == 1) doorCount else 0
                    val finalWindows = windows ?: if (isFirst && intendedSize == 1) windowCount else 0

                    val dw = parts.getOrNull(4)?.safeToDoubleOrNull()
                        ?: if (isFirst) defFirstDoorW else 0.9
                    val dh = parts.getOrNull(5)?.safeToDoubleOrNull()
                        ?: if (isFirst) defFirstDoorH else 2.1
                    val ww = parts.getOrNull(6)?.safeToDoubleOrNull()
                        ?: if (isFirst) defFirstWinW else 1.2
                    val wh = parts.getOrNull(7)?.safeToDoubleOrNull()
                        ?: if (isFirst) defFirstWinH else 1.2
                    val floorIdx = parts.getOrNull(8)?.toIntOrNull()?.coerceIn(0, 19) ?: 0

                    list.add(
                        ParsedWall(
                            length = length,
                            height = height,
                            doorCount = finalDoors,
                            windowCount = finalWindows,
                            doorWidthM = dw,
                            doorHeightM = dh,
                            windowWidthM = ww,
                            windowHeightM = wh,
                            floorIndex = floorIdx
                        )
                    )
                }
            } catch (e: Exception) {
                // Return fallback below
            }
        }
        
        if (list.size < intendedSize) {
            while (list.size < intendedSize) {
                val isFirst = list.isEmpty()
                val defaultDoors = if (isFirst) doorCount else 0
                val defaultWindows = if (isFirst) windowCount else 0
                list.add(
                    ParsedWall(
                        length = wallLengthM,
                        height = wallHeightM,
                        doorCount = defaultDoors,
                        windowCount = defaultWindows,
                        doorWidthM = if (isFirst) defFirstDoorW else 0.9,
                        doorHeightM = if (isFirst) defFirstDoorH else 2.1,
                        windowWidthM = if (isFirst) defFirstWinW else 1.2,
                        windowHeightM = if (isFirst) defFirstWinH else 1.2,
                        floorIndex = 0
                    )
                )
            }
        } else if (list.size > intendedSize) {
            return list.take(intendedSize)
        }
        return list
    }

    fun getAllWalls(): List<ParsedWall> {
        val targetCount = wallCount.coerceAtLeast(1)
        return getParsedWalls(targetCount)
    }

    fun getEffectiveStoreyCount(): Int {
        val walls = getAllWalls()
        val maxWallFloor = walls.maxOfOrNull { it.floorIndex + 1 } ?: 1
        return maxOf(storeyCount.coerceAtLeast(1), maxWallFloor)
    }

    fun withStoreyCountUpdated(newStoreyCount: Int): BlockProject {
        val targetStoreys = newStoreyCount.coerceIn(1, 20)
        val currentWalls = getAllWalls().toMutableList()
        val kept = currentWalls.filter { it.floorIndex in 0 until targetStoreys }.toMutableList()
        for (f in 0 until targetStoreys) {
            if (kept.none { it.floorIndex == f }) {
                kept.add(
                    ParsedWall(
                        length = if (f == 0 && wallLengthM > 0.0) wallLengthM else 15.0,
                        height = if (wallHeightM > 0.0) wallHeightM else 3.0,
                        doorCount = if (f == 0 && kept.isEmpty()) doorCount else 0,
                        windowCount = if (f == 0 && kept.isEmpty()) windowCount else 0,
                        floorIndex = f
                    )
                )
            }
        }
        val sorted = kept.sortedBy { it.floorIndex }
        val layouts = getParsedWallLayouts().filter { it.floorIndex in 0 until targetStoreys }
        val nextLayoutJson = if (layouts.size == sorted.size) encodeWallLayoutJson(layouts) else ""
        return copy(
            storeyCount = targetStoreys,
            wallCount = sorted.size,
            wallDimensionsText = serializeParsedWalls(sorted),
            wallLayoutJson = nextLayoutJson
        )
    }

    fun withWallCountForStorey(floorIdx: Int, newFloorWallCount: Int): BlockProject {
        val targetFloor = floorIdx.coerceIn(0, 19)
        val targetCount = newFloorWallCount.coerceIn(1, 60)
        val allWalls = getAllWalls()
        val others = allWalls.filter { it.floorIndex != targetFloor }
        val floorWalls = allWalls.filter { it.floorIndex == targetFloor }.toMutableList()
        val templateH = floorWalls.firstOrNull()?.height ?: (if (wallHeightM > 0.0) wallHeightM else 3.0)
        val templateL = floorWalls.firstOrNull()?.length ?: (if (wallLengthM > 0.0) wallLengthM else 15.0)
        while (floorWalls.size < targetCount) {
            floorWalls.add(
                ParsedWall(
                    length = templateL,
                    height = templateH,
                    doorCount = 0,
                    windowCount = 0,
                    floorIndex = targetFloor
                )
            )
        }
        val nextFloorWalls = floorWalls.take(targetCount)
        val merged = (others + nextFloorWalls).sortedBy { it.floorIndex }
        return copy(
            storeyCount = maxOf(storeyCount.coerceAtLeast(1), targetFloor + 1),
            wallCount = merged.size,
            wallDimensionsText = serializeParsedWalls(merged),
            wallLayoutJson = ""
        )
    }

    fun withStoreyCopiedFrom(sourceFloorIdx: Int, targetFloorIdx: Int): BlockProject {
        if (sourceFloorIdx == targetFloorIdx) return this
        val allWalls = getAllWalls()
        val sourceWalls = allWalls.filter { it.floorIndex == sourceFloorIdx }
        if (sourceWalls.isEmpty()) return this
        val others = allWalls.filter { it.floorIndex != targetFloorIdx }
        val copiedWalls = sourceWalls.map { it.copy(floorIndex = targetFloorIdx) }
        val merged = (others + copiedWalls).sortedBy { it.floorIndex }

        val layouts = getParsedWallLayouts()
        val nextLayoutJson = if (layouts.size == allWalls.size && layouts.isNotEmpty()) {
            val pairedOld = allWalls.zip(layouts)
            val otherPairs = pairedOld.filter { it.first.floorIndex != targetFloorIdx }.map { it.first to it.second }
            val copiedPairs = pairedOld.filter { it.first.floorIndex == sourceFloorIdx }.map { (w, seg) ->
                w.copy(floorIndex = targetFloorIdx) to seg.copy(floorIndex = targetFloorIdx)
            }
            val sortedSegs = (otherPairs + copiedPairs).sortedBy { it.first.floorIndex }.map { it.second }
            encodeWallLayoutJson(sortedSegs)
        } else {
            ""
        }
        return copy(
            storeyCount = maxOf(storeyCount.coerceAtLeast(1), targetFloorIdx + 1),
            wallCount = merged.size,
            wallDimensionsText = serializeParsedWalls(merged),
            wallLayoutJson = nextLayoutJson,
            doorCount = merged.sumOf { it.doorCount },
            windowCount = merged.sumOf { it.windowCount }
        )
    }

    fun getParsedWallLayouts(): List<WallLayoutSegment> {
        return decodeWallLayoutJson(wallLayoutJson)
    }

    companion object {
        fun formatStoreyName(floorIndex: Int): String = when (floorIndex) {
            0 -> "Ground Floor"
            1 -> "1st Floor"
            2 -> "2nd Floor"
            3 -> "3rd Floor"
            else -> "${floorIndex}th Floor"
        }

        fun formatStoreyShort(floorIndex: Int): String {
            val stNum = String.format(java.util.Locale.US, "St%02d", floorIndex + 1)
            return "$stNum ${formatStoreyName(floorIndex)}"
        }
    }
}

data class ParsedWall(
    val length: Double,
    val height: Double,
    val doorCount: Int = 0,
    val windowCount: Int = 0,
    val doorWidthM: Double = 0.9,
    val doorHeightM: Double = 2.1,
    val windowWidthM: Double = 1.2,
    val windowHeightM: Double = 1.2,
    val floorIndex: Int = 0
)

fun serializeParsedWalls(walls: List<ParsedWall>): String {
    return walls.joinToString("|") { w ->
        "${w.length},${w.height},${w.doorCount},${w.windowCount},${w.doorWidthM},${w.doorHeightM},${w.windowWidthM},${w.windowHeightM},${w.floorIndex.coerceIn(0, 19)}"
    }
}

data class WallOpening(
    val type: String = "window", // "door" or "window"
    val tag: String = "W1",
    val offsetM: Double = 0.0,
    val widthM: Double = 1.2,
    val heightM: Double = 1.2,
    val sillM: Double = 0.9,
    val inferred: Boolean = false
)

data class WallLayoutSegment(
    val label: String = "",
    val x1M: Double,
    val y1M: Double,
    val x2M: Double,
    val y2M: Double,
    val isExterior: Boolean = true,
    val doorPositions: List<Double> = emptyList(),
    val windowPositions: List<Double> = emptyList(),
    val floorIndex: Int = 0,
    val openings: List<WallOpening> = emptyList()
) {
    val geometricLengthM: Double
        get() = hypot(x2M - x1M, y2M - y1M)
}

fun round2(v: Double): Double = kotlin.math.round(v * 100.0) / 100.0

fun inferOpeningSill(type: String, tag: String = "", wallH: Double = 3.0, label: String = ""): Double {
    if (type.lowercase() == "door") return 0.0
    val hint = "$tag $label".lowercase()
    val raw = when {
        hint.contains("wc") || hint.contains("toilet") || hint.contains("bath") || hint.contains("restroom") -> 1.6
        hint.contains("kitchen") -> 1.1
        hint.contains("stair") || hint.contains("void") -> 0.3
        else -> 0.9
    }
    return round2(raw.coerceIn(0.0, (wallH - 0.5).coerceAtLeast(0.0)))
}

fun clampOpeningToWall(op: WallOpening, wallLen: Double, wallH: Double): WallOpening {
    val len = wallLen.coerceAtLeast(0.3)
    val h = wallH.coerceAtLeast(0.5)
    val type = if (op.type.lowercase() == "door") "door" else "window"
    val minW = 0.25.coerceAtMost(len)
    val minH = 0.25.coerceAtMost(h)
    val widthM = round2((if (op.widthM > 0.0) op.widthM else if (type == "door") 0.9 else 1.2).coerceIn(minW, len))
    val heightM = round2((if (op.heightM > 0.0) op.heightM else if (type == "door") 2.1 else 1.2).coerceIn(minH, h))
    val maxSill = (h - heightM).coerceAtLeast(0.0)
    val sillM = if (type == "door") {
        round2(if (op.sillM >= 0.0) op.sillM.coerceIn(0.0, maxSill) else 0.0)
    } else {
        round2(if (op.sillM >= 0.0) op.sillM.coerceIn(0.0, maxSill) else inferOpeningSill(type, op.tag, h))
    }
    val maxOffset = (len - widthM).coerceAtLeast(0.0)
    val fallbackOffset = (len - widthM) / 2.0
    val rawOffset = if (op.offsetM.isFinite()) op.offsetM else fallbackOffset
    val offsetM = round2(rawOffset.coerceIn(0.0, maxOffset))
    val tag = op.tag.trim().take(12).ifEmpty { if (type == "door") "D" else "W" }
    return op.copy(
        type = type,
        tag = tag,
        offsetM = offsetM,
        widthM = widthM,
        heightM = heightM,
        sillM = sillM
    )
}

fun resolveWallOpenings(wall: ParsedWall, seg: WallLayoutSegment?): List<WallOpening> {
    val len = wall.length.coerceAtLeast(0.3)
    val h = wall.height.coerceAtLeast(0.5)
    if (seg != null && seg.openings.isNotEmpty()) {
        return seg.openings.mapIndexed { idx, op ->
            val defaultTag = "${if (op.type.lowercase() == "door") "D" else "W"}${idx + 1}"
            clampOpeningToWall(op.copy(tag = op.tag.ifBlank { defaultTag }), len, h)
        }
    }
    val dw = if (wall.doorWidthM > 0.0) wall.doorWidthM else 0.9
    val dh = if (wall.doorHeightM > 0.0) wall.doorHeightM else 2.1
    val ww = if (wall.windowWidthM > 0.0) wall.windowWidthM else 1.2
    val wh = if (wall.windowHeightM > 0.0) wall.windowHeightM else 1.2
    val dc = wall.doorCount.coerceAtLeast(0)
    val wc = wall.windowCount.coerceAtLeast(0)

    fun evenlySpace(count: Int, lo: Double = 0.2, hi: Double = 0.8): List<Double> {
        if (count <= 0) return emptyList()
        if (count == 1) return listOf(0.5)
        return List(count) { i -> lo + (hi - lo) * (i.toDouble() / (count - 1).toDouble()) }
    }

    val dFracs = if (seg != null && seg.doorPositions.isNotEmpty()) seg.doorPositions else evenlySpace(dc)
    val wFracs = if (seg != null && seg.windowPositions.isNotEmpty()) seg.windowPositions else evenlySpace(wc)
    val out = mutableListOf<WallOpening>()
    dFracs.take(dc).forEachIndexed { idx, frac ->
        val effW = dw.coerceAtMost(len)
        val offset = frac * len - effW / 2.0
        out.add(
            clampOpeningToWall(
                WallOpening(
                    type = "door",
                    tag = "D${idx + 1}",
                    offsetM = offset,
                    widthM = dw,
                    heightM = dh,
                    sillM = 0.0,
                    inferred = true
                ),
                len,
                h
            )
        )
    }
    wFracs.take(wc).forEachIndexed { idx, frac ->
        val effW = ww.coerceAtMost(len)
        val offset = frac * len - effW / 2.0
        out.add(
            clampOpeningToWall(
                WallOpening(
                    type = "window",
                    tag = "W${idx + 1}",
                    offsetM = offset,
                    widthM = ww,
                    heightM = wh,
                    sillM = inferOpeningSill("window", "W${idx + 1}", h, seg?.label.orEmpty()),
                    inferred = true
                ),
                len,
                h
            )
        )
    }
    // Gently separate overlapping inferred openings
    val sorted = out.sortedBy { it.offsetM }.toMutableList()
    for (i in 1 until sorted.size) {
        val cur = sorted[i]
        for (j in 0 until i) {
            val prev = sorted[j]
            val hOverlap = cur.offsetM < prev.offsetM + prev.widthM - 0.03 && cur.offsetM + cur.widthM > prev.offsetM + 0.03
            val vOverlap = cur.sillM < prev.sillM + prev.heightM - 0.03 && cur.sillM + cur.heightM > prev.sillM + 0.03
            if (hOverlap && vOverlap) {
                val candidate = round2(prev.offsetM + prev.widthM + 0.08)
                if (candidate + cur.widthM <= len) {
                    sorted[i] = cur.copy(offsetM = candidate)
                }
            }
        }
    }
    return sorted
}

fun buildLegacyOpeningPositions(openings: List<WallOpening>, wallLen: Double): Pair<List<Double>, List<Double>> {
    val len = wallLen.coerceAtLeast(0.3)
    val doors = mutableListOf<Double>()
    val wins = mutableListOf<Double>()
    openings.forEach { op ->
        val centerFrac = round2(((op.offsetM + op.widthM / 2.0) / len).coerceIn(0.04, 0.96))
        if (op.type.lowercase() == "door") doors.add(centerFrac) else wins.add(centerFrac)
    }
    return doors to wins
}

fun syncWallSummaryFromOpenings(wall: ParsedWall, openings: List<WallOpening>): ParsedWall {
    val doors = openings.filter { it.type.lowercase() == "door" }
    val wins = openings.filter { it.type.lowercase() != "door" }
    return wall.copy(
        doorCount = doors.size,
        windowCount = wins.size,
        doorWidthM = doors.firstOrNull()?.widthM ?: wall.doorWidthM,
        doorHeightM = doors.firstOrNull()?.heightM ?: wall.doorHeightM,
        windowWidthM = wins.firstOrNull()?.widthM ?: wall.windowWidthM,
        windowHeightM = wins.firstOrNull()?.heightM ?: wall.windowHeightM
    )
}

fun ensureWallLayoutForProject(project: BlockProject): List<WallLayoutSegment> {
    val walls = project.getAllWalls()
    val existing = project.getParsedWallLayouts()
    if (existing.size == walls.size && existing.isNotEmpty()) return existing
    val maxFloor = walls.maxOfOrNull { it.floorIndex } ?: 0
    val out = MutableList<WallLayoutSegment?>(walls.size) { null }
    for (f in 0..maxFloor) {
        val floorIndices = walls.indices.filter { walls[it].floorIndex == f }
        if (floorIndices.isEmpty()) continue
        val wallMaxL = floorIndices.maxOfOrNull { walls[it].length } ?: 12.0
        val depthD = (wallMaxL * 0.55).coerceIn(3.0, 7.0)
        val bX = wallMaxL / 2.0
        val bY = depthD / 2.0
        floorIndices.forEachIndexed { localIdx, globalIdx ->
            val w = walls[globalIdx]
            val prevSeg = existing.getOrNull(globalIdx)
            val resolvedOps = resolveWallOpenings(w, prevSeg)
            val (dPos, wPos) = buildLegacyOpeningPositions(resolvedOps, w.length)
            val hX = w.length / 2.0
            val coords = when {
                floorIndices.size == 1 -> listOf(-hX, 0.0, hX, 0.0, 1.0)
                localIdx == 0 -> listOf(-hX, -bY, hX, -bY, 1.0)
                localIdx == 1 -> listOf(hX, bY, -hX, bY, 1.0)
                localIdx == 2 -> listOf(-bX, bY, -bX, -bY, 1.0)
                localIdx == 3 -> listOf(bX, -bY, bX, bY, 1.0)
                else -> {
                    val extraCount = (floorIndices.size - 4).coerceAtLeast(1)
                    val frac = (localIdx - 3).toDouble() / (extraCount + 1).toDouble()
                    val partY = -bY + frac * (2.0 * bY)
                    listOf(-hX, partY, hX, partY, 0.0)
                }
            }
            out[globalIdx] = WallLayoutSegment(
                label = prevSeg?.label?.ifBlank { "Wall ${globalIdx + 1}" } ?: "Wall ${globalIdx + 1}",
                x1M = prevSeg?.x1M ?: round2(coords[0]),
                y1M = prevSeg?.y1M ?: round2(coords[1]),
                x2M = prevSeg?.x2M ?: round2(coords[2]),
                y2M = prevSeg?.y2M ?: round2(coords[3]),
                isExterior = prevSeg?.isExterior ?: (coords[4] > 0.5),
                doorPositions = dPos,
                windowPositions = wPos,
                floorIndex = f,
                openings = resolvedOps
            )
        }
    }
    return out.filterNotNull()
}

fun encodeWallLayoutJson(segments: List<WallLayoutSegment>): String {
    if (segments.isEmpty()) return ""
    val arr = JSONArray()
    segments.forEach { seg ->
        val obj = JSONObject().apply {
            put("label", seg.label)
            put("x1", seg.x1M)
            put("y1", seg.y1M)
            put("x2", seg.x2M)
            put("y2", seg.y2M)
            put("ext", seg.isExterior)
            if (seg.floorIndex > 0) {
                put("fl", seg.floorIndex)
            }
            if (seg.doorPositions.isNotEmpty()) {
                put("doors", JSONArray(seg.doorPositions))
            }
            if (seg.windowPositions.isNotEmpty()) {
                put("wins", JSONArray(seg.windowPositions))
            }
            if (seg.openings.isNotEmpty()) {
                val opsArr = JSONArray()
                seg.openings.forEach { op ->
                    opsArr.put(
                        JSONObject().apply {
                            put("type", if (op.type.lowercase() == "door") "door" else "window")
                            put("tag", op.tag)
                            put("offsetM", round2(op.offsetM))
                            put("widthM", round2(op.widthM))
                            put("heightM", round2(op.heightM))
                            put("sillM", round2(op.sillM))
                            put("inferred", op.inferred)
                        }
                    )
                }
                put("openings", opsArr)
            }
        }
        arr.put(obj)
    }
    return arr.toString()
}

fun decodeWallLayoutJson(raw: String): List<WallLayoutSegment> {
    if (raw.isBlank()) return emptyList()
    return try {
        val arr = JSONArray(raw)
        val result = mutableListOf<WallLayoutSegment>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val x1 = obj.optDouble("x1", Double.NaN)
            val y1 = obj.optDouble("y1", Double.NaN)
            val x2 = obj.optDouble("x2", Double.NaN)
            val y2 = obj.optDouble("y2", Double.NaN)
            if (x1.isNaN() || y1.isNaN() || x2.isNaN() || y2.isNaN()) continue
            val doorsArr = obj.optJSONArray("doors")
            val doors = buildList {
                if (doorsArr != null) {
                    for (j in 0 until doorsArr.length()) {
                        val v = doorsArr.optDouble(j, -1.0)
                        if (v in 0.0..1.0) add(v)
                    }
                }
            }
            val winsArr = obj.optJSONArray("wins")
            val wins = buildList {
                if (winsArr != null) {
                    for (j in 0 until winsArr.length()) {
                        val v = winsArr.optDouble(j, -1.0)
                        if (v in 0.0..1.0) add(v)
                    }
                }
            }
            val opsArr = obj.optJSONArray("openings")
            val openings = buildList {
                if (opsArr != null) {
                    for (j in 0 until opsArr.length()) {
                        val opObj = opsArr.optJSONObject(j) ?: continue
                        val type = if (opObj.optString("type", "window").lowercase() == "door") "door" else "window"
                        val offsetM = opObj.optDouble("offsetM", 0.0)
                        val widthM = opObj.optDouble("widthM", if (type == "door") 0.9 else 1.2)
                        val heightM = opObj.optDouble("heightM", if (type == "door") 2.1 else 1.2)
                        val sillM = opObj.optDouble("sillM", if (type == "door") 0.0 else 0.9)
                        add(
                            WallOpening(
                                type = type,
                                tag = opObj.optString("tag", if (type == "door") "D${j + 1}" else "W${j + 1}"),
                                offsetM = if (offsetM.isFinite()) offsetM else 0.0,
                                widthM = if (widthM.isFinite() && widthM > 0.0) widthM else if (type == "door") 0.9 else 1.2,
                                heightM = if (heightM.isFinite() && heightM > 0.0) heightM else if (type == "door") 2.1 else 1.2,
                                sillM = if (sillM.isFinite() && sillM >= 0.0) sillM else if (type == "door") 0.0 else 0.9,
                                inferred = opObj.optBoolean("inferred", false)
                            )
                        )
                    }
                }
            }
            result.add(
                WallLayoutSegment(
                    label = obj.optString("label", ""),
                    x1M = x1,
                    y1M = y1,
                    x2M = x2,
                    y2M = y2,
                    isExterior = obj.optBoolean("ext", true),
                    doorPositions = doors,
                    windowPositions = wins,
                    floorIndex = obj.optInt("fl", 0).coerceIn(0, 19),
                    openings = openings
                )
            )
        }
        result
    } catch (_: Exception) {
        emptyList()
    }
}
