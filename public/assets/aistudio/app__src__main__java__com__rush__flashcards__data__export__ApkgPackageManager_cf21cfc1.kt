package com.rush.flashcards.data.export

import android.database.sqlite.SQLiteDatabase
import com.github.luben.zstd.ZstdInputStream
import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.NoteAttachmentStorage
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.ClozeParser
import com.rush.flashcards.domain.DeckOrganizer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.rush.flashcards.domain.util.RushJson

enum class DetectedPackageType {
    RUSH,
    APKG,
    APKJ,
    TEXT_OR_OTHER
}

data class ApkgExportSummary(
    val deckCount: Int,
    val cardCount: Int,
    val imageCount: Int,
    val includeProgress: Boolean = true,
    val reviewLogCount: Int = 0,
    val noteCount: Int = 0,
    val noteAttachmentCount: Int = 0
)

data class ApkgArchiveInspection(
    val deckCount: Int,
    val cardCount: Int,
    val reviewLogCount: Int,
    val collectionCreatedAtMs: Long,
    val embeddedRushMetaJson: String? = null,
    val hasCategorizationMetadata: Boolean = false,
    val categorizedDeckCount: Int = 0,
    val categorizedCardCount: Int = 0,
    val noteCount: Int = 0,
    val noteAttachmentCount: Int = 0
)

@Serializable
data class ApkgCategoryDefinition(
    val name: String,
    val description: String = "",
    val colorHex: String = "#7C4DFF",
    val parentName: String? = null
)

@Serializable
data class ApkgCardCategoryEntry(
    val deckPath: String,
    val front: String,
    val back: String,
    val categoryName: String
)

data class ApkgCategoryMetadataBundle(
    val categories: List<ApkgCategoryDefinition> = emptyList(),
    val deckCategories: Map<String, String> = emptyMap(),
    val cardCategories: List<ApkgCardCategoryEntry> = emptyList()
) {
    val hasCategorization: Boolean
        get() = categories.isNotEmpty() || deckCategories.isNotEmpty() || cardCategories.isNotEmpty()
}

@Serializable
data class ApkgNoteAttachmentMeta(
    val fileName: String,
    val displayName: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val sha256: String = ""
)

