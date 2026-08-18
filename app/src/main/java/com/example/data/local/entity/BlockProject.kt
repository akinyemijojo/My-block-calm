package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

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
    val wallDimensionsText: String = "", // Serialized format: "l,h|l,h|..."

    // Openings
    val doorCount: Int = 1,
    val doorWidthM: Double = 1.2,
    val doorHeightM: Double = 2.1,
    
    val windowCount: Int = 2,
    val windowWidthM: Double = 1.2,
    val windowHeightM: Double = 1.2,
    
    // Wastage and margins
    val wastageFactorPercent: Double = 10.0,
    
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
                Pair(parts[0].toDoubleOrNull() ?: wallLengthM, parts[1].toDoubleOrNull() ?: wallHeightM)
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
        val list = mutableListOf<ParsedWall>()
        if (wallDimensionsText.isNotEmpty()) {
            try {
                val segments = wallDimensionsText.split("|")
                for (segment in segments) {
                    val parts = segment.split(",")
                    val length = parts.getOrNull(0)?.toDoubleOrNull() ?: wallLengthM
                    val height = parts.getOrNull(1)?.toDoubleOrNull() ?: wallHeightM
                    val doors = parts.getOrNull(2)?.toIntOrNull()
                    val windows = parts.getOrNull(3)?.toIntOrNull()
                    
                    // If doors/windows are not serialized in this segment:
                    // For retro-compatibility, if intendedSize is 1, copy from project-level doorCount/windowCount.
                    // Otherwise default to 0.
                    val finalDoors = doors ?: if (list.isEmpty() && intendedSize == 1) doorCount else 0
                    val finalWindows = windows ?: if (list.isEmpty() && intendedSize == 1) windowCount else 0
                    
                    list.add(ParsedWall(length, height, finalDoors, finalWindows))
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
                list.add(ParsedWall(wallLengthM, wallHeightM, defaultDoors, defaultWindows))
            }
        } else if (list.size > intendedSize) {
            return list.take(intendedSize)
        }
        return list
    }
}

data class ParsedWall(
    val length: Double,
    val height: Double,
    val doorCount: Int = 0,
    val windowCount: Int = 0
)

