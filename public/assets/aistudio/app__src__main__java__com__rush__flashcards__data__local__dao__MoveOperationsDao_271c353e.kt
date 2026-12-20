package com.rush.flashcards.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.rush.flashcards.domain.move.DeckNode

@Dao
interface MoveOperationsDao {

    @Query("SELECT id, parentId FROM decks")
    suspend fun getAllDeckNodes(): List<DeckNode>

    @Query("UPDATE decks SET parentId = :newParentId, sortOrder = :newSortOrder WHERE id IN (:deckIds)")
    suspend fun updateDecksParentBatch(deckIds: List<Long>, newParentId: Long?, newSortOrder: Int)

    @Query("UPDATE cards SET deckId = :targetDeckId WHERE id IN (:cardIds)")
    suspend fun updateCardsDeckBatch(cardIds: List<Long>, targetDeckId: Long)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM decks WHERE parentId IS :parentId")
    suspend fun getNextSortOrder(parentId: Long?): Int

    @Transaction
    suspend fun executeAtomicMove(
        deckIds: Set<Long>,
        cardIds: Set<Long>,
        destinationDeckId: Long?
    ) {
        if (deckIds.isNotEmpty()) {
            val nextOrder = getNextSortOrder(destinationDeckId)
            deckIds.chunked(500).forEach { batch ->
                updateDecksParentBatch(
                    deckIds = batch,
                    newParentId = destinationDeckId,
                    newSortOrder = nextOrder
                )
            }
        }

        if (cardIds.isNotEmpty() && destinationDeckId != null) {
            cardIds.chunked(500).forEach { batch ->
                updateCardsDeckBatch(
                    cardIds = batch,
                    targetDeckId = destinationDeckId
                )
            }
        }
    }
}
