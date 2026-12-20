package com.rush.flashcards

import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.StudyCardFilter
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.SchedulingSettings
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

class DeckOrganizerTest {

    @Test
    fun `buildStudyQueue excludes future cards until due and prioritizes due before new`() {
        val now = 1_000_000L
        val futureCard = CardEntity(id = "1", deckId = "d", front = "F", back = "A", status = CardStatus.REVIEW, dueAt = now + 500_000L)
        val newCard = CardEntity(id = "2", deckId = "d", front = "N", back = "A", status = CardStatus.NEW)
        val dueCard = CardEntity(id = "3", deckId = "d", front = "D", back = "A", status = CardStatus.RELEARNING, dueAt = now - 10_000L)

        val queue = DeckOrganizer.buildStudyQueue(listOf(futureCard, newCard, dueCard), nowMs = now)
        assertEquals(listOf("3", "2"), queue.map { it.id })
        assertEquals(now + 500_000L, DeckOrganizer.nextDueTimestamp(listOf(futureCard, newCard, dueCard), nowMs = now))

        // Once the scheduled interval expires, the card becomes due for review
        val queueAfter = DeckOrganizer.buildStudyQueue(listOf(futureCard), nowMs = now + 500_000L)
        assertEquals(listOf("1"), queueAfter.map { it.id })
    }

    @Test
    fun `sortDecks places pinned and favorite decks first`() {
        val d1 = DeckWithStats(DeckEntity("1", "Alpha", isFavorite = false), 10, 2, 1, null)
        val d2 = DeckWithStats(DeckEntity("2", "Zeta", isFavorite = true), 10, 5, 0, null)

        val sorted = DeckOrganizer.sortDecks(listOf(d1, d2), DeckOrganizer.DeckSortMode.PINNED_AND_FAVORITES)
        assertEquals("2", sorted.first().deck.id)
    }

    @Test
    fun `buildCombinedMainDeckQueue includes cards from every subdeck without duplicates`() {
        val subA = listOf(
            CardEntity(id = "a1", deckId = "subA", front = "A1", back = "1"),
            CardEntity(id = "a2", deckId = "subA", front = "A2", back = "2")
        )
        val subB = listOf(
            CardEntity(id = "b1", deckId = "subB", front = "B1", back = "3"),
            CardEntity(id = "b2", deckId = "subB", front = "B2", back = "4")
        )
        val duplicateRef = CardEntity(id = "a1", deckId = "subC", front = "A1", back = "1")

        val queue = DeckOrganizer.buildCombinedMainDeckQueue(
            cardsBySubdeck = mapOf("subA" to subA, "subB" to subB, "subC" to listOf(duplicateRef)),
            nowMs = 1_000_000L,
            random = Random(42)
        )

        assertEquals(4, queue.size)
        assertEquals(setOf("a1", "a2", "b1", "b2"), queue.map { it.id }.toSet())
    }

    @Test
    fun `nested deck hierarchy collects descendants breadcrumbs and prevents cycles`() {
        val nursing = DeckEntity(id = "d1", title = "NURSING", isMainDeck = true)
        val cardio = DeckEntity(id = "d2", title = "Cardiovascular", parentDeckId = "d1")
        val diseases = DeckEntity(id = "d3", title = "Diseases", parentDeckId = "d2")
        val hallmark = DeckEntity(id = "d4", title = "Hallmark Signs", parentDeckId = "d3")
        val allDecks = listOf(nursing, cardio, diseases, hallmark)

        assertEquals(listOf("d1", "d2", "d3", "d4"), DeckOrganizer.collectDescendantDeckIds("d1", allDecks))
        assertEquals(listOf("d3", "d4"), DeckOrganizer.collectDescendantDeckIds("d3", allDecks))
        assertEquals(listOf("NURSING", "Cardiovascular", "Diseases", "Hallmark Signs"), DeckOrganizer.buildBreadcrumbs("d4", allDecks).map { it.title })
        assertTrue(DeckOrganizer.wouldCreateCycle("d1", "d4", allDecks))
        assertTrue(DeckOrganizer.wouldCreateCycle("d2", "d2", allDecks))
        assertFalse(DeckOrganizer.wouldCreateCycle("d4", "d1", allDecks))
    }

