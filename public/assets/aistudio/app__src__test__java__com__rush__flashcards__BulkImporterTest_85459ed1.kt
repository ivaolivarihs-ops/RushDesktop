package com.rush.flashcards

import com.rush.flashcards.data.importer.BulkFormat
import com.rush.flashcards.data.importer.BulkImporter
import com.rush.flashcards.data.importer.SeparatorOption
import org.junit.Assert.*
import org.junit.Test

class BulkImporterTest {
    private val importer = BulkImporter()

    @Test
    fun `parses quoted multiline csv with header and column selection`() {
        val csv = """
            ID,Term,Definition,Notes
            1,"Photosynthesis","Process by which plants convert light into chemical energy","Chapter 3"
            2,"Cell, ""Basic"" Unit","Smallest structural unit of life","Line 1"
            3,"Duplicate","First",""
            4,"Duplicate","Second",""
            5,"MissingBack","","Skip me"
        """.trimIndent()

        val result = importer.parse(
            rawContent = csv,
            fileName = "bio.csv",
            frontCol = 1,
            backCol = 2,
            notesCol = 3,
            hasHeaderRow = true
        )

        assertEquals(BulkFormat.CSV, result.detectedFormat)
        assertEquals(SeparatorOption.COMMA, result.detectedSeparator)
        assertEquals(4, result.previewCards.size)
        assertEquals(1, result.malformedRows.size)
        assertEquals(1, result.duplicateCount)
        assertEquals("Photosynthesis", result.previewCards[0].front)
        assertEquals("Cell, \"Basic\" Unit", result.previewCards[1].front)
        assertTrue(result.previewCards[3].isDuplicate)
    }

    @Test
    fun `handles large bulk import cleanly`() {
        val sb = StringBuilder()
        repeat(1500) { idx ->
            sb.append("Term $idx\tDefinition $idx\n")
        }
        val result = importer.parse(sb.toString(), fileName = "large.tsv")
        assertEquals(BulkFormat.TSV, result.detectedFormat)
        assertEquals(1500, result.previewCards.size)
        assertEquals(0, result.malformedRows.size)
    }
}
