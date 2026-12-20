package com.rush.flashcards.data.backup

import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.NoteAttachmentStorage
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ApkjBackupManager(
    private val json: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }
) {
    fun writeArchive(
        payload: ApkjPayload,
        scope: ExportScope,
        outputStream: OutputStream,
        imageStorage: CardImageStorage? = null,
        noteAttachmentStorage: NoteAttachmentStorage? = null,
        includeProgress: Boolean = true,
        formatId: String = ApkjManifest.FORMAT_ID
    ): ApkjManifest {
        val normalizedPayload = normalizePayload(
            if (includeProgress) payload else stripProgress(payload)
        )
        val payloadJson = json.encodeToString(normalizedPayload)
        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val checksum = sha256Hex(payloadBytes)

        val stagedImages = mutableListOf<Pair<String, File>>()
        val attachmentDigests = mutableListOf<RushAttachmentDigest>()
        if (imageStorage != null) {
            val exportedNames = mutableSetOf<String>()
            normalizedPayload.cardImages.forEach { img ->
                val cleanName = sanitizePortableName(img.fileName) ?: return@forEach
                if (exportedNames.add(cleanName)) {
                    val file = imageStorage.getFile(cleanName)
                    if (file.exists() && file.isFile) {
                        val archivePath = "images/$cleanName"
                        stagedImages.add(archivePath to file)
                        attachmentDigests.add(
                            RushAttachmentDigest(
                                archivePath = archivePath,
                                fileName = cleanName,
                                sha256 = sha256Hex(file),
                                sizeBytes = file.length()
                            )
                        )
                    }
                }
            }
        }

        val stagedNoteAttachments = mutableListOf<Pair<String, File>>()
        if (noteAttachmentStorage != null && normalizedPayload.deckNotes.isNotEmpty()) {
            val exportedNoteFiles = mutableSetOf<String>()
            normalizedPayload.deckNotes.forEach { note ->
                val doc = NoteRichCodec.decode(note.contentJson)
                NoteRichCodec.extractAttachmentFileNames(doc).forEach { rawName ->
                    val cleanName = sanitizePortableName(rawName) ?: return@forEach
                    if (exportedNoteFiles.add(cleanName)) {
                        val file = noteAttachmentStorage.getFile(cleanName)
                        if (file.exists() && file.isFile) {
                            val archivePath = "note_attachments/$cleanName"
                            stagedNoteAttachments.add(archivePath to file)
                            attachmentDigests.add(
                                RushAttachmentDigest(
                                    archivePath = archivePath,
                                    fileName = cleanName,
                                    sha256 = sha256Hex(file),
                                    sizeBytes = file.length()
                                )
                            )
                        }
                    }
                }
            }
        }

        val activeCategories = normalizedPayload.categories.filter { it.deletedAt == null }
        val manifest = ApkjManifest(
            format = formatId,
            formatVersion = ApkjManifest.CURRENT_VERSION,
            minReaderVersion = ApkjManifest.MIN_SUPPORTED_VERSION,
            scope = scope,
            deckCount = normalizedPayload.decks.size,
            cardCount = normalizedPayload.cards.size,
            historyCount = normalizedPayload.reviewHistory.size,
            noteCount = normalizedPayload.deckNotes.count { it.deletedAt == null },
            attachmentCount = attachmentDigests.size,
            includeProgress = includeProgress,
            payloadSha256 = checksum,
            attachments = attachmentDigests,
            parameterSetCount = normalizedPayload.fsrsParameterSets.size,
            categoryCount = activeCategories.size,
            categorizedDeckCount = normalizedPayload.decks.count {
                it.deletedAt == null && (
                    it.categoryId != null ||
                        it.programCategoryId != null ||
                        it.courseCategoryId != null ||
                        it.topicCategoryId != null
                    )
            },
            programCount = activeCategories.count { it.level == CategoryLevel.PROGRAM },
            courseCount = activeCategories.count { it.level == CategoryLevel.COURSE },
            topicCount = activeCategories.count { it.level == CategoryLevel.TOPIC }
        )
        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)

        ZipOutputStream(outputStream).use { zos ->
            zos.putNextEntry(ZipEntry(ApkjManifest.MANIFEST_ENTRY))
            zos.write(manifestBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(ApkjManifest.PAYLOAD_ENTRY))
            zos.write(payloadBytes)
            zos.closeEntry()

            stagedImages.forEach { (archivePath, file) ->
                zos.putNextEntry(ZipEntry(archivePath))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }

            stagedNoteAttachments.forEach { (archivePath, file) ->
                zos.putNextEntry(ZipEntry(archivePath))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        return manifest
    }

    fun readManifest(inputStream: InputStream): ApkjManifest? {
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == ApkjManifest.MANIFEST_ENTRY) {
                    val bytes = zis.readBytes()
                    return runCatching {
                        json.decodeFromString<ApkjManifest>(bytes.toString(Charsets.UTF_8))
                    }.getOrNull()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return null
    }

    fun readArchive(
        inputStream: InputStream,
        imageStorage: CardImageStorage? = null,
        noteAttachmentStorage: NoteAttachmentStorage? = null
    ): ApkjInspectResult {
        var manifestBytes: ByteArray? = null
        var payloadBytes: ByteArray? = null
        val actualAttachmentDigests = mutableMapOf<String, String>()
        var restoredAttachmentCount = 0

        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when {
                    entry.name == ApkjManifest.MANIFEST_ENTRY -> manifestBytes = zis.readBytes()
                    entry.name == ApkjManifest.PAYLOAD_ENTRY -> payloadBytes = zis.readBytes()
                    entry.name.startsWith("images/") -> {
                        val fileName = sanitizePortableName(entry.name.removePrefix("images/"))
                        if (fileName != null) {
                            val bytes = zis.readBytes()
                            actualAttachmentDigests["images/$fileName"] = sha256Hex(bytes)
                            if (imageStorage != null) {
                                val target = imageStorage.getFile(fileName)
                                if (!target.exists() || target.length() == 0L) {
                                    target.writeBytes(bytes)
                                }
                            }
                        }
                    }
                    entry.name.startsWith("note_attachments/") -> {
                        val fileName = sanitizePortableName(entry.name.removePrefix("note_attachments/"))
                        if (fileName != null) {
                            val bytes = zis.readBytes()
                            actualAttachmentDigests["note_attachments/$fileName"] = sha256Hex(bytes)
                            if (noteAttachmentStorage != null) {
                                val target = noteAttachmentStorage.getFile(fileName)
                                if (!target.exists() || target.length() == 0L) {
                                    target.writeBytes(bytes)
                                }
                                restoredAttachmentCount++
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val mBytes = manifestBytes ?: throw IllegalArgumentException("Invalid RUSH archive: missing manifest.json")
        val pBytes = payloadBytes ?: throw IllegalArgumentException("Invalid RUSH archive: missing payload.json")

        val manifest = json.decodeFromString<ApkjManifest>(mBytes.toString(Charsets.UTF_8))
        require(manifest.format in ApkjManifest.SUPPORTED_FORMATS) {
            "Unsupported archive format: ${manifest.format}"
        }
        require(manifest.minReaderVersion <= ApkjManifest.CURRENT_VERSION && manifest.formatVersion <= ApkjManifest.CURRENT_VERSION) {
            "Incompatible RUSH archive version (${manifest.formatVersion}). Please update RUSH."
        }
        if (manifest.payloadSha256.isNotBlank()) {
            val actualHash = sha256Hex(pBytes)
            require(actualHash == manifest.payloadSha256) {
                "Archive integrity check failed (checksum mismatch)."
            }
        }

        var missingAttachments = 0
        manifest.attachments.forEach { declared ->
            val actualHash = actualAttachmentDigests[declared.archivePath]
            if (actualHash == null) {
                missingAttachments++
            } else if (declared.sha256.isNotBlank()) {
                require(actualHash == declared.sha256) {
                    "Attachment integrity check failed for ${declared.fileName} (checksum mismatch)."
                }
            }
        }

        val payload = normalizePayload(json.decodeFromString<ApkjPayload>(pBytes.toString(Charsets.UTF_8)))
        return ApkjInspectResult(
            manifest = manifest,
            payload = payload,
            restoredAttachmentCount = restoredAttachmentCount,
            missingAttachmentCount = missingAttachments
        )
    }

    fun stripProgress(payload: ApkjPayload): ApkjPayload {
        return payload.copy(
            cards = payload.cards.map { c ->
                c.copy(
                    cramDifficulty = CramDifficulty.NONE,
                    cramReviewCount = 0,
                    lastCramStudiedAt = null,
                    status = CardStatus.NEW,
                    difficulty = 5.0,
                    stability = 0.0,
                    intervalDays = 0.0,
                    previousIntervalDays = 0.0,
                    learningStepIndex = 0,
                    reviewCount = 0,
                    correctCount = 0,
                    lapses = 0,
                    lastReviewedAt = null,
                    dueAt = null
                )
            },
            reviewHistory = emptyList(),
            diagnosticAssessments = emptyList(),
            diagnosticQuestionResults = emptyList(),
            cramSessions = emptyList(),
            cramQuestionStates = emptyList()
        )
    }

    fun filterPayloadForDecks(fullPayload: ApkjPayload, selectedDeckIds: Set<String>): ApkjPayload {
        val selectedDecks = fullPayload.decks.filter { it.id in selectedDeckIds }
        val deckIdSet = selectedDecks.map { it.id }.toSet()
        val scopedCards = fullPayload.cards.filter { it.deckId in deckIdSet }
        val scopedCardIds = scopedCards.map { it.id }.toSet()
        val catById = fullPayload.categories.associateBy { it.id }
        val categoryIds = (
            selectedDecks.flatMap { deck ->
                listOfNotNull(
                    deck.categoryId,
                    deck.programCategoryId,
                    deck.courseCategoryId,
                    deck.topicCategoryId
                )
            } + scopedCards.mapNotNull { it.categoryId }
            ).toMutableSet()
        val catQueue = ArrayDeque(categoryIds)
        while (catQueue.isNotEmpty()) {
            val cid = catQueue.removeFirst()
            val parentId = catById[cid]?.parentCategoryId
            if (parentId != null && categoryIds.add(parentId)) {
                catQueue.add(parentId)
            }
        }
        val scopedSessions = fullPayload.cramSessions.filter { it.deckId in deckIdSet }
        val scopedSessionIds = scopedSessions.map { it.id }.toSet()
        return ApkjPayload(
            categories = fullPayload.categories.filter { it.id in categoryIds },
            decks = selectedDecks,
            cards = scopedCards,
            cardImages = fullPayload.cardImages.filter { it.cardId in scopedCardIds },
            reviewHistory = fullPayload.reviewHistory.filter { it.deckId in deckIdSet },
            settings = emptyList(),
            diagnosticAssessments = emptyList(),
            diagnosticQuestionResults = emptyList(),
            deckNotes = fullPayload.deckNotes.filter { it.deckId in deckIdSet },
            cramSessions = scopedSessions,
            cramQuestionStates = fullPayload.cramQuestionStates.filter { it.sessionId in scopedSessionIds },
            activityLogs = emptyList(),
            fsrsParameterSets = fullPayload.fsrsParameterSets
        )
    }

    fun writeToByteArray(
        payload: ApkjPayload,
        scope: ExportScope,
        includeProgress: Boolean = true,
        formatId: String = ApkjManifest.FORMAT_ID
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        writeArchive(payload, scope, baos, includeProgress = includeProgress, formatId = formatId)
        return baos.toByteArray()
    }

    fun readFromByteArray(bytes: ByteArray): ApkjInspectResult =
        readArchive(ByteArrayInputStream(bytes))

    private fun normalizePayload(payload: ApkjPayload): ApkjPayload {
        if (payload.deckNotes.isEmpty()) return payload
        return payload.copy(
            deckNotes = payload.deckNotes.map { note ->
                val doc = NoteRichCodec.decode(note.contentJson)
                val sanitizedDoc = sanitizeNoteDocument(doc)
                note.copy(
                    contentJson = NoteRichCodec.encode(sanitizedDoc),
                    contentHash = note.contentHash.ifBlank {
                        NoteRichCodec.computeContentHash(note.title, sanitizedDoc)
                    }
                )
            }
        )
    }

    private fun sanitizeNoteDocument(doc: NoteRichDocument): NoteRichDocument {
        val updated = doc.blocks.map { block ->
            if (block.type == NoteBlockType.DOCUMENT && block.text.trim().let {
                    it.startsWith("{") && it.contains("\"blocks\"")
                }
            ) {
                val embedded = runCatching { NoteRichCodec.decode(block.text) }.getOrNull()
                if (embedded != null) {
                    return@map block.copy(text = NoteRichCodec.encode(sanitizeNoteDocument(embedded)))
                }
            }
            val rawName = block.attachmentFileName?.trim()?.takeIf { it.isNotBlank() } ?: return@map block
            val bare = sanitizePortableName(rawName)
            block.copy(attachmentFileName = bare)
        }
        return doc.copy(blocks = updated.ifEmpty { NoteRichCodec.emptyDocument().blocks })
    }

    private fun sanitizePortableName(raw: String): String? {
        val normalized = raw.trim().replace('\\', '/')
        if (normalized.isBlank()) return null
        val bare = normalized.substringAfterLast('/').trim()
        if (bare.isBlank() || bare == "." || bare == ".." || bare.contains("..")) return null
        return bare
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65_536)
        file.inputStream().use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
