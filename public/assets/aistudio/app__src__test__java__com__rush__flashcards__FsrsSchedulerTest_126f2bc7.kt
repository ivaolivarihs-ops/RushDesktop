package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.SchedulingSettings
import org.junit.Assert.*
import org.junit.Test

class FsrsSchedulerTest {
    private val settings = SchedulingSettings()

    @Test
    fun `new card produces ascending intervals across Again, Hard, Good, Easy`() {
        val card = CardEntity(id = "c1", deckId = "d1", front = "Q", back = "A", status = CardStatus.NEW)
        val previews = FsrsScheduler.previewAll(card, settings, nowMs = 1_000_000L)

        val again = previews[ReviewRating.AGAIN]!!.intervalDays
        val hard = previews[ReviewRating.HARD]!!.intervalDays
        val good = previews[ReviewRating.GOOD]!!.intervalDays
        val easy = previews[ReviewRating.EASY]!!.intervalDays

        assertTrue(again <= hard)
        assertTrue(hard <= good)
        assertTrue(good < easy)
    }

    @Test
    fun `graduated card adapts stability and increases interval on Good`() {
        val card = CardEntity(
            id = "c1",
            deckId = "d1",
            front = "Q",
            back = "A",
            status = CardStatus.REVIEW,
            difficulty = 5.0,
            stability = 4.0,
            intervalDays = 4.0,
            reviewCount = 3,
            lastReviewedAt = 0L
        )
        val fourDaysMs = 4L * 86_400_000L
        val goodOutcome = FsrsScheduler.schedule(card, ReviewRating.GOOD, settings, nowMs = fourDaysMs)
        assertTrue(goodOutcome.intervalDays > card.intervalDays)
        assertTrue(goodOutcome.updatedCard.stability > card.stability)
    }

    @Test
    fun `lapsing on a review card moves it to relearning`() {
        val card = CardEntity(
            id = "c1",
            deckId = "d1",
            front = "Q",
            back = "A",
            status = CardStatus.REVIEW,
            difficulty = 5.0,
            stability = 10.0,
            intervalDays = 10.0,
            reviewCount = 4,
            lastReviewedAt = 0L
        )
        val outcome = FsrsScheduler.schedule(card, ReviewRating.AGAIN, settings, nowMs = 10L * 86_400_000L)
        assertEquals(CardStatus.RELEARNING, outcome.updatedCard.status)
        assertEquals(1, outcome.updatedCard.lapses)
    }
}
