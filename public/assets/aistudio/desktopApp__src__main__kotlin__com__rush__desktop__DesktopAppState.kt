package com.rush.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.data.drive.GoogleDriveLinkParser
import com.rush.flashcards.data.export.DeckExporter
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.ReviewType
import com.rush.flashcards.domain.CrossPlatformSyncEngine
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.SchedulingSettings
import com.rush.flashcards.domain.SyncAction
import com.rush.flashcards.domain.SyncDeviceMeta
import com.rush.flashcards.domain.SyncDevicePlatform
import com.rush.flashcards.domain.SyncManifest
import com.rush.flashcards.domain.SyncPlan
import com.rush.flashcards.domain.SyncRecordIndexEntry
import com.rush.flashcards.domain.SyncResolutionChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class DesktopNavItem(val label: String) {
    HOME("Home"),
    DECKS("Decks"),
    NOTES("Notes"),
    STATS("Statistics"),
    SETTINGS("Settings")
}

enum class DesktopStudyMode(val label: String) {
    RECALL("Recall (FSRS-6)"),
    CRAM("Cram")
}

data class DesktopStudySession(
    val deckId: String,
    val deckTitle: String,
    val mode: DesktopStudyMode,
    val queue: List<CardEntity>,
    val currentIndex: Int = 0,
    val isAnswerShown: Boolean = false,
    val reviewedCount: Int = 0
) {
    val currentCard: CardEntity? get() = queue.getOrNull(currentIndex)
    val isFinished: Boolean get() = currentIndex >= queue.size
}

data class DesktopSyncConflict(
    val plan: SyncPlan,
    val localPayload: ApkjPayload,
    val remotePayload: ApkjPayload,
    val baseIndex: Map<String, SyncRecordIndexEntry>,
    val remoteManifest: SyncManifest?,
    val remoteFileId: String
)

