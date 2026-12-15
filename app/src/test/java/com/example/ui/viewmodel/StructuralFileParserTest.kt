package com.example.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StructuralFileParserTest {

    @Test
    fun parseDocument_pdfPreservesRawBytesWithoutSummary() {
        val pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj".toByteArray(StandardCharsets.US_ASCII)
        val doc = StructuralFileParser.parseDocument(pdfBytes, "FloorPlan.pdf", "application/pdf")
        assertEquals("PDF", doc.formatBadge)
        assertEquals("application/pdf", doc.mimeType)
        assertNull(doc.extractedSummaryText)
    }

    @Test
    fun parseDocument_dxfConvertsMmToNormalizedMetersAndExtractsLabels() {
        val dxf = """
            0
            SECTION
            2
            HEADER
            9
            ${"$"}INSUNITS
            70
            4
            0
            ENDSEC
            0
            SECTION
            2
            ENTITIES
            0
            LINE
            8
            A-WALL-EXT
            10
            1000.0
            20
            2000.0
            11
            11000.0
            21
            2000.0
            0
            LWPOLYLINE
            8
            S-BEAM-PART
            70
            0
            10
            1000.0
            20
            2000.0
            10
            1000.0
            20
            8000.0
            0
            TEXT
            8
            TEXT
            10
            4500.0
            20
            4500.0
            1
            LIVING ROOM 225mm WALL
            0
            INSERT
            8
            DOOR
            2
            D1_900x2100
            10
            3500.0
            20
            2000.0
            0
            ENDSEC
            0
            EOF
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val doc = StructuralFileParser.parseDocument(dxf, "Prota_GroundFloor.dxf", "application/dxf")
        val summary = doc.extractedSummaryText.orEmpty()

        assertEquals("DXF CAD", doc.formatBadge)
        assertEquals("text/plain", doc.mimeType)
        assertTrue(summary.contains("Millimeters (DXF INSUNITS=4)"))
        assertTrue(summary.contains("10m x 6m"))
        assertTrue(summary.contains("[A-WALL-EXT] (0,0) -> (10,0) = 10m"))
        assertTrue(summary.contains("[S-BEAM-PART] (0,0) -> (0,6) = 6m"))
        assertTrue(summary.contains("LIVING ROOM 225mm WALL"))
        assertTrue(summary.contains("block=D1_900x2100"))
    }

    @Test
    fun parseDocument_xlsxQuantityTakeoffUnzipsSharedStringsAndRows() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <si><t>Wall Axis</t></si>
                  <si><t>Length (m)</t></si>
                  <si><t>Grid A-1..A-4</t></si>
                </sst>""".toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                  <sheetData>
                    <row r="1">
                      <c r="A1" t="s"><v>0</v></c>
                      <c r="B1" t="s"><v>1</v></c>
                    </row>
                    <row r="2">
                      <c r="A2" t="s"><v>2</v></c>
                      <c r="B2"><v>12.5</v></c>
                    </row>
                  </sheetData>
                </worksheet>""".toByteArray(StandardCharsets.UTF_8)
            )
            zos.closeEntry()
        }

        val doc = StructuralFileParser.parseDocument(
            baos.toByteArray(),
            "Prota_Material_Takeoff.xlsx",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
        val summary = doc.extractedSummaryText.orEmpty()

        assertEquals("XLSX", doc.formatBadge)
        assertTrue(summary.contains("Wall Axis | Length (m)"))
        assertTrue(summary.contains("Grid A-1..A-4 | 12.5"))
    }

    @Test
    fun parseDocument_protaAndOrionBinaryExtractsEmbeddedMemberMetadata() {
        val payload = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x00, 0x01, 0x02, 0x03))
            write("ProtaStructure 2024".toByteArray(StandardCharsets.US_ASCII))
            write(byteArrayOf(0x00, 0x00, 0x1F))
            write("Storey 1 Height 3000mm".toByteArray(StandardCharsets.US_ASCII))
            write(byteArrayOf(0x00, 0x00))
            write("Wall W1 225mm Grid A".toByteArray(StandardCharsets.UTF_16LE))
            write(byteArrayOf(0x00, 0x00, 0x09))
        }.toByteArray()

        val doc = StructuralFileParser.parseDocument(payload, "Duplex_Model.pst", "application/octet-stream")
        val summary = doc.extractedSummaryText.orEmpty()

        assertEquals("PROTA", doc.formatBadge)
        assertEquals("text/plain", doc.mimeType)
        assertTrue(summary.contains("ProtaStructure Native Project (.pst)"))
        assertTrue(summary.contains("ProtaStructure 2024"))
        assertTrue(summary.contains("Storey 1 Height 3000mm"))
        assertTrue(summary.contains("Wall W1 225mm Grid A"))
    }

    @Test
    fun parseDocument_ifcPreservesStoreyAndContainmentRelationships() {
        val ifc = """
            ISO-10303-21;
            HEADER;
            DATA;
            #10=IFCBUILDINGSTOREY('g0',#1,'Ground Floor',$,$,$,$,$,.ELEMENT.,0.0);
            #11=IFCBUILDINGSTOREY('g1',#1,'First Floor',$,$,$,$,$,.ELEMENT.,3150.0);
            #20=IFCWALLSTANDARDCASE('w1',#1,'GF Exterior Wall',$,$,#21,#22,$);
            #21=IFCWALLSTANDARDCASE('w2',#1,'1F Partition Wall',$,$,#23,#24,$);
            #30=IFCRELCONTAINEDINSPATIALSTRUCTURE('r1',#1,$,$,(#20),#10);
            #31=IFCRELCONTAINEDINSPATIALSTRUCTURE('r2',#1,$,$,(#21),#11);
            ENDSEC;
            END-ISO-10303-21;
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val doc = StructuralFileParser.parseDocument(ifc, "MultiStorey_Model.ifc", "application/octet-stream")
        val summary = doc.extractedSummaryText.orEmpty()

        assertEquals("BIM IFC", doc.formatBadge)
        assertTrue(summary.contains("#10=IFCBUILDINGSTOREY"))
        assertTrue(summary.contains("#11=IFCBUILDINGSTOREY"))
        assertTrue(summary.contains("#30=IFCRELCONTAINEDINSPATIALSTRUCTURE"))
        assertTrue(summary.contains("#31=IFCRELCONTAINEDINSPATIALSTRUCTURE"))
    }
}