    @Test
    fun `combined recursive queue and mode stats aggregate all descendant levels without duplicates`() {
        val d1 = DeckEntity(id = "d1", title = "NURSING")
        val d2 = DeckEntity(id = "d2", title = "Cardio", parentDeckId = "d1")
        val d3 = DeckEntity(id = "d3", title = "Hallmark", parentDeckId = "d2")
        val allDecks = listOf(d1, d2, d3)

        val c1 = CardEntity(id = "c1", deckId = "d1", front = "Q1", back = "A1", cramDifficulty = CramDifficulty.EASY)
        val c2 = CardEntity(id = "c2", deckId = "d2", front = "Q2", back = "A2", cramDifficulty = CramDifficulty.MODERATE)
        val c3 = CardEntity(id = "c3", deckId = "d3", front = "Q3", back = "A3", cramDifficulty = CramDifficulty.DIFFICULT)

        val queue = DeckOrganizer.buildCombinedRecursiveQueue(
            rootDeckId = "d1",
            allDecks = allDecks,
            cardsByDeck = mapOf("d1" to listOf(c1), "d2" to listOf(c2), "d3" to listOf(c3)),
            random = Random(7)
        )
        assertEquals(3, queue.size)
        assertEquals(setOf("c1", "c2", "c3"), queue.map { it.id }.toSet())

        val stats = DeckOrganizer.computeDeckModeStats("d1", allDecks, listOf(c1, c2, c3))
        assertEquals(1, stats.childDeckCount)
        assertEquals(2, stats.totalDescendantDecks)
        assertEquals(3, stats.totalCards)
        assertEquals(1, stats.easyCount)
        assertEquals(1, stats.moderateCount)
        assertEquals(1, stats.difficultCount)
    }

    @Test
    fun `cram difficulty is automatically derived from RECALL FSRS performance and unclassified for new cards`() {
        val newCard = CardEntity(id = "0", deckId = "d", front = "New", back = "Card")
        assertEquals(CramDifficulty.NONE, FsrsScheduler.classifyRecallDifficulty(newCard))

        val settings = SchedulingSettings()
        val againCard = FsrsScheduler.schedule(newCard.copy(id = "1"), ReviewRating.AGAIN, settings, nowMs = 1_000_000L).updatedCard
        assertEquals(CramDifficulty.DIFFICULT, againCard.cramDifficulty)

        val goodOnce = FsrsScheduler.schedule(newCard.copy(id = "2"), ReviewRating.GOOD, settings, nowMs = 1_000_000L).updatedCard
        assertEquals(CramDifficulty.MODERATE, goodOnce.cramDifficulty)

        val easyCard = FsrsScheduler.schedule(newCard.copy(id = "3"), ReviewRating.EASY, settings, nowMs = 1_000_000L).updatedCard
        assertEquals(CramDifficulty.EASY, easyCard.cramDifficulty)

        val onlyDiff = DeckOrganizer.buildCramQueue(listOf(easyCard, againCard, goodOnce), CramDifficulty.DIFFICULT, Random(1))
        assertEquals(listOf("1"), onlyDiff.map { it.id })
        assertTrue(easyCard.intervalDays > againCard.intervalDays)
    }

    @Test
    fun `formatInterval formats seconds, minutes, days, and weeks`() {
        assertEquals("30s", FsrsScheduler.formatInterval(30.0 / 86400.0))
        assertEquals("10m", FsrsScheduler.formatInterval(10.0 / 1440.0))
        assertEquals("3d", FsrsScheduler.formatInterval(3.0))
        assertEquals("2w", FsrsScheduler.formatInterval(14.0))
    }

    @Test
    fun `buildHeatmapCounts aggregates review timestamps by local date`() {
        val zone = ZoneId.of("UTC")
        val day1Morning = LocalDate.of(2026, 3, 10).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val day1Evening = LocalDate.of(2026, 3, 10).atTime(20, 30).atZone(zone).toInstant().toEpochMilli()
        val day2Noon = LocalDate.of(2026, 3, 11).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val counts = DeckOrganizer.buildHeatmapCounts(
            timestamps = listOf(day1Morning, day1Evening, day2Noon),
            zoneId = zone
        )

        assertEquals(2, counts[LocalDate.of(2026, 3, 10)])
        assertEquals(1, counts[LocalDate.of(2026, 3, 11)])
    }

