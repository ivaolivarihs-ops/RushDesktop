package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID

@Serializable
enum class NoteBlockType {
    HEADING,
    PARAGRAPH,
    BULLET_LIST,
    NUMBERED_LIST,
    BLOCKQUOTE,
    CODE_BLOCK,
    DIVIDER,
    TABLE,
    IMAGE,
    DOCUMENT
}

@Serializable
enum class NoteTextAlign {
    LEFT,
    CENTER,
    RIGHT
}

@Serializable
data class NoteBlock(
    val id: String = UUID.randomUUID().toString(),
    val type: NoteBlockType = NoteBlockType.PARAGRAPH,
    val text: String = "",
    val headingLevel: Int = 1,
    val align: NoteTextAlign = NoteTextAlign.LEFT,
    val tableRows: List<List<String>> = emptyList(),
    val tableColumnWidthsDp: List<Float> = emptyList(),
    val displayWidthFraction: Float = 1.0f,
    val attachmentFileName: String? = null,
    val attachmentDisplayName: String? = null,
    val attachmentMimeType: String? = null,
    val attachmentSizeBytes: Long = 0L,
    val attachmentSha256: String? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0
)

@Serializable
data class NoteRichDocument(
    val version: Int = 1,
    val blocks: List<NoteBlock> = emptyList()
)

@Serializable
@Entity(
    tableName = "deck_notes",
    foreignKeys = [
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deckId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("deckId"),
        Index(value = ["deckId", "deletedAt"]),
        Index("contentHash")
    ]
)
data class DeckNoteEntity(
    @PrimaryKey val id: String,
    val deckId: String,
    val title: String,
    val contentJson: String,
    val plainTextPreview: String = "",
    val contentHash: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null
)

object NoteRichCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    fun emptyDocument(): NoteRichDocument = NoteRichDocument(
        version = 1,
        blocks = listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = ""))
    )

    /**
     * Ensures every decoded or saved [NoteRichDocument] has:
     * - at least one block,
     * - unique, non-blank [NoteBlock.id] values (preventing LazyColumn duplicate-key crashes),
     * - valid heading levels (1..3),
     * - finite, clamped float layout metrics (`displayWidthFraction`, `tableColumnWidthsDp`)
     *   so neither Compose layout/rounding nor kotlinx.serialization JSON encoding can fail on NaN/Infinity.
     */
    fun sanitizeDocument(doc: NoteRichDocument): NoteRichDocument {
        if (doc.blocks.isEmpty()) return emptyDocument()
        val seenIds = HashSet<String>(doc.blocks.size)
        val sanitizedBlocks = doc.blocks.map { block ->
            val rawId = block.id.trim()
            val uniqueId = if (rawId.isNotEmpty() && seenIds.add(rawId)) {
                rawId
            } else {
                var candidate = UUID.randomUUID().toString()
                while (!seenIds.add(candidate)) {
                    candidate = UUID.randomUUID().toString()
                }
                candidate
            }

            val safeHeadingLevel = block.headingLevel.coerceIn(1, 3)
            val safeWidthFraction = if (block.displayWidthFraction.isFinite() && block.displayWidthFraction > 0f) {
                block.displayWidthFraction.coerceIn(0.28f, 1.0f)
            } else {
                1.0f
            }
            val safeColWidths = if (block.tableColumnWidthsDp.isEmpty()) {
                emptyList()
            } else {
                block.tableColumnWidthsDp.map { w ->
                    if (w.isFinite() && w > 0f) w.coerceIn(68f, 360f) else 132f
                }
            }
            val safeTableRows = if (block.type == NoteBlockType.TABLE) {
                if (block.tableRows.isEmpty()) {
                    listOf(listOf("Column 1", "Column 2"), listOf("", ""))
                } else {
                    val colCount = block.tableRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
                    block.tableRows.map { row ->
                        when {
                            row.size < colCount -> row + List(colCount - row.size) { "" }
                            row.size > colCount -> row.take(colCount)
                            else -> row
                        }
                    }
                }
            } else {
                block.tableRows
            }
            val safeImageW = block.imageWidth.coerceAtLeast(0)
            val safeImageH = block.imageHeight.coerceAtLeast(0)
            val safeSizeBytes = block.attachmentSizeBytes.coerceAtLeast(0L)

            if (uniqueId == block.id &&
                safeHeadingLevel == block.headingLevel &&
                safeWidthFraction == block.displayWidthFraction &&
                safeColWidths == block.tableColumnWidthsDp &&
                safeTableRows == block.tableRows &&
                safeImageW == block.imageWidth &&
                safeImageH == block.imageHeight &&
                safeSizeBytes == block.attachmentSizeBytes
            ) {
                block
            } else {
                block.copy(
                    id = uniqueId,
                    headingLevel = safeHeadingLevel,
                    displayWidthFraction = safeWidthFraction,
                    tableColumnWidthsDp = safeColWidths,
                    tableRows = safeTableRows,
                    imageWidth = safeImageW,
                    imageHeight = safeImageH,
                    attachmentSizeBytes = safeSizeBytes
                )
            }
        }
        return doc.copy(
            version = doc.version.coerceAtLeast(1),
            blocks = sanitizedBlocks
        )
    }

    fun decode(rawJson: String?): NoteRichDocument {
        if (rawJson.isNullOrBlank()) return emptyDocument()
        val parsed = runCatching {
            json.decodeFromString<NoteRichDocument>(rawJson)
        }.getOrNull()
        if (parsed != null) {
            return sanitizeDocument(parsed)
        }
        return NoteRichDocument(
            version = 1,
            blocks = listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = rawJson))
        )
    }

    fun encode(doc: NoteRichDocument): String = json.encodeToString(sanitizeDocument(doc))

    fun buildPlainTextPreview(doc: NoteRichDocument, maxLength: Int = 400): String {
        val parts = buildList {
            flattenBlocks(doc).forEach { block ->
                when (block.type) {
                    NoteBlockType.TABLE -> {
                        block.tableRows.forEach { row ->
                            val line = row.joinToString(" | ") { it.trim() }.trim()
                            if (line.isNotBlank()) add(line)
                        }
                    }
                    NoteBlockType.IMAGE -> {
                        val cap = block.text.trim().ifBlank { block.attachmentDisplayName.orEmpty() }
                        if (cap.isNotBlank()) add(cap)
                    }
                    NoteBlockType.DIVIDER -> Unit
                    NoteBlockType.DOCUMENT -> {
                        val name = block.attachmentDisplayName?.trim().orEmpty()
                        if (name.isNotBlank()) add(name)
                        val embedded = block.text.trim().let { it.startsWith("{") && it.contains("\"blocks\"") }
                        if (block.text.isNotBlank() && !embedded) add(block.text.trim())
                    }
                    else -> {
                        if (block.text.isNotBlank()) add(block.text.trim())
                    }
                }
            }
        }
        val joined = parts.joinToString("\n")
            .replace(Regex("\\[([^\\]\\n]+)\\]\\((?:https?://|mailto:)(?:[^()\\s]|\\([^()\\s]*\\))+\\)", RegexOption.IGNORE_CASE), "$1")
            .replace(Regex("\\*\\*\\*(.+?)\\*\\*\\*"), "$1")
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
            .replace(Regex("__(.+?)__"), "$1")
            .replace(Regex("~~(.+?)~~"), "$1")
            .replace(Regex("`([^`\\n]+)`"), "$1")
            .replace(Regex("(?<!\\*)\\*([^\\s*](?:[^*\\n]*?[^\\s*])?)\\*(?!\\*)"), "$1")
            .trim()
        return if (joined.length <= maxLength) joined else joined.take(maxLength).trimEnd() + "..."
    }

    fun extractAttachmentFileNames(doc: NoteRichDocument): Set<String> {
        return flattenBlocks(doc).mapNotNull { block ->
            block.attachmentFileName?.trim()?.takeIf { it.isNotBlank() }
        }.toSet()
    }

    /** Includes rich content embedded in a document attachment's note-sidecar field. */
    fun flattenBlocks(doc: NoteRichDocument, maxDepth: Int = 4): List<NoteBlock> {
        val flattened = mutableListOf<NoteBlock>()
        fun append(document: NoteRichDocument, depth: Int) {
            document.blocks.forEach { block ->
                flattened.add(block)
                val embedded = block.text.trim()
                if (depth < maxDepth && block.type == NoteBlockType.DOCUMENT &&
                    embedded.startsWith("{") && embedded.contains("\"blocks\"")
                ) {
                    runCatching { decode(embedded) }.getOrNull()?.let { append(it, depth + 1) }
                }
            }
        }
        append(doc, 0)
        return flattened
    }

    /**
     * Canonical SHA-256 fingerprint across title and semantic block contents (ignoring volatile block IDs)
     * so repeated APKG / APKJ / Drive imports reliably prevent duplicate notes even when IDs differ.
     */
    fun computeContentHash(title: String, doc: NoteRichDocument): String {
        val canonical = buildString {
            append(title.trim().lowercase())
            append('\u001e')
            doc.blocks.forEach { b ->
                append(b.type.name).append('|')
                append(b.headingLevel).append('|')
                append(b.align.name).append('|')
                append(b.text.trim()).append('|')
                b.tableRows.forEach { r ->
                    append(r.joinToString("\u001f") { it.trim() }).append(';')
                }
                append('|')
                append(b.attachmentSha256 ?: b.attachmentFileName.orEmpty()).append('|')
                append(b.attachmentDisplayName.orEmpty()).append('\n')
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
