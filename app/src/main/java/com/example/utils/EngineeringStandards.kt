package com.example.utils

import android.content.Context
import com.example.data.local.entity.BlockProject
import kotlin.math.ceil
import kotlin.math.max

data class DesignCodeSpec(
    val id: String,
    val shortLabel: String,
    val label: String,
    val masonryRef: String,
    val slenderRef: String,
    val unbracedRef: String,
    val openingRef: String,
    val lintelRef: String,
    val mortarJointMm: Double,
    val defaultWastePct: Double,
    val slenderWarn: Double,
    val slenderMax: Double,
    val maxUnbracedLenM: Double,
    val openWarnRatio: Double,
    val openFailRatio: Double,
    val lintelBearingMm: Double,
    val lintelDepthMm: Double,
    val lintelMixLabel: String
)

object DesignCodeCatalog {
    val ALL: List<DesignCodeSpec> = listOf(
        DesignCodeSpec(
            id = "NIS_BS",
            shortLabel = "NIS 87 / BS / NBC",
            label = "Nigeria — NIS 87:2007 + BS 5628 / BS 8110 + NBC",
            masonryRef = "NIS 87:2007",
            slenderRef = "BS 5628-1 / NBC",
            unbracedRef = "NBC / BS 5628",
            openingRef = "BS 5628 / BESMM4",
            lintelRef = "BS 8110 / EC2",
            mortarJointMm = 12.5,
            defaultWastePct = 10.0,
            slenderWarn = 20.0,
            slenderMax = 27.0,
            maxUnbracedLenM = 6.0,
            openWarnRatio = 0.50,
            openFailRatio = 0.85,
            lintelBearingMm = 150.0,
            lintelDepthMm = 225.0,
            lintelMixLabel = "1:2:4"
        ),
        DesignCodeSpec(
            id = "EC6_EC2",
            shortLabel = "Eurocode 6 / 2",
            label = "Eurocode — EN 1996-1-1 (Masonry) + EN 1992-1-1 (RC)",
            masonryRef = "EN 1996-1-1",
            slenderRef = "EN 1996-1-1 Cl. 5.5",
            unbracedRef = "EN 1996-2 (Joints)",
            openingRef = "EN 1996-1-1 / NRM2",
            lintelRef = "EN 1992-1-1",
            mortarJointMm = 10.0,
            defaultWastePct = 7.5,
            slenderWarn = 20.0,
            slenderMax = 27.0,
            maxUnbracedLenM = 6.0,
            openWarnRatio = 0.50,
            openFailRatio = 0.80,
            lintelBearingMm = 150.0,
            lintelDepthMm = 200.0,
            lintelMixLabel = "C20/25 (1:2:4)"
        ),
        DesignCodeSpec(
            id = "BS5628_8110",
            shortLabel = "BS 5628 / BS 8110",
            label = "British — BS 5628-1 + BS 8110 + BESMM4",
            masonryRef = "BS 5628-1",
            slenderRef = "BS 5628-1 Table 7",
            unbracedRef = "BS 5628-3",
            openingRef = "BS 5628 / BESMM4",
            lintelRef = "BS 8110-1",
            mortarJointMm = 10.0,
            defaultWastePct = 5.0,
            slenderWarn = 20.0,
            slenderMax = 27.0,
            maxUnbracedLenM = 6.0,
            openWarnRatio = 0.50,
            openFailRatio = 0.85,
            lintelBearingMm = 150.0,
            lintelDepthMm = 215.0,
            lintelMixLabel = "1:2:4"
        ),
        DesignCodeSpec(
            id = "TMS402_ACI",
            shortLabel = "US TMS 402 / ACI 318",
            label = "United States — TMS 402/602 + ACI 318 + IBC",
            masonryRef = "TMS 402/602",
            slenderRef = "TMS 402 (h/t)",
            unbracedRef = "TMS 602 / IBC",
            openingRef = "TMS 402 / IBC",
            lintelRef = "ACI 318 / TMS 402",
            mortarJointMm = 9.5,
            defaultWastePct = 5.0,
            slenderWarn = 18.0,
            slenderMax = 25.0,
            maxUnbracedLenM = 5.5,
            openWarnRatio = 0.45,
            openFailRatio = 0.80,
            lintelBearingMm = 200.0,
            lintelDepthMm = 200.0,
            lintelMixLabel = "3000 psi (1:2:4)"
        ),
        DesignCodeSpec(
            id = "SANS_10164",
            shortLabel = "SANS 10164 / 10100",
            label = "South Africa — SANS 10164-1 + SANS 10100",
            masonryRef = "SANS 10164-1",
            slenderRef = "SANS 10164-1",
            unbracedRef = "SANS 10164-2",
            openingRef = "SANS 10164 / ASAQS",
            lintelRef = "SANS 10100-1",
            mortarJointMm = 10.0,
            defaultWastePct = 7.5,
            slenderWarn = 18.0,
            slenderMax = 26.0,
            maxUnbracedLenM = 6.0,
            openWarnRatio = 0.50,
            openFailRatio = 0.80,
            lintelBearingMm = 150.0,
            lintelDepthMm = 200.0,
            lintelMixLabel = "20 MPa (1:2:4)"
        ),
        DesignCodeSpec(
            id = "IS_1905",
            shortLabel = "IS 1905 / IS 456",
            label = "India — IS 1905 (Masonry) + IS 456 (RC) + NBC",
            masonryRef = "IS 1905",
            slenderRef = "IS 1905 Table 9",
            unbracedRef = "IS 1905 / IS 4326",
            openingRef = "IS 1905 / IS 1200",
            lintelRef = "IS 456:2000",
            mortarJointMm = 10.0,
            defaultWastePct = 5.0,
            slenderWarn = 18.0,
            slenderMax = 24.0,
            maxUnbracedLenM = 5.0,
            openWarnRatio = 0.50,
            openFailRatio = 0.80,
            lintelBearingMm = 150.0,
            lintelDepthMm = 150.0,
            lintelMixLabel = "M20 (1:1.5:3)"
        )
    )

