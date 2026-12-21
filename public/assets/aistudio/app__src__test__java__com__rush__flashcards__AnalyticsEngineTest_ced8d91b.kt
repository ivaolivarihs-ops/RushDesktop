package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.AnalyticsEngine
import com.rush.flashcards.domain.DeckPerformanceCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AnalyticsEngineTest {

    @Test
    fun `buildDashboard ranks major decks and subdecks and distinguishes strong high-rep from needs attention`() {
        val major1 = DeckEntity(id = "m1", title = "Anatomy", isMainDeck = true)
        val sub1 = DeckEntity(id = "s1", title = "Cranial Nerves", parentDeckId = "m1")
        val major2 = DeckEntity(id = "m2", title = "Pharmacology", isMainDeck = true)
        val sub2 = DeckEntity(id = "s2", title = "Beta Blockers", parentDeckId = "m2")
        val decks = listOf(major1, sub1, major2, sub2)

        val cards = listOf(
            CardEntity(id = "c1", deckId = "s1", front = "CN I", back = "Olfactory", difficulty = 3.2, status = CardStatus.REVIEW),
            CardEntity(id = "c2", deckId = "s2", front = "Propranolol", back = "Non-selective", difficulty = 8.4, status = CardStatus.RELEARNING)
        )

        val now = 1_700_000_000_000L
        val dayMs = 86_400_000L
        val history = mutableListOf<ReviewHistoryEntity>()
        // s1: 8 high-accuracy GOOD reviews
        repeat(16) { idx ->
            history.add(
                ReviewHistoryEntity(
                    id = "h1_$idx",
                    cardId = "c1",
                    deckId = "s1",
                    rating = ReviewRating.GOOD,
                    previousIntervalDays = 1.0,
                    newIntervalDays = 3.0,
                    dueAt = now + 3 * dayMs,
                    difficultyAfter = 3.2,
                    stabilityAfter = 4.5,
                    reviewedAt = now - (15 - idx) * dayMs,
                    sessionId = "sess1"
                )
            )
        }
        // s2: 6 struggling AGAIN/HARD reviews
        repeat(6) { idx ->
            history.add(
                ReviewHistoryEntity(
                    id = "h2_$idx",
                    cardId = "c2",
                    deckId = "s2",
                    rating = if (idx < 4) ReviewRating.AGAIN else ReviewRating.HARD,
                    previousIntervalDays = 1.0,
                    newIntervalDays = 0.01,
                    dueAt = now + 60_000L,
                    difficultyAfter = 8.4,
                    stabilityAfter = 0.8,
                    reviewedAt = now - (5 - idx) * dayMs,
                    sessionId = "sess2"
                )
            )
        }

        val dashboard = AnalyticsEngine.buildDashboard(
            decks = decks,
            cards = cards,
            history = history,
            today = LocalDate.of(2023, 11, 14),
            zoneId = ZoneId.of("UTC")
        )

        assertEquals(2, dashboard.majorDecks.size)
        assertEquals("m1", dashboard.majorDecks.first().deck.id)
        assertEquals(16, dashboard.majorDecks.first().totalReviews)

        assertEquals(2, dashboard.subdecks.size)
        assertEquals("s1", dashboard.subdecks.first().deck.id)

        val s1Summary = dashboard.subdecks.first { it.deck.id == "s1" }
        val s2Summary = dashboard.subdecks.first { it.deck.id == "s2" }
        assertEquals(DeckPerformanceCategory.HIGH_REP_SOLID, s1Summary.category)
        assertEquals(DeckPerformanceCategory.NEEDS_ATTENTION, s2Summary.category)
        assertTrue(dashboard.attentionDecks.any { it.deck.id == "s2" })
        assertTrue(dashboard.strongDecks.any { it.deck.id == "s1" })
    }

    @Test
    fun `buildCategoryProgress classifies unique cards into learned difficult and needsReview`() {
        val cat = CategoryEntity(id = "cat1", name = "Nursing")
        val deck = DeckEntity(id = "d1", title = "Med-Surg", categoryId = "cat1")
        val learnedCard = CardEntity(
            id = "c_learned", deckId = "d1", front = "Q1", back = "A1",
            status = CardStatus.REVIEW, intervalDays = 10.0, stability = 10.0, reviewCount = 3, lapses = 0, difficulty = 3.0
        )
        val difficultCard = CardEntity(
            id = "c_diff", deckId = "d1", front = "Q2", back = "A2",
            status = CardStatus.RELEARNING, intervalDays = 0.1, reviewCount = 4, lapses = 2, difficulty = 7.5
        )
        val unreviewedCard = CardEntity(
            id = "c_new", deckId = "d1", front = "Q3", back = "A3",
            status = CardStatus.NEW, intervalDays = 0.0, reviewCount = 0
        )
        val history = listOf(
            ReviewHistoryEntity(
                id = "h1", cardId = "c_diff", deckId = "d1", rating = ReviewRating.AGAIN,
                previousIntervalDays = 1.0, newIntervalDays = 0.01, dueAt = 0L,
                difficultyAfter = 7.5, stabilityAfter = 0.5, reviewedAt = 1000L, sessionId = "s1"
            ),
            ReviewHistoryEntity(
                id = "h2", cardId = "c_diff", deckId = "d1", rating = ReviewRating.AGAIN,
                previousIntervalDays = 0.5, newIntervalDays = 0.01, dueAt = 0L,
                difficultyAfter = 7.8, stabilityAfter = 0.4, reviewedAt = 2000L, sessionId = "s1"
            )
        )

        val dashboard = AnalyticsEngine.buildDashboard(
            decks = listOf(deck),
            cards = listOf(learnedCard, difficultCard, unreviewedCard),
            history = history,
            categories = listOf(cat)
        )

        assertEquals(1, dashboard.categoryProgress.size)
        val progress = dashboard.categoryProgress.first()
        assertEquals("Nursing", progress.categoryName)
        assertEquals(3, progress.totalCards)
        assertEquals(1, progress.learnedCards)
        assertEquals(1, progress.difficultCards)
        assertEquals(1, progress.needsReviewCards)
        assertEquals(100, progress.learnedPercent + progress.difficultPercent + progress.needsReviewPercent)
    }

    @Test
    fun `buildDashboard preserves zero-activity decks and separates coverage activity and recall accuracy`() {
        val mUnstudied = DeckEntity(id = "m_zero", title = "Pathology", isMainDeck = true)
        val sUnstudied = DeckEntity(id = "s_zero", title = "Hematology", parentDeckId = "m_zero")
        val mPartial = DeckEntity(id = "m_part", title = "Physiology", isMainDeck = true)
        val sPartial = DeckEntity(id = "s_part", title = "Renal", parentDeckId = "m_part")

        val cards = listOf(
            CardEntity(id = "z1", deckId = "s_zero", front = "Q1", back = "A1", status = CardStatus.NEW),
            CardEntity(id = "z2", deckId = "s_zero", front = "Q2", back = "A2", status = CardStatus.NEW),
            CardEntity(id = "z3", deckId = "s_zero", front = "Q3", back = "A3", status = CardStatus.NEW),
            CardEntity(id = "p1", deckId = "s_part", front = "P1", back = "B1", status = CardStatus.REVIEW, reviewCount = 4, difficulty = 3.5),
            CardEntity(id = "p2", deckId = "s_part", front = "P2", back = "B2", status = CardStatus.NEW, cramReviewCount = 2, lastCramStudiedAt = 2_000L),
            CardEntity(id = "p3", deckId = "s_part", front = "P3", back = "B3", status = CardStatus.NEW),
            CardEntity(id = "p4", deckId = "s_part", front = "P4", back = "B4", status = CardStatus.NEW)
        )
        val history = (0 until 4).map { idx ->
            ReviewHistoryEntity(
                id = "hp_$idx",
                cardId = "p1",
                deckId = "s_part",
                rating = ReviewRating.GOOD,
                previousIntervalDays = 1.0,
                newIntervalDays = 3.0,
                dueAt = 5_000L,
                difficultyAfter = 3.5,
                stabilityAfter = 4.0,
                reviewedAt = 1_000L + idx * 100L,
                sessionId = "sess_p"
            )
        }

        val dashboard = AnalyticsEngine.buildDashboard(
            decks = listOf(mUnstudied, sUnstudied, mPartial, sPartial),
            cards = cards,
            history = history
        )

        // Zero-activity decks must never be excluded from coverage/analytics
        assertEquals(2, dashboard.leastReviewedMajorDecks.size)
        assertEquals("m_zero", dashboard.leastReviewedMajorDecks.first().deck.id)
        assertEquals(0, dashboard.leastReviewedMajorDecks.first().coveragePercent)
        assertEquals(3, dashboard.leastReviewedMajorDecks.first().availableCards)
        assertEquals(0, dashboard.leastReviewedMajorDecks.first().attemptedCards)
        assertEquals(3, dashboard.leastReviewedMajorDecks.first().unstudiedCards)

        assertEquals(2, dashboard.leastReviewedSubdecks.size)
        assertEquals("s_zero", dashboard.leastReviewedSubdecks.first().deck.id)
        assertEquals(0, dashboard.leastReviewedSubdecks.first().coveragePercent)

        val sPartialSummary = dashboard.leastReviewedSubdecks.first { it.deck.id == "s_part" }
        assertEquals(4, sPartialSummary.availableCards)
        assertEquals(2, sPartialSummary.attemptedCards) // 1 Recall + 1 Cram
        assertEquals(2, sPartialSummary.unstudiedCards)
        assertEquals(50, sPartialSummary.coveragePercent)
        assertEquals(4, sPartialSummary.totalReviews)
        assertEquals(2, sPartialSummary.cramActivityCount)
        assertEquals(6, sPartialSummary.totalActivityCount)
        assertEquals(100, sPartialSummary.activityPercent)
        assertEquals(100, sPartialSummary.accuracyPercent)

        assertEquals(1, dashboard.mostRepeatedMajorDecks.size)
        assertEquals("m_part", dashboard.mostRepeatedMajorDecks.first().deck.id)
        assertEquals(1, dashboard.mostRepeatedSubdecks.size)
        assertEquals("s_part", dashboard.mostRepeatedSubdecks.first().deck.id)
    }

    @Test
    fun `buildDashboard flags unstudied and low-attempt decks as insufficient data without weak or strong bias`() {
        val major = DeckEntity(id = "m1", title = "Clinical", isMainDeck = true)
        val subLowFail = DeckEntity(id = "s_low_fail", title = "Neuro", parentDeckId = "m1")
        val subLowPass = DeckEntity(id = "s_low_pass", title = "GI", parentDeckId = "m1")
        val subCramOnly = DeckEntity(id = "s_cram", title = "Pulm", parentDeckId = "m1")
        val subZero = DeckEntity(id = "s_zero", title = "Endo", parentDeckId = "m1")

        val cards = listOf(
            CardEntity(id = "c1", deckId = "s_low_fail", front = "Q1", back = "A1", status = CardStatus.LEARNING, reviewCount = 2, lapses = 2, difficulty = 7.5),
            CardEntity(id = "c2", deckId = "s_low_pass", front = "Q2", back = "A2", status = CardStatus.REVIEW, reviewCount = 2, difficulty = 3.2),
            CardEntity(id = "c3", deckId = "s_cram", front = "Q3", back = "A3", cramReviewCount = 5, lastCramStudiedAt = 3_000L),
            CardEntity(id = "c4", deckId = "s_zero", front = "Q4", back = "A4", status = CardStatus.NEW)
        )
        val history = listOf(
            ReviewHistoryEntity("hf1", "c1", "s_low_fail", ReviewRating.AGAIN, 1.0, 0.1, 2000L, 7.5, 0.5, 1000L, "s1"),
            ReviewHistoryEntity("hf2", "c1", "s_low_fail", ReviewRating.AGAIN, 0.1, 0.1, 2000L, 7.8, 0.4, 1500L, "s1"),
            ReviewHistoryEntity("hp1", "c2", "s_low_pass", ReviewRating.GOOD, 1.0, 2.0, 3000L, 3.2, 2.0, 1100L, "s2"),
            ReviewHistoryEntity("hp2", "c2", "s_low_pass", ReviewRating.GOOD, 2.0, 4.0, 5000L, 3.1, 3.5, 1600L, "s2")
        )

        val dashboard = AnalyticsEngine.buildDashboard(
            decks = listOf(major, subLowFail, subLowPass, subCramOnly, subZero),
            cards = cards,
            history = history
        )

        val lowFailSummary = dashboard.subdecks.first { it.deck.id == "s_low_fail" }
        val lowPassSummary = dashboard.subdecks.first { it.deck.id == "s_low_pass" }
        val cramSummary = dashboard.subdecks.first { it.deck.id == "s_cram" }
        val zeroSummary = dashboard.subdecks.first { it.deck.id == "s_zero" }

        assertTrue(lowFailSummary.hasInsufficientData)
        assertEquals(DeckPerformanceCategory.INSUFFICIENT_DATA, lowFailSummary.category)
        assertTrue(lowPassSummary.hasInsufficientData)
        assertEquals(DeckPerformanceCategory.INSUFFICIENT_DATA, lowPassSummary.category)
        assertTrue(cramSummary.hasInsufficientData)
        assertEquals(DeckPerformanceCategory.INSUFFICIENT_DATA, cramSummary.category)
        assertTrue(zeroSummary.hasInsufficientData)
        assertEquals(DeckPerformanceCategory.UNSTUDIED, zeroSummary.category)

        assertFalse(dashboard.attentionDecks.any { it.deck.id == "s_low_fail" || it.deck.id == "s_zero" || it.deck.id == "s_cram" })
        assertFalse(dashboard.strongDecks.any { it.deck.id == "s_low_pass" || it.deck.id == "s_zero" || it.deck.id == "s_cram" })
        assertEquals(4, dashboard.insufficientDataDecks.size)
    }

    @Test
    fun `major deck rolls up descendants while subdecks preserve short titles and original ids`() {
        val main = DeckEntity(id = "m1", title = "Medicine", isMainDeck = true)
        val child = DeckEntity(id = "s1", title = "Internal", parentDeckId = "m1")
        val grandChild = DeckEntity(id = "s2", title = "Arrhythmias", parentDeckId = "s1")

        val cards = listOf(
            CardEntity(id = "c1", deckId = "s1", front = "Q1", back = "A1", status = CardStatus.REVIEW, reviewCount = 3),
            CardEntity(id = "c2", deckId = "s2", front = "Q2", back = "A2", status = CardStatus.NEW)
        )

        val dashboard = AnalyticsEngine.buildDashboard(
            decks = listOf(main, child, grandChild),
            cards = cards,
            history = emptyList()
        )

        val mainSummary = dashboard.leastReviewedMajorDecks.single { it.deck.id == "m1" }
        assertEquals("Medicine", mainSummary.deck.title)
        assertEquals(2, mainSummary.availableCards)
        assertEquals(1, mainSummary.attemptedCards)
        assertEquals(50, mainSummary.coveragePercent)

        val nestedSummary = dashboard.leastReviewedSubdecks.single { it.deck.id == "s2" }
        assertEquals("Arrhythmias", nestedSummary.deck.title)
        assertEquals("Medicine / Internal / Arrhythmias", nestedSummary.pathLabel)
        assertEquals(1, nestedSummary.availableCards)
        assertEquals(0, nestedSummary.coveragePercent)
    }

    @Test
    fun `buildCategoryProgress reflects restored categories and subdeck parent inheritance`() {
        val pharm = CategoryEntity(id = "cat-pharm", name = "Pharmacology")
        val mainDeck = DeckEntity(id = "d-main", title = "Pharmacology Core", categoryId = "cat-pharm", isMainDeck = true)
        val subDeck = DeckEntity(id = "d-sub", title = "Beta Blockers", categoryId = null, parentDeckId = "d-main")
        val orphanDeck = DeckEntity(id = "d-orphan", title = "Deleted Cat Deck", categoryId = "cat-missing")

        val cards = listOf(
            CardEntity(id = "c1", deckId = "d-main", front = "Q1", back = "A1", status = CardStatus.REVIEW, stability = 30.0, intervalDays = 30.0, reviewCount = 5, correctCount = 5),
            CardEntity(id = "c2", deckId = "d-sub", front = "Q2", back = "A2", status = CardStatus.NEW),
            CardEntity(id = "c3", deckId = "d-orphan", front = "Q3", back = "A3", status = CardStatus.NEW)
        )

        val progress = AnalyticsEngine.buildCategoryProgress(
            categories = listOf(pharm),
            decks = listOf(mainDeck, subDeck, orphanDeck),
            cards = cards,
            history = emptyList()
        )

        assertEquals(1, progress.size)
        val row = progress.single()
        assertEquals("cat-pharm", row.categoryId)
        assertEquals("Pharmacology", row.categoryName)
        assertEquals(2, row.totalCards)
        assertEquals(2, row.deckCount)
    }

    @Test
    fun `buildCategoryProgress aggregates 3-tier Program Course Topic categorization and studied counts`() {
        val program = CategoryEntity(id = "cat-prog", name = "Nursing", level = CategoryLevel.PROGRAM)
        val course = CategoryEntity(
            id = "cat-course",
            name = "Medical-Surgical",
            parentCategoryId = "cat-prog",
            level = CategoryLevel.COURSE
        )
        val topic = CategoryEntity(
            id = "cat-topic",
            name = "Cardiology",
            parentCategoryId = "cat-course",
            level = CategoryLevel.TOPIC
        )

        val mainDeck = DeckEntity(
            id = "d-parent",
            title = "Heart Failure",
            categoryId = "cat-topic",
            programCategoryId = "cat-prog",
            courseCategoryId = "cat-course",
            topicCategoryId = "cat-topic",
            isMainDeck = true
        )
        val subDeck = DeckEntity(id = "d-child", title = "Medications", parentDeckId = "d-parent")

        val cards = listOf(
            CardEntity(
                id = "c-learned",
                deckId = "d-parent",
                front = "Q1",
                back = "A1",
                status = CardStatus.REVIEW,
                stability = 12.0,
                intervalDays = 12.0,
                reviewCount = 3
            ),
            CardEntity(
                id = "c-crammed",
                deckId = "d-child",
                front = "Q2",
                back = "A2",
                status = CardStatus.NEW,
                cramReviewCount = 1,
                lastCramStudiedAt = 5000L
            ),
            CardEntity(
                id = "c-unstudied",
                deckId = "d-child",
                front = "Q3",
                back = "A3",
                status = CardStatus.NEW
            )
        )

        val progress = AnalyticsEngine.buildCategoryProgress(
            categories = listOf(program, course, topic),
            decks = listOf(mainDeck, subDeck),
            cards = cards,
            history = emptyList()
        )

        assertEquals(3, progress.size)
        assertEquals(listOf(CategoryLevel.PROGRAM, CategoryLevel.COURSE, CategoryLevel.TOPIC), progress.map { it.level })
        progress.forEach { row ->
            assertEquals(3, row.totalCards)
            assertEquals(2, row.studiedCards)
            assertEquals(1, row.learnedCards)
            assertEquals(2, row.needsReviewCards)
            assertEquals(2, row.deckCount)
        }
    }

    @Test
    fun `buildCategoryProgress scopes topics to their owning course and populates deckIds including inherited subdecks`() {
        val courseA = CategoryEntity(id = "course-a", name = "Med-Surg", level = CategoryLevel.COURSE)
        val courseB = CategoryEntity(id = "course-b", name = "Pharmacology", level = CategoryLevel.COURSE)
        val topicA1 = CategoryEntity(id = "topic-a1", name = "Cardiology", parentCategoryId = "course-a", level = CategoryLevel.TOPIC)
        val topicA2 = CategoryEntity(id = "topic-a2", name = "Renal", level = CategoryLevel.TOPIC)
        val topicB1 = CategoryEntity(id = "topic-b1", name = "Autonomics", parentCategoryId = "course-b", level = CategoryLevel.TOPIC)

        val dA1 = DeckEntity(id = "d-a1", title = "Heart Failure", courseCategoryId = "course-a", topicCategoryId = "topic-a1", isMainDeck = true)
        val dA1Sub = DeckEntity(id = "d-a1-sub", title = "HF Drugs", parentDeckId = "d-a1")
        val dA2 = DeckEntity(id = "d-a2", title = "CKD", courseCategoryId = "course-a", topicCategoryId = "topic-a2", isMainDeck = true)
        val dB1 = DeckEntity(id = "d-b1", title = "Beta Blockers", courseCategoryId = "course-b", topicCategoryId = "topic-b1", isMainDeck = true)

        val cards = listOf(
            CardEntity(id = "c1", deckId = "d-a1", front = "Q1", back = "A1", status = CardStatus.NEW),
            CardEntity(id = "c2", deckId = "d-a1-sub", front = "Q2", back = "A2", status = CardStatus.NEW),
            CardEntity(id = "c3", deckId = "d-a2", front = "Q3", back = "A3", status = CardStatus.NEW),
            CardEntity(id = "c4", deckId = "d-b1", front = "Q4", back = "A4", status = CardStatus.NEW)
        )

        val progress = AnalyticsEngine.buildCategoryProgress(
            categories = listOf(courseA, courseB, topicA1, topicA2, topicB1),
            decks = listOf(dA1, dA1Sub, dA2, dB1),
            cards = cards,
            history = emptyList()
        )
        val byId = progress.associateBy { it.categoryId }

        assertEquals(setOf("course-a"), byId.getValue("topic-a1").courseCategoryIds)
        assertEquals(setOf("d-a1", "d-a1-sub"), byId.getValue("topic-a1").deckIds)
        assertEquals(setOf("course-a"), byId.getValue("topic-a2").courseCategoryIds)
        assertEquals(setOf("d-a2"), byId.getValue("topic-a2").deckIds)
        assertEquals(setOf("course-b"), byId.getValue("topic-b1").courseCategoryIds)
        assertEquals(setOf("d-b1"), byId.getValue("topic-b1").deckIds)
        assertEquals(setOf("d-a1", "d-a1-sub", "d-a2"), byId.getValue("course-a").deckIds)
    }

    @Test
    fun `resolveTopicEntitiesForCourse isolates nursing courses includes legacy general topics and preserves empty state`() {
        val funds = CategoryEntity(id = "course-funds", name = "Nursing Fundamentals", level = CategoryLevel.COURSE)
        val medSurg = CategoryEntity(id = "course-medsurg", name = "Medical-Surgical Nursing", level = CategoryLevel.COURSE)
        val maternal = CategoryEntity(id = "course-mch", name = "Maternal and Child Nursing", level = CategoryLevel.COURSE)
        val emptyCourse = CategoryEntity(id = "course-empty", name = "Leadership", level = CategoryLevel.COURSE)

        val tFunds1 = CategoryEntity(id = "t-vitals", name = "Vital Signs", parentCategoryId = "course-funds", level = CategoryLevel.TOPIC)
        val tFundsLegacy = CategoryEntity(id = "t-asepsis", name = "Asepsis", parentCategoryId = "course-funds", level = CategoryLevel.GENERAL)
        val tMedSurg1 = CategoryEntity(id = "t-cardio", name = "Cardiovascular", parentCategoryId = "course-medsurg", level = CategoryLevel.TOPIC)
        val tMedSurgEmpty = CategoryEntity(id = "t-neuro", name = "Neurologic", parentCategoryId = "course-medsurg", level = CategoryLevel.TOPIC)
        val tMch1 = CategoryEntity(id = "t-ob", name = "Obstetrics", parentCategoryId = "course-mch", level = CategoryLevel.TOPIC)
        val tDeckOnly = CategoryEntity(id = "t-renal", name = "Renal", level = CategoryLevel.GENERAL)

        val dVitals = DeckEntity(id = "d-vitals", title = "Vitals Deck", courseCategoryId = "course-funds", topicCategoryId = "t-vitals", isMainDeck = true)
        val dAsepsis = DeckEntity(id = "d-asepsis", title = "Asepsis Deck", courseCategoryId = "course-funds", categoryId = "t-asepsis", isMainDeck = true)
        val dCardio = DeckEntity(id = "d-cardio", title = "Cardio Deck", courseCategoryId = "course-medsurg", topicCategoryId = "t-cardio", isMainDeck = true)
        val dNeuroEmpty = DeckEntity(id = "d-neuro", title = "Neuro Empty Deck", courseCategoryId = "course-medsurg", topicCategoryId = "t-neuro", isMainDeck = true)
        val dRenal = DeckEntity(id = "d-renal", title = "Renal Deck", courseCategoryId = "course-medsurg", topicCategoryId = "t-renal", isMainDeck = true)
        val dOb = DeckEntity(id = "d-ob", title = "OB Deck", courseCategoryId = "course-mch", topicCategoryId = "t-ob", isMainDeck = true)

        val allCategories = listOf(funds, medSurg, maternal, emptyCourse, tFunds1, tFundsLegacy, tMedSurg1, tMedSurgEmpty, tMch1, tDeckOnly)
        val allDecks = listOf(dVitals, dAsepsis, dCardio, dNeuroEmpty, dRenal, dOb)
        val cards = listOf(
            CardEntity(id = "c1", deckId = "d-vitals", front = "Q1", back = "A1", status = CardStatus.REVIEW, stability = 10.0, intervalDays = 10.0, reviewCount = 3),
            CardEntity(id = "c2", deckId = "d-asepsis", front = "Q2", back = "A2", status = CardStatus.NEW),
            CardEntity(id = "c3", deckId = "d-cardio", front = "Q3", back = "A3", status = CardStatus.NEW),
            CardEntity(id = "c4", deckId = "d-renal", front = "Q4", back = "A4", status = CardStatus.NEW),
            CardEntity(id = "c5", deckId = "d-ob", front = "Q5", back = "A5", status = CardStatus.NEW)
        )

        val fundsTopics = AnalyticsEngine.resolveTopicEntitiesForCourse("course-funds", allCategories, allDecks)
        val medSurgTopics = AnalyticsEngine.resolveTopicEntitiesForCourse("course-medsurg", allCategories, allDecks)
        val mchTopics = AnalyticsEngine.resolveTopicEntitiesForCourse("course-mch", allCategories, allDecks)
        val emptyTopics = AnalyticsEngine.resolveTopicEntitiesForCourse("course-empty", allCategories, allDecks)

        assertEquals(setOf("t-vitals", "t-asepsis"), fundsTopics.map { it.id }.toSet())
        assertEquals(setOf("t-cardio", "t-neuro", "t-renal"), medSurgTopics.map { it.id }.toSet())
        assertEquals(setOf("t-ob"), mchTopics.map { it.id }.toSet())
        assertTrue(emptyTopics.isEmpty())

        val progress = AnalyticsEngine.buildCategoryProgress(allCategories, allDecks, cards, emptyList())
        val medSurgItems = AnalyticsEngine.buildCourseTopicProgressItems("course-medsurg", medSurgTopics, progress, allDecks)
        val neuroItem = medSurgItems.single { it.categoryId == "t-neuro" }
        assertEquals(0, neuroItem.totalCards)
        assertEquals(0, neuroItem.learnedPercent)
        assertEquals(setOf("d-neuro"), neuroItem.deckIds)

        val fundsItems = AnalyticsEngine.buildCourseTopicProgressItems("course-funds", fundsTopics, progress, allDecks)
        val vitalsItem = fundsItems.single { it.categoryId == "t-vitals" }
        assertEquals(100, vitalsItem.learnedPercent)
        assertEquals(setOf("d-vitals"), vitalsItem.deckIds)
        val asepsisItem = fundsItems.single { it.categoryId == "t-asepsis" }
        assertEquals(setOf("course-funds"), asepsisItem.courseCategoryIds)
    }

    @Test
    fun `resolveTopicEntitiesForCourse excludes redundant self-named GENERAL duplicate child of course`() {
        val course = CategoryEntity(
            id = "course-funds",
            name = "Nursing Fundamentals",
            level = CategoryLevel.COURSE
        )
        val selfDuplicate = CategoryEntity(
            id = "dup-general",
            name = "  nursing fundamentals ",
            parentCategoryId = "course-funds",
            level = CategoryLevel.GENERAL
        )
        val realTopic = CategoryEntity(
            id = "t-vitals",
            name = "Vital Signs",
            parentCategoryId = "course-funds",
            level = CategoryLevel.TOPIC
        )
        val resolved = AnalyticsEngine.resolveTopicEntitiesForCourse(
            courseId = "course-funds",
            categories = listOf(course, selfDuplicate, realTopic),
            decks = emptyList()
        )
        assertEquals(listOf("t-vitals"), resolved.map { it.id })
    }
}
