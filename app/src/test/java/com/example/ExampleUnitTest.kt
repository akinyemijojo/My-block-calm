package com.example

import com.example.data.local.entity.BlockProject
import com.example.data.remote.SubscriptionPlan
import com.example.data.remote.SubscriptionRepository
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
  fun subscriptionPlans_matchBackendUsdAndNairaPricing() {
    assertEquals(500, SubscriptionPlan.WEEKLY.priceNaira)
    assertEquals(100, SubscriptionPlan.WEEKLY.priceUsdCents)
    assertEquals("$1.00", SubscriptionPlan.WEEKLY.priceUsdLabel)
    assertEquals(7, SubscriptionPlan.WEEKLY.durationDays)

    assertEquals(1500, SubscriptionPlan.MONTHLY.priceNaira)
    assertEquals(200, SubscriptionPlan.MONTHLY.priceUsdCents)
    assertEquals("$2.00", SubscriptionPlan.MONTHLY.priceUsdLabel)
    assertEquals(30, SubscriptionPlan.MONTHLY.durationDays)

    assertEquals(15000, SubscriptionPlan.YEARLY.priceNaira)
    assertEquals(1500, SubscriptionPlan.YEARLY.priceUsdCents)
    assertEquals("$15.00", SubscriptionPlan.YEARLY.priceUsdLabel)
    assertEquals(365, SubscriptionPlan.YEARLY.durationDays)
  }

  @Test
  fun paystackValidators_rejectUnsafeUrlsAndInvalidRefs() {
    assertTrue(SubscriptionRepository.isValidHttpsBackendUrl("https://block-master.vercel.app/"))
    assertEquals("https://block-master.vercel.app", SubscriptionRepository.normalizeBackendUrl("https://block-master.vercel.app/ "))

    assertFalse(SubscriptionRepository.isValidHttpsBackendUrl("http://block-master.vercel.app"))
    assertFalse(SubscriptionRepository.isValidHttpsBackendUrl("https://localhost:3000"))
    assertFalse(SubscriptionRepository.isValidHttpsBackendUrl("https://127.0.0.1"))
    assertFalse(SubscriptionRepository.isValidHttpsBackendUrl("https://192.168.1.15"))
    assertFalse(SubscriptionRepository.isValidHttpsBackendUrl("https://10.0.0.2"))
    assertFalse(SubscriptionRepository.isValidHttpsBackendUrl("configure_in_secrets"))

    assertTrue(SubscriptionRepository.isValidHttpsBackendUrl(SubscriptionRepository.DEFAULT_PAYSTACK_BACKEND_URL))
    assertEquals("https://my-block-calm.vercel.app", SubscriptionRepository.buildDefaultPaystackBackendFromBuildConfig())

    assertTrue(SubscriptionRepository.isValidPaystackReference("pay_ref_123456"))
    assertFalse(SubscriptionRepository.isValidPaystackReference("abc"))
    assertFalse(SubscriptionRepository.isValidPaystackReference("bad ref with spaces"))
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
