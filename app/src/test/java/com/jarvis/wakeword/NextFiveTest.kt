package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NextFiveTest {

    @Test
    fun excelBecomesCsv() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            }
            put("xl/worksheets/sheet1.xml", "<sheetData><row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c>" +
                "<c r=\"B1\" t=\"inlineStr\"><is><t>Units</t></is></c><c r=\"C1\" s=\"2\"/>" +
                "<c r=\"D1\"><v>12.5</v></c></row></sheetData>")
            put("xl/sharedStrings.xml", "<sst><si><t>Scheme, A &amp; B</t></si></sst>")
        }
        assertEquals("\"Scheme, A & B\",Units,,12.5\n", Spreadsheet.csv(ByteArrayInputStream(bytes.toByteArray())))
    }

    @Test
    fun statementWithInvestedAmountIsRead() {
        val found = Portfolio.csv("Holdings report\nInvestment Name,Total Units,Invested Amount (₹)\n" +
            "Parag Parikh Flexi Cap Direct Growth,50,\"5,000\"\nTotal,50,5000")
        assertEquals(1, found.size)
        assertEquals(Portfolio.Kind.FUND, found[0].kind)
        assertEquals(100.0, found[0].cost, 0.001)
    }

    @Test
    fun plainNameHeadingStillGivesStocks() {
        val found = Portfolio.csv("Name,Quantity,Average Price\nTCS,2,3500")
        assertEquals(Portfolio.Kind.NSE, found[0].kind)
    }

    @Test
    fun rightSchemeIsChosen() {
        val schemes = listOf(
            "1" to "Parag Parikh Flexi Cap Fund - Direct Plan - Growth",
            "2" to "Parag Parikh Flexi Cap Fund - Regular Plan - Growth",
            "3" to "Parag Parikh Flexi Cap Fund - Direct Plan - IDCW"
        )
        assertEquals("1", Portfolio.bestScheme("Parag Parikh Flexi Cap Direct Growth", schemes)?.first)
        assertNull(Portfolio.bestScheme("Parag Parikh Flexi Cap", schemes))
    }

    @Test
    fun tablesAndSilenceAreNotSpoken() {
        val said = Spoken.text("Draft:\nName,Qty,Price\nA,1,2\nB,3,4\nC,5,6\nDone.")
        assertTrue("table is on your screen" in said)
        assertFalse("A,1,2" in said)
        assertEquals("Yes, I can, today.", Spoken.text("Yes, I can, today."))
        assertTrue(Spoken.isEmpty(" . "))
        assertTrue(Spoken.isHush("Stop."))
        assertFalse(Spoken.isHush("stop the alarm"))
    }

    @Test
    fun projectNotesAreRead() {
        assertEquals("Jarvis" to "test voice", Notes.add("note for project Jarvis: test voice"))
        assertEquals("Jarvis", Notes.show("show project Jarvis notes"))
        assertEquals(listOf("test voice"), Notes.of("jarvis", listOf("Project Jarvis: test voice", "other")))
        assertNull(Notes.add("make a note about the project"))
    }
}
