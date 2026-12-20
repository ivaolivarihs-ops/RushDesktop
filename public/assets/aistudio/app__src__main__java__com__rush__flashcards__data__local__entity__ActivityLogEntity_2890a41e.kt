package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import java.util.UUID

enum class ActivityType(val label: String) {
    CARD_ADDED("Flashcard Added"),
    CARD_EDITED("Flashcard Edited"),
    CARD_DELETED("Flashcard Deleted"),
    CARD_MOVED("Flashcard Moved"),
    DECK_CREATED("Deck Created"),
    SUBDECK_CREATED("Subdeck Created"),
    DECK_MOVED("Deck Moved"),
    DECK_RENAMED("Deck Renamed"),
    IMPORTED("Flashcards Imported"),
    APKG_IMPORTED("APKG Imported"),
    APKG_EXPORTED("APKG Exported"),
    BACKUP_SYNCED("Backup / Sync Completed")
}

@Serializable
@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: ActivityType,
    val itemName: String,
    val deckId: String? = null,
    val deckPath: String? = null,
    val details: String = "",
    val timestamp: Long = System.currentTimeMillis()
)
