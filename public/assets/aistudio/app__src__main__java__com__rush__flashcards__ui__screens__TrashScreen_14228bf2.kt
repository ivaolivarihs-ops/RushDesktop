package com.rush.flashcards.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import com.rush.flashcards.ui.components.RushDialog

@Composable
fun TrashScreen(
    deletedDecks: List<DeckEntity>,
    deletedCards: List<CardEntity>,
    deletedCategories: List<CategoryEntity>,
    onRestoreDeck: (String) -> Unit,
    onRestoreCard: (String) -> Unit,
    onRestoreCategory: (String) -> Unit,
    onPermanentDeleteDeck: (String) -> Unit,
    onPermanentDeleteCard: (String) -> Unit,
    onPermanentDeleteCategory: (String) -> Unit,
    onEmptyTrash: () -> Unit
) {
    var showDeleteAllDialog by remember { mutableStateOf(false) }
    val hasItems = deletedDecks.isNotEmpty() || deletedCards.isNotEmpty() || deletedCategories.isNotEmpty()

    val tokens = LocalRushThemeTokens.current

    Column(modifier = Modifier.fillMaxSize()) {
        if (hasItems) {
            Surface(
                tonalElevation = 2.dp,
                color = if (tokens.isGlossy && tokens.isDark) Color(0x1EFFFFFF) else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    val totalCount = deletedDecks.size + deletedCards.size + deletedCategories.size
                    Text(
                        text = "$totalCount item(s) in Trash",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Button(
                        onClick = { showDeleteAllDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(
                            Icons.Rounded.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Delete All")
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (!hasItems) {
                item { Text("Trash is empty.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground) }
            }
            items(deletedDecks, key = { "td_${it.id}" }) { deck ->
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(deck.title, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text("Deck", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onRestoreDeck(deck.id) }) { Text("Restore") }
                        TextButton(
                            onClick = { onPermanentDeleteDeck(deck.id) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Delete") }
                    }
                }
            }
            items(deletedCards, key = { "tc_${it.id}" }) { card ->
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.front, maxLines = 1, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text("Flashcard", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onRestoreCard(card.id) }) { Text("Restore") }
                        TextButton(
                            onClick = { onPermanentDeleteCard(card.id) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Delete") }
                    }
                }
            }
            items(deletedCategories, key = { "tcat_${it.id}" }) { cat ->
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cat.name, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text("Category", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onRestoreCategory(cat.id) }) { Text("Restore") }
                        TextButton(
                            onClick = { onPermanentDeleteCategory(cat.id) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Delete") }
                    }
                }
            }
        }
    }

    if (showDeleteAllDialog) {
        RushDialog(
            onDismissRequest = { showDeleteAllDialog = false },
            icon = {
                Icon(
                    Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Permanently Delete All?") },
            text = {
                Text(
                    "This will permanently delete ${deletedDecks.size} deck(s), " +
                        "${deletedCards.size} flashcard(s), and ${deletedCategories.size} category(ies) " +
                        "currently in Trash. Deleted items cannot be recovered."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAllDialog = false
                        onEmptyTrash()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
