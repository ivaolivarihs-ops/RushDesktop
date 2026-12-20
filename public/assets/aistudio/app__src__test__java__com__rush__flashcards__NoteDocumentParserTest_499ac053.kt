package com.rush.flashcards

import com.rush.flashcards.data.importer.NoteDocumentParser
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteDocumentParserTest {
    @Test
    fun `DOCX content is parsed into spaced rich blocks and survives note persistence`() {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t>Study title</w:t></w:r></w:p>
                <w:p><w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>First item</w:t></w:r></w:p>
                <w:p><w:r><w:rPr><w:i/></w:rPr><w:t>Second paragraph</w:t></w:r></w:p>
                <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Term</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Meaning</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()

        val blocks = NoteDocumentParser.parseWordDocumentXml(xml.toByteArray())

        assertEquals(NoteBlockType.HEADING, blocks[0].type)
        assertEquals(1, blocks[0].headingLevel)
        assertEquals("**Study title**", blocks[0].text)
        assertEquals(NoteBlockType.BULLET_LIST, blocks[1].type)
        assertEquals("First item", blocks[1].text)
        assertEquals("*Second paragraph*", blocks[2].text)
        assertEquals(NoteBlockType.TABLE, blocks[3].type)
        assertEquals(listOf("Term", "Meaning"), blocks[3].tableRows.single())

        val persisted = NoteRichCodec.decode(NoteRichCodec.encode(com.rush.flashcards.data.local.entity.NoteRichDocument(blocks = blocks)))
        assertEquals(blocks.map { it.type }, persisted.blocks.map { it.type })
        assertEquals(blocks.map { it.text }, persisted.blocks.map { it.text })
        assertTrue(persisted.blocks.last().tableRows.single().contains("Meaning"))
    }

    @Test
    fun `legacy DOC extraction preserves short headings and UTF-16LE runs beyond 40 blocks`() {
        val out = java.io.ByteArrayOutputStream()
        out.write("Root Entry".toByteArray(Charsets.ISO_8859_1))
        out.write(ByteArray(4) { 0 })
        // Short UTF-16LE heading
        val heading = "Diabetes Mellitus"
        for (ch in heading) {
            out.write(ch.code and 0xFF)
            out.write(0)
        }
        out.write(ByteArray(4) { 0 })
        // 50 distinct ASCII paragraphs to verify no 40-block cutoff
        for (i in 1..50) {
            out.write("Clinical note section $i covers diabetes management".toByteArray(Charsets.ISO_8859_1))
            out.write(ByteArray(2) { 0 })
        }

        val blocks = NoteDocumentParser.extractReadableRunsFromLegacyDoc(out.toByteArray())
        assertTrue(blocks.any { it.text == "Diabetes Mellitus" })
        assertTrue(blocks.size >= 50)
    }

    @Test
    fun `FlateDecode PDF stream extraction preserves kerning spaces and counts all matches`() {
        val contentStream = "BT /F1 12 Tf [(Diabetes) -220 (Mellitus)] TJ (Diabetes Mellitus overview) Tj ET"
        val deflater = java.util.zip.Deflater()
        deflater.setInput(contentStream.toByteArray(Charsets.ISO_8859_1))
        deflater.finish()
        val compressed = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            compressed.write(buf, 0, count)
        }
        deflater.end()

        val pdf = java.io.ByteArrayOutputStream()
        pdf.write("%PDF-1.4\n1 0 obj << /Filter /FlateDecode >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
        pdf.write(compressed.toByteArray())
        pdf.write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))

        val segments = NoteDocumentParser.extractPdfTextFromBytes(pdf.toByteArray())
        assertTrue(segments.any { it.contains("Diabetes Mellitus") })
        val hits = segments.sumOf { seg ->
            var count = 0
            var from = 0
            val q = "Diabetes Mellitus"
            while (from <= seg.length - q.length) {
                val found = seg.indexOf(q, from, ignoreCase = true)
                if (found < 0) break
                count++
                from = found + q.length
            }
            count
        }
        assertEquals(2, hits)
    }
}
