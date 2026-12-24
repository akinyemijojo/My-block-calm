package com.example.utils

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.local.entity.BlockProject
import com.example.ui.viewmodel.BlockViewModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ReportProjectEntry(
    val project: BlockProject,
    val metrics: BlockViewModel.ProjectMetrics
)

data class ExportedDocumentResult(
    val fileName: String,
    val shareUri: Uri,
    val downloadsUri: Uri?,
    val mimeType: String,
    val savedLocationMessage: String
)

private fun formatReportMoney(amount: Double, currencySymbol: String): String {
    val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }
    return "$currencySymbol${formatter.format(amount)}"
}

private fun formatNum(value: Double, decimals: Int = 2): String {
    return String.format(Locale.US, "%.${decimals}f", value)
}

fun buildNeatShareableReport(
    entries: List<ReportProjectEntry>,
    currencySymbol: String
): String {
    val dateLabel = SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault()).format(Date())
    val totalNetArea = entries.sumOf { it.metrics.netWallAreaM2 }
    val totalGrossArea = entries.sumOf { it.metrics.grossWallAreaM2 }
    val totalOpeningsArea = entries.sumOf { it.metrics.openingsAreaM2 }
    val totalBlocks = entries.sumOf { it.metrics.finalBlockCount }
    val totalCementBags = entries.sumOf { it.metrics.cementBagsCount }
    val totalSandTonnes = entries.sumOf { it.metrics.sandTonnes }
    val totalBlocksCost = entries.sumOf { it.metrics.blockCost }
    val totalLogistics = entries.sumOf { it.project.transportationCostNaira }
    val grandTotal = entries.sumOf { it.metrics.totalBoqCost }

    val sb = StringBuilder()
    sb.append("BLOCK MASTER — MASONRY & COST REPORT\n")
    sb.append("Generated: ").append(dateLabel).append("\n")
    sb.append("Projects Included: ").append(entries.size).append("\n")
    sb.append("----------------------------------------\n\n")

    entries.forEachIndexed { index, (p, m) ->
        val walls = p.getParsedWalls(p.wallCount)
        val totalDoors = walls.sumOf { it.doorCount }
        val totalWindows = walls.sumOf { it.windowCount }
        val totalLength = walls.sumOf { it.length }
        val avgHeight = if (walls.isNotEmpty()) walls.map { it.height }.average() else p.wallHeightM
        val rawBlocksRounded = if (m.rawBlockCount <= 0.0) 0 else kotlin.math.ceil(m.rawBlockCount - 1e-9).toInt()
        val extraWastageBlocks = (m.finalBlockCount - rawBlocksRounded).coerceAtLeast(0)
        val mixStr = "${if (m.mixCementParts % 1.0 == 0.0) m.mixCementParts.toInt() else formatNum(m.mixCementParts, 1)}:${if (m.mixSandParts % 1.0 == 0.0) m.mixSandParts.toInt() else formatNum(m.mixSandParts, 1)}"

        sb.append("${index + 1}. ${p.name.trim().uppercase(Locale.getDefault())}\n")
        sb.append("   Block Type      : ${formatNum(p.blockWidthInches, 1)}\" (${p.blockWidthMm.toInt()}mm) Sandcrete Hollow\n")
        sb.append("   Building Storeys: ${m.storeyCount} storey(s) (${walls.size} wall(s) total)\n")
        sb.append("   Walls Summary   : ${walls.size} wall(s) | Total Length ${formatNum(totalLength, 1)}m | Avg Height ${formatNum(avgHeight, 1)}m\n")
        if (m.storeyBreakdown.size > 1) {
            m.storeyBreakdown.forEach { st ->
                sb.append("     - ${st.floorName}: ${st.wallCount} walls, ${formatNum(st.netAreaM2)} m2 net, ${st.standaloneBlockCount} blocks\n")
            }
        }
        sb.append("   Area Breakdown  : Gross ${formatNum(m.grossWallAreaM2)} m2 - Openings ${formatNum(m.openingsAreaM2)} m2 (${totalDoors}D, ${totalWindows}W) = Net ${formatNum(m.netWallAreaM2)} m2\n")
        sb.append("   Blocks Needed   : ${m.finalBlockCount} pcs (incl. ${p.wastageFactorPercent.toInt()}% wastage = +$extraWastageBlocks pcs)\n")
        sb.append("   Block Mix ($mixStr): ${m.cementBagsCount} cement bag(s) | ${formatNum(m.sandTonnes)} tonnes sharp sand\n")
        sb.append("   Pricing Detail  : ${formatReportMoney(p.pricePerBlockNaira, currencySymbol)} / block\n")
        sb.append("   Blocks Subtotal : ${formatReportMoney(m.blockCost, currencySymbol)}\n")
        sb.append("   Logistics Fee   : ${formatReportMoney(p.transportationCostNaira, currencySymbol)}\n")
        sb.append("   Project Total   : ${formatReportMoney(m.totalBoqCost, currencySymbol)}\n\n")
    }

    val mixLabels = entries.map { e ->
        val c = e.metrics.mixCementParts
        val s = e.metrics.mixSandParts
        "${if (c % 1.0 == 0.0) c.toInt() else formatNum(c, 1)}:${if (s % 1.0 == 0.0) s.toInt() else formatNum(s, 1)}"
    }.distinct()
    val summaryMixTag = if (mixLabels.size == 1) "${mixLabels.first()} block mix" else "block mix"

    sb.append("----------------------------------------\n")
    sb.append("COMBINED PROJECT SUMMARY\n")
    sb.append("----------------------------------------\n")
    sb.append("Gross Wall Area    : ${formatNum(totalGrossArea)} m2\n")
    sb.append("Openings Deducted  : ${formatNum(totalOpeningsArea)} m2\n")
    sb.append("Net Wall Area      : ${formatNum(totalNetArea)} m2\n")
    sb.append("Total Hollow Blocks: $totalBlocks pcs\n")
    sb.append("Estimated Cement   : $totalCementBags bag(s) ($summaryMixTag)\n")
    sb.append("Estimated Sand     : ${formatNum(totalSandTonnes)} tonnes sharp sand\n")
    sb.append("Total Blocks Cost  : ${formatReportMoney(totalBlocksCost, currencySymbol)}\n")
    sb.append("Total Logistics    : ${formatReportMoney(totalLogistics, currencySymbol)}\n")
    sb.append("----------------------------------------\n")
    sb.append("GRAND TOTAL ESTIMATE: ${formatReportMoney(grandTotal, currencySymbol)}\n")
    sb.append("(Calculation: [Blocks incl. Wastage x Rate/Block] + Logistics)\n\n")
    sb.append("Prepared with Block Master by AJO")
    return sb.toString()
}

