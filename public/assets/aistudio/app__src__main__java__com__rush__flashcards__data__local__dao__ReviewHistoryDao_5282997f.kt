package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import kotlinx.coroutines.flow.Flow

data class ReviewHistoryItem(
    @Embedded val history: ReviewHistoryEntity,
    val deckTitle: String,
    val cardFront: String
)

@Dao
interface ReviewHistoryDao {
    @Query("""
        SELECT rh.*, d.title AS deckTitle, c.front AS cardFront
        FROM review_history rh
        INNER JOIN decks d ON d.id = rh.deckId
        INNER JOIN cards c ON c.id = rh.cardId
        WHERE rh.deletedAt IS NULL
        ORDER BY rh.reviewedAt DESC
        LIMIT 200
    """)
    fun observeRecentHistory(): Flow<List<ReviewHistoryItem>>

    @Query("SELECT reviewedAt FROM review_history WHERE deletedAt IS NULL ORDER BY reviewedAt ASC")
    fun observeAllReviewedTimestamps(): Flow<List<Long>>

    @Query("SELECT * FROM review_history WHERE deletedAt IS NULL ORDER BY reviewedAt ASC")
    fun observeAllHistory(): Flow<List<ReviewHistoryEntity>>

    @Query("UPDATE review_history SET deckId = :newDeckId WHERE cardId IN (:cardIds)")
    suspend fun moveCardsToDeck(cardIds: List<String>, newDeckId: String)

    @Query("SELECT * FROM review_history WHERE deletedAt IS NULL")
    suspend fun getAllOnce(): List<ReviewHistoryEntity>

    @Query("SELECT MAX(reviewedAt) FROM review_history WHERE deletedAt IS NULL")
    suspend fun getLatestReviewedAt(): Long?

    @Query("SELECT * FROM review_history WHERE deckId IN (:deckIds) AND deletedAt IS NULL")
    suspend fun getByDeckIdsOnce(deckIds: List<String>): List<ReviewHistoryEntity>

    @Query("SELECT * FROM review_history WHERE cardId = :cardId AND deletedAt IS NULL")
    suspend fun getByCardOnce(cardId: String): List<ReviewHistoryEntity>

    @Query("SELECT * FROM review_history WHERE cardId IN (:cardIds)")
    suspend fun getByCardIdsIncludingDeleted(cardIds: List<String>): List<ReviewHistoryEntity>

    @Query("SELECT * FROM review_history WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<ReviewHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: ReviewHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<ReviewHistoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entries: List<ReviewHistoryEntity>)

    @Update
    suspend fun updateAll(entries: List<ReviewHistoryEntity>)

    @Query("UPDATE review_history SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: String, deletedAt: Long?)

    @Query("UPDATE review_history SET deletedAt = :deletedAt WHERE deletedAt IS NULL")
    suspend fun softDeleteAll(deletedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM review_history")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM review_history WHERE deletedAt IS NULL")
    fun observeTotalReviewsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM review_history WHERE deletedAt IS NULL AND rating != 'AGAIN'")
    fun observeKnownReviewsCount(): Flow<Int>
}