    @Test
    fun `computeYearlyHeatmapStats calculates yearly active days, total studied, and streak`() {
        val today = LocalDate.of(2026, 12, 12)
        val counts = mapOf(
            LocalDate.of(2025, 11, 10) to 12,
            LocalDate.of(2025, 11, 11) to 8,
            LocalDate.of(2026, 12, 10) to 5,
            LocalDate.of(2026, 12, 11) to 10,
            LocalDate.of(2026, 12, 12) to 15
        )

        val stats2026 = DeckOrganizer.computeYearlyHeatmapStats(
            dailyCounts = counts,
            selectedYear = 2026,
            totalCardsInCollection = 140,
            today = today
        )
        assertEquals(2026, stats2026.year)
        assertEquals(140, stats2026.totalCardsInCollection)
        assertEquals(3, stats2026.activeStudyDays)
        assertEquals(3, stats2026.currentStreak)
        assertEquals(30, stats2026.cardsStudiedInYear)

        val stats2025 = DeckOrganizer.computeYearlyHeatmapStats(
            dailyCounts = counts,
            selectedYear = 2025,
            totalCardsInCollection = 140,
            today = today
        )
        assertEquals(2025, stats2025.year)
        assertEquals(2, stats2025.activeStudyDays)
        assertEquals(20, stats2025.cardsStudiedInYear)
    }

    @Test
    fun `computeDeckModeStats and computeHierarchicalDeckStats track new learning and review indicators`() {
        val deck = DeckEntity(id = "d1", title = "Pharmacology")
        val child = DeckEntity(id = "d2", title = "Autonomic", parentDeckId = "d1")
        val cards = listOf(
            CardEntity(id = "c1", deckId = "d1", front = "Q1", back = "A1", status = CardStatus.NEW, cardType = CardType.BASIC),
            CardEntity(id = "c2", deckId = "d1", front = "Q2", back = "A2", status = CardStatus.LEARNING, cardType = CardType.BASIC),
            CardEntity(id = "c3", deckId = "d2", front = "Q3", back = "A3", status = CardStatus.RELEARNING, cardType = CardType.MULTIPLE_CHOICE),
            CardEntity(id = "c4", deckId = "d2", front = "Q4", back = "A4", status = CardStatus.REVIEW, cardType = CardType.MULTIPLE_CHOICE)
        )

        val modeStats = DeckOrganizer.computeDeckModeStats("d1", listOf(deck, child), cards)
        assertEquals(1, modeStats.newCards)
        assertEquals(2, modeStats.learningCards)
        assertEquals(1, modeStats.reviewCards)
        assertEquals(1, modeStats.newCardsFor(StudyCardFilter.FLASHCARDS))
        assertEquals(1, modeStats.learningCardsFor(StudyCardFilter.FLASHCARDS))
        assertEquals(0, modeStats.reviewCardsFor(StudyCardFilter.FLASHCARDS))
        assertEquals(0, modeStats.newCardsFor(StudyCardFilter.MCQ))
        assertEquals(1, modeStats.learningCardsFor(StudyCardFilter.MCQ))
        assertEquals(1, modeStats.reviewCardsFor(StudyCardFilter.MCQ))

        val hierarchical = DeckOrganizer.computeHierarchicalDeckStats(listOf(deck, child), cards, emptyList())
        val parentRow = hierarchical.getValue("d1")
        assertEquals(4, parentRow.totalCards)
        assertEquals(1, parentRow.newCards)
        assertEquals(2, parentRow.learningCards)
        assertEquals(1, parentRow.reviewCards)
    }

    @Test
    fun `buildDeckCategorizationLabel formats Program Course Topic path and falls back to legacy category`() {
        val program = CategoryEntity(id = "p1", name = "Medicine", level = CategoryLevel.PROGRAM)
        val course = CategoryEntity(id = "c1", name = "Pharmacology", parentCategoryId = "p1", level = CategoryLevel.COURSE)
        val topic = CategoryEntity(id = "t1", name = "Antibiotics", parentCategoryId = "c1", level = CategoryLevel.TOPIC)
        val legacy = CategoryEntity(id = "l1", name = "Anatomy")
        val catMap = listOf(program, course, topic, legacy).associateBy { it.id }

        val tieredDeck = DeckEntity(
            id = "d-tier",
            title = "Beta-Lactams",
            programCategoryId = "p1",
            courseCategoryId = "c1",
            topicCategoryId = "t1"
        )
        assertEquals("Medicine › Pharmacology › Antibiotics", DeckOrganizer.buildDeckCategorizationLabel(tieredDeck, catMap))

        val legacyDeck = DeckEntity(id = "d-leg", title = "Cranial Nerves", categoryId = "l1")
        assertEquals("Anatomy", DeckOrganizer.buildDeckCategorizationLabel(legacyDeck, catMap))
    }
}
