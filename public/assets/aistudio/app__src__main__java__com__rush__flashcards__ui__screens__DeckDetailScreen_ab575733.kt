package com.rush.flashcards.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.CramSessionEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.StudyCardFilter
import com.rush.flashcards.data.local.entity.StudyMode
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.domain.McqMetadata
import com.rush.flashcards.ui.components.CardEditorDialog
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.DifficultyIndicatorBar
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.RushApkgIconBadge
import com.rush.flashcards.ui.components.RushFileIconBadge
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushIcons
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import java.io.File
import com.rush.flashcards.ui.components.RushDialog

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckDetailScreen(
    deck: DeckEntity?,
    subdecks: List<DeckWithStats>,
    cards: List<CardEntity>,
    allDecks: List<DeckWithStats>,
    modeStats: com.rush.flashcards.domain.DeckModeStats = com.rush.flashcards.domain.DeckModeStats(),
    totalCardCount: Int = cards.size,
    isInitialLoadingCards: Boolean = false,
    isLoadingMoreCards: Boolean = false,
    hasMoreCards: Boolean = false,
    onLoadMoreCards: () -> Unit = {},
    onLoadAllCardIds: (suspend () -> List<String>)? = null,
    categories: List<CategoryEntity>,
    imagesByCard: Map<String, List<CardImageEntity>>,
    imageFileProvider: (String) -> File?,
    onNavigateHome: () -> Unit,
    onStudyRecall: (StudyCardFilter?) -> Unit,
    onStudyCram: (Set<CramDifficulty>, StudyCardFilter?) -> Unit,
    onCheckUnfinishedMcqCram: (suspend (Set<CramDifficulty>) -> CramSessionEntity?)? = null,
    onCheckUnfinishedCram: (suspend (Set<CramDifficulty>, StudyCardFilter?) -> CramSessionEntity?)? = null,
    onStudyCramWithReset: (Set<CramDifficulty>, StudyCardFilter?, Boolean) -> Unit = { f, cf, _ -> onStudyCram(f, cf) },
    onOpenSubdeck: (String) -> Unit,
    onStudySubdeck: (String) -> Unit,
    onCreateSubdeck: (title: String, description: String) -> Unit,
    onMoveSubdeck: (subdeckId: String, newParentId: String?) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    onAddCardWithImages: (String, String, String, List<Uri>, List<Uri>, CardType?, Boolean, McqMetadata?) -> Unit,
    onAutoSaveCard: (CardEntity, String, String, String, String, Boolean, CardType?, Boolean?, McqMetadata?) -> Unit,
    onAttachImageToCard: (String, CardSide, Uri) -> Unit,
    onRemoveCardImage: (CardImageEntity) -> Unit,
    onDuplicateCard: (CardEntity) -> Unit,
    onDeleteCard: (String) -> Unit,
    onRenameDeck: (String, String) -> Unit,
    onAssignCategory: (String?) -> Unit,
    onAssignCategorization: ((String?, String?, String?) -> Unit)? = null,
    onCreateCategory: (String) -> Unit = {},
    onCreateCategoryWithLevel: ((String, String?, CategoryLevel) -> Unit)? = null,
    onExportDeckFormat: (ExportFormat, String, Boolean) -> Unit,
    onDeleteDeck: (String, Boolean) -> Unit,
    onReorderSubdecks: (List<String>) -> Unit = {},
    onSwapCardImages: (String) -> Unit = {},
    onBulkSwapCards: (List<String>) -> Unit = {},
    onBulkSwapDeckTree: (String) -> Unit = {},
    onMoveDecksBatch: (List<String>, String?) -> Unit = { ids, dest -> ids.forEach { onMoveSubdeck(it, dest) } },
    onDeleteDecksBatch: (List<String>) -> Unit = { ids -> ids.forEach { id -> onDeleteDeck(id, id == deck?.id) } },
    onMoveCardsBatch: (List<String>, String) -> Unit = { _, _ -> },
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null,
    onStartMoveCards: ((Set<String>, String) -> Unit)? = null,
    onOpenMoveDecksPicker: ((Set<String>) -> Unit)? = null,
    onOpenMoveCardsPicker: ((Set<String>, String) -> Unit)? = null,
    onDeleteCardsBatch: (List<String>) -> Unit = { ids -> ids.forEach { onDeleteCard(it) } },
    notesCount: Int = 0,
    onOpenNotes: () -> Unit = {}
) {
    if (deck == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Deck not found.", color = MaterialTheme.colorScheme.onBackground)
        }
        return
    }
    val tokens = LocalRushThemeTokens.current

    var showNewCardEditor by remember { mutableStateOf(false) }
    var showNewSubdeckDialog by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<CardEntity?>(null) }
    var renamingDeckTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingDeckTarget by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var movingSubdeckId by remember { mutableStateOf<String?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var pendingArchiveExport by remember { mutableStateOf<Pair<ExportFormat, String>?>(null) }
    var showDeckMenu by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }
    var selectedStudyMode by remember { mutableStateOf<StudyMode?>(null) }
    var selectedCardFilter by remember(deck.id) { mutableStateOf<StudyCardFilter?>(null) }
    val effectiveCardFilter = remember(selectedCardFilter, modeStats) {
        com.rush.flashcards.domain.DeckOrganizer.resolveEffectiveStudyCardFilter(selectedCardFilter, modeStats)
    }
    LaunchedEffect(selectedCardFilter, effectiveCardFilter) {
        if (selectedCardFilter != effectiveCardFilter) {
            selectedCardFilter = effectiveCardFilter
        }
    }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedCardIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedSubdeckIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(isMoveModeActive) {
        if (isMoveModeActive) {
            selectedSubdeckIds = emptySet()
            selectedCardIds = emptySet()
            isSelectionMode = false
        }
    }
    val isSubdeckSelectionMode = !isMoveModeActive && selectedSubdeckIds.isNotEmpty()
    var showBulkSubdeckMoveDialog by remember { mutableStateOf(false) }
    var showBulkSubdeckDeleteDialog by remember { mutableStateOf(false) }
    var showBulkCardMoveDialog by remember { mutableStateOf(false) }
    var showBulkCardDeleteDialog by remember { mutableStateOf(false) }
    var pendingBulkSwapIds by remember { mutableStateOf<List<String>?>(null) }
    var showTreeSwapConfirm by remember { mutableStateOf(false) }
    var pendingCramRecovery by remember { mutableStateOf<Triple<Set<CramDifficulty>, StudyCardFilter, CramSessionEntity>?>(null) }
    var localSubdecks by remember(subdecks) { mutableStateOf(subdecks) }
    var draggingSubdeckId by remember { mutableStateOf<String?>(null) }
    var subdeckDragY by remember { mutableFloatStateOf(0f) }

    val allDeckEntities = remember(allDecks) { allDecks.map { it.deck } }
    val breadcrumbs = remember(deck.id, allDeckEntities) {
        DeckOrganizer.buildBreadcrumbs(deck.id, allDeckEntities)
    }

    val categoriesById = remember(categories) { categories.associateBy { it.id } }
    val currentCategoryName = remember(
        deck.programCategoryId,
        deck.courseCategoryId,
        deck.topicCategoryId,
        deck.categoryId,
        categoriesById
    ) {
        DeckOrganizer.buildDeckCategorizationLabel(deck, categoriesById) ?: "No category"
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(listState, cards.size, hasMoreCards, isLoadingMoreCards) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to layoutInfo.totalItemsCount
        }.collect { (lastVisible, totalItems) ->
            if (hasMoreCards && !isLoadingMoreCards && totalItems > 0 && lastVisible >= totalItems - 12) {
                onLoadMoreCards()
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (!isMoveModeActive) {
                if (deck.isMainDeck) {
                    FloatingActionButton(
                        onClick = { showNewSubdeckDialog = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New Subdeck")
                    }
                } else {
                    FloatingActionButton(
                        onClick = { showNewCardEditor = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add Flashcard")
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!isMoveModeActive && (isSubdeckSelectionMode || (isSelectionMode && selectedCardIds.isNotEmpty()))) {
                val activeCount = if (isSubdeckSelectionMode) selectedSubdeckIds.size else selectedCardIds.size
                Surface(
                    tonalElevation = 3.dp,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                selectedSubdeckIds = emptySet()
                                selectedCardIds = emptySet()
                                isSelectionMode = false
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel Selection")
                            }
                            Text(
                                "$activeCount selected",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                if (isSubdeckSelectionMode) {
                                    val chosen = selectedSubdeckIds
                                    selectedSubdeckIds = emptySet()
                                    val deckMoveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                                    if (deckMoveHandler != null) deckMoveHandler(chosen)
                                    else showBulkSubdeckMoveDialog = true
                                } else {
                                    val chosen = selectedCardIds
                                    selectedCardIds = emptySet()
                                    isSelectionMode = false
                                    val cardMoveHandler = onStartMoveCards ?: onOpenMoveCardsPicker
                                    if (cardMoveHandler != null) cardMoveHandler(chosen, deck.id)
                                    else showBulkCardMoveDialog = true
                                }
                            }) {
                                Icon(Icons.Rounded.DriveFileMove, contentDescription = "Move Selected")
                            }
                            IconButton(onClick = {
                                if (isSubdeckSelectionMode) showBulkSubdeckDeleteDialog = true
                                else showBulkCardDeleteDialog = true
                            }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    TextButton(
                        onClick = onNavigateHome,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("Home", style = MaterialTheme.typography.labelMedium)
                    }
                    breadcrumbs.forEachIndexed { idx, crumb ->
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val isCurrent = idx == breadcrumbs.lastIndex
                        TextButton(
                            onClick = { if (!isCurrent) onOpenSubdeck(crumb.id) },
                            enabled = !isCurrent,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                crumb.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            item {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp)
                                )
                                Column {
                                    Text(
                                        deck.title,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val cardBreakdownText = if (modeStats.hasMcq) {
                                        "${modeStats.flashcardCount} flashcards • ${modeStats.mcqCount} MCQ"
                                    } else {
                                        "${modeStats.totalCards} flashcards"
                                    }
                                    Text(
                                        "${modeStats.childDeckCount} subdecks • $cardBreakdownText",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.Top) {
                                IconButton(onClick = { onToggleDeckFavorite(deck.id, deck.isFavorite) }) {
                                    Icon(
                                        imageVector = if (deck.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "Favorite Deck",
                                        tint = if (deck.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box {
                                        IconButton(onClick = { showDeckMenu = true }) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                contentDescription = "Deck Menu",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        DropdownMenu(expanded = showDeckMenu, onDismissRequest = { showDeckMenu = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Add Subdeck") },
                                                onClick = {
                                                    showDeckMenu = false
                                                    showNewSubdeckDialog = true
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Edit / Rename") },
                                                onClick = {
                                                    showDeckMenu = false
                                                    renamingDeckTarget = deck.id to deck.title
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Move Deck") },
                                                onClick = {
                                                    showDeckMenu = false
                                                    val deckMoveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                                                    if (deckMoveHandler != null) {
                                                        deckMoveHandler(setOf(deck.id))
                                                        val parentId = deck.parentDeckId
                                                        if (parentId != null) onOpenSubdeck(parentId) else onNavigateHome()
                                                    } else {
                                                        movingSubdeckId = deck.id
                                                    }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Categorize") },
                                                onClick = {
                                                    showDeckMenu = false
                                                    showCategoryDialog = true
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Swap Front & Back (${modeStats.totalCards})") },
                                                enabled = modeStats.totalCards > 0,
                                                onClick = {
                                                    showDeckMenu = false
                                                    showTreeSwapConfirm = true
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Export") },
                                                onClick = {
                                                    showDeckMenu = false
                                                    showExportMenu = true
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                                onClick = {
                                                    showDeckMenu = false
                                                    deletingDeckTarget = Triple(deck.id, deck.title, modeStats.childDeckCount > 0 || deck.isMainDeck)
                                                }
                                            )
                                        }
                                        DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                                            val orderedFormats = listOf(ExportFormat.RUSH, ExportFormat.APKG) +
                                                ExportFormat.entries.filterNot { it == ExportFormat.RUSH || it == ExportFormat.APKG }
                                            orderedFormats.forEach { fmt ->
                                                DropdownMenuItem(
                                                    text = { Text(fmt.label) },
                                                    onClick = {
                                                        showExportMenu = false
                                                        val safeName = deck.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                                                        val fileName = if (fmt == ExportFormat.RUSH || fmt == ExportFormat.APKG) {
                                                            GoogleDriveBackupCoordinator.buildStandardBackupFilename(
                                                                System.currentTimeMillis(),
                                                                extension = fmt.extension
                                                            )
                                                        } else {
                                                            "$safeName.${fmt.extension}"
                                                        }
                                                        if (fmt == ExportFormat.RUSH || fmt == ExportFormat.APKG) {
                                                            pendingArchiveExport = fmt to fileName
                                                        } else {
                                                            onExportDeckFormat(fmt, fileName, true)
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    IconButton(
                                        onClick = onOpenNotes,
                                        modifier = Modifier.guideTarget(GuideTargets.DECK_NOTES_BTN)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MenuBook,
                                            contentDescription = if (notesCount > 0) "Deck Notes ($notesCount)" else "Deck Notes",
                                            tint = if (notesCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (deck.description.isNotBlank()) {
                            Text(
                                deck.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!deck.isMainDeck || modeStats.totalCards > 0) {
                            // Step 1: Choose Study Format (Flashcards / Multiple Choice) within this deck or subdeck
                            Box(modifier = Modifier.guideTarget(GuideTargets.DECK_FORMAT_SELECTOR)) {
                                StudyFormatSelector(
                                    modeStats = modeStats,
                                    selectedFormat = effectiveCardFilter,
                                    onSelectFormat = { chosenFormat ->
                                        selectedCardFilter = chosenFormat
                                    }
                                )
                            }

                            val filteredTotal = modeStats.totalCardsFor(effectiveCardFilter)
                            val filteredDue = modeStats.dueCardsFor(effectiveCardFilter)
                            val filteredNew = modeStats.newCardsFor(effectiveCardFilter)
                            val filteredEasy = modeStats.easyCountFor(effectiveCardFilter)
                            val filteredModerate = modeStats.moderateCountFor(effectiveCardFilter)
                            val filteredDifficult = modeStats.difficultCountFor(effectiveCardFilter)

                            // Step 2: Choose Study Mode (Recall / Cram) for the selected format
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .guideTarget(GuideTargets.DECK_STUDY_MODE),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val recallSelected = selectedStudyMode == StudyMode.RECALL
                                val cramSelected = selectedStudyMode == StudyMode.CRAM

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = when {
                                        recallSelected -> MaterialTheme.colorScheme.primary
                                        tokens.isGlossy && tokens.isDark -> Color(0x26FFFFFF)
                                        tokens.isGlossy -> Color(0xD9FFFFFF)
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    },
                                    border = BorderStroke(
                                        width = if (recallSelected) 2.dp else 1.dp,
                                        color = when {
                                            recallSelected -> MaterialTheme.colorScheme.primary
                                            tokens.isGlossy -> tokens.borderTop.copy(alpha = 0.7f)
                                            else -> MaterialTheme.colorScheme.outlineVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = filteredTotal > 0) {
                                            selectedStudyMode = if (recallSelected) null else StudyMode.RECALL
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)
                                    ) {
                                        val tint = when {
                                            recallSelected -> MaterialTheme.colorScheme.onPrimary
                                            tokens.isGlossy && tokens.isDark -> Color.White
                                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                                        }
                                        Icon(RushIcons.Recall, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("RECALL", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = tint)
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = when {
                                        cramSelected -> MaterialTheme.colorScheme.secondary
                                        tokens.isGlossy && tokens.isDark -> Color(0x1CFFFFFF)
                                        tokens.isGlossy -> Color(0xB8FFF1EC)
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    border = BorderStroke(
                                        width = if (cramSelected) 2.dp else 1.dp,
                                        color = when {
                                            cramSelected -> MaterialTheme.colorScheme.secondary
                                            tokens.isGlossy -> tokens.borderTop.copy(alpha = 0.55f)
                                            else -> MaterialTheme.colorScheme.outlineVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = filteredTotal > 0) {
                                            selectedStudyMode = if (cramSelected) null else StudyMode.CRAM
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp)
                                    ) {
                                        val tint = when {
                                            cramSelected -> MaterialTheme.colorScheme.onSecondary
                                            tokens.isGlossy && tokens.isDark -> Color.White
                                            else -> MaterialTheme.colorScheme.onSecondaryContainer
                                        }
                                        Icon(RushIcons.Cram, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("CRAM", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = tint)
                                    }
                                }
                            }

                            if (filteredTotal == 0) {
                                Text(
                                    text = if (effectiveCardFilter == StudyCardFilter.MCQ) {
                                        "No Multiple Choice cards in this deck yet."
                                    } else {
                                        "No Flashcards in this deck yet."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (selectedStudyMode == StudyMode.RECALL && filteredTotal > 0) {
                                val filteredLearning = modeStats.learningCardsFor(effectiveCardFilter)
                                val filteredReview = modeStats.reviewCardsFor(effectiveCardFilter)
                                val newPillColor = if (tokens.isGlossy && tokens.isDark) {
                                    Color(0xFF333D4D)
                                } else {
                                    Color(0xFF2B6CB0)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        StudyCategoryPill(label = "New ($filteredNew)", color = newPillColor, modifier = Modifier.weight(1f))
                                        StudyCategoryPill(label = "Learning ($filteredLearning)", color = CramColors.Moderate, modifier = Modifier.weight(1f))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        StudyCategoryPill(label = "Review ($filteredReview)", color = CramColors.Easy, modifier = Modifier.weight(1f))
                                        StudyCategoryPill(label = "Due ($filteredDue)", color = CramColors.Difficult, modifier = Modifier.weight(1f))
                                    }
                                    Button(
                                        onClick = { onStudyRecall(effectiveCardFilter) },
                                        enabled = filteredTotal > 0,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                                    ) {
                                        val startLabel = when (effectiveCardFilter) {
                                            StudyCardFilter.FLASHCARDS -> "START FLASHCARDS RECALL"
                                            StudyCardFilter.MCQ -> "START MULTIPLE CHOICE RECALL"
                                        }
                                        Text(startLabel, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            if (selectedStudyMode == StudyMode.CRAM && filteredTotal > 0) {
                                var selectedCramDifficulties by remember(deck.id) { mutableStateOf<Set<CramDifficulty>>(emptySet()) }
                                LaunchedEffect(effectiveCardFilter, filteredEasy, filteredModerate, filteredDifficult) {
                                    selectedCramDifficulties = selectedCramDifficulties.filter { diff ->
                                        when (diff) {
                                            CramDifficulty.EASY -> filteredEasy > 0
                                            CramDifficulty.MODERATE -> filteredModerate > 0
                                            CramDifficulty.DIFFICULT -> filteredDifficult > 0
                                            CramDifficulty.NONE -> false
                                        }
                                    }.toSet()
                                }
                                val isAllSelected = selectedCramDifficulties.isEmpty()
                                val matchingCramCount = if (isAllSelected) {
                                    filteredTotal
                                } else {
                                    (if (CramDifficulty.EASY in selectedCramDifficulties) filteredEasy else 0) +
                                        (if (CramDifficulty.MODERATE in selectedCramDifficulties) filteredModerate else 0) +
                                        (if (CramDifficulty.DIFFICULT in selectedCramDifficulties) filteredDifficult else 0)
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "Select difficulty:",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        CramSelectableOption(
                                            label = "Easy ($filteredEasy)",
                                            color = CramColors.Easy,
                                            selected = CramDifficulty.EASY in selectedCramDifficulties,
                                            enabled = filteredEasy > 0,
                                            onClick = {
                                                selectedCramDifficulties = if (CramDifficulty.EASY in selectedCramDifficulties) {
                                                    selectedCramDifficulties - CramDifficulty.EASY
                                                } else {
                                                    selectedCramDifficulties + CramDifficulty.EASY
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                        CramSelectableOption(
                                            label = "Moderate ($filteredModerate)",
                                            color = CramColors.Moderate,
                                            selected = CramDifficulty.MODERATE in selectedCramDifficulties,
                                            enabled = filteredModerate > 0,
                                            onClick = {
                                                selectedCramDifficulties = if (CramDifficulty.MODERATE in selectedCramDifficulties) {
                                                    selectedCramDifficulties - CramDifficulty.MODERATE
                                                } else {
                                                    selectedCramDifficulties + CramDifficulty.MODERATE
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        CramSelectableOption(
                                            label = "Difficult ($filteredDifficult)",
                                            color = CramColors.Difficult,
                                            selected = CramDifficulty.DIFFICULT in selectedCramDifficulties,
                                            enabled = filteredDifficult > 0,
                                            onClick = {
                                                selectedCramDifficulties = if (CramDifficulty.DIFFICULT in selectedCramDifficulties) {
                                                    selectedCramDifficulties - CramDifficulty.DIFFICULT
                                                } else {
                                                    selectedCramDifficulties + CramDifficulty.DIFFICULT
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                        CramSelectableOption(
                                            label = "ALL ($filteredTotal)",
                                            color = MaterialTheme.colorScheme.secondary,
                                            selected = isAllSelected,
                                            enabled = filteredTotal > 0,
                                            onClick = { selectedCramDifficulties = emptySet() },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val chosenFilters = selectedCramDifficulties
                                            val activeFilter = effectiveCardFilter
                                            val checkFn = onCheckUnfinishedCram ?: if (activeFilter == StudyCardFilter.MCQ && onCheckUnfinishedMcqCram != null) {
                                                { filters, _ -> onCheckUnfinishedMcqCram(filters) }
                                            } else {
                                                null
                                            }
                                            if (checkFn != null) {
                                                coroutineScope.launch {
                                                    val unfinished = checkFn(chosenFilters, activeFilter)
                                                    if (unfinished != null) {
                                                        pendingCramRecovery = Triple(chosenFilters, activeFilter, unfinished)
                                                    } else {
                                                        onStudyCramWithReset(chosenFilters, activeFilter, false)
                                                    }
                                                }
                                            } else {
                                                onStudyCramWithReset(chosenFilters, activeFilter, false)
                                            }
                                        },
                                        enabled = matchingCramCount > 0,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                                    ) {
                                        val cramLabel = when (effectiveCardFilter) {
                                            StudyCardFilter.FLASHCARDS -> "START FLASHCARDS CRAM"
                                            StudyCardFilter.MCQ -> "START MULTIPLE CHOICE CRAM"
                                        }
                                        Text(cramLabel, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // Compact searchable category selector button
                        AssistChip(
                            onClick = { showCategoryDialog = true },
                            leadingIcon = { Icon(Icons.Rounded.Category, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Category: $currentCategoryName") },
                            colors = AssistChipDefaults.assistChipColors(
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                leadingIconContentColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Subdecks (${subdecks.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    TextButton(onClick = { showNewSubdeckDialog = true }) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New Subdeck")
                    }
                }
            }

            if (subdecks.isEmpty() && deck.isMainDeck) {
                item {
                    RushModernCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                "No subdecks in ${deck.title} yet",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            } else if (localSubdecks.isNotEmpty()) {
                items(localSubdecks, key = { it.deck.id }) { sub ->
                    val enrichedSub = sub
                    val isDraggingSub = draggingSubdeckId == sub.deck.id
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDraggingSub) 10f else 0f)
                            .graphicsLayer {
                                if (isDraggingSub) {
                                    translationY = subdeckDragY
                                }
                            }
                            .then(
                                if (isDraggingSub) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
                                } else Modifier
                            )
                            .pointerInput(sub.deck.id, localSubdecks.size, isSubdeckSelectionMode, isMoveModeActive) {
                                if (isSubdeckSelectionMode || isMoveModeActive) return@pointerInput
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingSubdeckId = sub.deck.id
                                        subdeckDragY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        subdeckDragY += dragAmount.y
                                        val step = when {
                                            subdeckDragY > 110f -> 1
                                            subdeckDragY < -110f -> -1
                                            else -> 0
                                        }
                                        val curIdx = localSubdecks.indexOfFirst { it.deck.id == sub.deck.id }
                                        if (curIdx >= 0 && step != 0) {
                                            val targetIdx = (curIdx + step).coerceIn(0, localSubdecks.lastIndex)
                                            if (targetIdx != curIdx) {
                                                val mutable = localSubdecks.toMutableList()
                                                val moved = mutable.removeAt(curIdx)
                                                mutable.add(targetIdx, moved)
                                                localSubdecks = mutable
                                                subdeckDragY = 0f
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        draggingSubdeckId = null
                                        subdeckDragY = 0f
                                        onReorderSubdecks(localSubdecks.map { it.deck.id })
                                    },
                                    onDragCancel = {
                                        draggingSubdeckId = null
                                        subdeckDragY = 0f
                                        localSubdecks = subdecks
                                    }
                                )
                            }
                    ) {
                        val isSubSelected = sub.deck.id in selectedSubdeckIds
                        val isSubBlocked = isMoveModeActive && sub.deck.id in blockedDeckIds
                        val deckMoveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                        DeckCard(
                            item = enrichedSub,
                            onOpenDeck = {
                                if (isSubdeckSelectionMode) {
                                    selectedSubdeckIds = if (isSubSelected) selectedSubdeckIds - sub.deck.id else selectedSubdeckIds + sub.deck.id
                                } else {
                                    onOpenSubdeck(sub.deck.id)
                                }
                            },
                            onStudyDeck = { onStudySubdeck(sub.deck.id) },
                            onToggleFavorite = { onToggleDeckFavorite(sub.deck.id, sub.deck.isFavorite) },
                            onEditDeck = if (isMoveModeActive) null else { { renamingDeckTarget = sub.deck.id to sub.deck.title } },
                            onMoveDeck = if (!isMoveModeActive) {
                                {
                                    if (deckMoveHandler != null) deckMoveHandler(setOf(sub.deck.id))
                                    else movingSubdeckId = sub.deck.id
                                }
                            } else null,
                            onDeleteDeck = if (isMoveModeActive) null else { { deletingDeckTarget = Triple(sub.deck.id, sub.deck.title, sub.subdeckCount > 0) } },
                            isSelectionMode = isSubdeckSelectionMode,
                            isSelected = isSubSelected,
                            isMoveBlocked = isSubBlocked,
                            onLongPress = if (isMoveModeActive) null else {
                                { selectedSubdeckIds = if (isSubSelected) selectedSubdeckIds - sub.deck.id else selectedSubdeckIds + sub.deck.id }
                            }
                        )
                    }
                }
            }

            if (!deck.isMainDeck) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Flashcards ($totalCardCount)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (totalCardCount > 0 || cards.isNotEmpty()) {
                                TextButton(onClick = {
                                    isSelectionMode = !isSelectionMode
                                    if (!isSelectionMode) selectedCardIds = emptySet()
                                }) {
                                    Text(if (isSelectionMode) "Done" else "Select")
                                }
                            }
                            TextButton(onClick = { showNewCardEditor = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Card")
                            }
                        }
                    }
                }

                if (isInitialLoadingCards && cards.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (cards.isEmpty()) {
                    item {
                        RushModernCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    "No flashcards in ${deck.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                } else {
                    if (isSelectionMode) {
                        item {
                            Surface(
                                tonalElevation = 2.dp,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    val targetTotal = maxOf(totalCardCount, cards.size)
                                    val allSel = selectedCardIds.size >= targetTotal && targetTotal > 0
                                    TextButton(onClick = {
                                        if (allSel) {
                                            selectedCardIds = emptySet()
                                        } else if (onLoadAllCardIds != null && totalCardCount > cards.size) {
                                            coroutineScope.launch {
                                                selectedCardIds = onLoadAllCardIds().toSet()
                                            }
                                        } else {
                                            selectedCardIds = cards.map { it.id }.toSet()
                                        }
                                    }) {
                                        Text(if (allSel) "Clear" else "Select All")
                                    }
                                    FilledTonalButton(
                                        onClick = { pendingBulkSwapIds = selectedCardIds.toList() },
                                        enabled = selectedCardIds.isNotEmpty()
                                    ) {
                                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Swap (${selectedCardIds.size})")
                                    }
                                }
                            }
                        }
                    }
                    items(cards, key = { it.id }) { card ->
                        val imgs = imagesByCard[card.id].orEmpty()
                        val frontFiles = remember(card.id, imgs) {
                            imgs.filter { it.side == CardSide.FRONT }.mapNotNull { imageFileProvider(it.fileName) }
                        }
                        val backFiles = remember(card.id, imgs) {
                            imgs.filter { it.side == CardSide.BACK }.mapNotNull { imageFileProvider(it.fileName) }
                        }
                        val isSelected = card.id in selectedCardIds

                        RushGlassSubSurface(
                            highlighted = isSelected,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    enabled = !isMoveModeActive,
                                    onClick = {
                                        if (isSelectionMode) {
                                            selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                        } else {
                                            editingCard = card
                                        }
                                    },
                                    onLongClick = if (isMoveModeActive) null else {
                                        {
                                            isSelectionMode = true
                                            selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                        }
                                    }
                                )
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isSelectionMode) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = {
                                                selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                            }
                                        )
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        DifficultyIndicatorBar(
                                            difficulty = card.cramDifficulty,
                                            interactive = false
                                        )
                                    }
                                }
                                FormattedCardText(
                                    text = card.front,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (frontFiles.isNotEmpty()) {
                                    LocalCardImageRow(files = frontFiles)
                                }
                                if (card.back.isNotBlank()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                    FormattedCardText(
                                        text = card.back,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (backFiles.isNotEmpty()) {
                                    LocalCardImageRow(files = backFiles)
                                }
                                if (card.notes.isNotBlank()) {
                                    Text(
                                        card.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "${card.status.name} • ${card.reviewCount} reviews",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row {
                                        IconButton(onClick = { editingCard = card }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { onDuplicateCard(card) }) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { onDeleteCard(card.id) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (hasMoreCards || isLoadingMoreCards) {
                        item(key = "load_more_cards_footer") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMoreCards) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                } else {
                                    OutlinedButton(
                                        onClick = onLoadMoreCards,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                                    ) {
                                        Text("Load More (${cards.size} / $totalCardCount)")
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    if (showNewCardEditor) {
        CardEditorDialog(
            existingCard = null,
            currentDeckId = deck.id,
            allDecks = allDecks,
            cardImages = emptyList(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { f, b, n, fUris, bUris, cType, manual, mcq ->
                onAddCardWithImages(f, b, n, fUris, bUris, cType, manual, mcq)
            },
            onAutoSaveExisting = { _, _, _, _, _, _, _, _, _ -> },
            onAttachImageToExisting = { _, _, _ -> },
            onRemoveExistingImage = {},
            onDismiss = { showNewCardEditor = false }
        )
    }

    if (showNewSubdeckDialog) {
        var subTitle by remember { mutableStateOf("") }
        var subDesc by remember { mutableStateOf("") }
        RushDialog(
            onDismissRequest = { showNewSubdeckDialog = false },
            title = { Text("New Subdeck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = subTitle,
                        onValueChange = { subTitle = it },
                        label = { Text("Deck Name") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = subDesc,
                        onValueChange = { subDesc = it },
                        label = { Text("Description (optional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateSubdeck(subTitle, subDesc)
                        showNewSubdeckDialog = false
                    },
                    enabled = subTitle.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewSubdeckDialog = false }) { Text("Cancel") }
            }
        )
    }

    editingCard?.let { card ->
        val liveCard = cards.firstOrNull { it.id == card.id } ?: card
        CardEditorDialog(
            existingCard = liveCard,
            currentDeckId = deck.id,
            allDecks = allDecks,
            cardImages = imagesByCard[liveCard.id].orEmpty(),
            imageFileProvider = imageFileProvider,
            onSaveNew = { _, _, _, _, _, _, _, _ -> },
            onAutoSaveExisting = onAutoSaveCard,
            onAttachImageToExisting = onAttachImageToCard,
            onRemoveExistingImage = onRemoveCardImage,
            onSwapExistingImages = { onSwapCardImages(liveCard.id) },
            onDismiss = { editingCard = null }
        )
    }

    renamingDeckTarget?.let { (targetId, initialTitle) ->
        var newTitle by remember(targetId) { mutableStateOf(initialTitle) }
        RushDialog(
            onDismissRequest = { renamingDeckTarget = null },
            title = { Text("Rename Deck") },
            text = { OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    onClick = { onRenameDeck(targetId, newTitle); renamingDeckTarget = null },
                    enabled = newTitle.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renamingDeckTarget = null }) { Text("Cancel") } }
        )
    }

    deletingDeckTarget?.let { (targetId, targetTitle, hasChildren) ->
        val message = if (hasChildren) {
            "Deleting '$targetTitle' will also move all nested subdecks and their flashcards to Trash."
        } else {
            "Move '$targetTitle' and its flashcards to Trash?"
        }
        RushDialog(
            onDismissRequest = { deletingDeckTarget = null },
            title = { Text("Delete Deck?") },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingDeckTarget = null
                        onDeleteDeck(targetId, targetId == deck.id)
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingDeckTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Search-based Move Deck Popup
    movingSubdeckId?.let { movingId ->
        val deckById = remember(allDeckEntities) { allDeckEntities.associateBy { it.id } }
        val indexedTargets = remember(movingId, allDeckEntities, deckById) {
            val childrenByParent = allDeckEntities.groupBy { it.parentDeckId }
            val blocked = DeckOrganizer.collectDescendantDeckIdsIndexed(movingId, childrenByParent)
            allDeckEntities.asSequence()
                .filter { candidate -> candidate.id !in blocked }
                .map { candidate ->
                    val path = DeckOrganizer.buildDeckPathLabel(candidate.id, allDeckEntities, deckById)
                    DeckDetailDestOption(candidate.id, path, path.lowercase())
                }
                .sortedBy { it.lowerPath }
                .toList()
        }
        var searchMove by remember(movingId) { mutableStateOf("") }
        var debouncedQuery by remember(movingId) { mutableStateOf("") }
        var selectedTargetId by remember(movingId) { mutableStateOf<String?>(null) }
        var hasSelected by remember(movingId) { mutableStateOf(false) }
        var filteredTargets by remember(indexedTargets) { mutableStateOf(indexedTargets) }

        LaunchedEffect(searchMove, indexedTargets) {
            val trimmed = searchMove.trim()
            if (trimmed.isEmpty()) {
                debouncedQuery = ""
                filteredTargets = indexedTargets
                return@LaunchedEffect
            }
            delay(320L)
            val q = trimmed.lowercase()
            val matches = withContext(Dispatchers.Default) {
                indexedTargets.filter { it.lowerPath.contains(q) }
            }
            debouncedQuery = q
            filteredTargets = matches
        }

        val selectedLabel = if (!hasSelected) {
            null
        } else if (selectedTargetId == null) {
            "Top-level (Home)"
        } else {
            deckById[selectedTargetId!!]?.let {
                DeckOrganizer.buildDeckPathLabel(selectedTargetId!!, allDeckEntities, deckById)
            }
        }

        RushDialog(
            onDismissRequest = { movingSubdeckId = null },
            title = { Text("Move Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchMove,
                        onValueChange = { searchMove = it },
                        label = { Text("Search Main Deck or Subdeck") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    selectedLabel?.let { lbl ->
                        Text(
                            "Destination: $lbl",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.heightIn(max = 260.dp)
                    ) {
                        if (debouncedQuery.isEmpty() || "top-level home".contains(debouncedQuery)) {
                            item(key = "__top_level_home__") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedTargetId = null; hasSelected = true }
                                        .padding(vertical = 4.dp)
                                ) {
                                    RadioButton(
                                        selected = hasSelected && selectedTargetId == null,
                                        onClick = { selectedTargetId = null; hasSelected = true }
                                    )
                                    Text("Top-level (Home)", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        items(filteredTargets, key = { it.id }) { target ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedTargetId = target.id; hasSelected = true }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = hasSelected && selectedTargetId == target.id,
                                    onClick = { selectedTargetId = target.id; hasSelected = true }
                                )
                                Text(target.path, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = hasSelected,
                    onClick = {
                        onMoveSubdeck(movingId, selectedTargetId)
                        movingSubdeckId = null
                    }
                ) { Text("Move") }
            },
            dismissButton = {
                TextButton(onClick = { movingSubdeckId = null }) { Text("Cancel") }
            }
        )
    }

    if (showBulkSubdeckMoveDialog && selectedSubdeckIds.isNotEmpty()) {
        val snapshotSubdeckIds = remember(showBulkSubdeckMoveDialog) { selectedSubdeckIds.toList() }
        val indexedTargets = remember(snapshotSubdeckIds, allDeckEntities) {
            val byId = allDeckEntities.associateBy { it.id }
            val childrenByParent = allDeckEntities.groupBy { it.parentDeckId }
            val blocked = HashSet<String>()
            snapshotSubdeckIds.forEach { selId ->
                blocked.addAll(DeckOrganizer.collectDescendantDeckIdsIndexed(selId, childrenByParent))
            }
            allDeckEntities.asSequence()
                .filter { candidate -> candidate.id !in blocked }
                .map { candidate ->
                    val path = DeckOrganizer.buildDeckPathLabel(candidate.id, allDeckEntities, byId)
                    DeckDetailDestOption(candidate.id, path, path.lowercase())
                }
                .sortedBy { it.lowerPath }
                .toList()
        }
        var searchBulkMove by remember { mutableStateOf("") }
        var debouncedQuery by remember { mutableStateOf("") }
        var targetParentId by remember { mutableStateOf<String?>(null) }
        var hasPickedTarget by remember { mutableStateOf(false) }
        var filteredTargets by remember(indexedTargets) { mutableStateOf(indexedTargets) }

        LaunchedEffect(searchBulkMove, indexedTargets) {
            val trimmed = searchBulkMove.trim()
            if (trimmed.isEmpty()) {
                debouncedQuery = ""
                filteredTargets = indexedTargets
                return@LaunchedEffect
            }
            delay(320L)
            val q = trimmed.lowercase()
            val matches = withContext(Dispatchers.Default) {
                indexedTargets.filter { it.lowerPath.contains(q) }
            }
            debouncedQuery = q
            filteredTargets = matches
        }

        RushDialog(
            onDismissRequest = { showBulkSubdeckMoveDialog = false },
            title = { Text("Move ${snapshotSubdeckIds.size} Deck(s)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchBulkMove,
                        onValueChange = { searchBulkMove = it },
                        label = { Text("Search Main Deck or Subdeck") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.heightIn(max = 260.dp)
                    ) {
                        if (debouncedQuery.isEmpty() || "top-level home".contains(debouncedQuery)) {
                            item(key = "__top_level_home__") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { targetParentId = null; hasPickedTarget = true }
                                        .padding(vertical = 4.dp)
                                ) {
                                    RadioButton(
                                        selected = hasPickedTarget && targetParentId == null,
                                        onClick = { targetParentId = null; hasPickedTarget = true }
                                    )
                                    Text("Top-level (Home)", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        items(filteredTargets, key = { it.id }) { candidate ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { targetParentId = candidate.id; hasPickedTarget = true }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = hasPickedTarget && targetParentId == candidate.id,
                                    onClick = { targetParentId = candidate.id; hasPickedTarget = true }
                                )
                                Text(candidate.path, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = hasPickedTarget,
                    onClick = {
                        onMoveDecksBatch(snapshotSubdeckIds, targetParentId)
                        showBulkSubdeckMoveDialog = false
                        selectedSubdeckIds = emptySet()
                    }
                ) { Text("Move") }
            },
            dismissButton = {
                TextButton(onClick = { showBulkSubdeckMoveDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBulkSubdeckDeleteDialog && selectedSubdeckIds.isNotEmpty()) {
        RushDialog(
            onDismissRequest = { showBulkSubdeckDeleteDialog = false },
            title = { Text("Delete ${selectedSubdeckIds.size} Subdeck(s)?") },
            text = {
                Text("Selected subdecks, nested subdecks, and their flashcards will be moved to Trash. You can restore them from Trash.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDecksBatch(selectedSubdeckIds.toList())
                        showBulkSubdeckDeleteDialog = false
                        selectedSubdeckIds = emptySet()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkSubdeckDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBulkCardMoveDialog && selectedCardIds.isNotEmpty()) {
        val snapshotCardIds = remember(showBulkCardMoveDialog) { selectedCardIds.toList() }
        val indexedDestOptions = remember(allDeckEntities, deck.id) {
            val byId = allDeckEntities.associateBy { it.id }
            allDeckEntities.asSequence()
                .filter { it.id != deck.id }
                .map { candidate ->
                    val path = DeckOrganizer.buildDeckPathLabel(candidate.id, allDeckEntities, byId)
                    DeckDetailDestOption(candidate.id, path, path.lowercase())
                }
                .sortedBy { it.lowerPath }
                .toList()
        }
        var searchCardDest by remember { mutableStateOf("") }
        var targetDeckId by remember { mutableStateOf<String?>(null) }
        var filteredDestOptions by remember(indexedDestOptions) { mutableStateOf(indexedDestOptions) }

        LaunchedEffect(searchCardDest, indexedDestOptions) {
            val trimmed = searchCardDest.trim()
            if (trimmed.isEmpty()) {
                filteredDestOptions = indexedDestOptions
                return@LaunchedEffect
            }
            delay(320L)
            val q = trimmed.lowercase()
            filteredDestOptions = withContext(Dispatchers.Default) {
                indexedDestOptions.filter { it.lowerPath.contains(q) }
            }
        }

        RushDialog(
            onDismissRequest = { showBulkCardMoveDialog = false },
            title = { Text("Move ${snapshotCardIds.size} Flashcard(s)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchCardDest,
                        onValueChange = { searchCardDest = it },
                        label = { Text("Search destination deck or subdeck") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.heightIn(max = 260.dp)
                    ) {
                        items(filteredDestOptions, key = { it.id }) { candidate ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { targetDeckId = candidate.id }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = targetDeckId == candidate.id,
                                    onClick = { targetDeckId = candidate.id }
                                )
                                Text(candidate.path, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = targetDeckId != null,
                    onClick = {
                        targetDeckId?.let { dest ->
                            onMoveCardsBatch(snapshotCardIds, dest)
                        }
                        showBulkCardMoveDialog = false
                        selectedCardIds = emptySet()
                        isSelectionMode = false
                    }
                ) { Text("Move") }
            },
            dismissButton = {
                TextButton(onClick = { showBulkCardMoveDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBulkCardDeleteDialog && selectedCardIds.isNotEmpty()) {
        RushDialog(
            onDismissRequest = { showBulkCardDeleteDialog = false },
            title = { Text("Delete ${selectedCardIds.size} Flashcard(s)?") },
            text = {
                Text("Selected flashcards and their review history will be moved to Trash. You can restore them from Trash.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCardsBatch(selectedCardIds.toList())
                        showBulkCardDeleteDialog = false
                        selectedCardIds = emptySet()
                        isSelectionMode = false
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkCardDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Hierarchical Categorize Popup (Program -> Course/Subject -> Topic)
    if (showCategoryDialog) {
        var catSearch by remember { mutableStateOf("") }
        var activeTier by remember { mutableStateOf(CategoryLevel.PROGRAM) }
        var selectedProgramId by remember(deck.id, deck.programCategoryId) { mutableStateOf(deck.programCategoryId) }
        var selectedCourseId by remember(deck.id, deck.courseCategoryId) { mutableStateOf(deck.courseCategoryId) }
        var selectedTopicId by remember(deck.id, deck.topicCategoryId) {
            mutableStateOf(
                deck.topicCategoryId ?: deck.categoryId?.takeIf { cid ->
                    cid != deck.programCategoryId && cid != deck.courseCategoryId
                }
            )
        }
        val q = catSearch.trim()
        val expectedParentId = when (activeTier) {
            CategoryLevel.PROGRAM -> null
            CategoryLevel.COURSE -> selectedProgramId
            CategoryLevel.TOPIC -> selectedCourseId
            CategoryLevel.GENERAL -> null
        }
        val tierCategories = remember(categories, activeTier, selectedProgramId, selectedCourseId, q) {
            val byTier = when (activeTier) {
                CategoryLevel.PROGRAM -> categories.filter { it.level == CategoryLevel.PROGRAM }
                CategoryLevel.COURSE -> categories.filter {
                    it.level == CategoryLevel.COURSE &&
                        (selectedProgramId == null || it.parentCategoryId == null || it.parentCategoryId == selectedProgramId)
                }
                CategoryLevel.TOPIC -> categories.filter {
                    (it.level == CategoryLevel.TOPIC || it.level == CategoryLevel.GENERAL) &&
                        (selectedCourseId == null || it.parentCategoryId == null || it.parentCategoryId == selectedCourseId)
                }
                CategoryLevel.GENERAL -> categories.filter { it.level == CategoryLevel.GENERAL }
            }
            if (q.isBlank()) byTier else byTier.filter { it.name.contains(q, ignoreCase = true) }
        }
        val exactMatch = categories.any {
            it.level == activeTier &&
                it.parentCategoryId == expectedParentId &&
                it.name.trim().equals(q, ignoreCase = true)
        }
        val currentSelectionId = when (activeTier) {
            CategoryLevel.PROGRAM -> selectedProgramId
            CategoryLevel.COURSE -> selectedCourseId
            CategoryLevel.TOPIC -> selectedTopicId
            CategoryLevel.GENERAL -> selectedTopicId
        }
        val summaryPath = listOfNotNull(
            selectedProgramId?.let { "Program: ${categoriesById[it]?.name ?: "?"}" },
            selectedCourseId?.let { "Course: ${categoriesById[it]?.name ?: "?"}" },
            selectedTopicId?.let { "Topic: ${categoriesById[it]?.name ?: "?"}" }
        ).joinToString(" › ").ifBlank { "No categorization selected" }

        RushDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Categorize Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = summaryPath,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            CategoryLevel.PROGRAM to "Program",
                            CategoryLevel.COURSE to "Course",
                            CategoryLevel.TOPIC to "Topic"
                        ).forEach { (lvl, label) ->
                            FilterChip(
                                selected = activeTier == lvl,
                                onClick = { activeTier = lvl },
                                label = { Text(label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = catSearch,
                        onValueChange = { catSearch = it },
                        label = {
                            Text(
                                when (activeTier) {
                                    CategoryLevel.PROGRAM -> "Search or add Program"
                                    CategoryLevel.COURSE -> "Search or add Course / Subject"
                                    CategoryLevel.TOPIC, CategoryLevel.GENERAL -> "Search or add Topic"
                                }
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (q.isNotBlank() && !exactMatch) {
                        TextButton(
                            onClick = {
                                if (onCreateCategoryWithLevel != null) {
                                    onCreateCategoryWithLevel(q, expectedParentId, activeTier)
                                } else {
                                    onCreateCategory(q)
                                }
                                catSearch = ""
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Create \"$q\"")
                        }
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    when (activeTier) {
                                        CategoryLevel.PROGRAM -> {
                                            selectedProgramId = null
                                        }
                                        CategoryLevel.COURSE -> {
                                            selectedCourseId = null
                                        }
                                        CategoryLevel.TOPIC, CategoryLevel.GENERAL -> {
                                            selectedTopicId = null
                                        }
                                    }
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = currentSelectionId == null,
                                onClick = {
                                    when (activeTier) {
                                        CategoryLevel.PROGRAM -> selectedProgramId = null
                                        CategoryLevel.COURSE -> selectedCourseId = null
                                        CategoryLevel.TOPIC, CategoryLevel.GENERAL -> selectedTopicId = null
                                    }
                                }
                            )
                            Text("None for ${activeTier.name.lowercase().replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.bodyMedium)
                        }
                        tierCategories.forEach { cat ->
                            val parentLabel = cat.parentCategoryId?.let { categoriesById[it]?.name }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        when (activeTier) {
                                            CategoryLevel.PROGRAM -> {
                                                selectedProgramId = cat.id
                                                val courseParent = selectedCourseId?.let { categoriesById[it]?.parentCategoryId }
                                                if (courseParent != null && courseParent != cat.id) {
                                                    selectedCourseId = null
                                                    selectedTopicId = null
                                                }
                                            }
                                            CategoryLevel.COURSE -> {
                                                selectedCourseId = cat.id
                                                if (selectedProgramId == null && cat.parentCategoryId != null) {
                                                    selectedProgramId = cat.parentCategoryId
                                                }
                                                val topicParent = selectedTopicId?.let { categoriesById[it]?.parentCategoryId }
                                                if (topicParent != null && topicParent != cat.id) {
                                                    selectedTopicId = null
                                                }
                                            }
                                            CategoryLevel.TOPIC, CategoryLevel.GENERAL -> {
                                                selectedTopicId = cat.id
                                                if (selectedCourseId == null && cat.parentCategoryId != null) {
                                                    selectedCourseId = cat.parentCategoryId
                                                    val courseParent = categoriesById[cat.parentCategoryId]?.parentCategoryId
                                                    if (selectedProgramId == null && courseParent != null) {
                                                        selectedProgramId = courseParent
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = currentSelectionId == cat.id,
                                    onClick = {
                                        when (activeTier) {
                                            CategoryLevel.PROGRAM -> {
                                                selectedProgramId = cat.id
                                                val courseParent = selectedCourseId?.let { categoriesById[it]?.parentCategoryId }
                                                if (courseParent != null && courseParent != cat.id) {
                                                    selectedCourseId = null
                                                    selectedTopicId = null
                                                }
                                            }
                                            CategoryLevel.COURSE -> {
                                                selectedCourseId = cat.id
                                                if (selectedProgramId == null && cat.parentCategoryId != null) {
                                                    selectedProgramId = cat.parentCategoryId
                                                }
                                                val topicParent = selectedTopicId?.let { categoriesById[it]?.parentCategoryId }
                                                if (topicParent != null && topicParent != cat.id) {
                                                    selectedTopicId = null
                                                }
                                            }
                                            CategoryLevel.TOPIC, CategoryLevel.GENERAL -> {
                                                selectedTopicId = cat.id
                                                if (selectedCourseId == null && cat.parentCategoryId != null) {
                                                    selectedCourseId = cat.parentCategoryId
                                                    val courseParent = categoriesById[cat.parentCategoryId]?.parentCategoryId
                                                    if (selectedProgramId == null && courseParent != null) {
                                                        selectedProgramId = courseParent
                                                    }
                                                }
                                            }
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cat.name, style = MaterialTheme.typography.bodyMedium)
                                    if (!parentLabel.isNullOrBlank()) {
                                        Text(
                                            text = "Under $parentLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (onAssignCategorization != null) {
                            onAssignCategorization(selectedProgramId, selectedCourseId, selectedTopicId)
                        } else {
                            onAssignCategory(selectedTopicId ?: selectedCourseId ?: selectedProgramId)
                        }
                        showCategoryDialog = false
                    }
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showCategoryDialog = false }) { Text("Cancel") }
            }
        )
    }

    pendingArchiveExport?.let { (exportFormat, fileName) ->
        var includeProgress by remember { mutableStateOf(true) }
        val isRush = exportFormat == ExportFormat.RUSH
        RushDialog(
            onDismissRequest = { pendingArchiveExport = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isRush) RushFileIconBadge(size = 30.dp) else RushApkgIconBadge(size = 30.dp)
                    Text(if (isRush) "RUSH Export Options" else "APKG Export Options")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = true }
                    ) {
                        RadioButton(selected = includeProgress, onClick = { includeProgress = true })
                        Column {
                            Text("Export with Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Includes FSRS scheduling, Cram progress, review history, media, cloze/MCQ cards, RUSH categorization, and deck notes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = false }
                    ) {
                        RadioButton(selected = !includeProgress, onClick = { includeProgress = false })
                        Column {
                            Text("Export without Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Exports flashcard content, formatting, media, cloze cards, RUSH categorization, and deck notes without review history.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        "Selected: ${if (includeProgress) "With Progress" else "Without Progress"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingArchiveExport = null
                        onExportDeckFormat(exportFormat, fileName, includeProgress)
                    }
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pendingArchiveExport = null }) { Text("Cancel") }
            }
        )
    }

    pendingBulkSwapIds?.let { targetIds ->
        RushDialog(
            onDismissRequest = { pendingBulkSwapIds = null },
            title = { Text("Swap Front & Back?") },
            text = {
                Text(
                    "Swap front and back text (and attached images) for ${targetIds.size} selected flashcard(s)? " +
                        "Card IDs, FSRS scheduling, Cram progress, and review history will be preserved."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onBulkSwapCards(targetIds)
                        pendingBulkSwapIds = null
                        selectedCardIds = emptySet()
                        isSelectionMode = false
                    }
                ) { Text("Swap") }
            },
            dismissButton = {
                TextButton(onClick = { pendingBulkSwapIds = null }) { Text("Cancel") }
            }
        )
    }

    pendingCramRecovery?.let { (recoveryFilters, recoveryCardFilter, unfinishedSession) ->
        val modeLabel = if (recoveryCardFilter == StudyCardFilter.MCQ) "Multiple Choice Cram" else "Flashcards Cram"
        RushDialog(
            onDismissRequest = { pendingCramRecovery = null },
            title = { Text("Unfinished $modeLabel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You have an in-progress $modeLabel session saved for this deck.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Progress: Question ${(unfinishedSession.currentIndex + 1).coerceAtLeast(1)} of ${unfinishedSession.totalQuestions.coerceAtLeast(1)} • " +
                            "Evaluated: ${unfinishedSession.evaluatedCount} • Score: ${unfinishedSession.scoreOutOf100}/100",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingCramRecovery = null
                        onStudyCramWithReset(recoveryFilters, recoveryCardFilter, false)
                    }
                ) { Text("CONTINUE") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        pendingCramRecovery = null
                        onStudyCramWithReset(recoveryFilters, recoveryCardFilter, true)
                    }
                ) { Text("RESET") }
            }
        )
    }

    if (showTreeSwapConfirm) {
        val scopeLabel = if (deck.isMainDeck) "Main Deck '${deck.title}' and all its subdecks" else "Subdeck '${deck.title}'"
        RushDialog(
            onDismissRequest = { showTreeSwapConfirm = false },
            title = { Text("Swap All Front & Back?") },
            text = {
                Text(
                    "Swap front and back text (and attached images) for all ${modeStats.totalCards} flashcard(s) in $scopeLabel? " +
                        "Card IDs, FSRS scheduling, Cram progress, and review history will be preserved."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onBulkSwapDeckTree(deck.id)
                        showTreeSwapConfirm = false
                    }
                ) { Text("Swap All") }
            },
            dismissButton = {
                TextButton(onClick = { showTreeSwapConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StudyFormatSelector(
    modeStats: com.rush.flashcards.domain.DeckModeStats,
    selectedFormat: StudyCardFilter,
    onSelectFormat: (StudyCardFilter) -> Unit
) {
    val tokens = LocalRushThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Choose Study Format",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val flashcardsSelected = selectedFormat == StudyCardFilter.FLASHCARDS
            val mcqSelected = selectedFormat == StudyCardFilter.MCQ

            RushGlassSubSurface(
                highlighted = flashcardsSelected,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelectFormat(StudyCardFilter.FLASHCARDS) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    val tint = when {
                        flashcardsSelected && tokens.isDark -> Color.White
                        flashcardsSelected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Icon(
                        imageVector = RushIcons.Flashcards,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Flashcards",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                flashcardsSelected && tokens.isDark -> Color.White
                                flashcardsSelected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = "${modeStats.flashcardCount} cards",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            RushGlassSubSurface(
                highlighted = mcqSelected,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelectFormat(StudyCardFilter.MCQ) }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    val tint = when {
                        mcqSelected && tokens.isDark -> Color.White
                        mcqSelected -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Icon(
                        imageVector = RushIcons.MultipleChoice,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Multiple Choice",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                mcqSelected && tokens.isDark -> Color.White
                                mcqSelected -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = "${modeStats.mcqCount} cards",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudyCategoryPill(label: String, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(color)
            .border(BorderStroke(0.75.dp, Color.White.copy(alpha = 0.25f)), shape)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun CramCategoryButton(
    label: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        modifier = modifier.heightIn(min = 42.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun CramSelectableOption(
    label: String,
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalRushThemeTokens.current
    val resolvedAccent = if (tokens.isDark) {
        when (color) {
            CramColors.Easy -> Color(0xFF66E2A0)
            CramColors.Moderate -> Color(0xFFF6CE5B)
            CramColors.Difficult -> Color(0xFFFF8589)
            else -> color
        }
    } else {
        color
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = when {
            !enabled && tokens.isGlossy && tokens.isDark -> Color(0x10FFFFFF)
            !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            selected -> color.copy(alpha = if (tokens.isDark) 0.30f else 0.24f)
            tokens.isGlossy && tokens.isDark -> Color(0x18FFFFFF)
            else -> color.copy(alpha = 0.10f)
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = when {
                !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                selected -> resolvedAccent
                else -> resolvedAccent.copy(alpha = 0.45f)
            }
        ),
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (enabled) resolvedAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

private data class DeckDetailDestOption(val id: String, val path: String, val lowerPath: String)
