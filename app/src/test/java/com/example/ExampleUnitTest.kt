package com.example

import com.example.data.local.entity.BlockProject
import com.example.ui.viewmodel.BlockViewModel
import com.example.utils.ReportProjectEntry
import com.example.utils.buildNeatShareableReport
import com.example.utils.renderDocxBytes
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun docxExport_producesValidOoxmlZipAndEscapedXml() {
    val project = BlockProject(
      id = 1,
      name = "Phase 1 & 2 <Main> \"Block\"",
      blockWidthInches = 9.0,
      blockWidthMm = 225.0,
      wallCount = 2,
      storeyCount = 1,
      pricePerBlockNaira = 850.0,
      transportationCostNaira = 25000.0
    )
    val metrics = BlockViewModel.ProjectMetrics(
      storeyCount = 1,
      grossWallAreaM2 = 90.0,
      openingsAreaM2 = 6.0,
      netWallAreaM2 = 84.0,
      rawBlockCount = 840.0,
      finalBlockCount = 924,
      blockCost = 785400.0,
      cementBagsCount = 18,
      sandTonnes = 3.2,
      totalBoqCost = 810400.0
    )
    val entries = listOf(ReportProjectEntry(project, metrics))

    val neatText = buildNeatShareableReport(entries, "₦")
    assertTrue(neatText.contains("BLOCK MASTER"))
    assertTrue(neatText.contains("Phase 1 & 2 <Main> \"Block\"".uppercase()))

    val docxBytes = renderDocxBytes(entries, "₦")
    assertTrue(docxBytes.size > 500)

    val zipEntries = mutableMapOf<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(docxBytes)).use { zis ->
      var ze = zis.nextEntry
      while (ze != null) {
        zipEntries[ze.name] = zis.readBytes()
        zis.closeEntry()
        ze = zis.nextEntry
      }
    }

    assertTrue(zipEntries.containsKey("[Content_Types].xml"))
    assertTrue(zipEntries.containsKey("_rels/.rels"))
    assertTrue(zipEntries.containsKey("word/_rels/document.xml.rels"))
    assertTrue(zipEntries.containsKey("word/styles.xml"))
    assertTrue(zipEntries.containsKey("word/document.xml"))

    val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    zipEntries.forEach { (name, xmlBytes) ->
      assertEquals("XML declaration must start at byte 0 in $name", '<'.code.toByte(), xmlBytes[0])
      dbf.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
    }

    val documentXml = zipEntries.getValue("word/document.xml").toString(Charsets.UTF_8)
    assertTrue(documentXml.contains("<w:tblGrid>"))
    assertTrue(documentXml.contains("<w:tblStyle w:val=\"TableNormal\"/>"))
    assertTrue(documentXml.contains("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\""))
    assertTrue(documentXml.contains("&amp;"))
    assertTrue(documentXml.contains("&lt;Main&gt;"))
    assertTrue(documentXml.contains("&quot;Block&quot;"))
  }
}