class DesktopAppState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val syncMutex = Mutex()
    private val driveClient = DesktopDriveClient()
    private val oauthHelper = DesktopOAuthHelper()
    private val exporter = DeckExporter()
    private var autoSyncJob: Job? = null

    var prefs by mutableStateOf(DesktopPrefsStore.load())
        private set
    var payload by mutableStateOf(DesktopStore.loadPayload())
        private set
    var navItem by mutableStateOf(DesktopNavItem.HOME)
    var selectedDeckId by mutableStateOf<String?>(null)
    var selectedCardId by mutableStateOf<String?>(null)
    var selectedNoteId by mutableStateOf<String?>(null)
    var searchQuery by mutableStateOf("")
    var studySession by mutableStateOf<DesktopStudySession?>(null)

    var isSyncing by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
    var syncStatusLabel by mutableStateOf("Saved locally")
        private set
    var availableDriveBackups by mutableStateOf<List<DesktopDriveFile>>(emptyList())
        private set
    var pendingSyncConflict by mutableStateOf<DesktopSyncConflict?>(null)
        private set

    // Card study timer (configured on-card, NOT in settings, matching Android RUSH).
    var timerSecondsLimit by mutableStateOf(30)
    var timerRemainingSeconds by mutableStateOf(30)
    var isTimerRunning by mutableStateOf(false)
    var isTimerExpired by mutableStateOf(false)

    val currentTheme: DesktopThemeId
        get() = DesktopThemeId.entries.firstOrNull { it.name == prefs.themeId } ?: DesktopThemeId.BLACK_GLOSSY

    val activeCategories: List<CategoryEntity>
        get() = payload.categories.filter { it.deletedAt == null }.sortedBy { it.name.lowercase() }

    val activeDecks: List<DeckEntity>
        get() = payload.decks.filter { it.deletedAt == null }.sortedWith(
            compareByDescending<DeckEntity> { it.isPinned }.thenBy { it.title.lowercase() }
        )

    fun cardsForDeck(deckId: String): List<CardEntity> =
        payload.cards.filter { it.deckId == deckId && it.deletedAt == null }.sortedBy { it.sortOrder }

    fun dueCountForDeck(deckId: String, nowMs: Long = System.currentTimeMillis()): Int =
        cardsForDeck(deckId).count { it.status == CardStatus.NEW || (it.dueAt ?: 0L) <= nowMs }

    fun notesForDeck(deckId: String?): List<DeckNoteEntity> =
        payload.deckNotes
            .filter { it.deletedAt == null && (deckId == null || it.deckId == deckId) }
            .sortedByDescending { it.updatedAt }

    fun updatePrefs(transform: (DesktopPrefs) -> DesktopPrefs) {
        prefs = transform(prefs)
        DesktopPrefsStore.save(prefs)
    }

    fun setTheme(theme: DesktopThemeId) {
        updatePrefs { it.copy(themeId = theme.name) }
    }

    fun setTextScale(scale: Float) {
        updatePrefs { it.copy(textScale = scale.coerceIn(0.8f, 1.3f)) }
    }

    private fun commitPayload(updated: ApkjPayload, scheduleSync: Boolean = true) {
        payload = updated
        DesktopStore.savePayload(updated)
        if (scheduleSync && prefs.autoSyncEnabled && !prefs.driveFolderId.isNullOrBlank()) {
            syncStatusLabel = "Pending sync"
            autoSyncJob?.cancel()
            autoSyncJob = scope.launch {
                delay(6_000L)
                syncWithGoogleDrive(manual = false)
            }
        }
    }

    // --- Deck & Subdeck CRUD ---
    fun createDeck(title: String, description: String = "", parentDeckId: String? = null, categoryId: String? = null) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        val deck = DeckEntity(
            id = UUID.randomUUID().toString(),
            title = clean,
            description = description.trim(),
            parentDeckId = parentDeckId,
            categoryId = categoryId,
            createdAt = now,
            updatedAt = now
        )
        commitPayload(payload.copy(decks = payload.decks + deck))
        selectedDeckId = deck.id
        statusMessage = "Created deck \"$clean\""
    }

    fun renameDeck(deckId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        commitPayload(payload.copy(decks = payload.decks.map {
            if (it.id == deckId) it.copy(title = clean, updatedAt = now) else it
        }))
    }

    fun togglePinDeck(deckId: String) {
        val now = System.currentTimeMillis()
        commitPayload(payload.copy(decks = payload.decks.map {
            if (it.id == deckId) it.copy(isPinned = !it.isPinned, updatedAt = now) else it
        }))
    }

    fun deleteDeck(deckId: String) {
        val now = System.currentTimeMillis()
        commitPayload(
            payload.copy(
                decks = payload.decks.map { if (it.id == deckId) it.copy(deletedAt = now, updatedAt = now) else it },
                cards = payload.cards.map { if (it.deckId == deckId) it.copy(deletedAt = now, updatedAt = now) else it }
            )
        )
        if (selectedDeckId == deckId) selectedDeckId = activeDecks.firstOrNull()?.id
        statusMessage = "Moved deck to Trash"
    }

    // --- Category CRUD ---
    fun createCategory(name: String, level: CategoryLevel = CategoryLevel.GENERAL) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        val cat = CategoryEntity(id = UUID.randomUUID().toString(), name = clean, level = level, createdAt = now, updatedAt = now)
        commitPayload(payload.copy(categories = payload.categories + cat))
        statusMessage = "Added category \"$clean\""
    }

    // --- Card CRUD ---
    fun createCard(deckId: String, front: String, back: String, notes: String = "") {
        val f = front.trim()
        val b = back.trim()
        if (f.isEmpty() && b.isEmpty()) return
        val now = System.currentTimeMillis()
        val nextSort = (cardsForDeck(deckId).maxOfOrNull { it.sortOrder } ?: -1) + 1
        val card = CardEntity(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            front = f,
            back = b,
            notes = notes.trim(),
            sortOrder = nextSort,
            createdAt = now,
            updatedAt = now
        )
        commitPayload(payload.copy(cards = payload.cards + card))
        selectedCardId = card.id
        statusMessage = "Added card"
    }

    fun updateCard(cardId: String, front: String, back: String, notes: String) {
        val now = System.currentTimeMillis()
        commitPayload(payload.copy(cards = payload.cards.map {
            if (it.id == cardId) it.copy(front = front, back = back, notes = notes, updatedAt = now) else it
        }))
    }

    fun deleteCard(cardId: String) {
        val now = System.currentTimeMillis()
        commitPayload(payload.copy(cards = payload.cards.map {
            if (it.id == cardId) it.copy(deletedAt = now, updatedAt = now) else it
        }))
        if (selectedCardId == cardId) selectedCardId = null
        statusMessage = "Moved card to Trash"
    }

    // --- Notes CRUD ---
    fun createNote(deckId: String, title: String) {
        val now = System.currentTimeMillis()
        val doc = NoteRichDocument(blocks = listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")))
        val encoded = NoteRichCodec.encode(doc)
        val note = DeckNoteEntity(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            title = title.trim().ifEmpty { "Untitled Note" },
            contentJson = encoded,
            plainTextPreview = "",
            contentHash = NoteRichCodec.computeContentHash(title, doc),
            createdAt = now,
            updatedAt = now
        )
        commitPayload(payload.copy(deckNotes = payload.deckNotes + note))
        selectedNoteId = note.id
    }

    fun saveNotePlainText(noteId: String, title: String, plainText: String) {
        val now = System.currentTimeMillis()
        val blocks = plainText.split("\n").map { line ->
            when {
                line.startsWith("# ") -> NoteBlock(type = NoteBlockType.HEADING, headingLevel = 1, text = line.removePrefix("# "))
                line.startsWith("## ") -> NoteBlock(type = NoteBlockType.HEADING, headingLevel = 2, text = line.removePrefix("## "))
                line.startsWith("- ") -> NoteBlock(type = NoteBlockType.BULLET_LIST, text = line.removePrefix("- "))
                line.startsWith("> ") -> NoteBlock(type = NoteBlockType.BLOCKQUOTE, text = line.removePrefix("> "))
                else -> NoteBlock(type = NoteBlockType.PARAGRAPH, text = line)
            }
        }.ifEmpty { listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")) }
        val doc = NoteRichDocument(blocks = blocks)
        commitPayload(payload.copy(deckNotes = payload.deckNotes.map {
            if (it.id == noteId) {
                it.copy(
                    title = title.trim().ifEmpty { "Untitled Note" },
                    contentJson = NoteRichCodec.encode(doc),
                    plainTextPreview = NoteRichCodec.buildPlainTextPreview(doc),
                    contentHash = NoteRichCodec.computeContentHash(title, doc),
                    updatedAt = now
                )
            } else it
        }))
    }

    fun noteToEditableText(note: DeckNoteEntity): String {
        val doc = NoteRichCodec.decode(note.contentJson)
        return doc.blocks.joinToString("\n") { b ->
            when (b.type) {
                NoteBlockType.HEADING -> "#".repeat(b.headingLevel.coerceIn(1, 3)) + " " + b.text
                NoteBlockType.BULLET_LIST -> "- " + b.text
                NoteBlockType.BLOCKQUOTE -> "> " + b.text
                else -> b.text
            }
        }
    }

    // --- Study Session (Recall FSRS-6 & Cram) ---
    fun startStudy(deckId: String, mode: DesktopStudyMode) {
        val deck = activeDecks.firstOrNull { it.id == deckId } ?: return
        val now = System.currentTimeMillis()
        val cards = cardsForDeck(deckId)
        val queue = when (mode) {
            DesktopStudyMode.RECALL -> cards.filter { it.status == CardStatus.NEW || (it.dueAt ?: 0L) <= now }.ifEmpty { cards }
            DesktopStudyMode.CRAM -> cards
        }
        if (queue.isEmpty()) {
            statusMessage = "Add cards to \"${deck.title}\" before studying."
            return
        }
        studySession = DesktopStudySession(deckId = deck.id, deckTitle = deck.title, mode = mode, queue = queue)
        resetTimer()
    }

    fun revealAnswer() {
        val s = studySession ?: return
        if (!s.isAnswerShown) {
            studySession = s.copy(isAnswerShown = true)
            isTimerRunning = false
        }
    }

    fun rateCurrentCard(rating: ReviewRating) {
        val s = studySession ?: return
        val card = s.currentCard ?: return
        val now = System.currentTimeMillis()
        val settings = SchedulingSettings()
        val outcome = FsrsScheduler.schedule(card, rating, settings, now)
        val updatedCard = if (s.mode == DesktopStudyMode.RECALL) {
            outcome.updatedCard.copy(updatedAt = now)
        } else {
            val cramDiff = when (rating) {
                ReviewRating.AGAIN -> CramDifficulty.DIFFICULT
                ReviewRating.HARD -> CramDifficulty.MODERATE
                ReviewRating.GOOD, ReviewRating.EASY -> CramDifficulty.EASY
            }
            card.copy(
                cramDifficulty = cramDiff,
                cramReviewCount = card.cramReviewCount + 1,
                lastCramStudiedAt = now,
                updatedAt = now
            )
        }
        val history = ReviewHistoryEntity(
            id = UUID.randomUUID().toString(),
            cardId = card.id,
            deckId = card.deckId,
            rating = rating,
            previousIntervalDays = card.intervalDays,
            newIntervalDays = outcome.intervalDays,
            dueAt = outcome.nextDueAt,
            difficultyAfter = updatedCard.difficulty,
            stabilityAfter = updatedCard.stability,
            reviewedAt = now,
            sessionId = "desktop_${s.deckId}",
            reviewType = if (s.mode == DesktopStudyMode.RECALL) ReviewType.SCHEDULED else ReviewType.CRAM
        )
        commitPayload(
            payload.copy(
                cards = payload.cards.map { if (it.id == updatedCard.id) updatedCard else it },
                reviewHistory = payload.reviewHistory + history,
                decks = payload.decks.map { if (it.id == s.deckId) it.copy(lastStudiedAt = now, updatedAt = now) else it }
            )
        )
        studySession = s.copy(
            currentIndex = s.currentIndex + 1,
            isAnswerShown = false,
            reviewedCount = s.reviewedCount + 1
        )
        resetTimer()
    }

    fun stepCard(delta: Int) {
        val s = studySession ?: return
        val next = (s.currentIndex + delta).coerceIn(0, (s.queue.size - 1).coerceAtLeast(0))
        studySession = s.copy(currentIndex = next, isAnswerShown = false)
        resetTimer()
    }

    fun exitStudy() {
        studySession = null
        isTimerRunning = false
    }

    fun resetTimer() {
        timerRemainingSeconds = timerSecondsLimit
        isTimerRunning = false
        isTimerExpired = false
    }

    fun tickTimerSecond() {
        if (!isTimerRunning) return
        if (timerRemainingSeconds > 1) {
            timerRemainingSeconds -= 1
        } else {
            timerRemainingSeconds = 0
            isTimerRunning = false
            isTimerExpired = true
            DesktopSoundPlayer.playTimerPop()
        }
    }

    // --- Import / Export ---
    fun importRushFile(file: File) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { DesktopStore.readRushArchive(file) }
            }.onSuccess { (_, imported) ->
                val now = System.currentTimeMillis()
                DesktopStore.writeSafetyBackup(payload, now)
                val plan = CrossPlatformSyncEngine.planThreeWaySync(
                    baseIndex = emptyMap(),
                    localPayload = payload,
                    remotePayload = imported,
                    localMeta = SyncDeviceMeta(prefs.deviceId, prefs.deviceName, SyncDevicePlatform.WINDOWS, now, prefs.lastSyncRevision),
                    remoteMeta = SyncDeviceMeta("import", file.name, SyncDevicePlatform.UNKNOWN, now, 0L)
                )
                if (plan.action == SyncAction.CONFLICT) {
                    val merged = CrossPlatformSyncEngine.executeResolution(
                        plan, SyncResolutionChoice.MERGE_NON_CONFLICTING, payload, imported, emptyMap()
                    )
                    commitPayload(merged.payload)
                } else {
                    commitPayload(plan.mergedPayload ?: imported)
                }
                statusMessage = "Imported \"${file.name}\" (${imported.decks.size} decks, ${imported.cards.size} cards)"
            }.onFailure { err ->
                statusMessage = "Import failed: ${err.message}"
            }
        }
    }

    fun exportAllToRush(destFile: File) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { DesktopStore.writeRushArchive(payload, destFile) }
            }.onSuccess {
                statusMessage = "Exported RUSH archive to ${destFile.name}"
            }.onFailure { err ->
                statusMessage = "Export failed: ${err.message}"
            }
        }
    }

    fun exportTextFormat(format: ExportFormat, destFile: File) {
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val decks = activeDecks
                    val cardsByDeck = payload.cards.filter { it.deletedAt == null }.groupBy { it.deckId }
                    FileOutputStream(destFile).use { out ->
                        exporter.exportTextFormat(format, decks, cardsByDeck, out)
                    }
                }
            }.onSuccess { count ->
                statusMessage = "Exported $count cards as ${format.label}"
            }.onFailure { err ->
                statusMessage = "Export failed: ${err.message}"
            }
        }
    }

    // --- Google Drive OAuth & Cross-Platform Two-Way Sync ---
    fun connectGoogleDrive(clientIdInput: String, folderLinkOrId: String) {
        val folderId = GoogleDriveLinkParser.extractFolderId(folderLinkOrId.trim())
        if (folderId.isNullOrBlank()) {
            statusMessage = "Please enter a valid Google Drive folder URL or ID."
            return
        }
        scope.launch {
            isSyncing = true
            syncStatusLabel = "Connecting..."
            runCatching {
                withContext(Dispatchers.IO) {
                    val clientId = clientIdInput.trim()
                    val token = oauthHelper.getValidAccessToken(clientId)
                        ?: oauthHelper.signInInteractive(clientId).accessToken
                    val hierarchy = driveClient.ensureHierarchy(folderId, token)
                    Triple(clientId, hierarchy, token)
                }
            }.onSuccess { (clientId, hierarchy, token) ->
                updatePrefs {
                    it.copy(
                        googleDesktopClientId = clientId,
                        driveFolderId = hierarchy.root.id,
                        driveFolderName = hierarchy.root.name,
                        driveFolderUrl = GoogleDriveLinkParser.canonicalFolderUrl(hierarchy.root.id),
                        driveSyncFolderId = hierarchy.sync.id,
                        driveBackupsFolderId = hierarchy.backups.id
                    )
                }
                syncStatusLabel = "Connected"
                statusMessage = "Connected to Google Drive (${hierarchy.root.name})"
                refreshDriveBackupsInternal(token, hierarchy.backups.id)
                isSyncing = false
                syncWithGoogleDrive(manual = true)
            }.onFailure { err ->
                isSyncing = false
                syncStatusLabel = "Connection failed"
                statusMessage = "Drive sign-in failed: ${err.message}"
            }
        }
    }

    fun disconnectGoogleDrive() {
        oauthHelper.clearTokens()
        updatePrefs {
            it.copy(
                driveFolderId = null,
                driveFolderName = null,
                driveFolderUrl = null,
                driveSyncFolderId = null,
                driveBackupsFolderId = null,
                driveSyncFileId = null,
                driveSyncStateFileId = null
            )
        }
        availableDriveBackups = emptyList()
        syncStatusLabel = "Saved locally"
        statusMessage = "Disconnected from Google Drive"
    }

    fun syncWithGoogleDrive(manual: Boolean = true) {
        val folderId = prefs.driveFolderId ?: return
        scope.launch {
            syncMutex.withLock {
                isSyncing = true
                syncStatusLabel = "Syncing..."
                runCatching {
                    withContext(Dispatchers.IO) {
                        val token = oauthHelper.getValidAccessToken(prefs.googleDesktopClientId)
                            ?: oauthHelper.signInInteractive(prefs.googleDesktopClientId).accessToken
                        val hierarchy = driveClient.ensureHierarchy(folderId, token)
                        refreshDriveBackupsInternal(token, hierarchy.backups.id)

                        val syncFiles = driveClient.listRushFiles(hierarchy.sync.id, token)
                        val latestRemote = syncFiles.firstOrNull {
                            it.name.equals("rush_sync_latest.rush", ignoreCase = true)
                        } ?: syncFiles.firstOrNull()

                        val stateId = driveClient.findFileIdByName(
                            hierarchy.sync.id,
                            SyncManifest.SYNC_STATE_FILENAME,
                            token
                        )
                        val remoteManifest = stateId?.let { id ->
                            val tmpState = File(DesktopPaths.tempDir, SyncManifest.SYNC_STATE_FILENAME)
                            driveClient.downloadFile(id, tmpState, token)
                            CrossPlatformSyncEngine.decodeManifest(tmpState.readText(Charsets.UTF_8)).also {
                                tmpState.delete()
                            }
                        }

                        val now = System.currentTimeMillis()
                        if (latestRemote == null) {
                            publishSnapshot(hierarchy, token, payload, prefs.lastSyncRevision + 1L, null, now)
                            return@withContext "Uploaded initial snapshot to Google Drive"
                        }

                        val tmpRush = File(DesktopPaths.tempDir, "remote_${latestRemote.name}")
                        driveClient.downloadFile(latestRemote.id, tmpRush, token)
                        val (_, remotePayload) = DesktopStore.readRushArchive(tmpRush)
                        tmpRush.delete()

                        val baseIndex = DesktopStore.loadBaseIndex()
                        val localMeta = SyncDeviceMeta(
                            deviceId = prefs.deviceId,
                            deviceName = prefs.deviceName,
                            platform = SyncDevicePlatform.WINDOWS,
                            lastModifiedAt = CrossPlatformSyncEngine.latestMutationTimestamp(payload),
                            revision = prefs.lastSyncRevision
                        )
                        val remoteMeta = SyncDeviceMeta(
                            deviceId = remoteManifest?.deviceId.orEmpty().ifBlank { "android" },
                            deviceName = remoteManifest?.deviceName.orEmpty().ifBlank { "Android Phone" },
                            platform = remoteManifest?.platform ?: SyncDevicePlatform.ANDROID,
                            lastModifiedAt = maxOf(
                                remoteManifest?.syncedAt ?: 0L,
                                latestRemote.modifiedAtMs,
                                CrossPlatformSyncEngine.latestMutationTimestamp(remotePayload)
                            ),
                            revision = remoteManifest?.revision ?: 0L,
                            parentRevision = remoteManifest?.parentRevision
                        )
                        val plan = CrossPlatformSyncEngine.planThreeWaySync(
                            baseIndex = baseIndex,
                            localPayload = payload,
                            remotePayload = remotePayload,
                            localMeta = localMeta,
                            remoteMeta = remoteMeta
                        )

                        when (plan.action) {
                            SyncAction.NO_OP -> {
                                DesktopStore.saveBaseIndex(DesktopStore.buildBaseIndexList(payload))
                                updatePrefs { it.copy(lastSyncedAtMs = now) }
                                "Already up to date"
                            }
                            SyncAction.PULL_REMOTE -> {
                                val merged = plan.mergedPayload ?: remotePayload
                                payload = merged
                                DesktopStore.savePayload(merged)
                                DesktopStore.saveBaseIndex(DesktopStore.buildBaseIndexList(merged))
                                updatePrefs { it.copy(lastSyncRevision = remoteMeta.revision, lastSyncedAtMs = now) }
                                "Pulled latest changes from ${remoteMeta.platform.displayName}"
                            }
                            SyncAction.AUTO_MERGE -> {
                                val merged = plan.mergedPayload ?: remotePayload
                                payload = merged
                                DesktopStore.savePayload(merged)
                                publishSnapshot(hierarchy, token, merged, maxOf(localMeta.revision, remoteMeta.revision) + 1L, remoteManifest?.revision, now)
                                "Merged phone & desktop changes cleanly"
                            }
                            SyncAction.PUSH_LOCAL -> {
                                publishSnapshot(hierarchy, token, payload, maxOf(localMeta.revision, remoteMeta.revision) + 1L, remoteManifest?.revision, now)
                                "Uploaded local changes to Google Drive"
                            }
                            SyncAction.CONFLICT -> {
                                pendingSyncConflict = DesktopSyncConflict(
                                    plan = plan,
                                    localPayload = payload,
                                    remotePayload = remotePayload,
                                    baseIndex = baseIndex,
                                    remoteManifest = remoteManifest,
                                    remoteFileId = latestRemote.id
                                )
                                "CONFLICT"
                            }
                        }
                    }
                }.onSuccess { msg ->
                    isSyncing = false
                    if (msg == "CONFLICT") {
                        syncStatusLabel = "Conflict — choose version"
                        statusMessage = "Version conflict detected. Choose which RUSH data to keep."
                    } else {
                        syncStatusLabel = "Synced"
                        if (manual) statusMessage = msg
                    }
                }.onFailure { err ->
                    isSyncing = false
                    syncStatusLabel = "Sync error"
                    statusMessage = "Sync failed: ${err.message}"
                }
            }
        }
    }

    fun resolveSyncConflict(choice: SyncResolutionChoice) {
        val conflict = pendingSyncConflict ?: return
        val folderId = prefs.driveFolderId ?: return
        pendingSyncConflict = null
        scope.launch {
            syncMutex.withLock {
                isSyncing = true
                syncStatusLabel = "Applying choice..."
                runCatching {
                    withContext(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        val safetyBackup = DesktopStore.writeSafetyBackup(conflict.localPayload, now)
                        val token = oauthHelper.getValidAccessToken(prefs.googleDesktopClientId)
                            ?: oauthHelper.signInInteractive(prefs.googleDesktopClientId).accessToken
                        val hierarchy = driveClient.ensureHierarchy(folderId, token)
                        runCatching {
                            driveClient.uploadOrUpdateFile(
                                folderId = hierarchy.backups.id,
                                existingFileId = null,
                                fileName = safetyBackup.name,
                                localFile = safetyBackup,
                                accessToken = token
                            )
                        }
                        val resolved = CrossPlatformSyncEngine.executeResolution(
                            plan = conflict.plan,
                            choice = choice,
                            localPayload = conflict.localPayload,
                            remotePayload = conflict.remotePayload,
                            baseIndex = conflict.baseIndex
                        )
                        payload = resolved.payload
                        DesktopStore.savePayload(resolved.payload)
                        DesktopStore.saveBaseIndex(resolved.newBaseIndex)
                        if (resolved.requiresUploadToRemote) {
                            val nextRev = maxOf(conflict.plan.localMeta.revision, conflict.plan.remoteMeta.revision) + 1L
                            publishSnapshot(hierarchy, token, resolved.payload, nextRev, conflict.remoteManifest?.revision, now)
                        } else {
                            updatePrefs { it.copy(lastSyncRevision = conflict.plan.remoteMeta.revision, lastSyncedAtMs = now) }
                        }
                    }
                }.onSuccess {
                    isSyncing = false
                    syncStatusLabel = "Synced"
                    statusMessage = "Resolved conflict (safety backup saved to RUSH/Backups)."
                }.onFailure { err ->
                    isSyncing = false
                    syncStatusLabel = "Sync error"
                    statusMessage = "Conflict resolution failed: ${err.message}"
                }
            }
        }
    }

    fun dismissSyncConflict() {
        pendingSyncConflict = null
        syncStatusLabel = "Conflict pending"
    }

    private fun publishSnapshot(
        hierarchy: DesktopDriveHierarchy,
        token: String,
        snapshotPayload: ApkjPayload,
        revision: Long,
        parentRevision: Long?,
        nowMs: Long
    ) {
        val rushFile = File(DesktopPaths.tempDir, "rush_sync_latest.rush")
        DesktopStore.writeRushArchive(snapshotPayload, rushFile)
        val existingSync = prefs.driveSyncFileId ?: driveClient.findFileIdByName(hierarchy.sync.id, "rush_sync_latest.rush", token)
        val uploadedRush = driveClient.uploadOrUpdateFile(
            folderId = hierarchy.sync.id,
            existingFileId = existingSync,
            fileName = "rush_sync_latest.rush",
            localFile = rushFile,
            accessToken = token
        )
        val manifest = CrossPlatformSyncEngine.buildManifest(
            payload = snapshotPayload,
            deviceId = prefs.deviceId,
            deviceName = prefs.deviceName,
            platform = SyncDevicePlatform.WINDOWS,
            revision = revision,
            parentRevision = parentRevision,
            nowMs = nowMs
        )
        val stateFile = File(DesktopPaths.tempDir, SyncManifest.SYNC_STATE_FILENAME)
        stateFile.writeText(CrossPlatformSyncEngine.encodeManifest(manifest), Charsets.UTF_8)
        val existingState = prefs.driveSyncStateFileId ?: driveClient.findFileIdByName(hierarchy.sync.id, SyncManifest.SYNC_STATE_FILENAME, token)
        val uploadedState = driveClient.uploadOrUpdateFile(
            folderId = hierarchy.sync.id,
            existingFileId = existingState,
            fileName = SyncManifest.SYNC_STATE_FILENAME,
            localFile = stateFile,
            accessToken = token,
            mediaType = "application/json"
        )
        DesktopStore.saveBaseIndex(DesktopStore.buildBaseIndexList(snapshotPayload))
        updatePrefs {
            it.copy(
                driveSyncFileId = uploadedRush.id,
                driveSyncStateFileId = uploadedState.id,
                lastSyncRevision = revision,
                lastSyncedAtMs = nowMs
            )
        }
        rushFile.delete()
        stateFile.delete()
    }

    private fun refreshDriveBackupsInternal(token: String, backupsFolderId: String) {
        availableDriveBackups = runCatching {
            driveClient.listRushFiles(backupsFolderId, token)
        }.getOrDefault(emptyList())
    }

    fun formatTimestamp(ms: Long): String {
        if (ms <= 0L) return "Never"
        return SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(Date(ms))
    }
}
