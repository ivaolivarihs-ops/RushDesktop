package com.rush.flashcards.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.rush.flashcards.data.local.entity.SyncRecordStateEntity

@Dao
interface SyncRecordStateDao {
    @Query("SELECT * FROM sync_record_state")
    suspend fun getAllOnce(): List<SyncRecordStateEntity>

    @Query("SELECT COUNT(*) FROM sync_record_state")
    suspend fun countOnce(): Int

    @Upsert
    suspend fun upsertAll(entries: List<SyncRecordStateEntity>)

    @Query("DELETE FROM sync_record_state")
    suspend fun clearAll()
}
