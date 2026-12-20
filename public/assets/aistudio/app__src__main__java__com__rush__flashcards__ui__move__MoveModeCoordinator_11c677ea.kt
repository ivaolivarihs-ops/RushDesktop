package com.rush.flashcards.ui.move

import com.rush.flashcards.data.local.dao.MoveOperationsDao
import com.rush.flashcards.domain.move.DeckHierarchyValidator
import com.rush.flashcards.domain.move.MoveSelectionState
import com.rush.flashcards.domain.move.MoveSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Single entry-point coordinator connecting UI actions, MoveSessionManager state,
 * and atomic database moves without requiring external DI annotations.
 */
class MoveModeCoordinator(
    private val moveOperationsDao: MoveOperationsDao,
    val sessionManager: MoveSessionManager = MoveSessionManager(
        DeckHierarchyValidator(moveOperationsDao)
    )
) {
    val state: StateFlow<MoveSelectionState> = sessionManager.state

    suspend fun onToggleDeck(deckId: Long) {
        sessionManager.toggleDeckSelection(deckId)
    }

    suspend fun onToggleCard(cardId: Long) {
        sessionManager.toggleCardSelection(cardId)
    }

    suspend fun onSelectAll(deckIds: Collection<Long>, cardIds: Collection<Long>) {
        sessionManager.selectAll(deckIds, cardIds)
    }

    fun canMoveTo(destinationDeckId: Long?): Boolean {
        return sessionManager.isValidDestination(destinationDeckId)
    }

    /**
     * Atomically moves all selected decks and flashcards into [destinationDeckId],
     * clears selection, and returns the count of moved items for Snackbar confirmation.
     */
    suspend fun confirmMoveHere(destinationDeckId: Long?): Result<Int> = withContext(Dispatchers.IO) {
        val snapshot = sessionManager.state.value
        if (!sessionManager.isValidDestination(destinationDeckId)) {
            return@withContext Result.failure(IllegalStateException("Invalid destination deck"))
        }

        val movedCount = snapshot.totalSelectedCount
        runCatching {
            moveOperationsDao.executeAtomicMove(
                deckIds = snapshot.selectedDeckIds,
                cardIds = snapshot.selectedCardIds,
                destinationDeckId = destinationDeckId
            )
            sessionManager.clearSelection()
            movedCount
        }
    }

    fun cancelMove() {
        sessionManager.clearSelection()
    }
}