fun buildEmailSubject(entries: List<ReportProjectEntry>): String {
    return if (entries.size == 1) {
        "Block Master Masonry Report — ${entries.first().project.name}"
    } else {
        "Block Master Combined Masonry Report (${entries.size} Projects)"
    }
}

fun exportReportToPdf(
    context: Context,
    entries: List<ReportProjectEntry>,
    currencySymbol: String
): ExportedDocumentResult {
    val mime = "application/pdf"
    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val fileName = "BlockMaster_Report_$stamp.pdf"
    val pdfBytes = renderPdfBytes(entries, currencySymbol)
    return persistExportedBytes(context, fileName, mime, pdfBytes)
}

fun exportReportToWord(
    context: Context,
    entries: List<ReportProjectEntry>,
    currencySymbol: String
): ExportedDocumentResult {
    val mime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val fileName = "BlockMaster_Report_$stamp.docx"
    val docxBytes = renderDocxBytes(entries, currencySymbol)
    return persistExportedBytes(context, fileName, mime, docxBytes)
}

private fun persistExportedBytes(
    context: Context,
    fileName: String,
    mimeType: String,
    bytes: ByteArray
): ExportedDocumentResult {
    val cacheReportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
    val shareFile = File(cacheReportsDir, fileName)
    FileOutputStream(shareFile).use { it.write(bytes) }
    val shareUri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        shareFile
    )

    var downloadsUri: Uri? = null
    var savedMsg = "Saved report ready to share ($fileName)"

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/BlockMaster"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val inserted = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (inserted != null) {
                resolver.openOutputStream(inserted)?.use { out: OutputStream ->
                    out.write(bytes)
                }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(inserted, values, null, null)
                downloadsUri = inserted
                savedMsg = "Saved to Downloads/BlockMaster/$fileName"
            }
        } catch (_: Exception) {
            downloadsUri = null
        }
    }

    if (downloadsUri == null) {
        val docsDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
            "reports"
        ).apply { mkdirs() }
        val localSaved = File(docsDir, fileName)
        FileOutputStream(localSaved).use { it.write(bytes) }
        savedMsg = "Saved report: $fileName"
    }

    return ExportedDocumentResult(
        fileName = fileName,
        shareUri = shareUri,
        downloadsUri = downloadsUri,
        mimeType = mimeType,
        savedLocationMessage = savedMsg
    )
}

