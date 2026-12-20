package com.rush.flashcards

import com.rush.flashcards.data.export.ApkgPackageManager
import com.rush.flashcards.data.local.dao.CardStatProjection
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.repository.ApkgDuplicatePreview
import com.rush.flashcards.data.repository.ApkgDuplicateStrategy
import com.rush.flashcards.data.repository.ApkgImportSummary
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.domain.DeckOrganizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkgCategoryAndDuplicateTest {

    @Test
    fun `category metadata round-trips assigned decks, cards, parent hierarchy and omits Uncategorized`() {
        val manager = ApkgPackageManager()
        val parentCat = CategoryEntity(id = "cat_root", name = "Medicine")
        val childCat = CategoryEntity(id = "cat1", name = "Clinical Rotations", parentCategoryId = "cat_root")
        val unrelatedCat = CategoryEntity(id = "cat_unused", name = "Pharmacology")
        val main = DeckEntity(id = "d1", title = "Medicine", isMainDeck = true)
        val sub = DeckEntity(id = "d2", title = "Cardiology", parentDeckId = "d1", categoryId = "cat1")
        val blankDeck = DeckEntity(id = "d3", title = "General", categoryId = null)
        val legacyDeck = DeckEntity(id = "d4", title = "Legacy", categoryId = "cat2")

        val mcqCard = CardEntity(
            id = "card1",
            deckId = "d2",
            front = "Most common murmur in AS?",
            back = "Crescendo-decrescendo systolic murmur",
            categoryId = "cat1"
        )

        val json = manager.buildCategoryMetaJson(
            decks = listOf(main, sub, blankDeck, legacyDeck),
            cardsByDeck = mapOf("d2" to listOf(mcqCard)),
            categoryNamesByDeckId = mapOf(
                "d2" to "Clinical Rotations",
                "d4" to "Uncategorized"
            ),
            cardsCategoryNamesByCardId = mapOf("card1" to "Clinical Rotations"),
            categoryDefinitions = listOf(parentCat, childCat, unrelatedCat)
        )

        val bundle = manager.parseExtendedCategoryMetaJson(json)
        assertTrue(bundle.hasCategorization)
        assertEquals("Clinical Rotations", bundle.deckCategories["Medicine::Cardiology"])
        assertNull(bundle.deckCategories["General"])
        assertNull(bundle.deckCategories["Legacy"])
        assertEquals(1, bundle.cardCategories.size)
        assertEquals("Clinical Rotations", bundle.cardCategories.first().categoryName)
        assertTrue(bundle.categories.any { it.name == "Medicine" })
        assertTrue(bundle.categories.any { it.name == "Clinical Rotations" && it.parentName == "Medicine" })
        assertFalse(bundle.categories.any { it.name == "Pharmacology" })
        assertNull(manager.buildCategoryMetaJson(listOf(blankDeck), emptyMap()))
        assertNull(
            manager.buildCategoryMetaJson(
                decks = listOf(blankDeck),
                cardsByDeck = emptyMap(),
                categoryNamesByDeckId = emptyMap(),
                cardsCategoryNamesByCardId = emptyMap(),
                categoryDefinitions = listOf(parentCat, unrelatedCat)
            )
        )
        assertTrue(manager.parseCategoryMetaJson(null).isEmpty())
    }

    @Test
    fun `duplicate strategies, categorization preview flags, and summary models expose all modes`() {
        val strategies = ApkgDuplicateStrategy.entries
        assertEquals(3, strategies.size)
        assertTrue(strategies.contains(ApkgDuplicateStrategy.KEEP_EXISTING))
        assertTrue(strategies.contains(ApkgDuplicateStrategy.IMPORT_SEPARATE))
        assertTrue(strategies.contains(ApkgDuplicateStrategy.UPDATE_EXISTING))

        val preview = ApkgDuplicatePreview(
            totalCards = 120,
            duplicateCount = 15,
            deckCount = 3,
            hasCategorizationMetadata = true,
            categorizedDeckCount = 2,
            categorizedCardCount = 40,
            noteCount = 4
        )
        assertEquals(15, preview.duplicateCount)
        assertTrue(preview.hasCategorizationMetadata)
        assertEquals(4, preview.noteCount)

        val summary = ApkgImportSummary(
            decksAdded = 1,
            cardsAdded = 105,
            duplicatesSkipped = 0,
            reviewsImported = 40,
            cardsUpdated = 15,
            categoriesRestored = 2,
            notesImported = 4
        )
        assertEquals(15, summary.cardsUpdated)
        assertEquals(2, summary.categoriesRestored)
        assertEquals(4, summary.notesImported)
    }

    @Test
    fun `projection stats match hierarchical deck and mode counts`() {
        val main = DeckEntity(id = "m1", title = "Science", isMainDeck = true)
        val sub = DeckEntity(id = "s1", title = "Biology", parentDeckId = "m1")
        val projections = listOf(
            CardStatProjection("c1", "s1", CardStatus.NEW, CramDifficulty.NONE, null),
            CardStatProjection("c2", "s1", CardStatus.REVIEW, CramDifficulty.EASY, 500L),
            CardStatProjection("c3", "s1", CardStatus.RELEARNING, CramDifficulty.DIFFICULT, 1500L)
        )

        val deckStats = DeckOrganizer.computeHierarchicalDeckStatsFromProjections(
            allDecks = listOf(main, sub),
            projections = projections,
            allCategories = emptyList()
        )
        assertEquals(3, deckStats["m1"]?.totalCards)
        assertEquals(1, deckStats["m1"]?.knownCards)
        assertEquals(1, deckStats["m1"]?.difficultCards)
        assertEquals(1, deckStats["m1"]?.subdeckCount)

        val modeStats = DeckOrganizer.computeDeckModeStatsFromProjections(
            rootDeckId = "s1",
            allDecks = listOf(main, sub),
            projections = projections,
            nowMs = 1000L
        )
        assertEquals(3, modeStats.totalCards)
        assertEquals(1, modeStats.dueCards)
        assertEquals(1, modeStats.newCards)
        assertEquals(1, modeStats.easyCount)
        assertEquals(1, modeStats.difficultCount)
    }

    @Test
    fun `analytics overview excludes new cards from learning percentage and omits Uncategorized`() {
        val cat = CategoryEntity(id = "cat1", name = "Anatomy")
        val deckWithCat = DeckEntity(id = "d1", title = "Bones", categoryId = "cat1")
        val deckNoCat = DeckEntity(id = "d2", title = "Misc", categoryId = null)

        val cards = listOf(
            CardEntity(id = "1", deckId = "d1", front = "F1", back = "B1", status = CardStatus.REVIEW, difficulty = 3.0, stability = 5.0, intervalDays = 5.0, reviewCount = 3),
            CardEntity(id = "2", deckId = "d1", front = "F2", back = "B2", status = CardStatus.REVIEW, difficulty = 3.5, stability = 4.0, intervalDays = 4.0, reviewCount = 2),
            CardEntity(id = "3", deckId = "d1", front = "F3", back = "B3", status = CardStatus.RELEARNING, difficulty = 8.0, reviewCount = 3, lapses = 2),
            CardEntity(id = "4", deckId = "d1", front = "F4", back = "B4", status = CardStatus.LEARNING, difficulty = 5.0, reviewCount = 1),
            CardEntity(id = "5", deckId = "d2", front = "F5", back = "B5", status = CardStatus.NEW, difficulty = 5.0)
        )

        val dashboard = AnalyticsEngine.buildDashboard(
            categories = listOf(cat),
            decks = listOf(deckWithCat, deckNoCat),
            cards = cards,
            history = emptyList()
        )

        val ov = dashboard.collectionOverview
        assertEquals(5, ov.totalCards)
        assertEquals(4, ov.eligibleCards)
        assertEquals(2, ov.learnedCards)
        assertEquals(1, ov.difficultCards)
        assertEquals(1, ov.needsReviewCards)
        assertEquals(1, ov.newCards)
        assertEquals(50, ov.overallLearningPercent)

        assertEquals(1, dashboard.categoryProgress.size)
        assertEquals("Anatomy", dashboard.categoryProgress.first().categoryName)
        assertFalse(dashboard.categoryProgress.any { it.categoryName.equals("Uncategorized", ignoreCase = true) })
    }
}
