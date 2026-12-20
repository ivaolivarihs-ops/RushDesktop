package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class CardSide { FRONT, BACK }

@Serializable
@Entity(
    tableName = "card_images",
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["id"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("cardId")]
)
data class CardImageEntity(
    @PrimaryKey val id: String,
    val cardId: String,
    val side: CardSide,
    val fileName: String,
    val mimeType: String = "image/webp",
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
