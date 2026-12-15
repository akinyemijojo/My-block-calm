package com.example.ui.viewmodel

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Parses architectural & structural software files (DXF, IFC, ProtaStructure, CSC Orion,
 * ETABS/SAP2000/STAAD, Excel XLSX, Word DOCX, CSV/TXT reports, and AutoCAD DWG containers)
 * into clean, token-efficient engineering digests for BlockMaster AI & the 3D Calculator.
 */
object StructuralFileParser {

    private const val MAX_OUTPUT_CHARS = 42_000
    private val WALL_OR_GRID_HINT_REGEX = Regex(
        "(?i)(wall|beam|col|slab|grid|story|storey|level|floor|door|win|prota|orion|slab|lintel|footing|mm|cm|\\d+x\\d+|\\d+\\.\\d+)"
    )

    fun parseDocument(
        bytes: ByteArray,
        displayName: String,
        mimeType: String?
    ): AttachedPlanDocument {
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        val cleanMime = mimeType.orEmpty().lowercase(Locale.US)

        if (isPdfFile(bytes, ext, cleanMime)) {
            return AttachedPlanDocument(
                bytes = bytes,
                mimeType = "application/pdf",
                displayName = displayName,
                formatBadge = "PDF",
                extractedSummaryText = null
            )
        }

        val summary = when {
            ext == "dxf" || cleanMime.contains("dxf") || looksLikeDxf(bytes) ->
                parseDxfToSummary(decodeText(bytes), displayName)

            ext == "ifc" || looksLikeIfc(bytes) ->
                parseIfcToSummary(decodeText(bytes), displayName)

            ext in setOf("e2k", "\$et", "s2k", "\$2k", "f2k", "std") ->
                parseStructuralTextModel(decodeText(bytes), displayName, ext.uppercase(Locale.US))

            ext == "xlsx" || (isZipHeader(bytes) && ext in setOf("xlsm")) ->
                parseXlsxToSummary(bytes, displayName)

            ext == "docx" ->
                parseDocxToSummary(bytes, displayName)

            ext == "zip" || isZipHeader(bytes) ->
                parseZipArchiveToSummary(bytes, displayName)

            ext in setOf("csv", "tsv", "txt", "json", "xml", "rpt", "log", "dat", "asc", "md", "html", "htm") ||
                cleanMime.startsWith("text/") || cleanMime == "application/json" || cleanMime.contains("csv") ->
                parsePlainTextExport(decodeText(bytes), displayName, ext.ifEmpty { "TEXT" }.uppercase(Locale.US))

            ext == "rtf" ->
                parsePlainTextExport(stripRtf(decodeText(bytes)), displayName, "RTF")

            else ->
                parseBinaryStructuralOrCadFile(bytes, displayName, ext)
        }

        val badge = when {
            ext == "dxf" -> "DXF CAD"
            ext == "dwg" -> "DWG CAD"
            ext == "ifc" -> "BIM IFC"
            ext in setOf("pst", "pb") -> "PROTA"
            ext in setOf("orion", "mdb", "accdb") -> "ORION"
            ext in setOf("e2k", "\$et", "etb", "edb") -> "ETABS"
            ext in setOf("s2k", "\$2k", "f2k", "std") -> ext.uppercase(Locale.US)
            ext in setOf("xlsx", "xlsm", "csv", "tsv") -> ext.uppercase(Locale.US)
            ext in setOf("docx", "rtf", "txt", "json", "xml") -> ext.uppercase(Locale.US)
            else -> ext.ifEmpty { "FILE" }.take(6).uppercase(Locale.US)
        }

        return AttachedPlanDocument(
            bytes = bytes,
            mimeType = "text/plain",
            displayName = displayName,
            formatBadge = badge,
            extractedSummaryText = summary.take(MAX_OUTPUT_CHARS)
        )
    }

    private fun isPdfFile(bytes: ByteArray, ext: String, mime: String): Boolean {
        if (bytes.size >= 4 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            return true
        }
        return ext == "pdf" || mime == "application/pdf"
    }

    private fun isZipHeader(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())

