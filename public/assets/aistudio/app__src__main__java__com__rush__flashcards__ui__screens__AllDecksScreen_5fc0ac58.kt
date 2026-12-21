package com.rush.flashcards.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.rush.flashcards.ui.components.RushDialog

private enum class AllDecksTab {
    DECKS,
    RECENTLY_ADDED
}

@Composable
fun AllDecksScreen(
    decks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    recentlyAddedCards: List<CardEntity> = emptyList(),
    onCreateDeck: (String, String, String?) -> Unit,
    onCreateDeckCategorized: ((String, String, String?, String?, String?, String?) -> Unit)? = null,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null,
    onStartMoveCards: ((Set<String>, String?) -> Unit)? = null,
    onMoveCardsToDeck: (List<String>, String) -> Unit = { _, _ -> },
    onOpenMoveCardsPicker: ((Set<String>, String?) -> Unit)? = null,
    onDeleteCards: (List<String>) -> Unit = {},
    onDeleteDecksBatch: (List<String>) -> Unit = {}
) {
    var activeTab by remember { mutableStateOf(AllDecksTab.DECKS) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(DeckOrganizer.DeckSortMode.PINNED_AND_FAVORITES) }
    var selectedCategoryFilterId by remember { mutableStateOf<String?>(null) }
    val sortedDecks = remember(decks, sortMode, selectedCategoryFilterId) {
        val filtered = if (selectedCategoryFilterId == null) {
            decks
        } else {
            decks.filter {
                it.deck.categoryId == selectedCategoryFilterId ||
                    it.deck.programCategoryId == selectedCategoryFilterId ||
                    it.deck.courseCategoryId == selectedCategoryFilterId ||
                    it.deck.topicCategoryId == selectedCategoryFilterId
            }
        }
        DeckOrganizer.sortDecks(filtered, sortMode)
    }

    // Deck-grouped Recently Added state & Decks multi-selection state
    var openedRecentDeckId by remember { mutableStateOf<String?>(null) }
    var selectedCardIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedDeckIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMoveDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showBulkDeckDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isMoveModeActive) {
        if (isMoveModeActive) {
            selectedCardIds = emptySet()
            selectedDeckIds = emptySet()
        }
    }

    val groupedRecentByDeck = remember(recentlyAddedCards, decks) {
        recentlyAddedCards
            .groupBy { it.deckId }
            .entries
            .map { (deckId, cards) ->
                val sortedCards = cards.sortedByDescending { it.createdAt }
                Triple(deckId, sortedCards, sortedCards.maxOfOrNull { it.createdAt } ?: 0L)
            }
            .sortedByDescending { it.third }
    }

    val deckMap = remember(decks) { decks.associate { it.deck.id to it.deck } }
    val deckPathLabel: (String) -> String = remember(deckMap) {
        { deckId ->
            val chain = mutableListOf<String>()
            var currentId: String? = deckId
            val visited = HashSet<String>()
            while (currentId != null && visited.add(currentId)) {
                val d = deckMap[currentId] ?: break
                chain.add(0, d.title)
                currentId = d.parentDeckId
            }
            if (chain.isEmpty()) "Unknown Deck" else chain.joinToString(" / ")
        }
    }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()) }

    val tokens = LocalRushThemeTokens.current
    val chipColors = FilterChipDefaults.filterChipColors(
        containerColor = if (tokens.isGlossy && tokens.isDark) Color(0x18FFFFFF) else Color.Transparent,
        labelColor = MaterialTheme.colorScheme.onBackground,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
    )

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (activeTab == AllDecksTab.DECKS && !isMoveModeActive) {
                FloatingActionButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Create Deck")
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Top segmented toggle: Decks | Recently Added
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                FilterChip(
                    selected = activeTab == AllDecksTab.DECKS,
                    onClick = { activeTab = AllDecksTab.DECKS },
                    colors = chipColors,
                    leadingIcon = { Icon(Icons.Rounded.Style, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Decks (${decks.size})") }
                )
                FilterChip(
                    selected = activeTab == AllDecksTab.RECENTLY_ADDED,
                    onClick = { activeTab = AllDecksTab.RECENTLY_ADDED },
                    colors = chipColors,
                    leadingIcon = { Icon(Icons.Rounded.NewReleases, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Recently Added (${recentlyAddedCards.size})") }
                )
            }

            if (activeTab == AllDecksTab.DECKS) {
                val isDeckSelectionMode = !isMoveModeActive && selectedDeckIds.isNotEmpty()
                if (isDeckSelectionMode) {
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
                                IconButton(
                                    onClick = {
                                        val chosen = selectedDeckIds
                                        selectedDeckIds = emptySet()
                                        onStartMoveDecks?.invoke(chosen)
                                    },
                                    enabled = onStartMoveDecks != null
                                ) {
                                    Icon(Icons.Rounded.DriveFileMove, contentDescription = "Move Selected")
                                }
                                IconButton(onClick = { showBulkDeckDeleteDialog = true }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    DeckOrganizer.DeckSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            colors = chipColors,
                            label = {
                                Text(
                                    when (mode) {
                                        DeckOrganizer.DeckSortMode.PINNED_AND_FAVORITES -> "Pinned"
                                        DeckOrganizer.DeckSortMode.ALPHABETICAL -> "A-Z"
                                        DeckOrganizer.DeckSortMode.RECENTLY_STUDIED -> "Recent"
                                        DeckOrganizer.DeckSortMode.COMPLETION_DESC -> "Progress"
                                    }
                                )
                            }
                        )
                    }
                }
                if (categories.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategoryFilterId == null,
                            onClick = { selectedCategoryFilterId = null },
                            colors = chipColors,
                            label = { Text("All Topics") }
                        )
                        categories.forEach { cat ->
                            val prefix = when (cat.level) {
                                CategoryLevel.PROGRAM -> "P: "
                                CategoryLevel.COURSE -> "C: "
                                CategoryLevel.TOPIC -> "T: "
                                CategoryLevel.GENERAL -> ""
                            }
                            FilterChip(
                                selected = selectedCategoryFilterId == cat.id,
                                onClick = {
                                    selectedCategoryFilterId = if (selectedCategoryFilterId == cat.id) null else cat.id
                                },
                                colors = chipColors,
                                label = { Text("$prefix${cat.name}") }
                            )
                        }
                    }
                }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(sortedDecks, key = { it.deck.id }) { item ->
                        val isSelected = item.deck.id in selectedDeckIds
                        val isMoveBlocked = isMoveModeActive && item.deck.id in blockedDeckIds
                        DeckCard(
                            item = item,
                            onOpenDeck = {
                                if (isDeckSelectionMode) {
                                    selectedDeckIds = if (isSelected) selectedDeckIds - item.deck.id else selectedDeckIds + item.deck.id
                                } else {
                                    onOpenDeck(item.deck.id)
                                }
                            },
                            onStudyDeck = { onStudyDeck(item.deck.id) },
                            onToggleFavorite = { onToggleFavorite(item.deck.id, item.deck.isFavorite) },
                            onMoveDeck = if (!isMoveModeActive && onStartMoveDecks != null) {
                                { onStartMoveDecks(setOf(item.deck.id)) }
                            } else null,
                            isSelectionMode = isDeckSelectionMode,
                            isSelected = isSelected,
                            isMoveBlocked = isMoveBlocked,
                            onLongPress = if (isMoveModeActive) null else {
                                { selectedDeckIds = if (isSelected) selectedDeckIds - item.deck.id else selectedDeckIds + item.deck.id }
                            }
                        )
                    }
                }
            } else {
                val activeRecentCards = remember(openedRecentDeckId, groupedRecentByDeck) {
                    groupedRecentByDeck.firstOrNull { it.first == openedRecentDeckId }?.second.orEmpty()
                }
                if (openedRecentDeckId != null && activeRecentCards.isEmpty()) {
                    openedRecentDeckId = null
                    selectedCardIds = emptySet()
                }

                if (recentlyAddedCards.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().padding(32.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                Icons.Rounded.Style,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text("No flashcards yet", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                            Text(
                                "Newly created or imported flashcards will appear here grouped by Main Deck and Subdeck.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (openedRecentDeckId == null) {
                    // Folder-style Deck Grouping
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(groupedRecentByDeck, key = { it.first }) { (deckId, cards, latestAt) ->
                            val targetDeck = deckMap[deckId]
                            val parentTitle = targetDeck?.parentDeckId?.let { deckMap[it]?.title }
                            val subTitle = targetDeck?.title ?: "Unknown Deck"
                            val tileShape = RoundedCornerShape(18.dp)
                            RushModernCard(
                                shape = tileShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(tileShape)
                                    .clickable {
                                        selectedCardIds = emptySet()
                                        openedRecentDeckId = deckId
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(14.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (!parentTitle.isNullOrBlank()) {
                                            Text(
                                                parentTitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            subTitle,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${cards.size} new card(s) • Added ${dateFormatter.format(Date(latestAt))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        Icons.Rounded.ChevronRight,
                                        contentDescription = "Open Folder",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Inside a Deck Folder: View & Bulk Organize its Recently Added Cards
                    val currentDeckId = openedRecentDeckId!!
                    Surface(
                        tonalElevation = 2.dp,
                        color = if (tokens.isGlossy && tokens.isDark) Color(0x1EFFFFFF) else MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = if (tokens.isGlossy) BorderStroke(1.dp, tokens.borderTop.copy(alpha = 0.55f)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    IconButton(onClick = {
                                        openedRecentDeckId = null
                                        selectedCardIds = emptySet()
                                    }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Decks")
                                    }
                                    Column {
                                        Text(
                                            deckPathLabel(currentDeckId),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${activeRecentCards.size} recently added card(s)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(onClick = { onOpenDeck(currentDeckId) }) {
                                    Text("Open Deck")
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val allSelected = selectedCardIds.size == activeRecentCards.size && activeRecentCards.isNotEmpty()
                                    TextButton(
                                        onClick = {
                                            selectedCardIds = if (allSelected) emptySet()
                                            else activeRecentCards.map { it.id }.toSet()
                                        }
                                    ) {
                                        Text(if (allSelected) "Clear" else "Select All")
                                    }
                                    if (selectedCardIds.isNotEmpty()) {
                                        Text(
                                            "${selectedCardIds.size} selected",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (selectedCardIds.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledTonalButton(
                                            onClick = {
                                                val chosen = selectedCardIds
                                                selectedCardIds = emptySet()
                                                val cardMoveHandler = onStartMoveCards ?: onOpenMoveCardsPicker
                                                if (cardMoveHandler != null) cardMoveHandler(chosen, currentDeckId)
                                                else showMoveDialog = true
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Rounded.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Move")
                                        }
                                        OutlinedButton(
                                            onClick = { showDeleteDialog = true },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Delete")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(activeRecentCards, key = { it.id }) { card ->
                            val isSelected = card.id in selectedCardIds
                            val recentCardShape = RoundedCornerShape(18.dp)
                            RushModernCard(
                                shape = recentCardShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(recentCardShape)
                                    .clickable {
                                        selectedCardIds = if (isSelected) selectedCardIds - card.id else selectedCardIds + card.id
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            selectedCardIds = if (checked) selectedCardIds + card.id else selectedCardIds - card.id
                                        }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            card.front,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            card.back,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "Added ${dateFormatter.format(Date(card.createdAt))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMoveDialog) {
        var targetDeckId by remember { mutableStateOf<String?>(null) }
        val sortedDestinations = remember(decks) {
            decks.sortedBy { deckPathLabel(it.deck.id).lowercase() }
        }
        RushDialog(
            onDismissRequest = { showMoveDialog = false },
            title = { Text("Move ${selectedCardIds.size} Card(s)") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(
                        "Choose a destination deck or subdeck. Review history and scheduling will be preserved.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    sortedDestinations.forEach { d ->
                        val label = deckPathLabel(d.deck.id)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { targetDeckId = d.deck.id }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = targetDeckId == d.deck.id,
                                onClick = { targetDeckId = d.deck.id }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "${d.totalCards} card(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                            onMoveCardsToDeck(selectedCardIds.toList(), dest)
                            selectedCardIds = emptySet()
                            showMoveDialog = false
                        }
                    }
                ) { Text("Move") }
            },
            dismissButton = { TextButton(onClick = { showMoveDialog = false }) { Text("Cancel") } }
        )
    }

    if (showBulkDeckDeleteDialog && selectedDeckIds.isNotEmpty()) {
        RushDialog(
            onDismissRequest = { showBulkDeckDeleteDialog = false },
            title = { Text("Delete ${selectedDeckIds.size} Deck(s)?") },
            text = { Text("Selected decks, their subdecks, and their flashcards will be moved to Trash.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDecksBatch(selectedDeckIds.toList())
                        selectedDeckIds = emptySet()
                        showBulkDeckDeleteDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showBulkDeckDeleteDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteDialog) {
        RushDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete ${selectedCardIds.size} Card(s)?") },
            text = { Text("Selected flashcards will be moved to Trash. You can restore them later from Trash.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCards(selectedCardIds.toList())
                        selectedCardIds = emptySet()
                        showDeleteDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var selectedProgramId by remember { mutableStateOf<String?>(null) }
        var selectedCourseId by remember { mutableStateOf<String?>(null) }
        var selectedTopicId by remember { mutableStateOf<String?>(null) }
        val categoriesById = remember(categories) { categories.associateBy { it.id } }
        RushDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New Deck") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())
                ) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") })
                    if (categories.isNotEmpty()) {
                        Text("Categorization (optional)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        categories.forEach { cat ->
                            val isSelected = when (cat.level) {
                                CategoryLevel.PROGRAM -> selectedProgramId == cat.id
                                CategoryLevel.COURSE -> selectedCourseId == cat.id
                                CategoryLevel.TOPIC, CategoryLevel.GENERAL -> selectedTopicId == cat.id
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    when (cat.level) {
                                        CategoryLevel.PROGRAM -> selectedProgramId = if (isSelected) null else cat.id
                                        CategoryLevel.COURSE -> {
                                            selectedCourseId = if (isSelected) null else cat.id
                                            if (!isSelected && selectedProgramId == null && cat.parentCategoryId != null) {
                                                selectedProgramId = cat.parentCategoryId
                                            }
                                        }
                                        CategoryLevel.TOPIC, CategoryLevel.GENERAL -> {
                                            selectedTopicId = if (isSelected) null else cat.id
                                            if (!isSelected && selectedCourseId == null && cat.parentCategoryId != null) {
                                                selectedCourseId = cat.parentCategoryId
                                                val p = categoriesById[cat.parentCategoryId]?.parentCategoryId
                                                if (selectedProgramId == null && p != null) selectedProgramId = p
                                            }
                                        }
                                    }
                                }
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        when (cat.level) {
                                            CategoryLevel.PROGRAM -> selectedProgramId = if (isSelected) null else cat.id
                                            CategoryLevel.COURSE -> {
                                                selectedCourseId = if (isSelected) null else cat.id
                                                if (!isSelected && selectedProgramId == null && cat.parentCategoryId != null) {
                                                    selectedProgramId = cat.parentCategoryId
                                                }
                                            }
                                            CategoryLevel.TOPIC, CategoryLevel.GENERAL -> {
                                                selectedTopicId = if (isSelected) null else cat.id
                                                if (!isSelected && selectedCourseId == null && cat.parentCategoryId != null) {
                                                    selectedCourseId = cat.parentCategoryId
                                                    val p = categoriesById[cat.parentCategoryId]?.parentCategoryId
                                                    if (selectedProgramId == null && p != null) selectedProgramId = p
                                                }
                                            }
                                        }
                                    }
                                )
                                val tag = when (cat.level) {
                                    CategoryLevel.PROGRAM -> "Program"
                                    CategoryLevel.COURSE -> "Course"
                                    CategoryLevel.TOPIC -> "Topic"
                                    CategoryLevel.GENERAL -> "Category"
                                }
                                Text("${cat.name} ($tag)")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (title.isNotBlank()) {
                            val legacyCatId = selectedTopicId ?: selectedCourseId ?: selectedProgramId
                            if (onCreateDeckCategorized != null) {
                                onCreateDeckCategorized(title, desc, legacyCatId, selectedProgramId, selectedCourseId, selectedTopicId)
                            } else {
                                onCreateDeck(title, desc, legacyCatId)
                            }
                            showCreateDialog = false
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}
