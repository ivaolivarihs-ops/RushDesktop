package com.rush.flashcards.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.drive.RushSyncMetadata
import com.rush.flashcards.data.drive.RushSyncPayload
import com.rush.flashcards.data.export.ApkgArchiveInspection
import com.rush.flashcards.data.export.ApkgCategoryDefinition
import com.rush.flashcards.data.export.ApkgExportSummary
import com.rush.flashcards.data.export.ApkgPackageManager
import com.rush.flashcards.data.export.DeckExporter
import com.rush.flashcards.data.export.DetectedPackageType
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.importer.BulkRowPreview
import com.rush.flashcards.data.importer.ImportDuplicateDetector
import com.rush.flashcards.data.importer.ImportedStudySet
import com.rush.flashcards.data.local.CardImageStorage
import com.rush.flashcards.data.local.NoteAttachmentStorage
import com.rush.flashcards.data.local.RushDatabase
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class ApkgDuplicateStrategy(val label: String, val description: String) {
    KEEP_EXISTING(
        "Keep Existing",
        "Skip duplicate cards and preserve your existing flashcards and study progress."
    ),
    IMPORT_SEPARATE(
        "Import as Separate Card",
        "Import duplicate cards as new separate flashcards alongside existing ones."
    ),
    UPDATE_EXISTING(
        "Update Existing Card",
        "Update existing card content and media while preserving any newer RUSH review history."
    )
}

data class ApkgDuplicatePreview(
    val totalCards: Int,
    val duplicateCount: Int,
    val deckCount: Int,
    val duplicates: List<ApkgDuplicateCard> = emptyList(),
    val hasCategorizationMetadata: Boolean = false,
    val categorizedDeckCount: Int = 0,
    val categorizedCardCount: Int = 0,
    val noteCount: Int = 0,
    val noteAttachmentCount: Int = 0,
    val detectedType: DetectedPackageType = DetectedPackageType.APKG
)

data class ApkgDuplicateCard(
    val key: String,
    val front: String,
    val back: String,
    val matchedFront: String,
    val matchedBack: String,
    val similarityPercent: Int
)

data class ApkgImportSummary(
    val decksAdded: Int,
    val cardsAdded: Int,
    val duplicatesSkipped: Int,
    val reviewsImported: Int,
    val progressNote: String? = null,
    val cardsUpdated: Int = 0,
    val categoriesRestored: Int = 0,
    val notesImported: Int = 0,
    val noteAttachmentsRestored: Int = 0,
    val missingNoteAttachments: Int = 0,
    val detectedType: DetectedPackageType = DetectedPackageType.APKG
)