    private fun looksLikeDxf(bytes: ByteArray): Boolean {
        val head = decodeText(bytes.copyOf(minOf(bytes.size, 2048)))
        return head.contains("SECTION") && (head.contains("HEADER") || head.contains("ENTITIES"))
    }

    private fun looksLikeIfc(bytes: ByteArray): Boolean {
        val head = decodeText(bytes.copyOf(minOf(bytes.size, 2048))).uppercase(Locale.US)
        return head.contains("ISO-10303-21") || head.contains("IFCPROJECT")
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            else -> String(bytes, StandardCharsets.UTF_8)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 1. DXF Structural & Architectural Vector Parser (AutoCAD / Prota / Orion)
    // ─────────────────────────────────────────────────────────────────────────────
    internal fun parseDxfToSummary(text: String, fileName: String): String {
        val lines = text.lineSequence().map { it.trim() }.toList()
        var section = ""
        var currentVar = ""
        var insUnitsCode = -1

        data class DxfLineSeg(val layer: String, val x1: Double, val y1: Double, val x2: Double, val y2: Double) {
            val len: Double get() = hypot(x2 - x1, y2 - y1)
        }
        data class DxfPoly(val layer: String, val closed: Boolean, val pts: List<Pair<Double, Double>>)
        data class DxfLabel(val layer: String, val text: String, val x: Double, val y: Double)
        data class DxfInsert(val layer: String, val blockName: String, val x: Double, val y: Double)

        val dxfLines = mutableListOf<DxfLineSeg>()
        val dxfPolys = mutableListOf<DxfPoly>()
        val dxfLabels = mutableListOf<DxfLabel>()
        val dxfInserts = mutableListOf<DxfInsert>()
        val layerCounts = mutableMapOf<String, Int>()

        var activeEntity = ""
        var entLayer = "0"
        var x1 = Double.NaN
        var y1 = Double.NaN
        var x2 = Double.NaN
        var y2 = Double.NaN
        var polyClosed = false
        val polyPts = mutableListOf<Pair<Double, Double>>()
        var pendingPolyX = Double.NaN
        val labelText = StringBuilder()
        var insertName = ""

        fun flushEntity() {
            if (activeEntity.isEmpty()) return
            layerCounts[entLayer] = (layerCounts[entLayer] ?: 0) + 1
            when (activeEntity) {
                "LINE" -> {
                    if (!x1.isNaN() && !y1.isNaN() && !x2.isNaN() && !y2.isNaN()) {
                        val len = hypot(x2 - x1, y2 - y1)
                        if (len > 1e-3 && dxfLines.size < 2500) {
                            dxfLines.add(DxfLineSeg(entLayer, x1, y1, x2, y2))
                        }
                    }
                }
                "LWPOLYLINE", "POLYLINE" -> {
                    if (polyPts.size >= 2 && dxfPolys.size < 800) {
                        dxfPolys.add(DxfPoly(entLayer, polyClosed, polyPts.toList()))
                    }
                }
                "TEXT", "MTEXT" -> {
                    val clean = labelText.toString()
                        .replace(Regex("""\\P"""), " ")
                        .replace(Regex("""\\[A-Za-z][^;]*;"""), "")
                        .replace("{", "")
                        .replace("}", "")
                        .trim()
                    if (clean.isNotEmpty() && !x1.isNaN() && !y1.isNaN() && dxfLabels.size < 600) {
                        dxfLabels.add(DxfLabel(entLayer, clean.take(80), x1, y1))
                    }
                }
                "INSERT" -> {
                    if (insertName.isNotBlank() && !x1.isNaN() && !y1.isNaN() && dxfInserts.size < 600) {
                        dxfInserts.add(DxfInsert(entLayer, insertName, x1, y1))
                    }
                }
            }
            activeEntity = ""
            entLayer = "0"
            x1 = Double.NaN
            y1 = Double.NaN
            x2 = Double.NaN
            y2 = Double.NaN
            polyClosed = false
            polyPts.clear()
            pendingPolyX = Double.NaN
            labelText.setLength(0)
            insertName = ""
        }

        var i = 0
        while (i + 1 < lines.size) {
            val code = lines[i].toIntOrNull()
            val value = lines[i + 1]
            i += 2
            if (code == null) continue

            if (code == 0 && value == "SECTION") {
                flushEntity()
                if (i + 1 < lines.size && lines[i].toIntOrNull() == 2) {
                    section = lines[i + 1].uppercase(Locale.US)
                    i += 2
                }
                continue
            }
            if (code == 0 && value == "ENDSEC") {
                flushEntity()
                section = ""
                continue
            }

            if (section == "HEADER") {
                if (code == 9) currentVar = value
                else if (currentVar == "\$INSUNITS" && code == 70) {
                    insUnitsCode = value.toIntOrNull() ?: insUnitsCode
                }
            } else if (section == "ENTITIES") {
                if (code == 0) {
                    flushEntity()
                    activeEntity = value.uppercase(Locale.US)
                } else {
                    when (code) {
                        8 -> entLayer = value.ifEmpty { "0" }
                        10 -> {
                            val v = value.toDoubleOrNull()
                            if (v != null) {
                                if (activeEntity == "LWPOLYLINE") pendingPolyX = v
                                else x1 = v
                            }
                        }
                        20 -> {
                            val v = value.toDoubleOrNull()
                            if (v != null) {
                                if (activeEntity == "LWPOLYLINE") {
                                    if (!pendingPolyX.isNaN()) {
                                        polyPts.add(pendingPolyX to v)
                                        pendingPolyX = Double.NaN
                                    }
                                } else {
                                    y1 = v
                                }
                            }
                        }
                        11 -> x2 = value.toDoubleOrNull() ?: x2
                        21 -> y2 = value.toDoubleOrNull() ?: y2
                        70 -> if (activeEntity == "LWPOLYLINE") {
                            polyClosed = ((value.toIntOrNull() ?: 0) and 1) == 1
                        }
                        1, 3 -> if (activeEntity == "TEXT" || activeEntity == "MTEXT") {
                            labelText.append(value)
                        }
                        2 -> if (activeEntity == "INSERT") insertName = value
                    }
                }
            }
        }
        flushEntity()

        // Infer unit scale to meters cleanly using $INSUNITS or coordinate magnitude
        val allPts = buildList {
            dxfLines.forEach { add(it.x1 to it.y1); add(it.x2 to it.y2) }
            dxfPolys.forEach { poly -> addAll(poly.pts) }
        }
        val minX = allPts.minOfOrNull { it.first } ?: 0.0
        val maxX = allPts.maxOfOrNull { it.first } ?: 0.0
        val minY = allPts.minOfOrNull { it.second } ?: 0.0
        val maxY = allPts.maxOfOrNull { it.second } ?: 0.0
        val span = maxOf(maxX - minX, maxY - minY)

        val (unitLabel, toMeters) = when (insUnitsCode) {
            1 -> "Inches (DXF INSUNITS=1)" to 0.0254
            2 -> "Feet (DXF INSUNITS=2)" to 0.3048
            4 -> "Millimeters (DXF INSUNITS=4)" to 0.001
            5 -> "Centimeters (DXF INSUNITS=5)" to 0.01
            6 -> "Meters (DXF INSUNITS=6)" to 1.0
            else -> when {
                span > 1500.0 -> "Inferred Millimeters (span=${span.roundToInt()})" to 0.001
                span > 150.0 -> "Inferred Centimeters (span=${span.roundToInt()})" to 0.01
                else -> "Inferred Meters (span=${fmt2(span)})" to 1.0
            }
        }

        // Convert LWPOLYLINE segments into metric segments
        val allMetricSegs = mutableListOf<Triple<String, Pair<Double, Double>, Pair<Double, Double>>>()
        dxfLines.forEach { seg ->
            val lenM = seg.len * toMeters
            if (lenM >= 0.25) {
                allMetricSegs.add(
                    Triple(
                        seg.layer,
                        ((seg.x1 - minX) * toMeters) to ((seg.y1 - minY) * toMeters),
                        ((seg.x2 - minX) * toMeters) to ((seg.y2 - minY) * toMeters)
                    )
                )
            }
        }
        dxfPolys.forEach { poly ->
            val count = if (poly.closed) poly.pts.size else poly.pts.size - 1
            for (idx in 0 until count) {
                val p1 = poly.pts[idx]
                val p2 = poly.pts[(idx + 1) % poly.pts.size]
                val mx1 = (p1.first - minX) * toMeters
                val my1 = (p1.second - minY) * toMeters
                val mx2 = (p2.first - minX) * toMeters
                val my2 = (p2.second - minY) * toMeters
                if (hypot(mx2 - mx1, my2 - my1) >= 0.25) {
                    allMetricSegs.add(Triple(poly.layer, mx1 to my1, mx2 to my2))
                }
            }
        }

        // Prioritize architectural wall/partition/grid layers first
        val wallLayerRegex = Regex("(?i)(wall|block|masonry|part|arch|a-wall|s-wall|ext|int|grid|beam|0)")
        val sortedSegs = allMetricSegs.sortedByDescending { (layer, p1, p2) ->
            val layerBonus = if (wallLayerRegex.containsMatchIn(layer)) 1000.0 else 0.0
            val len = hypot(p2.first - p1.first, p2.second - p1.second)
            layerBonus + len
        }

        val sb = StringBuilder()
        sb.appendLine("=== ARCHITECTURAL / STRUCTURAL DXF CAD DIGEST: $fileName ===")
        sb.appendLine("Units: $unitLabel | Normalized Footprint: ${fmt2((maxX - minX) * toMeters)}m x ${fmt2((maxY - minY) * toMeters)}m")
        sb.appendLine("Layers Found: ${layerCounts.entries.sortedByDescending { it.value }.take(25).joinToString { "${it.key}(${it.value})" }}")
        sb.appendLine("\nVector Segments Normalized to (0,0) in METERS (layer | x1,y1 -> x2,y2 | lenM):")
        sortedSegs.take(360).forEach { (layer, p1, p2) ->
            val lenM = hypot(p2.first - p1.first, p2.second - p1.second)
            sb.appendLine("[$layer] (${fmt2(p1.first)},${fmt2(p1.second)}) -> (${fmt2(p2.first)},${fmt2(p2.second)}) = ${fmt2(lenM)}m")
        }
        if (dxfInserts.isNotEmpty()) {
            sb.appendLine("\nCAD Block Inserts (Doors / Windows / Columns) in METERS:")
            dxfInserts.take(150).forEach { ins ->
                sb.appendLine("[${ins.layer}] block=${ins.blockName} at (${fmt2((ins.x - minX) * toMeters)},${fmt2((ins.y - minY) * toMeters)})")
            }
        }
        if (dxfLabels.isNotEmpty()) {
            sb.appendLine("\nDrawing Text / Grid / Schedule Annotations in METERS:")
            dxfLabels.take(220).forEach { lbl ->
                sb.appendLine("[${lbl.layer}] \"${lbl.text}\" at (${fmt2((lbl.x - minX) * toMeters)},${fmt2((lbl.y - minY) * toMeters)})")
            }
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 2. BIM IFC Parser (Revit / ArchiCAD / ProtaStructure / Tekla IFC STEP)
    // ─────────────────────────────────────────────────────────────────────────────
    internal fun parseIfcToSummary(text: String, fileName: String): String {
        val sb = StringBuilder()
        sb.appendLine("=== BIM IFC ARCHITECTURAL/STRUCTURAL MODEL DIGEST: $fileName ===")
        val targetEntityRegex = Regex(
            "^#\\d+\\s*=\\s*(IFCSIUNIT|IFCUNITASSIGNMENT|IFCBUILDINGSTOREY|IFCRELCONTAINEDINSPATIALSTRUCTURE|IFCRELAGGREGATES|IFCSPACE|IFCWALL|IFCWALLSTANDARDCASE|IFCCURTAINWALL|IFCDOOR|IFCWINDOW|IFCCOLUMN|IFCBEAM|IFCSLAB|IFCPROPERTYSINGLEVALUE|IFCQUANTITYLENGTH|IFCQUANTITYAREA)\\s*\\(",
            RegexOption.IGNORE_CASE
        )
        var count = 0
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (targetEntityRegex.containsMatchIn(line)) {
                sb.appendLine(line.take(260))
                count++
                if (sb.length >= MAX_OUTPUT_CHARS - 256) return@forEach
            }
        }
        if (count == 0) {
            sb.appendLine(text.take(MAX_OUTPUT_CHARS - 200))
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 3. ETABS / SAP2000 / SAFE / STAAD.Pro Text Model Parser
    // ─────────────────────────────────────────────────────────────────────────────
    private fun parseStructuralTextModel(text: String, fileName: String, format: String): String {
        val sb = StringBuilder()
        sb.appendLine("=== STRUCTURAL SOFTWARE MODEL ($format): $fileName ===")
        val lines = text.lineSequence().map { it.trimEnd() }.toList()
        if (text.length <= MAX_OUTPUT_CHARS - 120) {
            sb.append(text)
            return sb.toString()
        }
        val keyRegex = Regex(
            "(?i)(\\$\\s*(CONTROLS|STORIES|GRIDS|LINE CONNECTIVITIES|AREA CONNECTIVITIES|WALL|SLAB|FRAME|MATERIAL)|UNIT|JOINT COORDINATES|MEMBER INCIDENCES|WALL|BEAM|COL|GRID|STORY|STOREY)"
        )
        var capturingSection = false
        for (line in lines) {
            if (line.trimStart().startsWith("$")) {
                capturingSection = keyRegex.containsMatchIn(line)
            }
            if (capturingSection || keyRegex.containsMatchIn(line)) {
                sb.appendLine(line.take(240))
                if (sb.length >= MAX_OUTPUT_CHARS - 200) break
            }
        }
        if (sb.length < 300) {
            sb.append(text.take(MAX_OUTPUT_CHARS - 200))
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // 4. XLSX / DOCX / ZIP Parser (ProtaStructure / Orion Takeoff & Reports)
    // ─────────────────────────────────────────────────────────────────────────────
    internal fun parseXlsxToSummary(bytes: ByteArray, fileName: String): String {
        val sharedStrings = mutableListOf<String>()
        val sheets = linkedMapOf<String, ByteArray>()

        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name.lowercase(Locale.US)
                        when {
                            name == "xl/sharedstrings.xml" -> {
                                sharedStrings.addAll(extractXlsxSharedStrings(zis.readBytes()))
                            }
                            name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                                if (sheets.size < 12) {
                                    sheets[entry.name] = zis.readBytes()
                                }
                            }
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            return "=== EXCEL WORKBOOK ($fileName) ===\nCould not unzip workbook (${e.localizedMessage ?: "error"})."
        }

        val sb = StringBuilder()
        sb.appendLine("=== EXCEL STRUCTURAL / QUANTITY TAKEOFF WORKBOOK: $fileName ===")
        for ((sheetName, sheetBytes) in sheets) {
            sb.appendLine("\n--- Sheet: $sheetName ---")
            parseXlsxSheetXml(sheetBytes, sharedStrings, sb)
            if (sb.length >= MAX_OUTPUT_CHARS - 200) break
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    private fun extractXlsxSharedStrings(xmlBytes: ByteArray): List<String> {
        val out = mutableListOf<String>()
        try {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(decodeText(xmlBytes)))
            var insideSi = false
            val current = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        if (parser.name == "si") {
                            insideSi = true
                            current.setLength(0)
                        }
                    }
                    XmlPullParser.TEXT -> if (insideSi) current.append(parser.text)
                    XmlPullParser.END_TAG -> if (parser.name == "si") {
                        out.add(current.toString().trim())
                        insideSi = false
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun parseXlsxSheetXml(
        xmlBytes: ByteArray,
        sharedStrings: List<String>,
        out: StringBuilder
    ) {
        try {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(decodeText(xmlBytes)))
            var currentRow = mutableListOf<String>()
            var cellType = ""
            var inVal = false
            var inInline = false
            val valBuf = StringBuilder()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && out.length < MAX_OUTPUT_CHARS - 200) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "row" -> currentRow = mutableListOf()
                        "c" -> {
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            valBuf.setLength(0)
                        }
                        "v" -> inVal = true
                        "is", "t" -> if (cellType == "inlineStr") inInline = true
                    }
                    XmlPullParser.TEXT -> if (inVal || inInline) valBuf.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "v" -> inVal = false
                        "is" -> inInline = false
                        "c" -> {
                            val raw = valBuf.toString().trim()
                            val resolved = when (cellType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                else -> raw
                            }
                            if (resolved.isNotEmpty()) currentRow.add(resolved)
                        }
                        "row" -> if (currentRow.isNotEmpty()) {
                            out.appendLine(currentRow.joinToString(" | "))
                        }
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
    }

    private fun parseDocxToSummary(bytes: ByteArray, fileName: String): String {
        val sb = StringBuilder()
        sb.appendLine("=== WORD / STRUCTURAL REPORT DOCUMENT: $fileName ===")
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.equals("word/document.xml", ignoreCase = true)) {
                        val parser = XmlPullParserFactory.newInstance().newPullParser()
                        parser.setInput(StringReader(decodeText(zis.readBytes())))
                        var inText = false
                        val para = StringBuilder()
                        var event = parser.eventType
                        while (event != XmlPullParser.END_DOCUMENT && sb.length < MAX_OUTPUT_CHARS - 200) {
                            when (event) {
                                XmlPullParser.START_TAG -> if (parser.name == "t") inText = true
                                XmlPullParser.TEXT -> if (inText) para.append(parser.text)
                                XmlPullParser.END_TAG -> when (parser.name) {
                                    "t" -> inText = false
                                    "tc" -> para.append(" | ")
                                    "p" -> {
                                        val line = para.toString().trim()
                                        if (line.isNotEmpty()) sb.appendLine(line)
                                        para.setLength(0)
                                    }
                                }
                            }
                            event = parser.next()
                        }
                        break
                    }
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            sb.appendLine("Could not parse DOCX XML (${e.localizedMessage ?: "error"}). Export as PDF or DXF.")
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    private fun parseZipArchiveToSummary(bytes: ByteArray, fileName: String): String {
        val sb = StringBuilder()
        sb.appendLine("=== ZIP STRUCTURAL ARCHIVE: $fileName ===")
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && sb.length < MAX_OUTPUT_CHARS - 400) {
                    if (!entry.isDirectory) {
                        val name = entry.name
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                        if (ext in setOf("dxf", "ifc", "csv", "txt", "json", "xml", "e2k", "std", "xlsx", "docx")) {
                            val entryBytes = zis.readBytes()
                            val parsed = parseDocument(entryBytes, name, null)
                            parsed.extractedSummaryText?.let {
                                sb.appendLine("\n[Entry: $name]")
                                sb.appendLine(it.take(12_000))
                            }
                        } else {
                            sb.appendLine("[Binary Entry: $name (${entry.size} bytes)]")
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            sb.appendLine("Could not read ZIP archive (${e.localizedMessage ?: "error"}). Unzip and attach the DXF/IFC/PDF directly.")
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    private fun parsePlainTextExport(text: String, fileName: String, formatLabel: String): String {
        val sb = StringBuilder()
        sb.appendLine("=== STRUCTURAL / ARCHITECTURAL $formatLabel EXPORT: $fileName ===")
        sb.append(text.trim().take(MAX_OUTPUT_CHARS - sb.length - 16))
        return sb.toString()
    }

    private fun stripRtf(rtf: String): String =
        rtf.replace(Regex("""\{\\\*[^{}]*\}"""), " ")
            .replace(Regex("""\\[a-zA-Z]+-?\d*\s?"""), " ")
            .replace("{", "")
            .replace("}", "")
            .replace(Regex("[ \t]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    // ─────────────────────────────────────────────────────────────────────────────
    // 5. Proprietary Binary Inspector (ProtaStructure .pst/.pb, Orion, DWG, MDB)
    // ─────────────────────────────────────────────────────────────────────────────
    internal fun parseBinaryStructuralOrCadFile(
        bytes: ByteArray,
        fileName: String,
        ext: String
    ): String {
        val headAscii = String(bytes, 0, minOf(bytes.size, 64), StandardCharsets.ISO_8859_1)
        val detectedFormat = when {
            headAscii.startsWith("AC10") -> "AutoCAD DWG (${headAscii.take(6)})"
            headAscii.contains("Standard Jet DB") || headAscii.contains("Standard ACE DB") ->
                "CSC Orion / ProtaStructure Database (.${ext.ifEmpty { "mdb" }})"
            ext in setOf("pst", "pb") -> "ProtaStructure Native Project (.$ext)"
            ext == "orion" -> "CSC Orion Structural Project (.orion)"
            ext == "dwg" -> "AutoCAD Binary DWG (.dwg)"
            ext in setOf("rvt", "rte", "rfa") -> "Autodesk Revit Binary BIM (.$ext)"
            ext == "pln" -> "ArchiCAD Binary Plan (.pln)"
            else -> "Proprietary CAD / Structural Binary (.${ext.ifEmpty { "bin" }})"
        }

        val tokens = linkedSetOf<String>()
        // Extract ASCII runs >= 4 chars
        val asciiBuf = StringBuilder()
        for (b in bytes) {
            val ch = b.toInt() and 0xFF
            if (ch in 32..126) {
                asciiBuf.append(ch.toChar())
            } else {
                if (asciiBuf.length >= 4) {
                    val s = asciiBuf.toString().trim()
                    if (isUsefulToken(s)) tokens.add(s)
                }
                asciiBuf.setLength(0)
                if (tokens.size >= 450) break
            }
        }
        // Extract UTF-16LE runs >= 4 chars (very common inside ProtaStructure / Orion / Revit files)
        val u16Buf = StringBuilder()
        var idx = 0
        while (idx + 1 < bytes.size && tokens.size < 700) {
            val lo = bytes[idx].toInt() and 0xFF
            val hi = bytes[idx + 1].toInt() and 0xFF
            if (hi == 0 && lo in 32..126) {
                u16Buf.append(lo.toChar())
                idx += 2
            } else {
                if (u16Buf.length >= 4) {
                    val s = u16Buf.toString().trim()
                    if (isUsefulToken(s)) tokens.add(s)
                }
                u16Buf.setLength(0)
                idx += if (u16Buf.isEmpty()) 1 else 2
            }
        }

        val prioritized = tokens.sortedByDescending { t ->
            if (WALL_OR_GRID_HINT_REGEX.containsMatchIn(t)) 1 else 0
        }.take(280)

        val sb = StringBuilder()
        sb.appendLine("=== $detectedFormat: $fileName (${bytes.size / 1024} KB) ===")
        sb.appendLine(
            "IMPORTANT NOTE: This is a proprietary binary project/CAD file. Embedded member, grid, layer, " +
                "and text metadata recovered from the binary container are listed below. If exact wall vector " +
                "coordinates/dimensions are not encoded in plain text below, explain clearly what metadata is " +
                "visible and advise the user to export DXF, IFC, PDF, or XLSX/CSV from their software for 100% vector precision."
        )
        sb.appendLine("\nRecovered Embedded Text / Structural Metadata:")
        if (prioritized.isEmpty()) {
            sb.appendLine("(No readable ASCII/UTF-16 strings recovered — encrypted/compressed proprietary binary.)")
        } else {
            prioritized.forEach { sb.appendLine("• $it") }
        }
        return sb.toString().take(MAX_OUTPUT_CHARS)
    }

    private fun isUsefulToken(s: String): Boolean {
        if (s.length < 3 || s.length > 140) return false
        val alnum = s.count { it.isLetterOrDigit() }
        if (alnum < 2) return false
        // Filter random binary garbage strings with many odd symbols
        val validRatio = alnum.toDouble() / s.length.toDouble()
        return validRatio >= 0.45 && !s.all { it == s[0] }
    }

    private fun fmt2(v: Double): String {
        val rounded = (v * 100.0).roundToInt() / 100.0
        return if (abs(rounded - rounded.toInt()) < 0.001) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", rounded)
        }
    }
}