    fun byId(id: String?): DesignCodeSpec {
        return ALL.firstOrNull { it.id == id } ?: ALL.first()
    }
}

data class EngineeringOptions(
    val designCodeId: String = "NIS_BS",
    val includeLayingMortar: Boolean = false,
    val includePlastering: Boolean = false,
    val includeLintels: Boolean = false
)

data class LayingMortarMetrics(
    val enabled: Boolean = false,
    val mixLabel: String = "1:6",
    val wetVolM3: Double = 0.0,
    val dryVolM3: Double = 0.0,
    val cementBags: Int = 0,
    val sandTonnes: Double = 0.0
)

data class PlasteringMetrics(
    val enabled: Boolean = false,
    val mixLabel: String = "1:4",
    val areaM2: Double = 0.0,
    val thicknessMm: Double = 12.5,
    val cementBags: Int = 0,
    val sandTonnes: Double = 0.0
)

data class LintelMetrics(
    val enabled: Boolean = false,
    val openingCount: Int = 0,
    val totalLengthM: Double = 0.0,
    val depthMm: Double = 225.0,
    val bearingMm: Double = 150.0,
    val mixLabel: String = "1:2:4",
    val concreteVolM3: Double = 0.0,
    val cementBags: Int = 0,
    val sandTonnes: Double = 0.0,
    val graniteTonnes: Double = 0.0,
    val rebarY12LengthM: Double = 0.0
)

enum class RuleCheckLevel { PASS, WARN, FAIL }

data class RuleCheckItem(
    val level: RuleCheckLevel,
    val code: String,
    val title: String,
    val detail: String
)

data class RuleCheckSummary(
    val status: RuleCheckLevel = RuleCheckLevel.PASS,
    val passedCount: Int = 0,
    val warnCount: Int = 0,
    val failCount: Int = 0,
    val checks: List<RuleCheckItem> = emptyList()
)

object EngineeringOptionsStore {
    private const val PREFS = "bm_eng_options_prefs"
    private fun key(projectId: Int, suffix: String) = "p_${projectId}_$suffix"

    fun load(context: Context, projectId: Int): EngineeringOptions {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fallbackCode = prefs.getString("last_design_code", "NIS_BS") ?: "NIS_BS"
        return EngineeringOptions(
            designCodeId = prefs.getString(key(projectId, "code"), fallbackCode) ?: fallbackCode,
            includeLayingMortar = prefs.getBoolean(key(projectId, "mortar"), false),
            includePlastering = prefs.getBoolean(key(projectId, "plaster"), false),
            includeLintels = prefs.getBoolean(key(projectId, "lintel"), false)
        )
    }

    fun save(context: Context, projectId: Int, opts: EngineeringOptions) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("last_design_code", opts.designCodeId)
            .putString(key(projectId, "code"), opts.designCodeId)
            .putBoolean(key(projectId, "mortar"), opts.includeLayingMortar)
            .putBoolean(key(projectId, "plaster"), opts.includePlastering)
            .putBoolean(key(projectId, "lintel"), opts.includeLintels)
            .apply()
    }
}

