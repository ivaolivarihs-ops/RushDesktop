package com.rush.flashcards

import com.rush.flashcards.data.export.ApkgPackageManager
import com.rush.flashcards.data.export.ImportedApkgRevLog
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.DeckOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ApkgDifficultyAndHierarchyTest {

    @Test
    fun `inferCramDifficulty maps Anki revlog ratings accurately`() {
        fun rev(rating: ReviewRating) = ImportedApkgRevLog(
            reviewedAtMs = 1797000000000L,
            rating = rating,
            previousIntervalDays = 1.0,
            newIntervalDays = 4.0,
            difficultyAfter = 4.0,
            stabilityAfter = 4.0
        )

        assertEquals(
            CramDifficulty.EASY,
            ApkgPackageManager.inferCramDifficulty(
                includeProgress = true,
                cardStatus = CardStatus.REVIEW,
                intervalDays = 10.0,
                fsrsDifficulty = 3.0,
                reviewCount = 3,
                lapses = 0,
                revLogs = listOf(rev(ReviewRating.GOOD), rev(ReviewRating.EASY))
            )
        )

        assertEquals(
            CramDifficulty.DIFFICULT,
            ApkgPackageManager.inferCramDifficulty(
                includeProgress = true,
                cardStatus = CardStatus.RELEARNING,
                intervalDays = 0.01,
                fsrsDifficulty = 7.5,
                reviewCount = 4,
                lapses = 1,
                revLogs = listOf(rev(ReviewRating.GOOD), rev(ReviewRating.AGAIN))
            )
        )

        assertEquals(
            CramDifficulty.MODERATE,
            ApkgPackageManager.inferCramDifficulty(
                includeProgress = true,
                cardStatus = CardStatus.REVIEW,
                intervalDays = 3.0,
                fsrsDifficulty = 5.5,
                reviewCount = 2,
                lapses = 0,
                revLogs = listOf(rev(ReviewRating.HARD))
            )
        )

        assertEquals(
            CramDifficulty.MODERATE,
            ApkgPackageManager.inferCramDifficulty(
                includeProgress = true,
                cardStatus = CardStatus.REVIEW,
                intervalDays = 4.0,
                fsrsDifficulty = 4.5,
                reviewCount = 2,
                lapses = 0,
                revLogs = listOf(rev(ReviewRating.GOOD))
            )
        )
    }

    @Test
    fun `parseCardDataFsrs extracts difficulty and stability from Anki FSRS data json`() {
        val parsed = ApkgPackageManager.parseCardDataFsrs("{\"s\":18.75,\"d\":2.9,\"dr\":0.9}")
        assertNotNull(parsed)
        assertEquals(2.9, parsed!!.first, 0.001)
        assertEquals(18.75, parsed.second!!, 0.001)
    }

    @Test
    fun `computeHierarchicalDeckStats aggregates direct cards, subdecks, and nested subdecks without double counting`() {
        val cat = CategoryEntity(id = "cat-1", name = "Medicine")
        val mainDeck = DeckEntity(id = "main", title = "Anatomy", isMainDeck = true, categoryId = "cat-1")
        val subDeck = DeckEntity(id = "sub", title = "Upper Limb", parentDeckId = "main", isMainDeck = true)
        val nestedDeck = DeckEntity(id = "nested", title = "Brachial Plexus", parentDeckId = "sub", isMainDeck = false)

        val cards = listOf(
            CardEntity(id = "c1", deckId = "main", front = "Q1", back = "A1", status = CardStatus.REVIEW),
            CardEntity(id = "c2", deckId = "sub", front = "Q2", back = "A2", status = CardStatus.LEARNING),
            CardEntity(id = "c3", deckId = "nested", front = "Q3", back = "A3", status = CardStatus.REVIEW),
            CardEntity(id = "c4", deckId = "nested", front = "Q4", back = "A4", status = CardStatus.NEW)
        )

        val stats = DeckOrganizer.computeHierarchicalDeckStats(
            allDecks = listOf(mainDeck, subDeck, nestedDeck),
            allCards = cards,
            allCategories = listOf(cat)
        )

        val mainStats = stats["main"]!!
        assertEquals(4, mainStats.totalCards)
        assertEquals(2, mainStats.knownCards)
        assertEquals(1, mainStats.difficultCards)
        assertEquals(50, DeckOrganizer.completionPercent(mainStats.totalCards, mainStats.knownCards))

        val subStats = stats["sub"]!!
        assertEquals(3, subStats.totalCards)
        assertEquals(1, subStats.knownCards)

        // Simulate reviewing c4 in nestedDeck -> becomes REVIEW; main deck updates automatically
        val updatedCards = cards.map {
            if (it.id == "c4") it.copy(status = CardStatus.REVIEW) else it
        }
        val updatedStats = DeckOrganizer.computeHierarchicalDeckStats(
            allDecks = listOf(mainDeck, subDeck, nestedDeck),
            allCards = updatedCards,
            allCategories = listOf(cat)
        )
        val updatedMain = updatedStats["main"]!!
        assertEquals(4, updatedMain.totalCards)
        assertEquals(3, updatedMain.knownCards)
        assertEquals(75, DeckOrganizer.completionPercent(updatedMain.totalCards, updatedMain.knownCards))
    }
}
