package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign

data class NoteOutlineItem(
    val blockId: String,
    val blockIndex: Int,
    val level: Int,
    val title: String
)

data class ParsedHeadingPrefix(
    val level: Int,
    val strippedText: String
)

data class ParsedListPrefix(
    val type: NoteBlockType,
    val strippedText: String
)

data class BlockStyleUpdateResult(
    val blocks: List<NoteBlock>,
    val focusedBlockId: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

data class InlineStyleToggleResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

data class MarkerSafeEditResult(
    val text: String,
    val cursorOffset: Int
)

/**
 * Pure outline extraction, Markdown H1-H3 recognition, automatic Markdown paste conversion,
 * selection-aware block & inline formatting, structured table clipboard serialization/parsing,
 * and scroll-position active section tracking for Deck Notes.
 */
object NoteOutlineManager {

    private val markdownHeadingRegex = Regex("""^(#{1,3})[ \t]+(.*)$""")
    private val pastedMarkdownHeadingRegex = Regex("""^(#{1,6})[ \t]+(.*?)(?:[ \t]+#+)?[ \t]*$""")
    private val bulletListPrefixRegex = Regex("""^([ \t]*)(?:[-*+•])[ \t]+(.*)$""")
    private val taskCheckboxUncheckedRegex = Regex("""^\[[ \t]\][ \t]+(.*)$""")
    private val taskCheckboxCheckedRegex = Regex("""^\[[xX]\][ \t]+(.*)$""")
    private val numberedListPrefixRegex = Regex("""^([ \t]*)\d{1,3}[.)][ \t]+(.*)$""")
    private val blockquotePrefixRegex = Regex("""^[ \t]*>[ \t]?(.*)$""")
    private val horizontalRuleRegex = Regex("""^[ \t]*(?:(?:-{3,})|(?:\*{3,})|(?:_{3,}))[ \t]*$""")
    private val setextH1Regex = Regex("""^[ \t]*={3,}[ \t]*$""")
    private val setextH2Regex = Regex("""^[ \t]*-{3,}[ \t]*$""")
    private val codeFenceRegex = Regex("""^[ \t]*```.*$""")

    private val inlineFormattingMarkers = Regex("""\*\*\*|\*\*|__|~~|`|\*""")
    private val markdownTableSeparatorCellRegex = Regex("""^:?-{2,}:?$""")
    private val markdownImageRegex = Regex("""!\[([^\]\n]*)\]\(([^)\s]+(?:\s+"[^"]*")?)\)""")
    private val markdownLinkRegex = Regex("""\[([^\]\n]+)\]\(((?:[^()\s]|\([^()\s]*\))+(?:\s+"[^"]*")?)\)""")
    private val tripleUnderscoreRegex = Regex("""(?<![A-Za-z0-9_])___([^\s_](?:[^\n]*?[^\s_])?)___(?![A-Za-z0-9_])""")
    private val singleUnderscoreItalicRegex = Regex("""(?<![A-Za-z0-9_])_([^\s_](?:[^_\n]*?[^\s_])?)_(?![A-Za-z0-9_])""")
    private val inlineBoldRegex = Regex("""\*\*([^\s*](?:[^\n]*?[^\s*])?)\*\*""")
    private val inlineBoldItalicRegex = Regex("""\*\*\*([^\s*](?:[^\n]*?[^\s*])?)\*\*\*""")
    private val inlineItalicRegex = Regex("""(?<![\w*])\*([^\s*](?:[^*\n]*?[^\s*])?)\*(?![\w*])""")
    private val inlineStrikeRegex = Regex("""~~([^\s~](?:[^\n]*?[^\s~])?)~~""")
    private val inlineCodeRegex = Regex("""`([^`\n]+)`""")
    private val escapedMarkdownSymbolRegex = Regex("""\\([#\[\]\(\)>+])""")
    private val emptyInlinePairRegex = Regex("""\*\*\*\*|____|~~~~|``""")

    /**
     * Extracts Heading 1, 2, and 3 items in document order.
     * Each item carries its underlying [NoteBlock.id] as a stable identifier so duplicate
     * heading titles remain individually addressable.
     * Ordinary paragraphs, lists, tables, images, and attachments are never classified as headings.
     */
    fun extractOutline(blocks: List<NoteBlock>): List<NoteOutlineItem> {
        return blocks.mapIndexedNotNull { index, block ->
            if (block.type != NoteBlockType.HEADING) return@mapIndexedNotNull null
            val safeLevel = block.headingLevel.coerceIn(1, 3)
            val cleanedTitle = stripInlineMarkup(block.text)
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?: "Untitled Heading"
            NoteOutlineItem(
                blockId = block.id,
                blockIndex = index,
                level = safeLevel,
                title = cleanedTitle
            )
        }
    }

    /**
     * Recognizes strict Markdown H1/H2/H3 syntax (`# Title`, `## Title`, `### Title`).
     * Requires whitespace after 1-3 `#` characters so hashtags (`#tag`), H4+ (`#### ...`),
     * and ordinary paragraphs are never misclassified as headings.
     */
    fun parseMarkdownHeadingPrefix(text: String): ParsedHeadingPrefix? {
        if (text.contains('\n') || text.contains('\r')) return null
        val trimmedLeading = text.trimStart()
        val match = markdownHeadingRegex.matchEntire(trimmedLeading) ?: return null
        val hashes = match.groupValues[1]
        val content = match.groupValues[2]
        return ParsedHeadingPrefix(
            level = hashes.length.coerceIn(1, 3),
            strippedText = content
        )
    }

    /**
     * Recognizes Markdown bullet list (`- `, `* `, `+ `, `• `) and numbered list (`1. `, `2) `) prefixes
     * on a single line, returning the target [NoteBlockType] and the stripped item content.
     */
    fun parseMarkdownListPrefix(text: String): ParsedListPrefix? {
        if (text.contains('\n') || text.contains('\r')) return null
        val bulletMatch = bulletListPrefixRegex.matchEntire(text)
        if (bulletMatch != null) {
            val rawItem = bulletMatch.groupValues[2]
            val uncheckedMatch = taskCheckboxUncheckedRegex.matchEntire(rawItem)
            val checkedMatch = taskCheckboxCheckedRegex.matchEntire(rawItem)
            val taskConverted = when {
                uncheckedMatch != null -> "☐ " + uncheckedMatch.groupValues[1]
                checkedMatch != null -> "☑ " + checkedMatch.groupValues[1]
                else -> rawItem
            }
            return ParsedListPrefix(
                type = NoteBlockType.BULLET_LIST,
                strippedText = taskConverted
            )
        }
        val numberedMatch = numberedListPrefixRegex.matchEntire(text)
        if (numberedMatch != null) {
            return ParsedListPrefix(
                type = NoteBlockType.NUMBERED_LIST,
                strippedText = numberedMatch.groupValues[2]
            )
        }
        return null
    }

    private fun parsePastedMarkdownHeading(line: String): ParsedHeadingPrefix? {
        val trimmed = line.trim()
        val match = pastedMarkdownHeadingRegex.matchEntire(trimmed) ?: return null
        val level = match.groupValues[1].length.coerceIn(1, 3)
        val content = normalizeInlineMarkdown(match.groupValues[2].trim())
        return ParsedHeadingPrefix(level = level, strippedText = content)
    }

    /**
     * Recognizes a single-line Markdown blockquote prefix (`> Quote`) and returns the stripped text.
     */
    fun parseMarkdownBlockquotePrefix(text: String): String? {
        if (text.contains('\n') || text.contains('\r')) return null
        val trimmedStart = text.trimStart()
        if (!trimmedStart.startsWith("> ")) return null
        return trimmedStart.removePrefix("> ")
    }

    /**
     * Returns true when a single line is a fenced code block opener (```` ``` ```` or ```` ```kotlin ````).
     */
    fun isMarkdownCodeFence(text: String): Boolean {
        if (text.contains('\n') || text.contains('\r')) return false
        return codeFenceRegex.matches(text)
    }

    /**
     * Returns true when a single line is a Markdown horizontal divider (`---`, `***`, `___`).
     */
    fun isMarkdownHorizontalRule(text: String): Boolean {
        if (text.contains('\n') || text.contains('\r')) return false
        return horizontalRuleRegex.matches(text)
    }

    /**
     * Validates that a Markdown link destination uses a safe scheme (`http://`, `https://`, or `mailto:`).
     */
    fun isSafeLinkUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        return trimmed.startsWith("https://") ||
            trimmed.startsWith("http://") ||
            trimmed.startsWith("mailto:")
    }

    /**
     * Returns true when [text] contains recognizable Markdown block or inline formatting syntax
     * (headings, bullet/numbered lists, pipe tables, bold/italic/strikethrough/code, links, quotes,
     * dividers, or fenced code blocks) that should be converted into native Deck Notes elements on paste.
     */
    fun containsMarkdownSyntax(text: String): Boolean {
        if (text.isBlank()) return false
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        if (lines.any { line ->
                val trimmed = line.trim()
                trimmed.isNotEmpty() && (
                    pastedMarkdownHeadingRegex.matches(trimmed) ||
                        bulletListPrefixRegex.matches(line) ||
                        numberedListPrefixRegex.matches(line) ||
                        blockquotePrefixRegex.matches(line) ||
                        codeFenceRegex.matches(line) ||
                        horizontalRuleRegex.matches(line)
                    )
            }
        ) {
            return true
        }
        if (parseTableFromClipboard(normalized) != null) return true
        return inlineBoldItalicRegex.containsMatchIn(normalized) ||
            inlineBoldRegex.containsMatchIn(normalized) ||
            inlineItalicRegex.containsMatchIn(normalized) ||
            singleUnderscoreItalicRegex.containsMatchIn(normalized) ||
            tripleUnderscoreRegex.containsMatchIn(normalized) ||
            inlineStrikeRegex.containsMatchIn(normalized) ||
            inlineCodeRegex.containsMatchIn(normalized) ||
            markdownLinkRegex.containsMatchIn(normalized) ||
            markdownImageRegex.containsMatchIn(normalized)
    }

    /** Returns the text inserted by a single edit, including replacement of a selection. */
    fun extractInsertedText(previousText: String, currentText: String): String? {
        if (previousText == currentText) return null
        var prefixLength = 0
        val sharedLimit = minOf(previousText.length, currentText.length)
        while (prefixLength < sharedLimit && previousText[prefixLength] == currentText[prefixLength]) {
            prefixLength++
        }

        var previousEnd = previousText.length
        var currentEnd = currentText.length
        while (previousEnd > prefixLength && currentEnd > prefixLength &&
            previousText[previousEnd - 1] == currentText[currentEnd - 1]
        ) {
            previousEnd--
            currentEnd--
        }
        return currentText.substring(prefixLength, currentEnd)
    }

    /** Confirms a keyboard paste using the previous selection, with a diff fallback for IME normalization. */
    fun matchesClipboardPaste(
        previousText: String,
        currentText: String,
        selectionStart: Int,
        selectionEnd: Int,
        clipboardText: String
    ): Boolean {
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, previousText.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(start, previousText.length)
        val expected = previousText.substring(0, start) + clipboardText + previousText.substring(end)
        fun normalizeLines(value: String) = value.replace("\r\n", "\n").replace('\r', '\n')
        if (normalizeLines(expected) == normalizeLines(currentText)) return true
        return extractInsertedText(previousText, currentText)?.let {
            normalizeLines(it) == normalizeLines(clipboardText)
        } == true
    }

    /**
     * Normalizes pasted inline Markdown syntax into RUSH's canonical inline rich-text representation
     * (which is rendered visually as bold, italic, underline, strikethrough, and inline code without
     * showing raw Markdown symbols in both Edit mode and Read-Only mode).
     * Preserves normal text, math operators (`2 * 3`), snake_case identifiers (`my_var_name`),
     * hashtags (`#highYield`), and existing RUSH inline formatting.
     */
    fun normalizeInlineMarkdown(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        // Convert Markdown images `![alt](url)` -> `alt`
        result = markdownImageRegex.replace(result) { match ->
            match.groupValues[1].trim()
        }
        // Preserve valid http/https/mailto Markdown links `[label](url)` so the editor and reader can
        // hide syntax while rendering clickable links; strip unsafe or malformed destinations to label.
        result = markdownLinkRegex.replace(result) { match ->
            val label = match.groupValues[1].trim()
            val rawTarget = match.groupValues[2].trim()
            val urlPart = rawTarget.substringBefore(' ').trim()
            if (isSafeLinkUrl(urlPart)) {
                val safeLabel = label.ifBlank { urlPart }
                "[$safeLabel]($urlPart)"
            } else {
                label.ifBlank { rawTarget }
            }
        }
        // Convert Markdown `___bold italic___` -> `***bold italic***`
        result = tripleUnderscoreRegex.replace(result) { match ->
            "***${match.groupValues[1]}***"
        }
        // Convert Markdown `_italic_` (word-boundary safe so snake_case is preserved) -> `*italic*`
        result = singleUnderscoreItalicRegex.replace(result) { match ->
            "*${match.groupValues[1]}*"
        }
        // Unescape common escaped Markdown punctuation (e.g. `\#`, `\[`, `\]`, `\>`)
        result = escapedMarkdownSymbolRegex.replace(result) { match ->
            match.groupValues[1]
        }
        return result
    }

    /**
     * Applies a target block style ([NoteBlockType.HEADING], [NoteBlockType.PARAGRAPH],
     * [NoteBlockType.BULLET_LIST], or [NoteBlockType.NUMBERED_LIST]) to either:
     * - The highlighted substring inside a block (splitting cleanly into continuous before / styled / after blocks), OR
     * - The entire block when the cursor is collapsed or covers the whole block.
     */
    fun applyBlockStyleToSelection(
        blocks: List<NoteBlock>,
        targetBlockId: String,
        selectionStart: Int,
        selectionEnd: Int,
        targetType: NoteBlockType,
        headingLevel: Int = 1
    ): BlockStyleUpdateResult {
        val idx = blocks.indexOfFirst { it.id == targetBlockId }
        if (idx < 0) {
            return BlockStyleUpdateResult(
                blocks = blocks,
                focusedBlockId = targetBlockId,
                selectionStart = selectionStart,
                selectionEnd = selectionEnd
            )
        }
        val block = blocks[idx]
        val safeLevel = headingLevel.coerceIn(1, 3)
        val rawStart = minOf(selectionStart, selectionEnd).coerceIn(0, block.text.length)
        val rawEnd = maxOf(selectionStart, selectionEnd).coerceIn(rawStart, block.text.length)

        val selectedSlice = if (rawStart < rawEnd) block.text.substring(rawStart, rawEnd) else ""
        val beforeSlice = block.text.substring(0, rawStart).trimEnd('\n', '\r')
        val afterSlice = block.text.substring(rawEnd).trimStart('\n', '\r')
        val isPartialSelection = rawStart < rawEnd &&
            selectedSlice.isNotBlank() &&
            (beforeSlice.isNotBlank() || afterSlice.isNotBlank())

        if (!isPartialSelection) {
            val updatedBlock = when (targetType) {
                NoteBlockType.HEADING -> block.copy(type = NoteBlockType.HEADING, headingLevel = safeLevel)
                NoteBlockType.PARAGRAPH -> block.copy(type = NoteBlockType.PARAGRAPH)
                NoteBlockType.BULLET_LIST -> {
                    if (block.type == NoteBlockType.BULLET_LIST) block.copy(type = NoteBlockType.PARAGRAPH)
                    else block.copy(type = NoteBlockType.BULLET_LIST)
                }
                NoteBlockType.NUMBERED_LIST -> {
                    if (block.type == NoteBlockType.NUMBERED_LIST) block.copy(type = NoteBlockType.PARAGRAPH)
                    else block.copy(type = NoteBlockType.NUMBERED_LIST)
                }
                NoteBlockType.BLOCKQUOTE -> {
                    if (block.type == NoteBlockType.BLOCKQUOTE) block.copy(type = NoteBlockType.PARAGRAPH)
                    else block.copy(type = NoteBlockType.BLOCKQUOTE)
                }
                NoteBlockType.CODE_BLOCK -> {
                    if (block.type == NoteBlockType.CODE_BLOCK) block.copy(type = NoteBlockType.PARAGRAPH)
                    else block.copy(type = NoteBlockType.CODE_BLOCK)
                }
                else -> block
            }
            val updatedList = blocks.toMutableList().apply { set(idx, updatedBlock) }
            return BlockStyleUpdateResult(
                blocks = updatedList,
                focusedBlockId = updatedBlock.id,
                selectionStart = rawStart,
                selectionEnd = rawEnd
            )
        }

        val styledText = selectedSlice.trim('\n', '\r')
        val styledBlock = NoteBlock(
            type = targetType,
            headingLevel = if (targetType == NoteBlockType.HEADING) safeLevel else 1,
            text = styledText,
            align = block.align
        )

        val replacement = buildList {
            if (beforeSlice.isNotBlank()) {
                add(block.copy(text = beforeSlice))
            }
            add(styledBlock)
            if (afterSlice.isNotBlank()) {
                add(
                    NoteBlock(
                        type = if (block.type == NoteBlockType.HEADING) NoteBlockType.PARAGRAPH else block.type,
                        headingLevel = block.headingLevel,
                        text = afterSlice,
                        align = block.align
                    )
                )
            }
        }

        val mutable = blocks.toMutableList()
        mutable.removeAt(idx)
        mutable.addAll(idx, replacement)

        return BlockStyleUpdateResult(
            blocks = mutable,
            focusedBlockId = styledBlock.id,
            selectionStart = 0,
            selectionEnd = styledText.length
        )
    }

    /**
     * Toggles an inline style marker (`**`, `*`, `__`) around the selected range in [text].
     * If the selected slice is already wrapped by [marker] (either immediately outside or inside),
     * unwraps it cleanly instead of stacking duplicate markers.
     */
    fun toggleInlineStyle(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        marker: String
    ): InlineStyleToggleResult {
        val mLen = marker.length
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(start, text.length)
        if (start == end) {
            val placeholder = "text"
            val next = text.substring(0, start) + marker + placeholder + marker + text.substring(end)
            return InlineStyleToggleResult(
                text = next,
                selectionStart = start + mLen,
                selectionEnd = start + mLen + placeholder.length
            )
        }

        val selected = text.substring(start, end)
        val hasOuterMarkers = start >= mLen &&
            end + mLen <= text.length &&
            text.substring(start - mLen, start) == marker &&
            text.substring(end, end + mLen) == marker &&
            // Avoid mistaking `**` for `*`
            !(marker == "*" && start >= 2 && text.substring(start - 2, start) == "**" &&
                end + 2 <= text.length && text.substring(end, end + 2) == "**")

        if (hasOuterMarkers) {
            val unwrapped = text.substring(0, start - mLen) + selected + text.substring(end + mLen)
            return InlineStyleToggleResult(
                text = unwrapped,
                selectionStart = start - mLen,
                selectionEnd = end - mLen
            )
        }

        val hasInnerMarkers = selected.length > mLen * 2 &&
            selected.startsWith(marker) &&
            selected.endsWith(marker) &&
            !(marker == "*" && selected.startsWith("**") && selected.endsWith("**"))

        if (hasInnerMarkers) {
            val inner = selected.substring(mLen, selected.length - mLen)
            val unwrapped = text.substring(0, start) + inner + text.substring(end)
            return InlineStyleToggleResult(
                text = unwrapped,
                selectionStart = start,
                selectionEnd = start + inner.length
            )
        }

        val wrapped = text.substring(0, start) + marker + selected + marker + text.substring(end)
        return InlineStyleToggleResult(
            text = wrapped,
            selectionStart = start + mLen,
            selectionEnd = end + mLen
        )
    }

    /**
     * Protects hidden inline formatting markers (`**`, `*`, `__`, `~~`, `` ` ``) during single-character
     * Backspace edits in the visual rich-text editor so deleting at the boundary of a formatted span
     * deletes the adjacent visible character instead of leaving stray raw Markdown symbols behind.
     * Returns `null` when no special marker adjustment is needed.
     */
    fun sanitizeMarkerBoundaryBackspace(
        oldText: String,
        newText: String,
        newCursorOffset: Int
    ): MarkerSafeEditResult? {
        if (oldText.length != newText.length + 1) return null
        // Find the single deleted index in oldText
        var deletedIndex = 0
        while (deletedIndex < newText.length && oldText[deletedIndex] == newText[deletedIndex]) {
            deletedIndex++
        }
        val deletedChar = oldText.getOrNull(deletedIndex) ?: return null
        if (deletedChar != '*' && deletedChar != '_' && deletedChar != '~' && deletedChar != '`') {
            return null
        }

        // Check whether deletedIndex belonged to an active inline span delimiter in oldText
        val spans = findTopLevelInlineSpans(oldText)
        for (span in spans) {
            // Backspaced on the closing delimiter -> delete the last visible character inside the span instead
            if (deletedIndex in span.closeStart until span.closeEnd) {
                val innerContent = oldText.substring(span.contentStart, span.contentEnd)
                return if (innerContent.length <= 1) {
                    val cleaned = oldText.removeRange(span.openStart, span.closeEnd)
                    MarkerSafeEditResult(cleaned, span.openStart.coerceIn(0, cleaned.length))
                } else {
                    val removePos = span.contentEnd - 1
                    val cleaned = oldText.removeRange(removePos, removePos + 1)
                    val nextCursor = (span.closeEnd - 1).coerceIn(0, cleaned.length)
                    MarkerSafeEditResult(cleaned, nextCursor)
                }
            }
            // Backspaced on the opening delimiter -> delete the character right before the opening delimiter
            if (deletedIndex in span.openStart until span.openEnd) {
                return if (span.openStart > 0) {
                    val cleaned = oldText.removeRange(span.openStart - 1, span.openStart)
                    val nextCursor = (span.openEnd - 1).coerceIn(0, cleaned.length)
                    MarkerSafeEditResult(cleaned, nextCursor)
                } else {
                    MarkerSafeEditResult(oldText, span.openEnd.coerceIn(0, oldText.length))
                }
            }
        }

        // Clean any empty leftover pairs like `****` or `____`
        val strippedEmpty = emptyInlinePairRegex.replace(newText, "")
        if (strippedEmpty != newText) {
            return MarkerSafeEditResult(
                text = strippedEmpty,
                cursorOffset = newCursorOffset.coerceIn(0, strippedEmpty.length)
            )
        }
        return null
    }

    private data class InlineSpanRange(
        val openStart: Int,
        val openEnd: Int,
        val contentStart: Int,
        val contentEnd: Int,
        val closeStart: Int,
        val closeEnd: Int
    )

    private fun findTopLevelInlineSpans(input: String): List<InlineSpanRange> {
        val result = mutableListOf<InlineSpanRange>()
        var i = 0
        while (i < input.length) {
            val matched = when {
                input.startsWith("***", i) -> findDelimiterSpan(input, i, "***")
                input.startsWith("**", i) -> findDelimiterSpan(input, i, "**")
                input.startsWith("__", i) -> findDelimiterSpan(input, i, "__")
                input.startsWith("~~", i) -> findDelimiterSpan(input, i, "~~")
                input[i] == '`' -> findDelimiterSpan(input, i, "`")
                input[i] == '*' -> findSingleAsteriskSpan(input, i)
                else -> null
            }
            if (matched != null) {
                result.add(matched)
                i = matched.closeEnd
            } else {
                i++
            }
        }
        return result
    }

    private fun findDelimiterSpan(input: String, start: Int, delimiter: String): InlineSpanRange? {
        val dLen = delimiter.length
        val contentStart = start + dLen
        if (contentStart >= input.length) return null
        if (delimiter != "`" && input[contentStart].isWhitespace()) return null
        val closeStart = input.indexOf(delimiter, contentStart)
        if (closeStart <= contentStart) return null
        if (delimiter != "`" && input[closeStart - 1].isWhitespace()) return null
        val inside = input.substring(contentStart, closeStart)
        if (inside.contains('\n')) return null
        return InlineSpanRange(
            openStart = start,
            openEnd = contentStart,
            contentStart = contentStart,
            contentEnd = closeStart,
            closeStart = closeStart,
            closeEnd = closeStart + dLen
        )
    }

    private fun findSingleAsteriskSpan(input: String, start: Int): InlineSpanRange? {
        val contentStart = start + 1
        if (contentStart >= input.length) return null
        if (input[contentStart].isWhitespace() || input[contentStart] == '*') return null
        var searchFrom = contentStart
        while (searchFrom < input.length) {
            val idx = input.indexOf('*', searchFrom)
            if (idx < 0) return null
            if (idx > contentStart && !input[idx - 1].isWhitespace()) {
                val inside = input.substring(contentStart, idx)
                if (!inside.contains('\n')) {
                    return InlineSpanRange(
                        openStart = start,
                        openEnd = contentStart,
                        contentStart = contentStart,
                        contentEnd = idx,
                        closeStart = idx,
                        closeEnd = idx + 1
                    )
                }
            }
            searchFrom = idx + 1
        }
        return null
    }

    /**
     * Serializes a note table to tab-separated values (TSV) so copying preserves rows, columns,
     * multi-line cells, and inline formatting (`**bold**`, `*italic*`, `__underline__`),
     * while remaining compatible with Google Docs, Sheets, and spreadsheets.
     */
    fun serializeTableToClipboard(rows: List<List<String>>): String {
        if (rows.isEmpty()) return ""
        val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        return rows.joinToString("\n") { row ->
            val padded = if (row.size < colCount) row + List(colCount - row.size) { "" } else row
            padded.joinToString("\t") { cell ->
                cell.replace("\r\n", "\n")
                    .replace('\r', '\n')
                    .replace("\t", "    ")
                    .replace("\n", "\\n")
            }
        }
    }

    /**
     * Parses structured table data from clipboard text — supporting both TSV tables
     * (RUSH Copy Table, Google Docs, Sheets, Excel) and Markdown pipe tables (`| A | B |`) —
     * preserving cell structure and normalized inline formatting.
     * Returns `null` if the text is not a recognizable table.
     */
    fun parseTableFromClipboard(pastedText: String): List<List<String>>? {
        val normalized = pastedText.replace("\r\n", "\n").replace('\r', '\n').trim('\n')
        if (normalized.isBlank()) return null

        val nonEmptyLines = normalized.split('\n').filter { it.isNotBlank() }
        if (nonEmptyLines.isEmpty()) return null

        // 1. Tab-separated table (TSV) from RUSH / Google Docs / Google Sheets / Excel
        val tabbedLines = nonEmptyLines.count { it.contains('\t') }
        val isTsvTable = (nonEmptyLines.size >= 2 && tabbedLines >= 2 && tabbedLines * 2 >= nonEmptyLines.size) ||
            (nonEmptyLines.size == 1 && nonEmptyLines[0].count { it == '\t' } >= 1)
        if (isTsvTable) {
            val rawRows = nonEmptyLines.map { line ->
                line.split('\t').map { rawCell ->
                    normalizeInlineMarkdown(rawCell.replace("\\n", "\n"))
                }
            }
            val colCount = rawRows.maxOfOrNull { it.size }?.coerceAtLeast(2) ?: return null
            return rawRows.map { row ->
                if (row.size < colCount) row + List(colCount - row.size) { "" } else row
            }
        }

        // 2. Markdown pipe table (`| Header 1 | Header 2 |\n| --- | --- |\n| Val 1 | Val 2 |`)
        return parseMarkdownPipeTableLines(nonEmptyLines)
    }

    private fun parseMarkdownPipeTableLines(lines: List<String>): List<List<String>>? {
        if (lines.size < 2 || !lines.all { it.trim().contains('|') }) return null
        val parsedPipeRows = mutableListOf<List<String>>()
        for (line in lines) {
            val trimmed = line.trim().removePrefix("|").removeSuffix("|")
            val cells = trimmed.split('|').map {
                normalizeInlineMarkdown(it.trim().replace("\\n", "\n"))
            }
            if (cells.size < 2) return null
            val isSeparatorRow = cells.all { it.isNotEmpty() && markdownTableSeparatorCellRegex.matches(it) }
            if (!isSeparatorRow) {
                parsedPipeRows.add(cells)
            }
        }
        if (parsedPipeRows.size < 2) return null
        val colCount = parsedPipeRows.maxOfOrNull { it.size }?.coerceAtLeast(2) ?: return null
        return parsedPipeRows.map { row ->
            if (row.size < colCount) row + List(colCount - row.size) { "" } else row
        }
    }

    /**
     * Parses pasted text (plain or Markdown) into structured [NoteBlock]s:
     * - `#`–`######` ATX headings and Setext headings -> [NoteBlockType.HEADING] (level 1–3, `#` stripped)
     * - `- `, `* `, `+ `, `• ` and task list items -> [NoteBlockType.BULLET_LIST] (marker stripped)
     * - `1. `, `2) ` ordered items -> [NoteBlockType.NUMBERED_LIST] (marker stripped)
     * - `> ` lines -> [NoteBlockType.BLOCKQUOTE] (marker stripped)
     * - Fenced code blocks (```` ``` ````) -> [NoteBlockType.CODE_BLOCK] (verbatim code preserved)
     * - Horizontal rules (`---`, `***`, `___`) -> [NoteBlockType.DIVIDER]
     * - Embedded Markdown pipe tables (`| A | B |`) -> [NoteBlockType.TABLE]
     * - Inline Markdown (`**bold**`, `*italic*`, `_italic_`, `~~strike~~`, `` `code` ``, `[label](url)`)
     *   is normalized so rich-text rendering displays zero unwanted Markdown symbols while preserving
     *   normal prose, literal math asterisks (`2 * 3`), snake_case, and valid links.
     */
    fun parsePastedTextIntoBlocks(
        pastedText: String,
        align: NoteTextAlign = NoteTextAlign.LEFT
    ): List<NoteBlock> {
        val normalized = pastedText.replace("\r\n", "\n").replace('\r', '\n')
        if (normalized.isBlank()) return emptyList()

        val lines = normalized.split('\n')
        val result = mutableListOf<NoteBlock>()
        val paragraphBuffer = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphBuffer.isEmpty()) return
            val joined = paragraphBuffer.joinToString("\n")
            if (joined.isNotBlank()) {
                result.add(
                    NoteBlock(
                        type = NoteBlockType.PARAGRAPH,
                        text = normalizeInlineMarkdown(joined),
                        align = align
                    )
                )
            }
            paragraphBuffer.clear()
        }

        var idx = 0
        while (idx < lines.size) {
            val rawLine = lines[idx]
            val trimmed = rawLine.trim()

            // Blank line -> preserve paragraph spacing by flushing current paragraph
            if (trimmed.isEmpty()) {
                flushParagraph()
                idx++
                continue
            }

            // Fenced code block (``` ... ```)
            if (codeFenceRegex.matches(rawLine)) {
                flushParagraph()
                idx++
                val codeLines = mutableListOf<String>()
                while (idx < lines.size && !codeFenceRegex.matches(lines[idx])) {
                    codeLines.add(lines[idx])
                    idx++
                }
                if (idx < lines.size && codeFenceRegex.matches(lines[idx])) {
                    idx++
                }
                val codeText = codeLines.joinToString("\n").trimEnd()
                if (codeText.isNotEmpty()) {
                    result.add(
                        NoteBlock(
                            type = NoteBlockType.CODE_BLOCK,
                            text = codeText,
                            align = NoteTextAlign.LEFT
                        )
                    )
                }
                continue
            }

            // Setext heading underline (`Title\n===` or `Subtitle\n---`) when single line buffered
            if (paragraphBuffer.size == 1 && (setextH1Regex.matches(rawLine) || setextH2Regex.matches(rawLine))) {
                val headingText = normalizeInlineMarkdown(paragraphBuffer.removeAt(0).trim())
                val level = if (setextH1Regex.matches(rawLine)) 1 else 2
                if (headingText.isNotEmpty()) {
                    result.add(
                        NoteBlock(
                            type = NoteBlockType.HEADING,
                            headingLevel = level,
                            text = headingText,
                            align = align
                        )
                    )
                }
                idx++
                continue
            }

            // Horizontal rule (`---`, `***`, `___`) -> dedicated DIVIDER block
            if (horizontalRuleRegex.matches(rawLine)) {
                flushParagraph()
                result.add(NoteBlock(type = NoteBlockType.DIVIDER))
                idx++
                continue
            }

            // Embedded Markdown pipe table (contiguous lines containing `|`)
            if (trimmed.contains('|') && idx + 1 < lines.size && lines[idx + 1].trim().contains('|')) {
                val tableCandidate = mutableListOf<String>()
                var lookAhead = idx
                while (lookAhead < lines.size && lines[lookAhead].trim().isNotEmpty() && lines[lookAhead].trim().contains('|')) {
                    tableCandidate.add(lines[lookAhead])
                    lookAhead++
                }
                val parsedTable = parseMarkdownPipeTableLines(tableCandidate)
                if (parsedTable != null) {
                    flushParagraph()
                    result.add(
                        NoteBlock(
                            type = NoteBlockType.TABLE,
                            tableRows = parsedTable
                        )
                    )
                    idx = lookAhead
                    continue
                }
            }

            // ATX Markdown Heading (`# ` through `###### `, clamped to H1-H3)
            val parsedHeading = parsePastedMarkdownHeading(trimmed)
            if (parsedHeading != null) {
                flushParagraph()
                result.add(
                    NoteBlock(
                        type = NoteBlockType.HEADING,
                        headingLevel = parsedHeading.level,
                        text = parsedHeading.strippedText,
                        align = align
                    )
                )
                idx++
                continue
            }

            // Markdown Bullet List or Numbered List item
            val parsedList = parseMarkdownListPrefix(rawLine)
            if (parsedList != null) {
                flushParagraph()
                result.add(
                    NoteBlock(
                        type = parsedList.type,
                        text = normalizeInlineMarkdown(parsedList.strippedText.trim()),
                        align = align
                    )
                )
                idx++
                continue
            }

            // Blockquote (`> Quote text`) -> group contiguous quote lines into BLOCKQUOTE block
            val quoteMatch = blockquotePrefixRegex.matchEntire(rawLine)
            if (quoteMatch != null) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (idx < lines.size) {
                    val qm = blockquotePrefixRegex.matchEntire(lines[idx]) ?: break
                    quoteLines.add(qm.groupValues[1].trimEnd())
                    idx++
                }
                val quoteText = quoteLines.joinToString("\n").trim()
                if (quoteText.isNotEmpty()) {
                    result.add(
                        NoteBlock(
                            type = NoteBlockType.BLOCKQUOTE,
                            text = normalizeInlineMarkdown(quoteText),
                            align = align
                        )
                    )
                }
                continue
            }

            // Ordinary prose line
            paragraphBuffer.add(rawLine)
            idx++
        }
        flushParagraph()

        return result
    }

    /**
     * Determines which heading corresponds to the currently viewed section based on the visible scroll range.
     * Prefers the nearest H1-H3 heading at or above [firstVisibleBlockIndex]; if the viewport sits above
     * the first heading in the note, falls back to the first visible H1-H3 heading in [visibleBlockIndices].
     */
    fun resolveActiveHeadingId(
        blocks: List<NoteBlock>,
        firstVisibleBlockIndex: Int,
        visibleBlockIndices: List<Int>
    ): String? {
        if (blocks.isEmpty()) return null
        val clampedFirst = firstVisibleBlockIndex.coerceIn(0, blocks.lastIndex)

        for (i in clampedFirst downTo 0) {
            val block = blocks[i]
            if (block.type == NoteBlockType.HEADING && block.headingLevel in 1..3) {
                return block.id
            }
        }

        for (visIdx in visibleBlockIndices) {
            val block = blocks.getOrNull(visIdx) ?: continue
            if (block.type == NoteBlockType.HEADING && block.headingLevel in 1..3) {
                return block.id
            }
        }

        return null
    }

    /**
     * Serializes the entire Deck Notes document (title, headings, paragraphs, bullet/numbered lists,
     * full tables, images, and attached documents) into structured plain text suitable for system clipboard copy.
     */
    fun serializeDocumentToClipboard(title: String, doc: NoteRichDocument): String {
        val sections = mutableListOf<String>()
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            sections.add(cleanTitle)
        }
        var numberedOrdinal = 0
        for (block in doc.blocks) {
            if (block.type == NoteBlockType.NUMBERED_LIST) {
                numberedOrdinal += 1
            } else {
                numberedOrdinal = 0
            }
            val rendered = when (block.type) {
                NoteBlockType.HEADING -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else "${"#".repeat(block.headingLevel.coerceIn(1, 3))} $content"
                }
                NoteBlockType.PARAGRAPH -> block.text.trimEnd()
                NoteBlockType.BULLET_LIST -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else "- $content"
                }
                NoteBlockType.NUMBERED_LIST -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else "$numberedOrdinal. $content"
                }
                NoteBlockType.BLOCKQUOTE -> {
                    val content = block.text.trim()
                    if (content.isEmpty()) "" else content.lines().joinToString("\n") { "> $it" }
                }
                NoteBlockType.CODE_BLOCK -> {
                    val content = block.text.trimEnd()
                    if (content.isBlank()) "" else "```\n$content\n```"
                }
                NoteBlockType.DIVIDER -> "---"
                NoteBlockType.TABLE -> serializeTableToClipboard(block.tableRows)
                NoteBlockType.IMAGE -> {
                    val caption = block.text.trim()
                    val displayName = block.attachmentDisplayName?.trim().orEmpty()
                    val fileName = block.attachmentFileName?.trim().orEmpty()
                    val label = when {
                        displayName.isNotEmpty() && caption.isNotEmpty() && !caption.equals(displayName, ignoreCase = true) ->
                            "$displayName — $caption"
                        caption.isNotEmpty() -> caption
                        displayName.isNotEmpty() -> displayName
                        fileName.isNotEmpty() -> fileName
                        else -> "Image"
                    }
                    "[Image: $label]"
                }
                NoteBlockType.DOCUMENT -> ""
            }
            if (rendered.isNotBlank()) {
                sections.add(rendered)
            }
        }
        return sections.joinToString("\n\n")
    }

    /**
     * Serializes the entire Deck Notes document into clean semantic HTML (headings, inline bold/italic/underline,
     * grouped lists, full HTML tables with column widths, image captions, and document labels) so pasting into
     * rich editors such as Google Docs, Gmail, or Word preserves formatting and structure.
     */
    fun serializeDocumentToHtml(title: String, doc: NoteRichDocument): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html><body>")
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            sb.append("<h1>").append(escapeHtml(cleanTitle)).append("</h1>")
        }

        var openListTag: String? = null
        fun closeListIfOpen() {
            if (openListTag != null) {
                sb.append("</").append(openListTag).append(">")
                openListTag = null
            }
        }

        for (block in doc.blocks) {
            val alignAttr = when (block.align) {
                NoteTextAlign.LEFT -> ""
                NoteTextAlign.CENTER -> " style=\"text-align:center;\""
                NoteTextAlign.RIGHT -> " style=\"text-align:right;\""
            }
            when (block.type) {
                NoteBlockType.HEADING -> {
                    closeListIfOpen()
                    val level = block.headingLevel.coerceIn(1, 3)
                    sb.append("<h").append(level).append(alignAttr).append(">")
                        .append(inlineMarkupToHtml(block.text))
                        .append("</h").append(level).append(">")
                }
                NoteBlockType.PARAGRAPH -> {
                    closeListIfOpen()
                    if (block.text.isNotBlank()) {
                        sb.append("<p").append(alignAttr).append(">")
                            .append(inlineMarkupToHtml(block.text).replace("\n", "<br/>"))
                            .append("</p>")
                    }
                }
                NoteBlockType.BULLET_LIST -> {
                    if (openListTag != "ul") {
                        closeListIfOpen()
                        sb.append("<ul>")
                        openListTag = "ul"
                    }
                    sb.append("<li>").append(inlineMarkupToHtml(block.text)).append("</li>")
                }
                NoteBlockType.NUMBERED_LIST -> {
                    if (openListTag != "ol") {
                        closeListIfOpen()
                        sb.append("<ol>")
                        openListTag = "ol"
                    }
                    sb.append("<li>").append(inlineMarkupToHtml(block.text)).append("</li>")
                }
                NoteBlockType.BLOCKQUOTE -> {
                    closeListIfOpen()
                    if (block.text.isNotBlank()) {
                        sb.append("<blockquote").append(alignAttr).append(">")
                            .append(inlineMarkupToHtml(block.text).replace("\n", "<br/>"))
                            .append("</blockquote>")
                    }
                }
                NoteBlockType.CODE_BLOCK -> {
                    closeListIfOpen()
                    if (block.text.isNotEmpty()) {
                        sb.append("<pre><code>")
                            .append(escapeHtml(block.text))
                            .append("</code></pre>")
                    }
                }
                NoteBlockType.DIVIDER -> {
                    closeListIfOpen()
                    sb.append("<hr/>")
                }
                NoteBlockType.TABLE -> {
                    closeListIfOpen()
                    if (block.tableRows.isNotEmpty()) {
                        val colCount = block.tableRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                        sb.append("<table border=\"1\" cellspacing=\"0\" cellpadding=\"6\" style=\"border-collapse:collapse;\">")
                        block.tableRows.forEachIndexed { rIdx, row ->
                            val padded = if (row.size < colCount) row + List(colCount - row.size) { "" } else row
                            sb.append("<tr>")
                            padded.forEachIndexed { cIdx, cell ->
                                val tag = if (rIdx == 0) "th" else "td"
                                val widthAttr = block.tableColumnWidthsDp.getOrNull(cIdx)?.let { w ->
                                    " style=\"min-width:${w.toInt()}px;\""
                                }.orEmpty()
                                sb.append("<").append(tag).append(widthAttr).append(">")
                                    .append(inlineMarkupToHtml(cell).replace("\n", "<br/>"))
                                    .append("</").append(tag).append(">")
                            }
                            sb.append("</tr>")
                        }
                        sb.append("</table>")
                    }
                }
                NoteBlockType.IMAGE -> {
                    closeListIfOpen()
                    val caption = block.text.trim()
                    val displayName = block.attachmentDisplayName?.trim().orEmpty()
                    val fileName = block.attachmentFileName?.trim().orEmpty()
                    val label = when {
                        displayName.isNotEmpty() && caption.isNotEmpty() && !caption.equals(displayName, ignoreCase = true) ->
                            "$displayName — $caption"
                        caption.isNotEmpty() -> caption
                        displayName.isNotEmpty() -> displayName
                        fileName.isNotEmpty() -> fileName
                        else -> "Image"
                    }
                    sb.append("<figure").append(alignAttr).append("><figcaption>[Image: ")
                        .append(escapeHtml(label))
                        .append("]</figcaption></figure>")
                }
                NoteBlockType.DOCUMENT -> Unit
            }
        }
        closeListIfOpen()
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun inlineMarkupToHtml(raw: String): String {
        val escaped = escapeHtml(raw)
        val withLinks = markdownLinkRegex.replace(escaped) { match ->
            val label = match.groupValues[1].trim()
            val urlPart = match.groupValues[2].trim().substringBefore(' ').trim()
            if (isSafeLinkUrl(urlPart)) {
                "<a href=\"$urlPart\">${label.ifBlank { urlPart }}</a>"
            } else {
                label.ifBlank { urlPart }
            }
        }
        return withLinks
            .replace(Regex("""\*\*\*(.+?)\*\*\*"""), "<strong><em>$1</em></strong>")
            .replace(Regex("""\*\*(.+?)\*\*"""), "<strong>$1</strong>")
            .replace(Regex("""__(.+?)__"""), "<u>$1</u>")
            .replace(Regex("""~~(.+?)~~"""), "<del>$1</del>")
            .replace(Regex("""`([^`\n]+)`"""), "<code>$1</code>")
            .replace(Regex("""(?<!\*)\*([^\s*](?:[^*\n]*?[^\s*])?)\*(?!\*)"""), "<em>$1</em>")
    }

    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }

    fun stripInlineMarkup(text: String): String {
        val unwrappedLinks = markdownLinkRegex.replace(text) { match ->
            match.groupValues[1].ifBlank { match.groupValues[2] }
        }
        return unwrappedLinks.replace(inlineFormattingMarkers, "")
    }
}
