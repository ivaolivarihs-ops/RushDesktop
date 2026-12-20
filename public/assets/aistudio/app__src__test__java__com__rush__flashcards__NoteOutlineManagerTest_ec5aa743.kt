package com.rush.flashcards

import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.domain.NoteOutlineManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NoteOutlineManagerTest {

    @Test
    fun `extractOutline builds hierarchical H1-H3 items, excludes paragraphs, and keeps duplicate headings distinct`() {
        val blocks = listOf(
            NoteBlock(id = "b1", type = NoteBlockType.HEADING, headingLevel = 1, text = "**Cardiology**"),
            NoteBlock(id = "b2", type = NoteBlockType.PARAGRAPH, text = "IMPORTANT PARAGRAPH THAT LOOKS LIKE A TITLE"),
            NoteBlock(id = "b3", type = NoteBlockType.HEADING, headingLevel = 2, text = "Summary"),
            NoteBlock(id = "b4", type = NoteBlockType.BULLET_LIST, text = "Bullet point"),
            NoteBlock(id = "b5", type = NoteBlockType.HEADING, headingLevel = 3, text = "*Diagnostics*"),
            NoteBlock(id = "b6", type = NoteBlockType.HEADING, headingLevel = 2, text = "Summary")
        )

        val outline = NoteOutlineManager.extractOutline(blocks)
        assertEquals(4, outline.size)

        assertEquals("b1", outline[0].blockId)
        assertEquals(1, outline[0].level)
        assertEquals("Cardiology", outline[0].title)
        assertEquals(0, outline[0].blockIndex)

        assertEquals("b3", outline[1].blockId)
        assertEquals(2, outline[1].level)
        assertEquals("Summary", outline[1].title)
        assertEquals(2, outline[1].blockIndex)

        assertEquals("b5", outline[2].blockId)
        assertEquals(3, outline[2].level)
        assertEquals("Diagnostics", outline[2].title)
        assertEquals(4, outline[2].blockIndex)

        // Duplicate title preserves unique stable identifier and blockIndex
        assertEquals("b6", outline[3].blockId)
        assertEquals(2, outline[3].level)
        assertEquals("Summary", outline[3].title)
        assertEquals(5, outline[3].blockIndex)
        assertNotEquals(outline[1].blockId, outline[3].blockId)
    }

    @Test
    fun `parseMarkdownHeadingPrefix strictly recognizes H1-H3 without misclassifying paragraphs or hashtags`() {
        val h1 = NoteOutlineManager.parseMarkdownHeadingPrefix("# Anatomy Overview")
        assertEquals(1, h1?.level)
        assertEquals("Anatomy Overview", h1?.strippedText)

        val h2 = NoteOutlineManager.parseMarkdownHeadingPrefix("## Renal Glomerulus")
        assertEquals(2, h2?.level)
        assertEquals("Renal Glomerulus", h2?.strippedText)

        val h3 = NoteOutlineManager.parseMarkdownHeadingPrefix("### Filtration Barrier")
        assertEquals(3, h3?.level)
        assertEquals("Filtration Barrier", h3?.strippedText)

        // Must not treat hashtags, H4, ordinary prose, or multi-line blocks as H1-H3
        assertNull(NoteOutlineManager.parseMarkdownHeadingPrefix("#highYield"))
        assertNull(NoteOutlineManager.parseMarkdownHeadingPrefix("#### Level Four"))
        assertNull(NoteOutlineManager.parseMarkdownHeadingPrefix("This is an ordinary paragraph sentence."))
        assertNull(NoteOutlineManager.parseMarkdownHeadingPrefix("SUMMARY OF CHAPTER 1:"))
        assertNull(NoteOutlineManager.parseMarkdownHeadingPrefix("# Line 1\nSecond line"))
    }

    @Test
    fun `parsePastedTextIntoBlocks extracts H1-H3 headings while keeping ordinary paragraphs as PARAGRAPH`() {
        val pasted = """
            # Cardiovascular System
            Normal intro paragraph line one
            still same paragraph.

            ## Heart Valves
            ### Mitral Valve
            Ordinary prose describing regurgitation.
            #hashtag stays inside paragraph text.
        """.trimIndent()

        val blocks = NoteOutlineManager.parsePastedTextIntoBlocks(pasted)
        assertEquals(5, blocks.size)

        assertEquals(NoteBlockType.HEADING, blocks[0].type)
        assertEquals(1, blocks[0].headingLevel)
        assertEquals("Cardiovascular System", blocks[0].text)

        assertEquals(NoteBlockType.PARAGRAPH, blocks[1].type)
        assertEquals("Normal intro paragraph line one\nstill same paragraph.", blocks[1].text)

        assertEquals(NoteBlockType.HEADING, blocks[2].type)
        assertEquals(2, blocks[2].headingLevel)
        assertEquals("Heart Valves", blocks[2].text)

        assertEquals(NoteBlockType.HEADING, blocks[3].type)
        assertEquals(3, blocks[3].headingLevel)
        assertEquals("Mitral Valve", blocks[3].text)

        assertEquals(NoteBlockType.PARAGRAPH, blocks[4].type)
    }

    @Test
    fun `resolveActiveHeadingId highlights currently viewed section and tracks forward or backward scroll`() {
        val blocks = listOf(
            NoteBlock(id = "p_intro", type = NoteBlockType.PARAGRAPH, text = "Preface"),
            NoteBlock(id = "h1", type = NoteBlockType.HEADING, headingLevel = 1, text = "Section 1"),
            NoteBlock(id = "p1", type = NoteBlockType.PARAGRAPH, text = "Body 1"),
            NoteBlock(id = "h2", type = NoteBlockType.HEADING, headingLevel = 2, text = "Section 2"),
            NoteBlock(id = "p2", type = NoteBlockType.PARAGRAPH, text = "Body 2")
        )

        // Above first heading, falls back to first visible heading
        assertEquals(
            "h1",
            NoteOutlineManager.resolveActiveHeadingId(
                blocks = blocks,
                firstVisibleBlockIndex = 0,
                visibleBlockIndices = listOf(0, 1, 2)
            )
        )

        // Inside Section 1 body
        assertEquals(
            "h1",
            NoteOutlineManager.resolveActiveHeadingId(
                blocks = blocks,
                firstVisibleBlockIndex = 2,
                visibleBlockIndices = listOf(2, 3)
            )
        )

        // Inside Section 2 body
        assertEquals(
            "h2",
            NoteOutlineManager.resolveActiveHeadingId(
                blocks = blocks,
                firstVisibleBlockIndex = 4,
                visibleBlockIndices = listOf(4)
            )
        )
    }

    @Test
    fun `applyBlockStyleToSelection converts highlighted text into heading and splits surrounding prose`() {
        val initial = listOf(
            NoteBlock(
                id = "p1",
                type = NoteBlockType.PARAGRAPH,
                text = "Intro line\nKey Topic\nFollow-up body"
            )
        )
        val start = initial[0].text.indexOf("Key Topic")
        val end = start + "Key Topic".length

        val result = NoteOutlineManager.applyBlockStyleToSelection(
            blocks = initial,
            targetBlockId = "p1",
            selectionStart = start,
            selectionEnd = end,
            targetType = NoteBlockType.HEADING,
            headingLevel = 2
        )

        assertEquals(3, result.blocks.size)
        assertEquals(NoteBlockType.PARAGRAPH, result.blocks[0].type)
        assertEquals("Intro line", result.blocks[0].text)
        assertEquals(NoteBlockType.HEADING, result.blocks[1].type)
        assertEquals(2, result.blocks[1].headingLevel)
        assertEquals("Key Topic", result.blocks[1].text)
        assertEquals(result.blocks[1].id, result.focusedBlockId)
        assertEquals(NoteBlockType.PARAGRAPH, result.blocks[2].type)
        assertEquals("Follow-up body", result.blocks[2].text)

        // Converting the heading back to paragraph with collapsed cursor updates in place
        val reverted = NoteOutlineManager.applyBlockStyleToSelection(
            blocks = result.blocks,
            targetBlockId = result.focusedBlockId,
            selectionStart = 0,
            selectionEnd = 0,
            targetType = NoteBlockType.PARAGRAPH
        )
        assertEquals(3, reverted.blocks.size)
        assertEquals(NoteBlockType.PARAGRAPH, reverted.blocks[1].type)
    }

    @Test
    fun `table clipboard serialize and parse preserve rows, multi-line cells, and inline formatting`() {
        val rows = listOf(
            listOf("**Drug**", "__Mechanism__", "*Adverse Effect*"),
            listOf("Lisinopril", "ACE inhibitor\nReduces Ang II", "Dry cough")
        )

        val tsv = NoteOutlineManager.serializeTableToClipboard(rows)
        val parsedTsv = NoteOutlineManager.parseTableFromClipboard(tsv)
        assertNotNull(parsedTsv)
        assertEquals(rows, parsedTsv)

        val markdownTable = """
            | **Enzyme** | Role |
            | --- | --- |
            | *Hexokinase* | Phosphorylates glucose |
        """.trimIndent()
        val parsedMd = NoteOutlineManager.parseTableFromClipboard(markdownTable)
        assertNotNull(parsedMd)
        assertEquals(2, parsedMd!!.size)
        assertEquals(listOf("**Enzyme**", "Role"), parsedMd[0])
        assertEquals(listOf("*Hexokinase*", "Phosphorylates glucose"), parsedMd[1])

        // Regular prose must never be misparsed as a table
        assertNull(NoteOutlineManager.parseTableFromClipboard("Just a normal study note paragraph."))
    }

    @Test
    fun `serializeDocumentToClipboard and serializeDocumentToHtml include headings, lists, tables, and images while skipping legacy documents`() {
        val doc = com.rush.flashcards.data.local.entity.NoteRichDocument(
            blocks = listOf(
                NoteBlock(id = "h1", type = NoteBlockType.HEADING, headingLevel = 1, text = "Cardiology Review"),
                NoteBlock(id = "p1", type = NoteBlockType.PARAGRAPH, text = "**Key Concept:** Preload increases stroke volume."),
                NoteBlock(id = "b1", type = NoteBlockType.BULLET_LIST, text = "Frank-Starling law"),
                NoteBlock(id = "n1", type = NoteBlockType.NUMBERED_LIST, text = "Diastolic filling"),
                NoteBlock(
                    id = "t1",
                    type = NoteBlockType.TABLE,
                    tableRows = listOf(listOf("Drug", "Effect"), listOf("Nitroglycerin", "Venodilation")),
                    tableColumnWidthsDp = listOf(140f, 180f)
                ),
                NoteBlock(
                    id = "img1",
                    type = NoteBlockType.IMAGE,
                    attachmentFileName = "ecg.webp",
                    attachmentDisplayName = "Lead II ECG",
                    text = "Normal sinus rhythm"
                ),
                NoteBlock(
                    id = "doc1",
                    type = NoteBlockType.DOCUMENT,
                    attachmentFileName = "guidelines.pdf",
                    attachmentDisplayName = "ACC Guidelines.pdf"
                )
            )
        )

        val plain = NoteOutlineManager.serializeDocumentToClipboard("Heart Failure Notes", doc)
        org.junit.Assert.assertTrue(plain.contains("Heart Failure Notes"))
        org.junit.Assert.assertTrue(plain.contains("# Cardiology Review"))
        org.junit.Assert.assertTrue(plain.contains("Frank-Starling law"))
        org.junit.Assert.assertTrue(plain.contains("1. Diastolic filling"))
        org.junit.Assert.assertTrue(plain.contains("Drug\tEffect"))
        org.junit.Assert.assertTrue(plain.contains("Nitroglycerin\tVenodilation"))
        org.junit.Assert.assertTrue(plain.contains("Lead II ECG"))
        org.junit.Assert.assertFalse(plain.contains("ACC Guidelines.pdf"))

        val html = NoteOutlineManager.serializeDocumentToHtml("Heart Failure Notes", doc)
        org.junit.Assert.assertTrue(html.contains("<h1>Cardiology Review</h1>"))
        org.junit.Assert.assertTrue(html.contains("<strong>Key Concept:</strong>"))
        org.junit.Assert.assertTrue(html.contains("<ul><li>Frank-Starling law</li></ul>"))
        org.junit.Assert.assertTrue(html.contains("<ol><li>Diastolic filling</li></ol>"))
        org.junit.Assert.assertTrue(html.contains("<table"))
        org.junit.Assert.assertTrue(html.contains("Nitroglycerin"))
        org.junit.Assert.assertFalse(html.contains("ACC Guidelines.pdf"))
    }

    @Test
    fun `parsePastedTextIntoBlocks converts markdown headings, lists, tables, links, and inline formatting while preserving normal text`() {
        val markdown = """
            ## Renal Physiology

            **Glomerular Filtration** depends on _hydrostatic pressure_ and *Starling forces*.

            - **PCT:** Reabsorbs 65% of Na+
            * *Loop of Henle:* Creates medullary gradient
            - [x] Memorize nephron segments
            1. Collecting duct responds to `ADH`
            2) Aldosterone acts on principal cells

            | Segment | Transporter |
            | --- | --- |
            | **PCT** | SGLT2 |
            | TAL | NKCC2 |

            See [KDIGO Guidelines](https://kdigo.org) for 2 * 3 = 6 and snake_case_ref.
        """.trimIndent()

        org.junit.Assert.assertTrue(NoteOutlineManager.containsMarkdownSyntax(markdown))
        val blocks = NoteOutlineManager.parsePastedTextIntoBlocks(markdown)

        assertEquals(9, blocks.size)
        assertEquals(NoteBlockType.HEADING, blocks[0].type)
        assertEquals(2, blocks[0].headingLevel)
        assertEquals("Renal Physiology", blocks[0].text)

        assertEquals(NoteBlockType.PARAGRAPH, blocks[1].type)
        assertEquals("**Glomerular Filtration** depends on *hydrostatic pressure* and *Starling forces*.", blocks[1].text)

        assertEquals(NoteBlockType.BULLET_LIST, blocks[2].type)
        assertEquals("**PCT:** Reabsorbs 65% of Na+", blocks[2].text)

        assertEquals(NoteBlockType.BULLET_LIST, blocks[3].type)
        assertEquals("*Loop of Henle:* Creates medullary gradient", blocks[3].text)

        assertEquals(NoteBlockType.BULLET_LIST, blocks[4].type)
        assertEquals("☑ Memorize nephron segments", blocks[4].text)

        assertEquals(NoteBlockType.NUMBERED_LIST, blocks[5].type)
        assertEquals("Collecting duct responds to `ADH`", blocks[5].text)

        assertEquals(NoteBlockType.NUMBERED_LIST, blocks[6].type)
        assertEquals("Aldosterone acts on principal cells", blocks[6].text)

        assertEquals(NoteBlockType.TABLE, blocks[7].type)
        assertEquals(listOf("Segment", "Transporter"), blocks[7].tableRows[0])
        assertEquals(listOf("**PCT**", "SGLT2"), blocks[7].tableRows[1])

        assertEquals(NoteBlockType.PARAGRAPH, blocks[8].type)
        assertEquals("See [KDIGO Guidelines](https://kdigo.org) for 2 * 3 = 6 and snake_case_ref.", blocks[8].text)
    }

    @Test
    fun `single item markdown paste converts while literal multiplication and wildcard asterisks remain plain text`() {
        val bullet = NoteOutlineManager.parsePastedTextIntoBlocks("- one item")
        assertEquals(1, bullet.size)
        assertEquals(NoteBlockType.BULLET_LIST, bullet.single().type)
        assertEquals("one item", bullet.single().text)

        val numbered = NoteOutlineManager.parsePastedTextIntoBlocks("1. first item")
        assertEquals(NoteBlockType.NUMBERED_LIST, numbered.single().type)
        assertEquals("first item", numbered.single().text)

        val inline = NoteOutlineManager.parsePastedTextIntoBlocks("**Bold** and *italic*")
        assertEquals(1, inline.size)
        assertEquals(NoteBlockType.PARAGRAPH, inline.single().type)
        assertEquals("**Bold** and *italic*", inline.single().text)

        val mixed = NoteOutlineManager.parsePastedTextIntoBlocks("  Keep this line\n**Bold**\nKeep two spaces  ")
        assertEquals("  Keep this line\n**Bold**\nKeep two spaces  ", mixed.single().text)

        val literal = "Dosage is 2 * 3; formula x*y*z; wildcard a*"
        org.junit.Assert.assertFalse(NoteOutlineManager.containsMarkdownSyntax(literal))
        assertEquals(literal, NoteOutlineManager.parsePastedTextIntoBlocks(literal).single().text)
    }

    @Test
    fun `extractInsertedText finds pasted text when it replaces an existing selection`() {
        assertEquals(
            "**new** and *styled*",
            NoteOutlineManager.extractInsertedText("Keep this phrase", "Keep **new** and *styled*")
        )
        assertEquals("# Title\n- item", NoteOutlineManager.extractInsertedText("", "# Title\n- item"))
        assertNull(NoteOutlineManager.extractInsertedText("same text", "same text"))

        org.junit.Assert.assertTrue(
            NoteOutlineManager.matchesClipboardPaste(
                previousText = "# Old",
                currentText = "# New",
                selectionStart = 0,
                selectionEnd = 5,
                clipboardText = "# New"
            )
        )
    }

    @Test
    fun `markdown paste blocks retain editable formatting through note serialization`() {
        val pasted = "# Topic\n\n**Bold** and *italic*\n\n- bullet\n1. numbered"
        val document = NoteRichDocument(blocks = NoteOutlineManager.parsePastedTextIntoBlocks(pasted))

        val restored = NoteRichCodec.decode(NoteRichCodec.encode(document))
        assertEquals(document, restored)
        assertEquals(NoteBlockType.HEADING, restored.blocks[0].type)
        assertEquals("**Bold** and *italic*", restored.blocks[1].text)
        assertEquals(NoteBlockType.BULLET_LIST, restored.blocks[2].type)
        assertEquals(NoteBlockType.NUMBERED_LIST, restored.blocks[3].type)
    }

    @Test
    fun `parsePastedTextIntoBlocks supports blockquotes, verbatim code blocks, dividers, and safe links while rejecting unsafe schemes`() {
        val markdown = """
            # Cardiology

            **Important** clinical note with *italic* emphasis and 2 * 3 * 4 dosage check.

            > First line of quote
            > Second line of quote

            ```kotlin
            val area = width * height // # not a heading, _not_ italic
            ```

            ---

            See [ACC](https://acc.org) and [bad](javascript:alert(1)).
        """.trimIndent()

        val blocks = NoteOutlineManager.parsePastedTextIntoBlocks(markdown)
        assertEquals(6, blocks.size)

        assertEquals(NoteBlockType.HEADING, blocks[0].type)
        assertEquals(1, blocks[0].headingLevel)
        assertEquals("Cardiology", blocks[0].text)

        assertEquals(NoteBlockType.PARAGRAPH, blocks[1].type)
        assertEquals("**Important** clinical note with *italic* emphasis and 2 * 3 * 4 dosage check.", blocks[1].text)

        assertEquals(NoteBlockType.BLOCKQUOTE, blocks[2].type)
        assertEquals("First line of quote\nSecond line of quote", blocks[2].text)

        assertEquals(NoteBlockType.CODE_BLOCK, blocks[3].type)
        assertEquals("val area = width * height // # not a heading, _not_ italic", blocks[3].text)

        assertEquals(NoteBlockType.DIVIDER, blocks[4].type)

        assertEquals(NoteBlockType.PARAGRAPH, blocks[5].type)
        assertEquals("See [ACC](https://acc.org) and bad.", blocks[5].text)

        // Single-line typing helpers
        assertEquals("Important pearl", NoteOutlineManager.parseMarkdownBlockquotePrefix("> Important pearl"))
        assertNull(NoteOutlineManager.parseMarkdownBlockquotePrefix("Not a quote"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isMarkdownCodeFence("```"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isMarkdownCodeFence("```python"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isMarkdownHorizontalRule("---"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isMarkdownHorizontalRule("***"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isMarkdownHorizontalRule("___"))
        org.junit.Assert.assertFalse(NoteOutlineManager.isMarkdownHorizontalRule("--"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isSafeLinkUrl("https://kdigo.org"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isSafeLinkUrl("http://example.com"))
        org.junit.Assert.assertTrue(NoteOutlineManager.isSafeLinkUrl("mailto:test@example.com"))
        org.junit.Assert.assertFalse(NoteOutlineManager.isSafeLinkUrl("javascript:alert(1)"))

        // Whole-note plain text and HTML serialization include new Markdown block types and safe links
        val doc = com.rush.flashcards.data.local.entity.NoteRichDocument(blocks = blocks)
        val plain = NoteOutlineManager.serializeDocumentToClipboard("Cardio Master", doc)
        org.junit.Assert.assertTrue(plain.contains("# Cardiology"))
        org.junit.Assert.assertTrue(plain.contains("> First line of quote"))
        org.junit.Assert.assertTrue(plain.contains("```"))
        org.junit.Assert.assertTrue(plain.contains("---"))

        val html = NoteOutlineManager.serializeDocumentToHtml("Cardio Master", doc)
        org.junit.Assert.assertTrue(html.contains("<blockquote"))
        org.junit.Assert.assertTrue(html.contains("<pre><code>"))
        org.junit.Assert.assertTrue(html.contains("<hr/>"))
        org.junit.Assert.assertTrue(html.contains("<a href=\"https://acc.org\">ACC</a>"))
        org.junit.Assert.assertFalse(html.contains("javascript:"))
    }

    @Test
    fun `toggleInlineStyle wraps and unwraps markers cleanly and sanitizeMarkerBoundaryBackspace protects hidden symbols`() {
        val wrapped = NoteOutlineManager.toggleInlineStyle("Hello world", 6, 11, "**")
        assertEquals("Hello **world**", wrapped.text)
        assertEquals(8, wrapped.selectionStart)
        assertEquals(13, wrapped.selectionEnd)

        val unwrapped = NoteOutlineManager.toggleInlineStyle(wrapped.text, wrapped.selectionStart, wrapped.selectionEnd, "**")
        assertEquals("Hello world", unwrapped.text)
        assertEquals(6, unwrapped.selectionStart)
        assertEquals(11, unwrapped.selectionEnd)

        // Deleting last '*' of "Hello **world**" should delete 'd' instead of leaving "Hello **world*"
        val safeBackspace = NoteOutlineManager.sanitizeMarkerBoundaryBackspace(
            oldText = "Hello **world**",
            newText = "Hello **world*",
            newCursorOffset = 14
        )
        assertNotNull(safeBackspace)
        assertEquals("Hello **worl**", safeBackspace!!.text)

        // Deleting the last remaining letter inside "**a**" removes the empty marker pair completely
        val safeClear = NoteOutlineManager.sanitizeMarkerBoundaryBackspace(
            oldText = "Hi **a**",
            newText = "Hi **a*",
            newCursorOffset = 7
        )
        assertNotNull(safeClear)
        assertEquals("Hi ", safeClear!!.text)
    }
}
