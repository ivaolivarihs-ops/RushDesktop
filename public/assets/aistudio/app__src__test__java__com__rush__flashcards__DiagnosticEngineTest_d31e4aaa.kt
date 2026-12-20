package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentEntity
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentStatus
import com.rush.flashcards.data.local.entity.DiagnosticClassification
import com.rush.flashcards.data.local.entity.DiagnosticQuestionResultEntity
import com.rush.flashcards.domain.CardTypeDetector
import com.rush.flashcards.domain.DiagnosticCategoryLevel
import com.rush.flashcards.domain.DiagnosticEngine
import com.rush.flashcards.domain.McqChoice
import com.rush.flashcards.domain.McqMetadata
import com.rush.flashcards.domain.OfflineCategoryClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticEngineTest {

    private fun makeMcqCard(
        id: String,
        deckId: String,
        question: String = "Question $id",
        cramDifficulty: CramDifficulty = CramDifficulty.NONE,
        status: CardStatus = CardStatus.NEW,
        reviewCount: Int = 0,
        cramReviewCount: Int = 0,
        lapses: Int = 0,
        difficulty: Double = 5.0,
        correctChoice: String = "A",
        categoryId: String? = null
    ): CardEntity {
        val meta = McqMetadata(
            question = question,
            choices = listOf(
                McqChoice("A", "Choice A"),
                McqChoice("B", "Choice B"),
                McqChoice("C", "Choice C"),
                McqChoice("D", "Choice D")
            ),
            correctAnswer = correctChoice,
            rationale = "Explanation for $id"
        )
        return CardEntity(
            id = id,
            deckId = deckId,
            front = "$question\nA. Choice A\nB. Choice B\nC. Choice C\nD. Choice D",
            back = correctChoice,
            categoryId = categoryId,
            cardType = CardType.MULTIPLE_CHOICE,
            typeMetadataJson = CardTypeDetector.encodeMcqMetadata(meta, manualOverride = true),
            cramDifficulty = cramDifficulty,
            cramReviewCount = cramReviewCount,
            status = status,
            reviewCount = reviewCount,
            correctCount = if (reviewCount > 0) reviewCount else 0,
            lapses = lapses,
            difficulty = difficulty,
            lastReviewedAt = if (reviewCount > 0) 1_000L else null,
            lastCramStudiedAt = if (cramReviewCount > 0) 1_000L else null
        )
    }

    @Test
    fun `selection enforces 45-30-25 pool mix excludes easy cards and avoids duplicates`() {
        val cat = CategoryEntity(id = "cat1", name = "Pharmacology")
        val deck = DeckEntity(id = "d1", title = "Drug Classes", categoryId = "cat1")

        val cards = mutableListOf<CardEntity>()
        repeat(15) { i ->
            cards.add(makeMcqCard("diff_$i", "d1", cramDifficulty = CramDifficulty.DIFFICULT, status = CardStatus.RELEARNING, reviewCount = 2))
        }
        repeat(12) { i ->
            cards.add(makeMcqCard("mod_$i", "d1", cramDifficulty = CramDifficulty.MODERATE, status = CardStatus.REVIEW, reviewCount = 2))
        }
        repeat(10) { i ->
            cards.add(makeMcqCard("new_$i", "d1", cramDifficulty = CramDifficulty.NONE, status = CardStatus.NEW, reviewCount = 0))
        }
        repeat(10) { i ->
            cards.add(makeMcqCard("easy_$i", "d1", cramDifficulty = CramDifficulty.EASY, status = CardStatus.REVIEW, reviewCount = 4))
        }

        val (candidates, excludedEasy) = DiagnosticEngine.buildEligibleCandidates(
            cards = cards,
            decks = listOf(deck),
            categories = listOf(cat),
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        assertEquals(10, excludedEasy)
        assertEquals(37, candidates.size)

        val selected = DiagnosticEngine.selectDiagnosticQuestions(
            candidates = candidates,
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        assertEquals(20, selected.size)
        assertEquals(20, selected.map { it.card.id }.distinct().size)
        assertTrue(selected.none { it.card.cramDifficulty == CramDifficulty.EASY })
        assertEquals(9, selected.count { it.classification == DiagnosticClassification.DIFFICULT })
        assertEquals(6, selected.count { it.classification == DiagnosticClassification.MODERATE })
        assertEquals(5, selected.count { it.classification == DiagnosticClassification.NEVER_TAKEN })
    }

    @Test
    fun `selection dynamically redistributes shortfalls and handles under 20 total MCQs`() {
        val deck = DeckEntity(id = "d1", title = "Anatomy")
        val fewCards = listOf(
            makeMcqCard("d_1", "d1", cramDifficulty = CramDifficulty.DIFFICULT, status = CardStatus.REVIEW, reviewCount = 1),
            makeMcqCard("d_2", "d1", cramDifficulty = CramDifficulty.DIFFICULT, status = CardStatus.REVIEW, reviewCount = 1),
            makeMcqCard("n_1", "d1"),
            makeMcqCard("n_2", "d1"),
            makeMcqCard("n_3", "d1")
        )

        val (candidates, _) = DiagnosticEngine.buildEligibleCandidates(
            cards = fewCards,
            decks = listOf(deck),
            categories = emptyList(),
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        val under20Selected = DiagnosticEngine.selectDiagnosticQuestions(
            candidates = candidates,
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        assertEquals(5, under20Selected.size)

        // With 26 moderate cards and 2 difficult cards (0 never taken), quotas redistribute to fill all 20 slots
        val redistCards = (1..2).map {
            makeMcqCard("rd_$it", "d1", cramDifficulty = CramDifficulty.DIFFICULT, status = CardStatus.REVIEW, reviewCount = 1)
        } + (1..26).map {
            makeMcqCard("rm_$it", "d1", cramDifficulty = CramDifficulty.MODERATE, status = CardStatus.REVIEW, reviewCount = 1)
        }
        val (redistCandidates, _) = DiagnosticEngine.buildEligibleCandidates(
            cards = redistCards,
            decks = listOf(deck),
            categories = emptyList(),
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        val full20 = DiagnosticEngine.selectDiagnosticQuestions(
            candidates = redistCandidates,
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        assertEquals(20, full20.size)
        assertEquals(2, full20.count { it.classification == DiagnosticClassification.DIFFICULT })
        assertEquals(18, full20.count { it.classification == DiagnosticClassification.MODERATE })
    }

    @Test
    fun `never taken transitions out after diagnostic appearance and distinguishes uncategorized`() {
        val cat = CategoryEntity(id = "c_cardio", name = "Cardiology")
        val categorizedDeck = DeckEntity(id = "d_cat", title = "ECG Basics", categoryId = "c_cardio")
        val uncategorizedDeck = DeckEntity(id = "d_uncat", title = "Random Mixed Notes", categoryId = null)

        val neverTakenCategorized = makeMcqCard("c1", "d_cat", question = "P wave represents?")
        val neverTakenUncat = makeMcqCard("c2", "d_uncat", question = "Capital of Peru?")

        val (beforeCandidates, _) = DiagnosticEngine.buildEligibleCandidates(
            cards = listOf(neverTakenCategorized, neverTakenUncat),
            decks = listOf(categorizedDeck, uncategorizedDeck),
            categories = listOf(cat),
            pastCompletedAssessments = emptyList(),
            pastCompletedResults = emptyList()
        )
        val firstCand = beforeCandidates.first { it.card.id == "c1" }
        val secondCand = beforeCandidates.first { it.card.id == "c2" }
        assertEquals(DiagnosticClassification.NEVER_TAKEN, firstCand.classification)
        assertEquals("c_cardio", firstCand.categoryId)
        assertFalse(firstCand.needsManualCategorization)

        assertEquals(DiagnosticClassification.NEVER_TAKEN, secondCand.classification)
        assertNull(secondCand.categoryId)
        assertTrue(secondCand.needsManualCategorization)

        // After appearing in a completed diagnostic, c1 is no longer NEVER_TAKEN even with reviewCount == 0
        val pastAssessment = DiagnosticAssessmentEntity(
            id = "a1", startedAt = 100L, completedAt = 200L, status = DiagnosticAssessmentStatus.COMPLETED
        )
        val pastResult = DiagnosticQuestionResultEntity(
            id = "r1",
            assessmentId = "a1",
            orderIndex = 0,
            cardId = "c1",
            sourceDeckId = "d_cat",
            sourceDeckTitleSnapshot = "ECG Basics",
            questionTextSnapshot = "P wave represents?",
            choicesJsonSnapshot = "[]",
            correctAnswerSnapshot = "A",
            selectedAnswer = "A",
            isCorrect = true,
            classificationSnapshot = DiagnosticClassification.NEVER_TAKEN
        )
        val (afterCandidates, _) = DiagnosticEngine.buildEligibleCandidates(
            cards = listOf(neverTakenCategorized),
            decks = listOf(categorizedDeck),
            categories = listOf(cat),
            pastCompletedAssessments = listOf(pastAssessment),
            pastCompletedResults = listOf(pastResult)
        )
        assertEquals(DiagnosticClassification.MODERATE, afterCandidates.single().classification)
    }

    @Test
    fun `offline category classifier matches existing categories without duplicates and leaves ambiguous uncategorized`() {
        val cardio = CategoryEntity(id = "cat_cardio", name = "Cardiology", description = "heart arrhythmia valves")
        val renal = CategoryEntity(id = "cat_renal", name = "Nephrology", description = "kidney glomerular filtration")
        val categories = listOf(cardio, renal)

        val clearDeck = DeckEntity(id = "d1", title = "Heart Valves & Arrhythmia Review", categoryId = null)
        val clearCard = makeMcqCard("c1", "d1", question = "Which valve prevents backflow into the left atrium?")
        val clearOutcome = OfflineCategoryClassifier.classify(clearCard, clearDeck, categories)
        assertEquals("cat_cardio", clearOutcome.category?.id)

        val ambiguousDeck = DeckEntity(id = "d2", title = "General Study Deck", categoryId = null)
        val ambiguousCard = makeMcqCard("c2", "d2", question = "Which enzyme converts substrate X?")
        val ambiguousOutcome = OfflineCategoryClassifier.classify(ambiguousCard, ambiguousDeck, categories)
        assertNull(ambiguousOutcome.category)
    }

    @Test
    fun `category analysis enforces min sample threshold of 3 and excludes uncategorized weakness`() {
        val assessment = DiagnosticAssessmentEntity(
            id = "a1", startedAt = 1_000L, completedAt = 2_000L,
            status = DiagnosticAssessmentStatus.COMPLETED, totalQuestions = 9, accuracyPercent = 56
        )
        val results = listOf(
            // Category A: 3 questions, 1/3 correct = 33% -> WEAKNESS
            DiagnosticQuestionResultEntity(id = "1", assessmentId = "a1", orderIndex = 0, cardId = "c1", sourceDeckId = "d1", sourceDeckTitleSnapshot = "Deck 1", questionTextSnapshot = "Q1", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = true, categoryIdSnapshot = "catA", categoryNameSnapshot = "Anatomy"),
            DiagnosticQuestionResultEntity(id = "2", assessmentId = "a1", orderIndex = 1, cardId = "c2", sourceDeckId = "d1", sourceDeckTitleSnapshot = "Deck 1", questionTextSnapshot = "Q2", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = false, categoryIdSnapshot = "catA", categoryNameSnapshot = "Anatomy"),
            DiagnosticQuestionResultEntity(id = "3", assessmentId = "a1", orderIndex = 2, cardId = "c3", sourceDeckId = "d1", sourceDeckTitleSnapshot = "Deck 1", questionTextSnapshot = "Q3", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = false, categoryIdSnapshot = "catA", categoryNameSnapshot = "Anatomy"),
            // Category B: 3 questions, 2/3 correct = 67% -> DEVELOPING
            DiagnosticQuestionResultEntity(id = "4", assessmentId = "a1", orderIndex = 3, cardId = "c4", sourceDeckId = "d2", sourceDeckTitleSnapshot = "Deck 2", questionTextSnapshot = "Q4", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = true, categoryIdSnapshot = "catB", categoryNameSnapshot = "Bio"),
            DiagnosticQuestionResultEntity(id = "5", assessmentId = "a1", orderIndex = 4, cardId = "c5", sourceDeckId = "d2", sourceDeckTitleSnapshot = "Deck 2", questionTextSnapshot = "Q5", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = true, categoryIdSnapshot = "catB", categoryNameSnapshot = "Bio"),
            DiagnosticQuestionResultEntity(id = "6", assessmentId = "a1", orderIndex = 5, cardId = "c6", sourceDeckId = "d2", sourceDeckTitleSnapshot = "Deck 2", questionTextSnapshot = "Q6", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = false, categoryIdSnapshot = "catB", categoryNameSnapshot = "Bio"),
            // Category C: only 2 questions -> INSUFFICIENT_DATA
            DiagnosticQuestionResultEntity(id = "7", assessmentId = "a1", orderIndex = 6, cardId = "c7", sourceDeckId = "d3", sourceDeckTitleSnapshot = "Deck 3", questionTextSnapshot = "Q7", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = false, categoryIdSnapshot = "catC", categoryNameSnapshot = "Tiny"),
            DiagnosticQuestionResultEntity(id = "8", assessmentId = "a1", orderIndex = 7, cardId = "c8", sourceDeckId = "d3", sourceDeckTitleSnapshot = "Deck 3", questionTextSnapshot = "Q8", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = false, categoryIdSnapshot = "catC", categoryNameSnapshot = "Tiny"),
            // Uncategorized miss: excluded from categoryPerformances
            DiagnosticQuestionResultEntity(id = "9", assessmentId = "a1", orderIndex = 8, cardId = "c9", sourceDeckId = "d4", sourceDeckTitleSnapshot = "Misc", questionTextSnapshot = "Q9", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A", isCorrect = false, categoryIdSnapshot = null, categoryNameSnapshot = null, needsManualCategorization = true)
        )

        val report = DiagnosticEngine.buildResultsReport(
            assessment = assessment,
            results = results,
            allCompletedAssessments = listOf(assessment),
            allCompletedResults = results
        )

        val anat = report.categoryPerformances.first { it.categoryId == "catA" }
        val bio = report.categoryPerformances.first { it.categoryId == "catB" }
        val tiny = report.categoryPerformances.first { it.categoryId == "catC" }

        assertEquals(DiagnosticCategoryLevel.WEAKNESS, anat.level)
        assertEquals(DiagnosticCategoryLevel.DEVELOPING, bio.level)
        assertEquals(DiagnosticCategoryLevel.INSUFFICIENT_DATA, tiny.level)
        assertEquals(1, report.uncategorizedResults.size)
        assertEquals(1, report.uncategorizedIncorrectCount)
    }

    @Test
    fun `weekly due logic keeps red border until completion and re-highlights after 7 days`() {
        val t0 = 1_700_000_000_000L

        // Never completed -> due & red border
        val initial = DiagnosticEngine.buildHomeDiagnosticState(
            completedAssessments = emptyList(),
            inProgressAssessment = null,
            inProgressResults = emptyList(),
            nowMs = t0
        )
        assertTrue(initial.isDue)
        assertTrue(initial.highlightRedBorder)

        // Started / in progress with 1 previous completed 8 days ago -> still red border
        val inProg = DiagnosticAssessmentEntity(id = "active", startedAt = t0, status = DiagnosticAssessmentStatus.IN_PROGRESS, totalQuestions = 2)
        val activeState = DiagnosticEngine.buildHomeDiagnosticState(
            completedAssessments = emptyList(),
            inProgressAssessment = inProg,
            inProgressResults = listOf(
                DiagnosticQuestionResultEntity(id = "q1", assessmentId = "active", orderIndex = 0, cardId = "c1", sourceDeckId = "d1", sourceDeckTitleSnapshot = "Deck", questionTextSnapshot = "Q", choicesJsonSnapshot = "[]", correctAnswerSnapshot = "A")
            ),
            nowMs = t0 + 10_000L
        )
        assertTrue(activeState.highlightRedBorder)

        // Completed 2 days ago, no in-progress -> red border cleared
        val done = DiagnosticAssessmentEntity(
            id = "done", startedAt = t0, completedAt = t0 + 60_000L,
            status = DiagnosticAssessmentStatus.COMPLETED, totalQuestions = 10, accuracyPercent = 80
        )
        val withinWeek = DiagnosticEngine.buildHomeDiagnosticState(
            completedAssessments = listOf(done),
            inProgressAssessment = null,
            inProgressResults = emptyList(),
            nowMs = t0 + 2L * 86_400_000L
        )
        assertFalse(withinWeek.isDue)
        assertFalse(withinWeek.highlightRedBorder)

        // 7+ days after completion -> due & red border returns
        val afterSevenDays = DiagnosticEngine.buildHomeDiagnosticState(
            completedAssessments = listOf(done),
            inProgressAssessment = null,
            inProgressResults = emptyList(),
            nowMs = t0 + 60_000L + DiagnosticEngine.WEEKLY_INTERVAL_MS
        )
        assertTrue(afterSevenDays.isDue)
        assertTrue(afterSevenDays.highlightRedBorder)
    }

    @Test
    fun `isolated 60s timer marks expired questions unanswered on resume without resetting to 60s`() {
        val start = 10_000_000L
        val assessment = DiagnosticAssessmentEntity(
            id = "sess",
            startedAt = start,
            status = DiagnosticAssessmentStatus.IN_PROGRESS,
            totalQuestions = 2
        )
        val q1 = DiagnosticQuestionResultEntity(
            id = "r1",
            assessmentId = "sess",
            orderIndex = 0,
            cardId = "c1",
            sourceDeckId = "d1",
            sourceDeckTitleSnapshot = "Deck",
            questionTextSnapshot = "Q1",
            choicesJsonSnapshot = "[]",
            correctAnswerSnapshot = "A",
            questionStartedAt = start,
            questionDeadlineAt = start + DiagnosticEngine.QUESTION_DURATION_MS
        )
        val q2 = DiagnosticQuestionResultEntity(
            id = "r2",
            assessmentId = "sess",
            orderIndex = 1,
            cardId = "c2",
            sourceDeckId = "d1",
            sourceDeckTitleSnapshot = "Deck",
            questionTextSnapshot = "Q2",
            choicesJsonSnapshot = "[]",
            correctAnswerSnapshot = "B"
        )

        // Resume after 25s -> q1 still active with 35s left
        val midSync = DiagnosticEngine.syncSessionClock(assessment, listOf(q1, q2), start + 25_000L)
        assertNotNull(midSync.activeQuestion)
        assertEquals("r1", midSync.activeQuestion?.id)
        assertEquals(35_000L, DiagnosticEngine.remainingTimeMs(midSync.activeQuestion!!, start + 25_000L))
        assertEquals("00:35", DiagnosticEngine.formatTimerText(35_000L))

        // Resume after 65s -> q1 expired -> marked unanswered, advances to q2 cleanly
        val expiredSync = DiagnosticEngine.syncSessionClock(midSync.updatedAssessment, midSync.updatedResults, start + 65_000L)
        val updatedQ1 = expiredSync.updatedResults.first { it.id == "r1" }
        assertTrue(updatedQ1.isUnanswered)
        assertFalse(updatedQ1.isCorrect)
        assertNull(updatedQ1.selectedAnswer)
        assertEquals("r2", expiredSync.activeQuestion?.id)
        assertEquals(start + 65_000L, expiredSync.activeQuestion?.questionStartedAt)
        assertEquals(start + 65_000L + DiagnosticEngine.QUESTION_DURATION_MS, expiredSync.activeQuestion?.questionDeadlineAt)
    }
}