private fun renderPdfBytes(
    entries: List<ReportProjectEntry>,
    currencySymbol: String
): ByteArray {
    val doc = PdfDocument()
    val pageWidth = 595
    val pageHeight = 842
    val margin = 36f
    val contentWidth = pageWidth - (margin * 2)

    val paintTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 16f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val paintSubtitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(219, 234, 254)
        textSize = 9.5f
    }
    val paintSection = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(29, 78, 216)
        textSize = 11f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val paintHeading = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 23, 42)
        textSize = 11f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val paintBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(51, 65, 85)
        textSize = 9.5f
    }
    val paintBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 23, 42)
        textSize = 9.5f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val paintTotal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val paintBgHeader = Paint().apply { color = Color.rgb(15, 23, 42) }
    val paintBgCard = Paint().apply { color = Color.rgb(248, 250, 252) }
    val paintBgAccent = Paint().apply { color = Color.rgb(37, 99, 235) }
    val paintBorder = Paint().apply {
        color = Color.rgb(203, 213, 225)
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }

    val safeCurrency = when {
        currencySymbol.trim() == "₦" && !paintBody.hasGlyph("\u20A6") -> "NGN "
        currencySymbol.trim() == "₵" && !paintBody.hasGlyph("\u20B5") -> "GHS "
        currencySymbol.trim() == "₹" && !paintBody.hasGlyph("\u20B9") -> "INR "
        currencySymbol.trim() == "€" && !paintBody.hasGlyph("\u20AC") -> "EUR "
        currencySymbol.trim() == "£" && !paintBody.hasGlyph("\u00A3") -> "GBP "
        currencySymbol.any { it.code > 127 && !paintBody.hasGlyph(it.toString()) } ->
            "${CurrencyCatalog.codeForSymbol(currencySymbol)} "
        else -> currencySymbol
    }

    val dateLabel = SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault()).format(Date())
    var pageNumber = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
    var canvas: Canvas = page.canvas
    var y = 0f

    fun drawPageHeader() {
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 76f, paintBgHeader)
        canvas.drawText("BLOCK MASTER — MASONRY & COST REPORT", margin, 34f, paintTitle)
        canvas.drawText(
            "Generated: $dateLabel   |   Selected Projects: ${entries.size}   |   Page $pageNumber",
            margin,
            54f,
            paintSubtitle
        )
        y = 98f
    }

    fun ensureSpace(neededHeight: Float) {
        if (y + neededHeight > pageHeight - 48f) {
            doc.finishPage(page)
            pageNumber += 1
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            drawPageHeader()
        }
    }

    fun drawRow(label: String, value: String, leftX: Float, rightX: Float, rowY: Float, boldValue: Boolean = false) {
        canvas.drawText(label, leftX, rowY, paintBody)
        val p = if (boldValue) paintBold else paintBody
        val w = p.measureText(value)
        canvas.drawText(value, rightX - w, rowY, p)
    }

    drawPageHeader()

    // Combined summary strip first so client sees numbers immediately
    val totalNetArea = entries.sumOf { it.metrics.netWallAreaM2 }
    val totalBlocks = entries.sumOf { it.metrics.finalBlockCount }
    val totalCement = entries.sumOf { it.metrics.cementBagsCount }
    val totalSand = entries.sumOf { it.metrics.sandTonnes }
    val totalBlocksCost = entries.sumOf { it.metrics.blockCost }
    val totalLogistics = entries.sumOf { it.project.transportationCostNaira }
    val grandTotal = entries.sumOf { it.metrics.totalBoqCost }

    canvas.drawText("EXECUTIVE SUMMARY", margin, y, paintSection)
    y += 10f

    val summaryTop = y
    val summaryHeight = 112f
    canvas.drawRoundRect(margin, summaryTop, margin + contentWidth, summaryTop + summaryHeight, 8f, 8f, paintBgCard)
    canvas.drawRoundRect(margin, summaryTop, margin + contentWidth, summaryTop + summaryHeight, 8f, 8f, paintBorder)

    val leftColX = margin + 14f
    val rightColX = margin + contentWidth - 14f
    var sy = summaryTop + 20f
    drawRow("Total Net Wall Area:", "${formatNum(totalNetArea)} m2", leftColX, rightColX, sy, true)
    sy += 16f
    drawRow("Total Sandcrete Hollow Blocks:", "$totalBlocks pcs", leftColX, rightColX, sy, true)
    sy += 16f
    drawRow("Estimated Block Mix:", "$totalCement cement bags  |  ${formatNum(totalSand)} tonnes sharp sand", leftColX, rightColX, sy)
    sy += 16f
    drawRow("Blocks Subtotal + Logistics:", "${formatReportMoney(totalBlocksCost, safeCurrency)}  +  ${formatReportMoney(totalLogistics, safeCurrency)}", leftColX, rightColX, sy)
    sy += 20f
    canvas.drawRect(margin + 10f, sy - 14f, margin + contentWidth - 10f, sy + 10f, paintBgAccent)
    canvas.drawText("GRAND TOTAL ESTIMATE:", leftColX, sy + 2f, paintTotal)
    val gtText = formatReportMoney(grandTotal, safeCurrency)
    canvas.drawText(gtText, rightColX - paintTotal.measureText(gtText), sy + 2f, paintTotal)

    y = summaryTop + summaryHeight + 24f
    canvas.drawText("PROJECT BREAKDOWN", margin, y, paintSection)
    y += 12f

    entries.forEachIndexed { idx, (p, m) ->
        val extraStoreyRows = if (m.storeyBreakdown.size > 1) m.storeyBreakdown.size else 0
        val cardHeight = 136f + (extraStoreyRows * 13f)
        ensureSpace(cardHeight + 12f)

        val walls = p.getParsedWalls(p.wallCount)
        val totalDoors = walls.sumOf { it.doorCount }
        val totalWindows = walls.sumOf { it.windowCount }
        val totalLen = walls.sumOf { it.length }
        val avgH = if (walls.isNotEmpty()) walls.map { it.height }.average() else p.wallHeightM
        val baseRounded = if (m.rawBlockCount <= 0.0) 0 else kotlin.math.ceil(m.rawBlockCount - 1e-9).toInt()
        val extraWastage = (m.finalBlockCount - baseRounded).coerceAtLeast(0)

        val top = y
        canvas.drawRoundRect(margin, top, margin + contentWidth, top + cardHeight, 8f, 8f, paintBgCard)
        canvas.drawRoundRect(margin, top, margin + contentWidth, top + cardHeight, 8f, 8f, paintBorder)

        var cy = top + 20f
        canvas.drawText("${idx + 1}. ${p.name.trim()}", leftColX, cy, paintHeading)
        val unitLabel = "${m.storeyCount} Storey(s) | ${formatNum(p.blockWidthInches, 1)}\" Block"
        canvas.drawText(unitLabel, rightColX - paintSection.measureText(unitLabel), cy, paintSection)

        cy += 18f
        drawRow(
            "Storeys & Walls:",
            "${m.storeyCount} storey(s), ${walls.size} wall(s), ${formatNum(totalLen, 1)}m total L x ${formatNum(avgH, 1)}m avg H",
            leftColX,
            rightColX,
            cy
        )
        if (m.storeyBreakdown.size > 1) {
            m.storeyBreakdown.forEach { st ->
                cy += 13f
                drawRow(
                    "  • ${st.floorName}:",
                    "${st.wallCount} walls | ${formatNum(st.netAreaM2)} m2 net | ${st.standaloneBlockCount} pcs",
                    leftColX,
                    rightColX,
                    cy
                )
            }
        }
        cy += 15f
        drawRow(
            "Area & Openings:",
            "Gross ${formatNum(m.grossWallAreaM2)} m2 - Openings ${formatNum(m.openingsAreaM2)} m2 (${totalDoors}D/${totalWindows}W) = Net ${formatNum(m.netWallAreaM2)} m2",
            leftColX,
            rightColX,
            cy
        )
        cy += 15f
        drawRow(
            "Blocks Required (incl. ${p.wastageFactorPercent.toInt()}% wastage):",
            "${m.finalBlockCount} pcs (+$extraWastage wastage buffer)",
            leftColX,
            rightColX,
            cy,
            true
        )
        cy += 15f
        val pMixStr = "${if (m.mixCementParts % 1.0 == 0.0) m.mixCementParts.toInt() else formatNum(m.mixCementParts, 1)}:${if (m.mixSandParts % 1.0 == 0.0) m.mixSandParts.toInt() else formatNum(m.mixSandParts, 1)}"
        drawRow(
            "Block Mix ($pMixStr Molding):",
            "${m.cementBagsCount} cement bag(s)  |  ${formatNum(m.sandTonnes)} tonnes sharp sand",
            leftColX,
            rightColX,
            cy
        )
        cy += 15f
        drawRow(
            "Block Rate & Logistics:",
            "${formatReportMoney(p.pricePerBlockNaira, safeCurrency)}/pc  |  Logistics: ${formatReportMoney(p.transportationCostNaira, safeCurrency)}",
            leftColX,
            rightColX,
            cy
        )
        cy += 18f
        drawRow(
            "Project Total:",
            formatReportMoney(m.totalBoqCost, safeCurrency),
            leftColX,
            rightColX,
            cy,
            true
        )

        y = top + cardHeight + 12f
    }

    ensureSpace(34f)
    canvas.drawText(
        "Formula: Grand Total = (Total Blocks incl. Wastage x Price per Block) + Logistics. Generated by Block Master by AJO.",
        margin,
        y + 12f,
        paintBody
    )

    doc.finishPage(page)
    val out = ByteArrayOutputStream()
    doc.writeTo(out)
    doc.close()
    return out.toByteArray()
}