object EngineeringCalculator {
    private const val ONE_BAG_CEMENT_VOL_M3 = 50.0 / 1440.0

    fun computeLayingMortar(netAreaM2: Double, blockWidthMm: Double, enabled: Boolean): LayingMortarMetrics {
        val wetPerM2 = when {
            blockWidthMm >= 210.0 -> 0.025
            blockWidthMm >= 140.0 -> 0.022
            else -> 0.018
        }
        val wetVol = max(0.0, netAreaM2) * wetPerM2
        val dryVol = wetVol * 1.33
        val exactBags = (dryVol * (1.0 / 7.0)) / ONE_BAG_CEMENT_VOL_M3
        return LayingMortarMetrics(
            enabled = enabled,
            wetVolM3 = wetVol,
            dryVolM3 = dryVol,
            cementBags = if (netAreaM2 > 0.0 && exactBags > 0.0) max(1, ceil(exactBags - 1e-9).toInt()) else 0,
            sandTonnes = dryVol * (6.0 / 7.0) * 1.60
        )
    }

    fun computePlastering(netAreaM2: Double, enabled: Boolean): PlasteringMetrics {
        val area2x = max(0.0, netAreaM2) * 2.0
        val wetVol = area2x * 0.0125
        val dryVol = wetVol * 1.33
        val exactBags = (dryVol * (1.0 / 5.0)) / ONE_BAG_CEMENT_VOL_M3
        return PlasteringMetrics(
            enabled = enabled,
            areaM2 = area2x,
            cementBags = if (area2x > 0.0 && exactBags > 0.0) max(1, ceil(exactBags - 1e-9).toInt()) else 0,
            sandTonnes = dryVol * (4.0 / 5.0) * 1.60
        )
    }

    fun computeLintels(proj: BlockProject, code: DesignCodeSpec, enabled: Boolean): LintelMetrics {
        val walls = proj.getParsedWalls(proj.wallCount)
        val bearingM = code.lintelBearingMm / 1000.0
        val depthM = code.lintelDepthMm / 1000.0
        val bWidM = (if (proj.blockWidthMm > 0.0) proj.blockWidthMm else 225.0) / 1000.0

        var count = 0
        var totalLenM = 0.0
        walls.forEach { w ->
            val dw = if (w.doorWidthM > 0.0) w.doorWidthM else 0.9
            val ww = if (w.windowWidthM > 0.0) w.windowWidthM else 1.2
            repeat(w.doorCount.coerceAtLeast(0)) {
                if (dw > 0.1) {
                    count++
                    totalLenM += dw + (bearingM * 2.0)
                }
            }
            repeat(w.windowCount.coerceAtLeast(0)) {
                if (ww > 0.1) {
                    count++
                    totalLenM += ww + (bearingM * 2.0)
                }
            }
        }
        val wetVol = totalLenM * bWidM * depthM
        val dryVol = wetVol * 1.54
        val exactBags = (dryVol * (1.0 / 7.0)) / ONE_BAG_CEMENT_VOL_M3
        return LintelMetrics(
            enabled = enabled,
            openingCount = count,
            totalLengthM = totalLenM,
            depthMm = code.lintelDepthMm,
            bearingMm = code.lintelBearingMm,
            mixLabel = code.lintelMixLabel,
            concreteVolM3 = wetVol,
            cementBags = if (wetVol > 0.0 && exactBags > 0.0) max(1, ceil(exactBags - 1e-9).toInt()) else 0,
            sandTonnes = dryVol * (2.0 / 7.0) * 1.60,
            graniteTonnes = dryVol * (4.0 / 7.0) * 1.55,
            rebarY12LengthM = totalLenM * 4.0
        )
    }

