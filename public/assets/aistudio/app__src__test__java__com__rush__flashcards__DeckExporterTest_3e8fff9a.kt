package com.rush.flashcards

import com.rush.flashcards.data.export.DeckExporter
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.importer.BulkImporter
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import org.junit.Assert.*
import org.junit.Test

class DeckExporterTest {
    private val exporter = DeckExporter()
    private val bulkImporter = BulkImporter()

    @Test
    fun `exports csv and round-trips through bulk importer`() {
        val deck = DeckEntity(id = "d1", title = "Anatomy", description = "")
        val cards = listOf(
            CardEntity(id = "c1", deckId = "d1", front = "**Femur**", back = "Thigh bone, longest in body", notes = "Lower limb"),
            CardEntity(id = "c2", deckId = "d1", front = "Tibia", back = "Shin bone")
        )
        val csv = exporter.buildTextExport(ExportFormat.CSV, listOf(deck), mapOf("d1" to cards))
        val parsed = bulkImporter.parse(csv, fileName = "export.csv", hasHeaderRow = true)

        assertEquals(2, parsed.previewCards.size)
        assertEquals("**Femur**", parsed.previewCards[0].front)
        assertEquals("Thigh bone, longest in body", parsed.previewCards[0].back)
    }

    @Test
    fun `exports tsv and txt cleanly`() {
        val deck = DeckEntity(id = "d1", title = "Vocab", description = "")
        val cards = listOf(CardEntity(id = "c1", deckId = "d1", front = "Ubiquitous", back = "Present everywhere"))

        val tsv = exporter.buildTextExport(ExportFormat.TSV, listOf(deck), mapOf("d1" to cards))
        val txt = exporter.buildTextExport(ExportFormat.TXT, listOf(deck), mapOf("d1" to cards))

        assertTrue(tsv.contains("Ubiquitous\tPresent everywhere"))
        assertTrue(txt.contains("Ubiquitous\tPresent everywhere"))
    }

    @Test
    fun `export format defaults to RUSH while preserving APKG`() {
        assertEquals(ExportFormat.RUSH, ExportFormat.entries.first())
        assertEquals("rush", ExportFormat.RUSH.extension)
        assertTrue(ExportFormat.entries.contains(ExportFormat.APKG))
        assertEquals("apkg", ExportFormat.APKG.extension)
    }
}
