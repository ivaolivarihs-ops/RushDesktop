package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.ReviewRating

interface StudyEventHook {
    suspend fun onCardReviewed(card: CardEntity, rating: ReviewRating)
    suspend fun onSessionCompleted(deckId: String, reviewedCount: Int)
}

object NoOpStudyEventHook : StudyEventHook {
    override suspend fun onCardReviewed(card: CardEntity, rating: ReviewRating) = Unit
    override suspend fun onSessionCompleted(deckId: String, reviewedCount: Int) = Unit
}
