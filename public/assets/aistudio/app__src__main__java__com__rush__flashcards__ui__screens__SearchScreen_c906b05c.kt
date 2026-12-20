package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.rush.flashcards.data.repository.GlobalSearchResults
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.RushModernCard

@Composable
fun SearchScreen(
    query: String,
    results: GlobalSearchResults,
    onQueryChange: (String) -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleDeckFavorite: (String, Boolean) -> Unit,
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text("Search decks, categories, questions, answers...") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (results.categories.isNotEmpty()) {
                item {
                    Text(
                        "Categories",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(results.categories, key = { "sc_${it.id}" }) { cat ->
                    AssistChip(
                        onClick = {},
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onSurface
                        ),
                        label = { Text(cat.name) }
                    )
                }
            }
            if (results.decks.isNotEmpty()) {
                item {
                    Text(
                        "Decks",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(results.decks, key = { "sd_${it.deck.id}" }) { deck ->
                    DeckCard(
                        item = deck,
                        onOpenDeck = { onOpenDeck(deck.deck.id) },
                        onStudyDeck = { onStudyDeck(deck.deck.id) },
                        onToggleFavorite = { onToggleDeckFavorite(deck.deck.id, deck.deck.isFavorite) },
                        onMoveDeck = if (!isMoveModeActive && onStartMoveDecks != null) {
                            { onStartMoveDecks(setOf(deck.deck.id)) }
                        } else null,
                        isMoveBlocked = isMoveModeActive && deck.deck.id in blockedDeckIds
                    )
                }
            }
            if (results.cards.isNotEmpty()) {
                item {
                    Text(
                        "Flashcards",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(results.cards, key = { "scard_${it.card.id}" }) { hit ->
                    val hitShape = RoundedCornerShape(18.dp)
                    RushModernCard(
                        shape = hitShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(hitShape)
                            .clickable { onOpenDeck(hit.card.deckId) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                hit.card.front,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                hit.card.back,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text("Deck: ${hit.deckTitle}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
