package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "cram_sessions",
    foreignKeys = [
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deckId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("deckId"),
        Index("status"),
        Index("completedAt"),
        Index(value = ["deckId", "difficultyFilterKey", "cardFilterKey", "status"])
    ]
)
data class CramSessionEntity(
    @PrimaryKey val id: String,
    val deckId: String,
    val difficultyFilterKey: String = "ALL",
    val cardFilterKey: String = StudyCardFilter.MCQ.name,
    val status: CramSessionStatus = CramSessionStatus.IN_PROGRESS,
    val currentIndex: Int = 0,
    val totalQuestions: Int = 0,
    val evaluatedCount: Int = 0,
    val correctCount: Int = 0,
    val wrongCount: Int = 0,
    val scoreOutOf100: Int = 0,
    val accuracyPercent: Int = 0,
    val cardIdsOrderJson: String = "[]",
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val updatedAt: Long = startedAt
)

@Serializable
@Entity(
    tableName = "cram_question_states",
    foreignKeys = [
        ForeignKey(
            entity = CramSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("sessionId"),
        Index("cardId"),
        Index(value = ["sessionId", "cardId"], unique = true)
    ]
)
data class CramQuestionStateEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val cardId: String,
    val orderIndex: Int = 0,
    val selectedChoiceLabel: String? = null,
    val isRationaleRevealed: Boolean = false,
    val evaluation: CramEvaluation? = null,
    val isSkipped: Boolean = false,
    val evaluatedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)
