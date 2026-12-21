package com.rush.flashcards.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.rush.flashcards.data.local.entity.CramQuestionStateEntity
import com.rush.flashcards.data.local.entity.CramSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CramSessionDao {
    @Query(
        "SELECT * FROM cram_sessions " +
            "WHERE deckId = :deckId AND difficultyFilterKey = :difficultyFilterKey " +
            "AND cardFilterKey = :cardFilterKey AND status = 'IN_PROGRESS' " +
            "ORDER BY updatedAt DESC LIMIT 1"
    )
    suspend fun getLatestInProgressSessionOnce(
        deckId: String,
        difficultyFilterKey: String,
        cardFilterKey: String
    ): CramSessionEntity?

    @Query("SELECT * FROM cram_sessions WHERE id = :sessionId")
    suspend fun getSessionById(sessionId: String): CramSessionEntity?

    @Query("SELECT * FROM cram_sessions WHERE id = :sessionId")
    fun observeSessionById(sessionId: String): Flow<CramSessionEntity?>

    @Query("SELECT * FROM cram_sessions ORDER BY startedAt DESC")
    suspend fun getAllSessionsOnce(): List<CramSessionEntity>

    @Query("SELECT * FROM cram_sessions WHERE status = 'COMPLETED' ORDER BY completedAt DESC, updatedAt DESC LIMIT :limit")
    suspend fun getCompletedSessionsOnce(limit: Int = 100): List<CramSessionEntity>

    @Query("SELECT * FROM cram_question_states WHERE sessionId = :sessionId ORDER BY orderIndex ASC")
    suspend fun getQuestionStatesForSessionOnce(sessionId: String): List<CramQuestionStateEntity>

    @Query("SELECT * FROM cram_question_states WHERE sessionId = :sessionId ORDER BY orderIndex ASC")
    fun observeQuestionStatesForSession(sessionId: String): Flow<List<CramQuestionStateEntity>>

    @Query("SELECT * FROM cram_question_states WHERE sessionId = :sessionId AND cardId = :cardId LIMIT 1")
    suspend fun getQuestionState(sessionId: String, cardId: String): CramQuestionStateEntity?

    @Query("SELECT * FROM cram_question_states ORDER BY sessionId ASC, orderIndex ASC")
    suspend fun getAllQuestionStatesOnce(): List<CramQuestionStateEntity>

    // Use @Upsert (INSERT ... ON CONFLICT DO UPDATE) instead of OnConflictStrategy.REPLACE.
    // REPLACE executes DELETE+INSERT on PK conflict, which triggers FOREIGN KEY ON DELETE CASCADE
    // on cram_question_states and wipes every saved Cram answer/evaluation on every session update.
    @Upsert
    suspend fun upsertSession(session: CramSessionEntity)

    @Upsert
    suspend fun upsertSessions(sessions: List<CramSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreSessions(sessions: List<CramSessionEntity>)

    @Upsert
    suspend fun upsertQuestionState(state: CramQuestionStateEntity)

    @Upsert
    suspend fun upsertQuestionStates(states: List<CramQuestionStateEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreQuestionStates(states: List<CramQuestionStateEntity>)

    @Query(
        "UPDATE cram_sessions SET status = 'ABANDONED', updatedAt = :updatedAt " +
            "WHERE deckId = :deckId AND difficultyFilterKey = :difficultyFilterKey " +
            "AND cardFilterKey = :cardFilterKey AND status = 'IN_PROGRESS'"
    )
    suspend fun abandonInProgressSessionsForScope(
        deckId: String,
        difficultyFilterKey: String,
        cardFilterKey: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE cram_sessions SET status = 'ABANDONED', updatedAt = :updatedAt WHERE id = :sessionId AND status = 'IN_PROGRESS'")
    suspend fun abandonSessionById(sessionId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM cram_question_states")
    suspend fun deleteAllQuestionStates()

    @Query("DELETE FROM cram_sessions")
    suspend fun deleteAllSessions()
}
