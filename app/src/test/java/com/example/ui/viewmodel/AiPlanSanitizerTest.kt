package com.example.ui.viewmodel

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.decodeWallLayoutJson
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiPlanSanitizerTest {

    @Test
    fun parseAndSanitize_deduplicatesSharedPartitions_preservesSchedules_andSupportsUpTo60Walls() {
        val wallsArr = JSONArray().apply {
            // Exterior wall with wider 1.2x2.1 entrance door and 1.8x1.2 living windows
            put(
                JSONObject().apply {
                    put("label", "Living North")
                    put("x1M", 2.0)
                    put("y1M", 1.0)
                    put("x2M", 14.0)
                    put("y2M", 1.0)
                    put("lengthM", 12.0)
                    put("heightM", 3.0)
                    put("isExterior", true)
                    put("doorCount", 1)
                    put("doorWidthM", 1.2)
                    put("doorHeightM", 2.1)
                    put("windowCount", 2)
                    put("windowWidthM", 1.8)
                    put("windowHeightM", 1.2)
                    put("doorPositions", JSONArray(listOf(0.5)))
                    put("windowPositions", JSONArray(listOf(0.2, 0.8)))
                }
            )
            // Shared internal partition emitted twice (opposite direction + slight jitter)
            put(
                JSONObject().apply {
                    put("label", "Partition A")
                    put("x1M", 6.0)
                    put("y1M", 1.0)
                    put("x2M", 6.0)
                    put("y2M", 5.0)
                    put("lengthM", 4.0)
                    put("heightM", 3.0)
                    put("isExterior", false)
                    put("doorCount", 0)
                    put("windowCount", 0)
                }
            )
            put(
                JSONObject().apply {
                    put("label", "Partition A Duplicate")
                    put("x1M", 6.05)
                    put("y1M", 4.95)
                    put("x2M", 5.98)
                    put("y2M", 1.02)
                    put("lengthM", 4.0)
                    put("heightM", 3.0)
                    put("isExterior", false)
                    put("doorCount", 1)
                    put("doorWidthM", 0.75)
                    put("doorHeightM", 2.1)
                    put("windowCount", 0)
                    put("doorPositions", JSONArray(listOf(0.5)))
                }
            )
            // Short 2m x 3m wall (6m2 gross): 3 standard doors (5.67m2 > 5.4m2 90% cap) -> guarded to 2
            put(
                JSONObject().apply {
                    put("label", "Corridor Short")
                    put("x1M", 2.0)
                    put("y1M", 5.0)
                    put("x2M", 4.0)
                    put("y2M", 5.0)
                    put("lengthM", 2.0)
                    put("heightM", 3.0)
                    put("isExterior", false)
                    put("doorCount", 3)
                    put("doorWidthM", 0.9)
                    put("doorHeightM", 2.1)
                    put("windowCount", 0)
                }
            )
            // Add 40 more unique partition walls to verify >36 walls support up to 60
            for (i in 1..40) {
                put(
                    JSONObject().apply {
                        put("label", "Grid Partition $i")
                        put("x1M", 20.0 + i)
                        put("y1M", 1.0)
                        put("x2M", 20.0 + i)
                        put("y2M", 4.0)
                        put("lengthM", 3.0)
                        put("heightM", 3.0)
                        put("isExterior", false)
                        put("doorCount", 0)
                        put("windowCount", 0)
                    }
                )
            }
        }

        val payload = "```json\n" + JSONObject().apply {
            put("projectName", "Complex 4-Bed Duplex")
            put("blockWidthInches", 8.9)
            put("blockLengthMm", 450)
            put("blockHeightMm", 225)
            put("mixCementParts", 1.0)
            put("mixSandParts", 7.0)
            put("wastageFactorPercent", 10.0)
            put("walls", wallsArr)
        }.toString() + "\n```"

        val project = AiPlanSanitizer.parseAndSanitizePlanJson(payload, userId = "user_123")

        assertEquals(9.0, project.blockWidthInches, 0.001)
        assertEquals(225.0, project.blockWidthMm, 0.001)
        assertEquals(7.0, project.mixSandParts, 0.001)
        assertEquals(43, project.wallCount)

        val parsed = project.getParsedWalls(project.wallCount)
        assertEquals(43, parsed.size)
        assertEquals(1.2, parsed[0].doorWidthM, 0.001)
        assertEquals(1.8, parsed[0].windowWidthM, 0.001)
        // Kept the duplicate with the 0.75m WC door
        assertEquals(1, parsed[1].doorCount)
        assertEquals(0.75, parsed[1].doorWidthM, 0.001)
        // Clamped over-openings to <= 90% wall area
        assertEquals(2, parsed[2].doorCount)

        val layout = decodeWallLayoutJson(project.wallLayoutJson)
        assertEquals(43, layout.size)
        val minX = layout.minOf { min(it.x1M, it.x2M) }
        val minY = layout.minOf { min(it.y1M, it.y2M) }
        assertEquals(0.0, minX, 0.001)
        assertEquals(0.0, minY, 0.001)
    }

    @Test
    fun calculateProjectMetrics_matchesNigeriaNis87StandardExactly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BlockViewModel(app)
        val project = BlockProject(
            name = "NIS 87 Parity Test",
            blockWidthInches = 9.0,
            blockWidthMm = 225.0,
            blockHeightMm = 225.0,
            blockLengthMm = 450.0,
            wallCount = 1,
            wallLengthM = 15.0,
            wallHeightM = 3.0,
            doorCount = 1,
            doorWidthM = 0.9,
            doorHeightM = 2.1,
            windowCount = 2,
            windowWidthM = 1.2,
            windowHeightM = 1.2,
            wastageFactorPercent = 10.0,
            mixCementParts = 1.0,
            mixSandParts = 6.0
        )

        val metrics = vm.calculateProjectMetrics(project)

        assertEquals(45.0, metrics.grossWallAreaM2, 0.001)
        assertEquals(4.77, metrics.openingsAreaM2, 0.001)
        assertEquals(40.23, metrics.netWallAreaM2, 0.001)
        assertEquals(403, metrics.finalBlockCount)
        assertEquals(32, metrics.cementBagsCount)
        assertTrue(kotlin.math.abs(metrics.sandTonnes - 10.54) < 0.05)
    }

    @Test
    fun calculateProjectMetrics_handlesZeroLengthExact100BoundaryAndCustomMixes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BlockViewModel(app)

        // 1. Cleared/zero-length wall yields exactly 0 blocks, 0 cement, 0 sand
        val zeroProj = BlockProject(
            name = "Zero Wall",
            wallCount = 1,
            wallDimensionsText = "0.0,3.0,0,0,0.9,2.1,1.2,1.2",
            wastageFactorPercent = 10.0
        )
        val zeroM = vm.calculateProjectMetrics(zeroProj)
        assertEquals(0.0, zeroM.grossWallAreaM2, 0.0001)
        assertEquals(0, zeroM.finalBlockCount)
        assertEquals(0, zeroM.cementBagsCount)
        assertEquals(0.0, zeroM.sandTonnes, 0.0001)

        // 2. Exact 100-block net area (10.984375 m2) at 0% and 10% wastage (guards 100 * 1.1 = 110.00000000000001 FP overshoot)
        val exact100Area = ((450.0 + 12.5) / 1000.0) * ((225.0 + 12.5) / 1000.0) * 100.0
        val exactZeroWaste = BlockProject(
            name = "Exact 100 Zero Waste",
            wallCount = 1,
            wallDimensionsText = "$exact100Area,1.0,0,0,0.9,2.1,1.2,1.2",
            wastageFactorPercent = 0.0
        )
        val m100 = vm.calculateProjectMetrics(exactZeroWaste)
        assertEquals(100, m100.finalBlockCount)

        val exactTenWaste = exactZeroWaste.copy(wastageFactorPercent = 10.0)
        val m110 = vm.calculateProjectMetrics(exactTenWaste)
        assertEquals(110, m110.finalBlockCount)

        // 3. 6-inch (150mm, 0.70 solid) and 4-inch (100mm, 0.75 solid) blocks with 1:7 mix
        val sixInch = BlockProject(
            name = "6-Inch 1:7 Partition",
            blockWidthInches = 6.0,
            blockWidthMm = 150.0,
            blockHeightMm = 225.0,
            blockLengthMm = 450.0,
            wallCount = 1,
            wallDimensionsText = "$exact100Area,1.0,0,0,0.9,2.1,1.2,1.2",
            wastageFactorPercent = 0.0,
            mixCementParts = 1.0,
            mixSandParts = 7.0
        )
        val m6 = vm.calculateProjectMetrics(sixInch)
        assertEquals(100, m6.finalBlockCount)
        assertEquals(0.45 * 0.225 * 0.15 * 0.70, m6.solidVolumePerBlockM3, 1e-6)
        // dryVol = 100 * 0.01063125 * 1.25 = 1.32890625 m3; cement = 1.32890625/8 = 0.166113 m3 -> 4.784 bags -> 5 bags
        assertEquals(5, m6.cementBagsCount)
        // sand = (1.32890625 * 7/8) * 1.60 = 1.86046875 tonnes
        assertEquals(1.86046875, m6.sandTonnes, 1e-5)

        val fourInch = sixInch.copy(blockWidthInches = 4.0, blockWidthMm = 100.0)
        val m4 = vm.calculateProjectMetrics(fourInch)
        assertEquals(0.45 * 0.225 * 0.10 * 0.75, m4.solidVolumePerBlockM3, 1e-6)
    }

    @Test
    fun parseAndSanitize_multiStoreyPreservesStackedFootprintsPerFloorAndComputesBreakdown() {
        val wallsArr = JSONArray().apply {
            // Ground floor (floorIndex = 0)
            put(
                JSONObject().apply {
                    put("floorIndex", 0)
                    put("label", "GF North Wall")
                    put("x1M", 0.0); put("y1M", 0.0); put("x2M", 10.0); put("y2M", 0.0)
                    put("lengthM", 10.0); put("heightM", 3.0); put("isExterior", true)
                    put("doorCount", 1); put("doorWidthM", 1.2); put("doorHeightM", 2.1)
                    put("windowCount", 2); put("windowWidthM", 1.2); put("windowHeightM", 1.2)
                    put("doorPositions", JSONArray(listOf(0.5)))
                    put("windowPositions", JSONArray(listOf(0.2, 0.8)))
                }
            )
            put(
                JSONObject().apply {
                    put("floorIndex", 0)
                    put("label", "GF West Wall")
                    put("x1M", 0.0); put("y1M", 0.0); put("x2M", 0.0); put("y2M", 8.0)
                    put("lengthM", 8.0); put("heightM", 3.0); put("isExterior", true)
                    put("doorCount", 0); put("windowCount", 1); put("windowWidthM", 1.2); put("windowHeightM", 1.2)
                    put("windowPositions", JSONArray(listOf(0.5)))
                }
            )
            // First floor (floorIndex = 1) with IDENTICAL footprint coordinates (must NOT deduplicate against GF!)
            put(
                JSONObject().apply {
                    put("floorIndex", 1)
                    put("label", "1F North Wall")
                    put("x1M", 0.0); put("y1M", 0.0); put("x2M", 10.0); put("y2M", 0.0)
                    put("lengthM", 10.0); put("heightM", 3.0); put("isExterior", true)
                    put("doorCount", 0)
                    put("windowCount", 2); put("windowWidthM", 1.5); put("windowHeightM", 1.2)
                    put("windowPositions", JSONArray(listOf(0.3, 0.7)))
                }
            )
            put(
                JSONObject().apply {
                    put("floorIndex", 1)
                    put("label", "1F West Wall")
                    put("x1M", 0.0); put("y1M", 0.0); put("x2M", 0.0); put("y2M", 8.0)
                    put("lengthM", 8.0); put("heightM", 3.0); put("isExterior", true)
                    put("doorCount", 0); put("windowCount", 1); put("windowWidthM", 1.2); put("windowHeightM", 1.2)
                    put("windowPositions", JSONArray(listOf(0.5)))
                }
            )
        }

        val payload = JSONObject().apply {
            put("projectName", "2-Storey Duplex")
            put("storeyCount", 2)
            put("blockWidthInches", 9.0)
            put("walls", wallsArr)
        }.toString()

        val project = AiPlanSanitizer.parseAndSanitizePlanJson(payload, userId = "user_ms")
        assertEquals(2, project.storeyCount)
        assertEquals(4, project.wallCount)

        val parsed = project.getParsedWalls(project.wallCount)
        assertEquals(listOf(0, 0, 1, 1), parsed.map { it.floorIndex })

        val layout = decodeWallLayoutJson(project.wallLayoutJson)
        assertEquals(listOf(0, 0, 1, 1), layout.map { it.floorIndex })

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = BlockViewModel(app)
        val metrics = vm.calculateProjectMetrics(project)
        assertEquals(2, metrics.storeyCount)
        assertEquals(2, metrics.storeyBreakdown.size)
        assertEquals(0, metrics.storeyBreakdown[0].floorIndex)
        assertEquals(2, metrics.storeyBreakdown[0].wallCount)
        assertEquals(1, metrics.storeyBreakdown[0].doorCount)
        assertEquals(3, metrics.storeyBreakdown[0].windowCount)
        assertEquals(1, metrics.storeyBreakdown[1].floorIndex)
        assertEquals(2, metrics.storeyBreakdown[1].wallCount)
        assertEquals(0, metrics.storeyBreakdown[1].doorCount)
        assertEquals(3, metrics.storeyBreakdown[1].windowCount)
        assertEquals(
            metrics.storeyBreakdown[0].netAreaM2 + metrics.storeyBreakdown[1].netAreaM2,
            metrics.netWallAreaM2,
            0.001
        )
    }

    @Test
    fun storeyEditingHelpers_updateStoreysAndCopyFloorIndependently() {
        val base = BlockProject(
            name = "Multi Storey Manual",
            storeyCount = 1,
            wallCount = 1,
            wallDimensionsText = "12.0,3.0,1,2,0.9,2.1,1.2,1.2,0"
        )
        val twoStoreys = base.withStoreyCountUpdated(2)
        assertEquals(2, twoStoreys.storeyCount)
        assertEquals(2, twoStoreys.wallCount)

        // Add another wall only to 1st Floor (floorIndex = 1)
        val moreOnFloor1 = twoStoreys.withWallCountForStorey(floorIdx = 1, newFloorWallCount = 3)
        assertEquals(4, moreOnFloor1.wallCount)
        val walls = moreOnFloor1.getParsedWalls(moreOnFloor1.wallCount)
        assertEquals(1, walls.count { it.floorIndex == 0 })
        assertEquals(3, walls.count { it.floorIndex == 1 })

        // Expand to 3 storeys and copy Floor 1 into Floor 2
        val threeStoreys = moreOnFloor1.withStoreyCountUpdated(3).withStoreyCopiedFrom(sourceFloorIdx = 1, targetFloorIdx = 2)
        val copiedWalls = threeStoreys.getParsedWalls(threeStoreys.wallCount)
        assertEquals(3, threeStoreys.storeyCount)
        assertEquals(1, copiedWalls.count { it.floorIndex == 0 })
        assertEquals(3, copiedWalls.count { it.floorIndex == 1 })
        assertEquals(3, copiedWalls.count { it.floorIndex == 2 })
        assertEquals(7, threeStoreys.wallCount)
    }
}
