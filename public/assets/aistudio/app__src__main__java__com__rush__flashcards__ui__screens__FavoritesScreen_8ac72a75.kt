package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.MainDeckGridTile
import com.rush.flashcards.ui.components.RushDialog

@Composable
fun FavoritesScreen(
    favoriteDecks: List<DeckWithStats>,
    onOpenDeck: (String) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null,
    onDeleteDecksBatch: (List<String>) -> Unit = {}
) {
    val gridRows = remember(favoriteDecks) { favoriteDecks.chunked(2) }
    var selectedDeckIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isMoveModeActive) {
        if (isMoveModeActive) selectedDeckIds = emptySet()
    }
    val isSelectionMode = !isMoveModeActive && selectedDeckIds.isNotEmpty()

    if (favoriteDecks.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().padding(24.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    "No favorite decks yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    "Tap the star on any Main Deck or Subdeck to pin it here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isSelectionMode) {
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
                            IconButton(onClick = { showBulkDeleteDialog = true }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                item {
                    Text(
                        "Favorite Decks (${favoriteDecks.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(gridRows.size) { rowIdx ->
                    val rowItems = gridRows[rowIdx]
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowItems.forEach { item ->
                            val isSelected = item.deck.id in selectedDeckIds
                            val isBlocked = isMoveModeActive && item.deck.id in blockedDeckIds
                            MainDeckGridTile(
                                item = item,
                                onOpenDeck = {
                                    if (isSelectionMode) {
                                        selectedDeckIds = if (isSelected) selectedDeckIds - item.deck.id else selectedDeckIds + item.deck.id
                                    } else {
                                        onOpenDeck(item.deck.id)
                                    }
                                },
                                onToggleFavorite = { onToggleDeckFavorite(item.deck.id, item.deck.isFavorite) },
                                onMoveDeck = if (!isMoveModeActive && onStartMoveDecks != null) {
                                    { onStartMoveDecks(setOf(item.deck.id)) }
                                } else null,
                                isSelectionMode = isSelectionMode,
                                isSelected = isSelected,
                                isMoveBlocked = isBlocked,
                                onLongPress = if (isMoveModeActive) null else {
                                    { selectedDeckIds = if (isSelected) selectedDeckIds - item.deck.id else selectedDeckIds + item.deck.id }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showBulkDeleteDialog && selectedDeckIds.isNotEmpty()) {
        RushDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Delete ${selectedDeckIds.size} Deck(s)?") },
            text = { Text("Selected decks, their subdecks, and their flashcards will be moved to Trash.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDecksBatch(selectedDeckIds.toList())
                        selectedDeckIds = emptySet()
                        showBulkDeleteDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showBulkDeleteDialog = false }) { Text("Cancel") } }
        )
    }
}