private fun escapeXml(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input) {
        val code = ch.code
        if (code < 0x20 && code != 0x09 && code != 0x0A && code != 0x0D) continue
        when (ch) {
            '&' -> sb.append("&amp;")
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&apos;")
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}

private fun docxParagraph(text: String, bold: Boolean = false, sizeHalfPt: Int = 22, colorHex: String = "1E293B"): String {
    val bTag = if (bold) "<w:b/>" else ""
    return """
        <w:p>
          <w:pPr><w:spacing w:before="60" w:after="60"/></w:pPr>
          <w:r>
            <w:rPr>$bTag<w:color w:val="$colorHex"/><w:sz w:val="$sizeHalfPt"/><w:szCs w:val="$sizeHalfPt"/></w:rPr>
            <w:t xml:space="preserve">${escapeXml(text)}</w:t>
          </w:r>
        </w:p>
    """.trimIndent()
}

private fun docxKeyValueRow(label: String, value: String, boldValue: Boolean = false): String {
    val valBold = if (boldValue) "<w:b/>" else ""
    return """
        <w:tr>
          <w:tc>
            <w:tcPr><w:tcW w:w="4200" w:type="dxa"/><w:shd w:val="clear" w:color="auto" w:fill="F8FAFC"/></w:tcPr>
            <w:p><w:pPr><w:spacing w:before="40" w:after="40"/></w:pPr><w:r><w:rPr><w:color w:val="334155"/><w:sz w:val="20"/><w:szCs w:val="20"/></w:rPr><w:t xml:space="preserve">${escapeXml(label)}</w:t></w:r></w:p>
          </w:tc>
          <w:tc>
            <w:tcPr><w:tcW w:w="5100" w:type="dxa"/><w:shd w:val="clear" w:color="auto" w:fill="FFFFFF"/></w:tcPr>
            <w:p><w:pPr><w:spacing w:before="40" w:after="40"/></w:pPr><w:r><w:rPr>$valBold<w:color w:val="0F172A"/><w:sz w:val="20"/><w:szCs w:val="20"/></w:rPr><w:t xml:space="preserve">${escapeXml(value)}</w:t></w:r></w:p>
          </w:tc>
        </w:tr>
    """.trimIndent()
}

private fun docxTable(rowsMarkup: String): String {
    return """
        <w:tbl>
          <w:tblPr>
            <w:tblStyle w:val="TableNormal"/>
            <w:tblW w:w="9300" w:type="dxa"/>
            <w:tblBorders>
              <w:top w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
              <w:left w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
              <w:bottom w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
              <w:right w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
              <w:insideH w:val="single" w:sz="4" w:space="0" w:color="E2E8F0"/>
              <w:insideV w:val="single" w:sz="4" w:space="0" w:color="E2E8F0"/>
            </w:tblBorders>
            <w:tblLayout w:type="fixed"/>
          </w:tblPr>
          <w:tblGrid>
            <w:gridCol w:w="4200"/>
            <w:gridCol w:w="5100"/>
          </w:tblGrid>
          $rowsMarkup
        </w:tbl>
    """.trimIndent()
}

internal fun renderDocxBytes(
    entries: List<ReportProjectEntry>,
    currencySymbol: String
): ByteArray {
    val dateLabel = SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault()).format(Date())
    val totalNetArea = entries.sumOf { it.metrics.netWallAreaM2 }
    val totalGrossArea = entries.sumOf { it.metrics.grossWallAreaM2 }
    val totalOpenings = entries.sumOf { it.metrics.openingsAreaM2 }
    val totalBlocks = entries.sumOf { it.metrics.finalBlockCount }
    val totalCement = entries.sumOf { it.metrics.cementBagsCount }
    val totalSand = entries.sumOf { it.metrics.sandTonnes }
    val totalBlocksCost = entries.sumOf { it.metrics.blockCost }
    val totalLogistics = entries.sumOf { it.project.transportationCostNaira }
    val grandTotal = entries.sumOf { it.metrics.totalBoqCost }

    val bodyXml = StringBuilder()
    bodyXml.append(docxParagraph("BLOCK MASTER — MASONRY & COST REPORT", bold = true, sizeHalfPt = 32, colorHex = "1D4ED8"))
    bodyXml.append(docxParagraph("Generated: $dateLabel   |   Projects Included: ${entries.size}", bold = false, sizeHalfPt = 20, colorHex = "475569"))
    bodyXml.append(docxParagraph("OVERALL COMBINED SUMMARY", bold = true, sizeHalfPt = 24, colorHex = "0F172A"))
    bodyXml.append(
        docxTable(
            listOf(
                docxKeyValueRow("Gross Wall Surface Area", "${formatNum(totalGrossArea)} m²"),
                docxKeyValueRow("Openings Deducted (Doors & Windows)", "${formatNum(totalOpenings)} m²"),
                docxKeyValueRow("Net Wall Surface Area", "${formatNum(totalNetArea)} m²", boldValue = true),
                docxKeyValueRow("Total Sandcrete Hollow Blocks (incl. Wastage)", "$totalBlocks pcs", boldValue = true),
                docxKeyValueRow("Estimated Cement (Block Mix)", "$totalCement bag(s)"),
                docxKeyValueRow("Estimated Sharp Sand", "${formatNum(totalSand)} tonnes"),
                docxKeyValueRow("Total Blocks Cost", formatReportMoney(totalBlocksCost, currencySymbol)),
                docxKeyValueRow("Total Logistics & Delivery", formatReportMoney(totalLogistics, currencySymbol)),
                docxKeyValueRow("GRAND TOTAL ESTIMATE", formatReportMoney(grandTotal, currencySymbol), boldValue = true)
            ).joinToString("\n")
        )
    )

    bodyXml.append(docxParagraph("PROJECT-BY-PROJECT DETAILS", bold = true, sizeHalfPt = 24, colorHex = "0F172A"))

    entries.forEachIndexed { idx, (p, m) ->
        val walls = p.getParsedWalls(p.wallCount)
        val totalDoors = walls.sumOf { it.doorCount }
        val totalWindows = walls.sumOf { it.windowCount }
        val totalLen = walls.sumOf { it.length }
        val avgH = if (walls.isNotEmpty()) walls.map { it.height }.average() else p.wallHeightM
        val baseRounded = if (m.rawBlockCount <= 0.0) 0 else kotlin.math.ceil(m.rawBlockCount - 1e-9).toInt()
        val extraWastage = (m.finalBlockCount - baseRounded).coerceAtLeast(0)

        bodyXml.append(docxParagraph("${idx + 1}. ${p.name.trim()}", bold = true, sizeHalfPt = 24, colorHex = "1D4ED8"))
        val docxRows = mutableListOf(
            docxKeyValueRow("Block Specification", "${formatNum(p.blockWidthInches, 1)}\" (${p.blockWidthMm.toInt()}mm) Sandcrete Hollow Block"),
            docxKeyValueRow("Storey & Wall Configuration", "${m.storeyCount} storey(s) • ${walls.size} wall(s) • Total Length ${formatNum(totalLen, 1)}m × Avg Height ${formatNum(avgH, 1)}m")
        )
        if (m.storeyBreakdown.size > 1) {
            val floorStr = m.storeyBreakdown.joinToString("; ") { st ->
                "${st.floorName}: ${st.wallCount} walls, ${formatNum(st.netAreaM2)} m², ${st.standaloneBlockCount} blocks"
            }
            docxRows.add(docxKeyValueRow("Storey Breakdown", floorStr))
        }
        docxRows.addAll(
            listOf(
                docxKeyValueRow("Openings Deducted", "$totalDoors Door(s), $totalWindows Window(s) (${formatNum(m.openingsAreaM2)} m²)"),
                docxKeyValueRow("Net Wall Area", "${formatNum(m.netWallAreaM2)} m²"),
                docxKeyValueRow("Blocks Required", "${m.finalBlockCount} pcs (incl. ${p.wastageFactorPercent.toInt()}% wastage = +$extraWastage pcs)", boldValue = true),
                docxKeyValueRow("Block Mix Materials Estimate", "${m.cementBagsCount} cement bag(s) & ${formatNum(m.sandTonnes)} tonnes sharp sand"),
                docxKeyValueRow("Unit Rate & Logistics", "${formatReportMoney(p.pricePerBlockNaira, currencySymbol)} / block • Logistics ${formatReportMoney(p.transportationCostNaira, currencySymbol)}"),
                docxKeyValueRow("Project Subtotal", formatReportMoney(m.totalBoqCost, currencySymbol), boldValue = true)
            )
        )
        bodyXml.append(docxTable(docxRows.joinToString("\n")))
    }

    bodyXml.append(docxParagraph("Calculation Formula: Grand Total = (Total Blocks incl. Wastage × Price per Block) + Logistics.", sizeHalfPt = 18, colorHex = "64748B"))
    bodyXml.append(docxParagraph("Prepared with Block Master by AJO.", sizeHalfPt = 18, colorHex = "64748B"))

    val contentTypesXml = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
          <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
          <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
        </Types>
    """.trimIndent()

    val relsXml = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
        </Relationships>
    """.trimIndent()

    val docRelsXml = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
        </Relationships>
    """.trimIndent()

    val stylesXml = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:docDefaults>
            <w:rPrDefault>
              <w:rPr>
                <w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/>
                <w:sz w:val="22"/>
                <w:szCs w:val="22"/>
              </w:rPr>
            </w:rPrDefault>
            <w:pPrDefault>
              <w:pPr><w:spacing w:after="80" w:line="260" w:lineRule="auto"/></w:pPr>
            </w:pPrDefault>
          </w:docDefaults>
          <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
            <w:name w:val="Normal"/>
          </w:style>
          <w:style w:type="table" w:default="1" w:styleId="TableNormal">
            <w:name w:val="Normal Table"/>
            <w:tblPr>
              <w:tblCellMar>
                <w:top w:w="80" w:type="dxa"/>
                <w:left w:w="120" w:type="dxa"/>
                <w:bottom w:w="80" w:type="dxa"/>
                <w:right w:w="120" w:type="dxa"/>
              </w:tblCellMar>
            </w:tblPr>
          </w:style>
        </w:styles>
    """.trimIndent()

    val documentXml = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
        append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">\n")
        append("  <w:body>\n")
        append(bodyXml)
        append("\n    <w:sectPr>\n")
        append("      <w:pgSz w:w=\"11906\" w:h=\"16838\"/>\n")
        append("      <w:pgMar w:top=\"1080\" w:right=\"1080\" w:bottom=\"1080\" w:left=\"1080\"/>\n")
        append("    </w:sectPr>\n")
        append("  </w:body>\n")
        append("</w:document>")
    }

    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zip ->
        fun writeEntry(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.trimStart().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        writeEntry("[Content_Types].xml", contentTypesXml)
        writeEntry("_rels/.rels", relsXml)
        writeEntry("word/_rels/document.xml.rels", docRelsXml)
        writeEntry("word/styles.xml", stylesXml)
        writeEntry("word/document.xml", documentXml)
    }
    return baos.toByteArray()
}

