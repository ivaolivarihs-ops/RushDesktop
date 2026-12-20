package com.rush.flashcards.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.rush.flashcards.data.local.entity.FsrsParameterSetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FsrsParameterSetDao {
    @Query("SELECT * FROM fsrs_parameter_sets ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<FsrsParameterSetEntity>>

    @Query("SELECT * FROM fsrs_parameter_sets ORDER BY createdAt ASC")
    suspend fun getAllOnce(): List<FsrsParameterSetEntity>

    @Query("SELECT * FROM fsrs_parameter_sets WHERE isActive = 1 ORDER BY activatedAt DESC, createdAt DESC LIMIT 1")
    suspend fun getActiveOnce(): FsrsParameterSetEntity?

    @Query("SELECT * FROM fsrs_parameter_sets WHERE parameterSetId = :parameterSetId LIMIT 1")
    suspend fun getByIdOnce(parameterSetId: String): FsrsParameterSetEntity?

    /** Insert only when parameterSetId does not already exist so historical sets are never overwritten. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(parameterSet: FsrsParameterSetEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(parameterSets: List<FsrsParameterSetEntity>)

    @Query("UPDATE fsrs_parameter_sets SET isActive = 0 WHERE parameterSetId != :activeId AND isActive = 1")
    suspend fun deactivateAllExcept(activeId: String)

    @Query("UPDATE fsrs_parameter_sets SET isActive = 1, activatedAt = :activatedAt WHERE parameterSetId = :parameterSetId")
    suspend fun markActive(parameterSetId: String, activatedAt: Long)

    @Transaction
    suspend fun activateExclusively(parameterSetId: String, activatedAt: Long = System.currentTimeMillis()) {
        deactivateAllExcept(parameterSetId)
        markActive(parameterSetId, activatedAt)
    }
}
