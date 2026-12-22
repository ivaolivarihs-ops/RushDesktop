package com.rush.flashcards.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.domain.HomeDiagnosticState
import com.rush.flashcards.ui.components.MainDeckGridTile
import com.rush.flashcards.ui.components.RushAdaptiveButtonRow
import com.rush.flashcards.ui.components.RushDialog
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.components.StudyHeatmap
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import java.time.LocalDate

@Composable
fun HomeScreen(
    topLevelDecks: List<DeckWithStats>,
    favoriteDecks: List<DeckWithStats>,
    heatmapCounts: Map<LocalDate, Int>,
    totalCardsCount: Int,
    onOpenDeck: (String) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    onRenameDeck: (String, String) -> Unit,
    onDeleteDeck: (String) -> Unit,
    onNavigateFavorites: () -> Unit,
    onNavigateStats: () -> Unit = {},
    onNavigateImport: () -> Unit,
    onNavigateCreate: () -> Unit,
    onNavigateExport: () -> Unit,
    onReorderDecks: (List<String>) -> Unit = {},
    allDecks: List<DeckWithStats> = topLevelDecks,
    onMoveDecks: (List<String>, String?) -> Unit = { _, _ -> },
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null,
    onOpenMoveDecksPicker: ((Set<String>) -> Unit)? = null,
    onDeleteDecksBatch: (List<String>) -> Unit = {},
    diagnosticState: HomeDiagnosticState = HomeDiagnosticState(),
    onOpenDiagnostic: () -> Unit = {}
) {
    var editingDeck by remember { mutableStateOf<DeckWithStats?>(null) }
    var deletingDeck by remember { mutableStateOf<DeckWithStats?>(null) }
    var selectedDeckIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(isMoveModeActive) {
        if (isMoveModeActive) selectedDeckIds = emptySet()
    }
    val isDeckSelectionMode = !isMoveModeActive && selectedDeckIds.isNotEmpty()
    var showBulkMoveDialog by remember { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }

    var localOrderedDecks by remember(topLevelDecks) { mutableStateOf(topLevelDecks) }
    var draggingDeckId by remember { mutableStateOf<String?>(null) }
    var isActuallyDragging by remember { mutableStateOf(false) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val gridRows = remember(localOrderedDecks) { localOrderedDecks.chunked(2) }

    val themeTokens = LocalRushThemeTokens.current

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
        item {
            StudyHeatmap(
                dailyCounts = heatmapCounts,
                totalCardsInCollection = totalCardsCount,
                onTitleClick = onNavigateStats,
                titleModifier = Modifier.guideTarget(GuideTargets.HOME_HEATMAP)
            )
        }

        item {
            SmartWeeklyDiagnosticCard(
                state = diagnosticState,
                onClick = onOpenDiagnostic,
                modifier = Modifier.guideTarget(GuideTargets.HOME_DIAGNOSTIC_CARD)
            )
        }

        if (favoriteDecks.isNotEmpty()) {
            item {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Text(
                                    "Favorites",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = onNavigateFavorites) {
                                Text("View All")
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            favoriteDecks.forEach { fav ->
                                ElevatedSuggestionChip(
                                    onClick = { onOpenDeck(fav.deck.id) },
                                    colors = SuggestionChipDefaults.elevatedSuggestionChipColors(
                                        containerColor = if (themeTokens.isGlossy && themeTokens.isDark) {
                                            Color(0x28FFFFFF)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                        iconContentColor = MaterialTheme.colorScheme.primary
                                    ),
                                    icon = {
                                        Icon(
                                            if (fav.deck.isMainDeck) Icons.Rounded.Folder else Icons.Rounded.Star,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        val suffix = if (fav.deck.isMainDeck) "${fav.subdeckCount} subdecks" else "${fav.totalCards} cards"
                                        Text("${fav.deck.title} ($suffix)")
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            val actionShape = RoundedCornerShape(14.dp)
            RushAdaptiveButtonRow(
                stackThresholdDp = 330.dp,
                stackFontScaleThreshold = 1.35f,
                spacing = 10.dp,
                horizontalContent = {
                    Button(
                        onClick = onNavigateImport,
                        shape = actionShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .guideTarget(GuideTargets.HOME_IMPORT_BTN)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import")
                    }
                    FilledTonalButton(
                        onClick = onNavigateCreate,
                        shape = actionShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .guideTarget(GuideTargets.HOME_CREATE_BTN)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Create")
                    }
                    OutlinedButton(
                        onClick = onNavigateExport,
                        shape = actionShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .guideTarget(GuideTargets.HOME_EXPORT_BTN)
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export")
                    }
                },
                verticalContent = {
                    Button(
                        onClick = onNavigateImport,
                        shape = actionShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .guideTarget(GuideTargets.HOME_IMPORT_BTN)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import")
                    }
                    FilledTonalButton(
                        onClick = onNavigateCreate,
                        shape = actionShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .guideTarget(GuideTargets.HOME_CREATE_BTN)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create")
                    }
                    OutlinedButton(
                        onClick = onNavigateExport,
                        shape = actionShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .guideTarget(GuideTargets.HOME_EXPORT_BTN)
                    ) {
                        Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export")
                    }
                }
            )
        }

        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Decks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        if (topLevelDecks.isEmpty()) {
            item {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            "No decks yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        } else {
            items(count = gridRows.size, key = { rowIdx -> gridRows[rowIdx].joinToString("_") { it.deck.id } }) { rowIdx ->
                val rowItems = gridRows[rowIdx]
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowItems.forEach { item ->
                        val isDragging = draggingDeckId == item.deck.id && isActuallyDragging
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffsetX
                                        translationY = dragOffsetY
                                        scaleX = 1.03f
                                        scaleY = 1.03f
                                    }
                                }
                                .then(
                                    if (isDragging) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
                                    } else Modifier
                                )
                                .pointerInput(item.deck.id, localOrderedDecks.size, isDeckSelectionMode, isMoveModeActive) {
                                    if (isDeckSelectionMode || isMoveModeActive) return@pointerInput
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingDeckId = item.deck.id
                                            isActuallyDragging = false
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetX += dragAmount.x
                                            dragOffsetY += dragAmount.y
                                            if (!isActuallyDragging && (kotlin.math.abs(dragOffsetX) > 22f || kotlin.math.abs(dragOffsetY) > 22f)) {
                                                isActuallyDragging = true
                                            }
                                            if (!isActuallyDragging) return@detectDragGesturesAfterLongPress
                                            val colShift = when {
                                                dragOffsetX > 140f -> 1
                                                dragOffsetX < -140f -> -1
                                                else -> 0
                                            }
                                            val rowShift = when {
                                                dragOffsetY > 120f -> 1
                                                dragOffsetY < -120f -> -1
                                                else -> 0
                                            }
                                            val currentIdx = localOrderedDecks.indexOfFirst { it.deck.id == item.deck.id }
                                            if (currentIdx >= 0 && (colShift != 0 || rowShift != 0)) {
                                                val targetIdx = (currentIdx + colShift + rowShift * 2)
                                                    .coerceIn(0, localOrderedDecks.lastIndex)
                                                if (targetIdx != currentIdx) {
                                                    val mutable = localOrderedDecks.toMutableList()
                                                    val moved = mutable.removeAt(currentIdx)
                                                    mutable.add(targetIdx, moved)
                                                    localOrderedDecks = mutable
                                                    dragOffsetX = 0f
                                                    dragOffsetY = 0f
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            val moved = isActuallyDragging
                                            draggingDeckId = null
                                            isActuallyDragging = false
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                            if (moved) {
                                                onReorderDecks(localOrderedDecks.map { it.deck.id })
                                            }
                                        },
                                        onDragCancel = {
                                            draggingDeckId = null
                                            isActuallyDragging = false
                                            dragOffsetX = 0f
                                            dragOffsetY = 0f
                                            localOrderedDecks = topLevelDecks
                                        }
                                    )
                                }
                        ) {
                            val isSelected = item.deck.id in selectedDeckIds
                            val isMoveBlocked = isMoveModeActive && item.deck.id in blockedDeckIds
                            val moveHandler = onStartMoveDecks ?: onOpenMoveDecksPicker
                            MainDeckGridTile(
                                item = item,
                                onOpenDeck = {
                                    if (isDeckSelectionMode) {
                                        selectedDeckIds = if (isSelected) selectedDeckIds - item.deck.id else selectedDeckIds + item.deck.id
                                    } else {
                                        onOpenDeck(item.deck.id)
                                    }
                                },
                                onToggleFavorite = { onToggleDeckFavorite(item.deck.id, item.deck.isFavorite) },
                                onEditDeck = if (isMoveModeActive) null else { { editingDeck = item } },
                                onMoveDeck = if (!isMoveModeActive && moveHandler != null) { { moveHandler(setOf(item.deck.id)) } } else null,
                                onDeleteDeck = if (isMoveModeActive) null else { { deletingDeck = item } },
                                isSelectionMode = isDeckSelectionMode,
                                isSelected = isSelected,
                                isMoveBlocked = isMoveBlocked,
                                onLongPress = if (isMoveModeActive) null else {
                                    { selectedDeckIds = if (isSelected) selectedDeckIds - item.deck.id else selectedDeckIds + item.deck.id }
                                },
                                modifier = if (rowIdx == 0 && item.deck.id == rowItems.first().deck.id) {
                                    Modifier.fillMaxWidth().guideTarget(GuideTargets.HOME_DECKS_GRID)
                                } else {
                                    Modifier.fillMaxWidth()
                                }
                            )
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        }

        // Overlay selection bar so entering/exiting selection mode never shifts any deck vertically.
        if (isDeckSelectionMode) {
            Surface(
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedDeckIds = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancel Selection")
                        }
                        Text(
                            "${selectedDeckIds.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            val chosen = selectedDeckIds
                            selectedDeckIds = emptySet()
                            val handler = onStartMoveDecks ?: onOpenMoveDecksPicker
                            if (handler != null) handler(chosen) else showBulkMoveDialog = true
                        }) {
                            Icon(Icons.Rounded.DriveFileMove, contentDescription = "Move Selected")
                        }
                        IconButton(onClick = { showBulkDeleteDialog = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    editingDeck?.let { target ->
        var newTitle by remember(target.deck.id) { mutableStateOf(target.deck.title) }
        RushDialog(
            onDismissRequest = { editingDeck = null },
            title = { Text("Edit Deck") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Deck Title") },
                        singleLine = true
                    )
                    TextButton(onClick = {
                        editingDeck = null
                        onOpenDeck(target.deck.id)
                    }) {
                        Text(if (target.deck.isMainDeck) "Manage Subdecks" else "Manage Flashcards")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDeck(target.deck.id, newTitle)
                        editingDeck = null
                    },
                    enabled = newTitle.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingDeck = null }) { Text("Cancel") }
            }
        )
    }

    deletingDeck?.let { target ->
        val warning = if (target.deck.isMainDeck) {
            "Deleting main deck '${target.deck.title}' will also move its ${target.subdeckCount} subdeck(s) and ${target.totalCards} flashcard(s) to Trash."
        } else {
            "Move '${target.deck.title}' and its ${target.totalCards} flashcard(s) to Trash?"
        }
        RushDialog(
            onDismissRequest = { deletingDeck = null },
            title = { Text("Delete Deck?") },
            text = { Text(warning) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDeck(target.deck.id)
                        deletingDeck = null
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingDeck = null }) { Text("Cancel") }
            }
        )
    }

    if (showBulkMoveDialog && selectedDeckIds.isNotEmpty()) {
        val snapshotSelectedIds = remember(showBulkMoveDialog) { selectedDeckIds.toList() }
        val allEntities = remember(allDecks, topLevelDecks) {
            (if (allDecks.isNotEmpty()) allDecks else topLevelDecks).map { it.deck }.distinctBy { it.id }
        }
        val indexedDestinations = remember(snapshotSelectedIds, allEntities) {
            val byId = allEntities.associateBy { it.id }
            val childrenByParent = allEntities.groupBy { it.parentDeckId }
            val blockedDescendants = HashSet<String>()
            snapshotSelectedIds.forEach { selId ->
                blockedDescendants.addAll(DeckOrganizer.collectDescendantDeckIdsIndexed(selId, childrenByParent))
            }
            allEntities.asSequence()
                .filter { candidate -> candidate.id !in blockedDescendants }
                .map { candidate ->
                    val path = DeckOrganizer.buildDeckPathLabel(candidate.id, allEntities, byId)
                    DestinationDeckOption(
                        id = candidate.id,
                        path = path,
                        lowerPath = path.lowercase()
                    )
                }
                .sortedBy { it.lowerPath }
                .toList()
        }
        var searchQuery by remember { mutableStateOf("") }
        var debouncedQuery by remember { mutableStateOf("") }
        var targetParentId by remember { mutableStateOf<String?>(null) }
        var hasPickedTarget by remember { mutableStateOf(false) }
        var filteredDestinations by remember(indexedDestinations) {
            mutableStateOf(indexedDestinations)
        }

        LaunchedEffect(searchQuery, indexedDestinations) {
            val trimmed = searchQuery.trim()
            if (trimmed.isEmpty()) {
                debouncedQuery = ""
                filteredDestinations = indexedDestinations
                return@LaunchedEffect
            }
            delay(320L)
            val q = trimmed.lowercase()
            val matches = withContext(Dispatchers.Default) {
                indexedDestinations.filter { it.lowerPath.contains(q) }
            }
            debouncedQuery = q
            filteredDestinations = matches
        }

        RushDialog(
            onDismissRequest = { showBulkMoveDialog = false },
            title = { Text("Move ${snapshotSelectedIds.size} Deck(s)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Search destination deck") },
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
                        items(filteredDestinations, key = { it.id }) { option ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { targetParentId = option.id; hasPickedTarget = true }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = hasPickedTarget && targetParentId == option.id,
                                    onClick = { targetParentId = option.id; hasPickedTarget = true }
                                )
                                Text(option.path, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = hasPickedTarget,
                    onClick = {
                        onMoveDecks(snapshotSelectedIds, targetParentId)
                        showBulkMoveDialog = false
                        selectedDeckIds = emptySet()
                    }
                ) { Text("Move") }
            },
            dismissButton = {
                TextButton(onClick = { showBulkMoveDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showBulkDeleteDialog && selectedDeckIds.isNotEmpty()) {
        RushDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Delete ${selectedDeckIds.size} Deck(s)?") },
            text = {
                Text("Selected decks, their subdecks, and their flashcards will be moved to Trash. You can undo or restore them from Trash.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDecksBatch(selectedDeckIds.toList())
                        showBulkDeleteDialog = false
                        selectedDeckIds = emptySet()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteDialog = false }) { Text("Cancel") }
            }
        )
    }
}

private data class DestinationDeckOption(val id: String, val path: String, val lowerPath: String)

private val DiagnosticDueBorderRed = Color(0xFFE53935)

@Composable
private fun SmartWeeklyDiagnosticCard(
    state: HomeDiagnosticState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(18.dp)
    val dueGlowModifier = if (state.highlightRedBorder) {
        modifier
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = cardShape,
                ambientColor = DiagnosticDueBorderRed,
                spotColor = DiagnosticDueBorderRed
            )
            .border(
                width = 1.75.dp,
                color = DiagnosticDueBorderRed,
                shape = cardShape
            )
    } else {
        modifier.fillMaxWidth()
    }

    RushModernCard(
        shape = cardShape,
        modifier = dueGlowModifier
            .clip(cardShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Assessment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Smart Weekly Diagnostic Assessment",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "Discover your weak areas and track your learning progress.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                ) {
                    Text(
                        text = state.statusBadgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = state.actionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
