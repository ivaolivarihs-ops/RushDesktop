package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "decks",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index("categoryId"),
        Index("programCategoryId"),
        Index("courseCategoryId"),
        Index("topicCategoryId"),
        Index("parentDeckId"),
        Index("isFavorite"),
        Index("isPinned"),
        Index("isArchived"),
        Index("lastStudiedAt"),
        Index("deletedAt")
    ]
)
data class DeckEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val categoryId: String? = null,
    val programCategoryId: String? = null,
    val courseCategoryId: String? = null,
    val topicCategoryId: String? = null,
    val parentDeckId: String? = null,
    val isMainDeck: Boolean = false,
    val coverIcon: String = "style",
    val sourceType: DeckSourceType = DeckSourceType.LOCAL,
    val sourceUrl: String? = null,
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val activityClearedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastStudiedAt: Long? = null,
    val deletedAt: Long? = null
)
