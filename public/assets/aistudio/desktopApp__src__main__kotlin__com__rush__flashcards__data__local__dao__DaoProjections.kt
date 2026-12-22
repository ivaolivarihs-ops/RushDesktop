package com.rush.flashcards.data.local.dao

import androidx.room.Embedded
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity

/**
 * Pure-JVM mirror of the three read-only Room projection data classes imported by DeckOrganizer.
 * Keeps Android CardDao/DeckDao (and Room KSP/runtime) completely out of the Windows Desktop build.
 */
data class CardStatProjection(
    val id: String,
    val deckId: String,
    val status: CardStatus,
    val cramDifficulty: CramDifficulty,
    val dueAt: Long?,
    val cardType: CardType = CardType.BASIC
)

data class DeckCardAggregate(
    val deckId: String,
    val totalCount: Int,
    val knownCount: Int,
    val difficultCount: Int,
    val newCount: Int,
    val dueCount: Int,
    val cramEasyCount: Int,
    val cramModerateCount: Int,
    val cramDifficultCount: Int,
    val flashcardCount: Int = 0,
    val flashcardNewCount: Int = 0,
    val flashcardDueCount: Int = 0,
    val flashcardCramEasyCount: Int = 0,
    val flashcardCramModerateCount: Int = 0,
    val flashcardCramDifficultCount: Int = 0,
    val mcqCount: Int = 0,
    val mcqNewCount: Int = 0,
    val mcqDueCount: Int = 0,
    val mcqCramEasyCount: Int = 0,
    val mcqCramModerateCount: Int = 0,
    val mcqCramDifficultCount: Int = 0,
    val learningCount: Int = 0,
    val reviewCount: Int = 0,
    val flashcardLearningCount: Int = 0,
    val mcqLearningCount: Int = 0,
    val flashcardReviewCount: Int = 0,
    val mcqReviewCount: Int = 0
)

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
