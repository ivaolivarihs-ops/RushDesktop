package com.rush.flashcards.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * Strictly handles visual sort order within an existing parent deck.
 * Never mutates parentId or deck hierarchy relationships.
 */
@Dao
interface DeckReorderDao {

    @Query("UPDATE decks SET sortOrder = :sortOrder WHERE id = :deckId")
    suspend fun updateSortOrder(deckId: Long, sortOrder: Int)

    @Transaction
    suspend fun persistVisualOrder(orderedSiblingIds: List<Long>) {
        orderedSiblingIds.forEachIndexed { index, deckId ->
            updateSortOrder(deckId = deckId, sortOrder = index)
        }
    }
}
