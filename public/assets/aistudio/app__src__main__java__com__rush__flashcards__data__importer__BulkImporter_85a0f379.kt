package com.rush.flashcards.data.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.rush.flashcards.domain.util.RushJson

enum class BulkFormat(val label: String) {
    AUTO("Auto"),
    CSV("CSV"),
    TSV("TSV"),
    TXT("TXT"),
    JSON("JSON")
}

enum class SeparatorOption(val label: String, val delimiter: String?) {
    AUTO("Auto", null),
    TAB("Tab", "\t"),
    COMMA("Comma (,)", ","),
    SEMICOLON("Semicolon (;)", ";"),
    PIPE("Pipe (|)", "|"),
    DASH("Dash ( - )", " - "),
    DOUBLE_COLON("Double Colon (::)", " :: ")
}

data class BulkRowPreview(
    val rowNumber: Int,
    val front: String,
    val back: String,
    val notes: String,
    val isDuplicate: Boolean,
    val duplicateMatch: ImportDuplicateMatch? = null,
    val keepDuplicate: Boolean = false
)

data class BulkParseResult(
    val detectedFormat: BulkFormat,
    val detectedSeparator: SeparatorOption,
    val headers: List<String>,
    val columnCount: Int,
    val previewCards: List<BulkRowPreview>,
    val malformedRows: List<String>,
    val duplicateCount: Int
)

class BulkImporter {
    private val json = RushJson.ignoreUnknown

    fun parse(
        rawContent: String,
        fileName: String? = null,
        formatOverride: BulkFormat = BulkFormat.AUTO,
        separatorOverride: SeparatorOption = SeparatorOption.AUTO,
        frontCol: Int = 0,
        backCol: Int = 1,
        notesCol: Int? = null,
        hasHeaderRow: Boolean = false,
        existingFronts: Set<String> = emptySet()
    ): BulkParseResult {
        val trimmed = rawContent.trimStart('\uFEFF').trim()
        if (trimmed.isBlank()) {
            return BulkParseResult(
                detectedFormat = BulkFormat.TXT,
                detectedSeparator = SeparatorOption.TAB,
                headers = emptyList(),
                columnCount = 0,
                previewCards = emptyList(),
                malformedRows = listOf("Input is empty."),
                duplicateCount = 0
            )
        }

        val format = if (formatOverride != BulkFormat.AUTO) {
            formatOverride
        } else {
            detectFormat(trimmed, fileName)
        }

        if (format == BulkFormat.JSON) {
            return parseJsonContent(trimmed, existingFronts)
        }

        val sep = if (separatorOverride != SeparatorOption.AUTO) {
            separatorOverride
        } else {
            detectSeparator(trimmed, format)
        }

        val rawRecords: List<List<String>> = when (sep) {
            SeparatorOption.COMMA -> parseDelimitedRecords(trimmed, ',')
            SeparatorOption.TAB -> parseDelimitedRecords(trimmed, '\t')
            SeparatorOption.SEMICOLON -> parseDelimitedRecords(trimmed, ';')
            SeparatorOption.PIPE -> parseDelimitedRecords(trimmed, '|')
            SeparatorOption.DASH -> parseLineDelimiter(trimmed, " - ")
            SeparatorOption.DOUBLE_COLON -> parseLineDelimiter(trimmed, " :: ")
            SeparatorOption.AUTO -> parseDelimitedRecords(trimmed, '\t')
        }

        val nonEmptyRecords = rawRecords.filter { row -> row.any { it.isNotBlank() } }
        if (nonEmptyRecords.isEmpty()) {
            return BulkParseResult(
                detectedFormat = format,
                detectedSeparator = sep,
                headers = emptyList(),
                columnCount = 0,
                previewCards = emptyList(),
                malformedRows = listOf("No records found."),
                duplicateCount = 0
            )
        }

        val maxCols = nonEmptyRecords.maxOf { it.size }.coerceAtLeast(1)
        val headers = if (hasHeaderRow) {
            nonEmptyRecords.first().mapIndexed { idx, h -> h.trim().ifBlank { "Column ${idx + 1}" } }
        } else {
            (0 until maxCols).map { idx -> "Column ${idx + 1}" }
        }

        val dataRows = if (hasHeaderRow) nonEmptyRecords.drop(1) else nonEmptyRecords
        val seenFronts = existingFronts.map { normalizeKey(it) }.toMutableSet()
        val cards = mutableListOf<BulkRowPreview>()
        val malformed = mutableListOf<String>()
        var duplicateCount = 0

        dataRows.forEachIndexed { idx, row ->
            val rowNum = idx + (if (hasHeaderRow) 2 else 1)
            val front = row.getOrNull(frontCol)?.trim().orEmpty()
            val back = row.getOrNull(backCol)?.trim().orEmpty()
            val notes = notesCol?.let { row.getOrNull(it)?.trim().orEmpty() }.orEmpty()

            if (front.isBlank() || back.isBlank()) {
                malformed.add("Row $rowNum: missing front or back (${row.joinToString(" | ").take(60)})")
            } else {
                val key = normalizeKey(front)
                val isDup = !seenFronts.add(key)
                if (isDup) duplicateCount++
                cards.add(
                    BulkRowPreview(
                        rowNumber = rowNum,
                        front = front,
                        back = back,
                        notes = notes,
                        isDuplicate = isDup
                    )
                )
            }
        }

        return BulkParseResult(
            detectedFormat = format,
            detectedSeparator = sep,
            headers = headers,
            columnCount = maxCols,
            previewCards = cards,
            malformedRows = malformed,
            duplicateCount = duplicateCount
        )
    }

