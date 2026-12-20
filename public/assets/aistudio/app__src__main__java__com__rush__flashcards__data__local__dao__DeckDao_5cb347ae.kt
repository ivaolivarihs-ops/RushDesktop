package com.rush.flashcards.data.local.dao

import androidx.room.*
import com.rush.flashcards.data.local.entity.DeckEntity
import kotlinx.coroutines.flow.Flow

data class DeckWithStats(
    @Embedded val deck: DeckEntity,
    val totalCards: Int,
    val knownCards: Int,
    val difficultCards: Int,
    val categoryName: String?,
    val subdeckCount: Int = 0,
    val newCards: Int = 0,
    val learningCards: Int = 0,
    val reviewCards: Int = 0,
    val programName: String? = null,
    val courseName: String? = null,
    val topicName: String? = null
)

@Dao
interface DeckDao {
    @Query("""
        SELECT d.*,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL)
                    ELSE COUNT(c.id)
               END AS totalCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'REVIEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0)
               END AS knownCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND (sc.status = 'RELEARNING' OR sc.status = 'LEARNING'))
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0)
               END AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'NEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0)
               END AS newCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status IN ('LEARNING', 'RELEARNING'))
                    ELSE COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0)
               END AS learningCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'REVIEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0)
               END AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.isArchived = 0
        GROUP BY d.id
        ORDER BY d.isPinned DESC, d.isFavorite DESC, d.updatedAt DESC
    """)
    fun observeAllWithStats(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL)
                    ELSE COUNT(c.id)
               END AS totalCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'REVIEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0)
               END AS knownCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND (sc.status = 'RELEARNING' OR sc.status = 'LEARNING'))
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0)
               END AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'NEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0)
               END AS newCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status IN ('LEARNING', 'RELEARNING'))
                    ELSE COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0)
               END AS learningCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'REVIEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0)
               END AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.isArchived = 0 AND d.parentDeckId IS NULL
        GROUP BY d.id
        ORDER BY d.sortOrder ASC, d.isMainDeck DESC, d.isPinned DESC, d.isFavorite DESC, d.updatedAt DESC
    """)
    fun observeTopLevelWithStats(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0) AS newCards,
               COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0) AS learningCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.isArchived = 0 AND d.parentDeckId = :parentDeckId
        GROUP BY d.id
        ORDER BY d.sortOrder ASC, d.isPinned DESC, d.isFavorite DESC, d.title ASC
    """)
    fun observeSubdecksWithStats(parentDeckId: String): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL)
                    ELSE COUNT(c.id)
               END AS totalCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'REVIEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0)
               END AS knownCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND (sc.status = 'RELEARNING' OR sc.status = 'LEARNING'))
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0)
               END AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'NEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0)
               END AS newCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status IN ('LEARNING', 'RELEARNING'))
                    ELSE COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0)
               END AS learningCards,
               CASE WHEN d.isMainDeck = 1
                    THEN (SELECT COUNT(*) FROM cards sc INNER JOIN decks sd ON sd.id = sc.deckId AND sd.deletedAt IS NULL WHERE sd.parentDeckId = d.id AND sc.deletedAt IS NULL AND sc.status = 'REVIEW')
                    ELSE COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0)
               END AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.isFavorite = 1
        GROUP BY d.id
        ORDER BY d.updatedAt DESC
    """)
    fun observeFavoriteDecks(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0) AS newCards,
               COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0) AS learningCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND d.lastStudiedAt IS NOT NULL AND (d.activityClearedAt IS NULL OR d.lastStudiedAt > d.activityClearedAt)
        GROUP BY d.id
        ORDER BY d.lastStudiedAt DESC
        LIMIT 20
    """)
    fun observeRecentlyStudied(): Flow<List<DeckWithStats>>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0) AS newCards,
               COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0) AS learningCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL AND (
            d.categoryId = :categoryId OR
            d.programCategoryId = :categoryId OR
            d.courseCategoryId = :categoryId OR
            d.topicCategoryId = :categoryId
        )
        GROUP BY d.id
        ORDER BY d.isPinned DESC, d.isFavorite DESC, d.title ASC
    """)
    fun observeByCategory(categoryId: String): Flow<List<DeckWithStats>>

    @Query("SELECT * FROM decks WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<DeckEntity>>

    @Query("SELECT * FROM decks WHERE id = :id")
    suspend fun getById(id: String): DeckEntity?

    @Query("SELECT * FROM decks WHERE id = :id AND deletedAt IS NULL")
    fun observeById(id: String): Flow<DeckEntity?>

    @Query("SELECT * FROM decks WHERE parentDeckId = :parentDeckId AND deletedAt IS NULL ORDER BY title ASC")
    suspend fun getSubdecksOnce(parentDeckId: String): List<DeckEntity>

    @Query("SELECT * FROM decks WHERE deletedAt IS NULL")
    suspend fun getAllOnce(): List<DeckEntity>

    @Query("SELECT * FROM decks WHERE deletedAt IS NULL")
    fun observeAllNonDeletedRaw(): Flow<List<DeckEntity>>

    @Query("SELECT * FROM decks WHERE id IN (:deckIds)")
    suspend fun getByIds(deckIds: List<String>): List<DeckEntity>

    @Query("""
        SELECT d.*,
               COUNT(c.id) AS totalCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS knownCards,
               COALESCE(SUM(CASE WHEN c.status = 'RELEARNING' OR c.status = 'LEARNING' THEN 1 ELSE 0 END), 0) AS difficultCards,
               COALESCE(top.name, crs.name, prog.name, cat.name) AS categoryName,
               (SELECT COUNT(*) FROM decks sd WHERE sd.parentDeckId = d.id AND sd.deletedAt IS NULL) AS subdeckCount,
               COALESCE(SUM(CASE WHEN c.status = 'NEW' THEN 1 ELSE 0 END), 0) AS newCards,
               COALESCE(SUM(CASE WHEN c.status IN ('LEARNING', 'RELEARNING') THEN 1 ELSE 0 END), 0) AS learningCards,
               COALESCE(SUM(CASE WHEN c.status = 'REVIEW' THEN 1 ELSE 0 END), 0) AS reviewCards,
               prog.name AS programName,
               crs.name AS courseName,
               top.name AS topicName
        FROM decks d
        LEFT JOIN cards c ON c.deckId = d.id AND c.deletedAt IS NULL
        LEFT JOIN categories cat ON cat.id = d.categoryId AND cat.deletedAt IS NULL
        LEFT JOIN categories prog ON prog.id = d.programCategoryId AND prog.deletedAt IS NULL
        LEFT JOIN categories crs ON crs.id = d.courseCategoryId AND crs.deletedAt IS NULL
        LEFT JOIN categories top ON top.id = d.topicCategoryId AND top.deletedAt IS NULL
        WHERE d.deletedAt IS NULL
          AND (d.title LIKE '%' || :query || '%'
           OR d.description LIKE '%' || :query || '%'
           OR d.sourceUrl LIKE '%' || :query || '%'
           OR cat.name LIKE '%' || :query || '%'
           OR prog.name LIKE '%' || :query || '%'
           OR crs.name LIKE '%' || :query || '%'
           OR top.name LIKE '%' || :query || '%')
        GROUP BY d.id
        ORDER BY d.isFavorite DESC, d.title ASC
    """)
    suspend fun searchDecks(query: String): List<DeckWithStats>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(deck: DeckEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(decks: List<DeckEntity>)

    @Update
    suspend fun updateAll(decks: List<DeckEntity>)

    @Query("UPDATE decks SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET parentDeckId = :parentDeckId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setParentDeck(id: String, parentDeckId: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET sortOrder = :sortOrder, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateSortOrder(id: String, sortOrder: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET activityClearedAt = :clearedAt WHERE deletedAt IS NULL AND lastStudiedAt IS NOT NULL")
    suspend fun clearStudyActivityDisplay(clearedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET isFavorite = :isFavorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, isFavorite: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET isPinned = :isPinned, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setPinned(id: String, isPinned: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET isArchived = :isArchived, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setArchived(id: String, isArchived: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET categoryId = :categoryId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun assignCategory(id: String, categoryId: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("""
        UPDATE decks
        SET categoryId = :categoryId,
            programCategoryId = :programCategoryId,
            courseCategoryId = :courseCategoryId,
            topicCategoryId = :topicCategoryId,
            updatedAt = :updatedAt
        WHERE id = :id
    """)
    suspend fun assignAcademicCategorization(
        id: String,
        categoryId: String?,
        programCategoryId: String?,
        courseCategoryId: String?,
        topicCategoryId: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE decks SET categoryId = NULL, updatedAt = :updatedAt WHERE categoryId = :categoryId")
    suspend fun clearCategoryFromDecks(categoryId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET programCategoryId = NULL, updatedAt = :updatedAt WHERE programCategoryId = :categoryId")
    suspend fun clearProgramCategoryFromDecks(categoryId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET courseCategoryId = NULL, updatedAt = :updatedAt WHERE courseCategoryId = :categoryId")
    suspend fun clearCourseCategoryFromDecks(categoryId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET topicCategoryId = NULL, updatedAt = :updatedAt WHERE topicCategoryId = :categoryId")
    suspend fun clearTopicCategoryFromDecks(categoryId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE decks SET lastStudiedAt = :timestamp, updatedAt = :timestamp WHERE id = :id")
    suspend fun updateLastStudied(id: String, timestamp: Long? = System.currentTimeMillis())

    @Query("UPDATE decks SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun setDeletedAt(id: String, deletedAt: Long?)

    @Query("UPDATE decks SET deletedAt = :deletedAt WHERE parentDeckId = :parentDeckId")
    suspend fun setDeletedAtForParent(parentDeckId: String, deletedAt: Long?)

    @Query("DELETE FROM decks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM decks WHERE id IN (:deckIds)")
    suspend fun deleteByIds(deckIds: List<String>)

    @Query("DELETE FROM decks WHERE deletedAt IS NOT NULL")
    suspend fun permanentlyDeleteAllTrashed(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(decks: List<DeckEntity>)

    @Query("DELETE FROM decks")
    suspend fun deleteAll()

    @Query("SELECT MAX(updatedAt) FROM decks WHERE deletedAt IS NULL")
    suspend fun getLatestUpdatedAt(): Long?
}
