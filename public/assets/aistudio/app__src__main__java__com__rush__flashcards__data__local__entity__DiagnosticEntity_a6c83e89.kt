package com.rush.flashcards.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "diagnostic_assessments",
    indices = [
        Index("status"),
        Index("completedAt"),
        Index("startedAt")
    ]
)
data class DiagnosticAssessmentEntity(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val completedAt: Long? = null,
    val status: DiagnosticAssessmentStatus = DiagnosticAssessmentStatus.IN_PROGRESS,
    val currentQuestionIndex: Int = 0,
    val totalQuestions: Int = 0,
    val correctCount: Int = 0,
    val incorrectCount: Int = 0,
    val unansweredCount: Int = 0,
    val accuracyPercent: Int = 0,
    val difficultCount: Int = 0,
    val moderateCount: Int = 0,
    val neverTakenCount: Int = 0,
    val discoveredCategorizedCount: Int = 0,
    val discoveredUncategorizedCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val updatedAt: Long = startedAt
)

@Serializable
@Entity(
    tableName = "diagnostic_question_results",
    foreignKeys = [
        ForeignKey(
            entity = DiagnosticAssessmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("assessmentId"),
        Index("cardId"),
        Index("sourceDeckId"),
        Index("categoryIdSnapshot"),
        Index(value = ["assessmentId", "orderIndex"])
    ]
)
data class DiagnosticQuestionResultEntity(
    @PrimaryKey val id: String,
    val assessmentId: String,
    val orderIndex: Int,
    val cardId: String,
    val sourceDeckId: String,
    val sourceDeckTitleSnapshot: String,
    val questionTextSnapshot: String,
    val choicesJsonSnapshot: String,
    val correctAnswerSnapshot: String,
    val rationaleSnapshot: String = "",
    val selectedAnswer: String? = null,
    val isCorrect: Boolean = false,
    val isUnanswered: Boolean = false,
    val responseTimeMs: Long = 0L,
    val classificationSnapshot: DiagnosticClassification = DiagnosticClassification.MODERATE,
    val categoryIdSnapshot: String? = null,
    val categoryNameSnapshot: String? = null,
    val wasPreviouslyAttempted: Boolean = false,
    val previousDiagnosticAppearances: Int = 0,
    val wasAutoCategorized: Boolean = false,
    val needsManualCategorization: Boolean = false,
    val questionStartedAt: Long? = null,
    val questionDeadlineAt: Long? = null,
    val answeredAt: Long? = null
)
