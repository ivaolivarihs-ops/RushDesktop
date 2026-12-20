package com.rush.flashcards.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.domain.DestinationIndexEntry
import com.rush.flashcards.domain.DestinationSearchIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

sealed interface MoveSelectionRequest {
    val itemCount: Int

    data class MoveDecks(
        val deckIds: Set<String>
    ) : MoveSelectionRequest {
        override val itemCount: Int get() = deckIds.size
    }

    data class MoveCards(
        val cardIds: Set<String>,
        val sourceDeckId: String? = null
    ) : MoveSelectionRequest {
        override val itemCount: Int get() = cardIds.size
    }
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun LightweightDestinationPickerSheet(
    request: MoveSelectionRequest,
    searchIndex: DestinationSearchIndex,
    recentDestinationIds: List<String>,
    isExecutingMove: Boolean,
    onDismiss: () -> Unit,
    onConfirmMoveDecks: (deckIds: List<String>, targetParentId: String?) -> Unit,
    onConfirmMoveCards: (cardIds: List<String>, targetDeckId: String) -> Unit
) {
    val allowTopLevelHome = request is MoveSelectionRequest.MoveDecks

    val excludedIds = remember(request, searchIndex) {
        when (request) {
            is MoveSelectionRequest.MoveDecks -> {
                HashSet<String>(request.deckIds.size * 2).apply {
                    request.deckIds.forEach { id -> searchIndex.collectBlockedSubtree(id, this) }
                }
            }
            is MoveSelectionRequest.MoveCards -> {
                request.sourceDeckId?.let { setOf(it) } ?: emptySet()
            }
        }
    }

    val recentEntries = remember(recentDestinationIds, searchIndex, excludedIds) {
        recentDestinationIds.mapNotNull { id ->
            if (id in excludedIds) null else searchIndex.entriesById[id]
        }.take(5)
    }

    // Null means browsing root major decks; non-null navigates into a nested deck by internal parent ID
    var currentParentId by remember { mutableStateOf<String?>(null) }
    var activeDebouncedQuery by remember { mutableStateOf("") }
    var searchResults by remember(searchIndex, excludedIds) {
        mutableStateOf<List<DestinationIndexEntry>>(emptyList())
    }

    var hasPicked by remember { mutableStateOf(false) }
    var selectedTargetId by remember { mutableStateOf<String?>(null) }

    val levelEntries = remember(currentParentId, searchIndex, excludedIds) {
        searchIndex.childrenByParent[currentParentId].orEmpty()
            .filter { it.id !in excludedIds }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isExecutingMove) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            val headerTitle = when (request) {
                is MoveSelectionRequest.MoveDecks -> "Move ${request.itemCount} Deck(s)"
                is MoveSelectionRequest.MoveCards -> "Move ${request.itemCount} Flashcard(s)"
            }
            Text(
                text = headerTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            IsolatedDestinationSearchInput(
                searchIndex = searchIndex,
                excludedIds = excludedIds,
                onResultsReady = { query, results ->
                    activeDebouncedQuery = query
                    searchResults = results
                }
            )

            // Current folder header (name-only: displays only current deck title, never paths or IDs)
            if (activeDebouncedQuery.isEmpty() && currentParentId != null) {
                val currentFolder = currentParentId?.let { searchIndex.entriesById[it] }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = { currentParentId = currentFolder?.parentDeckId }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = currentFolder?.title.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 340.dp)
            ) {
                if (activeDebouncedQuery.isNotEmpty()) {
                    if (allowTopLevelHome && "home".contains(activeDebouncedQuery)) {
                        item(key = "__search_home__") {
                            NameOnlyDestinationRow(
                                name = "Home",
                                selected = hasPicked && selectedTargetId == null,
                                onSelect = {
                                    selectedTargetId = null
                                    hasPicked = true
                                }
                            )
                        }
                    }
                    items(searchResults, key = { it.id }) { entry ->
                        NameOnlyDestinationRow(
                            name = entry.title,
                            selected = hasPicked && selectedTargetId == entry.id,
                            onSelect = {
                                selectedTargetId = entry.id
                                hasPicked = true
                            },
                            onOpenNested = if (entry.hasChildren) {
                                {
                                    currentParentId = entry.id
                                    activeDebouncedQuery = ""
                                }
                            } else null
                        )
                    }
                } else {
                    if (currentParentId == null && recentEntries.isNotEmpty()) {
                        item(key = "__recent_header__") {
                            Text(
                                text = "Recent",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                            )
                        }
                        items(recentEntries, key = { "recent_${it.id}" }) { entry ->
                            NameOnlyDestinationRow(
                                name = entry.title,
                                selected = hasPicked && selectedTargetId == entry.id,
                                onSelect = {
                                    selectedTargetId = entry.id
                                    hasPicked = true
                                }
                            )
                        }
                        item(key = "__decks_header__") {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        }
                    }

                    if (allowTopLevelHome && currentParentId == null) {
                        item(key = "__root_home__") {
                            NameOnlyDestinationRow(
                                name = "Home",
                                selected = hasPicked && selectedTargetId == null,
                                onSelect = {
                                    selectedTargetId = null
                                    hasPicked = true
                                }
                            )
                        }
                    }

                    items(levelEntries, key = { it.id }) { entry ->
                        NameOnlyDestinationRow(
                            name = entry.title,
                            selected = hasPicked && selectedTargetId == entry.id,
                            onSelect = {
                                selectedTargetId = entry.id
                                hasPicked = true
                            },
                            onOpenNested = if (entry.hasChildren) {
                                { currentParentId = entry.id }
                            } else null
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    enabled = !isExecutingMove,
                    onClick = onDismiss
                ) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = hasPicked && !isExecutingMove,
                    onClick = {
                        when (request) {
                            is MoveSelectionRequest.MoveDecks -> {
                                onConfirmMoveDecks(request.deckIds.toList(), selectedTargetId)
                            }
                            is MoveSelectionRequest.MoveCards -> {
                                val target = selectedTargetId ?: return@Button
                                onConfirmMoveCards(request.cardIds.toList(), target)
                            }
                        }
                    }
                ) {
                    Text(if (isExecutingMove) "Moving..." else "Move")
                }
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun IsolatedDestinationSearchInput(
    searchIndex: DestinationSearchIndex,
    excludedIds: Set<String>,
    onResultsReady: (debouncedLowerQuery: String, results: List<DestinationIndexEntry>) -> Unit
) {
    var queryText by remember { mutableStateOf("") }

    LaunchedEffect(searchIndex, excludedIds) {
        snapshotFlow { queryText }
            .debounce(120L)
            .distinctUntilChanged()
            .collectLatest { raw ->
                val trimmed = raw.trim()
                val matches = if (trimmed.isEmpty()) {
                    emptyList()
                } else {
                    withContext(Dispatchers.Default) {
                        searchIndex.search(trimmed, excludedIds)
                    }
                }
                onResultsReady(trimmed.lowercase(), matches)
            }
    }

    OutlinedTextField(
        value = queryText,
        onValueChange = { queryText = it },
        label = { Text("Search deck name") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
            if (queryText.isNotEmpty()) {
                IconButton(onClick = { queryText = "" }) {
                    Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun NameOnlyDestinationRow(
    name: String,
    selected: Boolean,
    onSelect: () -> Unit,
    onOpenNested: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable {
                    if (onOpenNested != null) {
                        onOpenNested()
                    } else {
                        onSelect()
                    }
                }
        )
        if (onOpenNested != null) {
            IconButton(onClick = onOpenNested) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Open subdecks",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