    private fun parseJsonContent(raw: String, existingFronts: Set<String>): BulkParseResult {
        val cards = mutableListOf<BulkRowPreview>()
        val malformed = mutableListOf<String>()
        val seenFronts = existingFronts.map { normalizeKey(it) }.toMutableSet()
        var dupCount = 0

        val parsed = runCatching { json.parseToJsonElement(raw) }.getOrNull()
        if (parsed == null) {
            return BulkParseResult(
                detectedFormat = BulkFormat.JSON,
                detectedSeparator = SeparatorOption.AUTO,
                headers = listOf("front", "back", "notes"),
                columnCount = 3,
                previewCards = emptyList(),
                malformedRows = listOf("Invalid JSON syntax."),
                duplicateCount = 0
            )
        }

        val items: JsonArray = when (parsed) {
            is JsonArray -> parsed
            is JsonObject -> parsed["cards"]?.jsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }

        items.forEachIndexed { idx, el ->
            val obj = el as? JsonObject
            if (obj == null) {
                malformed.add("Item ${idx + 1}: not a JSON object")
                return@forEachIndexed
            }
            val front = (obj["front"] ?: obj["term"] ?: obj["word"] ?: obj["question"])
                ?.jsonPrimitive?.content?.trim().orEmpty()
            val back = (obj["back"] ?: obj["definition"] ?: obj["answer"])
                ?.jsonPrimitive?.content?.trim().orEmpty()
            val notes = obj["notes"]?.jsonPrimitive?.content?.trim().orEmpty()

            if (front.isBlank() || back.isBlank()) {
                malformed.add("Item ${idx + 1}: missing front/back field")
            } else {
                val isDup = !seenFronts.add(normalizeKey(front))
                if (isDup) dupCount++
                cards.add(BulkRowPreview(idx + 1, front, back, notes, isDup))
            }
        }

        return BulkParseResult(
            detectedFormat = BulkFormat.JSON,
            detectedSeparator = SeparatorOption.AUTO,
            headers = listOf("front", "back", "notes"),
            columnCount = 3,
            previewCards = cards,
            malformedRows = malformed,
            duplicateCount = dupCount
        )
    }

    private fun detectFormat(content: String, fileName: String?): BulkFormat {
        val lowerName = fileName?.lowercase().orEmpty()
        when {
            lowerName.endsWith(".csv") -> return BulkFormat.CSV
            lowerName.endsWith(".tsv") -> return BulkFormat.TSV
            lowerName.endsWith(".json") -> return BulkFormat.JSON
            lowerName.endsWith(".txt") -> return BulkFormat.TXT
        }
        val firstChar = content.firstOrNull()
        if (firstChar == '[' || firstChar == '{') return BulkFormat.JSON
        val sampleLines = content.lines().take(10)
        if (sampleLines.count { it.contains('\t') } >= (sampleLines.size / 2).coerceAtLeast(1)) {
            return BulkFormat.TSV
        }
        if (sampleLines.count { it.contains(',') } >= (sampleLines.size / 2).coerceAtLeast(1)) {
            return BulkFormat.CSV
        }
        return BulkFormat.TXT
    }

    private fun detectSeparator(content: String, format: BulkFormat): SeparatorOption {
        if (format == BulkFormat.TSV) return SeparatorOption.TAB
        if (format == BulkFormat.CSV) {
            val sample = content.lines().take(10)
            val semicolons = sample.count { it.contains(';') }
            val commas = sample.count { it.contains(',') }
            return if (semicolons > commas) SeparatorOption.SEMICOLON else SeparatorOption.COMMA
        }
        val sample = content.lines().filter { it.isNotBlank() }.take(15)
        if (sample.isEmpty()) return SeparatorOption.TAB

        val candidates = listOf(
            SeparatorOption.TAB to sample.count { it.contains("\t") },
            SeparatorOption.DOUBLE_COLON to sample.count { it.contains(" :: ") },
            SeparatorOption.DASH to sample.count { it.contains(" - ") },
            SeparatorOption.PIPE to sample.count { it.contains("|") },
            SeparatorOption.SEMICOLON to sample.count { it.contains(";") },
            SeparatorOption.COMMA to sample.count { it.contains(",") }
        )
        return candidates.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first ?: SeparatorOption.TAB
    }

    /**
     * RFC-4180 compliant delimited parser supporting quoted fields, escaped quotes (""), and multiline cells.
     */
    fun parseDelimitedRecords(input: String, delimiter: Char): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        val n = input.length

        while (i < n) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < n && input[i + 1] == '"') {
                        cell.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                        i++
                        continue
                    }
                } else {
                    cell.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        if (cell.isEmpty()) {
                            inQuotes = true
                        } else {
                            cell.append(ch)
                        }
                        i++
                    }
                    delimiter -> {
                        currentRow.add(cell.toString())
                        cell.clear()
                        i++
                    }
                    '\r' -> {
                        if (i + 1 < n && input[i + 1] == '\n') i++
                        currentRow.add(cell.toString())
                        cell.clear()
                        records.add(currentRow.toList())
                        currentRow.clear()
                        i++
                    }
                    '\n' -> {
                        currentRow.add(cell.toString())
                        cell.clear()
                        records.add(currentRow.toList())
                        currentRow.clear()
                        i++
                    }
                    else -> {
                        cell.append(ch)
                        i++
                    }
                }
            }
        }

        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString())
            records.add(currentRow.toList())
        }
        return records
    }

    private fun parseLineDelimiter(input: String, delimiter: String): List<List<String>> {
        return input.lines().mapNotNull { raw ->
            val line = raw.trim()
            if (line.isBlank()) null else line.split(delimiter, limit = 3)
        }
    }

    private fun normalizeKey(text: String): String = text.trim().lowercase().replace(Regex("\\s+"), " ")
}