fun shareFileUri(context: Context, uri: Uri, mimeType: String, title: String) {
    try {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (_: Exception) {
        Toast.makeText(context, "No app available to share this file.", Toast.LENGTH_SHORT).show()
    }
}

fun openFileUri(context: Context, uri: Uri, mimeType: String) {
    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        clipData = ClipData.newRawUri("Document", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        val handlers = context.packageManager.queryIntentActivities(viewIntent, 0)
        if (handlers.isNotEmpty()) {
            val chooser = Intent.createChooser(viewIntent, "Open Document").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            return
        }
    } catch (_: Exception) {
    }
    try {
        context.startActivity(viewIntent)
    } catch (_: Exception) {
        Toast.makeText(
            context,
            "No viewer app found for this file type. Opening Share menu instead.",
            Toast.LENGTH_SHORT
        ).show()
        shareFileUri(context, uri, mimeType, "Open or Save Report")
    }
}

fun shareToEmailReport(
    context: Context,
    subject: String,
    bodyText: String,
    attachmentUri: Uri? = null,
    attachmentMime: String? = null
) {
    try {
        if (attachmentUri != null && attachmentMime != null) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = attachmentMime
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, bodyText)
                putExtra(Intent.EXTRA_STREAM, attachmentUri)
                clipData = ClipData.newRawUri(subject, attachmentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Send Report via Email").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            return
        }

        val mailtoUri = Uri.parse(
            "mailto:?subject=${URLEncoder.encode(subject, "UTF-8").replace("+", "%20")}" +
                "&body=${URLEncoder.encode(bodyText, "UTF-8").replace("+", "%20")}"
        )
        val emailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(emailIntent)
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = "message/rfc822"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, bodyText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(fallback, "Send Report via Email").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    } catch (_: Exception) {
        shareTextReport(context, bodyText)
    }
}

