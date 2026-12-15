package com.example.ui.viewmodel

import com.example.data.local.entity.BlockProject
import com.example.data.local.entity.ParsedWall
import com.example.data.local.entity.WallLayoutSegment
import com.example.data.local.entity.encodeWallLayoutJson
import com.example.data.local.entity.serializeParsedWalls
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Deterministic post-processor and geometry sanitizer for AI-digitized structural and
 * architectural drawings. Prevents duplicate shared interior partitions, resolves metric
 * unit/coordinate discrepancies, preserves per-wall door/window schedule dimensions, and
 * guards opening deductions against over-subtraction.
 */
object AiPlanSanitizer {

    private const val DUPLICATE_ENDPOINT_TOLERANCE_M = 0.15

    fun parseAndSanitizePlanJson(rawJson: String, userId: String): BlockProject {
        val cleaned = extractJsonObjectString(rawJson)
        val json = JSONObject(cleaned)

        val projectName = json.optString("projectName", "Drawing Plan Estimate")
            .trim()
            .ifEmpty { "Drawing Plan Estimate" }
            .take(80)

        val rawInches = json.optDouble("blockWidthInches", 9.0)
        val snappedInches = when {
            rawInches.isNaN() || rawInches <= 0.0 -> 9.0
            rawInches >= 7.5 -> 9.0
            rawInches >= 5.0 -> 6.0
            else -> 4.0
        }
        val widthMm = when (snappedInches) {
            9.0 -> 225.0
            6.0 -> 150.0
            else -> 100.0
        }

        val blockLengthMm = json.optDouble("blockLengthMm", 450.0)
            .let { if (it.isNaN() || it !in 300.0..600.0) 450.0 else it.roundToInt().toDouble() }
        val blockHeightMm = json.optDouble("blockHeightMm", 225.0)
            .let { if (it.isNaN() || it !in 150.0..350.0) 225.0 else it.roundToInt().toDouble() }
        val mixCementParts = json.optDouble("mixCementParts", 1.0)
            .let { if (it.isNaN() || it <= 0.0) 1.0 else round2(it.coerceIn(0.5, 10.0)) }
        val mixSandParts = json.optDouble("mixSandParts", 6.0)
            .let { if (it.isNaN() || it <= 0.0) 6.0 else round2(it.coerceIn(1.0, 20.0)) }
        val wastageFactor = json.optDouble("wastageFactorPercent", 10.0)
            .let { if (it.isNaN() || it < 0.0) 10.0 else round2(it.coerceIn(0.0, 35.0)) }

        val declaredStoreyCount = json.optInt("storeyCount", 1).coerceIn(1, 20)

        val wallsJson = json.optJSONArray("walls")
        val extracted = mutableListOf<Pair<ParsedWall, WallLayoutSegment?>>()

        if (wallsJson != null) {
            val count = wallsJson.length().coerceAtMost(MAX_EXTRACTED_WALLS)
            for (i in 0 until count) {
                val obj = wallsJson.optJSONObject(i) ?: continue
                val floorIdx = obj.optInt("floorIndex", 0).coerceIn(0, 19)
                val x1 = obj.optDouble("x1M", Double.NaN)
                val y1 = obj.optDouble("y1M", Double.NaN)
                val x2 = obj.optDouble("x2M", Double.NaN)
                val y2 = obj.optDouble("y2M", Double.NaN)
                val declaredLen = obj.optDouble("lengthM", 0.0)
                val geoLen = if (!x1.isNaN() && !y1.isNaN() && !x2.isNaN() && !y2.isNaN()) {
                    hypot(x2 - x1, y2 - y1)
                } else {
                    0.0
                }
                val hasValidCoords = !geoLen.isNaN() && geoLen >= 0.25

                val rawLength = when {
                    !declaredLen.isNaN() && declaredLen > 0.25 &&
                        (!hasValidCoords || abs(declaredLen - geoLen) <= max(0.35, geoLen * 0.25)) -> declaredLen
                    hasValidCoords -> geoLen
                    !declaredLen.isNaN() && declaredLen > 0.25 -> declaredLen
                    else -> continue
                }
                val len = round2(rawLength).coerceIn(0.4, 500.0)
                val height = obj.optDouble("heightM", 3.0)
                    .let { if (it.isNaN() || it <= 0.2) 3.0 else round2(it).coerceIn(0.5, 25.0) }

                val doorW = obj.optDouble("doorWidthM", 0.9)
                    .let { if (it.isNaN() || it !in 0.4..6.0) 0.9 else round2(it) }
                val doorH = obj.optDouble("doorHeightM", 2.1)
                    .let { if (it.isNaN() || it !in 1.5..4.5) 2.1 else round2(it) }
                val winW = obj.optDouble("windowWidthM", 1.2)
                    .let { if (it.isNaN() || it !in 0.3..6.0) 1.2 else round2(it) }
                val winH = obj.optDouble("windowHeightM", 1.2)
                    .let { if (it.isNaN() || it !in 0.3..3.5) 1.2 else round2(it) }

                var doors = obj.optInt("doorCount", 0).coerceIn(0, 20)
                var windows = obj.optInt("windowCount", 0).coerceIn(0, 30)

                // Engineering guard: prevent hallucinated openings from exceeding 90% of wall area
                val wallGrossArea = len * height
                if (wallGrossArea > 0.0 && (doors > 0 || windows > 0)) {
                    val maxAllowedArea = wallGrossArea * 0.90
                    while (doors > 0 && (doors * doorW * doorH + windows * winW * winH) > maxAllowedArea) {
                        doors--
                    }
                    while (windows > 0 && (doors * doorW * doorH + windows * winW * winH) > maxAllowedArea) {
                        windows--
                    }
                }

                val isExt = obj.optBoolean("isExterior", true)
                val label = obj.optString("label", "Wall ${i + 1}")
                    .trim()
                    .ifEmpty { "Wall ${i + 1}" }
                    .take(48)

                val doorPositions = buildList {
                    val arr = obj.optJSONArray("doorPositions")
                    if (arr != null) {
                        for (j in 0 until arr.length()) {
                            val v = arr.optDouble(j, -1.0)
                            if (v in 0.04..0.96) add(round2(v))
                        }
                    }
                }.take(doors.coerceAtLeast(0))

                val windowPositions = buildList {
                    val arr = obj.optJSONArray("windowPositions")
                    if (arr != null) {
                        for (j in 0 until arr.length()) {
                            val v = arr.optDouble(j, -1.0)
                            if (v in 0.04..0.96) add(round2(v))
                        }
                    }
                }.take(windows.coerceAtLeast(0))

                val candidateWall = ParsedWall(
                    length = len,
                    height = height,
                    doorCount = doors,
                    windowCount = windows,
                    doorWidthM = doorW,
                    doorHeightM = doorH,
                    windowWidthM = winW,
                    windowHeightM = winH,
                    floorIndex = floorIdx
                )
                val candidateSeg = if (hasValidCoords) {
                    WallLayoutSegment(
                        label = label,
                        x1M = round2(x1),
                        y1M = round2(y1),
                        x2M = round2(x2),
                        y2M = round2(y2),
                        isExterior = isExt,
                        doorPositions = doorPositions,
                        windowPositions = windowPositions,
                        floorIndex = floorIdx
                    )
                } else {
                    null
                }

                // Deduplicate identical physical wall segments on the SAME storey only
                if (candidateSeg != null) {
                    val dupIndex = extracted.indexOfFirst { (_, existingSeg) ->
                        existingSeg != null && areSamePhysicalSegment(existingSeg, candidateSeg)
                    }
                    if (dupIndex >= 0) {
                        val (prevWall, _) = extracted[dupIndex]
                        val prevScore = prevWall.doorCount + prevWall.windowCount
                        val nextScore = candidateWall.doorCount + candidateWall.windowCount
                        if (nextScore > prevScore) {
                            extracted[dupIndex] = candidateWall to candidateSeg
                        }
                        continue
                    }
                }

                extracted.add(candidateWall to candidateSeg)
            }
        }

        val orderedExtracted = extracted.sortedBy { it.first.floorIndex }
        val parsedWalls = orderedExtracted.map { it.first }
        val rawLayouts = orderedExtracted.mapNotNull { it.second }

        val finalWalls = if (parsedWalls.isEmpty()) {
            listOf(ParsedWall(length = 15.0, height = 3.0, doorCount = 1, windowCount = 2))
        } else {
            parsedWalls
        }

        val resolvedStoreyCount = maxOf(
            declaredStoreyCount,
            (finalWalls.maxOfOrNull { it.floorIndex } ?: 0) + 1
        ).coerceIn(1, 20)

        val layoutJson = if (rawLayouts.size == finalWalls.size && rawLayouts.isNotEmpty()) {
            val minX = rawLayouts.minOf { min(it.x1M, it.x2M) }
            val minY = rawLayouts.minOf { min(it.y1M, it.y2M) }
            val normalized = rawLayouts.map { seg ->
                seg.copy(
                    x1M = round2(seg.x1M - minX),
                    y1M = round2(seg.y1M - minY),
                    x2M = round2(seg.x2M - minX),
                    y2M = round2(seg.y2M - minY)
                )
            }
            encodeWallLayoutJson(normalized)
        } else {
            ""
        }

        val firstWall = finalWalls.first()
        val serialized = serializeParsedWalls(finalWalls)

        return BlockProject(
            id = 0,
            name = projectName,
            timestamp = System.currentTimeMillis(),
            userId = userId,
            blockWidthInches = snappedInches,
            blockWidthMm = widthMm,
            blockHeightMm = blockHeightMm,
            blockLengthMm = blockLengthMm,
            storeyCount = resolvedStoreyCount,
            wallHeightM = firstWall.height,
            wallLengthM = firstWall.length,
            wallCount = finalWalls.size,
            wallDimensionsText = serialized,
            wallLayoutJson = layoutJson,
            doorCount = finalWalls.sumOf { it.doorCount },
            doorWidthM = firstWall.doorWidthM,
            doorHeightM = firstWall.doorHeightM,
            windowCount = finalWalls.sumOf { it.windowCount },
            windowWidthM = firstWall.windowWidthM,
            windowHeightM = firstWall.windowHeightM,
            wastageFactorPercent = wastageFactor,
            mixCementParts = mixCementParts,
            mixSandParts = mixSandParts
        )
    }

    private fun areSamePhysicalSegment(a: WallLayoutSegment, b: WallLayoutSegment): Boolean {
        if (a.floorIndex != b.floorIndex) return false
        val sameDir = hypot(a.x1M - b.x1M, a.y1M - b.y1M) <= DUPLICATE_ENDPOINT_TOLERANCE_M &&
            hypot(a.x2M - b.x2M, a.y2M - b.y2M) <= DUPLICATE_ENDPOINT_TOLERANCE_M
        val revDir = hypot(a.x1M - b.x2M, a.y1M - b.y2M) <= DUPLICATE_ENDPOINT_TOLERANCE_M &&
            hypot(a.x2M - b.x1M, a.y2M - b.y1M) <= DUPLICATE_ENDPOINT_TOLERANCE_M
        return sameDir || revDir
    }

    private fun extractJsonObjectString(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
}
