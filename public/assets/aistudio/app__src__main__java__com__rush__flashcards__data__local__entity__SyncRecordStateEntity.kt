package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * Tracks the last mutually synchronized ancestor state for every record
 * so Android and Windows can perform safe three-way merges and detect genuine conflicts.
 */
@Entity(
    tableName = "sync_record_state",
    primaryKeys = ["entityType", "entityId"],
    indices = [
        Index(value = ["entityType"]),
        Index(value = ["lastSyncedAt"])
    ]
)
data class SyncRecordStateEntity(
    val entityType: String,
    val entityId: String,
    val baseUpdatedAt: Long = 0L,
    val baseDeletedAt: Long? = null,
    val baseContentHash: String = "",
    val lastSyncedAt: Long = 0L
)
