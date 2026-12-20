package com.rush.flashcards.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("SELECT * FROM deck_notes WHERE deckId = :deckId AND deletedAt IS NULL ORDER BY sortOrder ASC, updatedAt DESC")
    fun observeByDeck(deckId: String): Flow<List<DeckNoteEntity>>

    @Query("SELECT COUNT(*) FROM deck_notes WHERE deckId = :deckId AND deletedAt IS NULL")
    fun observeCountByDeck(deckId: String): Flow<Int>

    @Query("SELECT * FROM deck_notes WHERE deckId = :deckId AND deletedAt IS NULL ORDER BY sortOrder ASC, updatedAt DESC")
    suspend fun getByDeckOnce(deckId: String): List<DeckNoteEntity>

    @Query("SELECT * FROM deck_notes WHERE deckId IN (:deckIds) AND deletedAt IS NULL ORDER BY sortOrder ASC, updatedAt DESC")
    suspend fun getByDeckIdsOnce(deckIds: List<String>): List<DeckNoteEntity>

    @Query("SELECT * FROM deck_notes WHERE deletedAt IS NULL ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<DeckNoteEntity>

    @Query("SELECT * FROM deck_notes ORDER BY updatedAt DESC")
    suspend fun getAllIncludingDeletedOnce(): List<DeckNoteEntity>

    @Query("SELECT * FROM deck_notes WHERE id = :noteId")
    suspend fun getById(noteId: String): DeckNoteEntity?

    @Upsert
    suspend fun upsert(note: DeckNoteEntity)

    @Upsert
    suspend fun upsertAll(notes: List<DeckNoteEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(notes: List<DeckNoteEntity>)

    @Query("UPDATE deck_notes SET deletedAt = :deletedAt WHERE id = :noteId")
    suspend fun setDeletedAt(noteId: String, deletedAt: Long?)

    @Query("UPDATE deck_notes SET deletedAt = :deletedAt WHERE deckId = :deckId")
    suspend fun setDeletedAtForDeck(deckId: String, deletedAt: Long?)

    @Query("DELETE FROM deck_notes WHERE id = :noteId")
    suspend fun deleteById(noteId: String)

    @Query("DELETE FROM deck_notes WHERE deletedAt IS NOT NULL")
    suspend fun permanentlyDeleteAllTrashed(): Int

    @Query("DELETE FROM deck_notes")
    suspend fun deleteAll()
}
