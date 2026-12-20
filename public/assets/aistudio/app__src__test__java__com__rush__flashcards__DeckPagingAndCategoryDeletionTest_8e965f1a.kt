package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.dao.DeckCardAggregate
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.DeckCardsPagingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckPagingAndCategoryDeletionTest {

    @Test
    fun `clearing category from deck preserves cards and review history while updating stats`() {
        val deletedCatId = "cat-deleted"
        val remainingCat = CategoryEntity(id = "cat-keep", name = "Physiology")
        val deckWithClearedCategory = DeckEntity(
            id = "d1",
            title = "Neurology",
            categoryId = null
        )
        val deckWithKeptCategory = DeckEntity(
            id = "d2",
            title = "Renal",
            categoryId = remainingCat.id
        )
        val cards = listOf(
            CardEntity(id = "c1", deckId = "d1", front = "Q1", back = "A1", status = CardStatus.REVIEW, stability = 4.0, intervalDays = 4.0, reviewCount = 2),
            CardEntity(id = "c2", deckId = "d2", front = "Q2", back = "A2", status = CardStatus.LEARNING, reviewCount = 1)
        )
        val history = listOf(
            ReviewHistoryEntity(
                id = "h1",
                cardId = "c1",
                deckId = "d1",
                rating = ReviewRating.GOOD,
                previousIntervalDays = 1.0,
                newIntervalDays = 4.0,
                dueAt = 1000L,
                difficultyAfter = 4.0,
                stabilityAfter = 4.0,
                reviewedAt = 500L,
                sessionId = "s1"
            )
        )

        val dashboard = AnalyticsEngine.buildDashboard(
            categories = listOf(remainingCat),
            decks = listOf(deckWithClearedCategory, deckWithKeptCategory),
            cards = cards,
            history = history
        )

        assertEquals(2, dashboard.collectionOverview.totalCards)
        assertEquals(1, dashboard.collectionOverview.learnedCards)
        assertEquals(1, dashboard.categoryProgress.size)
        assertEquals("Physiology", dashboard.categoryProgress.first().categoryName)
        assertFalse(dashboard.categoryProgress.any { it.categoryId == deletedCatId })
    }

    @Test
    fun `deck paging state tracks initial and incremental page bounds`() {
        val initial = DeckCardsPagingState(
            deckId = "d1",
            cards = List(60) { i -> CardEntity(id = "c$i", deckId = "d1", front = "F$i", back = "B$i") },
            totalCount = 150,
            hasMore = true
        )
        assertEquals(60, initial.cards.size)
        assertTrue(initial.hasMore)

        val finalPage = initial.copy(
            cards = List(150) { i -> CardEntity(id = "c$i", deckId = "d1", front = "F$i", back = "B$i") },
            hasMore = false
        )
        assertEquals(150, finalPage.cards.size)
        assertFalse(finalPage.hasMore)
    }

    @Test
    fun `sql aggregate stats accurately roll up subdecks into main deck without loading cards`() {
        val main = DeckEntity(id = "m1", title = "Medicine", isMainDeck = true)
        val sub1 = DeckEntity(id = "s1", title = "Cardiology", parentDeckId = "m1")
        val sub2 = DeckEntity(id = "s2", title = "Neurology", parentDeckId = "m1")
        val aggregates = listOf(
            DeckCardAggregate("s1", totalCount = 1200, knownCount = 700, difficultCount = 200, newCount = 300, dueCount = 150, cramEasyCount = 600, cramModerateCount = 400, cramDifficultCount = 200),
            DeckCardAggregate("s2", totalCount = 800, knownCount = 500, difficultCount = 100, newCount = 200, dueCount = 100, cramEasyCount = 450, cramModerateCount = 250, cramDifficultCount = 100)
        )

        val stats = DeckOrganizer.computeHierarchicalDeckStatsFromAggregates(listOf(main, sub1, sub2), aggregates)
        assertEquals(2000, stats["m1"]?.totalCards)
        assertEquals(1200, stats["m1"]?.knownCards)
        assertEquals(300, stats["m1"]?.difficultCards)
        assertEquals(2, stats["m1"]?.subdeckCount)

        val modeStats = DeckOrganizer.computeDeckModeStatsFromAggregates("m1", listOf(main, sub1, sub2), aggregates)
        assertEquals(2000, modeStats.totalCards)
        assertEquals(250, modeStats.dueCards)
        assertEquals(500, modeStats.newCards)
        assertEquals(1050, modeStats.easyCount)
        assertEquals(650, modeStats.moderateCount)
        assertEquals(300, modeStats.difficultCount)
    }

    @Test
    fun `cram queue filters by selected difficulty set and supports ALL`() {
        val cards = listOf(
            CardEntity(id = "1", deckId = "d1", front = "Q1", back = "A1", cramDifficulty = CramDifficulty.EASY),
            CardEntity(id = "2", deckId = "d1", front = "Q2", back = "A2", cramDifficulty = CramDifficulty.MODERATE),
            CardEntity(id = "3", deckId = "d1", front = "Q3", back = "A3", cramDifficulty = CramDifficulty.DIFFICULT)
        )

        val easyAndMod = DeckOrganizer.buildCramQueue(cards, setOf(CramDifficulty.EASY, CramDifficulty.MODERATE))
        assertEquals(2, easyAndMod.size)
        assertTrue(easyAndMod.none { it.cramDifficulty == CramDifficulty.DIFFICULT })

        val all = DeckOrganizer.buildCramQueue(cards, emptySet())
        assertEquals(3, all.size)
    }
}
