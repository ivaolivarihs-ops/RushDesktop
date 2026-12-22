package com.rush.flashcards.ui

import android.app.Application
import android.content.res.Configuration
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rush.flashcards.RushApplication
import com.rush.flashcards.data.drive.DriveBackupFile
import com.rush.flashcards.data.drive.DriveBackupStatus
import com.rush.flashcards.data.export.DetectedPackageType
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.importer.*
import com.rush.flashcards.data.local.dao.CardSearchHit
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.dao.ReviewHistoryItem
import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.data.repository.ApkgDuplicatePreview
import com.rush.flashcards.data.repository.ApkgDuplicateStrategy
import com.rush.flashcards.data.repository.ApkgImportSummary
import com.rush.flashcards.data.repository.GlobalSearchResults
import com.rush.flashcards.domain.*
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.ui.theme.RushLauncherIconManager
import com.rush.flashcards.ui.theme.RushThemePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate


data class QuizletBatchDraftItem(
    val id: String,
    val url: String,
    val setId: String?,
    val subdeckTitle: String,
    val isValid: Boolean,
    val isDuplicateInBatch: Boolean,
    val existingDeckTitle: String? = null,
    val selected: Boolean = true
)

enum class QuizletBatchItemStatus {
    SUCCESS,
    AUTH_REQUIRED,
    FAILED,
    SKIPPED_DUPLICATE
}

data class QuizletBatchItemResult(
    val url: String,
    val setId: String?,
    val subdeckTitle: String,
    val status: QuizletBatchItemStatus,
    val cardCount: Int = 0,
    val createdDeckId: String? = null,
    val message: String = ""
)

data class QuizletBulkImportState(
    val drafts: List<QuizletBatchDraftItem> = emptyList(),
    val destinationMainDeckId: String? = null,
    val isRunning: Boolean = false,
    val currentIndex: Int = 0,
    val totalToImport: Int = 0,
    val currentTitle: String = "",
    val results: List<QuizletBatchItemResult> = emptyList()
)

data class QuizletFolderSetDraft(
    val url: String,
    val setId: String,
    val title: String,
    val cardCount: Int? = null,
    val existingDeckTitle: String? = null,
    val selected: Boolean = true
)

data class QuizletFolderImportState(
    val folderUrl: String = "",
    val folderTitle: String = "",
    val sets: List<QuizletFolderSetDraft> = emptyList(),
    val createdMainDeckId: String? = null,
    val isLoading: Boolean = false,
    val isImporting: Boolean = false,
    val currentIndex: Int = 0,
    val totalToImport: Int = 0,
    val currentTitle: String = "",
    val results: List<QuizletBatchItemResult> = emptyList()
)

data class DeckCardsPagingState(
    val deckId: String,
    val cards: List<CardEntity> = emptyList(),
    val totalCount: Int = 0,
    val imagesByCard: Map<String, List<CardImageEntity>> = emptyMap(),
    val isInitialLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false
)

data class PendingApkgImport(
    val uri: Uri,
    val fileName: String,
    val preview: ApkgDuplicatePreview? = null,
    val isScanning: Boolean = false,
    val keepDuplicateKeys: Set<String> = emptySet(),
    val detectedType: DetectedPackageType = DetectedPackageType.APKG
)

data class ImportDuplicateReviewItem(
    val id: String,
    val importedFront: String,
    val importedBack: String,
    val matchedFront: String,
    val matchedBack: String,
    val similarityPercent: Int,
    val keep: Boolean = false
)

private data class PendingQuizletSetImport(
    val studySet: ImportedStudySet,
    val title: String?,
    val parentDeckId: String?,
    val url: String,
    val setId: String?
)

private enum class QuizletReviewContext { SINGLE, BULK, FOLDER }

data class ActiveMcqCramUiState(
    val deckId: String? = null,
    val difficultyFilterKey: String? = null,
    val cardFilterKey: String? = null,
    val session: CramSessionEntity? = null,
    val orderedCards: List<CardEntity> = emptyList(),
    val questionStatesByCardId: Map<String, CramQuestionStateEntity> = emptyMap(),
    val imagesByCard: Map<String, List<CardImageEntity>> = emptyMap(),
    val isLoading: Boolean = false
)

data class DiagnosticActiveSessionState(
    val assessment: DiagnosticAssessmentEntity? = null,
    val results: List<DiagnosticQuestionResultEntity> = emptyList(),
    val activeQuestion: DiagnosticQuestionResultEntity? = null,
    val imagesByCard: Map<String, List<CardImageEntity>> = emptyMap(),
    val isLoading: Boolean = false,
    val isSubmitting: Boolean = false
)

class RushViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = (application as RushApplication).repository
    private val driveCoordinator = (application as RushApplication).driveBackupCoordinator
    val driveBackupStatus: StateFlow<DriveBackupStatus> = driveCoordinator.status
    private val quizletImporter = QuizletImporter()
    private val bulkImporter = BulkImporter()
    private val undoRedoManager = UndoRedoManager()

    val destinationSearchIndex: StateFlow<DestinationSearchIndex> = repo.observeDestinationSearchIndex()
        .stateIn(viewModelScope, SharingStarted.Eagerly, DestinationSearchIndex.EMPTY)

    private val _activeMoveSession = MutableStateFlow<InteractiveMoveSession?>(null)
    val activeMoveSession: StateFlow<InteractiveMoveSession?> = _activeMoveSession.asStateFlow()

    private val _isExecutingMove = MutableStateFlow(false)
    val isExecutingMove: StateFlow<Boolean> = _isExecutingMove.asStateFlow()

    val blockedDeckIdsInMove: StateFlow<Set<String>> =
        combine(activeMoveSession, destinationSearchIndex) { session, index ->
            InteractiveMoveValidator.computeBlockedDeckIds(session, index)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val currentMoveValidation: StateFlow<MoveDestinationValidation> =
        combine(activeMoveSession, destinationSearchIndex) { session, index ->
            if (session == null) {
                MoveDestinationValidation(canMoveHere = false)
            } else {
                InteractiveMoveValidator.validateMoveDestination(
                    session = session,
                    targetDeckId = session.currentBrowsingDeckId,
                    searchIndex = index
                )
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, MoveDestinationValidation(canMoveHere = false))

    val currentMoveLocationTitle: StateFlow<String> =
        combine(activeMoveSession, destinationSearchIndex) { session, index ->
            val browsingId = session?.currentBrowsingDeckId
            if (browsingId == null) {
                "Home"
            } else {
                index.entriesById[browsingId]?.title ?: "Selected Deck"
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, "Home")

    fun startMoveDecks(deckIds: Set<String>, initialBrowsingDeckId: String? = null) {
        if (deckIds.isEmpty()) return
        _activeMoveSession.value = InteractiveMoveSession(
            itemType = MoveItemType.DECKS,
            selectedIds = deckIds,
            sourceDeckId = initialBrowsingDeckId,
            currentBrowsingDeckId = initialBrowsingDeckId
        )
    }

    fun startMoveCards(
        cardIds: Set<String>,
        sourceDeckId: String? = null,
        initialBrowsingDeckId: String? = sourceDeckId
    ) {
        if (cardIds.isEmpty()) return
        _activeMoveSession.value = InteractiveMoveSession(
            itemType = MoveItemType.CARDS,
            selectedIds = cardIds,
            sourceDeckId = sourceDeckId,
            currentBrowsingDeckId = initialBrowsingDeckId
        )
    }

    fun updateMoveBrowsingLocation(deckId: String?) {
        val current = _activeMoveSession.value ?: return
        if (current.currentBrowsingDeckId != deckId) {
            _activeMoveSession.value = current.copy(currentBrowsingDeckId = deckId)
        }
    }

    fun cancelMoveSession() {
        if (!_isExecutingMove.value) {
            _activeMoveSession.value = null
        }
    }

    fun confirmMoveToCurrentLocation(onSuccess: (() -> Unit)? = null) {
        val session = _activeMoveSession.value ?: return
        if (_isExecutingMove.value) return
        val validation = InteractiveMoveValidator.validateMoveDestination(
            session = session,
            targetDeckId = session.currentBrowsingDeckId,
            searchIndex = destinationSearchIndex.value
        )
        if (!validation.canMoveHere) {
            _statusMessage.value = validation.reason ?: "Open a valid destination deck"
            return
        }
        viewModelScope.launch {
            _isExecutingMove.value = true
            try {
                when (session.itemType) {
                    MoveItemType.DECKS -> {
                        val action = repo.moveDecksToParentTracked(
                            deckIds = session.selectedIds.toList(),
                            newParentDeckId = session.currentBrowsingDeckId
                        )
                        if (action != null) {
                            undoRedoManager.record(action)
                            syncUndoState()
                            val movedCount = action.beforeDecks.size
                            _statusMessage.value = "Moved $movedCount deck${if (movedCount == 1) "" else "s"}"
                        } else {
                            _statusMessage.value = "Cannot move a deck into itself or its subdeck"
                        }
                    }
                    MoveItemType.CARDS -> {
                        val targetDeckId = session.currentBrowsingDeckId ?: return@launch
                        val action = repo.moveCardsToDeckTracked(
                            cardIds = session.selectedIds.toList(),
                            targetDeckId = targetDeckId
                        )
                        val count = action?.beforeCards?.size ?: session.selectedIds.size
                        if (action != null) {
                            undoRedoManager.record(action)
                            syncUndoState()
                        }
                        _statusMessage.value = "Moved $count flashcard${if (count == 1) "" else "s"}"
                    }
                }
                _activeMoveSession.value = null
                onSuccess?.invoke()
            } finally {
                _isExecutingMove.value = false
            }
        }
    }

    val allDecks: StateFlow<List<DeckWithStats>> = repo.observeAllDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val totalCardCount: StateFlow<Int> = repo.observeTotalCardCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _analyticsDashboard = MutableStateFlow<StudyAnalyticsDashboard?>(null)
    val analyticsDashboard: StateFlow<StudyAnalyticsDashboard?> = _analyticsDashboard.asStateFlow()
    private var analyticsDirty: Boolean = true

    private val _selectedDeckAnalytics = MutableStateFlow<DeckDetailAnalytics?>(null)
    val selectedDeckAnalytics: StateFlow<DeckDetailAnalytics?> = _selectedDeckAnalytics.asStateFlow()

    val topLevelDecks: StateFlow<List<DeckWithStats>> = repo.observeTopLevelDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val favoriteDecks: StateFlow<List<DeckWithStats>> = repo.observeFavoriteDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recentlyStudied: StateFlow<List<DeckWithStats>> = repo.observeRecentlyStudied()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val categories: StateFlow<List<CategoryEntity>> = repo.observeCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recentHistory: StateFlow<List<ReviewHistoryItem>> = repo.observeRecentHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recentlyAddedCards: StateFlow<List<CardEntity>> = repo.observeRecentlyAddedCards(200)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val activityLogs: StateFlow<List<ActivityLogEntity>> = repo.observeActivityLogs(150)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val heatmapCounts: StateFlow<Map<LocalDate, Int>> = repo.observeHeatmapTimestamps()
        .map { timestamps -> DeckOrganizer.buildHeatmapCounts(timestamps) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val totalReviews: StateFlow<Int> = repo.observeTotalReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val knownReviews: StateFlow<Int> = repo.observeKnownReviews()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val deletedDecks: StateFlow<List<DeckEntity>> = repo.observeDeletedDecks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedCards: StateFlow<List<CardEntity>> = repo.observeDeletedCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deletedCategories: StateFlow<List<CategoryEntity>> = repo.observeDeletedCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val initialSavedThemeMode: String? = RushThemePreferences.getSavedThemeMode(application)
    private val initialSavedTextScale: Float = RushThemePreferences.getSavedTextScale(application)

    private val _themeMode = MutableStateFlow(initialSavedThemeMode ?: "system")
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _textScale = MutableStateFlow(initialSavedTextScale)
    val textScale: StateFlow<Float> = _textScale.asStateFlow()

    private val _isThemeReady = MutableStateFlow(initialSavedThemeMode != null)
    val isThemeReady: StateFlow<Boolean> = _isThemeReady.asStateFlow()

    @Volatile
    private var pendingThemeWrites = 0

    @Volatile
    private var pendingScaleWrites = 0

    val timerPreferences: StateFlow<StudyTimerPreferences> = repo.observeSettings()
        .map { list ->
            val settingsMap = HashMap<String, String>(list.size)
            for (item in list) {
                settingsMap[item.key] = item.value
            }
            StudyTimerConfig.parsePreferences(settingsMap)
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyTimerPreferences())

    val flashcardTimerEnabled: StateFlow<Boolean> = timerPreferences
        .map { it.flashcard.enabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyTimerKind.FLASHCARD.defaultEnabled)
    val flashcardTimerDurationSec: StateFlow<Int> = timerPreferences
        .map { it.flashcard.durationSec }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyTimerKind.FLASHCARD.defaultDurationSec)
    val mcqTimerEnabled: StateFlow<Boolean> = timerPreferences
        .map { it.multipleChoice.enabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyTimerKind.MULTIPLE_CHOICE.defaultEnabled)
    val mcqTimerDurationSec: StateFlow<Int> = timerPreferences
        .map { it.multipleChoice.durationSec }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyTimerKind.MULTIPLE_CHOICE.defaultDurationSec)

    val completedGuideIds: StateFlow<Set<String>> = repo.observeSettings()
        .map { list ->
            val raw = list.firstOrNull { it.key == GuideCatalog.COMPLETED_GUIDES_SETTING_KEY }?.value
            GuideCatalog.parseCompletedIds(raw)
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _schedulingSettings = MutableStateFlow(SchedulingSettings())
    val schedulingSettings: StateFlow<SchedulingSettings> = _schedulingSettings.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val deckCardsCache = object : LinkedHashMap<String, DeckCardsPagingState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DeckCardsPagingState>?): Boolean = size > 8
    }
    private val staleDeckIds = mutableSetOf<String>()
    private val _activeDeckCards = MutableStateFlow(DeckCardsPagingState(deckId = ""))
    val activeDeckCards: StateFlow<DeckCardsPagingState> = _activeDeckCards.asStateFlow()

    // --- Smart Weekly Diagnostic Assessment State ---
    val homeDiagnosticState: StateFlow<HomeDiagnosticState> = repo.observeHomeDiagnosticState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeDiagnosticState())

    val completedDiagnostics: StateFlow<List<DiagnosticAssessmentEntity>> = repo.observeCompletedDiagnostics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _diagnosticPoolPreview = MutableStateFlow<DiagnosticPoolPreview?>(null)
    val diagnosticPoolPreview: StateFlow<DiagnosticPoolPreview?> = _diagnosticPoolPreview.asStateFlow()

    private val _activeMcqCramSession = MutableStateFlow(ActiveMcqCramUiState())
    val activeMcqCramSession: StateFlow<ActiveMcqCramUiState> = _activeMcqCramSession.asStateFlow()
    private val cramWriteMutex = Mutex()

    private val _activeDiagnosticSession = MutableStateFlow(DiagnosticActiveSessionState())
    val activeDiagnosticSession: StateFlow<DiagnosticActiveSessionState> = _activeDiagnosticSession.asStateFlow()

    private val _diagnosticResultsReport = MutableStateFlow<DiagnosticResultsReport?>(null)
    val diagnosticResultsReport: StateFlow<DiagnosticResultsReport?> = _diagnosticResultsReport.asStateFlow()

    private val _isLoadingDiagnosticResults = MutableStateFlow(false)
    val isLoadingDiagnosticResults: StateFlow<Boolean> = _isLoadingDiagnosticResults.asStateFlow()

    init {
        val prevMutated = repo.onDataMutated
        repo.onDataMutated = {
            analyticsDirty = true
            synchronized(deckCardsCache) {
                staleDeckIds.addAll(deckCardsCache.keys)
            }
            val activeId = _activeDeckCards.value.deckId
            if (activeId.isNotBlank()) {
                refreshActiveDeckCards(activeId)
            }
            prevMutated?.invoke()
        }
        viewModelScope.launch {
            repo.observeSettings().collect { list ->
                val dbTheme = list.firstOrNull { it.key == "theme_mode" }?.value?.takeIf { it.isNotBlank() }
                if (pendingThemeWrites == 0) {
                    val cachedTheme = RushThemePreferences.getSavedThemeMode(getApplication())
                    if (cachedTheme == null && dbTheme != null) {
                        _themeMode.value = dbTheme
                        RushThemePreferences.saveThemeMode(getApplication(), dbTheme)
                    } else if (cachedTheme != null && dbTheme != null && dbTheme != _themeMode.value) {
                        _themeMode.value = dbTheme
                        RushThemePreferences.saveThemeMode(getApplication(), dbTheme)
                    }
                }

                val dbScale = list.firstOrNull { it.key == "text_scale" }?.value?.toFloatOrNull()?.coerceIn(0.85f, 1.35f)
                if (pendingScaleWrites == 0 && dbScale != null && dbScale != _textScale.value) {
                    _textScale.value = dbScale
                    RushThemePreferences.saveTextScale(getApplication(), dbScale)
                }

                if (!_isThemeReady.value) {
                    _isThemeReady.value = true
                }
                val app = getApplication<Application>()
                val systemDark = (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                RushLauncherIconManager.syncLauncherIcon(
                    app,
                    RushAppTheme.fromKey(_themeMode.value, systemDark)
                )
            }
        }
        viewModelScope.launch {
            driveCoordinator.events.collect { msg ->
                if (msg != null) {
                    _statusMessage.value = msg
                    driveCoordinator.clearEvent()
                }
            }
        }
    }
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow(GlobalSearchResults())
    val searchResults: StateFlow<GlobalSearchResults> = _searchResults.asStateFlow()
    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _quizletWebViewRequest = MutableStateFlow<ImportResult.RequiresWebView?>(null)
    val quizletWebViewRequest: StateFlow<ImportResult.RequiresWebView?> = _quizletWebViewRequest.asStateFlow()

    private val _quizletFolderWebViewRequest = MutableStateFlow<QuizletFolderResult.RequiresWebView?>(null)
    val quizletFolderWebViewRequest: StateFlow<QuizletFolderResult.RequiresWebView?> = _quizletFolderWebViewRequest.asStateFlow()

    private val _quizletFolderState = MutableStateFlow(QuizletFolderImportState())
    val quizletFolderState: StateFlow<QuizletFolderImportState> = _quizletFolderState.asStateFlow()

    private val _quizletBulkState = MutableStateFlow(QuizletBulkImportState())
    val quizletBulkState: StateFlow<QuizletBulkImportState> = _quizletBulkState.asStateFlow()
    private var quizletWebViewParentDeckId: String? = null

    private val _importDuplicateReview = MutableStateFlow<List<ImportDuplicateReviewItem>>(emptyList())
    val importDuplicateReview: StateFlow<List<ImportDuplicateReviewItem>> = _importDuplicateReview.asStateFlow()
    private var pendingQuizletImports: List<PendingQuizletSetImport> = emptyList()
    private var pendingQuizletContext: QuizletReviewContext? = null
    private var pendingQuizletFolderTitle: String? = null
    private var pendingSingleQuizletSuccess: ((String) -> Unit)? = null

    private val _bulkRawText = MutableStateFlow("")
    val bulkRawText: StateFlow<String> = _bulkRawText.asStateFlow()
    private val _bulkFileName = MutableStateFlow<String?>(null)
    val bulkFileName: StateFlow<String?> = _bulkFileName.asStateFlow()
    private val _bulkParseResult = MutableStateFlow<BulkParseResult?>(null)
    val bulkParseResult: StateFlow<BulkParseResult?> = _bulkParseResult.asStateFlow()

    private val _pendingApkgImport = MutableStateFlow<PendingApkgImport?>(null)
    val pendingApkgImport: StateFlow<PendingApkgImport?> = _pendingApkgImport.asStateFlow()
    val pendingApkgFileName: StateFlow<String?> = _pendingApkgImport
        .map { it?.fileName }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val _apkgImportSummary = MutableStateFlow<ApkgImportSummary?>(null)
    val apkgImportSummary: StateFlow<ApkgImportSummary?> = _apkgImportSummary.asStateFlow()

    fun clearStatusMessage() { _statusMessage.value = null }
    fun getImageFile(fileName: String): File? = repo.getImageFile(fileName)

    private fun syncUndoState() {
        _canUndo.value = undoRedoManager.canUndo
        _canRedo.value = undoRedoManager.canRedo
    }

    fun observeDeck(deckId: String): Flow<DeckEntity?> = repo.observeDeck(deckId)
    fun observeDeckModeStats(deckId: String): Flow<DeckModeStats> = repo.observeDeckModeStats(deckId)
    fun observeImagesByDeck(deckId: String): Flow<Map<String, List<CardImageEntity>>> = repo.observeImagesByDeck(deckId)
    suspend fun loadImagesForCards(cards: List<CardEntity>): Map<String, List<CardImageEntity>> =
        repo.getImagesForCardIds(cards.map { it.id })

    fun ensureDeckCardsLoaded(deckId: String, pageSize: Int = 60) {
        val cached = synchronized(deckCardsCache) {
            val isStale = deckId in staleDeckIds
            if (!isStale) deckCardsCache[deckId] else null
        }
        if (cached != null) {
            _activeDeckCards.value = cached
            return
        }
        if (_activeDeckCards.value.deckId == deckId && _activeDeckCards.value.isInitialLoading) return
        _activeDeckCards.value = DeckCardsPagingState(deckId = deckId, isInitialLoading = true)
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val total = repo.getDeckCardCountOnce(deckId)
                val firstPage = repo.getDeckCardsPage(deckId, limit = pageSize, offset = 0)
                val images = repo.getImagesForCardIds(firstPage.map { it.id })
                DeckCardsPagingState(
                    deckId = deckId,
                    cards = firstPage,
                    totalCount = total,
                    imagesByCard = images,
                    isInitialLoading = false,
                    isLoadingMore = false,
                    hasMore = firstPage.size < total
                )
            }
            synchronized(deckCardsCache) {
                staleDeckIds.remove(deckId)
                deckCardsCache[deckId] = loaded
            }
            if (_activeDeckCards.value.deckId == deckId) {
                _activeDeckCards.value = loaded
            }
        }
    }

    private fun refreshActiveDeckCards(deckId: String) {
        val currentCount = _activeDeckCards.value.takeIf { it.deckId == deckId }?.cards?.size ?: 60
        val limit = maxOf(60, currentCount)
        viewModelScope.launch {
            val refreshed = withContext(Dispatchers.IO) {
                val total = repo.getDeckCardCountOnce(deckId)
                val page = repo.getDeckCardsPage(deckId, limit = limit, offset = 0)
                val images = repo.getImagesForCardIds(page.map { it.id })
                DeckCardsPagingState(
                    deckId = deckId,
                    cards = page,
                    totalCount = total,
                    imagesByCard = images,
                    isInitialLoading = false,
                    isLoadingMore = false,
                    hasMore = page.size < total
                )
            }
            synchronized(deckCardsCache) {
                staleDeckIds.remove(deckId)
                deckCardsCache[deckId] = refreshed
            }
            if (_activeDeckCards.value.deckId == deckId) {
                _activeDeckCards.value = refreshed
            }
        }
    }

    fun loadMoreDeckCards(deckId: String, pageSize: Int = 60) {
        val current = _activeDeckCards.value
        if (current.deckId != deckId || current.isInitialLoading || current.isLoadingMore || !current.hasMore) return
        _activeDeckCards.value = current.copy(isLoadingMore = true)
        viewModelScope.launch {
            val nextState = withContext(Dispatchers.IO) {
                val offset = current.cards.size
                val nextPage = repo.getDeckCardsPage(deckId, limit = pageSize, offset = offset)
                val nextImages = repo.getImagesForCardIds(nextPage.map { it.id })
                val mergedCards = current.cards + nextPage
                val mergedImages = current.imagesByCard + nextImages
                val total = maxOf(current.totalCount, mergedCards.size)
                current.copy(
                    cards = mergedCards,
                    totalCount = total,
                    imagesByCard = mergedImages,
                    isLoadingMore = false,
                    hasMore = nextPage.size == pageSize && mergedCards.size < total
                )
            }
            synchronized(deckCardsCache) {
                deckCardsCache[deckId] = nextState
            }
            if (_activeDeckCards.value.deckId == deckId) {
                _activeDeckCards.value = nextState
            }
        }
    }

    suspend fun getAllCardIdsInDeck(deckId: String): List<String> = repo.getDeckCardIdsOnce(deckId)

    fun refreshAnalyticsDashboardIfNeeded(force: Boolean = false) {
        if (!force && !analyticsDirty && _analyticsDashboard.value != null) return
        viewModelScope.launch {
            val built = repo.loadAnalyticsDashboard()
            _analyticsDashboard.value = built
            analyticsDirty = false
        }
    }

    fun loadDeckDetailAnalytics(deckId: String?) {
        if (deckId == null) {
            _selectedDeckAnalytics.value = null
            return
        }
        viewModelScope.launch {
            _selectedDeckAnalytics.value = repo.loadDeckDetailAnalytics(deckId)
        }
    }

    fun observeSubdecks(parentDeckId: String): Flow<List<DeckWithStats>> = repo.observeSubdecks(parentDeckId)
    fun observeCards(deckId: String): Flow<List<CardEntity>> = repo.observeCards(deckId)
    fun observeDecksByCategory(categoryId: String): Flow<List<DeckWithStats>> = repo.observeDecksByCategory(categoryId)
    fun observeFavoriteCards(query: String): Flow<List<CardSearchHit>> = repo.observeFavoriteCards(query)

    suspend fun loadCombinedMainDeckQueue(
        mainDeckId: String,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> {
        return withContext(Dispatchers.IO) {
            val cardsBySub = repo.getCardsBySubdeckForMainDeck(mainDeckId)
            DeckOrganizer.buildCombinedMainDeckQueue(cardsBySub, cardFilter = cardFilter)
        }
    }

    suspend fun loadCombinedMainDeckQueueWithNextDue(
        mainDeckId: String,
        cardFilter: StudyCardFilter? = null
    ): Pair<List<CardEntity>, Long?> {
        return withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cardsBySub = repo.getCardsBySubdeckForMainDeck(mainDeckId)
            val queue = DeckOrganizer.buildCombinedMainDeckQueue(
                cardsBySub,
                nowMs = now,
                cardFilter = cardFilter
            )
            val nextDue = DeckOrganizer.nextDueTimestamp(
                cardsBySub.values.flatten(),
                nowMs = now,
                cardFilter = cardFilter
            )
            queue to nextDue
        }
    }

    fun moveCardsToDeck(cardIds: List<String>, targetDeckId: String) {
        if (cardIds.isEmpty() || _isExecutingMove.value) return
        viewModelScope.launch {
            _isExecutingMove.value = true
            try {
                val action = repo.moveCardsToDeckTracked(cardIds, targetDeckId)
                if (action != null) {
                    undoRedoManager.record(action)
                    syncUndoState()
                }
                _statusMessage.value = "Moved ${action?.beforeCards?.size ?: cardIds.size} card(s)"
            } finally {
                _isExecutingMove.value = false
            }
        }
    }

    fun softDeleteCards(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            val action = repo.softDeleteCardsBatchTracked(cardIds)
            if (action != null) {
                undoRedoManager.record(action)
                syncUndoState()
            }
            _statusMessage.value = "Moved ${action?.beforeCards?.size ?: cardIds.size} card(s) to Trash"
        }
    }

    suspend fun loadCombinedCramQueue(
        rootDeckId: String,
        filterDifficulty: CramDifficulty?,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> =
        loadCombinedCramQueue(
            rootDeckId,
            if (filterDifficulty != null) setOf(filterDifficulty) else emptySet(),
            cardFilter
        )

    suspend fun loadCombinedCramQueue(
        rootDeckId: String,
        filterDifficulties: Set<CramDifficulty>,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> {
        return withContext(Dispatchers.IO) {
            val cards = repo.getAllCardsInScope(rootDeckId)
            DeckOrganizer.buildCramQueue(cards, filterDifficulties, cardFilter = cardFilter)
        }
    }

    fun createDeck(
        title: String,
        description: String = "",
        categoryId: String? = null,
        parentDeckId: String? = null,
        isMainDeck: Boolean = false,
        programCategoryId: String? = null,
        courseCategoryId: String? = null,
        topicCategoryId: String? = null
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val deck = repo.createDeck(
                title = title,
                description = description,
                categoryId = categoryId,
                parentDeckId = parentDeckId,
                isMainDeck = isMainDeck,
                programCategoryId = programCategoryId,
                courseCategoryId = courseCategoryId,
                topicCategoryId = topicCategoryId
            )
            undoRedoManager.record(UndoableAction.CreateDeck(deck))
            syncUndoState()
            _statusMessage.value = "Created '$title'"
        }
    }

    fun createDeckAndOpen(
        title: String,
        description: String = "",
        categoryId: String? = null,
        parentDeckId: String? = null,
        isMainDeck: Boolean = false,
        programCategoryId: String? = null,
        courseCategoryId: String? = null,
        topicCategoryId: String? = null,
        onCreated: (String) -> Unit
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val deck = repo.createDeck(
                title = title,
                description = description,
                categoryId = categoryId,
                parentDeckId = parentDeckId,
                isMainDeck = isMainDeck,
                programCategoryId = programCategoryId,
                courseCategoryId = courseCategoryId,
                topicCategoryId = topicCategoryId
            )
            undoRedoManager.record(UndoableAction.CreateDeck(deck))
            syncUndoState()
            _statusMessage.value = "Created '${deck.title}'"
            onCreated(deck.id)
        }
    }

    fun moveSubdeck(deckId: String, newParentDeckId: String?) {
        viewModelScope.launch {
            val before = repo.getDeckById(deckId)
            val moved = repo.moveSubdeck(deckId, newParentDeckId)
            if (moved && before != null) {
                val after = repo.getDeckById(deckId)
                if (after != null && before != after) {
                    undoRedoManager.record(
                        UndoableAction.UpdateDecks(
                            description = "Move deck",
                            beforeDecks = listOf(before),
                            afterDecks = listOf(after)
                        )
                    )
                    syncUndoState()
                }
            }
            _statusMessage.value = if (moved) "Moved deck" else "Cannot move a deck into itself or its subdeck"
        }
    }

    fun moveDecksToParent(deckIds: List<String>, newParentDeckId: String?) {
        if (deckIds.isEmpty() || _isExecutingMove.value) return
        viewModelScope.launch {
            _isExecutingMove.value = true
            try {
                val action = repo.moveDecksToParentTracked(deckIds, newParentDeckId)
                if (action != null) {
                    undoRedoManager.record(action)
                    syncUndoState()
                    val movedCount = action.beforeDecks.size
                    _statusMessage.value = "Moved $movedCount deck(s)"
                } else {
                    _statusMessage.value = "Cannot move a deck into itself or its subdeck"
                }
            } finally {
                _isExecutingMove.value = false
            }
        }
    }

    fun deleteDecksBatch(deckIds: List<String>) {
        if (deckIds.isEmpty()) return
        viewModelScope.launch {
            val action = repo.softDeleteDecksTracked(deckIds)
            if (action != null) {
                undoRedoManager.record(action)
                syncUndoState()
            }
            _statusMessage.value = "Moved ${deckIds.distinct().size} deck(s) to Trash"
        }
    }

    fun deleteCardsBatch(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            val action = repo.softDeleteCardsBatchTracked(cardIds)
            if (action != null) {
                undoRedoManager.record(action)
                syncUndoState()
            }
            _statusMessage.value = "Moved ${cardIds.distinct().size} card(s) to Trash"
        }
    }

    fun reorderDecks(orderedDeckIds: List<String>) {
        if (orderedDeckIds.isEmpty()) return
        viewModelScope.launch {
            val beforeDecks = repo.getDecksByIds(orderedDeckIds)
            repo.updateDeckOrders(orderedDeckIds)
            val afterDecks = repo.getDecksByIds(orderedDeckIds)
            if (beforeDecks.isNotEmpty() && beforeDecks != afterDecks) {
                undoRedoManager.recordGrouped(
                    action = UndoableAction.UpdateDecks(
                        description = "Reorder decks",
                        beforeDecks = beforeDecks,
                        afterDecks = afterDecks
                    ),
                    groupKey = "reorder_decks:${orderedDeckIds.sorted().joinToString(",")}"
                )
                syncUndoState()
            }
        }
    }

    fun clearStudyActivity() {
        viewModelScope.launch {
            repo.clearStudyActivityDisplay()
            _statusMessage.value = "Recent study activity cleared (statistics preserved)"
        }
    }

    fun swapCardImages(cardId: String) {
        viewModelScope.launch {
            val beforeCard = repo.getCardById(cardId) ?: return@launch
            val beforeImages = repo.getImagesForCardIds(listOf(cardId))[cardId].orEmpty()
            repo.swapCardImagesSide(cardId)
            val afterImages = repo.getImagesForCardIds(listOf(cardId))[cardId].orEmpty()
            if (beforeImages != afterImages) {
                undoRedoManager.record(
                    UndoableAction.UpdateCards(
                        description = "Swap card images",
                        beforeCards = listOf(beforeCard),
                        afterCards = listOf(beforeCard),
                        beforeImages = beforeImages,
                        afterImages = afterImages,
                        includeImages = true
                    )
                )
                syncUndoState()
            }
        }
    }

    fun swapCardsFrontAndBack(cardIds: List<String>) {
        if (cardIds.isEmpty()) return
        viewModelScope.launch {
            val distinctIds = cardIds.distinct()
            val beforeCards = repo.getCardsByIds(distinctIds).filter { it.deletedAt == null }
            val beforeImages = repo.getImagesForCardIds(beforeCards.map { it.id }).values.flatten()
            val count = repo.swapCardsFrontAndBack(distinctIds)
            if (count > 0 && beforeCards.isNotEmpty()) {
                val afterCards = repo.getCardsByIds(beforeCards.map { it.id })
                val afterImages = repo.getImagesForCardIds(beforeCards.map { it.id }).values.flatten()
                undoRedoManager.record(
                    UndoableAction.UpdateCards(
                        description = if (count == 1) "Swap front & back" else "Swap front & back ($count cards)",
                        beforeCards = beforeCards,
                        afterCards = afterCards,
                        beforeImages = beforeImages,
                        afterImages = afterImages,
                        includeImages = true
                    )
                )
                syncUndoState()
            }
            _statusMessage.value = "Swapped front & back for $count card(s)"
        }
    }

    fun swapDeckTreeFrontAndBack(rootDeckId: String) {
        viewModelScope.launch {
            val scopeCards = repo.getAllCardsInScope(rootDeckId)
            val scopeIds = scopeCards.map { it.id }
            val beforeImages = repo.getImagesForCardIds(scopeIds).values.flatten()
            val count = repo.swapDeckTreeFrontAndBack(rootDeckId)
            if (count > 0 && scopeCards.isNotEmpty()) {
                val afterCards = repo.getCardsByIds(scopeIds)
                val afterImages = repo.getImagesForCardIds(scopeIds).values.flatten()
                undoRedoManager.record(
                    UndoableAction.UpdateCards(
                        description = "Swap deck front & back ($count cards)",
                        beforeCards = scopeCards,
                        afterCards = afterCards,
                        beforeImages = beforeImages,
                        afterImages = afterImages,
                        includeImages = true
                    )
                )
                syncUndoState()
            }
            _statusMessage.value = "Swapped front & back for $count card(s)"
        }
    }

    fun renameDeck(deckId: String, newTitle: String) {
        viewModelScope.launch {
            val before = repo.getDeckById(deckId)
            repo.renameDeck(deckId, newTitle)
            val after = repo.getDeckById(deckId)
            if (before != null && after != null && before != after) {
                undoRedoManager.recordGrouped(
                    action = UndoableAction.UpdateDecks(
                        description = "Rename deck",
                        beforeDecks = listOf(before),
                        afterDecks = listOf(after)
                    ),
                    groupKey = "rename_deck:$deckId"
                )
                syncUndoState()
            }
        }
    }

    fun toggleDeckFavorite(deckId: String, current: Boolean) {
        viewModelScope.launch {
            repo.toggleDeckFavorite(deckId, !current)
            undoRedoManager.record(UndoableAction.ToggleDeckFavorite(deckId, current))
            syncUndoState()
        }
    }

    fun assignDeckCategory(deckId: String, categoryId: String?) {
        viewModelScope.launch {
            val before = repo.getDeckById(deckId)
            repo.assignDeckCategory(deckId, categoryId)
            val after = repo.getDeckById(deckId)
            if (before != null && after != null && before != after) {
                undoRedoManager.recordGrouped(
                    action = UndoableAction.UpdateDecks(
                        description = "Change deck category",
                        beforeDecks = listOf(before),
                        afterDecks = listOf(after)
                    ),
                    groupKey = "deck_category:$deckId"
                )
                syncUndoState()
            }
        }
    }

    fun assignDeckCategorization(
        deckId: String,
        programCategoryId: String?,
        courseCategoryId: String?,
        topicCategoryId: String?
    ) {
        viewModelScope.launch {
            val before = repo.getDeckById(deckId)
            repo.assignDeckCategorization(
                deckId = deckId,
                programCategoryId = programCategoryId,
                courseCategoryId = courseCategoryId,
                topicCategoryId = topicCategoryId
            )
            val after = repo.getDeckById(deckId)
            if (before != null && after != null && before != after) {
                undoRedoManager.recordGrouped(
                    action = UndoableAction.UpdateDecks(
                        description = "Update deck categorization",
                        beforeDecks = listOf(before),
                        afterDecks = listOf(after)
                    ),
                    groupKey = "deck_category:$deckId"
                )
                syncUndoState()
            }
        }
    }

    fun deleteDeck(deckId: String) {
        viewModelScope.launch {
            val deletedAt = repo.softDeleteDeck(deckId)
            undoRedoManager.record(UndoableAction.SoftDeleteDeck(deckId, deletedAt))
            syncUndoState()
            _statusMessage.value = "Moved to Trash"
        }
    }

    fun addCard(
        deckId: String,
        front: String,
        back: String,
        notes: String = "",
        explicitCardType: CardType? = null,
        manualOverride: Boolean = false,
        mcqMetadata: McqMetadata? = null
    ) {
        if (front.isBlank() || (back.isBlank() && !ClozeParser.hasClozeSyntax(front))) return
        viewModelScope.launch {
            val created = repo.addCard(deckId, front, back, notes, explicitCardType, manualOverride, mcqMetadata)
            undoRedoManager.record(UndoableAction.CreateCard(card = created))
            syncUndoState()
        }
    }

    fun addCardWithImages(
        deckId: String,
        front: String,
        back: String,
        notes: String,
        frontImgUris: List<Uri>,
        backImgUris: List<Uri>,
        explicitCardType: CardType? = null,
        manualOverride: Boolean = false,
        mcqMetadata: McqMetadata? = null
    ) {
        if (front.isBlank() || (back.isBlank() && !ClozeParser.hasClozeSyntax(front))) return
        viewModelScope.launch {
            val card = repo.addCard(deckId, front, back, notes, explicitCardType, manualOverride, mcqMetadata)
            val savedImages = withContext(Dispatchers.IO) {
                frontImgUris.forEach { uri -> runCatching { repo.attachImageToCard(card.id, CardSide.FRONT, uri) } }
                backImgUris.forEach { uri -> runCatching { repo.attachImageToCard(card.id, CardSide.BACK, uri) } }
                repo.getImagesForCardIds(listOf(card.id))[card.id].orEmpty()
            }
            undoRedoManager.record(UndoableAction.CreateCard(card = card, images = savedImages))
            syncUndoState()
            _statusMessage.value = "Card added"
        }
    }

    fun updateCardContent(
        card: CardEntity,
        newFront: String,
        newBack: String,
        newNotes: String,
        newDeckId: String,
        resetScheduling: Boolean,
        explicitCardType: CardType? = null,
        manualOverride: Boolean? = null,
        mcqMetadata: McqMetadata? = null
    ) {
        if (newFront.isBlank() || (newBack.isBlank() && !ClozeParser.hasClozeSyntax(newFront))) return
        viewModelScope.launch {
            val beforeCard = repo.getCardById(card.id) ?: card
            val afterCard = repo.updateCardContent(
                card = card,
                newFront = newFront,
                newBack = newBack,
                newNotes = newNotes,
                newDeckId = newDeckId,
                resetScheduling = resetScheduling,
                explicitCardType = explicitCardType,
                manualOverride = manualOverride,
                mcqMetadata = mcqMetadata
            )
            undoRedoManager.recordGrouped(
                action = UndoableAction.UpdateCards(
                    description = "Edit card",
                    beforeCards = listOf(beforeCard),
                    afterCards = listOf(afterCard)
                ),
                groupKey = "update_card:${card.id}"
            )
            syncUndoState()
        }
    }

    fun duplicateCard(card: CardEntity) {
        viewModelScope.launch {
            val copy = repo.duplicateCard(card)
            val images = repo.getImagesForCardIds(listOf(copy.id))[copy.id].orEmpty()
            undoRedoManager.record(UndoableAction.CreateCard(card = copy, images = images))
            syncUndoState()
            _statusMessage.value = "Card duplicated"
        }
    }

    fun attachImageToCard(cardId: String, side: CardSide, uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val beforeCard = repo.getCardById(cardId)
                val beforeImages = repo.getImagesForCardIds(listOf(cardId))[cardId].orEmpty()
                withContext(Dispatchers.IO) { repo.attachImageToCard(cardId, side, uri) }
                val afterImages = repo.getImagesForCardIds(listOf(cardId))[cardId].orEmpty()
                if (beforeCard != null && beforeImages != afterImages) {
                    undoRedoManager.record(
                        UndoableAction.UpdateCards(
                            description = "Add card image",
                            beforeCards = listOf(beforeCard),
                            afterCards = listOf(beforeCard),
                            beforeImages = beforeImages,
                            afterImages = afterImages,
                            includeImages = true
                        )
                    )
                    syncUndoState()
                }
            }.onFailure { e ->
                _statusMessage.value = "Image error: ${e.localizedMessage}"
            }
        }
    }

    fun removeCardImage(image: CardImageEntity) {
        viewModelScope.launch {
            val beforeCard = repo.getCardById(image.cardId)
            val beforeImages = repo.getImagesForCardIds(listOf(image.cardId))[image.cardId].orEmpty()
            withContext(Dispatchers.IO) { repo.removeCardImage(image) }
            val afterImages = repo.getImagesForCardIds(listOf(image.cardId))[image.cardId].orEmpty()
            if (beforeCard != null && beforeImages != afterImages) {
                undoRedoManager.record(
                    UndoableAction.UpdateCards(
                        description = "Remove card image",
                        beforeCards = listOf(beforeCard),
                        afterCards = listOf(beforeCard),
                        beforeImages = beforeImages,
                        afterImages = afterImages,
                        includeImages = true
                    )
                )
                syncUndoState()
            }
        }
    }

    fun recordCramPractice(cardId: String) {
        viewModelScope.launch {
            repo.recordCramPractice(cardId)
        }
    }

    fun toggleCardFavorite(cardId: String, current: Boolean) {
        viewModelScope.launch {
            repo.toggleCardFavorite(cardId, !current)
            undoRedoManager.record(UndoableAction.ToggleCardFavorite(cardId, current))
            syncUndoState()
        }
    }

    fun deleteCard(cardId: String) {
        viewModelScope.launch {
            repo.softDeleteCard(cardId)
            undoRedoManager.record(UndoableAction.SoftDeleteCard(cardId, System.currentTimeMillis()))
            syncUndoState()
        }
    }

    fun recordReview(card: CardEntity, rating: ReviewRating, sessionId: String) {
        viewModelScope.launch {
            val action = repo.recordReview(card, rating, _schedulingSettings.value, sessionId)
            undoRedoManager.record(action)
            syncUndoState()
        }
    }

    suspend fun recordOrReplaceReview(
        card: CardEntity,
        rating: ReviewRating,
        sessionId: String,
        previousHistoryIdToReplace: String? = null
    ): UndoableAction.ReviewAction {
        val action = repo.recordReview(
            card = card,
            rating = rating,
            settings = _schedulingSettings.value,
            sessionId = sessionId,
            previousHistoryIdToReplace = previousHistoryIdToReplace
        )
        undoRedoManager.record(action)
        syncUndoState()
        return action
    }

    fun undo() {
        val action = undoRedoManager.popUndo() ?: return
        syncUndoState()
        viewModelScope.launch {
            undoRedoManager.beginApplying()
            try {
                repo.applyUndo(action)
            } finally {
                undoRedoManager.endApplying()
                syncUndoState()
            }
        }
    }

    fun redo() {
        val action = undoRedoManager.popRedo() ?: return
        syncUndoState()
        viewModelScope.launch {
            undoRedoManager.beginApplying()
            try {
                repo.applyRedo(action)
            } finally {
                undoRedoManager.endApplying()
                syncUndoState()
            }
        }
    }

    fun previewIntervals(card: CardEntity): Map<ReviewRating, SchedulingOutcome> {
        return FsrsScheduler.previewAll(card, _schedulingSettings.value)
    }

    fun restoreDeck(deckId: String) { viewModelScope.launch { repo.restoreDeck(deckId) } }
    fun restoreCard(cardId: String) { viewModelScope.launch { repo.restoreCard(cardId) } }
    fun restoreCategory(categoryId: String) { viewModelScope.launch { repo.restoreCategory(categoryId) } }
    fun permanentlyDeleteDeck(deckId: String) { viewModelScope.launch { repo.permanentlyDeleteDeck(deckId) } }
    fun permanentlyDeleteCard(cardId: String) { viewModelScope.launch { repo.permanentlyDeleteCard(cardId) } }
    fun permanentlyDeleteCategory(categoryId: String) { viewModelScope.launch { repo.permanentlyDeleteCategory(categoryId) } }

    fun emptyTrash() {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { repo.emptyTrash() }
            val total = res.decksDeleted + res.cardsDeleted + res.categoriesDeleted
            _statusMessage.value = if (total > 0) {
                "Permanently deleted all items in Trash"
            } else {
                "Trash is already empty"
            }
        }
    }

    // --- Google Drive Backup & Sync ---
    fun connectGoogleDriveFolder(linkOrId: String) = driveCoordinator.connectFolder(linkOrId)
    fun disconnectGoogleDriveFolder() = driveCoordinator.disconnectFolder()
    fun backupToGoogleDriveNow() = driveCoordinator.backupNow()
    fun refreshGoogleDriveBackups() = driveCoordinator.refreshAvailableBackups()
    fun checkGoogleDriveForChanges(force: Boolean = false) = driveCoordinator.checkForRemoteChanges(force = force)
    fun applyPendingGoogleDriveSync() = driveCoordinator.syncPendingRemoteChanges()
    fun setGoogleDriveAutoSync(enabled: Boolean) = driveCoordinator.setAutoSyncEnabled(enabled)
    fun prepareGoogleDriveRestore(file: DriveBackupFile) = driveCoordinator.prepareRestoreFromDrive(file)
    fun massImportFromGoogleDrive(files: List<DriveBackupFile>) = driveCoordinator.massImportApkgFiles(files)
    fun confirmGoogleDriveRestore(replaceExisting: Boolean) = driveCoordinator.confirmRestoreConflict(replaceExisting)
    fun cancelGoogleDriveRestore() = driveCoordinator.cancelRestoreConflict()
    fun resolveGoogleDriveSyncConflict(choice: SyncResolutionChoice) = driveCoordinator.resolveSyncConflict(choice)
    fun dismissGoogleDriveSyncConflict() = driveCoordinator.dismissSyncConflict()
    fun createGoogleAccountChooserIntent() = driveCoordinator.createChooseAccountIntent()
    fun onGoogleAccountSelected(accountName: String) = driveCoordinator.onAccountSelected(accountName)
    fun onGoogleConsentCompleted() = driveCoordinator.onConsentCompleted()
    fun consumeGoogleConsentIntent() = driveCoordinator.consumeConsentIntent()
    fun consumeGoogleAccountSelectionRequest() = driveCoordinator.consumeAccountSelectionRequest()
    fun clearHistory(retainScheduling: Boolean) { viewModelScope.launch { repo.clearReviewHistory(retainScheduling) } }

    fun createCategory(
        name: String,
        parentCategoryId: String? = null,
        level: CategoryLevel = CategoryLevel.GENERAL
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        val duplicate = categories.value.any {
            it.parentCategoryId == parentCategoryId &&
                it.level == level &&
                it.name.trim().equals(cleanName, ignoreCase = true)
        }
        if (duplicate) {
            _statusMessage.value = "'$cleanName' already exists"
            return
        }
        viewModelScope.launch {
            val created = repo.createCategory(cleanName, parentCategoryId, level)
            undoRedoManager.record(
                UndoableAction.CategoryMutation(
                    description = "Create '${created.name}'",
                    beforeCategory = null,
                    afterCategory = created
                )
            )
            syncUndoState()
            _statusMessage.value = "Created '$cleanName'"
        }
    }

    fun renameCategory(categoryId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return
        val existing = categories.value.firstOrNull { it.id == categoryId }
        if (existing != null && categories.value.any {
                it.id != categoryId &&
                    it.parentCategoryId == existing.parentCategoryId &&
                    it.level == existing.level &&
                    it.name.trim().equals(cleanName, ignoreCase = true)
            }
        ) {
            _statusMessage.value = "'$cleanName' already exists"
            return
        }
        viewModelScope.launch {
            val before = repo.getCategoryById(categoryId)
            repo.renameCategory(categoryId, cleanName)
            val after = repo.getCategoryById(categoryId)
            if (before != null && after != null && before != after) {
                undoRedoManager.recordGrouped(
                    action = UndoableAction.CategoryMutation(
                        description = "Rename category '${after.name}'",
                        beforeCategory = before,
                        afterCategory = after
                    ),
                    groupKey = "rename_category:$categoryId"
                )
                syncUndoState()
            }
        }
    }

    fun deleteCategory(category: CategoryEntity) {
        viewModelScope.launch {
            val action = repo.softDeleteCategoryTracked(category.id)
            if (action != null) {
                undoRedoManager.record(action)
                syncUndoState()
            }
            _statusMessage.value = "Deleted category '${category.name}'. Associated decks and cards were kept."
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        viewModelScope.launch { _searchResults.value = repo.searchAll(query) }
    }

    // --- Quizlet Import ---
    fun importQuizletUrl(url: String, customTitle: String?, onSuccess: (String) -> Unit) {
        viewModelScope.launch {
            _isImporting.value = true
            when (val res = quizletImporter.importFromUrl(url)) {
                is ImportResult.Success -> {
                    stageQuizletImports(
                        imports = listOf(PendingQuizletSetImport(
                            studySet = res.studySet,
                            title = customTitle,
                            parentDeckId = quizletWebViewParentDeckId,
                            url = url,
                            setId = quizletImporter.extractSetId(url)
                        )),
                        context = QuizletReviewContext.SINGLE,
                        onSingleSuccess = onSuccess
                    )
                }
                is ImportResult.RequiresWebView -> {
                    _quizletWebViewRequest.value = res
                }
                is ImportResult.Error -> _statusMessage.value = res.message
            }
            _isImporting.value = false
        }
    }

    fun onQuizletWebViewExtracted(payloadJson: String, customTitle: String?, onSuccess: (String) -> Unit) {
        val req = _quizletWebViewRequest.value ?: return
        viewModelScope.launch {
            when (val res = quizletImporter.parseWebViewPayload(payloadJson, req.url, req.fallbackTitle)) {
                is ImportResult.Success -> {
                    _quizletWebViewRequest.value = null
                    stageQuizletImports(
                        imports = listOf(PendingQuizletSetImport(
                            studySet = res.studySet,
                            title = customTitle,
                            parentDeckId = quizletWebViewParentDeckId,
                            url = req.url,
                            setId = req.setId
                        )),
                        context = QuizletReviewContext.SINGLE,
                        onSingleSuccess = onSuccess
                    )
                }
                is ImportResult.Error -> {
                    _statusMessage.value = res.message
                }
                is ImportResult.RequiresWebView -> Unit
            }
        }
    }

    fun dismissQuizletWebView() { _quizletWebViewRequest.value = null }

    private suspend fun stageQuizletImports(
        imports: List<PendingQuizletSetImport>,
        context: QuizletReviewContext,
        folderTitle: String? = null,
        onSingleSuccess: ((String) -> Unit)? = null
    ) {
        pendingQuizletImports = imports
        pendingQuizletContext = context
        pendingQuizletFolderTitle = folderTitle
        pendingSingleQuizletSuccess = onSingleSuccess

        val existingCards = repo.getAllCardsOnce()
        val duplicateRows = withContext(Dispatchers.Default) {
            val seenPairs = existingCards
            .asSequence()
            .filter { it.deletedAt == null }
            .map { it.front to it.back }
            .toList()
            val duplicateIndex = ImportDuplicateDetector.index(seenPairs)
            buildList {
                imports.forEachIndexed { setIndex, item ->
                    item.studySet.cards.forEachIndexed { cardIndex, card ->
                        val match = duplicateIndex.findMatch(card.front, card.back)
                        if (match != null) {
                            add(
                                ImportDuplicateReviewItem(
                                    id = "$setIndex:$cardIndex",
                                    importedFront = card.front,
                                    importedBack = card.back,
                                    matchedFront = match.matchedFront,
                                    matchedBack = match.matchedBack,
                                    similarityPercent = match.similarityPercent
                                )
                            )
                        }
                        duplicateIndex.add(card.front, card.back)
                    }
                }
            }
        }
        _importDuplicateReview.value = duplicateRows
        if (duplicateRows.isEmpty()) {
            commitPendingQuizletImports()
        } else {
            _statusMessage.value = "Review ${duplicateRows.size} likely duplicate card(s) before import"
        }
    }

    fun setImportDuplicateKeep(id: String, keep: Boolean) {
        _importDuplicateReview.update { rows ->
            rows.map { if (it.id == id) it.copy(keep = keep) else it }
        }
    }

    fun cancelDuplicateImportReview() {
        when (pendingQuizletContext) {
            QuizletReviewContext.BULK -> _quizletBulkState.update { it.copy(isRunning = false, currentTitle = "") }
            QuizletReviewContext.FOLDER -> _quizletFolderState.update { it.copy(isImporting = false, currentTitle = "") }
            else -> Unit
        }
        pendingQuizletImports = emptyList()
        pendingQuizletContext = null
        pendingQuizletFolderTitle = null
        pendingSingleQuizletSuccess = null
        quizletWebViewParentDeckId = null
        _importDuplicateReview.value = emptyList()
        _statusMessage.value = "Import cancelled"
    }

    fun confirmDuplicateImportReview() {
        if (pendingQuizletImports.isEmpty()) return
        viewModelScope.launch { commitPendingQuizletImports() }
    }

    private suspend fun commitPendingQuizletImports() {
        val imports = pendingQuizletImports
        val context = pendingQuizletContext
        if (imports.isEmpty() || context == null) return
        val decisions = _importDuplicateReview.value.associate { it.id to it.keep }
        _isImporting.value = true
        try {
            val importableCounts = imports.mapIndexed { setIndex, item ->
                item.studySet.cards.indices.count { cardIndex -> decisions["$setIndex:$cardIndex"] != false }
            }
            val folderMainDeck = if (pendingQuizletFolderTitle != null && importableCounts.any { it > 0 }) {
                repo.createDeck(
                    title = pendingQuizletFolderTitle!!.trim().ifBlank { "Quizlet Folder" },
                    description = "Imported from Quizlet folder",
                    isMainDeck = true
                )
            } else null
            val successRows = mutableListOf<QuizletBatchItemResult>()
            imports.forEachIndexed { setIndex, item ->
                val keptCards = item.studySet.cards.filterIndexed { cardIndex, _ ->
                    decisions["$setIndex:$cardIndex"] != false
                }
                val skipped = item.studySet.cards.size - keptCards.size
                if (keptCards.isEmpty()) {
                    if (skipped > 0) successRows.add(
                        QuizletBatchItemResult(
                            url = item.url,
                            setId = item.setId,
                            subdeckTitle = item.title ?: item.studySet.title,
                            status = QuizletBatchItemStatus.SKIPPED_DUPLICATE,
                            cardCount = 0,
                            message = "$skipped duplicate card(s) skipped"
                        )
                    )
                    return@forEachIndexed
                }
                val parentId = folderMainDeck?.id ?: item.parentDeckId
                val saved = repo.saveImportedStudySet(
                    studySet = item.studySet.copy(cards = keptCards),
                    customTitle = item.title,
                    parentDeckId = parentId
                )
                successRows.add(
                    QuizletBatchItemResult(
                        url = item.url,
                        setId = item.setId,
                        subdeckTitle = saved.title,
                        status = QuizletBatchItemStatus.SUCCESS,
                        cardCount = keptCards.size,
                        createdDeckId = saved.id,
                        message = "Imported ${keptCards.size} card(s)${if (skipped > 0) " • $skipped duplicate(s) skipped" else ""}"
                    )
                )
                if (context == QuizletReviewContext.SINGLE) {
                    _statusMessage.value = "Imported '${saved.title}' (${keptCards.size} cards)"
                    pendingSingleQuizletSuccess?.invoke(saved.id)
                }
            }
            when (context) {
                QuizletReviewContext.SINGLE -> if (successRows.isEmpty()) _statusMessage.value = "All duplicate cards were skipped"
                QuizletReviewContext.BULK -> {
                    val results = _quizletBulkState.value.results + successRows
                    _quizletBulkState.update { it.copy(results = results, isRunning = false, currentTitle = "") }
                    val ok = successRows.count { it.status == QuizletBatchItemStatus.SUCCESS }
                    val failed = results.count { it.status == QuizletBatchItemStatus.FAILED || it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
                    _statusMessage.value = "Bulk Quizlet import: $ok set(s) imported, $failed failed/blocked"
                }
                QuizletReviewContext.FOLDER -> {
                    val results = _quizletFolderState.value.results + successRows
                    _quizletFolderState.update {
                        it.copy(
                            createdMainDeckId = folderMainDeck?.id,
                            results = results,
                            isImporting = false,
                            currentTitle = ""
                        )
                    }
                    val ok = successRows.count { it.status == QuizletBatchItemStatus.SUCCESS }
                    _statusMessage.value = "Folder '${pendingQuizletFolderTitle ?: "Quizlet Folder"}': $ok set(s) imported"
                }
            }
        } catch (e: Exception) {
            _statusMessage.value = "Import failed: ${e.localizedMessage ?: "Unknown error"}"
            when (context) {
                QuizletReviewContext.BULK -> _quizletBulkState.update { it.copy(isRunning = false, currentTitle = "") }
                QuizletReviewContext.FOLDER -> _quizletFolderState.update { it.copy(isImporting = false, currentTitle = "") }
                QuizletReviewContext.SINGLE -> Unit
            }
        } finally {
            pendingQuizletImports = emptyList()
            pendingQuizletContext = null
            pendingQuizletFolderTitle = null
            pendingSingleQuizletSuccess = null
            _importDuplicateReview.value = emptyList()
            _isImporting.value = false
            quizletWebViewParentDeckId = null
        }
    }

    fun validateQuizletLinks(rawText: String) {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val existingBySetId = allDecks.value
            .mapNotNull { d ->
                val sid = d.deck.sourceUrl?.let { quizletImporter.extractSetId(it) }
                if (sid != null) sid to d.deck.title else null
            }
            .toMap()

        val seenSetIds = HashSet<String>()
        val drafts = lines.mapIndexed { idx, line ->
            val valid = quizletImporter.isValidQuizletUrl(line)
            val setId = if (valid) quizletImporter.extractSetId(line) else null
            val isDupInBatch = setId != null && !seenSetIds.add(setId)
            val existingTitle = setId?.let { existingBySetId[it] }
            val fallbackTitle = if (valid) quizletImporter.extractFallbackTitle(line) else "Invalid Link"
            QuizletBatchDraftItem(
                id = "${idx}_${setId ?: line.hashCode()}",
                url = line,
                setId = setId,
                subdeckTitle = fallbackTitle,
                isValid = valid,
                isDuplicateInBatch = isDupInBatch,
                existingDeckTitle = existingTitle,
                selected = valid && !isDupInBatch && existingTitle == null
            )
        }
        _quizletBulkState.update {
            it.copy(drafts = drafts, results = emptyList())
        }
    }

    fun toggleQuizletDraftSelected(id: String, selected: Boolean) {
        _quizletBulkState.update { st ->
            st.copy(drafts = st.drafts.map { if (it.id == id) it.copy(selected = selected) else it })
        }
    }

    fun renameQuizletDraft(id: String, newTitle: String) {
        _quizletBulkState.update { st ->
            st.copy(drafts = st.drafts.map { if (it.id == id) it.copy(subdeckTitle = newTitle) else it })
        }
    }

    fun setQuizletBulkDestination(mainDeckId: String?) {
        _quizletBulkState.update { it.copy(destinationMainDeckId = mainDeckId) }
    }

    fun clearQuizletBulkState() {
        _quizletBulkState.value = QuizletBulkImportState()
    }

    fun openQuizletWebViewForBlockedLink(url: String, customTitle: String?, parentDeckId: String?) {
        val setId = quizletImporter.extractSetId(url) ?: return
        quizletWebViewParentDeckId = parentDeckId
        _quizletWebViewRequest.value = ImportResult.RequiresWebView(
            url = url,
            setId = setId,
            fallbackTitle = customTitle ?: quizletImporter.extractFallbackTitle(url)
        )
    }

    fun startQuizletBulkImport() {
        val state = _quizletBulkState.value
        if (state.isRunning) return
        val selectedDrafts = state.drafts.filter { it.selected }
        if (selectedDrafts.isEmpty()) return

        viewModelScope.launch {
            val destParentId = state.destinationMainDeckId
            val results = mutableListOf<QuizletBatchItemResult>()
            val stagedImports = mutableListOf<PendingQuizletSetImport>()

            // Mark skipped/duplicate unselected valid links clearly
            state.drafts.filter { !it.selected && it.isValid && (it.isDuplicateInBatch || it.existingDeckTitle != null) }
                .forEach { dup ->
                    results.add(
                        QuizletBatchItemResult(
                            url = dup.url,
                            setId = dup.setId,
                            subdeckTitle = dup.subdeckTitle,
                            status = QuizletBatchItemStatus.SKIPPED_DUPLICATE,
                            message = if (dup.isDuplicateInBatch) "Duplicate link in batch" else "Already imported as '${dup.existingDeckTitle}'"
                        )
                    )
                }

            _quizletBulkState.update {
                it.copy(
                    isRunning = true,
                    currentIndex = 0,
                    totalToImport = selectedDrafts.size,
                    results = results.toList()
                )
            }

            selectedDrafts.forEachIndexed { idx, draft ->
                _quizletBulkState.update {
                    it.copy(currentIndex = idx + 1, currentTitle = draft.subdeckTitle)
                }

                if (!draft.isValid) {
                    results.add(
                        QuizletBatchItemResult(
                            url = draft.url,
                            setId = null,
                            subdeckTitle = draft.subdeckTitle,
                            status = QuizletBatchItemStatus.FAILED,
                            message = "Invalid Quizlet URL"
                        )
                    )
                } else {
                    when (val res = quizletImporter.importFromUrl(draft.url)) {
                        is ImportResult.Success -> {
                            val defaultFallback = quizletImporter.extractFallbackTitle(draft.url)
                            val finalTitle = if (draft.subdeckTitle.isNotBlank() && draft.subdeckTitle != defaultFallback) {
                                draft.subdeckTitle.trim()
                            } else {
                                res.studySet.title.ifBlank { draft.subdeckTitle }
                            }
                            stagedImports.add(
                                PendingQuizletSetImport(
                                    studySet = res.studySet,
                                    title = finalTitle,
                                    parentDeckId = destParentId,
                                    url = draft.url,
                                    setId = draft.setId
                                )
                            )
                        }
                        is ImportResult.RequiresWebView -> {
                            results.add(
                                QuizletBatchItemResult(
                                    url = draft.url,
                                    setId = draft.setId,
                                    subdeckTitle = draft.subdeckTitle,
                                    status = QuizletBatchItemStatus.AUTH_REQUIRED,
                                    message = "Requires browser verification or Quizlet sign-in"
                                )
                            )
                        }
                        is ImportResult.Error -> {
                            results.add(
                                QuizletBatchItemResult(
                                    url = draft.url,
                                    setId = draft.setId,
                                    subdeckTitle = draft.subdeckTitle,
                                    status = if (res.isAccessRestricted) QuizletBatchItemStatus.AUTH_REQUIRED else QuizletBatchItemStatus.FAILED,
                                    message = res.message
                                )
                            )
                        }
                    }
                }
                _quizletBulkState.update { it.copy(results = results.toList()) }
            }

            _quizletBulkState.update { it.copy(isRunning = false, currentTitle = "") }
            if (stagedImports.isNotEmpty()) {
                stageQuizletImports(stagedImports, QuizletReviewContext.BULK)
            } else {
                val failCount = results.count { it.status == QuizletBatchItemStatus.FAILED || it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
                _statusMessage.value = "Bulk Quizlet import: 0 sets imported, $failCount failed/blocked"
            }
        }
    }


    // --- Quizlet Folder Import ---
    fun loadQuizletFolder(rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isBlank()) return
        viewModelScope.launch {
            _quizletFolderState.update { it.copy(folderUrl = url, isLoading = true, results = emptyList()) }
            when (val res = quizletImporter.fetchFolderSets(url)) {
                is QuizletFolderResult.Success -> applyFolderResult(res)
                is QuizletFolderResult.RequiresWebView -> {
                    _quizletFolderState.update { it.copy(isLoading = false) }
                    _quizletFolderWebViewRequest.value = res
                }
                is QuizletFolderResult.Error -> {
                    _quizletFolderState.update { it.copy(isLoading = false) }
                    _statusMessage.value = res.message
                }
            }
        }
    }

    fun onQuizletFolderWebViewExtracted(payloadJson: String) {
        val req = _quizletFolderWebViewRequest.value ?: return
        viewModelScope.launch {
            when (val res = quizletImporter.parseFolderWebViewPayload(payloadJson, req.url, req.fallbackTitle)) {
                is QuizletFolderResult.Success -> {
                    _quizletFolderWebViewRequest.value = null
                    applyFolderResult(res)
                }
                is QuizletFolderResult.Error -> {
                    _statusMessage.value = res.message
                }
                is QuizletFolderResult.RequiresWebView -> Unit
            }
        }
    }

    private fun applyFolderResult(res: QuizletFolderResult.Success) {
        val existingBySetId = allDecks.value
            .mapNotNull { d ->
                val sid = d.deck.sourceUrl?.let { quizletImporter.extractSetId(it) }
                if (sid != null) sid to d.deck.title else null
            }
            .toMap()

        val drafts = res.sets.map { set ->
            val existingTitle = existingBySetId[set.setId]
            QuizletFolderSetDraft(
                url = set.url,
                setId = set.setId,
                title = set.title,
                cardCount = set.cardCount,
                existingDeckTitle = existingTitle,
                selected = existingTitle == null
            )
        }
        _quizletFolderState.value = QuizletFolderImportState(
            folderUrl = res.folderUrl,
            folderTitle = res.folderTitle,
            sets = drafts,
            isLoading = false
        )
    }

    fun dismissQuizletFolderWebView() {
        _quizletFolderWebViewRequest.value = null
        _quizletFolderState.update { it.copy(isLoading = false) }
    }

    fun updateQuizletFolderTitle(newTitle: String) {
        _quizletFolderState.update { it.copy(folderTitle = newTitle) }
    }

    fun toggleQuizletFolderSetSelected(setId: String, selected: Boolean) {
        _quizletFolderState.update { st ->
            st.copy(sets = st.sets.map { if (it.setId == setId) it.copy(selected = selected) else it })
        }
    }

    fun selectAllQuizletFolderSets(selected: Boolean) {
        _quizletFolderState.update { st ->
            st.copy(sets = st.sets.map { it.copy(selected = selected) })
        }
    }

    fun clearQuizletFolderState() {
        _quizletFolderState.value = QuizletFolderImportState()
    }

    fun startQuizletFolderImport() {
        val state = _quizletFolderState.value
        if (state.isImporting) return
        val selectedSets = state.sets.filter { it.selected }
        if (selectedSets.isEmpty()) return

        viewModelScope.launch {
            val folderName = state.folderTitle.trim().ifBlank { "Quizlet Folder" }
            val results = mutableListOf<QuizletBatchItemResult>()
            val stagedImports = mutableListOf<PendingQuizletSetImport>()

            state.sets.filter { !it.selected && it.existingDeckTitle != null }.forEach { dup ->
                results.add(
                    QuizletBatchItemResult(
                        url = dup.url,
                        setId = dup.setId,
                        subdeckTitle = dup.title,
                        status = QuizletBatchItemStatus.SKIPPED_DUPLICATE,
                        message = "Already imported as '${dup.existingDeckTitle}'"
                    )
                )
            }

            _quizletFolderState.update {
                it.copy(
                    createdMainDeckId = null,
                    isImporting = true,
                    currentIndex = 0,
                    totalToImport = selectedSets.size,
                    results = results.toList()
                )
            }

            selectedSets.forEachIndexed { idx, set ->
                _quizletFolderState.update {
                    it.copy(currentIndex = idx + 1, currentTitle = set.title)
                }
                when (val res = quizletImporter.importFromUrl(set.url)) {
                    is ImportResult.Success -> {
                        val finalTitle = set.title.ifBlank { res.studySet.title }
                        stagedImports.add(
                            PendingQuizletSetImport(
                                studySet = res.studySet,
                                title = finalTitle,
                                parentDeckId = null,
                                url = set.url,
                                setId = set.setId
                            )
                        )
                    }
                    is ImportResult.RequiresWebView -> {
                        results.add(
                            QuizletBatchItemResult(
                                url = set.url,
                                setId = set.setId,
                                subdeckTitle = set.title,
                                status = QuizletBatchItemStatus.AUTH_REQUIRED,
                                message = "Requires browser verification or Quizlet sign-in"
                            )
                        )
                    }
                    is ImportResult.Error -> {
                        results.add(
                            QuizletBatchItemResult(
                                url = set.url,
                                setId = set.setId,
                                subdeckTitle = set.title,
                                status = if (res.isAccessRestricted) QuizletBatchItemStatus.AUTH_REQUIRED else QuizletBatchItemStatus.FAILED,
                                message = res.message
                            )
                        )
                    }
                }
                _quizletFolderState.update { it.copy(results = results.toList()) }
            }

            val failCount = results.count { it.status == QuizletBatchItemStatus.FAILED || it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
            if (stagedImports.isNotEmpty()) {
                stageQuizletImports(stagedImports, QuizletReviewContext.FOLDER, folderTitle = folderName)
            } else {
                _quizletFolderState.update { it.copy(isImporting = false, currentTitle = "") }
                _statusMessage.value = "Folder '$folderName': 0 set(s) imported, $failCount failed/blocked"
            }
        }
    }

    // --- Package (.rush / .apkg) & Text/Table File Import (CSV / TSV / TXT / JSON) ---
    fun handlePickedImportFile(uri: Uri, onComplete: () -> Unit = {}) {
        val displayName = queryDisplayName(uri) ?: "imported-package"
        val lower = displayName.lowercase()
        val extensionPackageType = when {
            lower.endsWith(".rush") -> DetectedPackageType.RUSH
            lower.endsWith(".apkj") || lower.endsWith(".rushfile") -> DetectedPackageType.APKJ
            lower.endsWith(".apkg") -> DetectedPackageType.APKG
            else -> null
        }
        if (extensionPackageType != null) {
            _pendingApkgImport.value = PendingApkgImport(
                uri = uri,
                fileName = displayName,
                isScanning = true,
                detectedType = extensionPackageType
            )
            viewModelScope.launch {
                val preview = runCatching {
                    withContext(Dispatchers.IO) {
                        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                            repo.previewPackageDuplicates(input)
                        }
                    }
                }.getOrNull()
                if (_pendingApkgImport.value?.uri == uri) {
                    _pendingApkgImport.value = PendingApkgImport(
                        uri = uri,
                        fileName = displayName,
                        preview = preview,
                        isScanning = false,
                        detectedType = preview?.detectedType ?: extensionPackageType
                    )
                }
            }
        } else {
            viewModelScope.launch {
                val contentDetectedType = runCatching {
                    withContext(Dispatchers.IO) {
                        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                            repo.detectPackageType(input)
                        }
                    }
                }.getOrNull() ?: DetectedPackageType.TEXT_OR_OTHER

                if (contentDetectedType != DetectedPackageType.TEXT_OR_OTHER) {
                    _pendingApkgImport.value = PendingApkgImport(
                        uri = uri,
                        fileName = displayName,
                        isScanning = true,
                        detectedType = contentDetectedType
                    )
                    val preview = runCatching {
                        withContext(Dispatchers.IO) {
                            getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                                repo.previewPackageDuplicates(input)
                            }
                        }
                    }.getOrNull()
                    if (_pendingApkgImport.value?.uri == uri) {
                        _pendingApkgImport.value = PendingApkgImport(
                            uri = uri,
                            fileName = displayName,
                            preview = preview,
                            isScanning = false,
                            detectedType = preview?.detectedType ?: contentDetectedType
                        )
                    }
                } else {
                    loadBulkFileUri(uri, queryDisplayName(uri))
                }
            }
        }
    }

    fun confirmApkgImport(
        includeProgress: Boolean,
        duplicateStrategy: ApkgDuplicateStrategy = ApkgDuplicateStrategy.KEEP_EXISTING,
        includeCategorization: Boolean = true
    ) {
        val pending = _pendingApkgImport.value ?: return
        _pendingApkgImport.value = null
        val isRushPackage = pending.detectedType == DetectedPackageType.RUSH ||
            pending.detectedType == DetectedPackageType.APKJ
        val formatLabel = if (isRushPackage) "RUSH" else "APKG"
        viewModelScope.launch {
            _isImporting.value = true
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(pending.uri)?.use { input ->
                        repo.importPackage(
                            inputStream = input,
                            includeProgress = includeProgress,
                            duplicateStrategy = duplicateStrategy,
                            duplicateReviewKeys = pending.preview?.duplicates?.map { it.key }?.toSet(),
                            keepDuplicateKeys = pending.keepDuplicateKeys,
                            includeCategorization = includeCategorization
                        )
                    } ?: error("Cannot open $formatLabel file")
                }
            }.onSuccess { summary ->
                _apkgImportSummary.value = summary
                val summaryLabel = if (
                    summary.detectedType == DetectedPackageType.RUSH ||
                    summary.detectedType == DetectedPackageType.APKJ
                ) "RUSH" else "APKG"
                val parts = buildList {
                    if (summary.cardsAdded > 0) add("${summary.cardsAdded} added")
                    if (summary.cardsUpdated > 0) add("${summary.cardsUpdated} updated")
                    if (summary.duplicatesSkipped > 0) add("${summary.duplicatesSkipped} skipped")
                    if (summary.categoriesRestored > 0) add("${summary.categoriesRestored} categories")
                    if (summary.notesImported > 0) add("${summary.notesImported} notes")
                }.ifEmpty { listOf("0 cards added") }
                _statusMessage.value = "$summaryLabel imported: ${parts.joinToString(", ")}"
            }.onFailure { e ->
                _statusMessage.value = "$formatLabel import failed: ${e.localizedMessage}"
            }
            _isImporting.value = false
        }
    }

    fun cancelApkgImport() { _pendingApkgImport.value = null }
    fun toggleApkgDuplicate(key: String, keep: Boolean) {
        _pendingApkgImport.update { pending ->
            pending?.let {
                it.copy(keepDuplicateKeys = if (keep) it.keepDuplicateKeys + key else it.keepDuplicateKeys - key)
            }
        }
    }
    fun dismissApkgSummary() { _apkgImportSummary.value = null }

    fun loadBulkFileUri(uri: Uri, fileName: String?) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: error("Cannot read file")
                }
            }.onSuccess { text ->
                _bulkFileName.value = fileName
                _bulkRawText.value = text
                parseBulkText(text, fileName)
            }.onFailure { e ->
                _statusMessage.value = "File read failed: ${e.localizedMessage}"
            }
        }
    }

    fun parseBulkText(
        rawText: String,
        fileName: String? = _bulkFileName.value,
        format: BulkFormat = BulkFormat.AUTO,
        separator: SeparatorOption = SeparatorOption.AUTO,
        frontCol: Int = 0,
        backCol: Int = 1,
        notesCol: Int? = null,
        hasHeaderRow: Boolean = false,
        targetDeckId: String? = null
    ) {
        _bulkRawText.value = rawText
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.Default) {
                bulkImporter.parse(
                    rawContent = rawText,
                    fileName = fileName,
                    formatOverride = format,
                    separatorOverride = separator,
                    frontCol = frontCol,
                    backCol = backCol,
                    notesCol = notesCol,
                    hasHeaderRow = hasHeaderRow,
                    existingFronts = emptySet()
                )
            }
            val existingCards = withContext(Dispatchers.IO) { repo.getAllCardsOnce() }
            val reviewedRows = withContext(Dispatchers.Default) {
            val seenPairs = existingCards
                .asSequence()
                .filter { it.deletedAt == null }
                .map { it.front to it.back }
                .toList()
            val duplicateIndex = ImportDuplicateDetector.index(seenPairs)
            parsed.previewCards.map { row ->
                val match = duplicateIndex.findMatch(row.front, row.back)
                duplicateIndex.add(row.front, row.back)
                row.copy(
                    isDuplicate = match != null,
                    duplicateMatch = match,
                    keepDuplicate = false
                )
            }
            }
            _bulkParseResult.value = parsed.copy(
                previewCards = reviewedRows,
                duplicateCount = reviewedRows.count { it.isDuplicate }
            )
        }
    }

    fun setBulkDuplicateKeep(rowNumber: Int, keep: Boolean) {
        _bulkParseResult.update { result ->
            result?.copy(
                previewCards = result.previewCards.map { row ->
                    if (row.rowNumber == rowNumber && row.isDuplicate) row.copy(keepDuplicate = keep) else row
                }
            )
        }
    }

    fun confirmBulkImport(
        targetDeckId: String?,
        newDeckTitle: String,
        categoryId: String?,
        skipDuplicates: Boolean,
        onSuccess: (String) -> Unit
    ) {
        val result = _bulkParseResult.value ?: return
        if (result.previewCards.isEmpty()) return
        val selectedRows = result.previewCards.filter { !skipDuplicates || !it.isDuplicate || it.keepDuplicate }
        if (selectedRows.isEmpty()) {
            _statusMessage.value = "No cards imported; all duplicate cards were skipped"
            _bulkParseResult.value = null
            return
        }
        viewModelScope.launch {
            _isImporting.value = true
            val (deck, count) = repo.saveBulkImport(
                rows = result.previewCards,
                targetDeckId = targetDeckId,
                newDeckTitle = newDeckTitle.ifBlank {
                    _bulkFileName.value?.substringBeforeLast('.') ?: "Imported Deck"
                },
                categoryId = categoryId,
                skipDuplicates = skipDuplicates,
                sourceLabel = _bulkFileName.value?.substringAfterLast('.', "Text")?.uppercase() ?: "Text"
            )
            _bulkParseResult.value = null
            _bulkRawText.value = ""
            _bulkFileName.value = null
            _isImporting.value = false
            _statusMessage.value = "Imported $count card(s) into '${deck.title}'"
            onSuccess(deck.id)
        }
    }

    fun clearBulkPreview() {
        _bulkParseResult.value = null
        _bulkRawText.value = ""
        _bulkFileName.value = null
    }

    // --- Export ---
    fun exportDecksToUri(format: ExportFormat, deckIds: Set<String>?, uri: Uri, includeProgress: Boolean = true) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        repo.exportDecks(format, deckIds, out, includeProgress = includeProgress)
                    } ?: error("Cannot open output file")
                }
            }.onSuccess { msg -> _statusMessage.value = msg }
                .onFailure { e -> _statusMessage.value = "Export failed: ${e.localizedMessage}" }
        }
    }

    fun setThemeMode(mode: String) {
        val app = getApplication<Application>()
        _themeMode.value = mode
        _isThemeReady.value = true
        RushThemePreferences.saveThemeMode(app, mode)
        pendingThemeWrites += 1
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    RushThemePreferences.saveThemeMode(app, mode, commitSync = true)
                    repo.setSetting("theme_mode", mode)
                }
                val systemDark = (app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                RushLauncherIconManager.syncLauncherIcon(app, RushAppTheme.fromKey(mode, systemDark))
            } finally {
                pendingThemeWrites = (pendingThemeWrites - 1).coerceAtLeast(0)
            }
        }
    }
    fun setTextScale(scale: Float) {
        val app = getApplication<Application>()
        val clamped = scale.coerceIn(0.85f, 1.35f)
        _textScale.value = clamped
        RushThemePreferences.saveTextScale(app, clamped)
        pendingScaleWrites += 1
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    RushThemePreferences.saveTextScale(app, clamped, commitSync = true)
                    repo.setSetting("text_scale", clamped.toString())
                }
            } finally {
                pendingScaleWrites = (pendingScaleWrites - 1).coerceAtLeast(0)
            }
        }
    }
    fun setTimerEnabled(kind: StudyTimerKind, enabled: Boolean) {
        viewModelScope.launch {
            repo.setSetting(kind.enabledSettingKey, enabled.toString())
        }
    }

    fun setTimerDurationSec(kind: StudyTimerKind, seconds: Int) {
        val valid = StudyTimerConfig.validateDurationSec(seconds)
        viewModelScope.launch {
            repo.setSetting(kind.durationSettingKey, valid.toString())
        }
    }

    fun resetTimerDuration(kind: StudyTimerKind) {
        setTimerDurationSec(kind, kind.defaultDurationSec)
    }

    fun setFlashcardTimerEnabled(enabled: Boolean) = setTimerEnabled(StudyTimerKind.FLASHCARD, enabled)
    fun setFlashcardTimerDurationSec(seconds: Int) = setTimerDurationSec(StudyTimerKind.FLASHCARD, seconds)
    fun resetFlashcardTimerDuration() = resetTimerDuration(StudyTimerKind.FLASHCARD)

    fun setMcqTimerEnabled(enabled: Boolean) = setTimerEnabled(StudyTimerKind.MULTIPLE_CHOICE, enabled)
    fun setMcqTimerDurationSec(seconds: Int) = setTimerDurationSec(StudyTimerKind.MULTIPLE_CHOICE, seconds)
    fun resetMcqTimerDuration() = resetTimerDuration(StudyTimerKind.MULTIPLE_CHOICE)

    fun markGuideCompleted(guideId: String) {
        if (GuideCatalog.findById(guideId) == null) return
        viewModelScope.launch {
            val current = GuideCatalog.parseCompletedIds(
                repo.getSettingValue(GuideCatalog.COMPLETED_GUIDES_SETTING_KEY)
            )
            val updated = GuideCatalog.markCompleted(current, guideId)
            if (updated == current) return@launch
            repo.setSetting(
                GuideCatalog.COMPLETED_GUIDES_SETTING_KEY,
                GuideCatalog.encodeCompletedIds(updated)
            )
        }
    }

    fun resetGuideProgress() {
        viewModelScope.launch {
            repo.setSetting(GuideCatalog.COMPLETED_GUIDES_SETTING_KEY, "")
        }
    }
    fun updateSchedulingSettings(updated: SchedulingSettings) { _schedulingSettings.value = updated }
    fun buildQueue(cards: List<CardEntity>): List<CardEntity> = DeckOrganizer.buildStudyQueue(cards)
    fun nextDueTimestamp(cards: List<CardEntity>): Long? = DeckOrganizer.nextDueTimestamp(cards)

    // --- Persistent Cram Sessions (Flashcards + Multiple Choice) ---

    suspend fun getUnfinishedCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        cardFilter: StudyCardFilter? = StudyCardFilter.MCQ
    ): CramSessionEntity? = repo.getUnfinishedCramSession(deckId, filterDifficulties, cardFilter)

    suspend fun getUnfinishedMcqCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>
    ): CramSessionEntity? = getUnfinishedCramSession(deckId, filterDifficulties, StudyCardFilter.MCQ)

    fun loadCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        cardFilter: StudyCardFilter? = StudyCardFilter.MCQ,
        resetExisting: Boolean
    ) {
        val difficultyKey = CramSessionEngine.canonicalDifficultyFilterKey(filterDifficulties)
        val filterKey = CramSessionEngine.canonicalCardFilterKey(cardFilter)
        _activeMcqCramSession.value = ActiveMcqCramUiState(
            deckId = deckId,
            difficultyFilterKey = difficultyKey,
            cardFilterKey = filterKey,
            isLoading = true
        )
        viewModelScope.launch {
            val loaded = repo.startOrResumeCramSession(
                deckId = deckId,
                filterDifficulties = filterDifficulties,
                cardFilter = cardFilter,
                resetExisting = resetExisting
            )
            _activeMcqCramSession.update { current ->
                if (current.deckId == deckId &&
                    current.difficultyFilterKey == difficultyKey &&
                    current.cardFilterKey == filterKey
                ) {
                    ActiveMcqCramUiState(
                        deckId = deckId,
                        difficultyFilterKey = difficultyKey,
                        cardFilterKey = filterKey,
                        session = loaded.session,
                        orderedCards = loaded.orderedCards,
                        questionStatesByCardId = loaded.questionStatesByCardId,
                        imagesByCard = loaded.imagesByCard,
                        isLoading = false
                    )
                } else {
                    current
                }
            }
        }
    }

    fun loadMcqCramSession(
        deckId: String,
        filterDifficulties: Set<CramDifficulty>,
        resetExisting: Boolean
    ) = loadCramSession(
        deckId = deckId,
        filterDifficulties = filterDifficulties,
        cardFilter = StudyCardFilter.MCQ,
        resetExisting = resetExisting
    )

    fun selectMcqCramChoice(
        sessionId: String,
        cardId: String,
        orderIndex: Int,
        choiceLabel: String,
        autoEvaluation: CramEvaluation? = null
    ) {
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            val currentSession = state.session ?: return@update state
            if (currentSession.id != sessionId) return@update state
            val existingList = state.questionStatesByCardId.values.toList()
            val (updatedSession, updatedList) = CramSessionEngine.applyChoiceSelection(
                session = currentSession,
                existingStates = existingList,
                cardId = cardId,
                orderIndex = orderIndex,
                selectedChoiceLabel = choiceLabel,
                autoEvaluation = autoEvaluation,
                nowMs = now
            )
            state.copy(
                session = updatedSession,
                questionStatesByCardId = updatedList.associateBy { it.cardId }
            )
        }
        viewModelScope.launch {
            val persisted = cramWriteMutex.withLock {
                repo.saveCramChoiceAndScore(
                    sessionId = sessionId,
                    cardId = cardId,
                    orderIndex = orderIndex,
                    selectedChoiceLabel = choiceLabel,
                    autoEvaluation = autoEvaluation
                )
            }
            if (persisted != null) {
                _activeMcqCramSession.update { state ->
                    val current = state.session ?: return@update state
                    if (current.id != sessionId) state
                    else if (current.status == CramSessionStatus.COMPLETED && persisted.first.status != CramSessionStatus.COMPLETED) state
                    else state.copy(
                        session = persisted.first,
                        questionStatesByCardId = persisted.second.associateBy { it.cardId }
                    )
                }
            }
        }
    }

    fun markCramQuestionSkipped(sessionId: String, cardId: String, orderIndex: Int) {
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            val currentSession = state.session ?: return@update state
            if (currentSession.id != sessionId) return@update state
            val existingList = state.questionStatesByCardId.values.toList()
            val (updatedSession, updatedList) = CramSessionEngine.markQuestionSkippedIfUnevaluated(
                session = currentSession,
                existingStates = existingList,
                cardId = cardId,
                orderIndex = orderIndex,
                nowMs = now
            )
            state.copy(
                session = updatedSession,
                questionStatesByCardId = updatedList.associateBy { it.cardId }
            )
        }
        viewModelScope.launch {
            val persisted = cramWriteMutex.withLock {
                repo.markCramQuestionSkippedIfUnevaluated(sessionId, cardId, orderIndex)
            }
            if (persisted != null) {
                _activeMcqCramSession.update { state ->
                    val current = state.session ?: return@update state
                    if (current.id != sessionId) state
                    else if (current.status == CramSessionStatus.COMPLETED && persisted.first.status != CramSessionStatus.COMPLETED) state
                    else state.copy(
                        session = persisted.first,
                        questionStatesByCardId = persisted.second.associateBy { it.cardId }
                    )
                }
            }
        }
    }

    fun revealMcqCramRationale(sessionId: String, cardId: String, orderIndex: Int) {
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            if (state.session?.id != sessionId) return@update state
            val prev = state.questionStatesByCardId[cardId]
            val optimistic = prev?.copy(
                orderIndex = orderIndex.coerceAtLeast(0),
                isRationaleRevealed = true,
                updatedAt = now
            ) ?: CramQuestionStateEntity(
                id = "pending_$cardId",
                sessionId = sessionId,
                cardId = cardId,
                orderIndex = orderIndex.coerceAtLeast(0),
                selectedChoiceLabel = null,
                isRationaleRevealed = true,
                evaluation = null,
                isSkipped = false,
                updatedAt = now
            )
            state.copy(
                session = state.session.copy(updatedAt = now),
                questionStatesByCardId = state.questionStatesByCardId + (cardId to optimistic)
            )
        }
        viewModelScope.launch {
            val persisted = cramWriteMutex.withLock {
                repo.saveCramRationaleRevealed(sessionId, cardId, orderIndex)
            }
            if (persisted != null) {
                _activeMcqCramSession.update { state ->
                    if (state.session?.id != sessionId) state
                    else state.copy(questionStatesByCardId = state.questionStatesByCardId + (cardId to persisted))
                }
            }
        }
    }

    fun evaluateMcqCramQuestion(
        sessionId: String,
        cardId: String,
        orderIndex: Int,
        evaluation: CramEvaluation
    ) {
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            val currentSession = state.session ?: return@update state
            if (currentSession.id != sessionId) return@update state
            val existingList = state.questionStatesByCardId.values.toList()
            val (updatedSession, updatedList) = CramSessionEngine.applyManualEvaluation(
                session = currentSession,
                existingStates = existingList,
                cardId = cardId,
                orderIndex = orderIndex,
                evaluation = evaluation,
                nowMs = now
            )
            state.copy(
                session = updatedSession,
                questionStatesByCardId = updatedList.associateBy { it.cardId }
            )
        }
        viewModelScope.launch {
            val persisted = cramWriteMutex.withLock {
                repo.saveCramManualEvaluation(sessionId, cardId, orderIndex, evaluation)
            }
            if (persisted != null) {
                _activeMcqCramSession.update { state ->
                    val current = state.session ?: return@update state
                    if (current.id != sessionId) state
                    else if (current.status == CramSessionStatus.COMPLETED && persisted.first.status != CramSessionStatus.COMPLETED) state
                    else state.copy(
                        session = persisted.first,
                        questionStatesByCardId = persisted.second.associateBy { it.cardId }
                    )
                }
            }
        }
    }

    fun setMcqCramCurrentIndex(sessionId: String, nextIndex: Int) {
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            val s = state.session ?: return@update state
            if (s.id != sessionId) return@update state
            val clamped = nextIndex.coerceIn(0, (state.orderedCards.size - 1).coerceAtLeast(0))
            state.copy(session = s.copy(currentIndex = clamped, updatedAt = now))
        }
        viewModelScope.launch {
            cramWriteMutex.withLock {
                repo.updateCramSessionProgress(sessionId, nextIndex)
            }
        }
    }

    fun shuffleRemainingMcqCramQueue(sessionId: String, fromIndex: Int) {
        val cur = _activeMcqCramSession.value
        val s = cur.session ?: return
        if (s.id != sessionId) return
        val cards = cur.orderedCards
        if (fromIndex !in 0 until cards.lastIndex) return
        val prefix = cards.subList(0, fromIndex)
        val remaining = cards.subList(fromIndex, cards.size).shuffled()
        val reordered = prefix + remaining
        val reorderedIds = reordered.map { it.id }
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            if (state.session?.id != sessionId) return@update state
            state.copy(
                session = state.session.copy(
                    currentIndex = fromIndex,
                    cardIdsOrderJson = CramSessionEngine.encodeCardIdsOrder(reorderedIds),
                    updatedAt = now
                ),
                orderedCards = reordered
            )
        }
        viewModelScope.launch {
            cramWriteMutex.withLock {
                repo.updateCramSessionProgress(sessionId, fromIndex, reorderedIds)
            }
        }
    }

    fun completeMcqCramSession(sessionId: String) {
        val now = System.currentTimeMillis()
        _activeMcqCramSession.update { state ->
            val s = state.session ?: return@update state
            if (s.id != sessionId) return@update state
            val finalized = CramSessionEngine.finalizeSession(
                session = s,
                states = state.questionStatesByCardId.values.toList(),
                nowMs = now
            )
            state.copy(session = finalized)
        }
        viewModelScope.launch {
            val persisted = cramWriteMutex.withLock {
                repo.completeCramSession(sessionId)
            }
            if (persisted != null) {
                _activeMcqCramSession.update { state ->
                    if (state.session?.id != sessionId) state
                    else state.copy(
                        session = persisted.first,
                        questionStatesByCardId = persisted.second.associateBy { it.cardId }
                    )
                }
            }
        }
    }

    // --- Smart Weekly Diagnostic Assessment Actions ---

    fun refreshDiagnosticPoolPreview() {
        viewModelScope.launch {
            _diagnosticPoolPreview.value = repo.getDiagnosticPoolPreview()
        }
    }

    fun startOrResumeDiagnostic(
        onStarted: (String) -> Unit,
        onEmpty: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _activeDiagnosticSession.update { it.copy(isLoading = true, isSubmitting = false) }
            val started = repo.startOrResumeDiagnosticAssessment()
            if (started == null) {
                _activeDiagnosticSession.value = DiagnosticActiveSessionState()
                _statusMessage.value = "Add at least one Multiple Choice card to run a diagnostic."
                onEmpty()
                return@launch
            }
            val (assessment, results) = started
            val synced = DiagnosticEngine.syncSessionClock(assessment, results, System.currentTimeMillis())
            val images = withContext(Dispatchers.IO) {
                repo.getImagesForCardIds(synced.updatedResults.map { it.cardId })
            }
            _activeDiagnosticSession.value = DiagnosticActiveSessionState(
                assessment = synced.updatedAssessment,
                results = synced.updatedResults,
                activeQuestion = synced.activeQuestion,
                imagesByCard = images,
                isLoading = false,
                isSubmitting = false
            )
            onStarted(synced.updatedAssessment.id)
        }
    }

    fun loadDiagnosticSession(assessmentId: String, onCompleted: (String) -> Unit = {}) {
        viewModelScope.launch {
            _activeDiagnosticSession.update { it.copy(isLoading = true) }
            val synced = repo.syncDiagnosticSessionClock(assessmentId, System.currentTimeMillis())
            if (synced == null) {
                _activeDiagnosticSession.value = DiagnosticActiveSessionState()
                return@launch
            }
            val images = withContext(Dispatchers.IO) {
                repo.getImagesForCardIds(synced.updatedResults.map { it.cardId })
            }
            _activeDiagnosticSession.value = DiagnosticActiveSessionState(
                assessment = synced.updatedAssessment,
                results = synced.updatedResults,
                activeQuestion = synced.activeQuestion,
                imagesByCard = images,
                isLoading = false,
                isSubmitting = false
            )
            if (synced.updatedAssessment.status == DiagnosticAssessmentStatus.COMPLETED) {
                _diagnosticResultsReport.value = repo.loadDiagnosticResultsReport(synced.updatedAssessment.id)
                onCompleted(synced.updatedAssessment.id)
            }
        }
    }

    fun syncDiagnosticSessionClock(assessmentId: String, onCompleted: (String) -> Unit = {}) {
        viewModelScope.launch {
            val synced = repo.syncDiagnosticSessionClock(assessmentId, System.currentTimeMillis()) ?: return@launch
            _activeDiagnosticSession.update { state ->
                if (state.assessment?.id == assessmentId) {
                    state.copy(
                        assessment = synced.updatedAssessment,
                        results = synced.updatedResults,
                        activeQuestion = synced.activeQuestion,
                        isLoading = false
                    )
                } else state
            }
            if (synced.updatedAssessment.status == DiagnosticAssessmentStatus.COMPLETED) {
                _diagnosticResultsReport.value = repo.loadDiagnosticResultsReport(synced.updatedAssessment.id)
                onCompleted(synced.updatedAssessment.id)
            }
        }
    }

    fun submitDiagnosticAnswer(
        assessmentId: String,
        questionResultId: String,
        selectedChoiceLabel: String,
        onCompleted: (String) -> Unit
    ) {
        val curState = _activeDiagnosticSession.value
        if (curState.isSubmitting) return
        val currentTarget = curState.results.firstOrNull { it.id == questionResultId }
        if (currentTarget != null && (currentTarget.selectedAnswer != null || currentTarget.isUnanswered)) {
            return
        }
        _activeDiagnosticSession.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            try {
                val synced = repo.submitDiagnosticAnswer(
                    assessmentId = assessmentId,
                    questionResultId = questionResultId,
                    selectedChoiceLabel = selectedChoiceLabel,
                    nowMs = System.currentTimeMillis()
                ) ?: return@launch
                _activeDiagnosticSession.update { state ->
                    state.copy(
                        assessment = synced.updatedAssessment,
                        results = synced.updatedResults,
                        activeQuestion = synced.activeQuestion,
                        isSubmitting = false
                    )
                }
                if (synced.updatedAssessment.status == DiagnosticAssessmentStatus.COMPLETED) {
                    _diagnosticResultsReport.value = repo.loadDiagnosticResultsReport(synced.updatedAssessment.id)
                    onCompleted(synced.updatedAssessment.id)
                }
            } finally {
                _activeDiagnosticSession.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun expireDiagnosticQuestion(
        assessmentId: String,
        questionResultId: String,
        onCompleted: (String) -> Unit
    ) {
        val curState = _activeDiagnosticSession.value
        if (curState.isSubmitting) return
        _activeDiagnosticSession.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            try {
                val synced = repo.expireDiagnosticQuestion(
                    assessmentId = assessmentId,
                    questionResultId = questionResultId,
                    nowMs = System.currentTimeMillis()
                ) ?: return@launch
                _activeDiagnosticSession.update { state ->
                    state.copy(
                        assessment = synced.updatedAssessment,
                        results = synced.updatedResults,
                        activeQuestion = synced.activeQuestion,
                        isSubmitting = false
                    )
                }
                if (synced.updatedAssessment.status == DiagnosticAssessmentStatus.COMPLETED) {
                    _diagnosticResultsReport.value = repo.loadDiagnosticResultsReport(synced.updatedAssessment.id)
                    onCompleted(synced.updatedAssessment.id)
                }
            } finally {
                _activeDiagnosticSession.update { it.copy(isSubmitting = false) }
            }
        }
    }

    fun loadDiagnosticResults(assessmentId: String? = null) {
        viewModelScope.launch {
            _isLoadingDiagnosticResults.value = true
            try {
                _diagnosticResultsReport.value = repo.loadDiagnosticResultsReport(assessmentId)
            } finally {
                _isLoadingDiagnosticResults.value = false
            }
        }
    }

    fun assignCategoryFromDiagnostic(assessmentId: String, cardId: String, categoryId: String) {
        viewModelScope.launch {
            _diagnosticResultsReport.value = repo.assignCategoryFromDiagnostic(assessmentId, cardId, categoryId)
            _statusMessage.value = "Category assigned to question"
        }
    }

    // --- Offline Deck Notes ---

    fun observeDeckNoteCount(deckId: String): Flow<Int> = repo.observeDeckNoteCount(deckId)
        .catch { error ->
            _statusMessage.value = "Could not load deck notes: ${error.localizedMessage ?: "database error"}"
            emit(0)
        }

    fun observeDeckNotes(deckId: String): Flow<List<DeckNoteEntity>> = repo.observeDeckNotes(deckId)
        .catch { error ->
            _statusMessage.value = "Could not load deck notes: ${error.localizedMessage ?: "database error"}"
            emit(emptyList())
        }

    fun createBlankNote(deckId: String, title: String, onCreated: (DeckNoteEntity) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { repo.createDeckNote(deckId = deckId, title = title) }
                .onSuccess(onCreated)
                .onFailure { error ->
                    _statusMessage.value = "Could not create note: ${error.localizedMessage ?: "database error"}"
                }
        }
    }

    suspend fun saveNoteDocument(noteId: String, title: String, document: NoteRichDocument): DeckNoteEntity? {
        return runCatching { repo.updateDeckNote(noteId, title, document) }
            .onFailure { error ->
                _statusMessage.value = "Could not save note: ${error.localizedMessage ?: "database error"}"
            }
            .getOrNull()
    }

    fun renameNote(noteId: String, newTitle: String) {
        viewModelScope.launch {
            runCatching { repo.renameDeckNote(noteId, newTitle) }
                .onFailure { error ->
                    _statusMessage.value = "Could not rename note: ${error.localizedMessage ?: "database error"}"
                }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            runCatching { repo.permanentlyDeleteDeckNote(noteId) }
                .onSuccess { _statusMessage.value = "Note deleted" }
                .onFailure { error ->
                    _statusMessage.value = "Could not delete note: ${error.localizedMessage ?: "database error"}"
                }
        }
    }

    suspend fun createImageBlockFromUri(uri: Uri): NoteBlock? {
        return runCatching { repo.saveNoteImageFromUri(uri) }
            .onFailure { _statusMessage.value = "Failed to add image: ${it.localizedMessage}" }
            .getOrNull()
    }

    suspend fun createDocumentBlockFromUri(uri: Uri): NoteBlock? {
        return runCatching { repo.saveNoteDocumentFromUri(uri) }
            .onFailure { _statusMessage.value = "Failed to add document: ${it.localizedMessage}" }
            .getOrNull()
    }

    suspend fun createImageBlockFromBitmap(bitmap: android.graphics.Bitmap): NoteBlock? {
        return runCatching { repo.saveNoteBitmap(bitmap) }
            .onFailure { _statusMessage.value = "Failed to paste image: ${it.localizedMessage}" }
            .getOrNull()
    }

    fun getNoteAttachmentFile(fileName: String): File? = repo.getNoteAttachmentFile(fileName)

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            getApplication<Application>().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }
}