@Serializable
data class ImportedApkgDeckNote(
    val id: String,
    val deckPath: String,
    val title: String,
    val contentJson: String,
    val contentHash: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class ApkgNotesMetadataEnvelope(
    val formatVersion: Int = CURRENT_NOTES_META_VERSION,
    val notes: List<ImportedApkgDeckNote> = emptyList(),
    val attachments: List<ApkgNoteAttachmentMeta> = emptyList()
) {
    companion object {
        const val CURRENT_NOTES_META_VERSION = 2
    }
}

data class ApkgPackageImportResult(
    val decks: List<ImportedApkgDeck>,
    val categoryMetadata: ApkgCategoryMetadataBundle = ApkgCategoryMetadataBundle(),
    val notes: List<ImportedApkgDeckNote> = emptyList(),
    val restoredAttachmentCount: Int = 0,
    val missingAttachmentCount: Int = 0
)

data class ImportedApkgRevLog(
    val reviewedAtMs: Long,
    val rating: ReviewRating,
    val previousIntervalDays: Double,
    val newIntervalDays: Double,
    val difficultyAfter: Double,
    val stabilityAfter: Double
)

data class ImportedApkgCard(
    val front: String,
    val back: String,
    val frontImageFiles: List<String> = emptyList(),
    val backImageFiles: List<String> = emptyList(),
    val status: CardStatus = CardStatus.NEW,
    val cramDifficulty: CramDifficulty = CramDifficulty.NONE,
    val intervalDays: Double = 0.0,
    val stability: Double = 0.0,
    val difficulty: Double = 5.0,
    val dueAt: Long? = null,
    val reviewCount: Int = 0,
    val correctCount: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAt: Long? = null,
    val revLogs: List<ImportedApkgRevLog> = emptyList()
)

data class ImportedApkgDeck(
    val fullPathName: String,
    val mainDeckTitle: String?,
    val title: String,
    val cards: List<ImportedApkgCard>,
    val pathSegments: List<String> = emptyList(),
    val categoryName: String? = null
)

class ApkgPackageManager(
    private val json: Json = RushJson.ignoreUnknown
) {
    /**
     * Inspects ZIP entries by content so .apkg files are recognized even if the file name
     * or content URI lacks an extension or was picked from a generic picker.
     */
    fun detectPackageType(inputStream: InputStream): DetectedPackageType {
        return runCatching {
            val zis = ZipInputStream(inputStream)
            var entry = zis.nextEntry
            var hasAnkiDb = false
            var hasApkjManifest = false
            var hasRushManifest = false
            while (entry != null) {
                when (entry.name) {
                    "collection.anki2", "collection.anki21", "collection.anki21b" -> hasAnkiDb = true
                    "manifest.json" -> {
                        val manifestText = zis.readBytes().toString(Charsets.UTF_8)
                        val formatStr = runCatching {
                            json.parseToJsonElement(manifestText).jsonObject["format"]?.jsonPrimitive?.contentOrNull
                        }.getOrNull()
                        if (formatStr == "RUSH_NATIVE_ARCHIVE" || formatStr == "RUSH_FULL_ARCHIVE") {
                            hasRushManifest = true
                        } else {
                            hasApkjManifest = true
                        }
                    }
                    "payload.json" -> hasApkjManifest = true
                }
                if (hasAnkiDb) return@runCatching DetectedPackageType.APKG
                zis.closeEntry()
                entry = zis.nextEntry
            }
            when {
                hasAnkiDb -> DetectedPackageType.APKG
                hasRushManifest -> DetectedPackageType.RUSH
                hasApkjManifest -> DetectedPackageType.APKJ
                else -> DetectedPackageType.TEXT_OR_OTHER
            }
        }.getOrDefault(DetectedPackageType.TEXT_OR_OTHER)
    }

    fun exportToApkg(
        decks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>,
        imagesByCard: Map<String, List<CardImageEntity>>,
        imageStorage: CardImageStorage?,
        cacheDir: File,
        outputStream: OutputStream,
        includeProgress: Boolean = true,
        historyByCard: Map<String, List<ReviewHistoryEntity>> = emptyMap(),
        embeddedRushMetaJson: String? = null,
        categoryNamesByDeckId: Map<String, String> = emptyMap(),
        categoryDefinitions: List<CategoryEntity> = emptyList(),
        cardsCategoryNamesByCardId: Map<String, String> = emptyMap(),
        deckNotes: List<DeckNoteEntity> = emptyList(),
        noteAttachmentStorage: NoteAttachmentStorage? = null,
        apkgIconBytes: ByteArray? = null
    ): ApkgExportSummary {
        val tempDbFile = File.createTempFile("rush_apkg_", ".anki2", cacheDir)
        val nowMs = System.currentTimeMillis()
        val nowSec = nowMs / 1000L
        val modelId = 1700000000001L
        val clozeModelId = 1700000000002L
        val mediaEntries = mutableListOf<Pair<String, File>>()
        val mediaNameSeen = mutableSetOf<String>()
        var totalCards = 0
        var totalRevLogs = 0

        try {
            val db = SQLiteDatabase.openOrCreateDatabase(tempDbFile, null)
            try {
                createAnkiSchema(db)

                val decksById = decks.associateBy { it.id }
                val decksJson = buildJsonObject {
                    put("1", buildDeckJson(1L, "Default", "", nowSec))
                    decks.forEachIndexed { idx, deck ->
                        val did = 1700000100000L + idx
                        val crumbs = DeckOrganizer.buildBreadcrumbs(deck.id, decks)
                        val fullAnkiName = if (crumbs.isNotEmpty()) crumbs.joinToString("::") { it.title } else deck.title
                        put(did.toString(), buildDeckJson(did, fullAnkiName, deck.description, nowSec))
                    }
                }

                val modelsJson = buildModelsJson(modelId, clozeModelId, nowSec)
                val confJson = buildConfJson()
                val dconfJson = buildDconfJson(nowSec)

                db.execSQL(
                    "INSERT INTO col (id, crt, mod, scm, ver, dty, usn, ls, conf, models, decks, dconf, tags) VALUES (1, ?, ?, ?, 11, 0, 0, 0, ?, ?, ?, ?, '{}')",
                    arrayOf<Any>(
                        nowSec,
                        nowMs,
                        nowMs,
                        confJson.toString(),
                        modelsJson.toString(),
                        decksJson.toString(),
                        dconfJson.toString()
                    )
                )

                var noteSeq = 0L
                var cardSeq = 0L
                db.beginTransaction()
                try {
                    decks.forEachIndexed { deckIdx, deck ->
                        val did = 1700000100000L + deckIdx
                        val deckCards = cardsByDeck[deck.id].orEmpty()
                        deckCards.forEach { card ->
                            noteSeq++
                            val nid = nowMs + noteSeq

                            val cardImages = imagesByCard[card.id].orEmpty()
                            val frontImgs = cardImages.filter { it.side == CardSide.FRONT }
                            val backImgs = cardImages.filter { it.side == CardSide.BACK }

                            if (imageStorage != null) {
                                (frontImgs + backImgs).forEach { img ->
                                    val f = imageStorage.getFile(img.fileName)
                                    if (f.exists() && mediaNameSeen.add(img.fileName)) {
                                        mediaEntries.add(img.fileName to f)
                                    }
                                }
                            }

                            val isCloze = ClozeParser.hasClozeSyntax(card.front)
                            val noteMid = if (isCloze) clozeModelId else modelId
                            val frontHtml = buildAnkiFieldHtml(card.front, frontImgs)
                            val backBase = if (card.notes.isNotBlank()) {
                                "${card.back}\n\n${card.notes}"
                            } else {
                                card.back
                            }
                            val backHtml = buildAnkiFieldHtml(backBase, backImgs)
                            val flds = "$frontHtml\u001f$backHtml"
                            val sfld = stripFormattingForSortField(card.front)
                            val csum = fieldChecksum(sfld)
                            val guid = card.id.replace("-", "").take(10).ifBlank {
                                UUID.randomUUID().toString().replace("-", "").take(10)
                            }

                            db.execSQL(
                                "INSERT INTO notes (id, guid, mid, mod, usn, tags, flds, sfld, csum, flags, data) VALUES (?, ?, ?, ?, -1, '', ?, ?, ?, 0, '')",
                                arrayOf<Any>(nid, guid, noteMid, nowSec, flds, sfld, csum)
                            )

                            val ords = if (isCloze) {
                                ClozeParser.extractClozeIndices(card.front)
                                    .map { (it - 1).coerceAtLeast(0) }
                                    .distinct()
                                    .ifEmpty { listOf(0) }
                            } else {
                                listOf(0)
                            }

                            ords.forEachIndexed { ordOffset, ordVal ->
                                cardSeq++
                                val cardRowId = nowMs + 1_000_000_000L + cardSeq
                                val sched = if (includeProgress) {
                                    val tq = when (card.status) {
                                        CardStatus.NEW -> 0 to 0
                                        CardStatus.LEARNING, CardStatus.RELEARNING -> 1 to 1
                                        CardStatus.REVIEW -> 2 to 2
                                    }
                                    val ivlVal = card.intervalDays.toInt().coerceAtLeast(0)
                                    val dueVal = when (tq.first) {
                                        0 -> noteSeq.toLong()
                                        1 -> (card.dueAt ?: nowMs) / 1000L
                                        else -> {
                                            val daysDelta = (((card.dueAt ?: nowMs) - nowMs) / 86_400_000L).coerceAtLeast(0L)
                                            daysDelta
                                        }
                                    }
                                    val factorVal = ((3.5 - (card.difficulty.coerceIn(1.0, 10.0) / 5.0)) * 1000.0).toInt().coerceIn(1300, 3000)
                                    ApkgCardSched(tq.first, tq.second, dueVal, ivlVal, factorVal, card.reviewCount, card.lapses)
                                } else {
                                    ApkgCardSched(0, 0, noteSeq.toLong(), 0, 2500, 0, 0)
                                }
                                val ankiType = sched.type
                                val ankiQueue = sched.queue
                                val due = sched.due
                                val ivl = sched.ivl
                                val factor = sched.factor
                                val reps = sched.reps
                                val lapses = sched.lapses

                                db.execSQL(
                                    "INSERT INTO cards (id, nid, did, ord, mod, usn, type, queue, due, ivl, factor, reps, lapses, left, odue, odid, flags, data) VALUES (?, ?, ?, ?, ?, -1, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, '')",
                                    arrayOf<Any>(cardRowId, nid, did, ordVal, nowSec, ankiType, ankiQueue, due, ivl, factor, reps, lapses)
                                )

                                if (includeProgress && ordOffset == 0) {
                                    val cardHist = historyByCard[card.id].orEmpty().sortedBy { it.reviewedAt }
                                    cardHist.forEachIndexed { hIdx, h ->
                                        val revId = h.reviewedAt + hIdx
                                        val ease = when (h.rating) {
                                            ReviewRating.AGAIN -> 1
                                            ReviewRating.HARD -> 2
                                            ReviewRating.GOOD -> 3
                                            ReviewRating.EASY -> 4
                                        }
                                        val newIvlInt = h.newIntervalDays.toInt().coerceAtLeast(0)
                                        val prevIvlInt = h.previousIntervalDays.toInt().coerceAtLeast(0)
                                        val revType = if (h.previousIntervalDays < 1.0) 0 else 1
                                        db.execSQL(
                                            "INSERT OR IGNORE INTO revlog (id, cid, usn, ease, ivl, lastIvl, factor, time, type) VALUES (?, ?, -1, ?, ?, ?, 2500, 5000, ?)",
                                            arrayOf<Any>(revId, cardRowId, ease, newIvlInt, prevIvlInt, revType)
                                        )
                                        totalRevLogs++
                                    }
                                }
                            }
                            totalCards++
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } finally {
                db.close()
            }

            val mediaMapJson = buildJsonObject {
                mediaEntries.forEachIndexed { idx, (name, _) ->
                    put(idx.toString(), name)
                }
            }.toString()

            val deckPathById = decks.associate { deck ->
                val crumbs = DeckOrganizer.buildBreadcrumbs(deck.id, decks)
                val fullAnkiName = if (crumbs.isNotEmpty()) crumbs.joinToString("::") { it.title } else deck.title
                deck.id to fullAnkiName
            }
            val activeNotes = deckNotes
                .filter { it.deletedAt == null && deckPathById.containsKey(it.deckId) }
                .map { sanitizeNoteEntityForPortableExport(it) }
            val noteMediaFiles = mutableListOf<Pair<String, File>>()
            val noteAttachmentMetas = mutableListOf<ApkgNoteAttachmentMeta>()
            if (noteAttachmentStorage != null && activeNotes.isNotEmpty()) {
                val exportedNoteMedia = mutableSetOf<String>()
                activeNotes.forEach { note ->
                    val doc = NoteRichCodec.decode(note.contentJson)
                    NoteRichCodec.flattenBlocks(doc).forEach { block ->
                        if (block.type != NoteBlockType.IMAGE && block.type != NoteBlockType.DOCUMENT) return@forEach
                        val rawName = block.attachmentFileName?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
                        val safeName = sanitizePortableAttachmentName(rawName) ?: return@forEach
                        val resolvedMime = block.attachmentMimeType
                            ?.takeIf { it.isNotBlank() }
                            ?: NoteAttachmentStorage.inferMimeTypeFromName(safeName)
                        if (!isSupportedImageAttachment(safeName, resolvedMime)) return@forEach
                        if (exportedNoteMedia.add(safeName)) {
                            val f = noteAttachmentStorage.getFile(safeName)
                            if (f.exists() && f.length() > 0L) {
                                noteMediaFiles.add(safeName to f)
                                val sha = runCatching { sha256Hex(f.readBytes()) }.getOrDefault("")
                                noteAttachmentMetas.add(
                                    ApkgNoteAttachmentMeta(
                                        fileName = safeName,
                                        displayName = block.attachmentDisplayName.orEmpty(),
                                        mimeType = resolvedMime,
                                        sizeBytes = f.length(),
                                        sha256 = sha
                                    )
                                )
                            }
                        }
                    }
                }
            }
            val notesMetaJson = buildNotesMetaJson(
                activeNotes,
                deckPathById,
                noteAttachmentMetas,
            )

            ZipOutputStream(outputStream).use { zos ->
                zos.putNextEntry(ZipEntry("collection.anki2"))
                tempDbFile.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("media"))
                zos.write(mediaMapJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                mediaEntries.forEachIndexed { idx, (_, file) ->
                    zos.putNextEntry(ZipEntry(idx.toString()))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }

                if (apkgIconBytes != null && apkgIconBytes.isNotEmpty()) {
                    zos.putNextEntry(ZipEntry("rush_apkg_icon.webp"))
                    zos.write(apkgIconBytes)
                    zos.closeEntry()
                }

                val catMetaJson = buildCategoryMetaJson(
                    decks = decks,
                    cardsByDeck = cardsByDeck,
                    categoryNamesByDeckId = categoryNamesByDeckId,
                    cardsCategoryNamesByCardId = cardsCategoryNamesByCardId,
                    categoryDefinitions = categoryDefinitions
                )
                if (catMetaJson != null) {
                    zos.putNextEntry(ZipEntry("rush_categories_meta.json"))
                    zos.write(catMetaJson.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }

                if (notesMetaJson != null) {
                    zos.putNextEntry(ZipEntry("rush_notes_meta.json"))
                    zos.write(notesMetaJson.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }

                noteMediaFiles.forEach { (fileName, file) ->
                    zos.putNextEntry(ZipEntry("rush_notes_media/$fileName"))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }

                if (!embeddedRushMetaJson.isNullOrBlank()) {
                    zos.putNextEntry(ZipEntry("rush_sync_meta.json"))
                    zos.write(embeddedRushMetaJson.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }

            return ApkgExportSummary(
                deckCount = decks.size,
                cardCount = totalCards,
                imageCount = mediaEntries.size,
                includeProgress = includeProgress,
                reviewLogCount = totalRevLogs,
                noteCount = activeNotes.size,
                noteAttachmentCount = noteMediaFiles.size
            )
        } finally {
            tempDbFile.delete()
        }
    }

    fun importFromApkg(
        inputStream: InputStream,
        imageStorage: CardImageStorage?,
        cacheDir: File,
        includeProgress: Boolean = true
    ): List<ImportedApkgDeck> {
        return importApkgPackage(
            inputStream = inputStream,
            imageStorage = imageStorage,
            cacheDir = cacheDir,
            includeProgress = includeProgress,
            noteAttachmentStorage = null
        ).decks
    }

    fun importApkgPackage(
        inputStream: InputStream,
        imageStorage: CardImageStorage?,
        cacheDir: File,
        includeProgress: Boolean = true,
        noteAttachmentStorage: NoteAttachmentStorage? = null
    ): ApkgPackageImportResult {
        val tempDir = File(cacheDir, "rush_apkg_import_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var db2File: File? = null
            var db21File: File? = null
            var db21bFile: File? = null
            var mediaRawFile: File? = null
            var categoriesMetaJson: String? = null
            var notesMetaJson: String? = null
            val numberedMediaFiles = mutableMapOf<String, File>()
            val stagedNoteMediaFiles = linkedMapOf<String, File>()
            val stagedNoteMediaDir = File(tempDir, "staged_note_media").apply { mkdirs() }

            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    when {
                        name == "collection.anki21b" -> {
                            val compressed = File(tempDir, "collection.anki21b.zst")
                            compressed.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            val decompressed = File(tempDir, "collection.anki21b.sqlite")
                            decompressZstdToFile(compressed, decompressed)
                            compressed.delete()
                            db21bFile = decompressed
                        }
                        name == "collection.anki21" -> {
                            val out = File(tempDir, "collection.anki21")
                            out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            db21File = out
                        }
                        name == "collection.anki2" -> {
                            val out = File(tempDir, "collection.anki2")
                            out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            db2File = out
                        }
                        name == "media" -> {
                            val out = File(tempDir, "media_raw")
                            out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            mediaRawFile = out
                        }
                        name == "rush_categories_meta.json" -> {
                            categoriesMetaJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        name == "rush_notes_meta.json" -> {
                            notesMetaJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        name.startsWith("rush_notes_media/") -> {
                            val safeName = sanitizePortableAttachmentName(name.removePrefix("rush_notes_media/"))
                            if (safeName != null) {
                                val staged = File(stagedNoteMediaDir, safeName)
                                staged.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                                stagedNoteMediaFiles[safeName] = staged
                            }
                        }
                        name.all { it.isDigit() } && name.isNotEmpty() -> {
                            val out = File(tempDir, "media_$name")
                            out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            numberedMediaFiles[name] = out
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val chosenDb = listOfNotNull(db21bFile, db21File, db2File)
                .firstOrNull { it.exists() && it.length() > 16_384L }
                ?: db21bFile?.takeIf { it.exists() && it.length() > 0L }
                ?: db21File?.takeIf { it.exists() && it.length() > 0L }
                ?: db2File?.takeIf { it.exists() && it.length() > 0L }
                ?: throw IllegalArgumentException("Invalid .apkg package: missing Anki collection database.")

            val mediaIndexToOriginalName = mediaRawFile
                ?.let { parseMediaMap(it, tempDir) }
                ?: emptyMap()

            val originalNameToStoredFile = mutableMapOf<String, String>()
            if (imageStorage != null) {
                mediaIndexToOriginalName.forEach { (idxKey, origName) ->
                    val rawMediaFile = numberedMediaFiles[idxKey]
                    if (rawMediaFile != null && rawMediaFile.exists()) {
                        runCatching {
                            val actualMediaFile = decompressZstdIfNeeded(rawMediaFile, tempDir)
                            val uri = android.net.Uri.fromFile(actualMediaFile)
                            val savedName = imageStorage.saveFromUri(uri)
                            originalNameToStoredFile[origName] = savedName
                        }
                    }
                }
            }

            val deckNames = mutableMapOf<Long, String>()
            val cardsByDeckPath = linkedMapOf<String, MutableList<ImportedApkgCard>>()
            val seenNotePerDeck = mutableSetOf<Pair<String, Long>>()

            val db = SQLiteDatabase.openDatabase(chosenDb.path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                // Support both Anki 2.0/2.1 (`col.decks` JSON) and newer `decks` table if present
                var colCrtSec = System.currentTimeMillis() / 1000L
                val clozeModelIds = mutableSetOf<Long>()
                runCatching {
                    db.rawQuery("SELECT crt, decks, models FROM col LIMIT 1", null).use { c ->
                        if (c.moveToFirst()) {
                            colCrtSec = c.getLong(0).takeIf { it > 0L } ?: colCrtSec
                            val decksStr = c.getString(1)
                            val obj = json.parseToJsonElement(decksStr).jsonObject
                            obj.forEach { (k, v) ->
                                val did = k.toLongOrNull() ?: return@forEach
                                val dName = (v as? JsonObject)?.get("name")?.jsonPrimitive?.content ?: "Imported Deck"
                                deckNames[did] = dName
                            }
                            val modelsStr = c.getString(2)
                            val mObj = json.parseToJsonElement(modelsStr).jsonObject
                            mObj.forEach { (k, v) ->
                                val mid = k.toLongOrNull() ?: return@forEach
                                val mType = (v as? JsonObject)?.get("type")?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                                if (mType == 1) clozeModelIds.add(mid)
                            }
                        }
                    }
                }
                if (deckNames.isEmpty()) {
                    runCatching {
                        db.rawQuery("SELECT id, name FROM decks", null).use { c ->
                            while (c.moveToNext()) {
                                deckNames[c.getLong(0)] = c.getString(1).replace("\u001f", "::")
                            }
                        }
                    }
                }
                if (clozeModelIds.isEmpty()) {
                    runCatching {
                        db.rawQuery("SELECT id, name FROM notetypes", null).use { c ->
                            while (c.moveToNext()) {
                                val nid = c.getLong(0)
                                val nName = c.getString(1).orEmpty()
                                if (nName.contains("cloze", ignoreCase = true)) {
                                    clozeModelIds.add(nid)
                                }
                            }
                        }
                    }
                }

                val revLogsByCardId = mutableMapOf<Long, MutableList<ImportedApkgRevLog>>()
                if (includeProgress) {
                    runCatching {
                        db.rawQuery(
                            "SELECT id, cid, ease, ivl, lastIvl, factor FROM revlog ORDER BY id ASC",
                            null
                        ).use { rc ->
                            while (rc.moveToNext()) {
                                val revId = rc.getLong(0)
                                val cid = rc.getLong(1)
                                val ease = rc.getInt(2)
                                val ivl = rc.getInt(3)
                                val lastIvl = rc.getInt(4)
                                val factor = rc.getInt(5)
                                val rating = when (ease) {
                                    1 -> ReviewRating.AGAIN
                                    2 -> ReviewRating.HARD
                                    4 -> ReviewRating.EASY
                                    else -> ReviewRating.GOOD
                                }
                                val diffAfter = if (factor >= 1300) {
                                    (10.0 - ((factor - 1300).coerceIn(0, 1700) / 1700.0) * 8.0).coerceIn(1.0, 10.0)
                                } else {
                                    when (rating) {
                                        ReviewRating.AGAIN -> 7.5
                                        ReviewRating.HARD -> 6.0
                                        ReviewRating.GOOD -> 4.5
                                        ReviewRating.EASY -> 2.5
                                    }
                                }
                                val newIvlDays = if (ivl >= 0) ivl.toDouble() else (-ivl / 86400.0)
                                val prevIvlDays = if (lastIvl >= 0) lastIvl.toDouble() else (-lastIvl / 86400.0)
                                revLogsByCardId.getOrPut(cid) { mutableListOf() }.add(
                                    ImportedApkgRevLog(
                                        reviewedAtMs = revId,
                                        rating = rating,
                                        previousIntervalDays = prevIvlDays,
                                        newIntervalDays = newIvlDays,
                                        difficultyAfter = diffAfter,
                                        stabilityAfter = newIvlDays.coerceAtLeast(0.5)
                                    )
                                )
                            }
                        }
                    }
                }

                db.rawQuery(
                    "SELECT n.id, n.mid, n.flds, c.id, c.did, c.type, c.due, c.ivl, c.factor, c.reps, c.lapses, c.data FROM cards c INNER JOIN notes n ON n.id = c.nid ORDER BY c.id ASC",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val nid = cursor.getLong(0)
                        val mid = cursor.getLong(1)
                        val flds = cursor.getString(2).orEmpty()
                        val cid = cursor.getLong(3)
                        val did = cursor.getLong(4)
                        val cType = cursor.getInt(5)
                        val cDue = cursor.getLong(6)
                        val cIvl = cursor.getInt(7)
                        val cFactor = cursor.getInt(8)
                        val cReps = cursor.getInt(9)
                        val cLapses = cursor.getInt(10)
                        val cData = cursor.getString(11).orEmpty()

                        val deckPath = deckNames[did]?.takeIf { it.isNotBlank() } ?: "Imported Anki Deck"
                        if (!seenNotePerDeck.add(deckPath to nid)) continue

                        val parts = flds.split("\u001f")
                        val rawFront = parts.getOrNull(0).orEmpty()
                        val rawBack = parts.getOrNull(1).orEmpty()

                        val frontImgs = extractImgTags(rawFront).mapNotNull { originalNameToStoredFile[it] }
                        val backImgs = extractImgTags(rawBack).mapNotNull { originalNameToStoredFile[it] }

                        val frontText = htmlToRushText(rawFront).ifBlank { if (frontImgs.isNotEmpty()) "[Image]" else "" }
                        val isCloze = (mid in clozeModelIds) || ClozeParser.hasClozeSyntax(frontText)
                        val backText = htmlToRushText(rawBack).ifBlank {
                            when {
                                backImgs.isNotEmpty() -> "[Image]"
                                isCloze -> "Cloze deletion"
                                else -> ""
                            }
                        }

                        if (frontText.isNotBlank() && backText.isNotBlank()) {
                            val cardStatus = if (!includeProgress) {
                                CardStatus.NEW
                            } else when (cType) {
                                0 -> CardStatus.NEW
                                1, 3 -> if (cLapses > 0) CardStatus.RELEARNING else CardStatus.LEARNING
                                2 -> CardStatus.REVIEW
                                else -> CardStatus.NEW
                            }
                            val ivlDays = if (!includeProgress) 0.0 else if (cIvl >= 0) cIvl.toDouble() else (-cIvl / 86400.0)
                            val dueAtMs = if (!includeProgress || cardStatus == CardStatus.NEW) {
                                null
                            } else when (cType) {
                                1, 3 -> cDue * 1000L
                                2 -> (colCrtSec + cDue * 86_400L) * 1000L
                                else -> null
                            }
                            val cardRevLogs = if (includeProgress) revLogsByCardId[cid].orEmpty() else emptyList()
                            val fsrsData = if (includeProgress) parseCardDataFsrs(cData) else null
                            val fsrsDiff = if (!includeProgress) {
                                5.0
                            } else {
                                fsrsData?.first ?: if (cFactor >= 1300) {
                                    (10.0 - ((cFactor - 1300).coerceIn(0, 1700) / 1700.0) * 8.0).coerceIn(1.0, 10.0)
                                } else {
                                    cardRevLogs.lastOrNull()?.difficultyAfter ?: 5.0
                                }
                            }
                            val fsrsStability = if (!includeProgress || cardStatus == CardStatus.NEW) {
                                0.0
                            } else {
                                (fsrsData?.second ?: ivlDays).coerceAtLeast(0.5)
                            }
                            val resolvedRevCount = if (includeProgress) {
                                maxOf(cReps.coerceAtLeast(0), cardRevLogs.size)
                            } else 0
                            val resolvedLapses = if (includeProgress) {
                                maxOf(cLapses.coerceAtLeast(0), cardRevLogs.count { it.rating == ReviewRating.AGAIN })
                            } else 0
                            val resolvedCorrectCount = if (!includeProgress) {
                                0
                            } else if (cardRevLogs.isNotEmpty()) {
                                cardRevLogs.count { it.rating != ReviewRating.AGAIN }
                            } else {
                                (resolvedRevCount - resolvedLapses).coerceAtLeast(0)
                            }
                            val resolvedLastReviewedAt = if (includeProgress) cardRevLogs.lastOrNull()?.reviewedAtMs else null
                            val resolvedCramDiff = inferCramDifficulty(
                                includeProgress = includeProgress,
                                cardStatus = cardStatus,
                                intervalDays = ivlDays,
                                fsrsDifficulty = fsrsDiff,
                                reviewCount = resolvedRevCount,
                                lapses = resolvedLapses,
                                revLogs = cardRevLogs
                            )

                            cardsByDeckPath.getOrPut(deckPath) { mutableListOf() }.add(
                                ImportedApkgCard(
                                    front = frontText,
                                    back = backText,
                                    frontImageFiles = frontImgs,
                                    backImageFiles = backImgs,
                                    status = cardStatus,
                                    cramDifficulty = resolvedCramDiff,
                                    intervalDays = ivlDays,
                                    stability = fsrsStability,
                                    difficulty = fsrsDiff,
                                    dueAt = dueAtMs,
                                    reviewCount = resolvedRevCount,
                                    correctCount = resolvedCorrectCount,
                                    lapses = resolvedLapses,
                                    lastReviewedAt = resolvedLastReviewedAt,
                                    revLogs = cardRevLogs
                                )
                            )
                        }
                    }
                }
            } finally {
                db.close()
            }

            val categoryBundle = parseExtendedCategoryMetaJson(categoriesMetaJson)
            val notesEnvelope = parseNotesMetadataEnvelope(notesMetaJson)
            val attachmentMetaByName = notesEnvelope.attachments.associateBy {
                sanitizePortableAttachmentName(it.fileName) ?: it.fileName
            }

            val remappedAttachments = mutableMapOf<String, String>()
            var restoredAttachmentCount = 0
            var corruptedOrMissingAttachmentCount = 0

            if (noteAttachmentStorage != null && stagedNoteMediaFiles.isNotEmpty()) {
                stagedNoteMediaFiles.forEach { (safeName, stagedFile) ->
                    val meta = attachmentMetaByName[safeName]
                    val resolvedDisplayName = meta?.displayName?.takeIf { it.isNotBlank() } ?: safeName
                    val resolvedMimeType = meta?.mimeType?.takeIf { it.isNotBlank() }
                        ?: NoteAttachmentStorage.inferMimeTypeFromName(resolvedDisplayName)
                    if (!isSupportedImageAttachment(safeName, resolvedMimeType)) return@forEach
                    val expectedSha = meta?.sha256?.takeIf { it.isNotBlank() }
                    val savedAttachment = runCatching {
                        if (!stagedFile.exists() || stagedFile.length() == 0L) {
                            null
                        } else {
                            noteAttachmentStorage.saveValidatedAttachmentBytes(
                                bytes = stagedFile.readBytes(),
                                preferredFileName = safeName,
                                displayName = resolvedDisplayName,
                                mimeType = resolvedMimeType,
                                expectedSha256 = expectedSha
                            )
                        }
                    }.getOrNull()
                    if (savedAttachment != null) {
                        remappedAttachments[safeName] = savedAttachment.fileName
                        restoredAttachmentCount++
                    } else {
                        corruptedOrMissingAttachmentCount++
                    }
                }
            }

            val importedNotes = notesEnvelope.notes.map { rawNote ->
                val rawDoc = NoteRichCodec.decode(rawNote.contentJson)
                val normalizedDoc = remapImportedNoteDocument(rawDoc, remappedAttachments)
                if (noteAttachmentStorage != null) {
                    NoteRichCodec.flattenBlocks(normalizedDoc)
                        .filter { it.type == NoteBlockType.IMAGE || it.type == NoteBlockType.DOCUMENT }
                        .mapNotNull { it.attachmentFileName?.trim()?.takeIf { n -> n.isNotBlank() } }
                        .toSet()
                        .forEach { fileName ->
                            val localFile = noteAttachmentStorage.getFile(fileName)
                            if (!localFile.exists() || localFile.length() == 0L) {
                                corruptedOrMissingAttachmentCount++
                            }
                        }
                }
                val encodedJson = NoteRichCodec.encode(normalizedDoc)
                val cleanTitle = rawNote.title.trim().ifBlank { "Untitled Note" }
                rawNote.copy(
                    title = cleanTitle,
                    contentJson = encodedJson,
                    contentHash = rawNote.contentHash.ifBlank {
                        NoteRichCodec.computeContentHash(cleanTitle, normalizedDoc)
                    }
                )
            }

            // Preserve note-only decks (decks that have Deck Notes but 0 flashcards)
            importedNotes.forEach { note ->
                val path = note.deckPath.trim()
                if (path.isNotBlank() && !cardsByDeckPath.containsKey(path)) {
                    cardsByDeckPath[path] = mutableListOf()
                }
            }
            val noteDeckPaths = importedNotes.map { it.deckPath.trim() }.filter { it.isNotBlank() }.toSet()

            val importedDecks = cardsByDeckPath.entries
                .filter { it.value.isNotEmpty() || it.key in noteDeckPaths }
                .map { (fullPath, cards) ->
                    val segments = fullPath.split("::").map { it.trim() }.filter { it.isNotBlank() }
                    val mainTitle = if (segments.size >= 2) segments.first() else null
                    val leafTitle = segments.lastOrNull() ?: fullPath
                    ImportedApkgDeck(
                        fullPathName = fullPath,
                        mainDeckTitle = mainTitle,
                        title = leafTitle,
                        cards = cards,
                        pathSegments = if (segments.isNotEmpty()) segments else listOf(fullPath),
                        categoryName = categoryBundle.deckCategories[fullPath]
                    )
                }

            return ApkgPackageImportResult(
                decks = importedDecks,
                categoryMetadata = categoryBundle,
                notes = importedNotes,
                restoredAttachmentCount = restoredAttachmentCount,
                missingAttachmentCount = corruptedOrMissingAttachmentCount
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun extractNamedMediaToStorage(
        inputStream: InputStream,
        imageStorage: CardImageStorage?,
        cacheDir: File,
        noteAttachmentStorage: NoteAttachmentStorage? = null
    ): Int {
        val tempDir = File(cacheDir, "rush_apkg_media_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var mediaRawFile: File? = null
            var notesMetaJson: String? = null
            val numberedMedia = mutableMapOf<String, File>()
            val stagedNoteMedia = linkedMapOf<String, File>()
            val stagedNoteDir = File(tempDir, "staged_notes_media").apply { mkdirs() }
            var restored = 0
            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (name == "media") {
                        val out = File(tempDir, "media_raw")
                        out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                        mediaRawFile = out
                    } else if (name == "rush_notes_meta.json") {
                        notesMetaJson = zis.readBytes().toString(Charsets.UTF_8)
                    } else if (name.isNotEmpty() && name.all { it.isDigit() }) {
                        val out = File(tempDir, "m_$name")
                        out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                        numberedMedia[name] = out
                    } else if (name.startsWith("rush_notes_media/") && noteAttachmentStorage != null) {
                        val safeName = sanitizePortableAttachmentName(name.removePrefix("rush_notes_media/"))
                        if (safeName != null) {
                            val staged = File(stagedNoteDir, safeName)
                            staged.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            stagedNoteMedia[safeName] = staged
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            if (imageStorage != null) {
                val map = mediaRawFile?.let { parseMediaMap(it, tempDir) } ?: emptyMap()
                map.forEach { (idxKey, origName) ->
                    val rawSrc = numberedMedia[idxKey] ?: return@forEach
                    if (origName.isBlank() || origName.contains("..") || origName.contains("/") || origName.contains("\\")) {
                        return@forEach
                    }
                    val dest = imageStorage.getFile(origName)
                    if (!dest.exists() || dest.length() == 0L) {
                        val actualSrc = decompressZstdIfNeeded(rawSrc, tempDir)
                        actualSrc.copyTo(dest, overwrite = true)
                        restored++
                    }
                }
            }
            if (noteAttachmentStorage != null && stagedNoteMedia.isNotEmpty()) {
                val envelope = parseNotesMetadataEnvelope(notesMetaJson)
                val metaByName = envelope.attachments.associateBy {
                    sanitizePortableAttachmentName(it.fileName) ?: it.fileName
                }
                stagedNoteMedia.forEach { (safeName, stagedFile) ->
                    if (!stagedFile.exists() || stagedFile.length() == 0L) return@forEach
                    val meta = metaByName[safeName]
                    val expectedSha = meta?.sha256?.takeIf { it.isNotBlank() }
                    val resolvedDisplayName = meta?.displayName?.takeIf { it.isNotBlank() } ?: safeName
                    val resolvedMimeType = meta?.mimeType?.takeIf { it.isNotBlank() }
                        ?: NoteAttachmentStorage.inferMimeTypeFromName(resolvedDisplayName)
                    if (!isSupportedImageAttachment(safeName, resolvedMimeType)) return@forEach
                    val existingDest = noteAttachmentStorage.getFile(safeName)
                    if (existingDest.exists() && existingDest.length() > 0L) {
                        // Already present on disk; verify checksum if available
                        val existingValid = expectedSha == null ||
                            runCatching { sha256Hex(existingDest.readBytes()).equals(expectedSha, ignoreCase = true) }
                                .getOrDefault(false)
                        if (existingValid) return@forEach
                    }
                    val saved = runCatching {
                        noteAttachmentStorage.saveValidatedAttachmentBytes(
                            bytes = stagedFile.readBytes(),
                            preferredFileName = safeName,
                            displayName = resolvedDisplayName,
                            mimeType = resolvedMimeType,
                            expectedSha256 = expectedSha
                        )
                    }.getOrNull()
                    if (saved != null) restored++
                }
            }
            return restored
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun inspectApkgArchive(
        inputStream: InputStream,
        cacheDir: File
    ): ApkgArchiveInspection {
        val tempDir = File(cacheDir, "rush_apkg_inspect_${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var db2File: File? = null
            var db21File: File? = null
            var db21bFile: File? = null
            var embeddedMetaJson: String? = null
            var categoriesMetaJson: String? = null
            var notesMetaJson: String? = null
            var packagedNoteMediaCount = 0

            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    when {
                        entry.name == "collection.anki21b" -> {
                            val compressed = File(tempDir, "collection.anki21b.zst")
                            compressed.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            val decompressed = File(tempDir, "collection.anki21b.sqlite")
                            decompressZstdToFile(compressed, decompressed)
                            compressed.delete()
                            db21bFile = decompressed
                        }
                        entry.name == "collection.anki21" -> {
                            val out = File(tempDir, "collection.anki21")
                            out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            db21File = out
                        }
                        entry.name == "collection.anki2" -> {
                            val out = File(tempDir, "collection.anki2")
                            out.outputStream().use { zis.copyTo(it, bufferSize = 65_536) }
                            db2File = out
                        }
                        entry.name == "rush_categories_meta.json" -> {
                            categoriesMetaJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        entry.name == "rush_notes_meta.json" -> {
                            notesMetaJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        entry.name == "rush_sync_meta.json" -> {
                            embeddedMetaJson = zis.readBytes().toString(Charsets.UTF_8)
                        }
                        entry.name.startsWith("rush_notes_media/") -> {
                            val safeName = sanitizePortableAttachmentName(entry.name.removePrefix("rush_notes_media/"))
                            if (safeName != null && isSupportedImageAttachment(safeName, NoteAttachmentStorage.inferMimeTypeFromName(safeName))) {
                                packagedNoteMediaCount++
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val chosenDb = listOfNotNull(db21bFile, db21File, db2File)
                .firstOrNull { it.exists() && it.length() > 16_384L }
                ?: db21bFile?.takeIf { it.exists() && it.length() > 0L }
                ?: db21File?.takeIf { it.exists() && it.length() > 0L }
                ?: db2File?.takeIf { it.exists() && it.length() > 0L }
                ?: throw IllegalArgumentException("Invalid .apkg package: missing Anki collection database.")

            var deckCount = 0
            var cardCount = 0
            var revLogCount = 0
            var colCrtMs = 0L

            val db = SQLiteDatabase.openDatabase(chosenDb.path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                runCatching {
                    db.rawQuery("SELECT crt, decks FROM col LIMIT 1", null).use { c ->
                        if (c.moveToFirst()) {
                            colCrtMs = c.getLong(0) * 1000L
                            val decksStr = c.getString(1).orEmpty()
                            if (decksStr.isNotBlank()) {
                                val obj = json.parseToJsonElement(decksStr).jsonObject
                                deckCount = obj.keys.count { it != "1" }
                            }
                        }
                    }
                }
                if (deckCount == 0) {
                    runCatching {
                        db.rawQuery("SELECT COUNT(*) FROM decks WHERE id != 1", null).use { c ->
                            if (c.moveToFirst()) deckCount = c.getInt(0)
                        }
                    }
                }
                deckCount = deckCount.coerceAtLeast(1)
                db.rawQuery("SELECT COUNT(*) FROM notes", null).use { c ->
                    if (c.moveToFirst()) cardCount = c.getInt(0)
                }
                runCatching {
                    db.rawQuery("SELECT COUNT(*) FROM revlog", null).use { c ->
                        if (c.moveToFirst()) revLogCount = c.getInt(0)
                    }
                }
            } finally {
                db.close()
            }

            val parsedCats = parseExtendedCategoryMetaJson(categoriesMetaJson)
            val parsedEnvelope = parseNotesMetadataEnvelope(notesMetaJson)
            return ApkgArchiveInspection(
                deckCount = deckCount,
                cardCount = cardCount,
                reviewLogCount = revLogCount,
                collectionCreatedAtMs = colCrtMs,
                embeddedRushMetaJson = embeddedMetaJson,
                hasCategorizationMetadata = parsedCats.hasCategorization,
                categorizedDeckCount = parsedCats.deckCategories.size,
                categorizedCardCount = parsedCats.cardCategories.size,
                noteCount = parsedEnvelope.notes.size,
                noteAttachmentCount = maxOf(packagedNoteMediaCount, parsedEnvelope.attachments.size)
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    companion object {
        private val ZSTD_MAGIC = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte())
        private val companionJson = RushJson.ignoreUnknown

        /**
         * Parses Anki FSRS `cards.data` JSON (`{"d": difficulty, "s": stability, ...}`).
         * Returns Pair(difficulty, stability) if either field is present, or null otherwise.
         */
        fun parseCardDataFsrs(rawData: String): Pair<Double, Double?>? {
            if (rawData.isBlank() || !rawData.trimStart().startsWith("{")) return null
            return runCatching {
                val obj = companionJson.parseToJsonElement(rawData).jsonObject
                val d = obj["d"]?.jsonPrimitive?.content?.toDoubleOrNull()?.coerceIn(1.0, 10.0)
                val s = obj["s"]?.jsonPrimitive?.content?.toDoubleOrNull()?.coerceAtLeast(0.0)
                if (d != null) d to s else null
            }.getOrNull()
        }

        /**
         * Maps Anki review history (`revlog`) and scheduling state to RUSH's `CramDifficulty`
         * so CRAM preserves Easy/Hard/Good/Again classifications from imported `.apkg` files.
         */
        fun inferCramDifficulty(
            includeProgress: Boolean,
            cardStatus: CardStatus,
            intervalDays: Double,
            fsrsDifficulty: Double,
            reviewCount: Int,
            lapses: Int,
            revLogs: List<ImportedApkgRevLog>
        ): CramDifficulty {
            if (!includeProgress) return CramDifficulty.NONE
            val latestRating = revLogs.lastOrNull()?.rating
            if (latestRating != null) {
                return when (latestRating) {
                    ReviewRating.EASY -> CramDifficulty.EASY
                    ReviewRating.AGAIN -> CramDifficulty.DIFFICULT
                    ReviewRating.HARD -> if (lapses >= 2 || cardStatus == CardStatus.RELEARNING) {
                        CramDifficulty.DIFFICULT
                    } else {
                        CramDifficulty.MODERATE
                    }
                    ReviewRating.GOOD -> CramDifficulty.MODERATE
                }
            }
            if (cardStatus == CardStatus.NEW && reviewCount == 0) return CramDifficulty.NONE
            return when {
                cardStatus == CardStatus.RELEARNING || lapses >= 2 || fsrsDifficulty >= 6.5 -> CramDifficulty.DIFFICULT
                cardStatus == CardStatus.REVIEW && lapses == 0 && (fsrsDifficulty <= 4.5 || intervalDays >= 7.0) -> CramDifficulty.EASY
                else -> CramDifficulty.MODERATE
            }
        }

        fun isZstdCompressed(file: File): Boolean {
            if (!file.exists() || file.length() < 4L) return false
            val header = ByteArray(4)
            file.inputStream().use { fis ->
                val read = fis.read(header)
                if (read < 4) return false
            }
            return header.contentEquals(ZSTD_MAGIC)
        }

        fun decompressZstdToFile(src: File, dest: File) {
            ZstdInputStream(src.inputStream().buffered(65_536)).use { zis ->
                dest.outputStream().buffered(65_536).use { fos ->
                    zis.copyTo(fos, bufferSize = 65_536)
                }
            }
        }

        fun decompressZstdIfNeeded(file: File, tempDir: File): File {
            if (!isZstdCompressed(file)) return file
            val out = File(tempDir, "${file.name}.unzst")
            decompressZstdToFile(file, out)
            return out
        }

        fun parseMediaMap(mediaRawFile: File, tempDir: File): Map<String, String> {
            val actual = decompressZstdIfNeeded(mediaRawFile, tempDir)
            if (!actual.exists() || actual.length() == 0L) return emptyMap()
            val bytes = actual.readBytes()
            val trimmedStart = bytes.firstOrNull { !it.toInt().toChar().isWhitespace() }?.toInt()?.toChar()
            if (trimmedStart == '{') {
                return runCatching {
                    val text = bytes.toString(Charsets.UTF_8)
                    RushJson.ignoreUnknown
                        .parseToJsonElement(text)
                        .jsonObject
                        .mapValues { it.value.jsonPrimitive.content }
                }.getOrDefault(emptyMap())
            }
            return parseProtobufMediaEntries(bytes)
        }

        fun parseProtobufMediaEntries(bytes: ByteArray): Map<String, String> {
            val result = linkedMapOf<String, String>()
            var pos = 0
            var index = 0
            while (pos < bytes.size) {
                val (tag, nextPos) = readVarint(bytes, pos) ?: break
                pos = nextPos
                val fieldNum = (tag ushr 3).toInt()
                val wireType = (tag and 0x7L).toInt()
                if (fieldNum == 1 && wireType == 2) {
                    val (len, bodyStart) = readVarint(bytes, pos) ?: break
                    val bodyEnd = (bodyStart + len.toInt()).coerceAtMost(bytes.size)
                    val entryName = parseProtobufMediaEntryName(bytes, bodyStart, bodyEnd)
                    if (entryName != null) {
                        result[index.toString()] = entryName
                    }
                    index++
                    pos = bodyEnd
                } else {
                    pos = skipProtobufField(bytes, pos, wireType) ?: break
                }
            }
            return result
        }

        private fun parseProtobufMediaEntryName(bytes: ByteArray, start: Int, end: Int): String? {
            var pos = start
            while (pos < end) {
                val (tag, nextPos) = readVarint(bytes, pos) ?: return null
                pos = nextPos
                val fieldNum = (tag ushr 3).toInt()
                val wireType = (tag and 0x7L).toInt()
                if (fieldNum == 1 && wireType == 2) {
                    val (len, strStart) = readVarint(bytes, pos) ?: return null
                    val strEnd = (strStart + len.toInt()).coerceAtMost(end)
                    return String(bytes, strStart, strEnd - strStart, Charsets.UTF_8)
                } else {
                    pos = skipProtobufField(bytes, pos, wireType, end) ?: return null
                }
            }
            return null
        }

        private fun readVarint(bytes: ByteArray, start: Int): Pair<Long, Int>? {
            var pos = start
            var value = 0L
            var shift = 0
            while (pos < bytes.size && shift < 64) {
                val b = bytes[pos++].toInt() and 0xFF
                value = value or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return value to pos
                shift += 7
            }
            return null
        }

        private fun skipProtobufField(bytes: ByteArray, start: Int, wireType: Int, limit: Int = bytes.size): Int? {
            return when (wireType) {
                0 -> readVarint(bytes, start)?.second
                1 -> (start + 8).takeIf { it <= limit }
                2 -> {
                    val (len, bodyStart) = readVarint(bytes, start) ?: return null
                    (bodyStart + len.toInt()).takeIf { it <= limit }
                }
                5 -> (start + 4).takeIf { it <= limit }
                else -> null
            }
        }
    }

    private fun createAnkiSchema(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE col (
                id integer primary key, crt integer not null, mod integer not null,
                scm integer not null, ver integer not null, dty integer not null,
                usn integer not null, ls integer not null, conf text not null,
                models text not null, decks text not null, dconf text not null, tags text not null
            )"""
        )
        db.execSQL(
            """CREATE TABLE notes (
                id integer primary key, guid text not null, mid integer not null,
                mod integer not null, usn integer not null, tags text not null,
                flds text not null, sfld integer not null, csum integer not null,
                flags integer not null, data text not null
            )"""
        )
        db.execSQL(
            """CREATE TABLE cards (
                id integer primary key, nid integer not null, did integer not null,
                ord integer not null, mod integer not null, usn integer not null,
                type integer not null, queue integer not null, due integer not null,
                ivl integer not null, factor integer not null, reps integer not null,
                lapses integer not null, left integer not null, odue integer not null,
                odid integer not null, flags integer not null, data text not null
            )"""
        )
        db.execSQL(
            """CREATE TABLE revlog (
                id integer primary key, cid integer not null, usn integer not null,
                ease integer not null, ivl integer not null, lastIvl integer not null,
                factor integer not null, time integer not null, type integer not null
            )"""
        )
        db.execSQL("CREATE TABLE graves (usn integer not null, oid integer not null, type integer not null)")
        db.execSQL("CREATE INDEX ix_notes_usn ON notes (usn)")
        db.execSQL("CREATE INDEX ix_cards_usn ON cards (usn)")
        db.execSQL("CREATE INDEX ix_revlog_usn ON revlog (usn)")
        db.execSQL("CREATE INDEX ix_cards_nid ON cards (nid)")
        db.execSQL("CREATE INDEX ix_cards_sched ON cards (did, queue, due)")
        db.execSQL("CREATE INDEX ix_revlog_cid ON revlog (cid)")
        db.execSQL("CREATE INDEX ix_notes_csum ON notes (csum)")
    }

    private fun buildDeckJson(did: Long, name: String, desc: String, modSec: Long): JsonObject {
        return buildJsonObject {
            put("id", did)
            put("name", name)
            put("desc", desc)
            put("mod", modSec)
            put("usn", -1)
            put("lrnToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("revToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("newToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("timeToday", buildJsonArray { add(JsonPrimitive(0)); add(JsonPrimitive(0)) })
            put("collapsed", false)
            put("browserCollapsed", false)
            put("dyn", 0)
            put("extendNew", 10)
            put("extendRev", 50)
            put("conf", 1)
        }
    }

    private fun buildModelsJson(modelId: Long, clozeModelId: Long, modSec: Long): JsonObject {
        val model = buildJsonObject {
            put("id", modelId)
            put("name", "RUSH Basic")
            put("type", 0)
            put("mod", modSec)
            put("usn", -1)
            put("sortf", 0)
            put("did", 1L)
            put("css", ".card { font-family: arial; font-size: 20px; text-align: center; color: black; background-color: white; }")
            put("flds", buildJsonArray {
                add(buildJsonObject { put("name", "Front"); put("ord", 0); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20) })
                add(buildJsonObject { put("name", "Back"); put("ord", 1); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20) })
            })
            put("tmpls", buildJsonArray {
                add(buildJsonObject {
                    put("name", "Card 1")
                    put("ord", 0)
                    put("qfmt", "{{Front}}")
                    put("afmt", "{{FrontSide}}\n\n<hr id=answer>\n\n{{Back}}")
                    put("bqfmt", "")
                    put("bafmt", "")
                    put("did", null as String?)
                })
            })
            put("tags", buildJsonArray {})
            put("vers", buildJsonArray {})
            put("req", buildJsonArray {
                add(buildJsonArray {
                    add(JsonPrimitive(0))
                    add(JsonPrimitive("all"))
                    add(buildJsonArray { add(JsonPrimitive(0)) })
                })
            })
        }
        val clozeModel = buildJsonObject {
            put("id", clozeModelId)
            put("name", "RUSH Cloze")
            put("type", 1)
            put("mod", modSec)
            put("usn", -1)
            put("sortf", 0)
            put("did", 1L)
            put("css", ".card { font-family: arial; font-size: 20px; text-align: center; color: black; background-color: white; } .cloze { font-weight: bold; color: #1E88E5; }")
            put("flds", buildJsonArray {
                add(buildJsonObject { put("name", "Text"); put("ord", 0); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20) })
                add(buildJsonObject { put("name", "Back Extra"); put("ord", 1); put("sticky", false); put("rtl", false); put("font", "Arial"); put("size", 20) })
            })
            put("tmpls", buildJsonArray {
                add(buildJsonObject {
                    put("name", "Cloze")
                    put("ord", 0)
                    put("qfmt", "{{cloze:Text}}")
                    put("afmt", "{{cloze:Text}}<br><br>{{Back Extra}}")
                    put("bqfmt", "")
                    put("bafmt", "")
                    put("did", null as String?)
                })
            })
            put("tags", buildJsonArray {})
            put("vers", buildJsonArray {})
            put("req", buildJsonArray {})
        }
        return buildJsonObject {
            put(modelId.toString(), model)
            put(clozeModelId.toString(), clozeModel)
        }
    }

    private fun buildConfJson(): JsonObject = buildJsonObject {
        put("nextPos", 1)
        put("estTimes", true)
        put("activeDecks", buildJsonArray { add(JsonPrimitive(1)) })
        put("sortType", "noteFld")
        put("timeLim", 0)
        put("sortBackwards", false)
        put("addToCur", true)
        put("curDeck", 1)
        put("newBury", true)
        put("newSpread", 0)
        put("dueCounts", true)
        put("curModel", "1700000000001")
        put("collapseTime", 1200)
    }

    private fun buildDconfJson(modSec: Long): JsonObject {
        val dconf1 = buildJsonObject {
            put("id", 1)
            put("name", "Default")
            put("mod", modSec)
            put("usn", 0)
            put("maxTaken", 60)
            put("autoplay", true)
            put("timer", 0)
            put("replayq", true)
            put("new", buildJsonObject {
                put("bury", true)
                put("delays", buildJsonArray { add(JsonPrimitive(1)); add(JsonPrimitive(10)) })
                put("initialFactor", 2500)
                put("ints", buildJsonArray { add(JsonPrimitive(1)); add(JsonPrimitive(4)); add(JsonPrimitive(7)) })
                put("order", 1)
                put("perDay", 20)
            })
            put("rev", buildJsonObject {
                put("bury", true)
                put("ease4", 1.3)
                put("fuzz", 0.05)
                put("ivlFct", 1.0)
                put("maxIvl", 36500)
                put("minSpace", 1)
                put("perDay", 200)
            })
            put("lapse", buildJsonObject {
                put("delays", buildJsonArray { add(JsonPrimitive(10)) })
                put("leechAction", 0)
                put("leechFails", 8)
                put("minInt", 1)
                put("mult", 0.0)
            })
        }
        return buildJsonObject { put("1", dconf1) }
    }

    fun buildAnkiFieldHtml(rawText: String, images: List<CardImageEntity>): String {
        val escaped = rawText
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "<b>$1</b>")
            .replace(Regex("\\*(.+?)\\*"), "<i>$1</i>")
            .replace(Regex("__(.+?)__"), "<u>$1</u>")
            .replace(Regex("`(.+?)`"), "<code>$1</code>")
            .replace("\n", "<br>")

        if (images.isEmpty()) return escaped
        val imgTags = images.joinToString("") { "<br><img src=\"${it.fileName}\">" }
        return "$escaped$imgTags"
    }

    private fun extractImgTags(html: String): List<String> {
        return Regex("""<img[^>]*src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf { s -> s.isNotBlank() } }
            .toList()
    }

    fun htmlToRushText(html: String): String {
        return html
            .replace(Regex("""\[sound:[^\]]+\]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</div>|</p>|</li>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<(b|strong)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "**$2**")
            .replace(Regex("""<(i|em)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "*$2*")
            .replace(Regex("""<u>(.*?)</u>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "__$1__")
            .replace(Regex("""<code>(.*?)</code>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "`$1`")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun stripFormattingForSortField(text: String): String {
        return text
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
            .replace(Regex("\\*(.+?)\\*"), "$1")
            .replace(Regex("__(.+?)__"), "$1")
            .replace(Regex("`(.+?)`"), "$1")
            .trim()
    }

    private fun fieldChecksum(plain: String): Long {
        val digest = MessageDigest.getInstance("SHA-1").digest(plain.toByteArray(Charsets.UTF_8))
        val hex8 = digest.take(4).joinToString("") { "%02x".format(it) }
        return hex8.toLong(16)
    }

    internal fun buildCategoryMetaJson(
        decks: List<DeckEntity>,
        categoryNamesByDeckId: Map<String, String>
    ): String? = buildCategoryMetaJson(
        decks = decks,
        cardsByDeck = emptyMap(),
        categoryNamesByDeckId = categoryNamesByDeckId,
        cardsCategoryNamesByCardId = emptyMap(),
        categoryDefinitions = emptyList()
    )

    internal fun buildCategoryMetaJson(
        decks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>,
        categoryNamesByDeckId: Map<String, String>,
        cardsCategoryNamesByCardId: Map<String, String>,
        categoryDefinitions: List<CategoryEntity>
    ): String? {
        val deckPathById = decks.associate { deck ->
            val crumbs = DeckOrganizer.buildBreadcrumbs(deck.id, decks)
            val fullAnkiName = if (crumbs.isNotEmpty()) crumbs.joinToString("::") { it.title } else deck.title
            deck.id to fullAnkiName
        }

        val deckEntries = decks.mapNotNull { deck ->
            val catName = categoryNamesByDeckId[deck.id]
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                ?: return@mapNotNull null
            val path = deckPathById[deck.id] ?: deck.title
            path to catName
        }

        val cardEntries = buildList {
            decks.forEach { deck ->
                val deckPath = deckPathById[deck.id] ?: deck.title
                cardsByDeck[deck.id].orEmpty().forEach { card ->
                    val catName = cardsCategoryNamesByCardId[card.id]
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                        ?: return@forEach
                    add(
                        ApkgCardCategoryEntry(
                            deckPath = deckPath,
                            front = card.front,
                            back = card.back,
                            categoryName = catName
                        )
                    )
                }
            }
        }

        val activeCatsById = categoryDefinitions.filter { it.deletedAt == null }.associateBy { it.id }
        val referencedCatIds = (
            decks.mapNotNull { it.categoryId } +
                decks.flatMap { d -> cardsByDeck[d.id].orEmpty().mapNotNull { it.categoryId } }
            ).toMutableSet()
        // Include parent categories so category hierarchy stays intact
        val queue = ArrayDeque(referencedCatIds)
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            val parentId = activeCatsById[id]?.parentCategoryId
            if (parentId != null && referencedCatIds.add(parentId)) {
                queue.add(parentId)
            }
        }
        val referencedCatNamesLower = (
            deckEntries.map { it.second.trim().lowercase() } +
                cardEntries.map { it.categoryName.trim().lowercase() }
            ).toSet()
        val exportedDefs = categoryDefinitions
            .filter { it.deletedAt == null && it.name.isNotBlank() }
            .filter { cat ->
                when {
                    referencedCatIds.isNotEmpty() -> cat.id in referencedCatIds || cat.name.trim().lowercase() in referencedCatNamesLower
                    referencedCatNamesLower.isNotEmpty() -> cat.name.trim().lowercase() in referencedCatNamesLower
                    else -> false
                }
            }
            .map { cat ->
                ApkgCategoryDefinition(
                    name = cat.name.trim(),
                    description = cat.description,
                    colorHex = cat.colorHex,
                    parentName = cat.parentCategoryId?.let { activeCatsById[it]?.name?.trim() }
                )
            }
            .distinctBy { it.name.lowercase() }

        if (deckEntries.isEmpty() && cardEntries.isEmpty() && exportedDefs.isEmpty()) return null

        return buildJsonObject {
            put("decks", buildJsonObject {
                deckEntries.forEach { (path, catName) -> put(path, catName) }
            })
            if (exportedDefs.isNotEmpty()) {
                put("categories", json.parseToJsonElement(json.encodeToString(exportedDefs)))
            }
            if (cardEntries.isNotEmpty()) {
                put("cards", json.parseToJsonElement(json.encodeToString(cardEntries)))
            }
        }.toString()
    }

    internal fun parseCategoryMetaJson(rawJson: String?): Map<String, String> {
        return parseExtendedCategoryMetaJson(rawJson).deckCategories
    }

    internal fun parseExtendedCategoryMetaJson(rawJson: String?): ApkgCategoryMetadataBundle {
        if (rawJson.isNullOrBlank()) return ApkgCategoryMetadataBundle()
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val deckMap = buildMap {
                root["decks"]?.jsonObject?.forEach { (deckPath, value) ->
                    val cat = (value as? JsonPrimitive)?.content
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                    if (cat != null) put(deckPath, cat)
                }
            }
            val cats = root["categories"]?.let { el ->
                runCatching { json.decodeFromString<List<ApkgCategoryDefinition>>(el.toString()) }.getOrDefault(emptyList())
            }.orEmpty().filter { it.name.isNotBlank() && !it.name.equals("Uncategorized", ignoreCase = true) }

            val cards = root["cards"]?.let { el ->
                runCatching { json.decodeFromString<List<ApkgCardCategoryEntry>>(el.toString()) }.getOrDefault(emptyList())
            }.orEmpty().filter { it.categoryName.isNotBlank() && !it.categoryName.equals("Uncategorized", ignoreCase = true) }

            ApkgCategoryMetadataBundle(
                categories = cats,
                deckCategories = deckMap,
                cardCategories = cards
            )
        }.getOrDefault(ApkgCategoryMetadataBundle())
    }

    internal fun buildNotesMetaJson(
        notes: List<DeckNoteEntity>,
        deckPathById: Map<String, String>,
        attachments: List<ApkgNoteAttachmentMeta> = emptyList(),
    ): String? {
        val records = notes.mapNotNull { note ->
            val path = deckPathById[note.deckId] ?: return@mapNotNull null
            val portableNote = sanitizeNoteEntityForPortableExport(note)
            ImportedApkgDeckNote(
                id = portableNote.id,
                deckPath = path,
                title = portableNote.title,
                contentJson = portableNote.contentJson,
                contentHash = portableNote.contentHash.ifBlank {
                    NoteRichCodec.computeContentHash(portableNote.title, NoteRichCodec.decode(portableNote.contentJson))
                },
                sortOrder = portableNote.sortOrder,
                createdAt = portableNote.createdAt,
                updatedAt = portableNote.updatedAt
            )
        }
        if (records.isEmpty()) return null
        val envelope = ApkgNotesMetadataEnvelope(
            formatVersion = ApkgNotesMetadataEnvelope.CURRENT_NOTES_META_VERSION,
            notes = records,
            attachments = attachments
        )
        return json.encodeToString(envelope)
    }

    internal fun parseNotesMetadataEnvelope(rawJson: String?): ApkgNotesMetadataEnvelope {
        if (rawJson.isNullOrBlank()) return ApkgNotesMetadataEnvelope()
        return runCatching {
            val element = json.parseToJsonElement(rawJson)
            when (element) {
                is JsonObject -> json.decodeFromString<ApkgNotesMetadataEnvelope>(rawJson)
                is JsonArray -> {
                    // Backward compatibility with legacy v1 rush_notes_meta.json array format
                    val legacyNotes = json.decodeFromString<List<ImportedApkgDeckNote>>(rawJson)
                    ApkgNotesMetadataEnvelope(
                        formatVersion = 1,
                        notes = legacyNotes,
                        attachments = emptyList()
                    )
                }
                else -> ApkgNotesMetadataEnvelope()
            }
        }.getOrDefault(ApkgNotesMetadataEnvelope())
    }

    internal fun parseNotesMetaJson(rawJson: String?): List<ImportedApkgDeckNote> {
        return parseNotesMetadataEnvelope(rawJson).notes
    }

    internal fun sanitizeNoteEntityForPortableExport(
        note: DeckNoteEntity
    ): DeckNoteEntity {
        val doc = NoteRichCodec.decode(note.contentJson)
        val remappedDoc = remapImportedNoteDocument(doc, emptyMap())
        val encoded = NoteRichCodec.encode(remappedDoc)
        return note.copy(
            contentJson = encoded,
            contentHash = note.contentHash.ifBlank {
                NoteRichCodec.computeContentHash(note.title, remappedDoc)
            }
        )
    }

    private fun remapImportedNoteDocument(
        doc: NoteRichDocument,
        remappedAttachments: Map<String, String>
    ): NoteRichDocument {
        val updatedBlocks = doc.blocks.map { block ->
            if (block.type == NoteBlockType.DOCUMENT && block.text.trim().let {
                    it.startsWith("{") && it.contains("\"blocks\"")
                }
            ) {
                val embedded = runCatching { NoteRichCodec.decode(block.text) }.getOrNull()
                if (embedded != null) {
                    return@map block.copy(text = NoteRichCodec.encode(remapImportedNoteDocument(embedded, remappedAttachments)))
                }
            }
            val rawName = block.attachmentFileName?.trim()?.takeIf { it.isNotBlank() } ?: return@map block
            val bareName = sanitizePortableAttachmentName(rawName) ?: return@map block.copy(attachmentFileName = null)
            val resolvedName = remappedAttachments[bareName] ?: bareName
            block.copy(attachmentFileName = resolvedName)
        }
        return doc.copy(blocks = updatedBlocks.ifEmpty { NoteRichCodec.emptyDocument().blocks })
    }

    private fun isSupportedImageAttachment(fileName: String, mimeType: String): Boolean {
        if (mimeType.startsWith("image/", ignoreCase = true)) return true
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext in setOf("webp", "png", "jpg", "jpeg", "gif", "bmp")) return true
        return ext in setOf("pdf", "doc", "docx") && mimeType.lowercase() in setOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    }

    private fun sanitizePortableAttachmentName(raw: String): String? {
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
}

private data class ApkgCardSched(
    val type: Int,
    val queue: Int,
    val due: Long,
    val ivl: Int,
    val factor: Int,
    val reps: Int,
    val lapses: Int
)