class RushRepository(
    private val db: RushDatabase,
    private val backupManager: ApkjBackupManager = ApkjBackupManager(),
    private val apkgManager: ApkgPackageManager = ApkgPackageManager(),
    private val deckExporter: DeckExporter = DeckExporter(),
    private val imageStorage: CardImageStorage? = null,
    private val cacheDir: File? = null,
    private val studyHook: StudyEventHook = NoOpStudyEventHook,
    private val noteAttachmentStorage: NoteAttachmentStorage? = null,
    private val apkgIconBytesProvider: (() -> ByteArray?)? = null
) {
    private val categoryDao = db.categoryDao()
    private val deckDao = db.deckDao()
    private val cardDao = db.cardDao()
    private val cardImageDao = db.cardImageDao()
    private val historyDao = db.reviewHistoryDao()
    private val settingsDao = db.settingsDao()
    private val activityLogDao = db.activityLogDao()
    private val diagnosticDao = db.diagnosticDao()
    private val noteDao = db.noteDao()
    private val cramSessionDao = db.cramSessionDao()
    private val fsrsParameterSetDao = db.fsrsParameterSetDao()
    private val syncRecordStateDao = db.syncRecordStateDao()

    suspend fun ensureDefaultFsrsParameterSet(): FsrsParameterSetEntity =
        db.withTransaction {
            ensureSingleActiveFsrsParameterSetInTransaction()
        }

    private suspend fun ensureSingleActiveFsrsParameterSetInTransaction(
        now: Long = System.currentTimeMillis()
    ): FsrsParameterSetEntity {
        val all = fsrsParameterSetDao.getAllOnce()
        val active = all.filter { it.isActive }
        if (active.size == 1) {
            return active.first()
        }
        if (active.size > 1) {
            val winner = active.maxWith(
                compareBy<FsrsParameterSetEntity>({ it.activatedAt ?: 0L }, { it.createdAt })
            )
            fsrsParameterSetDao.deactivateAllExcept(winner.parameterSetId)
            return winner
        }
        val existingDefault = all.firstOrNull {
            it.parameterSetId == FsrsParameterSetEntity.DEFAULT_PARAMETER_SET_ID
        }
        if (existingDefault != null) {
            val activatedAt = existingDefault.activatedAt ?: now
            fsrsParameterSetDao.activateExclusively(existingDefault.parameterSetId, activatedAt)
            return existingDefault.copy(isActive = true, activatedAt = activatedAt)
        }
        val defaultSet = FsrsParameterSetEntity.createDefault(timestamp = now)
        fsrsParameterSetDao.insertIgnore(defaultSet)
        fsrsParameterSetDao.activateExclusively(defaultSet.parameterSetId, now)
        return fsrsParameterSetDao.getByIdOnce(defaultSet.parameterSetId) ?: defaultSet
    }

    private suspend fun mergeFsrsParameterSetsInTransaction(
        incoming: List<FsrsParameterSetEntity>
    ) {
        if (incoming.isNotEmpty()) {
            val existing = fsrsParameterSetDao.getAllOnce()
            val existingIds = existing.map { it.parameterSetId }.toSet()
            val hasLocalActive = existing.any { it.isActive }
            val missing = incoming
                .distinctBy { it.parameterSetId }
                .filter { it.parameterSetId !in existingIds }
            if (missing.isNotEmpty()) {
                val incomingWinnerId = if (hasLocalActive) {
                    null
                } else {
                    missing
                        .filter { it.isActive }
                        .maxWithOrNull(
                            compareBy<FsrsParameterSetEntity>({ it.activatedAt ?: 0L }, { it.createdAt })
                        )
                        ?.parameterSetId
                }
                val sanitized = missing.map { set ->
                    val shouldBeActive = incomingWinnerId != null && set.parameterSetId == incomingWinnerId
                    if (set.isActive == shouldBeActive) set else set.copy(isActive = shouldBeActive)
                }
                fsrsParameterSetDao.insertIgnoreAll(sanitized)
            }
        }
        ensureSingleActiveFsrsParameterSetInTransaction()
    }

    private suspend fun getParameterSetsForExport(): List<FsrsParameterSetEntity> {
        ensureDefaultFsrsParameterSet()
        return fsrsParameterSetDao.getAllOnce()
    }

    @Volatile
    var onDataMutated: (() -> Unit)? = null

    private fun notifyMutated() {
        onDataMutated?.invoke()
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val hierarchicalDeckStatsFlow: Flow<Map<String, DeckWithStats>> = combine(
        deckDao.observeAllNonDeletedRaw(),
        cardDao.observeDeckCardAggregates(),
        categoryDao.observeAll()
    ) { allDecks, aggregates, allCategories ->
        DeckOrganizer.computeHierarchicalDeckStatsFromAggregates(allDecks, aggregates, allCategories)
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .shareIn(repoScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    fun observeTotalCardCount(): Flow<Int> = cardDao.observeTotalCount()

    fun observeDeckCardCount(deckId: String): Flow<Int> = cardDao.observeCountByDeck(deckId)

    suspend fun getDeckCardCountOnce(deckId: String): Int = withContext(Dispatchers.IO) {
        cardDao.getCountByDeckOnce(deckId)
    }

    suspend fun getDeckCardsPage(deckId: String, limit: Int, offset: Int): List<CardEntity> = withContext(Dispatchers.IO) {
        cardDao.getByDeckPagedOnce(deckId, limit, offset)
    }

    suspend fun getDeckCardIdsOnce(deckId: String): List<String> = withContext(Dispatchers.IO) {
        cardDao.getCardIdsByDeckOnce(deckId)
    }

    suspend fun getCardById(cardId: String): CardEntity? = withContext(Dispatchers.IO) {
        cardDao.getById(cardId)
    }

    suspend fun getCardsByIds(cardIds: List<String>): List<CardEntity> = withContext(Dispatchers.IO) {
        if (cardIds.isEmpty()) return@withContext emptyList()
        cardIds.distinct().chunked(900).flatMap { cardDao.getByIdsIncludingDeleted(it) }
    }

    suspend fun getDeckById(deckId: String): DeckEntity? = withContext(Dispatchers.IO) {
        deckDao.getById(deckId)
    }

    suspend fun getDecksByIds(deckIds: List<String>): List<DeckEntity> = withContext(Dispatchers.IO) {
        if (deckIds.isEmpty()) return@withContext emptyList()
        deckIds.distinct().chunked(900).flatMap { deckDao.getByIds(it) }
    }

    suspend fun getCategoryById(categoryId: String): CategoryEntity? = withContext(Dispatchers.IO) {
        categoryDao.getById(categoryId)
    }

    fun observeDeckModeStats(deckId: String): Flow<DeckModeStats> = combine(
        deckDao.observeAllNonDeletedRaw(),
        cardDao.observeDeckCardAggregates(),
        cardDao.observeLegacyBasicMcqCandidates()
    ) { allDecks, aggregates, legacyCandidates ->
        DeckOrganizer.computeDeckModeStatsFromAggregates(
            rootDeckId = deckId,
            allDecks = allDecks,
            aggregates = aggregates,
            legacyBasicCards = legacyCandidates
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()

    fun observeImagesByDeck(deckId: String): Flow<Map<String, List<CardImageEntity>>> =
        cardImageDao.observeByDeck(deckId).map { list -> list.groupBy { it.cardId } }

    suspend fun getImagesForCardIds(cardIds: List<String>): Map<String, List<CardImageEntity>> {
        if (cardIds.isEmpty()) return emptyMap()
        val result = mutableListOf<CardImageEntity>()
        cardIds.distinct().chunked(900).forEach { chunk ->
            result.addAll(cardImageDao.getByCardIdsOnce(chunk))
        }
        return result.groupBy { it.cardId }
    }

    suspend fun loadAnalyticsDashboard(): StudyAnalyticsDashboard = withContext(Dispatchers.Default) {
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val history = historyDao.getAllOnce()
        val categories = categoryDao.getAllOnce()
        AnalyticsEngine.buildDashboard(
            decks = decks,
            cards = cards,
            history = history,
            categories = categories
        )
    }

    suspend fun loadDeckDetailAnalytics(deckId: String): DeckDetailAnalytics? = withContext(Dispatchers.Default) {
        val decks = deckDao.getAllOnce()
        val scopeIds = DeckOrganizer.collectDescendantDeckIds(deckId, decks)
        if (scopeIds.isEmpty()) return@withContext null
        val scopedCards = scopeIds.chunked(900).flatMap { cardDao.getByDeckIdsOnce(it) }
        val scopedHistory = scopeIds.chunked(900).flatMap { historyDao.getByDeckIdsOnce(it) }
        AnalyticsEngine.buildDeckDetailAnalytics(deckId, decks, scopedCards, scopedHistory)
    }

    fun observeDestinationSearchIndex(): Flow<DestinationSearchIndex> =
        deckDao.observeAllNonDeletedRaw()
            .map { decks -> DestinationSearchIndex.buildFromDecks(decks) }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    fun observeAllDecks(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { !it.deck.isArchived }
            .sortedWith(
                compareByDescending<DeckWithStats> { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenByDescending { it.deck.updatedAt }
            )
    }.flowOn(Dispatchers.Default)

    fun observeTopLevelDecks(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { !it.deck.isArchived && it.deck.parentDeckId == null }
            .sortedWith(
                compareBy<DeckWithStats> { it.deck.sortOrder }
                    .thenByDescending { it.deck.isMainDeck }
                    .thenByDescending { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenByDescending { it.deck.updatedAt }
            )
    }.flowOn(Dispatchers.Default)

    fun observeSubdecks(parentDeckId: String): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { !it.deck.isArchived && it.deck.parentDeckId == parentDeckId }
            .sortedWith(
                compareBy<DeckWithStats> { it.deck.sortOrder }
                    .thenByDescending { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenBy { it.deck.title.lowercase() }
            )
    }.flowOn(Dispatchers.Default)

    fun observeFavoriteDecks(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter { it.deck.isFavorite }
            .sortedByDescending { it.deck.updatedAt }
    }.flowOn(Dispatchers.Default)

    fun observeRecentlyStudied(): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter {
                val studiedAt = it.deck.lastStudiedAt
                studiedAt != null && (it.deck.activityClearedAt == null || studiedAt > it.deck.activityClearedAt)
            }
            .sortedByDescending { it.deck.lastStudiedAt ?: 0L }
            .take(20)
    }.flowOn(Dispatchers.Default)

    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = hierarchicalDeckStatsFlow.map { statsMap ->
        statsMap.values
            .filter {
                it.deck.categoryId == categoryId ||
                    it.deck.programCategoryId == categoryId ||
                    it.deck.courseCategoryId == categoryId ||
                    it.deck.topicCategoryId == categoryId
            }
            .sortedWith(
                compareByDescending<DeckWithStats> { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenBy { it.deck.title.lowercase() }
            )
    }.flowOn(Dispatchers.Default)
    fun observeDeletedDecks(): Flow<List<DeckEntity>> = deckDao.observeDeleted()
    fun observeDeletedCards(): Flow<List<CardEntity>> = cardDao.observeDeleted()
    fun observeDeletedCategories(): Flow<List<CategoryEntity>> = categoryDao.observeDeleted()
    fun observeDeck(deckId: String): Flow<DeckEntity?> = deckDao.observeById(deckId)
    fun observeAllCards(): Flow<List<CardEntity>> = cardDao.observeAll()
    suspend fun getAllCardsOnce(): List<CardEntity> = withContext(Dispatchers.IO) { cardDao.getAllOnce() }
    fun observeCards(deckId: String): Flow<List<CardEntity>> = cardDao.observeByDeck(deckId)
    fun observeAllCardImages(): Flow<List<CardImageEntity>> = cardImageDao.observeAll()
    fun observeFavoriteCards(query: String = ""): Flow<List<CardSearchHit>> = cardDao.observeFavoriteHits(query)
    fun observeCategories(): Flow<List<CategoryEntity>> = categoryDao.observeAll()
    fun observeRecentHistory(): Flow<List<ReviewHistoryItem>> = historyDao.observeRecentHistory()
    fun observeAllHistory(): Flow<List<ReviewHistoryEntity>> = historyDao.observeAllHistory()
    fun observeRecentlyAddedCards(limit: Int = 200): Flow<List<CardEntity>> = cardDao.observeRecentlyAdded(limit)
    fun observeHeatmapTimestamps(): Flow<List<Long>> = historyDao.observeAllReviewedTimestamps()
    fun observeTotalReviews(): Flow<Int> = historyDao.observeTotalReviewsCount()
    fun observeKnownReviews(): Flow<Int> = historyDao.observeKnownReviewsCount()
    fun observeSettings(): Flow<List<AppSettingsEntity>> = settingsDao.observeAll()
    fun observeActivityLogs(limit: Int = 150): Flow<List<ActivityLogEntity>> = activityLogDao.observeRecent(limit)

    fun getImageFile(fileName: String): File? = imageStorage?.getFile(fileName)
    fun detectPackageType(inputStream: InputStream): DetectedPackageType = apkgManager.detectPackageType(inputStream)


    suspend fun logActivity(
        type: ActivityType,
        itemName: String,
        deckId: String? = null,
        deckPath: String? = null,
        details: String = ""
    ) {
        val resolvedPath = deckPath ?: deckId?.let { id ->
            runCatching { DeckOrganizer.buildDeckPathLabel(id, deckDao.getAllOnce()) }.getOrNull()
        }
        activityLogDao.insert(
            ActivityLogEntity(
                type = type,
                itemName = itemName.take(120),
                deckId = deckId,
                deckPath = resolvedPath,
                details = details
            )
        )
    }

    suspend fun getCardsBySubdeckForMainDeck(mainDeckId: String): Map<String, List<CardEntity>> {
        val allDecks = deckDao.getAllOnce()
        val scopeIds = DeckOrganizer.collectDescendantDeckIds(mainDeckId, allDecks)
        if (scopeIds.isEmpty()) return emptyMap()
        val allCards = cardDao.getByDeckIdsOnce(scopeIds)
        return allCards.groupBy { it.deckId }
    }

    suspend fun getAllCardsInScope(rootDeckId: String): List<CardEntity> {
        val allDecks = deckDao.getAllOnce()
        val scopeIds = DeckOrganizer.collectDescendantDeckIds(rootDeckId, allDecks)
        if (scopeIds.isEmpty()) return emptyList()
        return cardDao.getByDeckIdsOnce(scopeIds)
    }

    suspend fun createDeck(
        title: String,
        description: String = "",
        categoryId: String? = null,
        parentDeckId: String? = null,
        isMainDeck: Boolean = false,
        sourceType: DeckSourceType = DeckSourceType.LOCAL,
        sourceUrl: String? = null,
        programCategoryId: String? = null,
        courseCategoryId: String? = null,
        topicCategoryId: String? = null
    ): DeckEntity {
        val now = System.currentTimeMillis()
        val effectiveCategoryId = categoryId ?: topicCategoryId ?: courseCategoryId ?: programCategoryId
        val deck = DeckEntity(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            description = description.trim(),
            categoryId = effectiveCategoryId,
            programCategoryId = programCategoryId,
            courseCategoryId = courseCategoryId,
            topicCategoryId = topicCategoryId,
            parentDeckId = parentDeckId,
            isMainDeck = isMainDeck,
            sourceType = sourceType,
            sourceUrl = sourceUrl,
            createdAt = now,
            updatedAt = now
        )
        deckDao.upsert(deck)
        logActivity(
            type = if (parentDeckId != null && !isMainDeck) ActivityType.SUBDECK_CREATED else ActivityType.DECK_CREATED,
            itemName = deck.title,
            deckId = deck.id
        )
        notifyMutated()
        return deck
    }

    suspend fun moveSubdeck(deckId: String, newParentDeckId: String?): Boolean {
        val allDecks = deckDao.getAllOnce()
        if (DeckOrganizer.wouldCreateCycle(deckId, newParentDeckId, allDecks)) return false
        deckDao.setParentDeck(deckId, newParentDeckId)
        notifyMutated()
        return true
    }

    suspend fun moveDecksToParent(deckIds: List<String>, newParentDeckId: String?): Int {
        return moveDecksToParentTracked(deckIds, newParentDeckId)?.beforeDecks?.size ?: 0
    }

    suspend fun moveDecksToParentTracked(
        deckIds: List<String>,
        newParentDeckId: String?
    ): UndoableAction.UpdateDecks? {
        val distinctIds = deckIds.distinct()
        if (distinctIds.isEmpty()) return null
        val allDecks = deckDao.getAllOnce()
        val byId = allDecks.associateBy { it.id }
        if (newParentDeckId != null && !byId.containsKey(newParentDeckId)) return null
        val childrenByParent = allDecks.groupBy { it.parentDeckId }
        val validIds = distinctIds.filter { id ->
            val deck = byId[id] ?: return@filter false
            if (deck.parentDeckId == newParentDeckId) return@filter false
            if (newParentDeckId == null) return@filter true
            if (id == newParentDeckId) return@filter false
            val descendants = DeckOrganizer.collectDescendantDeckIdsIndexed(id, childrenByParent)
            newParentDeckId !in descendants
        }
        if (validIds.isEmpty()) return null
        val beforeDecks = validIds.mapNotNull { byId[it] }
        val now = System.currentTimeMillis()
        db.withTransaction {
            validIds.forEach { id ->
                deckDao.setParentDeck(id, newParentDeckId, now)
            }
        }
        val afterDecks = beforeDecks.map { it.copy(parentDeckId = newParentDeckId, updatedAt = now) }
        notifyMutated()
        return UndoableAction.UpdateDecks(
            description = if (beforeDecks.size == 1) "Move deck" else "Move ${beforeDecks.size} decks",
            beforeDecks = beforeDecks,
            afterDecks = afterDecks
        )
    }

    suspend fun softDeleteDecks(deckIds: List<String>): Long {
        val tracked = softDeleteDecksTracked(deckIds)
        return tracked?.afterDecks?.firstOrNull()?.deletedAt ?: System.currentTimeMillis()
    }

    suspend fun softDeleteDecksTracked(deckIds: List<String>): UndoableAction.SoftDeleteDecksBatch? {
        val distinctIds = deckIds.distinct()
        if (distinctIds.isEmpty()) return null
        val now = System.currentTimeMillis()
        val action = db.withTransaction {
            val allDecks = deckDao.getAllOnce()
            val allScopeIds = LinkedHashSet<String>()
            distinctIds.forEach { rootId ->
                allScopeIds.addAll(DeckOrganizer.collectDescendantDeckIds(rootId, allDecks))
            }
            if (allScopeIds.isEmpty()) return@withTransaction null
            val scopeList = allScopeIds.toList()
            val beforeDecks = scopeList.chunked(900).flatMap { deckDao.getByIds(it) }
            if (beforeDecks.isEmpty()) return@withTransaction null
            val beforeCards = scopeList.chunked(900).flatMap { cardDao.getByDeckIdsOnce(it) }
            scopeList.forEach { id ->
                deckDao.setDeletedAt(id, now)
                cardDao.setDeletedAtForDeck(id, now)
                noteDao.setDeletedAtForDeck(id, now)
            }
            val afterDecks = beforeDecks.map { it.copy(deletedAt = now) }
            val afterCards = beforeCards.map { it.copy(deletedAt = now) }
            UndoableAction.SoftDeleteDecksBatch(
                beforeDecks = beforeDecks,
                afterDecks = afterDecks,
                beforeCards = beforeCards,
                afterCards = afterCards
            )
        }
        if (action != null) notifyMutated()
        return action
    }

    suspend fun softDeleteCardsBatch(cardIds: List<String>): Long {
        val tracked = softDeleteCardsBatchTracked(cardIds)
        return tracked?.afterCards?.firstOrNull()?.deletedAt ?: System.currentTimeMillis()
    }

    suspend fun softDeleteCardsBatchTracked(cardIds: List<String>): UndoableAction.SoftDeleteCardsBatch? {
        val distinctIds = cardIds.distinct()
        if (distinctIds.isEmpty()) return null
        val now = System.currentTimeMillis()
        val action = db.withTransaction {
            val beforeCards = distinctIds.chunked(900)
                .flatMap { cardDao.getByIdsIncludingDeleted(it) }
                .filter { it.deletedAt == null }
            if (beforeCards.isEmpty()) return@withTransaction null
            val targetIds = beforeCards.map { it.id }
            targetIds.chunked(500).forEach { chunk ->
                cardDao.softDeleteCards(chunk, now)
            }
            val afterCards = beforeCards.map { it.copy(deletedAt = now) }
            UndoableAction.SoftDeleteCardsBatch(
                beforeCards = beforeCards,
                afterCards = afterCards
            )
        }
        if (action != null) notifyMutated()
        return action
    }

    suspend fun saveImportedStudySet(
        studySet: ImportedStudySet,
        customTitle: String? = null,
        categoryId: String? = null,
        parentDeckId: String? = null
    ): DeckEntity {
        val importPairs = studySet.cards
        val downloadedImages = mutableMapOf<Int, String>()
        if (imageStorage != null) {
            importPairs.forEachIndexed { idx, pair ->
                val imgUrl = pair.imageUrl?.takeIf { it.isNotBlank() }
                if (imgUrl != null) {
                    imageStorage.saveFromUrl(imgUrl)?.let { fileName ->
                        downloadedImages[idx] = fileName
                    }
                }
            }
        }
        val saved = db.withTransaction {
            val now = System.currentTimeMillis()
            val deck = DeckEntity(
                id = UUID.randomUUID().toString(),
                title = (customTitle?.trim()?.takeIf { it.isNotBlank() } ?: studySet.title),
                description = if (studySet.sourceUrl != null) "Imported from Quizlet" else "Imported study set",
                categoryId = categoryId,
                parentDeckId = parentDeckId,
                isMainDeck = false,
                sourceType = if (studySet.sourceUrl != null) DeckSourceType.QUIZLET else DeckSourceType.LOCAL,
                sourceUrl = studySet.sourceUrl,
                createdAt = now,
                updatedAt = now
            )
            deckDao.upsert(deck)
            val cards = mutableListOf<CardEntity>()
            val imageEntities = mutableListOf<CardImageEntity>()
            importPairs.forEachIndexed { idx, pair ->
                val cardId = UUID.randomUUID().toString()
                val detectedType = CardTypeDetector.detect(
                    front = pair.front,
                    back = pair.back,
                    notes = ""
                )
                cards.add(
                    CardEntity(
                        id = cardId,
                        deckId = deck.id,
                        front = pair.front,
                        back = pair.back,
                        cardType = detectedType.cardType,
                        typeMetadataJson = detectedType.metadataJson,
                        sortOrder = idx,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                downloadedImages[idx]?.let { fileName ->
                    imageEntities.add(
                        CardImageEntity(
                            id = UUID.randomUUID().toString(),
                            cardId = cardId,
                            side = CardSide.BACK,
                            fileName = fileName,
                            sortOrder = 0,
                            createdAt = now
                        )
                    )
                }
            }
            cards.chunked(500).forEach { chunk ->
                cardDao.upsertAll(chunk)
            }
            if (imageEntities.isNotEmpty()) {
                imageEntities.chunked(500).forEach { cardImageDao.upsertAll(it) }
            }
            deck
        }
        notifyMutated()
        if (importPairs.isNotEmpty()) {
            logActivity(
                type = ActivityType.IMPORTED,
                itemName = saved.title,
                deckId = saved.id,
                details = "${if (studySet.sourceUrl != null) "Quizlet" else "Study set"} import • ${importPairs.size} cards"
            )
        }
        return saved
    }

    suspend fun saveBulkImport(
        rows: List<BulkRowPreview>,
        targetDeckId: String?,
        newDeckTitle: String,
        categoryId: String?,
        parentDeckId: String? = null,
        skipDuplicates: Boolean,
        sourceLabel: String = "Text/file"
    ): Pair<DeckEntity, Int> {
        val filtered = rows.filter { !skipDuplicates || !it.isDuplicate || it.keepDuplicate }
        val saved = db.withTransaction {
            val now = System.currentTimeMillis()
            val deck = if (targetDeckId != null) {
                deckDao.getById(targetDeckId) ?: createDeck(
                    newDeckTitle.ifBlank { "Imported Deck" },
                    categoryId = categoryId,
                    parentDeckId = parentDeckId
                )
            } else {
                val created = DeckEntity(
                    id = UUID.randomUUID().toString(),
                    title = newDeckTitle.trim().ifBlank { "Imported Deck" },
                    description = "Bulk imported (${filtered.size} cards)",
                    categoryId = categoryId,
                    parentDeckId = parentDeckId,
                    isMainDeck = false,
                    sourceType = DeckSourceType.LOCAL,
                    createdAt = now,
                    updatedAt = now
                )
                deckDao.upsert(created)
                created
            }

            val startOrder = cardDao.getByDeckOnce(deck.id).size
            val entities = filtered.mapIndexed { idx, row ->
                val detectedType = CardTypeDetector.detect(
                    front = row.front,
                    back = row.back,
                    notes = row.notes
                )
                CardEntity(
                    id = UUID.randomUUID().toString(),
                    deckId = deck.id,
                    front = row.front,
                    back = row.back,
                    notes = row.notes,
                    cardType = detectedType.cardType,
                    typeMetadataJson = detectedType.metadataJson,
                    sortOrder = startOrder + idx,
                    createdAt = now,
                    updatedAt = now
                )
            }
            entities.chunked(500).forEach { chunk ->
                cardDao.upsertAll(chunk)
            }
            deck to entities.size
        }
        if (saved.second > 0) {
            logActivity(
                type = ActivityType.IMPORTED,
                itemName = saved.first.title,
                deckId = saved.first.id,
                details = "$sourceLabel import • ${saved.second} cards"
            )
        }
        return saved
    }

    suspend fun previewPackageDuplicates(inputStream: InputStream): ApkgDuplicatePreview {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val tempFile = File.createTempFile("rush_preview_", ".tmp", dir)
        try {
            tempFile.outputStream().use { fos -> inputStream.copyTo(fos) }
            val detectedType = java.io.BufferedInputStream(java.io.FileInputStream(tempFile), 65_536).use {
                apkgManager.detectPackageType(it)
            }
            return java.io.BufferedInputStream(java.io.FileInputStream(tempFile), 65_536).use { bis ->
                when (detectedType) {
                    DetectedPackageType.RUSH, DetectedPackageType.APKJ -> previewRushArchive(bis, detectedType)
                    else -> previewApkgDuplicates(bis)
                }
            }
        } finally {
            tempFile.delete()
        }
    }

    suspend fun importPackage(
        inputStream: InputStream,
        includeProgress: Boolean = true,
        duplicateStrategy: ApkgDuplicateStrategy = ApkgDuplicateStrategy.KEEP_EXISTING,
        duplicateReviewKeys: Set<String>? = null,
        keepDuplicateKeys: Set<String> = emptySet(),
        includeCategorization: Boolean = true
    ): ApkgImportSummary {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val tempFile = File.createTempFile("rush_import_", ".tmp", dir)
        try {
            tempFile.outputStream().use { fos -> inputStream.copyTo(fos) }
            val detectedType = java.io.BufferedInputStream(java.io.FileInputStream(tempFile), 65_536).use {
                apkgManager.detectPackageType(it)
            }
            return java.io.BufferedInputStream(java.io.FileInputStream(tempFile), 65_536).use { bis ->
                when (detectedType) {
                    DetectedPackageType.RUSH, DetectedPackageType.APKJ -> importRushArchive(
                        inputStream = bis,
                        includeProgress = includeProgress,
                        duplicateStrategy = duplicateStrategy,
                        duplicateReviewKeys = duplicateReviewKeys,
                        keepDuplicateKeys = keepDuplicateKeys,
                        includeCategorization = includeCategorization
                    )
                    else -> importApkg(
                        inputStream = bis,
                        includeProgress = includeProgress,
                        duplicateStrategy = duplicateStrategy,
                        duplicateReviewKeys = duplicateReviewKeys,
                        keepDuplicateKeys = keepDuplicateKeys,
                        includeCategorization = includeCategorization
                    )
                }
            }
        } finally {
            tempFile.delete()
        }
    }

    suspend fun previewRushArchive(
        inputStream: InputStream,
        detectedType: DetectedPackageType = DetectedPackageType.RUSH
    ): ApkgDuplicatePreview {
        val inspected = backupManager.readArchive(inputStream, imageStorage = null, noteAttachmentStorage = null)
        val payload = inspected.payload
        val activeDecks = payload.decks.filter { it.deletedAt == null }
        val activeDeckIds = activeDecks.map { it.id }.toSet()
        val activeCards = payload.cards.filter { it.deletedAt == null && (activeDeckIds.isEmpty() || it.deckId in activeDeckIds) }
        val activeNotes = payload.deckNotes.filter { it.deletedAt == null && (activeDeckIds.isEmpty() || it.deckId in activeDeckIds) }
        if (activeDecks.isEmpty() && activeNotes.isEmpty()) {
            return ApkgDuplicatePreview(0, 0, 0, detectedType = detectedType)
        }

        val duplicateRows = mutableListOf<ApkgDuplicateCard>()
        val existingCards = cardDao.getAllOnce().filter { it.deletedAt == null }
        val duplicateIndex = ImportDuplicateDetector.index(existingCards.map { it.front to it.back })
        val cardsByDeck = activeCards.groupBy { it.deckId }
        var totalCards = 0
        activeDecks.forEach { deck ->
            val deckCards = cardsByDeck[deck.id].orEmpty()
            totalCards += deckCards.size
            deckCards.forEachIndexed { idx, c ->
                val match = duplicateIndex.findMatch(c.front, c.back)
                if (match != null) {
                    duplicateRows.add(
                        ApkgDuplicateCard(
                            key = "${deck.id}#$idx",
                            front = c.front,
                            back = c.back,
                            matchedFront = match.matchedFront,
                            matchedBack = match.matchedBack,
                            similarityPercent = match.similarityPercent
                        )
                    )
                }
                duplicateIndex.add(c.front, c.back)
            }
        }
        val activeCats = payload.categories.filter { it.deletedAt == null }
        val categorizedDecks = activeDecks.count {
            it.categoryId != null ||
                it.programCategoryId != null ||
                it.courseCategoryId != null ||
                it.topicCategoryId != null
        }
        val categorizedCards = activeCards.count { it.categoryId != null }
        val attachmentRefs = activeNotes
            .flatMap { NoteRichCodec.extractAttachmentFileNames(NoteRichCodec.decode(it.contentJson)) }
            .distinct()
            .size
        return ApkgDuplicatePreview(
            totalCards = totalCards,
            duplicateCount = duplicateRows.size,
            deckCount = activeDecks.size,
            duplicates = duplicateRows,
            hasCategorizationMetadata = activeCats.isNotEmpty() || categorizedDecks > 0 || categorizedCards > 0,
            categorizedDeckCount = categorizedDecks,
            categorizedCardCount = categorizedCards,
            noteCount = activeNotes.size,
            noteAttachmentCount = attachmentRefs,
            detectedType = detectedType
        )
    }

    suspend fun importRushArchive(
        inputStream: InputStream,
        includeProgress: Boolean = true,
        duplicateStrategy: ApkgDuplicateStrategy = ApkgDuplicateStrategy.KEEP_EXISTING,
        duplicateReviewKeys: Set<String>? = null,
        keepDuplicateKeys: Set<String> = emptySet(),
        includeCategorization: Boolean = true
    ): ApkgImportSummary {
        val inspected = backupManager.readArchive(
            inputStream = inputStream,
            imageStorage = imageStorage,
            noteAttachmentStorage = noteAttachmentStorage
        )
        val payload = inspected.payload
        val activeDecks = payload.decks.filter { it.deletedAt == null }
        val activeDeckIds = activeDecks.map { it.id }.toSet()
        val activeCards = payload.cards.filter { it.deletedAt == null && (activeDeckIds.isEmpty() || it.deckId in activeDeckIds) }
        val activeNotes = payload.deckNotes.filter { it.deletedAt == null && (activeDeckIds.isEmpty() || it.deckId in activeDeckIds) }
        if (activeDecks.isEmpty() && activeNotes.isEmpty()) {
            return ApkgImportSummary(0, 0, 0, 0, null, 0, 0, 0, detectedType = DetectedPackageType.RUSH)
        }

        val effectiveProgress = includeProgress && inspected.manifest.includeProgress
        var totalDecks = 0
        var totalCards = 0
        var cardsUpdated = 0
        var duplicatesSkipped = 0
        var reviewsImported = 0
        var categoriesRestored = 0
        var notesImported = 0
        var firstDeckId: String? = null
        var firstDeckTitle = "RUSH Archive"

        db.withTransaction {
            val now = System.currentTimeMillis()
            val categoryIdRemap = mutableMapOf<String, String>()
            if (includeCategorization) {
                val referencedCatIds = collectReferencedCategoryIds(activeDecks, activeCards, payload.categories)
                val catMerge = mergeCategoriesInTransaction(
                    incomingCategories = payload.categories,
                    referencedCategoryIds = referencedCatIds,
                    now = now
                )
                categoryIdRemap.putAll(catMerge.idRemap)
                categoriesRestored = catMerge.categoriesAdded
            }

            val allExistingDecksIncludingDeleted = deckDao.getAllOnce()
            val usedDeckIds = allExistingDecksIncludingDeleted.map { it.id }.toMutableSet()
            val existingActiveDecks = allExistingDecksIncludingDeleted.filter { it.deletedAt == null }.toMutableList()
            val deckIdRemap = mutableMapOf<String, String>()

            // Topologically order incoming decks so parents always precede subdecks
            val orderedDecks = mutableListOf<DeckEntity>()
            val remaining = LinkedHashMap<String, DeckEntity>().apply {
                activeDecks.forEach { put(it.id, it) }
            }
            while (remaining.isNotEmpty()) {
                val ready = remaining.values.filter { d ->
                    d.parentDeckId == null || d.parentDeckId !in remaining
                }
                if (ready.isEmpty()) {
                    orderedDecks.addAll(remaining.values)
                    remaining.clear()
                } else {
                    orderedDecks.addAll(ready)
                    ready.forEach { remaining.remove(it.id) }
                }
            }

            orderedDecks.forEach { incDeck ->
                val resolvedParentId = incDeck.parentDeckId?.let { deckIdRemap[it] }
                val resolvedCatId = if (includeCategorization) incDeck.categoryId?.let { categoryIdRemap[it] } else null
                val resolvedProgramCatId = if (includeCategorization) incDeck.programCategoryId?.let { categoryIdRemap[it] } else null
                val resolvedCourseCatId = if (includeCategorization) incDeck.courseCategoryId?.let { categoryIdRemap[it] } else null
                val resolvedTopicCatId = if (includeCategorization) incDeck.topicCategoryId?.let { categoryIdRemap[it] } else null
                val resolvedEffectiveCatId = resolvedCatId ?: resolvedTopicCatId ?: resolvedCourseCatId ?: resolvedProgramCatId
                val matchingExisting = existingActiveDecks.firstOrNull { it.id == incDeck.id }
                    ?: existingActiveDecks.firstOrNull {
                        it.parentDeckId == resolvedParentId && it.title.equals(incDeck.title.trim(), ignoreCase = true)
                    }
                if (matchingExisting != null) {
                    val nextCatId = matchingExisting.categoryId ?: resolvedEffectiveCatId
                    val nextProgramId = matchingExisting.programCategoryId ?: resolvedProgramCatId
                    val nextCourseId = matchingExisting.courseCategoryId ?: resolvedCourseCatId
                    val nextTopicId = matchingExisting.topicCategoryId ?: resolvedTopicCatId
                    val updatedDeck = if (
                        includeCategorization &&
                        (
                            nextCatId != matchingExisting.categoryId ||
                                nextProgramId != matchingExisting.programCategoryId ||
                                nextCourseId != matchingExisting.courseCategoryId ||
                                nextTopicId != matchingExisting.topicCategoryId
                            )
                    ) {
                        matchingExisting.copy(
                            categoryId = nextCatId,
                            programCategoryId = nextProgramId,
                            courseCategoryId = nextCourseId,
                            topicCategoryId = nextTopicId,
                            updatedAt = now
                        ).also { deckDao.upsert(it) }
                    } else {
                        matchingExisting
                    }
                    deckIdRemap[incDeck.id] = updatedDeck.id
                    if (firstDeckId == null) {
                        firstDeckId = updatedDeck.id
                        firstDeckTitle = updatedDeck.title
                    }
                } else {
                    val newId = if (usedDeckIds.add(incDeck.id)) incDeck.id else UUID.randomUUID().toString()
                    usedDeckIds.add(newId)
                    val created = incDeck.copy(
                        id = newId,
                        title = incDeck.title.trim().ifBlank { "Imported Deck" },
                        categoryId = resolvedEffectiveCatId,
                        programCategoryId = resolvedProgramCatId,
                        courseCategoryId = resolvedCourseCatId,
                        topicCategoryId = resolvedTopicCatId,
                        parentDeckId = resolvedParentId,
                        createdAt = incDeck.createdAt.takeIf { it > 0L } ?: now,
                        updatedAt = incDeck.updatedAt.takeIf { it > 0L } ?: now,
                        lastStudiedAt = if (effectiveProgress) incDeck.lastStudiedAt else null,
                        deletedAt = null
                    )
                    deckDao.upsert(created)
                    existingActiveDecks.add(created)
                    deckIdRemap[incDeck.id] = created.id
                    totalDecks++
                    if (firstDeckId == null) {
                        firstDeckId = created.id
                        firstDeckTitle = created.title
                    }
                }
            }

            val allExistingCardIds = cardDao.getAllOnce().map { it.id }.toMutableSet()
            val imagesByIncomingCardId = payload.cardImages.groupBy { it.cardId }
            val historyByIncomingCardId = payload.reviewHistory.filter { it.deletedAt == null }.groupBy { it.cardId }
            val cardsByIncomingDeckId = activeCards.groupBy { it.deckId }
            val cardIdRemap = mutableMapOf<String, String>()

            activeDecks.forEach { incDeck ->
                val targetDeckId = deckIdRemap[incDeck.id] ?: return@forEach
                val existingDeckCards = cardDao.getByDeckOnce(targetDeckId).filter { it.deletedAt == null }
                val existingById = existingDeckCards.associateBy { it.id }.toMutableMap()
                val existingByKey = existingDeckCards
                    .associateBy { it.front.trim().lowercase() to it.back.trim().lowercase() }
                    .toMutableMap()

                val cardsToUpsert = mutableListOf<CardEntity>()
                val imagesToUpsert = mutableListOf<CardImageEntity>()
                val historyToInsert = mutableListOf<ReviewHistoryEntity>()

                cardsByIncomingDeckId[incDeck.id].orEmpty().forEachIndexed { idx, incCard ->
                    val reviewKey = "${incDeck.id}#$idx"
                    if (duplicateReviewKeys?.contains(reviewKey) == true && reviewKey !in keepDuplicateKeys) {
                        duplicatesSkipped++
                        return@forEachIndexed
                    }
                    val cardCatId = if (includeCategorization) incCard.categoryId?.let { categoryIdRemap[it] } else null
                    val key = incCard.front.trim().lowercase() to incCard.back.trim().lowercase()
                    val existingCard = existingById[incCard.id] ?: existingByKey[key]
                    val incomingImages = imagesByIncomingCardId[incCard.id].orEmpty()
                    val incomingHistory = historyByIncomingCardId[incCard.id].orEmpty()

                    if (existingCard != null) {
                        val effectiveStrategy = if (reviewKey in keepDuplicateKeys) {
                            ApkgDuplicateStrategy.IMPORT_SEPARATE
                        } else duplicateStrategy
                        when (effectiveStrategy) {
                            ApkgDuplicateStrategy.KEEP_EXISTING -> {
                                if (includeCategorization && existingCard.categoryId == null && cardCatId != null) {
                                    cardDao.setCategory(existingCard.id, cardCatId, now)
                                }
                                cardIdRemap[incCard.id] = existingCard.id
                                duplicatesSkipped++
                                return@forEachIndexed
                            }
                            ApkgDuplicateStrategy.UPDATE_EXISTING -> {
                                val importedLastRev = incCard.lastReviewedAt ?: 0L
                                val existingLastRev = existingCard.lastReviewedAt ?: 0L
                                val shouldUpdateProgress = effectiveProgress && (
                                    existingCard.status == CardStatus.NEW ||
                                    existingCard.reviewCount == 0 ||
                                    importedLastRev > existingLastRev
                                )
                                val updatedCard = existingCard.copy(
                                    front = incCard.front,
                                    back = incCard.back,
                                    notes = incCard.notes,
                                    categoryId = existingCard.categoryId ?: cardCatId,
                                    cardType = incCard.cardType,
                                    typeMetadataJson = incCard.typeMetadataJson ?: existingCard.typeMetadataJson,
                                    isFavorite = existingCard.isFavorite || incCard.isFavorite,
                                    cramDifficulty = if (shouldUpdateProgress) incCard.cramDifficulty else existingCard.cramDifficulty,
                                    cramReviewCount = if (shouldUpdateProgress) incCard.cramReviewCount else existingCard.cramReviewCount,
                                    lastCramStudiedAt = if (shouldUpdateProgress) incCard.lastCramStudiedAt else existingCard.lastCramStudiedAt,
                                    status = if (shouldUpdateProgress) incCard.status else existingCard.status,
                                    difficulty = if (shouldUpdateProgress) incCard.difficulty else existingCard.difficulty,
                                    stability = if (shouldUpdateProgress) incCard.stability else existingCard.stability,
                                    intervalDays = if (shouldUpdateProgress) incCard.intervalDays else existingCard.intervalDays,
                                    previousIntervalDays = if (shouldUpdateProgress) incCard.previousIntervalDays else existingCard.previousIntervalDays,
                                    learningStepIndex = if (shouldUpdateProgress) incCard.learningStepIndex else existingCard.learningStepIndex,
                                    reviewCount = if (shouldUpdateProgress) incCard.reviewCount else existingCard.reviewCount,
                                    correctCount = if (shouldUpdateProgress) incCard.correctCount else existingCard.correctCount,
                                    lapses = if (shouldUpdateProgress) incCard.lapses else existingCard.lapses,
                                    lastReviewedAt = if (shouldUpdateProgress) incCard.lastReviewedAt else existingCard.lastReviewedAt,
                                    dueAt = if (shouldUpdateProgress) incCard.dueAt else existingCard.dueAt,
                                    updatedAt = now
                                )
                                cardsToUpsert.add(updatedCard)
                                existingById[existingCard.id] = updatedCard
                                existingByKey[key] = updatedCard
                                cardIdRemap[incCard.id] = existingCard.id
                                cardsUpdated++

                                if (incomingImages.isNotEmpty()) {
                                    cardImageDao.deleteByCardId(existingCard.id)
                                    incomingImages.forEach { img ->
                                        imagesToUpsert.add(
                                            img.copy(
                                                id = UUID.randomUUID().toString(),
                                                cardId = existingCard.id
                                            )
                                        )
                                    }
                                }
                                if (effectiveProgress && incomingHistory.isNotEmpty()) {
                                    val existingHistoryKeys = historyDao.getByCardOnce(existingCard.id)
                                        .map { it.reviewedAt to it.rating }
                                        .toSet()
                                    incomingHistory.forEach { rev ->
                                        if ((rev.reviewedAt to rev.rating) !in existingHistoryKeys) {
                                            historyToInsert.add(
                                                rev.copy(
                                                    id = UUID.randomUUID().toString(),
                                                    cardId = existingCard.id,
                                                    deckId = targetDeckId
                                                )
                                            )
                                            reviewsImported++
                                        }
                                    }
                                }
                                return@forEachIndexed
                            }
                            ApkgDuplicateStrategy.IMPORT_SEPARATE -> Unit
                        }
                    }

                    val targetCardId = if (allExistingCardIds.add(incCard.id)) incCard.id else UUID.randomUUID().toString()
                    allExistingCardIds.add(targetCardId)
                    val newCard = CardEntity(
                        id = targetCardId,
                        deckId = targetDeckId,
                        front = incCard.front,
                        back = incCard.back,
                        notes = incCard.notes,
                        categoryId = cardCatId,
                        cardType = incCard.cardType,
                        typeMetadataJson = incCard.typeMetadataJson,
                        isFavorite = incCard.isFavorite,
                        cramDifficulty = if (effectiveProgress) incCard.cramDifficulty else CramDifficulty.NONE,
                        cramReviewCount = if (effectiveProgress) incCard.cramReviewCount else 0,
                        lastCramStudiedAt = if (effectiveProgress) incCard.lastCramStudiedAt else null,
                        status = if (effectiveProgress) incCard.status else CardStatus.NEW,
                        difficulty = if (effectiveProgress) incCard.difficulty else 5.0,
                        stability = if (effectiveProgress) incCard.stability else 0.0,
                        intervalDays = if (effectiveProgress) incCard.intervalDays else 0.0,
                        previousIntervalDays = if (effectiveProgress) incCard.previousIntervalDays else 0.0,
                        learningStepIndex = if (effectiveProgress) incCard.learningStepIndex else 0,
                        reviewCount = if (effectiveProgress) incCard.reviewCount else 0,
                        correctCount = if (effectiveProgress) incCard.correctCount else 0,
                        lapses = if (effectiveProgress) incCard.lapses else 0,
                        lastReviewedAt = if (effectiveProgress) incCard.lastReviewedAt else null,
                        dueAt = if (effectiveProgress) incCard.dueAt else null,
                        sortOrder = incCard.sortOrder,
                        createdAt = incCard.createdAt.takeIf { it > 0L } ?: now,
                        updatedAt = incCard.updatedAt.takeIf { it > 0L } ?: now,
                        deletedAt = null
                    )
                    cardsToUpsert.add(newCard)
                    if (existingCard == null) {
                        existingById[targetCardId] = newCard
                        existingByKey[key] = newCard
                    }
                    cardIdRemap[incCard.id] = targetCardId
                    totalCards++

                    incomingImages.forEach { img ->
                        imagesToUpsert.add(
                            img.copy(
                                id = UUID.randomUUID().toString(),
                                cardId = targetCardId
                            )
                        )
                    }
                    if (effectiveProgress) {
                        incomingHistory.forEach { rev ->
                            historyToInsert.add(
                                rev.copy(
                                    id = UUID.randomUUID().toString(),
                                    cardId = targetCardId,
                                    deckId = targetDeckId
                                )
                            )
                            reviewsImported++
                        }
                    }
                }

                if (cardsToUpsert.isNotEmpty()) {
                    cardsToUpsert.chunked(500).forEach { cardDao.upsertAll(it) }
                }
                if (imagesToUpsert.isNotEmpty()) {
                    imagesToUpsert.chunked(500).forEach { cardImageDao.upsertAll(it) }
                }
                if (historyToInsert.isNotEmpty()) {
                    historyToInsert.chunked(500).forEach { historyDao.upsertAll(it) }
                }
            }

            if (effectiveProgress && payload.cramSessions.isNotEmpty()) {
                val remappedSessions = payload.cramSessions.mapNotNull { sess ->
                    val newDeckId = deckIdRemap[sess.deckId] ?: return@mapNotNull null
                    sess.copy(deckId = newDeckId)
                }
                val remappedSessionIds = remappedSessions.map { it.id }.toSet()
                val remappedStates = payload.cramQuestionStates.mapNotNull { st ->
                    if (st.sessionId !in remappedSessionIds) return@mapNotNull null
                    val newCardId = cardIdRemap[st.cardId] ?: return@mapNotNull null
                    st.copy(cardId = newCardId)
                }
                if (remappedSessions.isNotEmpty()) {
                    mergeCramSessionsInTransaction(remappedSessions, remappedStates)
                }
            }

            if (activeNotes.isNotEmpty()) {
                val remappedNotes = activeNotes.mapNotNull { note ->
                    val newDeckId = deckIdRemap[note.deckId] ?: return@mapNotNull null
                    note.copy(deckId = newDeckId)
                }
                notesImported = mergeNotesInTransaction(remappedNotes)
            }

            mergeFsrsParameterSetsInTransaction(payload.fsrsParameterSets)
        }

        val modeLabel = if (effectiveProgress) "with progress" else "without progress"
        val notesDetail = if (notesImported > 0) " • $notesImported note(s)" else ""
        logActivity(
            type = ActivityType.APKG_IMPORTED,
            itemName = firstDeckTitle,
            deckId = firstDeckId,
            details = "RUSH (.rush) import • $totalCards cards imported$notesDetail • $duplicatesSkipped duplicates skipped • $cardsUpdated updated ($modeLabel)"
        )
        notifyMutated()
        val note = buildString {
            if (!inspected.manifest.includeProgress && includeProgress) {
                append("This .rush archive was exported without study progress; cards were imported as new.")
            } else if (effectiveProgress && (totalCards > 0 || cardsUpdated > 0)) {
                append("RUSH native metadata, FSRS scheduling, card types, categories, media, and notes were preserved.")
            }
            if (inspected.missingAttachmentCount > 0) {
                if (isNotEmpty()) append(" ")
                append("${inspected.missingAttachmentCount} note attachment(s) were missing in the archive.")
            }
        }.takeIf { it.isNotBlank() }

        return ApkgImportSummary(
            decksAdded = totalDecks,
            cardsAdded = totalCards,
            duplicatesSkipped = duplicatesSkipped,
            reviewsImported = reviewsImported,
            progressNote = note,
            cardsUpdated = cardsUpdated,
            categoriesRestored = categoriesRestored,
            notesImported = notesImported,
            noteAttachmentsRestored = inspected.restoredAttachmentCount,
            missingNoteAttachments = inspected.missingAttachmentCount,
            detectedType = DetectedPackageType.RUSH
        )
    }

    suspend fun previewApkgDuplicates(inputStream: InputStream): ApkgDuplicatePreview {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val packageResult = apkgManager.importApkgPackage(
            inputStream = inputStream,
            imageStorage = null,
            cacheDir = dir,
            includeProgress = false,
            noteAttachmentStorage = null
        )
        val importedDecks = packageResult.decks
        if (importedDecks.isEmpty() && packageResult.notes.isEmpty()) return ApkgDuplicatePreview(0, 0, 0)

        var totalCards = 0
        val duplicateRows = mutableListOf<ApkgDuplicateCard>()
        val existingCards = cardDao.getAllOnce()
        val duplicateIndex = ImportDuplicateDetector.index(existingCards.map { it.front to it.back })

        importedDecks.forEach { impDeck ->
            totalCards += impDeck.cards.size
            impDeck.cards.forEachIndexed { idx, c ->
                val match = duplicateIndex.findMatch(c.front, c.back)
                if (match != null) {
                    duplicateRows.add(
                        ApkgDuplicateCard(
                            key = "${impDeck.fullPathName}#$idx",
                            front = c.front,
                            back = c.back,
                            matchedFront = match.matchedFront,
                            matchedBack = match.matchedBack,
                            similarityPercent = match.similarityPercent
                        )
                    )
                }
                duplicateIndex.add(c.front, c.back)
            }
        }
        val attachmentRefs = packageResult.notes
            .flatMap { NoteRichCodec.extractAttachmentFileNames(NoteRichCodec.decode(it.contentJson)) }
            .distinct()
            .size
        return ApkgDuplicatePreview(
            totalCards = totalCards,
            duplicateCount = duplicateRows.size,
            deckCount = importedDecks.size,
            duplicates = duplicateRows,
            hasCategorizationMetadata = packageResult.categoryMetadata.hasCategorization,
            categorizedDeckCount = packageResult.categoryMetadata.deckCategories.size,
            categorizedCardCount = packageResult.categoryMetadata.cardCategories.size,
            noteCount = packageResult.notes.size,
            noteAttachmentCount = attachmentRefs
        )
    }

    suspend fun importApkg(
        inputStream: InputStream,
        includeProgress: Boolean = true,
        duplicateStrategy: ApkgDuplicateStrategy = ApkgDuplicateStrategy.KEEP_EXISTING,
        duplicateReviewKeys: Set<String>? = null,
        keepDuplicateKeys: Set<String> = emptySet(),
        includeCategorization: Boolean = true
    ): ApkgImportSummary {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val packageResult = apkgManager.importApkgPackage(
            inputStream = inputStream,
            imageStorage = imageStorage,
            cacheDir = dir,
            includeProgress = includeProgress,
            noteAttachmentStorage = noteAttachmentStorage
        )
        val importedDecks = packageResult.decks
        if (importedDecks.isEmpty() && packageResult.notes.isEmpty()) {
            return ApkgImportSummary(0, 0, 0, 0, null, 0, 0, 0)
        }

        var totalDecks = 0
        var totalCards = 0
        var cardsUpdated = 0
        var duplicatesSkipped = 0
        var reviewsImported = 0
        var categoriesRestored = 0
        var notesImported = 0
        var firstDeckId: String? = null
        var firstDeckTitle = "Anki Package"

        db.withTransaction {
            val now = System.currentTimeMillis()
            val existingDecks = deckDao.getAllOnce().toMutableList()
            val existingCategories = categoryDao.getAllOnce().toMutableList()
            val createdByPath = mutableMapOf<String, DeckEntity>()
            val categoryDefByLowerName = packageResult.categoryMetadata.categories
                .associateBy { it.name.trim().lowercase() }

            suspend fun resolveOrCreateCategoryId(rawName: String?): String? {
                if (!includeCategorization) return null
                val cleanName = rawName
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !it.equals("Uncategorized", ignoreCase = true) }
                    ?: return null
                val existingCat = existingCategories.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
                if (existingCat != null) return existingCat.id

                val def = categoryDefByLowerName[cleanName.lowercase()]
                val parentId = def?.parentName?.let { pName ->
                    if (!pName.equals(cleanName, ignoreCase = true)) resolveOrCreateCategoryId(pName) else null
                }
                val createdCat = CategoryEntity(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    parentCategoryId = parentId,
                    description = def?.description.orEmpty(),
                    colorHex = def?.colorHex?.takeIf { it.isNotBlank() } ?: "#7C4DFF",
                    sortOrder = existingCategories.size,
                    createdAt = now,
                    updatedAt = now
                )
                categoryDao.upsert(createdCat)
                existingCategories.add(createdCat)
                categoriesRestored++
                return createdCat.id
            }

            if (includeCategorization) {
                packageResult.categoryMetadata.categories.forEach { def ->
                    resolveOrCreateCategoryId(def.name)
                }
            }

            val createdByPathLower = mutableMapOf<String, DeckEntity>()
            val cardCategoryByKey = packageResult.categoryMetadata.cardCategories
                .associate { entry ->
                    Triple(
                        entry.deckPath.trim().lowercase(),
                        entry.front.trim().lowercase(),
                        entry.back.trim().lowercase()
                    ) to entry.categoryName
                }

            importedDecks.forEach { impDeck ->
                val resolvedCategoryId = resolveOrCreateCategoryId(impDeck.categoryName)

                val segments = impDeck.pathSegments.ifEmpty {
                    listOfNotNull(impDeck.mainDeckTitle, impDeck.title)
                }
                var currentParentId: String? = null
                var leafDeck: DeckEntity? = null

                segments.forEachIndexed { segIdx, segTitle ->
                    val pathKey = segments.take(segIdx + 1).joinToString("::")
                    val isLeaf = segIdx == segments.lastIndex
                    val cached = createdByPath[pathKey]
                    if (cached != null) {
                        currentParentId = cached.id
                        if (isLeaf) leafDeck = cached
                    } else {
                        val matchingExisting = existingDecks.firstOrNull {
                            it.parentDeckId == currentParentId && it.title.equals(segTitle, ignoreCase = true)
                        }
                        if (matchingExisting != null) {
                            val updatedLeaf = if (includeCategorization && isLeaf && matchingExisting.categoryId == null && resolvedCategoryId != null) {
                                matchingExisting.copy(categoryId = resolvedCategoryId, updatedAt = now).also {
                                    deckDao.upsert(it)
                                }
                            } else {
                                matchingExisting
                            }
                            createdByPath[pathKey] = updatedLeaf
                            createdByPathLower[pathKey.lowercase()] = updatedLeaf
                            currentParentId = updatedLeaf.id
                            if (isLeaf) leafDeck = updatedLeaf
                        } else {
                            val created = DeckEntity(
                                id = UUID.randomUUID().toString(),
                                title = segTitle,
                                description = if (isLeaf) "Imported from Anki (.apkg)" else "Imported Anki Deck",
                                categoryId = if (includeCategorization && isLeaf) resolvedCategoryId else null,
                                parentDeckId = currentParentId,
                                isMainDeck = !isLeaf,
                                sourceType = DeckSourceType.LOCAL,
                                createdAt = now,
                                updatedAt = now
                            )
                            deckDao.upsert(created)
                            existingDecks.add(created)
                            createdByPath[pathKey] = created
                            createdByPathLower[pathKey.lowercase()] = created
                            totalDecks++
                            currentParentId = created.id
                            if (isLeaf) leafDeck = created
                        }
                    }
                }

                val deck = leafDeck ?: return@forEach
                if (firstDeckId == null) {
                    firstDeckId = deck.id
                    firstDeckTitle = deck.title
                }

                val existingCardsByKey = cardDao.getByDeckOnce(deck.id)
                    .associateBy { it.front.trim().lowercase() to it.back.trim().lowercase() }
                    .toMutableMap()

                val cardEntities = mutableListOf<CardEntity>()
                val imageEntities = mutableListOf<CardImageEntity>()
                val historyEntities = mutableListOf<ReviewHistoryEntity>()

                impDeck.cards.forEachIndexed { idx, c ->
                    val reviewKey = "${impDeck.fullPathName}#$idx"
                    if (duplicateReviewKeys?.contains(reviewKey) == true && reviewKey !in keepDuplicateKeys) {
                        duplicatesSkipped++
                        return@forEachIndexed
                    }
                    val key = c.front.trim().lowercase() to c.back.trim().lowercase()
                    val cardCatId = if (includeCategorization) {
                        val cardCatName = cardCategoryByKey[Triple(impDeck.fullPathName.trim().lowercase(), key.first, key.second)]
                        resolveOrCreateCategoryId(cardCatName)
                    } else null
                    val existingCard = existingCardsByKey[key]

                    if (existingCard != null) {
                        val effectiveDuplicateStrategy = if (reviewKey in keepDuplicateKeys) {
                            ApkgDuplicateStrategy.IMPORT_SEPARATE
                        } else duplicateStrategy
                        when (effectiveDuplicateStrategy) {
                            ApkgDuplicateStrategy.KEEP_EXISTING -> {
                                if (includeCategorization && existingCard.categoryId == null && cardCatId != null) {
                                    cardDao.setCategory(existingCard.id, cardCatId, now)
                                }
                                duplicatesSkipped++
                                return@forEachIndexed
                            }
                            ApkgDuplicateStrategy.UPDATE_EXISTING -> {
                                val importedLastRev = c.lastReviewedAt ?: 0L
                                val existingLastRev = existingCard.lastReviewedAt ?: 0L
                                val shouldUpdateProgress = includeProgress && (
                                    existingCard.status == CardStatus.NEW ||
                                    existingCard.reviewCount == 0 ||
                                    importedLastRev > existingLastRev
                                )
                                val detectedImport = CardTypeDetector.detect(
                                    front = c.front,
                                    back = c.back,
                                    notes = existingCard.notes,
                                    existingMetadataJson = existingCard.typeMetadataJson,
                                    isClozeModel = ClozeParser.hasClozeSyntax(c.front),
                                    currentCardType = existingCard.cardType
                                )
                                val updatedCard = existingCard.copy(
                                    front = c.front,
                                    back = c.back,
                                    categoryId = existingCard.categoryId ?: cardCatId,
                                    cardType = detectedImport.cardType,
                                    typeMetadataJson = detectedImport.metadataJson,
                                    cramDifficulty = if (shouldUpdateProgress) c.cramDifficulty else existingCard.cramDifficulty,
                                    lastCramStudiedAt = if (shouldUpdateProgress && c.cramDifficulty != CramDifficulty.NONE) c.lastReviewedAt else existingCard.lastCramStudiedAt,
                                    status = if (shouldUpdateProgress) c.status else existingCard.status,
                                    intervalDays = if (shouldUpdateProgress) c.intervalDays else existingCard.intervalDays,
                                    stability = if (shouldUpdateProgress) c.stability else existingCard.stability,
                                    difficulty = if (shouldUpdateProgress) c.difficulty else existingCard.difficulty,
                                    dueAt = if (shouldUpdateProgress) c.dueAt else existingCard.dueAt,
                                    reviewCount = if (shouldUpdateProgress) c.reviewCount else existingCard.reviewCount,
                                    correctCount = if (shouldUpdateProgress) c.correctCount else existingCard.correctCount,
                                    lapses = if (shouldUpdateProgress) c.lapses else existingCard.lapses,
                                    lastReviewedAt = if (shouldUpdateProgress) c.lastReviewedAt else existingCard.lastReviewedAt,
                                    updatedAt = now
                                )
                                cardEntities.add(updatedCard)
                                existingCardsByKey[key] = updatedCard
                                cardsUpdated++

                                if (c.frontImageFiles.isNotEmpty() || c.backImageFiles.isNotEmpty()) {
                                    cardImageDao.deleteByCardId(existingCard.id)
                                    c.frontImageFiles.forEachIndexed { imgIdx, fileName ->
                                        imageEntities.add(
                                            CardImageEntity(
                                                id = UUID.randomUUID().toString(),
                                                cardId = existingCard.id,
                                                side = CardSide.FRONT,
                                                fileName = fileName,
                                                sortOrder = imgIdx,
                                                createdAt = now
                                            )
                                        )
                                    }
                                    c.backImageFiles.forEachIndexed { imgIdx, fileName ->
                                        imageEntities.add(
                                            CardImageEntity(
                                                id = UUID.randomUUID().toString(),
                                                cardId = existingCard.id,
                                                side = CardSide.BACK,
                                                fileName = fileName,
                                                sortOrder = imgIdx,
                                                createdAt = now
                                            )
                                        )
                                    }
                                }

                                if (includeProgress && c.revLogs.isNotEmpty()) {
                                    val existingHistoryKeys = historyDao.getByCardOnce(existingCard.id)
                                        .map { it.reviewedAt to it.rating }
                                        .toSet()
                                    c.revLogs.forEach { rl ->
                                        if ((rl.reviewedAtMs to rl.rating) !in existingHistoryKeys) {
                                            historyEntities.add(
                                                ReviewHistoryEntity(
                                                    id = UUID.randomUUID().toString(),
                                                    cardId = existingCard.id,
                                                    deckId = deck.id,
                                                    rating = rl.rating,
                                                    previousIntervalDays = rl.previousIntervalDays,
                                                    newIntervalDays = rl.newIntervalDays,
                                                    dueAt = c.dueAt ?: (rl.reviewedAtMs + (rl.newIntervalDays * 86_400_000.0).toLong()),
                                                    difficultyAfter = rl.difficultyAfter,
                                                    stabilityAfter = rl.stabilityAfter,
                                                    reviewedAt = rl.reviewedAtMs,
                                                    sessionId = "apkg_import_${deck.id}",
                                                    reviewType = ReviewType.SCHEDULED,
                                                    schedulerVersion = FsrsParameterSetEntity.DEFAULT_SCHEDULER_VERSION,
                                                    parameterSetId = FsrsParameterSetEntity.DEFAULT_PARAMETER_SET_ID
                                                )
                                            )
                                            reviewsImported++
                                        }
                                    }
                                }
                                return@forEachIndexed
                            }
                            ApkgDuplicateStrategy.IMPORT_SEPARATE -> {
                                // Proceed to insert a new separate card below
                            }
                        }
                    }

                    val cardId = UUID.randomUUID().toString()
                    val detectedNew = CardTypeDetector.detect(
                        front = c.front,
                        back = c.back,
                        isClozeModel = ClozeParser.hasClozeSyntax(c.front)
                    )
                    val newCard = CardEntity(
                        id = cardId,
                        deckId = deck.id,
                        front = c.front,
                        back = c.back,
                        categoryId = cardCatId,
                        cardType = detectedNew.cardType,
                        typeMetadataJson = detectedNew.metadataJson,
                        cramDifficulty = if (includeProgress) c.cramDifficulty else CramDifficulty.NONE,
                        lastCramStudiedAt = if (includeProgress && c.cramDifficulty != CramDifficulty.NONE) c.lastReviewedAt else null,
                        status = if (includeProgress) c.status else CardStatus.NEW,
                        intervalDays = if (includeProgress) c.intervalDays else 0.0,
                        stability = if (includeProgress) c.stability else 0.0,
                        difficulty = if (includeProgress) c.difficulty else 5.0,
                        dueAt = if (includeProgress) c.dueAt else null,
                        reviewCount = if (includeProgress) c.reviewCount else 0,
                        correctCount = if (includeProgress) c.correctCount else 0,
                        lapses = if (includeProgress) c.lapses else 0,
                        lastReviewedAt = if (includeProgress) c.lastReviewedAt else null,
                        sortOrder = idx,
                        createdAt = now,
                        updatedAt = now
                    )
                    cardEntities.add(newCard)
                    if (existingCard == null) {
                        existingCardsByKey[key] = newCard
                    }
                    totalCards++

                    c.frontImageFiles.forEachIndexed { imgIdx, fileName ->
                        imageEntities.add(
                            CardImageEntity(
                                id = UUID.randomUUID().toString(),
                                cardId = cardId,
                                side = CardSide.FRONT,
                                fileName = fileName,
                                sortOrder = imgIdx,
                                createdAt = now
                            )
                        )
                    }
                    c.backImageFiles.forEachIndexed { imgIdx, fileName ->
                        imageEntities.add(
                            CardImageEntity(
                                id = UUID.randomUUID().toString(),
                                cardId = cardId,
                                side = CardSide.BACK,
                                fileName = fileName,
                                sortOrder = imgIdx,
                                createdAt = now
                            )
                        )
                    }
                    if (includeProgress) {
                        c.revLogs.forEach { rl ->
                            historyEntities.add(
                                ReviewHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    cardId = cardId,
                                    deckId = deck.id,
                                    rating = rl.rating,
                                    previousIntervalDays = rl.previousIntervalDays,
                                    newIntervalDays = rl.newIntervalDays,
                                    dueAt = c.dueAt ?: (rl.reviewedAtMs + (rl.newIntervalDays * 86_400_000.0).toLong()),
                                    difficultyAfter = rl.difficultyAfter,
                                    stabilityAfter = rl.stabilityAfter,
                                    reviewedAt = rl.reviewedAtMs,
                                    sessionId = "apkg_import_${deck.id}",
                                    reviewType = ReviewType.SCHEDULED,
                                    schedulerVersion = FsrsParameterSetEntity.DEFAULT_SCHEDULER_VERSION,
                                    parameterSetId = FsrsParameterSetEntity.DEFAULT_PARAMETER_SET_ID
                                )
                            )
                            reviewsImported++
                        }
                    }
                }
                cardEntities.chunked(500).forEach { cardDao.upsertAll(it) }
                if (imageEntities.isNotEmpty()) {
                    imageEntities.chunked(500).forEach { cardImageDao.upsertAll(it) }
                }
                if (historyEntities.isNotEmpty()) {
                    historyEntities.chunked(500).forEach { historyDao.upsertAll(it) }
                }
            }

            if (packageResult.notes.isNotEmpty()) {
                val existingHashesByDeck = mutableMapOf<String, MutableSet<String>>()
                val existingNotesByIdByDeck = mutableMapOf<String, MutableMap<String, DeckNoteEntity>>()
                val existingCountByDeck = mutableMapOf<String, Int>()
                val notesToUpsert = mutableListOf<DeckNoteEntity>()

                val existingPathLookup = existingDecks.associateBy { existingDeck ->
                    DeckOrganizer.buildBreadcrumbs(existingDeck.id, existingDecks)
                        .joinToString("::") { it.title.trim() }
                        .lowercase()
                }.toMutableMap()

                suspend fun ensureNoteTargetDeck(deckPath: String): DeckEntity? {
                    val cleanPath = deckPath.trim()
                    if (cleanPath.isBlank()) return null
                    val normalized = cleanPath.lowercase()
                    val leafTitle = cleanPath.substringAfterLast("::").trim()
                    val direct = createdByPath[cleanPath]
                        ?: createdByPathLower[normalized]
                        ?: existingPathLookup[normalized]
                        ?: existingDecks.firstOrNull { it.title.equals(leafTitle, ignoreCase = true) }
                    if (direct != null) return direct

                    val segments = cleanPath.split("::").map { it.trim() }.filter { it.isNotBlank() }
                    if (segments.isEmpty()) return null
                    var parentId: String? = null
                    var leaf: DeckEntity? = null
                    val resolvedCategoryId = resolveOrCreateCategoryId(
                        packageResult.categoryMetadata.deckCategories[cleanPath]
                    )
                    segments.forEachIndexed { segIdx, segTitle ->
                        val pathKey = segments.take(segIdx + 1).joinToString("::")
                        val isLeaf = segIdx == segments.lastIndex
                        val existing = createdByPath[pathKey]
                            ?: existingDecks.firstOrNull {
                                it.parentDeckId == parentId && it.title.equals(segTitle, ignoreCase = true)
                            }
                        if (existing != null) {
                            createdByPath[pathKey] = existing
                            createdByPathLower[pathKey.lowercase()] = existing
                            parentId = existing.id
                            if (isLeaf) leaf = existing
                        } else {
                            val created = DeckEntity(
                                id = UUID.randomUUID().toString(),
                                title = segTitle,
                                description = if (isLeaf) "Imported from Anki (.apkg)" else "Imported Anki Deck",
                                categoryId = if (includeCategorization && isLeaf) resolvedCategoryId else null,
                                parentDeckId = parentId,
                                isMainDeck = !isLeaf,
                                sourceType = DeckSourceType.LOCAL,
                                createdAt = now,
                                updatedAt = now
                            )
                            deckDao.upsert(created)
                            existingDecks.add(created)
                            createdByPath[pathKey] = created
                            createdByPathLower[pathKey.lowercase()] = created
                            existingPathLookup[pathKey.lowercase()] = created
                            totalDecks++
                            parentId = created.id
                            if (isLeaf) leaf = created
                        }
                    }
                    if (firstDeckId == null && leaf != null) {
                        firstDeckId = leaf?.id
                        firstDeckTitle = leaf?.title ?: firstDeckTitle
                    }
                    return leaf
                }

                packageResult.notes.forEach { impNote ->
                    val targetDeck = ensureNoteTargetDeck(impNote.deckPath) ?: return@forEach

                    val hashSet = existingHashesByDeck.getOrPut(targetDeck.id) {
                        val currentNotes = noteDao.getByDeckOnce(targetDeck.id)
                        existingCountByDeck[targetDeck.id] = currentNotes.size
                        existingNotesByIdByDeck[targetDeck.id] = currentNotes.associateBy { it.id }.toMutableMap()
                        currentNotes.map { n ->
                            n.contentHash.ifBlank { NoteRichCodec.computeContentHash(n.title, NoteRichCodec.decode(n.contentJson)) }
                        }.toMutableSet()
                    }
                    val byIdMap = existingNotesByIdByDeck.getOrPut(targetDeck.id) { mutableMapOf() }

                    val doc = NoteRichCodec.decode(impNote.contentJson)
                    val cleanTitle = impNote.title.trim().ifBlank { "Untitled Note" }
                    val computedHash = impNote.contentHash.ifBlank { NoteRichCodec.computeContentHash(cleanTitle, doc) }
                    val existingSameId = impNote.id.takeIf { it.isNotBlank() }?.let { byIdMap[it] }

                    if (existingSameId != null) {
                        val incomingUpdatedAt = impNote.updatedAt.takeIf { it > 0L } ?: now
                        if (incomingUpdatedAt > existingSameId.updatedAt && existingSameId.contentHash != computedHash) {
                            val updatedNote = existingSameId.copy(
                                title = cleanTitle,
                                contentJson = NoteRichCodec.encode(doc),
                                plainTextPreview = NoteRichCodec.buildPlainTextPreview(doc),
                                contentHash = computedHash,
                                updatedAt = incomingUpdatedAt
                            )
                            notesToUpsert.add(updatedNote)
                            byIdMap[updatedNote.id] = updatedNote
                            hashSet.add(computedHash)
                            notesImported++
                        }
                    } else if (hashSet.add(computedHash)) {
                        val nextOrder = existingCountByDeck[targetDeck.id] ?: 0
                        existingCountByDeck[targetDeck.id] = nextOrder + 1
                        val newNote = DeckNoteEntity(
                            id = impNote.id.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                            deckId = targetDeck.id,
                            title = cleanTitle,
                            contentJson = NoteRichCodec.encode(doc),
                            plainTextPreview = NoteRichCodec.buildPlainTextPreview(doc),
                            contentHash = computedHash,
                            sortOrder = nextOrder,
                            createdAt = impNote.createdAt.takeIf { it > 0L } ?: now,
                            updatedAt = impNote.updatedAt.takeIf { it > 0L } ?: now
                        )
                        notesToUpsert.add(newNote)
                        byIdMap[newNote.id] = newNote
                        notesImported++
                    }
                }
                if (notesToUpsert.isNotEmpty()) {
                    notesToUpsert.chunked(200).forEach { noteDao.upsertAll(it) }
                }
            }
        }
        val modeLabel = if (includeProgress) "with progress" else "without progress"
        val notesDetail = if (notesImported > 0) " • $notesImported note(s)" else ""
        logActivity(
            type = ActivityType.APKG_IMPORTED,
            itemName = firstDeckTitle,
            deckId = firstDeckId,
            details = "APKG import • $totalCards cards imported$notesDetail • $duplicatesSkipped duplicates skipped • $cardsUpdated updated ($modeLabel)"
        )
        notifyMutated()
        val note = buildString {
            if (includeProgress && reviewsImported == 0 && (totalCards > 0 || cardsUpdated > 0)) {
                append("Anki scheduling intervals were mapped to FSRS; no revlog entries were present in this .apkg.")
            } else if (includeProgress && (totalCards > 0 || cardsUpdated > 0)) {
                append("Anki SM-2 ease & intervals were converted to FSRS scheduling.")
            }
            if (packageResult.missingAttachmentCount > 0) {
                if (isNotEmpty()) append(" ")
                append("${packageResult.missingAttachmentCount} note attachment(s) could not be restored (missing or corrupted).")
            }
        }.takeIf { it.isNotBlank() }
        return ApkgImportSummary(
            decksAdded = totalDecks,
            cardsAdded = totalCards,
            duplicatesSkipped = duplicatesSkipped,
            reviewsImported = reviewsImported,
            progressNote = note,
            cardsUpdated = cardsUpdated,
            categoriesRestored = categoriesRestored,
            notesImported = notesImported,
            noteAttachmentsRestored = packageResult.restoredAttachmentCount,
            missingNoteAttachments = packageResult.missingAttachmentCount
        )
    }

    suspend fun renameDeck(deckId: String, newTitle: String) {
        if (newTitle.isNotBlank()) {
            deckDao.rename(deckId, newTitle.trim())
            notifyMutated()
        }
    }

    suspend fun toggleDeckFavorite(deckId: String, isFavorite: Boolean) {
        deckDao.setFavorite(deckId, isFavorite)
        notifyMutated()
    }
    suspend fun setDeckPinned(deckId: String, isPinned: Boolean) {
        deckDao.setPinned(deckId, isPinned)
        notifyMutated()
    }
    suspend fun setDeckArchived(deckId: String, isArchived: Boolean) {
        deckDao.setArchived(deckId, isArchived)
        notifyMutated()
    }
    suspend fun assignDeckCategory(deckId: String, categoryId: String?) {
        deckDao.assignCategory(deckId, categoryId)
        notifyMutated()
    }

    suspend fun assignDeckCategorization(
        deckId: String,
        programCategoryId: String?,
        courseCategoryId: String?,
        topicCategoryId: String?
    ) {
        val legacyCategoryId = topicCategoryId ?: courseCategoryId ?: programCategoryId
        deckDao.assignAcademicCategorization(
            id = deckId,
            categoryId = legacyCategoryId,
            programCategoryId = programCategoryId,
            courseCategoryId = courseCategoryId,
            topicCategoryId = topicCategoryId
        )
        notifyMutated()
    }

    suspend fun softDeleteDeck(deckId: String): Long {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val allDecks = deckDao.getAllOnce()
            val scopeIds = DeckOrganizer.collectDescendantDeckIds(deckId, allDecks)
            scopeIds.forEach { id ->
                deckDao.setDeletedAt(id, now)
                cardDao.setDeletedAtForDeck(id, now)
                noteDao.setDeletedAtForDeck(id, now)
            }
        }
        notifyMutated()
        return now
    }

    suspend fun restoreDeck(deckId: String) {
        db.withTransaction {
            val queue = ArrayDeque<String>()
            val visited = HashSet<String>()
            queue.add(deckId)
            visited.add(deckId)
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                deckDao.setDeletedAt(id, null)
                cardDao.setDeletedAtForDeck(id, null)
                noteDao.setDeletedAtForDeck(id, null)
                deckDao.setDeletedAtForParent(id, null)
                deckDao.getSubdecksOnce(id).forEach { child ->
                    if (visited.add(child.id)) queue.add(child.id)
                }
            }
        }
    }

    suspend fun permanentlyDeleteDeck(deckId: String) {
        deckDao.deleteById(deckId)
        val referenced = cardImageDao.getAllOnce().map { it.fileName }.toSet()
        imageStorage?.cleanupUnreferenced(referenced)
        cleanupUnreferencedNoteAttachments()
        notifyMutated()
    }

    suspend fun emptyTrash(): EmptyTrashResult {
        val result = db.withTransaction {
            val cardsRemoved = cardDao.permanentlyDeleteAllTrashed()
            noteDao.permanentlyDeleteAllTrashed()
            val decksRemoved = deckDao.permanentlyDeleteAllTrashed()
            val categoriesRemoved = categoryDao.permanentlyDeleteAllTrashed()
            EmptyTrashResult(
                decksDeleted = decksRemoved,
                cardsDeleted = cardsRemoved,
                categoriesDeleted = categoriesRemoved
            )
        }
        val referenced = cardImageDao.getAllOnce().map { it.fileName }.toSet()
        imageStorage?.cleanupUnreferenced(referenced)
        cleanupUnreferencedNoteAttachments()
        notifyMutated()
        return result
    }

    suspend fun addCard(
        deckId: String,
        front: String,
        back: String,
        notes: String = "",
        explicitCardType: CardType? = null,
        manualOverride: Boolean = false,
        mcqMetadata: McqMetadata? = null
    ): CardEntity {
        val now = System.currentTimeMillis()
        val existingCount = cardDao.getByDeckOnce(deckId).size
        val trimmedFront = front.trim()
        val trimmedBack = back.trim()
        val trimmedNotes = notes.trim()
        val detection = CardTypeDetector.detect(
            front = trimmedFront,
            back = trimmedBack,
            notes = trimmedNotes,
            explicitCardType = explicitCardType,
            existingMetadataJson = CardTypeDetector.encodeMetadata(mcqMetadata, manualOverride),
            isClozeModel = explicitCardType == CardType.CLOZE || ClozeParser.hasClozeSyntax(trimmedFront),
            currentCardType = explicitCardType ?: CardType.BASIC,
            manualOverride = manualOverride,
            overrideMcqMetadata = mcqMetadata
        )
        val card = CardEntity(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            front = trimmedFront,
            back = trimmedBack,
            notes = trimmedNotes,
            cardType = detection.cardType,
            typeMetadataJson = detection.metadataJson,
            sortOrder = existingCount,
            createdAt = now,
            updatedAt = now
        )
        cardDao.upsert(card)
        logActivity(ActivityType.CARD_ADDED, card.front, deckId = deckId)
        notifyMutated()
        return card
    }

    suspend fun updateCardContent(
        card: CardEntity,
        newFront: String,
        newBack: String,
        newNotes: String = card.notes,
        newDeckId: String = card.deckId,
        resetScheduling: Boolean = false,
        explicitCardType: CardType? = null,
        manualOverride: Boolean? = null,
        mcqMetadata: McqMetadata? = null
    ): CardEntity {
        val now = System.currentTimeMillis()
        val trimmedFront = newFront.trim()
        val trimmedBack = newBack.trim()
        val trimmedNotes = newNotes.trim()
        val resolvedManual = manualOverride ?: CardTypeDetector.isManualOverride(card.typeMetadataJson)
        val detection = CardTypeDetector.detect(
            front = trimmedFront,
            back = trimmedBack,
            notes = trimmedNotes,
            explicitCardType = explicitCardType,
            existingMetadataJson = card.typeMetadataJson,
            isClozeModel = (explicitCardType == CardType.CLOZE) || (!resolvedManual && explicitCardType == null && ClozeParser.hasClozeSyntax(trimmedFront)),
            currentCardType = explicitCardType ?: card.cardType,
            manualOverride = resolvedManual,
            overrideMcqMetadata = mcqMetadata
        )
        val updated = if (resetScheduling) {
            card.copy(
                deckId = newDeckId,
                front = trimmedFront,
                back = trimmedBack,
                notes = trimmedNotes,
                cardType = detection.cardType,
                typeMetadataJson = detection.metadataJson,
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
                dueAt = null,
                updatedAt = now
            )
        } else {
            card.copy(
                deckId = newDeckId,
                front = trimmedFront,
                back = trimmedBack,
                notes = trimmedNotes,
                cardType = detection.cardType,
                typeMetadataJson = detection.metadataJson,
                updatedAt = now
            )
        }
        db.withTransaction {
            cardDao.insertIgnore(listOf(updated))
            cardDao.updateAll(listOf(updated))
        }
        logActivity(ActivityType.CARD_EDITED, updated.front, deckId = newDeckId)
        notifyMutated()
        return updated
    }

    suspend fun duplicateCard(card: CardEntity): CardEntity {
        val created = db.withTransaction {
            val now = System.currentTimeMillis()
            val count = cardDao.getByDeckOnce(card.deckId).size
            val newId = UUID.randomUUID().toString()
            val copy = CardEntity(
                id = newId,
                deckId = card.deckId,
                front = card.front,
                back = card.back,
                notes = card.notes,
                categoryId = card.categoryId,
                cardType = card.cardType,
                typeMetadataJson = card.typeMetadataJson,
                sortOrder = count,
                createdAt = now,
                updatedAt = now
            )
            cardDao.upsert(copy)
            val imgs = cardImageDao.getByCardOnce(card.id)
            if (imgs.isNotEmpty()) {
                cardImageDao.upsertAll(
                    imgs.map {
                        it.copy(
                            id = UUID.randomUUID().toString(),
                            cardId = newId,
                            createdAt = now
                        )
                    }
                )
            }
            copy
        }
        notifyMutated()
        return created
    }

    suspend fun attachImageToCard(cardId: String, side: CardSide, uri: Uri): CardImageEntity {
        val storage = imageStorage ?: error("Image storage unavailable")
        val fileName = storage.saveFromUri(uri)
        val existing = cardImageDao.getByCardOnce(cardId).filter { it.side == side }
        val entity = CardImageEntity(
            id = UUID.randomUUID().toString(),
            cardId = cardId,
            side = side,
            fileName = fileName,
            sortOrder = existing.size
        )
        cardImageDao.upsert(entity)
        notifyMutated()
        return entity
    }

    suspend fun removeCardImage(image: CardImageEntity) {
        cardImageDao.deleteById(image.id)
        notifyMutated()
    }

    suspend fun toggleCardFavorite(cardId: String, isFavorite: Boolean) {
        cardDao.setFavorite(cardId, isFavorite)
        notifyMutated()
    }
    suspend fun recordCramPractice(cardId: String) {
        cardDao.recordCramPractice(cardId)
        notifyMutated()
    }
    suspend fun moveCardsToDeck(cardIds: List<String>, targetDeckId: String) {
        moveCardsToDeckTracked(cardIds, targetDeckId)
    }

    suspend fun moveCardsToDeckTracked(
        cardIds: List<String>,
        targetDeckId: String
    ): UndoableAction.MoveCards? {
        val distinctIds = cardIds.distinct()
        if (distinctIds.isEmpty() || targetDeckId.isBlank()) return null
        val targetDeck = deckDao.getById(targetDeckId) ?: return null
        if (targetDeck.deletedAt != null) return null
        val now = System.currentTimeMillis()
        val action = db.withTransaction {
            val beforeCards = distinctIds.chunked(900)
                .flatMap { cardDao.getByIdsIncludingDeleted(it) }
                .filter { it.deletedAt == null && it.deckId != targetDeckId }
            if (beforeCards.isEmpty()) return@withTransaction null
            val movingIds = beforeCards.map { it.id }
            val beforeHistory = movingIds.chunked(900)
                .flatMap { historyDao.getByCardIdsIncludingDeleted(it) }
            movingIds.chunked(500).forEach { chunk ->
                cardDao.moveCardsToDeck(chunk, targetDeckId, now)
                historyDao.moveCardsToDeck(chunk, targetDeckId)
            }
            val afterCards = beforeCards.map { it.copy(deckId = targetDeckId, updatedAt = now) }
            val afterHistory = beforeHistory.map { it.copy(deckId = targetDeckId) }
            UndoableAction.MoveCards(
                beforeCards = beforeCards,
                afterCards = afterCards,
                beforeHistory = beforeHistory,
                afterHistory = afterHistory
            )
        }
        if (action != null) notifyMutated()
        return action
    }

    suspend fun softDeleteCards(cardIds: List<String>) {
        softDeleteCardsBatchTracked(cardIds)
    }

    suspend fun softDeleteCard(cardId: String) {
        cardDao.setDeletedAt(cardId, System.currentTimeMillis())
        notifyMutated()
    }
    suspend fun restoreCard(cardId: String) {
        cardDao.setDeletedAt(cardId, null)
        notifyMutated()
    }
    suspend fun permanentlyDeleteCard(cardId: String) {
        cardDao.deleteById(cardId)
        val referenced = cardImageDao.getAllOnce().map { it.fileName }.toSet()
        imageStorage?.cleanupUnreferenced(referenced)
        notifyMutated()
    }

    suspend fun recordReview(
        card: CardEntity,
        rating: ReviewRating,
        settings: SchedulingSettings,
        sessionId: String,
        durationMs: Long = 0L,
        reviewType: ReviewType = ReviewType.SCHEDULED,
        previousHistoryIdToReplace: String? = null
    ): UndoableAction.ReviewAction {
        val now = System.currentTimeMillis()
        val deck = deckDao.getById(card.deckId)
        val activeParameterSet = ensureDefaultFsrsParameterSet()
        // Keep personalized parameter sets inactive/unapplied for now; only use active
        // DEFAULT weights and never record a personalized ID when default weights ran.
        val canUseActiveSet = activeParameterSet.source == FsrsParameterSetSource.DEFAULT &&
            activeParameterSet.parameters.size == 21 &&
            activeParameterSet.parameters.all { it.isFinite() }
        val effectiveWeights = if (canUseActiveSet) {
            FsrsScheduler.resolveEffectiveWeights(activeParameterSet.parameters)
        } else {
            FsrsScheduler.resolveEffectiveWeights(null)
        }
        val usedDefault = FsrsScheduler.isDefaultWeights(effectiveWeights)
        val loggedSchedulerVersion = if (canUseActiveSet && !usedDefault) {
            activeParameterSet.schedulerVersion
        } else {
            FsrsParameterSetEntity.DEFAULT_SCHEDULER_VERSION
        }
        val loggedParameterSetId = if (canUseActiveSet && !usedDefault) {
            activeParameterSet.parameterSetId
        } else {
            FsrsParameterSetEntity.DEFAULT_PARAMETER_SET_ID
        }
        val outcome = FsrsScheduler.schedule(card, rating, settings, now, weights = effectiveWeights)
        val historyEntry = ReviewHistoryEntity(
            id = UUID.randomUUID().toString(),
            cardId = card.id,
            deckId = card.deckId,
            rating = rating,
            previousIntervalDays = card.intervalDays,
            newIntervalDays = outcome.intervalDays,
            dueAt = outcome.nextDueAt,
            difficultyAfter = outcome.updatedCard.difficulty,
            stabilityAfter = outcome.updatedCard.stability,
            reviewedAt = now,
            sessionId = sessionId,
            durationMs = durationMs,
            reviewType = reviewType,
            schedulerVersion = loggedSchedulerVersion,
            parameterSetId = loggedParameterSetId
        )
        db.withTransaction {
            if (!previousHistoryIdToReplace.isNullOrBlank()) {
                historyDao.setDeletedAt(previousHistoryIdToReplace, now)
            }
            cardDao.upsert(outcome.updatedCard)
            deckDao.updateLastStudied(card.deckId, now)
            deck?.parentDeckId?.let { parentId -> deckDao.updateLastStudied(parentId, now) }
            historyDao.insert(historyEntry)
        }
        studyHook.onCardReviewed(outcome.updatedCard, rating)
        notifyMutated()
        return UndoableAction.ReviewAction(
            previousCardState = card,
            updatedCardState = outcome.updatedCard,
            previousDeckLastStudied = deck?.lastStudiedAt,
            newDeckLastStudied = now,
            historyEntry = historyEntry
        )
    }

    suspend fun applyUndo(action: UndoableAction) {
        db.withTransaction {
            when (action) {
                is UndoableAction.ReviewAction -> {
                    if (deckDao.getById(action.previousCardState.deckId) != null) {
                        cardDao.insertIgnore(listOf(action.previousCardState))
                        cardDao.updateAll(listOf(action.previousCardState))
                    }
                    deckDao.updateLastStudied(action.previousCardState.deckId, action.previousDeckLastStudied)
                    action.parentDeckId?.let { parentId ->
                        deckDao.updateLastStudied(parentId, action.previousParentDeckLastStudied)
                    }
                    historyDao.setDeletedAt(action.historyEntry.id, System.currentTimeMillis())
                }
                is UndoableAction.ToggleDeckFavorite -> deckDao.setFavorite(action.deckId, action.previousFavorite)
                is UndoableAction.ToggleCardFavorite -> cardDao.setFavorite(action.cardId, action.previousFavorite)
                is UndoableAction.SoftDeleteDeck -> restoreDeck(action.deckId)
                is UndoableAction.SoftDeleteCard -> cardDao.setDeletedAt(action.cardId, null)
                is UndoableAction.CreateCard -> {
                    cardImageDao.deleteByCardId(action.card.id)
                    cardDao.deleteById(action.card.id)
                }
                is UndoableAction.UpdateCards -> {
                    restoreCardsSnapshot(
                        targetCards = action.beforeCards,
                        targetImages = action.beforeImages,
                        otherCardIds = action.afterCards.map { it.id },
                        includeImages = action.includeImages
                    )
                }
                is UndoableAction.MoveCards -> {
                    restoreMovedCardsSnapshot(
                        targetCards = action.beforeCards,
                        targetHistory = action.beforeHistory
                    )
                }
                is UndoableAction.CreateDeck -> {
                    val allDecks = deckDao.getAllOnce()
                    val scopeIds = DeckOrganizer.collectDescendantDeckIds(action.deck.id, allDecks)
                    scopeIds.forEach { dId ->
                        val cIds = cardDao.getByDeckOnce(dId).map { it.id }
                        if (cIds.isNotEmpty()) {
                            cardImageDao.deleteByCardIds(cIds)
                            cardDao.deleteByIds(cIds)
                        }
                    }
                    deckDao.deleteByIds(scopeIds)
                }
                is UndoableAction.UpdateDecks -> {
                    restoreDecksSnapshot(action.beforeDecks)
                }
                is UndoableAction.SoftDeleteDecksBatch -> {
                    restoreSoftDeletedDecksBatch(
                        targetDecks = action.beforeDecks,
                        targetCards = action.beforeCards
                    )
                }
                is UndoableAction.SoftDeleteCardsBatch -> {
                    restoreCardsSnapshot(
                        targetCards = action.beforeCards,
                        targetImages = emptyList(),
                        otherCardIds = emptyList(),
                        includeImages = false
                    )
                }
                is UndoableAction.CategoryMutation -> {
                    applyCategoryMutationState(
                        targetCategory = action.beforeCategory,
                        removeCategoryId = action.afterCategory?.id,
                        affectedDecks = action.beforeAffectedDecks
                    )
                }
            }
        }
        notifyMutated()
    }

    suspend fun applyRedo(action: UndoableAction) {
        db.withTransaction {
            when (action) {
                is UndoableAction.ReviewAction -> {
                    if (deckDao.getById(action.updatedCardState.deckId) != null) {
                        cardDao.insertIgnore(listOf(action.updatedCardState))
                        cardDao.updateAll(listOf(action.updatedCardState))
                    }
                    deckDao.updateLastStudied(action.updatedCardState.deckId, action.newDeckLastStudied)
                    action.parentDeckId?.let { parentId ->
                        deckDao.updateLastStudied(parentId, action.newDeckLastStudied)
                    }
                    historyDao.setDeletedAt(action.historyEntry.id, null)
                }
                is UndoableAction.ToggleDeckFavorite -> deckDao.setFavorite(action.deckId, !action.previousFavorite)
                is UndoableAction.ToggleCardFavorite -> cardDao.setFavorite(action.cardId, !action.previousFavorite)
                is UndoableAction.SoftDeleteDeck -> softDeleteDeck(action.deckId)
                is UndoableAction.SoftDeleteCard -> cardDao.setDeletedAt(action.cardId, action.deletedAt)
                is UndoableAction.CreateCard -> {
                    if (deckDao.getById(action.card.deckId) != null) {
                        val validCategoryId = action.card.categoryId?.takeIf { categoryDao.getById(it) != null }
                        val cardToRestore = action.card.copy(categoryId = validCategoryId)
                        cardDao.insertIgnore(listOf(cardToRestore))
                        cardDao.updateAll(listOf(cardToRestore))
                        cardImageDao.deleteByCardId(cardToRestore.id)
                        if (action.images.isNotEmpty()) {
                            cardImageDao.insertIgnore(action.images)
                            cardImageDao.updateAll(action.images)
                        }
                    }
                }
                is UndoableAction.UpdateCards -> {
                    restoreCardsSnapshot(
                        targetCards = action.afterCards,
                        targetImages = action.afterImages,
                        otherCardIds = action.beforeCards.map { it.id },
                        includeImages = action.includeImages
                    )
                }
                is UndoableAction.MoveCards -> {
                    restoreMovedCardsSnapshot(
                        targetCards = action.afterCards,
                        targetHistory = action.afterHistory
                    )
                }
                is UndoableAction.CreateDeck -> {
                    val validParentId = action.deck.parentDeckId?.takeIf { deckDao.getById(it) != null }
                    val validCategoryId = action.deck.categoryId?.takeIf { categoryDao.getById(it) != null }
                    val validProgramId = action.deck.programCategoryId?.takeIf { categoryDao.getById(it) != null }
                    val validCourseId = action.deck.courseCategoryId?.takeIf { categoryDao.getById(it) != null }
                    val validTopicId = action.deck.topicCategoryId?.takeIf { categoryDao.getById(it) != null }
                    val deckToRestore = action.deck.copy(
                        parentDeckId = validParentId,
                        categoryId = validCategoryId,
                        programCategoryId = validProgramId,
                        courseCategoryId = validCourseId,
                        topicCategoryId = validTopicId
                    )
                    deckDao.insertIgnore(listOf(deckToRestore))
                    deckDao.updateAll(listOf(deckToRestore))
                }
                is UndoableAction.UpdateDecks -> {
                    restoreDecksSnapshot(action.afterDecks)
                }
                is UndoableAction.SoftDeleteDecksBatch -> {
                    restoreSoftDeletedDecksBatch(
                        targetDecks = action.afterDecks,
                        targetCards = action.afterCards
                    )
                }
                is UndoableAction.SoftDeleteCardsBatch -> {
                    restoreCardsSnapshot(
                        targetCards = action.afterCards,
                        targetImages = emptyList(),
                        otherCardIds = emptyList(),
                        includeImages = false
                    )
                }
                is UndoableAction.CategoryMutation -> {
                    applyCategoryMutationState(
                        targetCategory = action.afterCategory,
                        removeCategoryId = action.beforeCategory?.id,
                        affectedDecks = action.afterAffectedDecks
                    )
                }
            }
        }
        notifyMutated()
    }

    private suspend fun restoreCardsSnapshot(
        targetCards: List<CardEntity>,
        targetImages: List<CardImageEntity>,
        otherCardIds: List<String>,
        includeImages: Boolean
    ) {
        if (targetCards.isNotEmpty()) {
            val validDeckIds = deckDao.getByIds(targetCards.map { it.deckId }.distinct())
                .map { it.id }
                .toSet()
            val existingCategoryIds = targetCards.mapNotNull { it.categoryId }
                .distinct()
                .filter { categoryDao.getById(it) != null }
                .toSet()
            val sanitizedCards = targetCards
                .filter { it.deckId in validDeckIds }
                .map { c ->
                    if (c.categoryId != null && c.categoryId !in existingCategoryIds) {
                        c.copy(categoryId = null)
                    } else {
                        c
                    }
                }
            if (sanitizedCards.isNotEmpty()) {
                cardDao.insertIgnore(sanitizedCards)
                cardDao.updateAll(sanitizedCards)
            }
        }
        if (includeImages) {
            val allAffectedCardIds = (targetCards.map { it.id } + otherCardIds).distinct()
            if (allAffectedCardIds.isNotEmpty()) {
                allAffectedCardIds.chunked(500).forEach { chunk ->
                    cardImageDao.deleteByCardIds(chunk)
                }
                val existingCardIds = allAffectedCardIds.chunked(900)
                    .flatMap { cardDao.getByIdsIncludingDeleted(it) }
                    .map { it.id }
                    .toSet()
                val validImages = targetImages.filter { it.cardId in existingCardIds }
                if (validImages.isNotEmpty()) {
                    cardImageDao.insertIgnore(validImages)
                    cardImageDao.updateAll(validImages)
                }
            }
        }
    }

    private suspend fun restoreMovedCardsSnapshot(
        targetCards: List<CardEntity>,
        targetHistory: List<ReviewHistoryEntity>
    ) {
        if (targetCards.isNotEmpty()) {
            val validDeckIds = deckDao.getByIds(targetCards.map { it.deckId }.distinct())
                .map { it.id }
                .toSet()
            val existingCategoryIds = targetCards.mapNotNull { it.categoryId }
                .distinct()
                .filter { categoryDao.getById(it) != null }
                .toSet()
            val sanitizedCards = targetCards
                .filter { it.deckId in validDeckIds }
                .map { c ->
                    if (c.categoryId != null && c.categoryId !in existingCategoryIds) {
                        c.copy(categoryId = null)
                    } else {
                        c
                    }
                }
            if (sanitizedCards.isNotEmpty()) {
                cardDao.insertIgnore(sanitizedCards)
                cardDao.updateAll(sanitizedCards)
            }
        }
        if (targetHistory.isNotEmpty()) {
            val validCardIds = targetHistory.map { it.cardId }
                .distinct()
                .chunked(900)
                .flatMap { cardDao.getByIdsIncludingDeleted(it) }
                .map { it.id }
                .toSet()
            val validHistDeckIds = deckDao.getByIds(targetHistory.map { it.deckId }.distinct())
                .map { it.id }
                .toSet()
            val sanitizedHistory = targetHistory.filter {
                it.cardId in validCardIds && it.deckId in validHistDeckIds
            }
            if (sanitizedHistory.isNotEmpty()) {
                historyDao.insertIgnore(sanitizedHistory)
                historyDao.updateAll(sanitizedHistory)
            }
        }
    }

    private suspend fun restoreDecksSnapshot(targetDecks: List<DeckEntity>) {
        if (targetDecks.isEmpty()) return
        val batchIds = targetDecks.map { it.id }.toSet()
        val externalParentIds = targetDecks.mapNotNull { it.parentDeckId }
            .filter { it !in batchIds }
            .distinct()
        val existingExternalParents = if (externalParentIds.isEmpty()) {
            emptySet()
        } else {
            deckDao.getByIds(externalParentIds).map { it.id }.toSet()
        }
        val existingCategoryIds = targetDecks
            .flatMap { listOfNotNull(it.categoryId, it.programCategoryId, it.courseCategoryId, it.topicCategoryId) }
            .distinct()
            .filter { categoryDao.getById(it) != null }
            .toSet()
        val sanitizedDecks = targetDecks.map { d ->
            val validParent = when {
                d.parentDeckId == null -> null
                d.parentDeckId in batchIds -> d.parentDeckId
                d.parentDeckId in existingExternalParents -> d.parentDeckId
                else -> null
            }
            val validCat = d.categoryId?.takeIf { it in existingCategoryIds }
            val validProg = d.programCategoryId?.takeIf { it in existingCategoryIds }
            val validCourse = d.courseCategoryId?.takeIf { it in existingCategoryIds }
            val validTopic = d.topicCategoryId?.takeIf { it in existingCategoryIds }
            d.copy(
                parentDeckId = validParent,
                categoryId = validCat,
                programCategoryId = validProg,
                courseCategoryId = validCourse,
                topicCategoryId = validTopic
            )
        }
        deckDao.insertIgnore(sanitizedDecks)
        deckDao.updateAll(sanitizedDecks)
    }

    private suspend fun restoreSoftDeletedDecksBatch(
        targetDecks: List<DeckEntity>,
        targetCards: List<CardEntity>
    ) {
        restoreDecksSnapshot(targetDecks)
        restoreCardsSnapshot(
            targetCards = targetCards,
            targetImages = emptyList(),
            otherCardIds = emptyList(),
            includeImages = false
        )
    }

    private suspend fun applyCategoryMutationState(
        targetCategory: CategoryEntity?,
        removeCategoryId: String?,
        affectedDecks: List<DeckEntity>
    ) {
        if (targetCategory != null) {
            val validParentCat = targetCategory.parentCategoryId?.takeIf { categoryDao.getById(it) != null }
            val sanitizedCat = targetCategory.copy(parentCategoryId = validParentCat)
            categoryDao.insertIgnore(listOf(sanitizedCat))
            categoryDao.updateAll(listOf(sanitizedCat))
        } else if (removeCategoryId != null) {
            val now = System.currentTimeMillis()
            deckDao.clearCategoryFromDecks(removeCategoryId, now)
            deckDao.clearProgramCategoryFromDecks(removeCategoryId, now)
            deckDao.clearCourseCategoryFromDecks(removeCategoryId, now)
            deckDao.clearTopicCategoryFromDecks(removeCategoryId, now)
            categoryDao.permanentlyDelete(removeCategoryId)
        }
        if (affectedDecks.isNotEmpty()) {
            val existingDeckIds = deckDao.getByIds(affectedDecks.map { it.id }.distinct())
                .map { it.id }
                .toSet()
            val decksToUpdate = affectedDecks.filter { it.id in existingDeckIds }
            if (decksToUpdate.isNotEmpty()) {
                restoreDecksSnapshot(decksToUpdate)
            }
        }
    }

    suspend fun clearReviewHistory(retainScheduling: Boolean) {
        db.withTransaction {
            historyDao.softDeleteAll(System.currentTimeMillis())
            if (!retainScheduling) {
                val allCards = cardDao.getAllOnce()
                val reset = allCards.map {
                    it.copy(
                        cramDifficulty = CramDifficulty.NONE,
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
                }
                cardDao.upsertAll(reset)
            }
        }
    }

    suspend fun createCategory(
        name: String,
        parentCategoryId: String? = null,
        level: CategoryLevel = CategoryLevel.GENERAL
    ): CategoryEntity {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Category name cannot be blank" }
        val existingMatch = categoryDao.getAllOnce().firstOrNull {
            it.deletedAt == null &&
                it.parentCategoryId == parentCategoryId &&
                it.level == level &&
                it.name.trim().equals(cleanName, ignoreCase = true)
        }
        if (existingMatch != null) return existingMatch
        val now = System.currentTimeMillis()
        val category = CategoryEntity(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            parentCategoryId = parentCategoryId,
            level = level,
            createdAt = now,
            updatedAt = now
        )
        categoryDao.upsert(category)
        notifyMutated()
        return category
    }

    suspend fun renameCategory(categoryId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return
        val existing = categoryDao.getById(categoryId) ?: return
        val duplicate = categoryDao.getAllOnce().any {
            it.deletedAt == null &&
                it.id != categoryId &&
                it.parentCategoryId == existing.parentCategoryId &&
                it.level == existing.level &&
                it.name.trim().equals(cleanName, ignoreCase = true)
        }
        if (duplicate) return
        categoryDao.rename(categoryId, cleanName)
        notifyMutated()
    }

    suspend fun softDeleteCategory(categoryId: String) {
        softDeleteCategoryTracked(categoryId)
    }

    suspend fun softDeleteCategoryTracked(categoryId: String): UndoableAction.CategoryMutation? {
        val now = System.currentTimeMillis()
        val action = db.withTransaction {
            val beforeCategory = categoryDao.getById(categoryId) ?: return@withTransaction null
            if (beforeCategory.deletedAt != null) return@withTransaction null
            val beforeAffectedDecks = deckDao.getAllOnce().filter {
                it.categoryId == categoryId ||
                    it.programCategoryId == categoryId ||
                    it.courseCategoryId == categoryId ||
                    it.topicCategoryId == categoryId
            }
            deckDao.clearCategoryFromDecks(categoryId, now)
            deckDao.clearProgramCategoryFromDecks(categoryId, now)
            deckDao.clearCourseCategoryFromDecks(categoryId, now)
            deckDao.clearTopicCategoryFromDecks(categoryId, now)
            categoryDao.setDeletedAt(categoryId, now)
            val afterCategory = beforeCategory.copy(deletedAt = now, updatedAt = now)
            val afterAffectedDecks = beforeAffectedDecks.map { d ->
                val nextProg = d.programCategoryId?.takeIf { it != categoryId }
                val nextCourse = d.courseCategoryId?.takeIf { it != categoryId }
                val nextTopic = d.topicCategoryId?.takeIf { it != categoryId }
                val nextCat = d.categoryId?.takeIf { it != categoryId }
                    ?: nextTopic ?: nextCourse ?: nextProg
                d.copy(
                    categoryId = nextCat,
                    programCategoryId = nextProg,
                    courseCategoryId = nextCourse,
                    topicCategoryId = nextTopic,
                    updatedAt = now
                )
            }
            UndoableAction.CategoryMutation(
                description = "Delete category '${beforeCategory.name}'",
                beforeCategory = beforeCategory,
                afterCategory = afterCategory,
                beforeAffectedDecks = beforeAffectedDecks,
                afterAffectedDecks = afterAffectedDecks
            )
        }
        if (action != null) notifyMutated()
        return action
    }
    suspend fun restoreCategory(categoryId: String) {
        categoryDao.setDeletedAt(categoryId, null)
        notifyMutated()
    }
    suspend fun permanentlyDeleteCategory(categoryId: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            deckDao.clearCategoryFromDecks(categoryId, now)
            deckDao.clearProgramCategoryFromDecks(categoryId, now)
            deckDao.clearCourseCategoryFromDecks(categoryId, now)
            deckDao.clearTopicCategoryFromDecks(categoryId, now)
            categoryDao.permanentlyDelete(categoryId)
        }
        notifyMutated()
    }

    suspend fun searchAll(query: String): GlobalSearchResults = withContext(Dispatchers.Default) {
        val q = query.trim()
        if (q.isBlank()) return@withContext GlobalSearchResults()
        val statsMap = DeckOrganizer.computeHierarchicalDeckStatsFromAggregates(
            allDecks = deckDao.getAllOnce(),
            aggregates = cardDao.getDeckCardAggregatesOnce(),
            allCategories = categoryDao.getAllOnce()
        )
        val matchedDecks = statsMap.values
            .filter { d ->
                d.deck.title.contains(q, ignoreCase = true) ||
                    d.deck.description.contains(q, ignoreCase = true) ||
                    (d.deck.sourceUrl?.contains(q, ignoreCase = true) == true) ||
                    (d.categoryName?.contains(q, ignoreCase = true) == true) ||
                    (d.programName?.contains(q, ignoreCase = true) == true) ||
                    (d.courseName?.contains(q, ignoreCase = true) == true) ||
                    (d.topicName?.contains(q, ignoreCase = true) == true)
            }
            .sortedWith(compareByDescending<DeckWithStats> { it.deck.isFavorite }.thenBy { it.deck.title.lowercase() })
        GlobalSearchResults(
            decks = matchedDecks,
            cards = cardDao.searchCards(q),
            categories = categoryDao.search(q)
        )
    }

    suspend fun exportDecks(
        format: ExportFormat,
        deckIds: Set<String>?,
        outputStream: OutputStream,
        includeProgress: Boolean = true
    ): String {
        val expandedIds = if (deckIds == null) {
            null
        } else {
            val allDecks = deckDao.getAllOnce()
            val set = LinkedHashSet<String>()
            deckIds.forEach { id ->
                set.addAll(DeckOrganizer.collectDescendantDeckIds(id, allDecks))
            }
            set
        }

        val targetDecks = if (expandedIds == null) {
            deckDao.getAllOnce()
        } else {
            deckDao.getByIds(expandedIds.toList())
        }
        val targetIds = targetDecks.map { it.id }
        val cards = if (targetIds.isEmpty()) emptyList() else cardDao.getByDeckIdsOnce(targetIds)
        val cardsByDeck = cards.groupBy { it.deckId }

        if (format == ExportFormat.RUSH) {
            val cardIds = cards.map { it.id }.toSet()
            val allCats = categoryDao.getAllOnce()
            val catsById = allCats.associateBy { it.id }
            val catIds = (
                targetDecks.flatMap {
                    listOfNotNull(it.categoryId, it.programCategoryId, it.courseCategoryId, it.topicCategoryId)
                } + cards.mapNotNull { it.categoryId }
                ).toMutableSet()
            val catQueue = ArrayDeque(catIds)
            while (catQueue.isNotEmpty()) {
                val cid = catQueue.removeFirst()
                val parentId = catsById[cid]?.parentCategoryId
                if (parentId != null && catIds.add(parentId)) {
                    catQueue.add(parentId)
                }
            }
            val scopedCategories = allCats.filter { it.id in catIds && it.deletedAt == null }
            val scopedImages = if (cardIds.isEmpty()) emptyList() else {
                cardImageDao.getByCardIdsOnce(cardIds.toList())
            }
            val scopedHistory = if (includeProgress && targetIds.isNotEmpty()) {
                historyDao.getByDeckIdsOnce(targetIds).filter { it.cardId in cardIds && it.deletedAt == null }
            } else emptyList()
            val scopedNotes = if (targetIds.isEmpty()) emptyList() else {
                noteDao.getByDeckIdsOnce(targetIds).map { apkgManager.sanitizeNoteEntityForPortableExport(it) }
            }
            val scopedCramSessions = if (includeProgress && targetIds.isNotEmpty()) {
                cramSessionDao.getAllSessionsOnce().filter { it.deckId in targetIds.toSet() }
            } else emptyList()
            val scopedCramSessionIds = scopedCramSessions.map { it.id }.toSet()
            val scopedCramStates = if (includeProgress && scopedCramSessionIds.isNotEmpty()) {
                cramSessionDao.getAllQuestionStatesOnce().filter { it.sessionId in scopedCramSessionIds }
            } else emptyList()

            val payload = ApkjPayload(
                categories = scopedCategories,
                decks = targetDecks,
                cards = cards,
                cardImages = scopedImages,
                reviewHistory = scopedHistory,
                settings = emptyList(),
                diagnosticAssessments = emptyList(),
                diagnosticQuestionResults = emptyList(),
                deckNotes = scopedNotes,
                cramSessions = scopedCramSessions,
                cramQuestionStates = scopedCramStates,
                fsrsParameterSets = getParameterSetsForExport()
            )
            val manifest = backupManager.writeArchive(
                payload = payload,
                scope = if (deckIds == null) ExportScope.FULL else ExportScope.SELECTED_DECKS,
                outputStream = outputStream,
                imageStorage = imageStorage,
                noteAttachmentStorage = noteAttachmentStorage,
                includeProgress = includeProgress
            )
            val modeText = if (includeProgress) "with progress" else "without progress"
            val notesSummaryText = buildString {
                if (manifest.noteCount > 0) {
                    append(", ${manifest.noteCount} note(s)")
                    if (manifest.attachmentCount > 0) {
                        append(" (${manifest.attachmentCount} attachment(s))")
                    }
                }
            }
            logActivity(
                type = ActivityType.APKG_EXPORTED,
                itemName = targetDecks.firstOrNull()?.title ?: "Collection",
                deckId = targetDecks.firstOrNull()?.id,
                details = "RUSH (.rush) export • ${manifest.cardCount} card(s)$notesSummaryText ($modeText)"
            )
            return "Exported ${manifest.deckCount} deck(s), ${manifest.cardCount} card(s)$notesSummaryText ($modeText) to .rush"
        }

        if (format == ExportFormat.APKG) {
            val dir = cacheDir ?: error("Cache directory unavailable")
            val cardIds = cards.map { it.id }
            val imagesByCard = if (cardIds.isEmpty()) emptyMap() else {
                cardImageDao.getByCardIdsOnce(cardIds).groupBy { it.cardId }
            }
            val historyByCard = if (includeProgress && cardIds.isNotEmpty()) {
                historyDao.getAllOnce().filter { it.cardId in cardIds.toSet() }.groupBy { it.cardId }
            } else emptyMap()
            val allCategories = categoryDao.getAllOnce()
            val catById = allCategories.associate { it.id to it.name }
            val categoryNamesByDeckId = targetDecks.mapNotNull { d ->
                d.categoryId?.let { cid -> catById[cid]?.let { name -> d.id to name } }
            }.toMap()
            val cardsCategoryNamesByCardId = cards.mapNotNull { c ->
                c.categoryId?.let { cid -> catById[cid]?.let { name -> c.id to name } }
            }.toMap()
            val scopedNotes = if (targetIds.isEmpty()) emptyList() else noteDao.getByDeckIdsOnce(targetIds)
            val summary = apkgManager.exportToApkg(
                decks = targetDecks,
                cardsByDeck = cardsByDeck,
                imagesByCard = imagesByCard,
                imageStorage = imageStorage,
                cacheDir = dir,
                outputStream = outputStream,
                includeProgress = includeProgress,
                historyByCard = historyByCard,
                categoryNamesByDeckId = categoryNamesByDeckId,
                categoryDefinitions = allCategories,
                cardsCategoryNamesByCardId = cardsCategoryNamesByCardId,
                deckNotes = scopedNotes,
                noteAttachmentStorage = noteAttachmentStorage,
                apkgIconBytes = apkgIconBytesProvider?.invoke()
            )
            val modeText = if (includeProgress) "with progress" else "without progress"
            val notesSummaryText = buildString {
                if (summary.noteCount > 0) {
                    append(", ${summary.noteCount} note(s)")
                    if (summary.noteAttachmentCount > 0) {
                        append(" (${summary.noteAttachmentCount} attachment(s))")
                    }
                }
            }
            logActivity(
                type = ActivityType.APKG_EXPORTED,
                itemName = targetDecks.firstOrNull()?.title ?: "Collection",
                deckId = targetDecks.firstOrNull()?.id,
                details = "${summary.cardCount} card(s)$notesSummaryText ($modeText)"
            )
            return "Exported ${summary.deckCount} deck(s), ${summary.cardCount} card(s)$notesSummaryText ($modeText) to .apkg"
        }

        val count = deckExporter.exportTextFormat(format, targetDecks, cardsByDeck, outputStream)
        return "Exported ${targetDecks.size} deck(s), $count card(s) to ${format.label}" 
    }

    suspend fun exportAllToApkj(outputStream: OutputStream): ApkjManifest {
        val payload = ApkjPayload(
            categories = categoryDao.getAllOnce(),
            decks = deckDao.getAllOnce(),
            cards = cardDao.getAllOnce(),
            cardImages = cardImageDao.getAllOnce(),
            reviewHistory = historyDao.getAllOnce(),
            settings = settingsDao.getAllOnce(),
            diagnosticAssessments = diagnosticDao.getAllAssessmentsOnce(),
            diagnosticQuestionResults = diagnosticDao.getAllQuestionResultsOnce(),
            deckNotes = noteDao.getAllOnce(),
            cramSessions = cramSessionDao.getAllSessionsOnce(),
            cramQuestionStates = cramSessionDao.getAllQuestionStatesOnce(),
            fsrsParameterSets = getParameterSetsForExport()
        )
        return backupManager.writeArchive(payload, ExportScope.FULL, outputStream, imageStorage, noteAttachmentStorage)
    }

    suspend fun exportDecksToApkj(deckIds: Set<String>, outputStream: OutputStream): ApkjManifest {
        val idList = deckIds.toList()
        val decks = deckDao.getByIds(idList)
        val cards = cardDao.getByDeckIdsOnce(idList)
        val allCats = categoryDao.getAllOnce()
        val catsById = allCats.associateBy { it.id }
        val catIds = (
            decks.flatMap {
                listOfNotNull(it.categoryId, it.programCategoryId, it.courseCategoryId, it.topicCategoryId)
            } + cards.mapNotNull { it.categoryId }
            ).toMutableSet()
        val catQueue = ArrayDeque(catIds)
        while (catQueue.isNotEmpty()) {
            val cid = catQueue.removeFirst()
            val parentId = catsById[cid]?.parentCategoryId
            if (parentId != null && catIds.add(parentId)) {
                catQueue.add(parentId)
            }
        }
        val categories = allCats.filter { it.id in catIds }
        val cardIds = cards.map { it.id }.toSet()
        val payload = ApkjPayload(
            categories = categories,
            decks = decks,
            cards = cards,
            cardImages = cardImageDao.getAllOnce().filter { it.cardId in cardIds },
            reviewHistory = historyDao.getByDeckIdsOnce(idList),
            settings = emptyList(),
            deckNotes = noteDao.getByDeckIdsOnce(idList),
            fsrsParameterSets = getParameterSetsForExport()
        )
        return backupManager.writeArchive(payload, ExportScope.SELECTED_DECKS, outputStream, imageStorage, noteAttachmentStorage)
    }

    fun inspectApkj(inputStream: InputStream): ApkjInspectResult =
        backupManager.readArchive(inputStream, imageStorage, noteAttachmentStorage)

    fun validateRushArchiveFile(rushFile: File): ApkjInspectResult {
        require(rushFile.exists() && rushFile.length() > 0L) {
            "Sync archive file is missing or empty."
        }
        return java.io.BufferedInputStream(java.io.FileInputStream(rushFile), 65_536).use { bis ->
            backupManager.readArchive(bis, imageStorage = null, noteAttachmentStorage = null)
        }
    }

    suspend fun restoreFromPayload(
        payload: ApkjPayload,
        selectedDeckIds: Set<String>? = null,
        restoreSettings: Boolean = true
    ): ApkjRestoreSummary {
        val scoped = if (selectedDeckIds != null) {
            backupManager.filterPayloadForDecks(payload, selectedDeckIds)
        } else {
            payload
        }

        return db.withTransaction {
            val now = System.currentTimeMillis()
            val referencedCatIds = collectReferencedCategoryIds(scoped.decks, scoped.cards, scoped.categories)
            val catMerge = mergeCategoriesInTransaction(scoped.categories, referencedCatIds, now)
            val remapCat = { id: String? -> id?.let { catMerge.idRemap[it] ?: it } }

            val existingDecksById = deckDao.getAllOnce().associateBy { it.id }
            val newDecks = scoped.decks
                .filter { it.id !in existingDecksById }
                .map {
                    val prog = remapCat(it.programCategoryId)
                    val crs = remapCat(it.courseCategoryId)
                    val top = remapCat(it.topicCategoryId)
                    val cat = remapCat(it.categoryId) ?: top ?: crs ?: prog
                    it.copy(
                        categoryId = cat,
                        programCategoryId = prog,
                        courseCategoryId = crs,
                        topicCategoryId = top
                    )
                }
            val skippedDecks = scoped.decks.size - newDecks.size
            if (newDecks.isNotEmpty()) deckDao.insertIgnore(newDecks)

            // Backfill missing category/tier assignment on existing active decks
            val decksToBackfillCategory = scoped.decks.mapNotNull { incoming ->
                val cur = existingDecksById[incoming.id] ?: return@mapNotNull null
                if (cur.deletedAt != null) return@mapNotNull null
                val resolvedProg = remapCat(incoming.programCategoryId)
                val resolvedCrs = remapCat(incoming.courseCategoryId)
                val resolvedTop = remapCat(incoming.topicCategoryId)
                val resolvedCatId = remapCat(incoming.categoryId) ?: resolvedTop ?: resolvedCrs ?: resolvedProg
                val nextProg = cur.programCategoryId ?: resolvedProg
                val nextCrs = cur.courseCategoryId ?: resolvedCrs
                val nextTop = cur.topicCategoryId ?: resolvedTop
                val nextCat = cur.categoryId ?: resolvedCatId
                if (
                    nextCat != cur.categoryId ||
                    nextProg != cur.programCategoryId ||
                    nextCrs != cur.courseCategoryId ||
                    nextTop != cur.topicCategoryId
                ) {
                    cur.copy(
                        categoryId = nextCat,
                        programCategoryId = nextProg,
                        courseCategoryId = nextCrs,
                        topicCategoryId = nextTop
                    )
                } else null
            }
            if (decksToBackfillCategory.isNotEmpty()) {
                deckDao.upsertAll(decksToBackfillCategory)
            }

            val newDeckIds = newDecks.map { it.id }.toSet()
            val cardsToInsert = scoped.cards
                .filter { it.deckId in newDeckIds }
                .map { it.copy(categoryId = remapCat(it.categoryId)) }
            cardsToInsert.chunked(500).forEach { cardDao.insertIgnore(it) }

            val cardIds = cardsToInsert.map { it.id }.toSet()
            val imgs = scoped.cardImages.filter { it.cardId in cardIds }
            imgs.chunked(500).forEach { cardImageDao.insertIgnore(it) }

            val historyToInsert = scoped.reviewHistory.filter { it.deckId in newDeckIds }
            historyToInsert.chunked(500).forEach { historyDao.insertIgnore(it) }

            val notesRestored = mergeNotesInTransaction(scoped.deckNotes)

            if (restoreSettings && scoped.settings.isNotEmpty()) {
                settingsDao.insertIgnore(scoped.settings)
            }

            if (selectedDeckIds == null && scoped.diagnosticAssessments.isNotEmpty()) {
                mergeDiagnosticBackupInTransaction(
                    incomingAssessments = scoped.diagnosticAssessments,
                    incomingResults = scoped.diagnosticQuestionResults,
                    incomingSettings = scoped.settings
                )
            }
            if (scoped.cramSessions.isNotEmpty()) {
                mergeCramSessionsInTransaction(scoped.cramSessions, scoped.cramQuestionStates)
            }
            mergeFsrsParameterSetsInTransaction(scoped.fsrsParameterSets)

            ApkjRestoreSummary(
                decksAdded = newDecks.size,
                decksSkippedDuplicate = skippedDecks,
                cardsAdded = cardsToInsert.size,
                historyEntriesRestored = historyToInsert.size,
                categoriesAdded = catMerge.categoriesAdded,
                notesRestored = notesRestored
            )
        }
    }

    private data class CategoryMergeResult(
        val idRemap: Map<String, String>,
        val categoriesAdded: Int
    )

    private fun collectReferencedCategoryIds(
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        incomingCats: List<CategoryEntity>
    ): Set<String> {
        val catsById = incomingCats.associateBy { it.id }
        val referenced = mutableSetOf<String>()
        fun addWithAncestors(catId: String?) {
            var cur = catId
            val visited = mutableSetOf<String>()
            while (!cur.isNullOrBlank() && visited.add(cur)) {
                referenced.add(cur)
                cur = catsById[cur]?.parentCategoryId
            }
        }
        decks.filter { it.deletedAt == null }.forEach {
            addWithAncestors(it.categoryId)
            addWithAncestors(it.programCategoryId)
            addWithAncestors(it.courseCategoryId)
            addWithAncestors(it.topicCategoryId)
        }
        cards.filter { it.deletedAt == null }.forEach { addWithAncestors(it.categoryId) }
        return referenced
    }

    private suspend fun mergeCategoriesInTransaction(
        incomingCategories: List<CategoryEntity>,
        referencedCategoryIds: Set<String> = emptySet(),
        now: Long = System.currentTimeMillis()
    ): CategoryMergeResult {
        val activeIncoming = incomingCategories.filter { it.deletedAt == null }
        if (activeIncoming.isEmpty()) return CategoryMergeResult(emptyMap(), 0)

        val allExisting = categoryDao.getAllIncludingDeletedOnce()
        val allById = allExisting.associateBy { it.id }.toMutableMap()
        val activeById = allExisting.filter { it.deletedAt == null }.associateBy { it.id }.toMutableMap()
        val activeByParentLevelAndName = mutableMapOf<Triple<String?, CategoryLevel, String>, CategoryEntity>()
        activeById.values.forEach { cat ->
            activeByParentLevelAndName[Triple(cat.parentCategoryId, cat.level, cat.name.trim().lowercase())] = cat
        }

        // Topologically sort incoming categories so parents are always resolved before children (cycle-safe).
        val ordered = mutableListOf<CategoryEntity>()
        val remaining = LinkedHashMap<String, CategoryEntity>().apply {
            activeIncoming.forEach { put(it.id, it) }
        }
        while (remaining.isNotEmpty()) {
            val ready = remaining.values.filter { cat ->
                cat.parentCategoryId == null || cat.parentCategoryId !in remaining
            }
            if (ready.isEmpty()) {
                ordered.addAll(remaining.values)
                remaining.clear()
            } else {
                ordered.addAll(ready)
                ready.forEach { remaining.remove(it.id) }
            }
        }

        val idRemap = mutableMapOf<String, String>()
        var categoriesAdded = 0

        for (cat in ordered) {
            val cleanName = cat.name.trim()
            if (cleanName.isEmpty()) continue
            val resolvedParentId = cat.parentCategoryId?.let { pid ->
                val mapped = idRemap[pid]
                when {
                    mapped != null -> mapped
                    pid in activeById -> pid
                    else -> null
                }
            }
            val key = Triple(resolvedParentId, cat.level, cleanName.lowercase())

            val activeMatchById = activeById[cat.id]
            if (activeMatchById != null) {
                idRemap[cat.id] = activeMatchById.id
                if (cat.updatedAt > activeMatchById.updatedAt) {
                    val updated = activeMatchById.copy(
                        name = cleanName,
                        parentCategoryId = resolvedParentId,
                        level = cat.level,
                        description = cat.description.ifBlank { activeMatchById.description },
                        colorHex = cat.colorHex.ifBlank { activeMatchById.colorHex },
                        sortOrder = cat.sortOrder,
                        updatedAt = cat.updatedAt
                    )
                    categoryDao.upsert(updated)
                    activeByParentLevelAndName.remove(
                        Triple(
                            activeMatchById.parentCategoryId,
                            activeMatchById.level,
                            activeMatchById.name.trim().lowercase()
                        )
                    )
                    activeById[updated.id] = updated
                    allById[updated.id] = updated
                    activeByParentLevelAndName[
                        Triple(updated.parentCategoryId, updated.level, updated.name.trim().lowercase())
                    ] = updated
                }
                continue
            }

            val activeMatchByName = activeByParentLevelAndName[key]
            if (activeMatchByName != null) {
                idRemap[cat.id] = activeMatchByName.id
                continue
            }

            val existingDeleted = allById[cat.id]
            if (existingDeleted != null) {
                if (cat.id in referencedCategoryIds || cat.updatedAt > existingDeleted.updatedAt) {
                    val restored = existingDeleted.copy(
                        name = cleanName,
                        parentCategoryId = resolvedParentId,
                        level = cat.level,
                        description = cat.description.ifBlank { existingDeleted.description },
                        colorHex = cat.colorHex.ifBlank { existingDeleted.colorHex },
                        sortOrder = cat.sortOrder,
                        updatedAt = maxOf(cat.updatedAt, now),
                        deletedAt = null
                    )
                    categoryDao.upsert(restored)
                    allById[restored.id] = restored
                    activeById[restored.id] = restored
                    activeByParentLevelAndName[
                        Triple(restored.parentCategoryId, restored.level, restored.name.trim().lowercase())
                    ] = restored
                    idRemap[cat.id] = restored.id
                    categoriesAdded++
                } else {
                    idRemap[cat.id] = existingDeleted.id
                }
                continue
            }

            val created = cat.copy(
                name = cleanName,
                parentCategoryId = resolvedParentId,
                sortOrder = cat.sortOrder.coerceAtLeast(0),
                createdAt = cat.createdAt.takeIf { it > 0L } ?: now,
                updatedAt = cat.updatedAt.takeIf { it > 0L } ?: now,
                deletedAt = null
            )
            categoryDao.upsert(created)
            allById[created.id] = created
            activeById[created.id] = created
            activeByParentLevelAndName[key] = created
            idRemap[cat.id] = created.id
            categoriesAdded++
        }

        return CategoryMergeResult(idRemap = idRemap, categoriesAdded = categoriesAdded)
    }

    suspend fun getSettingValue(key: String): String? = settingsDao.getValue(key)

    suspend fun setSetting(key: String, value: String) {
        settingsDao.set(AppSettingsEntity(key, value))
        if (!key.startsWith("gdrive_")) {
            notifyMutated()
        }
    }

    suspend fun getLocalDataSummary(): LocalDataSummary {
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val history = historyDao.getAllOnce()
        val latestDeck = deckDao.getLatestUpdatedAt() ?: 0L
        val latestCard = cardDao.getLatestUpdatedAt() ?: 0L
        val latestReview = historyDao.getLatestReviewedAt() ?: 0L
        val latestNote = noteDao.getAllOnce().maxOfOrNull { it.updatedAt } ?: 0L
        return LocalDataSummary(
            deckCount = decks.size,
            cardCount = cards.size,
            reviewCount = history.size,
            latestActivityAt = maxOf(latestDeck, latestCard, latestReview, latestNote)
        )
    }


    /**
     * Exports the entire RUSH collection (including deck categories, hierarchy, cards, FSRS state,
     * parameter sets, review history, notes, and media) into a single self-contained `.rush` file
     * with no separate `.rushmeta.json` sidecar.
     */
    suspend fun exportAllToRush(targetRushFile: File): RushSyncMetadata {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val now = System.currentTimeMillis()
        val categories = categoryDao.getAllOnce()
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val cardImages = cardImageDao.getAllOnce()
        val reviewHistory = historyDao.getAllOnce()
        val settings = settingsDao.getAllOnce().filterNot { it.key.startsWith("gdrive_") }
        val activityLogs = activityLogDao.getAllOnce()
        val diagnosticAssessments = diagnosticDao.getAllAssessmentsOnce()
        val diagnosticQuestionResults = diagnosticDao.getAllQuestionResultsOnce()
        val deckNotes = noteDao.getAllOnce().map { apkgManager.sanitizeNoteEntityForPortableExport(it) }
        val activeDeckNotes = deckNotes.filter { it.deletedAt == null }
        val noteAttachmentCount = activeDeckNotes
            .flatMap { NoteRichCodec.extractAttachmentFileNames(NoteRichCodec.decode(it.contentJson)) }
            .distinct()
            .size
        val cramSessions = cramSessionDao.getAllSessionsOnce()
        val cramQuestionStates = cramSessionDao.getAllQuestionStatesOnce()
        val fsrsParameterSets = getParameterSetsForExport()

        val payload = RushSyncPayload(
            categories = categories,
            decks = decks,
            cards = cards,
            cardImages = cardImages,
            reviewHistory = reviewHistory,
            settings = settings,
            activityLogs = activityLogs,
            diagnosticAssessments = diagnosticAssessments,
            diagnosticQuestionResults = diagnosticQuestionResults,
            deckNotes = deckNotes,
            cramSessions = cramSessions,
            cramQuestionStates = cramQuestionStates,
            fsrsParameterSets = fsrsParameterSets
        )
        val apkjPayload = ApkjPayload(
            categories = categories,
            decks = decks,
            cards = cards,
            cardImages = cardImages,
            reviewHistory = reviewHistory,
            settings = settings,
            diagnosticAssessments = diagnosticAssessments,
            diagnosticQuestionResults = diagnosticQuestionResults,
            deckNotes = deckNotes,
            cramSessions = cramSessions,
            cramQuestionStates = cramQuestionStates,
            activityLogs = activityLogs,
            fsrsParameterSets = fsrsParameterSets
        )
        val tempRush = File(targetRushFile.parentFile ?: dir, "${targetRushFile.name}.tmp")
        val manifest = java.io.BufferedOutputStream(FileOutputStream(tempRush), 65_536).use { fos ->
            backupManager.writeArchive(
                payload = apkjPayload,
                scope = ExportScope.FULL,
                outputStream = fos,
                imageStorage = imageStorage,
                noteAttachmentStorage = noteAttachmentStorage,
                includeProgress = true
            )
        }
        val archiveSha = RushSyncMetadata.sha256Hex(tempRush)
        if (targetRushFile.exists()) targetRushFile.delete()
        if (!tempRush.renameTo(targetRushFile)) {
            tempRush.copyTo(targetRushFile, overwrite = true)
            tempRush.delete()
        }

        val payloadSha = RushSyncMetadata.computePayloadSha256(payload)
        return RushSyncMetadata(
            exportedAt = now,
            deckCount = decks.size,
            cardCount = cards.size,
            historyCount = reviewHistory.size,
            payloadSha256 = payloadSha,
            apkgSha256 = archiveSha,
            archiveSha256 = archiveSha,
            payload = payload,
            noteCount = activeDeckNotes.size,
            noteAttachmentCount = manifest.attachmentCount.coerceAtLeast(noteAttachmentCount),
            parameterSetCount = fsrsParameterSets.size,
            categoryCount = categories.count { it.deletedAt == null },
            categorizedDeckCount = decks.count {
                it.deletedAt == null && (
                    it.categoryId != null ||
                        it.programCategoryId != null ||
                        it.courseCategoryId != null ||
                        it.topicCategoryId != null
                    )
            }
        )
    }

    suspend fun exportAllToRushWithMetadata(
        targetRushFile: File,
        targetMetaFile: File
    ): RushSyncMetadata {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val finalMeta = exportAllToRush(targetRushFile)
        val tempMeta = File(targetMetaFile.parentFile ?: dir, "${targetMetaFile.name}.tmp")
        tempMeta.writeText(RushSyncMetadata.encode(finalMeta), Charsets.UTF_8)
        if (targetMetaFile.exists()) targetMetaFile.delete()
        if (!tempMeta.renameTo(targetMetaFile)) {
            tempMeta.copyTo(targetMetaFile, overwrite = true)
            tempMeta.delete()
        }
        return finalMeta
    }

    suspend fun exportAllToApkgWithMetadata(
        targetApkgFile: File,
        targetMetaFile: File
    ): RushSyncMetadata {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val now = System.currentTimeMillis()
        val categories = categoryDao.getAllOnce()
        val decks = deckDao.getAllOnce()
        val cards = cardDao.getAllOnce()
        val cardImages = cardImageDao.getAllOnce()
        val reviewHistory = historyDao.getAllOnce()
        val settings = settingsDao.getAllOnce().filterNot { it.key.startsWith("gdrive_") }
        val activityLogs = activityLogDao.getAllOnce()
        val diagnosticAssessments = diagnosticDao.getAllAssessmentsOnce()
        val diagnosticQuestionResults = diagnosticDao.getAllQuestionResultsOnce()
        val deckNotes = noteDao.getAllOnce().map { apkgManager.sanitizeNoteEntityForPortableExport(it) }
        val activeDeckNotes = deckNotes.filter { it.deletedAt == null }
        val noteAttachmentCount = activeDeckNotes
            .flatMap { NoteRichCodec.extractAttachmentFileNames(NoteRichCodec.decode(it.contentJson)) }
            .distinct()
            .size
        val cramSessions = cramSessionDao.getAllSessionsOnce()
        val cramQuestionStates = cramSessionDao.getAllQuestionStatesOnce()
        val fsrsParameterSets = getParameterSetsForExport()

        val payload = RushSyncPayload(
            categories = categories,
            decks = decks,
            cards = cards,
            cardImages = cardImages,
            reviewHistory = reviewHistory,
            settings = settings,
            activityLogs = activityLogs,
            diagnosticAssessments = diagnosticAssessments,
            diagnosticQuestionResults = diagnosticQuestionResults,
            deckNotes = deckNotes,
            cramSessions = cramSessions,
            cramQuestionStates = cramQuestionStates,
            fsrsParameterSets = fsrsParameterSets
        )
        val payloadSha = RushSyncMetadata.computePayloadSha256(payload)
        val embeddedMeta = RushSyncMetadata(
            exportedAt = now,
            deckCount = decks.size,
            cardCount = cards.size,
            historyCount = reviewHistory.size,
            payloadSha256 = payloadSha,
            apkgSha256 = "",
            payload = payload,
            noteCount = activeDeckNotes.size,
            noteAttachmentCount = noteAttachmentCount,
            parameterSetCount = fsrsParameterSets.size,
            categoryCount = categories.count { it.deletedAt == null },
            categorizedDeckCount = decks.count {
                it.deletedAt == null && (
                    it.categoryId != null ||
                        it.programCategoryId != null ||
                        it.courseCategoryId != null ||
                        it.topicCategoryId != null
                    )
            }
        )
        val embeddedJson = RushSyncMetadata.encode(embeddedMeta)

        val cardsByDeck = cards.groupBy { it.deckId }
        val imagesByCard = cardImages.groupBy { it.cardId }
        val historyByCard = reviewHistory.groupBy { it.cardId }

        val tempApkg = File(targetApkgFile.parentFile ?: dir, "${targetApkgFile.name}.tmp")
        java.io.BufferedOutputStream(FileOutputStream(tempApkg), 65_536).use { fos ->
            val catById = categories.associate { it.id to it.name }
            val categoryNamesByDeckId = decks.mapNotNull { d ->
                d.categoryId?.let { cid -> catById[cid]?.let { name -> d.id to name } }
            }.toMap()
            val cardsCategoryNamesByCardId = cards.mapNotNull { c ->
                c.categoryId?.let { cid -> catById[cid]?.let { name -> c.id to name } }
            }.toMap()
            apkgManager.exportToApkg(
                decks = decks,
                cardsByDeck = cardsByDeck,
                imagesByCard = imagesByCard,
                imageStorage = imageStorage,
                cacheDir = dir,
                outputStream = fos,
                includeProgress = true,
                historyByCard = historyByCard,
                embeddedRushMetaJson = embeddedJson,
                categoryNamesByDeckId = categoryNamesByDeckId,
                categoryDefinitions = categories,
                cardsCategoryNamesByCardId = cardsCategoryNamesByCardId,
                deckNotes = deckNotes,
                noteAttachmentStorage = noteAttachmentStorage,
                apkgIconBytes = apkgIconBytesProvider?.invoke()
            )
        }
        val apkgSha = RushSyncMetadata.sha256Hex(tempApkg)
        if (targetApkgFile.exists()) targetApkgFile.delete()
        if (!tempApkg.renameTo(targetApkgFile)) {
            tempApkg.copyTo(targetApkgFile, overwrite = true)
            tempApkg.delete()
        }

        val finalMeta = embeddedMeta.copy(apkgSha256 = apkgSha, archiveSha256 = apkgSha)
        val tempMeta = File(targetMetaFile.parentFile ?: dir, "${targetMetaFile.name}.tmp")
        tempMeta.writeText(RushSyncMetadata.encode(finalMeta), Charsets.UTF_8)
        if (targetMetaFile.exists()) targetMetaFile.delete()
        if (!tempMeta.renameTo(targetMetaFile)) {
            tempMeta.copyTo(targetMetaFile, overwrite = true)
            tempMeta.delete()
        }
        return finalMeta
    }

    fun validateAndInspectApkgBackup(
        apkgFile: File,
        companionMetaFile: File?
    ): ValidatedApkgBackup {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val detectedType = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
            apkgManager.detectPackageType(it)
        }
        val actualSha = RushSyncMetadata.sha256Hex(apkgFile)
        if (detectedType == DetectedPackageType.RUSH || detectedType == DetectedPackageType.APKJ) {
            val inspected = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
                backupManager.readArchive(it, imageStorage = null, noteAttachmentStorage = null)
            }
            val payload = inspected.payload
            if (companionMetaFile != null && companionMetaFile.exists()) {
                val decoded = RushSyncMetadata.decode(companionMetaFile.readText(Charsets.UTF_8))
                val expectedSha = decoded.effectiveArchiveSha256()
                if (expectedSha.isNotBlank()) {
                    require(expectedSha == actualSha) {
                        "RUSH backup checksum mismatch against companion metadata."
                    }
                }
            }
            val syncPayload = RushSyncPayload(
                categories = payload.categories,
                decks = payload.decks,
                cards = payload.cards,
                cardImages = payload.cardImages,
                reviewHistory = payload.reviewHistory,
                settings = payload.settings,
                activityLogs = payload.activityLogs,
                diagnosticAssessments = payload.diagnosticAssessments,
                diagnosticQuestionResults = payload.diagnosticQuestionResults,
                deckNotes = payload.deckNotes,
                cramSessions = payload.cramSessions,
                cramQuestionStates = payload.cramQuestionStates,
                fsrsParameterSets = payload.fsrsParameterSets
            )
            val rushMeta = RushSyncMetadata(
                exportedAt = inspected.manifest.exportedAt,
                deckCount = payload.decks.size,
                cardCount = payload.cards.size,
                historyCount = payload.reviewHistory.size,
                payloadSha256 = RushSyncMetadata.computePayloadSha256(syncPayload),
                apkgSha256 = actualSha,
                archiveSha256 = actualSha,
                payload = syncPayload,
                noteCount = payload.deckNotes.count { it.deletedAt == null },
                noteAttachmentCount = inspected.manifest.attachmentCount,
                parameterSetCount = payload.fsrsParameterSets.size,
                categoryCount = payload.categories.count { it.deletedAt == null },
                categorizedDeckCount = payload.decks.count {
                    it.deletedAt == null && (
                        it.categoryId != null ||
                            it.programCategoryId != null ||
                            it.courseCategoryId != null ||
                            it.topicCategoryId != null
                        )
                }
            )
            val inspection = ApkgArchiveInspection(
                deckCount = inspected.manifest.deckCount,
                cardCount = inspected.manifest.cardCount,
                reviewLogCount = inspected.manifest.historyCount,
                collectionCreatedAtMs = inspected.manifest.exportedAt,
                hasCategorizationMetadata = payload.categories.isNotEmpty() || payload.decks.any {
                    it.categoryId != null ||
                        it.programCategoryId != null ||
                        it.courseCategoryId != null ||
                        it.topicCategoryId != null
                },
                categorizedDeckCount = payload.decks.count {
                    it.categoryId != null ||
                        it.programCategoryId != null ||
                        it.courseCategoryId != null ||
                        it.topicCategoryId != null
                },
                categorizedCardCount = payload.cards.count { it.categoryId != null },
                noteCount = payload.deckNotes.count { it.deletedAt == null },
                noteAttachmentCount = inspected.manifest.attachmentCount
            )
            return ValidatedApkgBackup(
                inspection = inspection,
                rushMetadata = rushMeta,
                apkgSha256 = actualSha
            )
        }

        val inspection = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
            apkgManager.inspectApkgArchive(it, dir)
        }
        val rushMeta = when {
            companionMetaFile != null && companionMetaFile.exists() -> {
                val decoded = RushSyncMetadata.decode(companionMetaFile.readText(Charsets.UTF_8))
                val expectedSha = decoded.effectiveArchiveSha256()
                if (expectedSha.isNotBlank()) {
                    require(expectedSha == actualSha) {
                        "APKG checksum mismatch against companion metadata."
                    }
                }
                decoded
            }
            !inspection.embeddedRushMetaJson.isNullOrBlank() -> {
                RushSyncMetadata.decode(inspection.embeddedRushMetaJson)
            }
            else -> null
        }
        return ValidatedApkgBackup(
            inspection = inspection,
            rushMetadata = rushMeta,
            apkgSha256 = actualSha
        )
    }

    suspend fun restoreFromApkgSyncBackup(
        apkgFile: File,
        rushMetadata: RushSyncMetadata?,
        replaceExisting: Boolean = true
    ): ApkjRestoreSummary {
        val dir = cacheDir ?: error("Cache directory unavailable")
        val detectedType = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
            apkgManager.detectPackageType(it)
        }
        if (detectedType == DetectedPackageType.RUSH || detectedType == DetectedPackageType.APKJ) {
            val inspected = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
                backupManager.readArchive(it, imageStorage = imageStorage, noteAttachmentStorage = noteAttachmentStorage)
            }
            val payloadToRestore = RushSyncPayload(
                categories = inspected.payload.categories,
                decks = inspected.payload.decks,
                cards = inspected.payload.cards,
                cardImages = inspected.payload.cardImages,
                reviewHistory = inspected.payload.reviewHistory,
                settings = inspected.payload.settings,
                activityLogs = inspected.payload.activityLogs,
                diagnosticAssessments = inspected.payload.diagnosticAssessments,
                diagnosticQuestionResults = inspected.payload.diagnosticQuestionResults,
                deckNotes = inspected.payload.deckNotes.map {
                    apkgManager.sanitizeNoteEntityForPortableExport(it)
                },
                cramSessions = inspected.payload.cramSessions,
                cramQuestionStates = inspected.payload.cramQuestionStates,
                fsrsParameterSets = inspected.payload.fsrsParameterSets
            )
            return restoreFromRushSyncPayload(payloadToRestore, replaceExisting = replaceExisting)
        }
        if (rushMetadata != null) {
            if (imageStorage != null || noteAttachmentStorage != null) {
                java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
                    apkgManager.extractNamedMediaToStorage(it, imageStorage, dir, noteAttachmentStorage)
                }
            }
            val sanitizedPayload = rushMetadata.payload.copy(
                deckNotes = rushMetadata.payload.deckNotes.map {
                    apkgManager.sanitizeNoteEntityForPortableExport(it)
                }
            )
            return restoreFromRushSyncPayload(sanitizedPayload, replaceExisting = replaceExisting)
        } else {
            val summary = java.io.BufferedInputStream(java.io.FileInputStream(apkgFile), 65_536).use {
                importApkg(it, includeProgress = true)
            }
            return ApkjRestoreSummary(
                decksAdded = summary.decksAdded,
                cardsAdded = summary.cardsAdded,
                decksSkippedDuplicate = summary.duplicatesSkipped,
                historyEntriesRestored = summary.reviewsImported,
                categoriesAdded = summary.categoriesRestored,
                notesRestored = summary.notesImported
            )
        }
    }

    suspend fun restoreFromRushSyncPayload(
        payload: RushSyncPayload,
        replaceExisting: Boolean = true
    ): ApkjRestoreSummary {
        val summary = db.withTransaction {
            val userSettings = payload.settings.filterNot { it.key.startsWith("gdrive_") }
            if (replaceExisting) {
                noteDao.deleteAll()
                historyDao.deleteAll()
                cardImageDao.deleteAll()
                cardDao.deleteAll()
                deckDao.deleteAll()
                categoryDao.deleteAll()
                activityLogDao.clearAll()

                categoryDao.upsertAll(payload.categories)
                deckDao.upsertAll(payload.decks)
                payload.cards.chunked(500).forEach { cardDao.upsertAll(it) }
                payload.cardImages.chunked(500).forEach { cardImageDao.upsertAll(it) }
                payload.reviewHistory.chunked(500).forEach { historyDao.upsertAll(it) }
                payload.deckNotes.chunked(200).forEach { noteDao.upsertAll(it) }
                if (userSettings.isNotEmpty()) {
                    settingsDao.upsertAll(userSettings)
                }
                if (payload.activityLogs.isNotEmpty()) {
                    payload.activityLogs.chunked(500).forEach { activityLogDao.upsertAll(it) }
                }
                diagnosticDao.deleteAllQuestionResults()
                diagnosticDao.deleteAllAssessments()
                if (payload.diagnosticAssessments.isNotEmpty()) {
                    payload.diagnosticAssessments.chunked(500).forEach { diagnosticDao.upsertAssessments(it) }
                }
                if (payload.diagnosticQuestionResults.isNotEmpty()) {
                    payload.diagnosticQuestionResults.chunked(500).forEach { diagnosticDao.upsertQuestionResults(it) }
                }
                reconcileDiagnosticLastCompletedAtSetting(userSettings)
                cramSessionDao.deleteAllQuestionStates()
                cramSessionDao.deleteAllSessions()
                if (payload.cramSessions.isNotEmpty()) {
                    payload.cramSessions.chunked(500).forEach { cramSessionDao.upsertSessions(it) }
                }
                if (payload.cramQuestionStates.isNotEmpty()) {
                    payload.cramQuestionStates.chunked(500).forEach { cramSessionDao.upsertQuestionStates(it) }
                }
                mergeFsrsParameterSetsInTransaction(payload.fsrsParameterSets)

                ApkjRestoreSummary(
                    decksAdded = payload.decks.size,
                    decksSkippedDuplicate = 0,
                    cardsAdded = payload.cards.size,
                    historyEntriesRestored = payload.reviewHistory.size,
                    categoriesAdded = payload.categories.size,
                    notesRestored = payload.deckNotes.size
                )
            } else {
                val now = System.currentTimeMillis()
                val referencedCatIds = collectReferencedCategoryIds(payload.decks, payload.cards, payload.categories)
                val catMerge = mergeCategoriesInTransaction(payload.categories, referencedCatIds, now)
                val remapCat = { id: String? -> id?.let { catMerge.idRemap[it] ?: it } }

                val existingDecks = deckDao.getAllOnce().associateBy { it.id }
                val existingCards = cardDao.getAllOnce().associateBy { it.id }
                val existingHistoryIds = historyDao.getAllOnce().map { it.id }.toSet()

                val decksToInsert = payload.decks
                    .filter { it.id !in existingDecks }
                    .map {
                        val prog = remapCat(it.programCategoryId)
                        val crs = remapCat(it.courseCategoryId)
                        val top = remapCat(it.topicCategoryId)
                        val cat = remapCat(it.categoryId) ?: top ?: crs ?: prog
                        it.copy(
                            categoryId = cat,
                            programCategoryId = prog,
                            courseCategoryId = crs,
                            topicCategoryId = top
                        )
                    }
                val decksToUpdate = payload.decks.mapNotNull { incoming ->
                    val cur = existingDecks[incoming.id] ?: return@mapNotNull null
                    val resolvedProg = remapCat(incoming.programCategoryId)
                    val resolvedCrs = remapCat(incoming.courseCategoryId)
                    val resolvedTop = remapCat(incoming.topicCategoryId)
                    val resolvedCatId = remapCat(incoming.categoryId) ?: resolvedTop ?: resolvedCrs ?: resolvedProg
                    when {
                        incoming.updatedAt > cur.updatedAt -> incoming.copy(
                            categoryId = resolvedCatId ?: cur.categoryId,
                            programCategoryId = resolvedProg ?: cur.programCategoryId,
                            courseCategoryId = resolvedCrs ?: cur.courseCategoryId,
                            topicCategoryId = resolvedTop ?: cur.topicCategoryId
                        )
                        cur.deletedAt == null && (
                            (cur.categoryId == null && resolvedCatId != null) ||
                                (cur.programCategoryId == null && resolvedProg != null) ||
                                (cur.courseCategoryId == null && resolvedCrs != null) ||
                                (cur.topicCategoryId == null && resolvedTop != null)
                            ) -> cur.copy(
                            categoryId = cur.categoryId ?: resolvedCatId,
                            programCategoryId = cur.programCategoryId ?: resolvedProg,
                            courseCategoryId = cur.courseCategoryId ?: resolvedCrs,
                            topicCategoryId = cur.topicCategoryId ?: resolvedTop
                        )
                        else -> null
                    }
                }
                if (decksToInsert.isNotEmpty()) deckDao.insertIgnore(decksToInsert)
                if (decksToUpdate.isNotEmpty()) deckDao.upsertAll(decksToUpdate)

                val cardsToInsert = payload.cards
                    .filter { it.id !in existingCards }
                    .map { it.copy(categoryId = remapCat(it.categoryId)) }
                val cardsToUpdate = payload.cards.mapNotNull { incoming ->
                    val cur = existingCards[incoming.id] ?: return@mapNotNull null
                    val resolvedCatId = remapCat(incoming.categoryId)
                    when {
                        incoming.updatedAt > cur.updatedAt -> incoming.copy(
                            categoryId = resolvedCatId ?: cur.categoryId
                        )
                        cur.deletedAt == null && cur.categoryId == null && resolvedCatId != null -> cur.copy(
                            categoryId = resolvedCatId
                        )
                        else -> null
                    }
                }
                cardsToInsert.chunked(500).forEach { cardDao.insertIgnore(it) }
                cardsToUpdate.chunked(500).forEach { cardDao.upsertAll(it) }

                payload.cardImages.chunked(500).forEach { cardImageDao.insertIgnore(it) }

                val newHistory = payload.reviewHistory.filter { it.id !in existingHistoryIds }
                newHistory.chunked(500).forEach { historyDao.insertIgnore(it) }

                val notesRestored = mergeNotesInTransaction(payload.deckNotes)

                if (userSettings.isNotEmpty()) {
                    settingsDao.insertIgnore(userSettings)
                }
                if (payload.activityLogs.isNotEmpty()) {
                    payload.activityLogs.chunked(500).forEach { activityLogDao.insertIgnore(it) }
                }
                mergeDiagnosticBackupInTransaction(
                    incomingAssessments = payload.diagnosticAssessments,
                    incomingResults = payload.diagnosticQuestionResults,
                    incomingSettings = userSettings
                )
                mergeCramSessionsInTransaction(payload.cramSessions, payload.cramQuestionStates)
                mergeFsrsParameterSetsInTransaction(payload.fsrsParameterSets)

                ApkjRestoreSummary(
                    decksAdded = decksToInsert.size,
                    decksSkippedDuplicate = payload.decks.size - decksToInsert.size,
                    cardsAdded = cardsToInsert.size,
                    historyEntriesRestored = newHistory.size,
                    categoriesAdded = catMerge.categoriesAdded,
                    notesRestored = notesRestored
                )
            }
        }
        return summary
    }

    private fun existingCatIds(ids: Set<String>): Set<String> = ids

    suspend fun exportAllToApkjFile(targetFile: File): ApkjManifest {
        val tempFile = File(targetFile.parentFile ?: cacheDir, "${targetFile.name}.tmp")
        val payload = ApkjPayload(
            categories = categoryDao.getAllOnce(),
            decks = deckDao.getAllOnce(),
            cards = cardDao.getAllOnce(),
            cardImages = cardImageDao.getAllOnce(),
            reviewHistory = historyDao.getAllOnce(),
            settings = settingsDao.getAllOnce().filterNot { it.key.startsWith("gdrive_") },
            diagnosticAssessments = diagnosticDao.getAllAssessmentsOnce(),
            diagnosticQuestionResults = diagnosticDao.getAllQuestionResultsOnce(),
            deckNotes = noteDao.getAllOnce(),
            cramSessions = cramSessionDao.getAllSessionsOnce(),
            cramQuestionStates = cramSessionDao.getAllQuestionStatesOnce(),
            fsrsParameterSets = getParameterSetsForExport()
        )
        val manifest = FileOutputStream(tempFile).use { fos ->
            backupManager.writeArchive(payload, ExportScope.FULL, fos, imageStorage, noteAttachmentStorage)
        }
        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        return manifest
    }

    suspend fun clearStudyActivityDisplay() {
        deckDao.clearStudyActivityDisplay(System.currentTimeMillis())
        activityLogDao.clearAll()
    }

    suspend fun updateDeckOrders(orderedDeckIds: List<String>) {
        if (orderedDeckIds.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            orderedDeckIds.forEachIndexed { idx, id ->
                deckDao.updateSortOrder(id, idx, now)
            }
        }
        onDataMutated?.invoke()
    }

    suspend fun swapCardImagesSide(cardId: String) {
        val imgs = cardImageDao.getByCardOnce(cardId)
        if (imgs.isEmpty()) return
        db.withTransaction {
            imgs.forEach { img ->
                cardImageDao.upsert(
                    img.copy(side = if (img.side == CardSide.FRONT) CardSide.BACK else CardSide.FRONT)
                )
            }
        }
        onDataMutated?.invoke()
    }

    suspend fun swapCardsFrontAndBack(cardIds: List<String>): Int {
        if (cardIds.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var swappedCount = 0
        db.withTransaction {
            val cards = cardIds.mapNotNull { cardDao.getById(it) }.filter { it.deletedAt == null }
            if (cards.isEmpty()) return@withTransaction
            val updatedCards = cards.map { card ->
                card.copy(
                    front = card.back,
                    back = card.front,
                    updatedAt = now
                )
            }
            cardDao.insertIgnore(updatedCards)
            cardDao.updateAll(updatedCards)
            val imgs = cardImageDao.getByCardIdsOnce(cards.map { it.id })
            if (imgs.isNotEmpty()) {
                val flippedImgs = imgs.map { img ->
                    img.copy(side = if (img.side == CardSide.FRONT) CardSide.BACK else CardSide.FRONT)
                }
                cardImageDao.insertIgnore(flippedImgs)
                cardImageDao.updateAll(flippedImgs)
            }
            swappedCount = updatedCards.size
        }
        if (swappedCount > 0) onDataMutated?.invoke()
        return swappedCount
    }

    suspend fun swapDeckTreeFrontAndBack(rootDeckId: String): Int {
        val cards = getAllCardsInScope(rootDeckId)
        return swapCardsFrontAndBack(cards.map { it.id })
    }

    suspend fun restoreFullBackup(
        payload: ApkjPayload,
        replaceExisting: Boolean = true
    ): ApkjRestoreSummary {
        return db.withTransaction {
            val userSettings = payload.settings.filterNot { it.key.startsWith("gdrive_") }
            if (replaceExisting) {
                noteDao.deleteAll()
                historyDao.deleteAll()
                cardImageDao.deleteAll()
                cardDao.deleteAll()
                deckDao.deleteAll()
                categoryDao.deleteAll()

                categoryDao.upsertAll(payload.categories)
                deckDao.upsertAll(payload.decks)
                payload.cards.chunked(500).forEach { cardDao.upsertAll(it) }
                payload.cardImages.chunked(500).forEach { cardImageDao.upsertAll(it) }
                payload.reviewHistory.chunked(500).forEach { historyDao.upsertAll(it) }
                payload.deckNotes.chunked(200).forEach { noteDao.upsertAll(it) }
                if (userSettings.isNotEmpty()) {
                    settingsDao.upsertAll(userSettings)
                }
                diagnosticDao.deleteAllQuestionResults()
                diagnosticDao.deleteAllAssessments()
                if (payload.diagnosticAssessments.isNotEmpty()) {
                    payload.diagnosticAssessments.chunked(500).forEach { diagnosticDao.upsertAssessments(it) }
                }
                if (payload.diagnosticQuestionResults.isNotEmpty()) {
                    payload.diagnosticQuestionResults.chunked(500).forEach { diagnosticDao.upsertQuestionResults(it) }
                }
                reconcileDiagnosticLastCompletedAtSetting(userSettings)
                cramSessionDao.deleteAllQuestionStates()
                cramSessionDao.deleteAllSessions()
                if (payload.cramSessions.isNotEmpty()) {
                    payload.cramSessions.chunked(500).forEach { cramSessionDao.upsertSessions(it) }
                }
                if (payload.cramQuestionStates.isNotEmpty()) {
                    payload.cramQuestionStates.chunked(500).forEach { cramSessionDao.upsertQuestionStates(it) }
                }
                mergeFsrsParameterSetsInTransaction(payload.fsrsParameterSets)

                ApkjRestoreSummary(
                    decksAdded = payload.decks.size,
                    decksSkippedDuplicate = 0,
                    cardsAdded = payload.cards.size,
                    historyEntriesRestored = payload.reviewHistory.size,
                    categoriesAdded = payload.categories.size,
                    notesRestored = payload.deckNotes.size
                )
            } else {
                val now = System.currentTimeMillis()
                val referencedCatIds = collectReferencedCategoryIds(payload.decks, payload.cards, payload.categories)
                val catMerge = mergeCategoriesInTransaction(payload.categories, referencedCatIds, now)
                val remapCat = { id: String? -> id?.let { catMerge.idRemap[it] ?: it } }

                val existingDecks = deckDao.getAllOnce().associateBy { it.id }
                val existingCards = cardDao.getAllOnce().associateBy { it.id }
                val existingHistoryIds = historyDao.getAllOnce().map { it.id }.toSet()

                val decksToInsert = payload.decks
                    .filter { it.id !in existingDecks }
                    .map {
                        val prog = remapCat(it.programCategoryId)
                        val crs = remapCat(it.courseCategoryId)
                        val top = remapCat(it.topicCategoryId)
                        val cat = remapCat(it.categoryId) ?: top ?: crs ?: prog
                        it.copy(
                            categoryId = cat,
                            programCategoryId = prog,
                            courseCategoryId = crs,
                            topicCategoryId = top
                        )
                    }
                val decksToUpdate = payload.decks.mapNotNull { incoming ->
                    val cur = existingDecks[incoming.id] ?: return@mapNotNull null
                    val resolvedProg = remapCat(incoming.programCategoryId)
                    val resolvedCrs = remapCat(incoming.courseCategoryId)
                    val resolvedTop = remapCat(incoming.topicCategoryId)
                    val resolvedCatId = remapCat(incoming.categoryId) ?: resolvedTop ?: resolvedCrs ?: resolvedProg
                    when {
                        incoming.updatedAt > cur.updatedAt -> incoming.copy(
                            categoryId = resolvedCatId ?: cur.categoryId,
                            programCategoryId = resolvedProg ?: cur.programCategoryId,
                            courseCategoryId = resolvedCrs ?: cur.courseCategoryId,
                            topicCategoryId = resolvedTop ?: cur.topicCategoryId
                        )
                        cur.deletedAt == null && (
                            (cur.categoryId == null && resolvedCatId != null) ||
                                (cur.programCategoryId == null && resolvedProg != null) ||
                                (cur.courseCategoryId == null && resolvedCrs != null) ||
                                (cur.topicCategoryId == null && resolvedTop != null)
                            ) -> cur.copy(
                            categoryId = cur.categoryId ?: resolvedCatId,
                            programCategoryId = cur.programCategoryId ?: resolvedProg,
                            courseCategoryId = cur.courseCategoryId ?: resolvedCrs,
                            topicCategoryId = cur.topicCategoryId ?: resolvedTop
                        )
                        else -> null
                    }
                }
                if (decksToInsert.isNotEmpty()) deckDao.insertIgnore(decksToInsert)
                if (decksToUpdate.isNotEmpty()) deckDao.upsertAll(decksToUpdate)

                val cardsToInsert = payload.cards
                    .filter { it.id !in existingCards }
                    .map { it.copy(categoryId = remapCat(it.categoryId)) }
                val cardsToUpdate = payload.cards.mapNotNull { incoming ->
                    val cur = existingCards[incoming.id] ?: return@mapNotNull null
                    val resolvedCatId = remapCat(incoming.categoryId)
                    when {
                        incoming.updatedAt > cur.updatedAt -> incoming.copy(
                            categoryId = resolvedCatId ?: cur.categoryId
                        )
                        cur.deletedAt == null && cur.categoryId == null && resolvedCatId != null -> cur.copy(
                            categoryId = resolvedCatId
                        )
                        else -> null
                    }
                }
                cardsToInsert.chunked(500).forEach { cardDao.insertIgnore(it) }
                cardsToUpdate.chunked(500).forEach { cardDao.upsertAll(it) }

                payload.cardImages.chunked(500).forEach { cardImageDao.insertIgnore(it) }

                val newHistory = payload.reviewHistory.filter { it.id !in existingHistoryIds }
                newHistory.chunked(500).forEach { historyDao.insertIgnore(it) }

                val notesRestored = mergeNotesInTransaction(payload.deckNotes)

                if (userSettings.isNotEmpty()) {
                    settingsDao.insertIgnore(userSettings)
                }
                mergeDiagnosticBackupInTransaction(
                    incomingAssessments = payload.diagnosticAssessments,
                    incomingResults = payload.diagnosticQuestionResults,
                    incomingSettings = userSettings
                )
                mergeCramSessionsInTransaction(payload.cramSessions, payload.cramQuestionStates)
                mergeFsrsParameterSetsInTransaction(payload.fsrsParameterSets)

                ApkjRestoreSummary(
                    decksAdded = decksToInsert.size,
                    decksSkippedDuplicate = payload.decks.size - decksToInsert.size,
                    cardsAdded = cardsToInsert.size,
                    historyEntriesRestored = newHistory.size,
                    categoriesAdded = catMerge.categoriesAdded,
                    notesRestored = notesRestored
                )
            }
        }
    }

    // --- Smart Weekly Diagnostic Assessment ---

    fun observeHomeDiagnosticState(): Flow<HomeDiagnosticState> = combine(
        diagnosticDao.observeCompletedAssessments(),
        diagnosticDao.observeInProgressAssessment(),
        settingsDao.observeAll(),
        cardDao.observeStatProjections()
    ) { completed, inProgress, settings, projections ->
        val inProgressResults = if (inProgress != null) {
            diagnosticDao.getQuestionResultsForAssessmentOnce(inProgress.id)
        } else {
            emptyList()
        }
        val persistedLastCompletedAt = settings
            .firstOrNull { it.key == DiagnosticEngine.SETTINGS_LAST_COMPLETED_KEY }
            ?.value
            ?.toLongOrNull()
        val nowMs = System.currentTimeMillis()
        val eligibleMcqApprox = projections.count {
            it.cardType == CardType.MULTIPLE_CHOICE && it.cramDifficulty != CramDifficulty.EASY
        }
        DiagnosticEngine.buildHomeDiagnosticState(
            completedAssessments = completed,
            inProgressAssessment = inProgress,
            inProgressResults = inProgressResults,
            persistedLastCompletedAt = persistedLastCompletedAt,
            eligibleMcqCount = eligibleMcqApprox,
            nowMs = nowMs
        )
    }.flowOn(Dispatchers.IO)

    fun observeCompletedDiagnostics(): Flow<List<DiagnosticAssessmentEntity>> =
        diagnosticDao.observeCompletedAssessments()

    fun observeInProgressDiagnostic(): Flow<DiagnosticAssessmentEntity?> =
        diagnosticDao.observeInProgressAssessment()

    fun observeDiagnosticQuestionResults(assessmentId: String): Flow<List<DiagnosticQuestionResultEntity>> =
        diagnosticDao.observeQuestionResultsForAssessment(assessmentId)

    suspend fun getDiagnosticPoolPreview(): DiagnosticPoolPreview = withContext(Dispatchers.Default) {
        val cards = cardDao.getAllOnce()
        val decks = deckDao.getAllOnce()
        val categories = categoryDao.getAllOnce()
        val pastAssessments = diagnosticDao.getCompletedAssessmentsOnce()
        val pastResults = diagnosticDao.getCompletedQuestionResultsOnce()
        DiagnosticEngine.buildPoolPreview(
            cards = cards,
            decks = decks,
            categories = categories,
            pastCompletedAssessments = pastAssessments,
            pastCompletedResults = pastResults
        )
    }

    suspend fun startOrResumeDiagnosticAssessment(
        nowMs: Long = System.currentTimeMillis()
    ): Pair<DiagnosticAssessmentEntity, List<DiagnosticQuestionResultEntity>>? = withContext(Dispatchers.IO) {
        val existing = diagnosticDao.getInProgressAssessmentOnce()
        if (existing != null) {
            val existingResults = diagnosticDao.getQuestionResultsForAssessmentOnce(existing.id)
            if (existingResults.isNotEmpty()) {
                val synced = DiagnosticEngine.syncSessionClock(existing, existingResults, nowMs)
                db.withTransaction {
                    diagnosticDao.upsertAssessment(synced.updatedAssessment)
                    diagnosticDao.upsertQuestionResults(synced.updatedResults)
                    if (synced.newlyCompleted) {
                        persistDiagnosticCompletedTimestamp(synced.updatedAssessment.completedAt ?: nowMs)
                    }
                }
                if (!synced.newlyCompleted) {
                    return@withContext synced.updatedAssessment to synced.updatedResults
                }
            } else {
                diagnosticDao.upsertAssessment(
                    existing.copy(status = DiagnosticAssessmentStatus.ABANDONED, updatedAt = nowMs)
                )
            }
        }

        val cards = cardDao.getAllOnce()
        val decks = deckDao.getAllOnce()
        val categories = categoryDao.getAllOnce()
        val pastAssessments = diagnosticDao.getCompletedAssessmentsOnce()
        val pastResults = diagnosticDao.getCompletedQuestionResultsOnce()

        val (candidates, _) = DiagnosticEngine.buildEligibleCandidates(
            cards = cards,
            decks = decks,
            categories = categories,
            pastCompletedAssessments = pastAssessments,
            pastCompletedResults = pastResults
        )
        val selected = DiagnosticEngine.selectDiagnosticQuestions(
            candidates = candidates,
            pastCompletedAssessments = pastAssessments,
            pastCompletedResults = pastResults,
            targetTotal = DiagnosticEngine.TARGET_TOTAL_QUESTIONS
        )
        if (selected.isEmpty()) return@withContext null

        val assessmentId = UUID.randomUUID().toString()
        val (assessment, results) = DiagnosticEngine.createAssessmentAndResults(
            assessmentId = assessmentId,
            selected = selected,
            nowMs = nowMs
        ) { UUID.randomUUID().toString() }

        db.withTransaction {
            diagnosticDao.upsertAssessment(assessment)
            diagnosticDao.upsertQuestionResults(results)
        }
        assessment to results
    }

    suspend fun syncDiagnosticSessionClock(
        assessmentId: String,
        nowMs: Long = System.currentTimeMillis()
    ): DiagnosticClockSyncResult? = withContext(Dispatchers.IO) {
        val assessment = diagnosticDao.getAssessmentById(assessmentId) ?: return@withContext null
        val results = diagnosticDao.getQuestionResultsForAssessmentOnce(assessmentId)
        val synced = DiagnosticEngine.syncSessionClock(assessment, results, nowMs)
        if (synced.updatedAssessment != assessment || synced.updatedResults != results) {
            db.withTransaction {
                diagnosticDao.upsertAssessment(synced.updatedAssessment)
                diagnosticDao.upsertQuestionResults(synced.updatedResults)
                if (synced.newlyCompleted) {
                    persistDiagnosticCompletedTimestamp(synced.updatedAssessment.completedAt ?: nowMs)
                }
            }
            if (synced.newlyCompleted) {
                notifyMutated()
            }
        }
        synced
    }

    suspend fun submitDiagnosticAnswer(
        assessmentId: String,
        questionResultId: String,
        selectedChoiceLabel: String,
        nowMs: Long = System.currentTimeMillis()
    ): DiagnosticClockSyncResult? = withContext(Dispatchers.IO) {
        var didComplete = false
        val syncResult = db.withTransaction {
            val assessment = diagnosticDao.getAssessmentById(assessmentId) ?: return@withTransaction null
            val results = diagnosticDao.getQuestionResultsForAssessmentOnce(assessmentId)
            val preSynced = DiagnosticEngine.syncSessionClock(assessment, results, nowMs)
            val currentList = preSynced.updatedResults.toMutableList()
            val targetIdx = currentList.indexOfFirst { it.id == questionResultId }
            if (targetIdx >= 0) {
                val target = currentList[targetIdx]
                // Duplicate submission and expired-question late-input guard
                if (target.selectedAnswer == null && !target.isUnanswered) {
                    val deadline = target.questionDeadlineAt
                    if (deadline == null || nowMs < deadline) {
                        val choices = DiagnosticEngine.decodeChoices(target.choicesJsonSnapshot)
                        val correct = DiagnosticEngine.isChoiceCorrect(
                            selectedLabel = selectedChoiceLabel,
                            correctAnswerSnapshot = target.correctAnswerSnapshot,
                            choices = choices
                        )
                        val startedAt = target.questionStartedAt ?: nowMs
                        val elapsed = (nowMs - startedAt).coerceIn(0L, DiagnosticEngine.QUESTION_DURATION_MS)
                        currentList[targetIdx] = target.copy(
                            selectedAnswer = selectedChoiceLabel.trim().uppercase(),
                            isCorrect = correct,
                            isUnanswered = false,
                            responseTimeMs = elapsed,
                            answeredAt = nowMs
                        )
                    } else {
                        val startedAt = target.questionStartedAt ?: (deadline - DiagnosticEngine.QUESTION_DURATION_MS)
                        currentList[targetIdx] = target.copy(
                            selectedAnswer = null,
                            isCorrect = false,
                            isUnanswered = true,
                            responseTimeMs = (deadline - startedAt).coerceIn(0L, DiagnosticEngine.QUESTION_DURATION_MS),
                            answeredAt = deadline
                        )
                    }
                }
            }

            val postSync = DiagnosticEngine.syncSessionClock(
                preSynced.updatedAssessment,
                currentList,
                nowMs
            )
            diagnosticDao.upsertAssessment(postSync.updatedAssessment)
            diagnosticDao.upsertQuestionResults(postSync.updatedResults)
            if (postSync.newlyCompleted ||
                (postSync.updatedAssessment.status == DiagnosticAssessmentStatus.COMPLETED && preSynced.updatedAssessment.status != DiagnosticAssessmentStatus.COMPLETED)
            ) {
                persistDiagnosticCompletedTimestamp(postSync.updatedAssessment.completedAt ?: nowMs)
                didComplete = true
            }
            postSync
        }
        if (didComplete) {
            notifyMutated()
        }
        syncResult
    }

    suspend fun expireDiagnosticQuestion(
        assessmentId: String,
        questionResultId: String,
        nowMs: Long = System.currentTimeMillis()
    ): DiagnosticClockSyncResult? = withContext(Dispatchers.IO) {
        var didComplete = false
        val syncResult = db.withTransaction {
            val assessment = diagnosticDao.getAssessmentById(assessmentId) ?: return@withTransaction null
            val results = diagnosticDao.getQuestionResultsForAssessmentOnce(assessmentId).toMutableList()
            val targetIdx = results.indexOfFirst { it.id == questionResultId }
            if (targetIdx >= 0) {
                val target = results[targetIdx]
                if (target.selectedAnswer == null && !target.isUnanswered) {
                    val effectiveDeadline = target.questionDeadlineAt ?: nowMs
                    val startedAt = target.questionStartedAt ?: (effectiveDeadline - DiagnosticEngine.QUESTION_DURATION_MS)
                    results[targetIdx] = target.copy(
                        selectedAnswer = null,
                        isCorrect = false,
                        isUnanswered = true,
                        responseTimeMs = (effectiveDeadline - startedAt).coerceIn(0L, DiagnosticEngine.QUESTION_DURATION_MS),
                        answeredAt = effectiveDeadline
                    )
                }
            }
            val postSync = DiagnosticEngine.syncSessionClock(assessment, results, nowMs)
            diagnosticDao.upsertAssessment(postSync.updatedAssessment)
            diagnosticDao.upsertQuestionResults(postSync.updatedResults)
            if (postSync.newlyCompleted) {
                persistDiagnosticCompletedTimestamp(postSync.updatedAssessment.completedAt ?: nowMs)
                didComplete = true
            }
            postSync
        }
        if (didComplete) {
            notifyMutated()
        }
        syncResult
    }

    suspend fun loadDiagnosticResultsReport(assessmentId: String? = null): DiagnosticResultsReport? = withContext(Dispatchers.Default) {
        val completed = diagnosticDao.getCompletedAssessmentsOnce()
        val targetAssessment = if (!assessmentId.isNullOrBlank()) {
            diagnosticDao.getAssessmentById(assessmentId)
        } else {
            completed.firstOrNull()
        } ?: return@withContext null

        val targetResults = diagnosticDao.getQuestionResultsForAssessmentOnce(targetAssessment.id)
        val allCompletedResults = diagnosticDao.getCompletedQuestionResultsOnce()
        DiagnosticEngine.buildResultsReport(
            assessment = targetAssessment,
            results = targetResults,
            allCompletedAssessments = completed,
            allCompletedResults = allCompletedResults
        )
    }

    suspend fun assignCategoryFromDiagnostic(
        assessmentId: String,
        cardId: String,
        categoryId: String
    ): DiagnosticResultsReport? = withContext(Dispatchers.IO) {
        val category = categoryDao.getById(categoryId) ?: return@withContext loadDiagnosticResultsReport(assessmentId)
        val now = System.currentTimeMillis()
        db.withTransaction {
            cardDao.setCategory(cardId, category.id, now)
            diagnosticDao.updateQuestionResultCategoryForCard(
                assessmentId = assessmentId,
                cardId = cardId,
                categoryId = category.id,
                categoryName = category.name
            )
            val assessment = diagnosticDao.getAssessmentById(assessmentId)
            val results = diagnosticDao.getQuestionResultsForAssessmentOnce(assessmentId)
            if (assessment != null && assessment.status == DiagnosticAssessmentStatus.COMPLETED) {
                val recomputed = DiagnosticEngine.computeFinalizedAssessment(
                    assessment = assessment,
                    results = results,
                    completedAt = assessment.completedAt ?: now
                ).copy(updatedAt = now)
                diagnosticDao.upsertAssessment(recomputed)
            }
        }
        notifyMutated()
        loadDiagnosticResultsReport(assessmentId)
    }

    suspend fun abandonInProgressDiagnostic(assessmentId: String) = withContext(Dispatchers.IO) {
        val existing = diagnosticDao.getAssessmentById(assessmentId) ?: return@withContext
        if (existing.status == DiagnosticAssessmentStatus.IN_PROGRESS) {
            diagnosticDao.upsertAssessment(
                existing.copy(
                    status = DiagnosticAssessmentStatus.ABANDONED,
                    updatedAt = System.currentTimeMillis()
                )
            )
            notifyMutated()
        }
    }

    private suspend fun persistDiagnosticCompletedTimestamp(completedAt: Long) {
        val existing = settingsDao.getValue(DiagnosticEngine.SETTINGS_LAST_COMPLETED_KEY)?.toLongOrNull() ?: 0L
        if (completedAt >= existing) {
            settingsDao.set(AppSettingsEntity(DiagnosticEngine.SETTINGS_LAST_COMPLETED_KEY, completedAt.toString()))
        }
    }

    private suspend fun mergeDiagnosticBackupInTransaction(
        incomingAssessments: List<DiagnosticAssessmentEntity>,
        incomingResults: List<DiagnosticQuestionResultEntity>,
        incomingSettings: List<AppSettingsEntity>
    ) {
        if (incomingAssessments.isNotEmpty()) {
            val existingById = diagnosticDao.getAllAssessmentsOnce().associateBy { it.id }
            val toInsert = incomingAssessments.filter { it.id !in existingById }
            val toUpdate = incomingAssessments.filter { incoming ->
                val cur = existingById[incoming.id]
                cur != null && incoming.updatedAt > cur.updatedAt
            }
            if (toInsert.isNotEmpty()) toInsert.chunked(500).forEach { diagnosticDao.insertIgnoreAssessments(it) }
            if (toUpdate.isNotEmpty()) toUpdate.chunked(500).forEach { diagnosticDao.upsertAssessments(it) }
        }
        if (incomingResults.isNotEmpty()) {
            val validAssessmentIds = diagnosticDao.getAllAssessmentsOnce().map { it.id }.toSet()
            val existingResultsById = diagnosticDao.getAllQuestionResultsOnce().associateBy { it.id }
            val scopedIncoming = incomingResults.filter { it.assessmentId in validAssessmentIds }
            val toInsert = scopedIncoming.filter { it.id !in existingResultsById }
            val toUpdate = scopedIncoming.filter { incoming ->
                val cur = existingResultsById[incoming.id] ?: return@filter false
                val localResolved = cur.selectedAnswer != null || cur.isUnanswered
                val incomingResolved = incoming.selectedAnswer != null || incoming.isUnanswered
                (!localResolved && incomingResolved) ||
                    ((incoming.answeredAt ?: 0L) > (cur.answeredAt ?: 0L))
            }
            if (toInsert.isNotEmpty()) toInsert.chunked(500).forEach { diagnosticDao.insertIgnoreQuestionResults(it) }
            if (toUpdate.isNotEmpty()) toUpdate.chunked(500).forEach { diagnosticDao.upsertQuestionResults(it) }
        }
        reconcileDiagnosticLastCompletedAtSetting(incomingSettings)
    }

    private suspend fun reconcileDiagnosticLastCompletedAtSetting(incomingSettings: List<AppSettingsEntity>) {
        val localCompleted = diagnosticDao.getLatestCompletedAtOnce() ?: 0L
        val localSetting = settingsDao.getValue(DiagnosticEngine.SETTINGS_LAST_COMPLETED_KEY)?.toLongOrNull() ?: 0L
        val incomingSetting = incomingSettings
            .firstOrNull { it.key == DiagnosticEngine.SETTINGS_LAST_COMPLETED_KEY }
            ?.value?.toLongOrNull() ?: 0L
        val newest = maxOf(localCompleted, localSetting, incomingSetting)
        if (newest > 0L) {
            settingsDao.set(AppSettingsEntity(DiagnosticEngine.SETTINGS_LAST_COMPLETED_KEY, newest.toString()))
        }
    }

    // --- Persistent Cram Sessions (Flashcards + Multiple Choice) ---

    suspend fun getUnfinishedCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        cardFilter: StudyCardFilter? = StudyCardFilter.MCQ
    ): CramSessionEntity? = withContext(Dispatchers.IO) {
        val difficultyKey = CramSessionEngine.canonicalDifficultyFilterKey(filterDifficulties)
        val filterKey = CramSessionEngine.canonicalCardFilterKey(cardFilter)
        val existing = cramSessionDao.getLatestInProgressSessionOnce(
            deckId = deckId,
            difficultyFilterKey = difficultyKey,
            cardFilterKey = filterKey
        ) ?: return@withContext null

        val availableCards = DeckOrganizer.buildCramQueue(
            cards = getAllCardsInScope(deckId),
            filterDifficulties = filterDifficulties,
            cardFilter = cardFilter
        )
        val orderedIds = CramSessionEngine.decodeCardIdsOrder(existing.cardIdsOrderJson)
        val resolvedCards = CramSessionEngine.resolveOrderedQueueCards(orderedIds, availableCards)
        if (resolvedCards.isEmpty()) {
            cramSessionDao.abandonSessionById(existing.id, System.currentTimeMillis())
            return@withContext null
        }
        existing
    }

    suspend fun getUnfinishedMcqCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>
    ): CramSessionEntity? = getUnfinishedCramSession(
        deckId = deckId,
        filterDifficulties = filterDifficulties,
        cardFilter = StudyCardFilter.MCQ
    )

    suspend fun abandonUnfinishedCramSessions(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        cardFilter: StudyCardFilter? = StudyCardFilter.MCQ
    ) = withContext(Dispatchers.IO) {
        val difficultyKey = CramSessionEngine.canonicalDifficultyFilterKey(filterDifficulties)
        val filterKey = CramSessionEngine.canonicalCardFilterKey(cardFilter)
        cramSessionDao.abandonInProgressSessionsForScope(
            deckId = deckId,
            difficultyFilterKey = difficultyKey,
            cardFilterKey = filterKey,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun abandonUnfinishedMcqCramSessions(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>
    ) = abandonUnfinishedCramSessions(
        deckId = deckId,
        filterDifficulties = filterDifficulties,
        cardFilter = StudyCardFilter.MCQ
    )

    suspend fun startOrResumeCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        cardFilter: StudyCardFilter? = StudyCardFilter.MCQ,
        resetExisting: Boolean
    ): LoadedMcqCramSession = withContext(Dispatchers.IO) {
        val difficultyKey = CramSessionEngine.canonicalDifficultyFilterKey(filterDifficulties)
        val filterKey = CramSessionEngine.canonicalCardFilterKey(cardFilter)
        val availableCards = DeckOrganizer.buildCramQueue(
            cards = getAllCardsInScope(deckId),
            filterDifficulties = filterDifficulties,
            cardFilter = cardFilter
        )

        if (!resetExisting) {
            val existing = cramSessionDao.getLatestInProgressSessionOnce(
                deckId = deckId,
                difficultyFilterKey = difficultyKey,
                cardFilterKey = filterKey
            )
            if (existing != null) {
                val orderedIds = CramSessionEngine.decodeCardIdsOrder(existing.cardIdsOrderJson)
                val resolvedCards = CramSessionEngine.resolveOrderedQueueCards(orderedIds, availableCards)
                if (resolvedCards.isNotEmpty()) {
                    val states = cramSessionDao.getQuestionStatesForSessionOnce(existing.id)
                    val summary = CramSessionEngine.computeScoreSummary(resolvedCards.size, states)
                    val clampedIndex = existing.currentIndex.coerceIn(0, resolvedCards.lastIndex)
                    val syncedSession = existing.copy(
                        currentIndex = clampedIndex,
                        totalQuestions = resolvedCards.size,
                        evaluatedCount = summary.evaluatedCount,
                        correctCount = summary.correctCount,
                        wrongCount = summary.wrongCount,
                        scoreOutOf100 = summary.scoreOutOf100,
                        accuracyPercent = summary.accuracyPercent
                    )
                    if (syncedSession != existing) {
                        cramSessionDao.upsertSession(syncedSession)
                    }
                    val images = getImagesForCardIds(resolvedCards.map { it.id })
                    return@withContext LoadedMcqCramSession(
                        session = syncedSession,
                        orderedCards = resolvedCards,
                        questionStatesByCardId = states.associateBy { it.cardId },
                        imagesByCard = images
                    )
                } else {
                    cramSessionDao.abandonSessionById(existing.id, System.currentTimeMillis())
                }
            }
        } else {
            cramSessionDao.abandonInProgressSessionsForScope(
                deckId = deckId,
                difficultyFilterKey = difficultyKey,
                cardFilterKey = filterKey,
                updatedAt = System.currentTimeMillis()
            )
        }

        val now = System.currentTimeMillis()
        val orderedIds = availableCards.map { it.id }
        val freshSession = CramSessionEntity(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            difficultyFilterKey = difficultyKey,
            cardFilterKey = filterKey,
            status = CramSessionStatus.IN_PROGRESS,
            currentIndex = 0,
            totalQuestions = availableCards.size,
            evaluatedCount = 0,
            correctCount = 0,
            wrongCount = 0,
            scoreOutOf100 = 0,
            accuracyPercent = 0,
            cardIdsOrderJson = CramSessionEngine.encodeCardIdsOrder(orderedIds),
            startedAt = now,
            completedAt = null,
            updatedAt = now
        )
        if (availableCards.isNotEmpty()) {
            cramSessionDao.upsertSession(freshSession)
        }
        val images = getImagesForCardIds(orderedIds)
        LoadedMcqCramSession(
            session = freshSession,
            orderedCards = availableCards,
            questionStatesByCardId = emptyMap(),
            imagesByCard = images
        )
    }

    suspend fun startOrResumeMcqCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        resetExisting: Boolean
    ): LoadedMcqCramSession = startOrResumeCramSession(
        deckId = deckId,
        filterDifficulties = filterDifficulties,
        cardFilter = StudyCardFilter.MCQ,
        resetExisting = resetExisting
    )

    suspend fun saveCramSelectedChoice(
        sessionId: String,
        cardId: String,
        orderIndex: Int,
        selectedChoiceLabel: String?
    ): CramQuestionStateEntity? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction null
            val existing = cramSessionDao.getQuestionState(sessionId, cardId)
            val updated = if (existing != null) {
                existing.copy(
                    orderIndex = orderIndex.coerceAtLeast(0),
                    selectedChoiceLabel = selectedChoiceLabel,
                    updatedAt = now
                )
            } else {
                CramQuestionStateEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    cardId = cardId,
                    orderIndex = orderIndex.coerceAtLeast(0),
                    selectedChoiceLabel = selectedChoiceLabel,
                    isRationaleRevealed = false,
                    evaluation = null,
                    isSkipped = false,
                    evaluatedAt = null,
                    updatedAt = now
                )
            }
            cramSessionDao.upsertQuestionState(updated)
            cramSessionDao.upsertSession(session.copy(updatedAt = now))
            updated
        }
    }

    suspend fun saveCramChoiceAndScore(
        sessionId: String,
        cardId: String,
        orderIndex: Int,
        selectedChoiceLabel: String?,
        autoEvaluation: CramEvaluation?
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>>? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val result = db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction null
            val states = cramSessionDao.getQuestionStatesForSessionOnce(sessionId)
            val (updatedSession, updatedStates) = CramSessionEngine.applyChoiceSelection(
                session = session,
                existingStates = states,
                cardId = cardId,
                orderIndex = orderIndex,
                selectedChoiceLabel = selectedChoiceLabel,
                autoEvaluation = autoEvaluation,
                nowMs = now
            ) { UUID.randomUUID().toString() }
            val targetState = updatedStates.first { it.cardId == cardId }
            cramSessionDao.upsertQuestionState(targetState)
            cramSessionDao.upsertSession(updatedSession)
            updatedSession to updatedStates
        }
        result
    }

    suspend fun markCramQuestionSkippedIfUnevaluated(
        sessionId: String,
        cardId: String,
        orderIndex: Int
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>>? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction null
            val states = cramSessionDao.getQuestionStatesForSessionOnce(sessionId)
            val (updatedSession, updatedStates) = CramSessionEngine.markQuestionSkippedIfUnevaluated(
                session = session,
                existingStates = states,
                cardId = cardId,
                orderIndex = orderIndex,
                nowMs = now
            ) { UUID.randomUUID().toString() }
            val targetState = updatedStates.firstOrNull { it.cardId == cardId }
            if (targetState != null) {
                cramSessionDao.upsertQuestionState(targetState)
            }
            cramSessionDao.upsertSession(updatedSession)
            updatedSession to updatedStates
        }
    }

    suspend fun saveCramRationaleRevealed(
        sessionId: String,
        cardId: String,
        orderIndex: Int
    ): CramQuestionStateEntity? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction null
            val existing = cramSessionDao.getQuestionState(sessionId, cardId)
            val updated = if (existing != null) {
                existing.copy(
                    orderIndex = orderIndex.coerceAtLeast(0),
                    isRationaleRevealed = true,
                    updatedAt = now
                )
            } else {
                CramQuestionStateEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    cardId = cardId,
                    orderIndex = orderIndex.coerceAtLeast(0),
                    selectedChoiceLabel = null,
                    isRationaleRevealed = true,
                    evaluation = null,
                    isSkipped = false,
                    evaluatedAt = null,
                    updatedAt = now
                )
            }
            cramSessionDao.upsertQuestionState(updated)
            cramSessionDao.upsertSession(session.copy(updatedAt = now))
            updated
        }
    }

    suspend fun saveCramManualEvaluation(
        sessionId: String,
        cardId: String,
        orderIndex: Int,
        evaluation: CramEvaluation
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>>? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val result = db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction null
            val states = cramSessionDao.getQuestionStatesForSessionOnce(sessionId)
            val (updatedSession, updatedStates) = CramSessionEngine.applyManualEvaluation(
                session = session,
                existingStates = states,
                cardId = cardId,
                orderIndex = orderIndex,
                evaluation = evaluation,
                nowMs = now
            ) { UUID.randomUUID().toString() }
            val targetState = updatedStates.first { it.cardId == cardId }
            cramSessionDao.upsertQuestionState(targetState)
            cramSessionDao.upsertSession(updatedSession)
            updatedSession to updatedStates
        }
        if (result != null && result.first.status == CramSessionStatus.COMPLETED) {
            notifyMutated()
        }
        result
    }

    suspend fun updateCramSessionProgress(
        sessionId: String,
        currentIndex: Int,
        orderedCardIds: List<String>? = null
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction
            val nextOrderJson = if (orderedCardIds != null) {
                CramSessionEngine.encodeCardIdsOrder(orderedCardIds)
            } else {
                session.cardIdsOrderJson
            }
            cramSessionDao.upsertSession(
                session.copy(
                    currentIndex = currentIndex.coerceAtLeast(0),
                    cardIdsOrderJson = nextOrderJson,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun completeCramSession(
        sessionId: String
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>>? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val result = db.withTransaction {
            val session = cramSessionDao.getSessionById(sessionId) ?: return@withTransaction null
            val states = cramSessionDao.getQuestionStatesForSessionOnce(sessionId)
            val finalized = CramSessionEngine.finalizeSession(session, states, now)
            cramSessionDao.upsertSession(finalized)
            finalized to states
        }
        if (result != null) {
            notifyMutated()
        }
        result
    }

    suspend fun completeMcqCramSession(
        sessionId: String
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>>? = completeCramSession(sessionId)

    suspend fun getCompletedCramSessions(limit: Int = 50): List<CramSessionEntity> = withContext(Dispatchers.IO) {
        cramSessionDao.getCompletedSessionsOnce(limit)
    }

    private suspend fun mergeCramSessionsInTransaction(
        incomingSessions: List<CramSessionEntity>,
        incomingStates: List<CramQuestionStateEntity>
    ) {
        if (incomingSessions.isEmpty()) return
        val validDeckIds = deckDao.getAllOnce().map { it.id }.toSet()
        val scopedSessions = incomingSessions.filter { it.deckId in validDeckIds }
        if (scopedSessions.isEmpty()) return

        val existingSessions = cramSessionDao.getAllSessionsOnce().associateBy { it.id }
        val toInsert = scopedSessions.filter { it.id !in existingSessions }
        val toUpdate = scopedSessions.filter { incoming ->
            val cur = existingSessions[incoming.id]
            cur != null && incoming.updatedAt > cur.updatedAt
        }
        if (toInsert.isNotEmpty()) toInsert.chunked(500).forEach { cramSessionDao.insertIgnoreSessions(it) }
        if (toUpdate.isNotEmpty()) toUpdate.chunked(500).forEach { cramSessionDao.upsertSessions(it) }

        val validSessionIds = cramSessionDao.getAllSessionsOnce().map { it.id }.toSet()
        val existingStatesByKey = cramSessionDao.getAllQuestionStatesOnce().associateBy { it.sessionId to it.cardId }
        val scopedStates = incomingStates.filter { it.sessionId in validSessionIds }
        val statesToUpsert = scopedStates.filter { incoming ->
            val cur = existingStatesByKey[incoming.sessionId to incoming.cardId]
            cur == null || incoming.updatedAt > cur.updatedAt
        }
        if (statesToUpsert.isNotEmpty()) {
            statesToUpsert.chunked(500).forEach { cramSessionDao.upsertQuestionStates(it) }
        }
    }

    // --- Offline Deck Notes ---

    fun observeDeckNoteCount(deckId: String): Flow<Int> = noteDao.observeCountByDeck(deckId)

    fun observeDeckNotes(deckId: String): Flow<List<DeckNoteEntity>> = noteDao.observeByDeck(deckId)

    suspend fun getDeckNoteById(noteId: String): DeckNoteEntity? = withContext(Dispatchers.IO) {
        noteDao.getById(noteId)
    }

    suspend fun createDeckNote(
        deckId: String,
        title: String,
        document: NoteRichDocument = NoteRichCodec.emptyDocument()
    ): DeckNoteEntity = withContext(Dispatchers.IO) {
        val parentDeck = deckDao.getById(deckId)
        require(parentDeck != null && parentDeck.deletedAt == null) {
            "Deck no longer exists"
        }
        val now = System.currentTimeMillis()
        val existingCount = noteDao.getByDeckOnce(deckId).size
        val cleanTitle = title.trim().ifBlank { "Untitled Note" }
        val normalizedDoc = NoteRichCodec.sanitizeDocument(document)
        val entity = DeckNoteEntity(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            title = cleanTitle,
            contentJson = NoteRichCodec.encode(normalizedDoc),
            plainTextPreview = NoteRichCodec.buildPlainTextPreview(normalizedDoc),
            contentHash = NoteRichCodec.computeContentHash(cleanTitle, normalizedDoc),
            sortOrder = existingCount,
            createdAt = now,
            updatedAt = now
        )
        noteDao.upsert(entity)
        notifyMutated()
        entity
    }

    suspend fun updateDeckNote(
        noteId: String,
        title: String,
        document: NoteRichDocument
    ): DeckNoteEntity? = withContext(Dispatchers.IO) {
        val existing = noteDao.getById(noteId) ?: return@withContext null
        val cleanTitle = title.trim().ifBlank { "Untitled Note" }
        val normalizedDoc = NoteRichCodec.sanitizeDocument(document)
        val updated = existing.copy(
            title = cleanTitle,
            contentJson = NoteRichCodec.encode(normalizedDoc),
            plainTextPreview = NoteRichCodec.buildPlainTextPreview(normalizedDoc),
            contentHash = NoteRichCodec.computeContentHash(cleanTitle, normalizedDoc),
            updatedAt = System.currentTimeMillis()
        )
        noteDao.upsert(updated)
        notifyMutated()
        updated
    }

    suspend fun renameDeckNote(noteId: String, newTitle: String): DeckNoteEntity? = withContext(Dispatchers.IO) {
        val existing = noteDao.getById(noteId) ?: return@withContext null
        val cleanTitle = newTitle.trim().ifBlank { return@withContext existing }
        val doc = NoteRichCodec.decode(existing.contentJson)
        val updated = existing.copy(
            title = cleanTitle,
            contentHash = NoteRichCodec.computeContentHash(cleanTitle, doc),
            updatedAt = System.currentTimeMillis()
        )
        noteDao.upsert(updated)
        notifyMutated()
        updated
    }

    suspend fun softDeleteDeckNote(noteId: String) = withContext(Dispatchers.IO) {
        noteDao.setDeletedAt(noteId, System.currentTimeMillis())
        notifyMutated()
    }

    suspend fun permanentlyDeleteDeckNote(noteId: String) = withContext(Dispatchers.IO) {
        noteDao.deleteById(noteId)
        cleanupUnreferencedNoteAttachments()
        notifyMutated()
    }

    suspend fun saveNoteImageFromUri(uri: Uri): NoteBlock = withContext(Dispatchers.IO) {
        val storage = noteAttachmentStorage ?: error("Note attachment storage unavailable")
        val stored = storage.saveImageFromUri(uri)
        NoteBlock(
            type = NoteBlockType.IMAGE,
            attachmentFileName = stored.fileName,
            attachmentDisplayName = stored.displayName,
            attachmentMimeType = stored.mimeType,
            attachmentSizeBytes = stored.sizeBytes,
            attachmentSha256 = stored.sha256,
            imageWidth = stored.imageWidth,
            imageHeight = stored.imageHeight
        )
    }

    suspend fun saveNoteDocumentFromUri(uri: Uri): NoteBlock = withContext(Dispatchers.IO) {
        val storage = noteAttachmentStorage ?: error("Note attachment storage unavailable")
        val stored = storage.saveDocumentFromUri(uri)
        NoteBlock(
            type = NoteBlockType.DOCUMENT,
            attachmentFileName = stored.fileName,
            attachmentDisplayName = stored.displayName,
            attachmentMimeType = stored.mimeType,
            attachmentSizeBytes = stored.sizeBytes,
            attachmentSha256 = stored.sha256
        )
    }

    suspend fun saveNoteBitmap(
        bitmap: android.graphics.Bitmap,
        displayName: String = "pasted_image.webp"
    ): NoteBlock = withContext(Dispatchers.IO) {
        val storage = noteAttachmentStorage ?: error("Note attachment storage unavailable")
        val stored = storage.saveBitmap(bitmap, displayName)
        NoteBlock(
            type = NoteBlockType.IMAGE,
            attachmentFileName = stored.fileName,
            attachmentDisplayName = stored.displayName,
            attachmentMimeType = stored.mimeType,
            attachmentSizeBytes = stored.sizeBytes,
            attachmentSha256 = stored.sha256,
            imageWidth = stored.imageWidth,
            imageHeight = stored.imageHeight
        )
    }

    fun getNoteAttachmentFile(fileName: String): File? = noteAttachmentStorage?.getFile(fileName)

    private suspend fun cleanupUnreferencedNoteAttachments() {
        val storage = noteAttachmentStorage ?: return
        val referenced = noteDao.getAllIncludingDeletedOnce()
            .flatMap { note ->
                NoteRichCodec.extractAttachmentFileNames(NoteRichCodec.decode(note.contentJson))
            }
            .toSet()
        storage.cleanupUnreferenced(referenced)
    }

    private suspend fun mergeNotesInTransaction(incomingNotes: List<DeckNoteEntity>): Int {
        if (incomingNotes.isEmpty()) return 0
        val validDeckIds = deckDao.getAllOnce().map { it.id }.toSet()
        val existingActive = noteDao.getAllOnce()
        val existingByDeck = existingActive.groupBy { it.deckId }
        val existingById = noteDao.getAllIncludingDeletedOnce().associateBy { it.id }
        val hashSetsByDeck = existingByDeck.mapValues { (_, list) ->
            list.map { n ->
                n.contentHash.ifBlank { NoteRichCodec.computeContentHash(n.title, NoteRichCodec.decode(n.contentJson)) }
            }.toMutableSet()
        }.toMutableMap()

        val toInsert = mutableListOf<DeckNoteEntity>()
        val toUpdate = mutableListOf<DeckNoteEntity>()
        incomingNotes.forEach { rawIncoming ->
            if (rawIncoming.deletedAt != null || rawIncoming.deckId !in validDeckIds) return@forEach
            val incoming = apkgManager.sanitizeNoteEntityForPortableExport(rawIncoming)
            val doc = NoteRichCodec.decode(incoming.contentJson)
            val hash = incoming.contentHash.ifBlank { NoteRichCodec.computeContentHash(incoming.title, doc) }
            val normalized = incoming.copy(
                plainTextPreview = incoming.plainTextPreview.ifBlank { NoteRichCodec.buildPlainTextPreview(doc) },
                contentHash = hash
            )
            val deckHashes = hashSetsByDeck.getOrPut(incoming.deckId) { mutableSetOf() }
            val existingSameId = existingById[incoming.id]
            if (existingSameId != null) {
                if (existingSameId.deletedAt == null &&
                    incoming.updatedAt > existingSameId.updatedAt &&
                    existingSameId.contentHash != hash
                ) {
                    toUpdate.add(normalized)
                    deckHashes.add(hash)
                }
                return@forEach
            }
            if (!deckHashes.add(hash)) return@forEach
            toInsert.add(normalized)
        }
        if (toInsert.isNotEmpty()) {
            toInsert.chunked(200).forEach { noteDao.insertIgnore(it) }
        }
        if (toUpdate.isNotEmpty()) {
            toUpdate.chunked(200).forEach { noteDao.upsertAll(it) }
        }
        return toInsert.size + toUpdate.size
    }

    suspend fun buildLocalApkjPayload(): ApkjPayload = ApkjPayload(
        categories = categoryDao.getAllOnce(),
        decks = deckDao.getAllOnce(),
        cards = cardDao.getAllOnce(),
        cardImages = cardImageDao.getAllOnce(),
        reviewHistory = historyDao.getAllOnce(),
        settings = settingsDao.getAllOnce().filter { CrossPlatformSyncEngine.isSyncableSettingKey(it.key) },
        diagnosticAssessments = diagnosticDao.getAllAssessmentsOnce(),
        diagnosticQuestionResults = diagnosticDao.getAllQuestionResultsOnce(),
        deckNotes = noteDao.getAllOnce(),
        cramSessions = cramSessionDao.getAllSessionsOnce(),
        cramQuestionStates = cramSessionDao.getAllQuestionStatesOnce(),
        activityLogs = activityLogDao.getAllOnce(),
        fsrsParameterSets = getParameterSetsForExport()
    )

    suspend fun getSyncRecordBaseIndex(): Map<String, SyncRecordIndexEntry> {
        return syncRecordStateDao.getAllOnce().mapNotNull { row ->
            val type = SyncEntityType.entries.firstOrNull { it.name == row.entityType } ?: return@mapNotNull null
            SyncRecordIndexEntry(
                entityType = type,
                entityId = row.entityId,
                updatedAt = row.baseUpdatedAt,
                deletedAt = row.baseDeletedAt,
                contentHash = row.baseContentHash
            )
        }.associateBy { it.key }
    }

    suspend fun replaceSyncRecordBaseIndex(entries: List<SyncRecordIndexEntry>, syncedAt: Long) {
        db.withTransaction {
            syncRecordStateDao.clearAll()
            if (entries.isNotEmpty()) {
                val rows = entries.map { entry ->
                    SyncRecordStateEntity(
                        entityType = entry.entityType.name,
                        entityId = entry.entityId,
                        baseUpdatedAt = entry.updatedAt,
                        baseDeletedAt = entry.deletedAt,
                        baseContentHash = entry.contentHash,
                        lastSyncedAt = syncedAt
                    )
                }
                rows.chunked(500).forEach { syncRecordStateDao.upsertAll(it) }
            }
        }
    }

    suspend fun applyCrossPlatformMergedPayload(
        payload: ApkjPayload,
        newBaseIndex: List<SyncRecordIndexEntry>,
        syncedAt: Long
    ): ApkjRestoreSummary {
        val rushPayload = RushSyncPayload(
            categories = payload.categories,
            decks = payload.decks,
            cards = payload.cards,
            cardImages = payload.cardImages,
            reviewHistory = payload.reviewHistory,
            settings = payload.settings.filter { CrossPlatformSyncEngine.isSyncableSettingKey(it.key) },
            activityLogs = payload.activityLogs,
            diagnosticAssessments = payload.diagnosticAssessments,
            diagnosticQuestionResults = payload.diagnosticQuestionResults,
            deckNotes = payload.deckNotes,
            cramSessions = payload.cramSessions,
            cramQuestionStates = payload.cramQuestionStates,
            fsrsParameterSets = payload.fsrsParameterSets
        )
        val summary = restoreFromRushSyncPayload(rushPayload, replaceExisting = true)
        replaceSyncRecordBaseIndex(newBaseIndex, syncedAt)
        return summary
    }
}

data class EmptyTrashResult(
    val decksDeleted: Int,
    val cardsDeleted: Int,
    val categoriesDeleted: Int
)

data class LocalDataSummary(
    val deckCount: Int,
    val cardCount: Int,
    val reviewCount: Int,
    val latestActivityAt: Long
)

data class GlobalSearchResults(
    val decks: List<DeckWithStats> = emptyList(),
    val cards: List<CardSearchHit> = emptyList(),
    val categories: List<CategoryEntity> = emptyList()
)

data class LoadedMcqCramSession(
    val session: CramSessionEntity,
    val orderedCards: List<CardEntity>,
    val questionStatesByCardId: Map<String, CramQuestionStateEntity>,
    val imagesByCard: Map<String, List<CardImageEntity>>
)

data class ValidatedApkgBackup(
    val inspection: ApkgArchiveInspection,
    val rushMetadata: RushSyncMetadata?,
    val apkgSha256: String
)
