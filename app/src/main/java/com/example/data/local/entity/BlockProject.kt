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
    
    // Wall configurations
    val wallHeightM: Double = 3.0,
    val wallLengthM: Double = 15.0,
    val wallCount: Int = 1,
    val wallDimensionsText: String = "", // Serialized format: "l,h,doors,windows|..."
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

                    list.add(
                        ParsedWall(
                            length = length,
                            height = height,
                            doorCount = finalDoors,
                            windowCount = finalWindows,
                            doorWidthM = dw,
                            doorHeightM = dh,
                            windowWidthM = ww,
                            windowHeightM = wh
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
                        windowHeightM = if (isFirst) defFirstWinH else 1.2
                    )
                )
            }
        } else if (list.size > intendedSize) {
            return list.take(intendedSize)
        }
        return list
    }

    fun getParsedWallLayouts(): List<WallLayoutSegment> {
        return decodeWallLayoutJson(wallLayoutJson)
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
    val windowHeightM: Double = 1.2
)

fun serializeParsedWalls(walls: List<ParsedWall>): String {
    return walls.joinToString("|") { w ->
        "${w.length},${w.height},${w.doorCount},${w.windowCount},${w.doorWidthM},${w.doorHeightM},${w.windowWidthM},${w.windowHeightM}"
    }
}

data class WallLayoutSegment(
    val label: String = "",
    val x1M: Double,
    val y1M: Double,
    val x2M: Double,
    val y2M: Double,
    val isExterior: Boolean = true,
    val doorPositions: List<Double> = emptyList(),
    val windowPositions: List<Double> = emptyList()
) {
    val geometricLengthM: Double
        get() = hypot(x2M - x1M, y2M - y1M)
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
            if (seg.doorPositions.isNotEmpty()) {
                put("doors", JSONArray(seg.doorPositions))
            }
            if (seg.windowPositions.isNotEmpty()) {
                put("wins", JSONArray(seg.windowPositions))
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
            result.add(
                WallLayoutSegment(
                    label = obj.optString("label", ""),
                    x1M = x1,
                    y1M = y1,
                    x2M = x2,
                    y2M = y2,
                    isExterior = obj.optBoolean("ext", true),
                    doorPositions = doors,
                    windowPositions = wins
                )
            )
        }
        result
    } catch (_: Exception) {
        emptyList()
    }
}
