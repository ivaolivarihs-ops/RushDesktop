package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.CardImageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CardImageDao {
    @Query("SELECT ci.* FROM card_images ci INNER JOIN cards c ON c.id = ci.cardId WHERE c.deckId = :deckId AND c.deletedAt IS NULL ORDER BY ci.sortOrder ASC")
    fun observeByDeck(deckId: String): Flow<List<CardImageEntity>>

    @Query("SELECT * FROM card_images WHERE cardId = :cardId ORDER BY sortOrder ASC")
    fun observeByCard(cardId: String): Flow<List<CardImageEntity>>

    @Query("SELECT * FROM card_images ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<CardImageEntity>>

    @Query("SELECT * FROM card_images WHERE cardId = :cardId ORDER BY sortOrder ASC")
    suspend fun getByCardOnce(cardId: String): List<CardImageEntity>

    @Query("SELECT * FROM card_images WHERE cardId IN (:cardIds) ORDER BY sortOrder ASC")
    suspend fun getByCardIdsOnce(cardIds: List<String>): List<CardImageEntity>

    @Query("SELECT * FROM card_images")
    suspend fun getAllOnce(): List<CardImageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(image: CardImageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(images: List<CardImageEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(images: List<CardImageEntity>)

    @Update
    suspend fun updateAll(images: List<CardImageEntity>)

    @Query("DELETE FROM card_images WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM card_images WHERE cardId = :cardId")
    suspend fun deleteByCardId(cardId: String)

    @Query("DELETE FROM card_images WHERE cardId IN (:cardIds)")
    suspend fun deleteByCardIds(cardIds: List<String>)

    @Query("DELETE FROM card_images WHERE id IN (:imageIds)")
    suspend fun deleteByIds(imageIds: List<String>)

    @Query("DELETE FROM card_images")
    suspend fun deleteAll()
}