fun shareToWhatsAppReport(context: Context, text: String) {
    try {
        val escapedText = URLEncoder.encode(text, "UTF-8")
        val webUri = Uri.parse("https://api.whatsapp.com/send?text=$escapedText")
        val waIntent = Intent(Intent.ACTION_VIEW).apply {
            data = webUri
            `package` = "com.whatsapp"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(waIntent)
        } catch (_: Exception) {
            val waBusinessIntent = Intent(Intent.ACTION_VIEW).apply {
                data = webUri
                `package` = "com.whatsapp.w4b"
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(waBusinessIntent)
            } catch (_: Exception) {
                val browserIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            }
        }
    } catch (_: Exception) {
        shareTextReport(context, text)
    }
}

fun shareToXReport(context: Context, text: String) {
    try {
        val shortSummary = if (text.length > 260) text.take(255).trimEnd() + "..." else text
        val escapedText = URLEncoder.encode(shortSummary, "UTF-8")
        val webUri = Uri.parse("https://twitter.com/intent/tweet?text=$escapedText")
        val xIntent = Intent(Intent.ACTION_VIEW).apply {
            data = webUri
            `package` = "com.twitter.android"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(xIntent)
        } catch (_: Exception) {
            val browserIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
        }
    } catch (_: Exception) {
        shareTextReport(context, text)
    }
}

fun shareToInstagramReport(context: Context, text: String) {
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Masonry Report", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Masonry report copied! Opening Instagram...", Toast.LENGTH_SHORT).show()

        val pm = context.packageManager
        val igIntent = pm.getLaunchIntentForPackage("com.instagram.android")
            ?: pm.getLaunchIntentForPackage("com.instagram.lite")
        if (igIntent != null) {
            igIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(igIntent)
        } else {
            Toast.makeText(context, "Instagram app not found. Opening standard share...", Toast.LENGTH_LONG).show()
            shareTextReport(context, text)
        }
    } catch (_: Exception) {
        shareTextReport(context, text)
    }
}

fun shareTextReport(context: Context, text: String) {
    val intent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, text)
        type = "text/plain"
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(intent, "Share Masonry Quote Report").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}
