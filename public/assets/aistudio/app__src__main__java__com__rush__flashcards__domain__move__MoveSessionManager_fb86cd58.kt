package com.rush.flashcards.domain.move

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class MoveSessionManager(
    private val deckHierarchyValidator: DeckHierarchyValidator
) {
    private val _state = MutableStateFlow(MoveSelectionState())
    val state: StateFlow<MoveSelectionState> = _state.asStateFlow()

    suspend fun toggleDeckSelection(deckId: Long) {
        val currentDecks = _state.value.selectedDeckIds
        val updatedDecks = if (deckId in currentDecks) {
            currentDecks - deckId
        } else {
            currentDecks + deckId
        }
        recalculateForbiddenDestinations(updatedDecks, _state.value.selectedCardIds)
    }

    suspend fun toggleCardSelection(cardId: Long) {
        val currentCards = _state.value.selectedCardIds
        val updatedCards = if (cardId in currentCards) {
            currentCards - cardId
        } else {
            currentCards + cardId
        }
        _state.update { it.copy(selectedCardIds = updatedCards) }
    }

    suspend fun selectAll(deckIds: Collection<Long>, cardIds: Collection<Long>) {
        val updatedDecks = _state.value.selectedDeckIds + deckIds
        val updatedCards = _state.value.selectedCardIds + cardIds
        recalculateForbiddenDestinations(updatedDecks, updatedCards)
    }

    private suspend fun recalculateForbiddenDestinations(
        selectedDecks: Set<Long>,
        selectedCards: Set<Long>
    ) {
        val forbidden = if (selectedDecks.isEmpty()) {
            emptySet()
        } else {
            deckHierarchyValidator.getSelfAndDescendantIds(selectedDecks)
        }
        _state.update {
            it.copy(
                selectedDeckIds = selectedDecks,
                selectedCardIds = selectedCards,
                forbiddenDestinationIds = forbidden
            )
        }
    }

    fun isValidDestination(targetDeckId: Long?): Boolean {
        val currentState = _state.value
        if (!currentState.isMoveModeActive) return false

        // Flashcards require a concrete destination deck
        if (targetDeckId == null && currentState.selectedCardIds.isNotEmpty()) {
            return false
        }

        // Prevent moving a deck into itself or any descendant subdeck
        if (targetDeckId != null && targetDeckId in currentState.forbiddenDestinationIds) {
            return false
        }

        return true
    }

    fun clearSelection() {
        _state.value = MoveSelectionState()
    }
}