    fun runRuleChecks(proj: BlockProject, code: DesignCodeSpec): RuleCheckSummary {
        val walls = proj.getParsedWalls(proj.wallCount)
        val effWidthMm = max(50.0, if (proj.blockWidthMm > 0.0) proj.blockWidthMm else 225.0)
        val tEffM = effWidthMm / 1000.0
        val checks = mutableListOf<RuleCheckItem>()

        // 1. Slenderness Ratio (h/t)
        val maxHeight = walls.maxOfOrNull { max(0.0, it.height) } ?: proj.wallHeightM
        val slenderness = maxHeight / tEffM
        when {
            slenderness > code.slenderMax -> checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.FAIL,
                    code = code.slenderRef,
                    title = "Slenderness limit exceeded (h/t = ${String.format(java.util.Locale.US, "%.1f", slenderness)})",
                    detail = "Wall height ${String.format(java.util.Locale.US, "%.2f", maxHeight)}m on ${effWidthMm.toInt()}mm block exceeds max ${code.slenderMax.toInt()}. Use thicker block or add stiffeners/tie beam."
                )
            )
            slenderness > code.slenderWarn -> checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.WARN,
                    code = code.slenderRef,
                    title = "High slenderness ratio (h/t = ${String.format(java.util.Locale.US, "%.1f", slenderness)})",
                    detail = "Approaching max ${code.slenderMax.toInt()} for ${effWidthMm.toInt()}mm wall. Check lateral restraint."
                )
            )
            else -> checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.PASS,
                    code = code.slenderRef,
                    title = "Slenderness OK (h/t = ${String.format(java.util.Locale.US, "%.1f", slenderness)} ≤ ${code.slenderMax.toInt()})",
                    detail = "Height-to-thickness ratio satisfies ${code.shortLabel}."
                )
            )
        }

        // 2. Unbraced Wall Length
        val maxLen = walls.maxOfOrNull { max(0.0, it.length) } ?: proj.wallLengthM
        if (maxLen > code.maxUnbracedLenM) {
            checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.WARN,
                    code = code.unbracedRef,
                    title = "Long unbraced wall (${String.format(java.util.Locale.US, "%.1f", maxLen)}m > ${String.format(java.util.Locale.US, "%.1f", code.maxUnbracedLenM)}m)",
                    detail = "Provide intermediate RC columns/piers or movement joints along long runs."
                )
            )
        } else {
            checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.PASS,
                    code = code.unbracedRef,
                    title = "Unbraced span OK (${String.format(java.util.Locale.US, "%.1f", maxLen)}m ≤ ${String.format(java.util.Locale.US, "%.1f", code.maxUnbracedLenM)}m)",
                    detail = "Maximum wall span is within ${code.shortLabel} spacing guidance."
                )
            )
        }

        // 3. Opening Ratio per Wall
        var worstRatio = 0.0
        var worstWallLabel = ""
        walls.forEachIndexed { idx, w ->
            val gA = max(0.0, w.length) * max(0.0, w.height)
            if (gA <= 0.01) return@forEachIndexed
            val dw = if (w.doorWidthM > 0.0) w.doorWidthM else 0.9
            val dh = if (w.doorHeightM > 0.0) w.doorHeightM else 2.1
            val ww = if (w.windowWidthM > 0.0) w.windowWidthM else 1.2
            val wh = if (w.windowHeightM > 0.0) w.windowHeightM else 1.2
            val opA = (dw * dh * w.doorCount.coerceAtLeast(0)) + (ww * wh * w.windowCount.coerceAtLeast(0))
            val ratio = opA / gA
            if (ratio > worstRatio) {
                worstRatio = ratio
                worstWallLabel = "Wall ${idx + 1}"
            }
        }
        val pct = (worstRatio * 100.0)
        when {
            worstRatio > code.openFailRatio -> checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.FAIL,
                    code = code.openingRef,
                    title = "Excessive openings on $worstWallLabel (${String.format(java.util.Locale.US, "%.0f", pct)}%)",
                    detail = "Openings exceed ${(code.openFailRatio * 100).toInt()}% limit — add RC framing."
                )
            )
            worstRatio > code.openWarnRatio -> checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.WARN,
                    code = code.openingRef,
                    title = "High opening ratio on $worstWallLabel (${String.format(java.util.Locale.US, "%.0f", pct)}%)",
                    detail = "Verify RC lintels and pier widths exceed ${(code.openWarnRatio * 100).toInt()}% check threshold."
                )
            )
            else -> checks.add(
                RuleCheckItem(
                    level = RuleCheckLevel.PASS,
                    code = code.openingRef,
                    title = "Opening ratio OK (max ${String.format(java.util.Locale.US, "%.0f", pct)}%)",
                    detail = "Doors & windows leave adequate load-bearing wall piers."
                )
            )
        }

        val failCount = checks.count { it.level == RuleCheckLevel.FAIL }
        val warnCount = checks.count { it.level == RuleCheckLevel.WARN }
        val passCount = checks.count { it.level == RuleCheckLevel.PASS }
        val overall = when {
            failCount > 0 -> RuleCheckLevel.FAIL
            warnCount > 0 -> RuleCheckLevel.WARN
            else -> RuleCheckLevel.PASS
        }
        return RuleCheckSummary(overall, passCount, warnCount, failCount, checks)
    }
}
