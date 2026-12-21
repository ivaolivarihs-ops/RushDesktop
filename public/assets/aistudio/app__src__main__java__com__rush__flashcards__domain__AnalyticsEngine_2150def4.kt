package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

enum class DeckPerformanceCategory(val label: String) {
    NEEDS_ATTENTION("Needs Attention"),
    HIGH_REP_SOLID("High Rep • Solid"),
    PERFORMING_WELL("Performing Well"),
    MODERATE("Moderate"),
    INSUFFICIENT_DATA("Insufficient Data"),
    UNSTUDIED("Unstudied")
}

data class DeckAnalyticsSummary(
    val deck: DeckEntity,
    val pathLabel: String,
    val totalReviews: Int,
    val failedAttempts: Int,
    val accuracyPercent: Int,
    val avgFsrsDifficulty: Double,
    val difficultyDelta: Double,
    val accuracyTrendDelta: Int,
    val cardCount: Int,
    val category: DeckPerformanceCategory,
    val learnedCount: Int = 0,
    val difficultCount: Int = 0,
    val needsReviewCount: Int = 0,
    val newCount: Int = 0,
    val learnedPercent: Int = 0,
    val availableCards: Int = cardCount,
    val attemptedCards: Int = 0,
    val unstudiedCards: Int = (cardCount - attemptedCards).coerceAtLeast(0),
    val coveragePercent: Int = 0,
    val cramActivityCount: Int = 0,
    val totalActivityCount: Int = totalReviews,
    val activityPercent: Int = 0,
    val hasInsufficientData: Boolean = false
)

data class DailyReviewTrend(
    val date: LocalDate,
    val correctCount: Int,
    val againCount: Int
) {
    val totalCount: Int get() = correctCount + againCount
}

data class PerformanceTrendSummary(
    val totalReviews: Int,
    val correctCount: Int,
    val againCount: Int,
    val accuracyPercent: Int,
    val earlyAccuracyPercent: Int,
    val recentAccuracyPercent: Int,
    val accuracyDeltaPercent: Int,
    val earlyAvgDifficulty: Double,
    val recentAvgDifficulty: Double,
    val difficultyDelta: Double
)

data class CardChallengeItem(
    val card: CardEntity,
    val reviewCount: Int,
    val failedCount: Int,
    val fsrsDifficulty: Double
)

data class DeckDetailAnalytics(
    val summary: DeckAnalyticsSummary,
    val avgStabilityDays: Double,
    val newCount: Int,
    val learningCount: Int,
    val reviewCount: Int,
    val relearningCount: Int,
    val challengingCards: List<CardChallengeItem>
)

enum class CardMasteryBucket {
    LEARNED,
    DIFFICULT,
    NEEDS_REVIEW
}

data class ReviewRecommendation(
    val deck: DeckEntity,
    val pathLabel: String,
    val priorityScore: Double,
    val reason: String,
    val dueCount: Int,
    val avgFsrsDifficulty: Double,
    val accuracyPercent: Int,
    val totalCards: Int = 0,
    val learnedCount: Int = 0,
    val difficultCount: Int = 0,
    val learnedPercent: Int = 0,
    val difficultPercent: Int = 0
)

enum class ProgressSortOrder {
    HIGHEST_FIRST,
    LOWEST_FIRST
}

data class CategoryDeckHierarchy(
    val representativeMainDeck: DeckEntity? = null,
    val directChildDecks: List<DeckEntity> = emptyList(),
    val topLevelDecks: List<DeckEntity> = emptyList()
)

data class CategoryLearningProgress(
    val categoryId: String?,
    val categoryName: String,
    val totalCards: Int,
    val learnedCards: Int,
    val difficultCards: Int,
    val needsReviewCards: Int,
    val learnedPercent: Int,
    val difficultPercent: Int,
    val needsReviewPercent: Int,
    val overallPercent: Int,
    val deckCount: Int,
    val level: CategoryLevel = CategoryLevel.GENERAL,
    val studiedCards: Int = totalCards,
    val parentCategoryId: String? = null,
    val deckIds: Set<String> = emptySet(),
    val courseCategoryIds: Set<String> = emptySet(),
    val topLevelDeckIds: Set<String> = deckIds
) {
    val topLevelDeckCount: Int get() = topLevelDeckIds.size
}

data class CollectionLearningOverview(
    val totalCards: Int = 0,
    val eligibleCards: Int = 0,
    val learnedCards: Int = 0,
    val difficultCards: Int = 0,
    val needsReviewCards: Int = 0,
    val newCards: Int = 0,
    val overallLearningPercent: Int = 0
)

data class StudyAnalyticsDashboard(
    val majorDecks: List<DeckAnalyticsSummary>,
    val subdecks: List<DeckAnalyticsSummary>,
    val dailyTrends: List<DailyReviewTrend>,
    val performanceTrend: PerformanceTrendSummary,
    val attentionDecks: List<DeckAnalyticsSummary>,
    val strongDecks: List<DeckAnalyticsSummary>,
    val recommendations: List<ReviewRecommendation> = emptyList(),
    val categoryProgress: List<CategoryLearningProgress> = emptyList(),
    val collectionOverview: CollectionLearningOverview = CollectionLearningOverview(),
    val leastReviewedMajorDecks: List<DeckAnalyticsSummary> = emptyList(),
    val leastReviewedSubdecks: List<DeckAnalyticsSummary> = emptyList(),
    val mostRepeatedMajorDecks: List<DeckAnalyticsSummary> = emptyList(),
    val mostRepeatedSubdecks: List<DeckAnalyticsSummary> = emptyList(),
    val insufficientDataDecks: List<DeckAnalyticsSummary> = emptyList()
)

object AnalyticsEngine {

    const val MIN_REVIEWS_FOR_PERFORMANCE = 3

    fun buildDashboard(
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        history: List<ReviewHistoryEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        categories: List<CategoryEntity> = emptyList()
    ): StudyAnalyticsDashboard {
        val cardsByDeck = cards.groupBy { it.deckId }
        val historyByDeck = history.groupBy { it.deckId }
        val historyByCard = history.groupBy { it.cardId }

        val majorDeckEntities = decks.filter { it.isMainDeck || it.parentDeckId == null }
        val subdeckEntities = decks.filter { !it.isMainDeck && it.parentDeckId != null }

        val rawMajorSummaries = majorDeckEntities.map {
            buildDeckSummary(it, decks, cardsByDeck, historyByDeck, historyByCard, includeDescendants = true)
        }
        val maxMajorActivity = rawMajorSummaries.maxOfOrNull { it.totalActivityCount } ?: 0
        val majorSummaries = rawMajorSummaries
            .map { summary ->
                summary.copy(activityPercent = computeActivityPercent(summary.totalActivityCount, maxMajorActivity))
            }
            .sortedWith(
                compareByDescending<DeckAnalyticsSummary> { it.totalActivityCount }
                    .thenByDescending { it.totalReviews }
                    .thenBy { it.deck.title.lowercase() }
            )

        val rawSubdeckSummaries = subdeckEntities.map {
            buildDeckSummary(it, decks, cardsByDeck, historyByDeck, historyByCard, includeDescendants = false)
        }
        val maxSubdeckActivity = rawSubdeckSummaries.maxOfOrNull { it.totalActivityCount } ?: 0
        val subdeckSummaries = rawSubdeckSummaries
            .map { summary ->
                summary.copy(activityPercent = computeActivityPercent(summary.totalActivityCount, maxSubdeckActivity))
            }
            .sortedWith(
                compareByDescending<DeckAnalyticsSummary> { it.totalActivityCount }
                    .thenByDescending { it.totalReviews }
                    .thenBy { it.deck.title.lowercase() }
            )

        val leastReviewedComparator = compareBy<DeckAnalyticsSummary> { it.availableCards == 0 }
            .thenBy { it.coveragePercent }
            .thenBy { it.attemptedCards }
            .thenBy { it.totalActivityCount }
            .thenByDescending { it.availableCards }
            .thenBy { it.deck.title.lowercase() }

        val leastReviewedMajorDecks = majorSummaries.sortedWith(leastReviewedComparator)
        val leastReviewedSubdecks = subdeckSummaries.sortedWith(leastReviewedComparator)

        val mostRepeatedMajorDecks = majorSummaries.filter { it.totalActivityCount > 0 }
        val mostRepeatedSubdecks = subdeckSummaries.filter { it.totalActivityCount > 0 }

        val dailyTrends = buildDailyTrends(history, days = 14, today = today, zoneId = zoneId)
        val overallTrend = buildPerformanceTrend(history)

        val allDecksDistinct = (subdeckSummaries + majorSummaries).distinctBy { it.deck.id }
        val attentionDecks = allDecksDistinct
            .filter { !it.hasInsufficientData && it.category == DeckPerformanceCategory.NEEDS_ATTENTION }
            .sortedWith(compareByDescending<DeckAnalyticsSummary> { it.failedAttempts }.thenByDescending { it.avgFsrsDifficulty })

        val strongDecks = allDecksDistinct
            .filter {
                !it.hasInsufficientData && (
                    it.category == DeckPerformanceCategory.PERFORMING_WELL ||
                        it.category == DeckPerformanceCategory.HIGH_REP_SOLID
                    )
            }
            .sortedByDescending { it.accuracyPercent }

        val insufficientDataDecks = allDecksDistinct
            .filter { it.hasInsufficientData && it.availableCards > 0 }
            .sortedWith(compareBy<DeckAnalyticsSummary> { it.coveragePercent }.thenBy { it.deck.title.lowercase() })

        val nowMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli() + 86_400_000L - 1L
        val recommendations = buildRecommendations(decks, cards, history, nowMs = nowMs)
        val categoryProgress = buildCategoryProgress(categories, decks, cards, history)
        val overview = buildCollectionOverview(cards, historyByCard)

        return StudyAnalyticsDashboard(
            majorDecks = majorSummaries,
            subdecks = subdeckSummaries,
            dailyTrends = dailyTrends,
            performanceTrend = overallTrend,
            attentionDecks = attentionDecks,
            strongDecks = strongDecks,
            recommendations = recommendations,
            categoryProgress = categoryProgress,
            collectionOverview = overview,
            leastReviewedMajorDecks = leastReviewedMajorDecks,
            leastReviewedSubdecks = leastReviewedSubdecks,
            mostRepeatedMajorDecks = mostRepeatedMajorDecks,
            mostRepeatedSubdecks = mostRepeatedSubdecks,
            insufficientDataDecks = insufficientDataDecks
        )
    }

    fun buildDeckDetailAnalytics(
        deckId: String,
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        history: List<ReviewHistoryEntity>
    ): DeckDetailAnalytics? {
        val deck = decks.firstOrNull { it.id == deckId } ?: return null
        val includeDescendants = deck.isMainDeck || decks.any { it.parentDeckId == deck.id }
        val cardsByDeck = cards.groupBy { it.deckId }
        val historyByDeck = history.groupBy { it.deckId }
        val historyByCard = history.groupBy { it.cardId }
        val summary = buildDeckSummary(deck, decks, cardsByDeck, historyByDeck, historyByCard, includeDescendants = includeDescendants)

        val scopeIds = if (includeDescendants) {
            DeckOrganizer.collectDescendantDeckIds(deck.id, decks).toSet()
        } else {
            setOf(deck.id)
        }
        val scopedCards = cards.filter { it.deckId in scopeIds }
        val scopedHistory = history.filter { it.deckId in scopeIds }
        val scopedHistoryByCard = scopedHistory.groupBy { it.cardId }

        val avgStability = if (scopedCards.isNotEmpty()) {
            scopedCards.map { it.stability }.average()
        } else 0.0

        val challenging = scopedCards
            .map { c ->
                val cardHist = scopedHistoryByCard[c.id].orEmpty()
                val fails = cardHist.count { it.rating == ReviewRating.AGAIN }.coerceAtLeast(c.lapses)
                CardChallengeItem(
                    card = c,
                    reviewCount = cardHist.size.coerceAtLeast(c.reviewCount),
                    failedCount = fails,
                    fsrsDifficulty = c.difficulty
                )
            }
            .filter { it.failedCount > 0 || it.fsrsDifficulty >= 5.5 }
            .sortedWith(compareByDescending<CardChallengeItem> { it.failedCount }.thenByDescending { it.fsrsDifficulty })
            .take(5)

        return DeckDetailAnalytics(
            summary = summary,
            avgStabilityDays = avgStability,
            newCount = scopedCards.count { it.status == CardStatus.NEW },
            learningCount = scopedCards.count { it.status == CardStatus.LEARNING },
            reviewCount = scopedCards.count { it.status == CardStatus.REVIEW },
            relearningCount = scopedCards.count { it.status == CardStatus.RELEARNING },
            challengingCards = challenging
        )
    }

    private fun buildDeckSummary(
        deck: DeckEntity,
        allDecks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>,
        historyByDeck: Map<String, List<ReviewHistoryEntity>>,
        historyByCard: Map<String, List<ReviewHistoryEntity>>,
        includeDescendants: Boolean
    ): DeckAnalyticsSummary {
        val scopeIds = if (includeDescendants) {
            DeckOrganizer.collectDescendantDeckIds(deck.id, allDecks)
        } else {
            listOf(deck.id)
        }
        val seenCardIds = HashSet<String>()
        val scopedCards = ArrayList<CardEntity>()
        val scopedHistory = ArrayList<ReviewHistoryEntity>()
        for (did in scopeIds) {
            cardsByDeck[did]?.forEach { c ->
                if (seenCardIds.add(c.id)) scopedCards.add(c)
            }
            historyByDeck[did]?.let { scopedHistory.addAll(it) }
        }
        scopedHistory.sortBy { it.reviewedAt }

        val totalReviews = scopedHistory.size
        val failedAttempts = scopedHistory.count { it.rating == ReviewRating.AGAIN }
        val accuracyPercent = if (totalReviews > 0) {
            (((totalReviews - failedAttempts).toDouble() / totalReviews.toDouble()) * 100.0).roundToInt()
        } else 0

        val reviewedCards = scopedCards.filter { it.reviewCount > 0 }
        val avgDifficulty = if (reviewedCards.isNotEmpty()) {
            reviewedCards.map { it.difficulty }.average()
        } else if (scopedHistory.isNotEmpty()) {
            scopedHistory.map { it.difficultyAfter }.average()
        } else 5.0

        val trend = buildPerformanceTrend(scopedHistory)

        val availableCards = scopedCards.size
        val attemptedCards = scopedCards.count { card ->
            isCardAttempted(card, historyByCard[card.id].orEmpty())
        }
        val unstudiedCards = (availableCards - attemptedCards).coerceAtLeast(0)
        val coveragePercent = if (availableCards > 0) {
            ((attemptedCards.toDouble() / availableCards.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else 0
        val cramActivityCount = scopedCards.sumOf { card ->
            card.cramReviewCount.coerceAtLeast(if (card.lastCramStudiedAt != null) 1 else 0)
        }
        val totalActivityCount = totalReviews + cramActivityCount
        val hasInsufficientData = totalReviews < MIN_REVIEWS_FOR_PERFORMANCE

        // Distinguish unstudied/insufficient data from genuine weakness or mastery:
        // Needs Attention = >= MIN_REVIEWS_FOR_PERFORMANCE and high failure rate (>= 25%) OR high FSRS difficulty (>= 5.8) with failures
        // High Rep Solid = many reviews (>= 15) with high accuracy (>= 80%) and difficulty < 5.5
        val failRate = if (totalReviews > 0) failedAttempts.toDouble() / totalReviews.toDouble() else 0.0
        val category = when {
            attemptedCards == 0 && totalActivityCount == 0 ->
                DeckPerformanceCategory.UNSTUDIED
            hasInsufficientData ->
                DeckPerformanceCategory.INSUFFICIENT_DATA
            failRate >= 0.25 || (avgDifficulty >= 5.8 && failRate >= 0.12) ->
                DeckPerformanceCategory.NEEDS_ATTENTION
            totalReviews >= 15 && accuracyPercent >= 80 && avgDifficulty < 5.5 ->
                DeckPerformanceCategory.HIGH_REP_SOLID
            accuracyPercent >= 80 && avgDifficulty < 5.5 ->
                DeckPerformanceCategory.PERFORMING_WELL
            else ->
                DeckPerformanceCategory.MODERATE
        }

        var learnedCount = 0
        var difficultCount = 0
        var newCount = 0
        var needsReviewCount = 0
        scopedCards.forEach { card ->
            if (card.reviewCount == 0 && card.status == CardStatus.NEW) {
                newCount++
            } else {
                when (classifyCardBucket(card, historyByCard[card.id].orEmpty())) {
                    CardMasteryBucket.LEARNED -> learnedCount++
                    CardMasteryBucket.DIFFICULT -> difficultCount++
                    CardMasteryBucket.NEEDS_REVIEW -> needsReviewCount++
                }
            }
        }
        val eligible = (scopedCards.size - newCount).coerceAtLeast(0)
        val learnedPct = if (eligible > 0) {
            ((learnedCount.toDouble() / eligible.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else 0

        return DeckAnalyticsSummary(
            deck = deck,
            pathLabel = DeckOrganizer.buildDeckPathLabel(deck.id, allDecks),
            totalReviews = totalReviews,
            failedAttempts = failedAttempts,
            accuracyPercent = accuracyPercent,
            avgFsrsDifficulty = avgDifficulty,
            difficultyDelta = trend.difficultyDelta,
            accuracyTrendDelta = trend.accuracyDeltaPercent,
            cardCount = scopedCards.size,
            category = category,
            learnedCount = learnedCount,
            difficultCount = difficultCount,
            needsReviewCount = needsReviewCount,
            newCount = newCount,
            learnedPercent = learnedPct,
            availableCards = availableCards,
            attemptedCards = attemptedCards,
            unstudiedCards = unstudiedCards,
            coveragePercent = coveragePercent,
            cramActivityCount = cramActivityCount,
            totalActivityCount = totalActivityCount,
            activityPercent = 0,
            hasInsufficientData = hasInsufficientData
        )
    }

    private fun isCardAttempted(
        card: CardEntity,
        cardHistory: List<ReviewHistoryEntity>
    ): Boolean {
        return card.reviewCount > 0 ||
            card.status != CardStatus.NEW ||
            card.lastReviewedAt != null ||
            card.cramReviewCount > 0 ||
            card.lastCramStudiedAt != null ||
            card.cramDifficulty != CramDifficulty.NONE ||
            cardHistory.isNotEmpty()
    }

    private fun computeActivityPercent(activityCount: Int, maxGroupActivity: Int): Int {
        if (activityCount <= 0 || maxGroupActivity <= 0) return 0
        return ((activityCount.toDouble() / maxGroupActivity.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(1, 100)
    }

    fun buildDailyTrends(
        history: List<ReviewHistoryEntity>,
        days: Int = 14,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<DailyReviewTrend> {
        val startDate = today.minusDays((days - 1).toLong())
        val byDate = history.groupBy {
            Instant.ofEpochMilli(it.reviewedAt).atZone(zoneId).toLocalDate()
        }
        return (0 until days).map { offset ->
            val d = startDate.plusDays(offset.toLong())
            val entries = byDate[d].orEmpty()
            val again = entries.count { it.rating == ReviewRating.AGAIN }
            val correct = entries.size - again
            DailyReviewTrend(date = d, correctCount = correct, againCount = again)
        }
    }

    fun buildPerformanceTrend(history: List<ReviewHistoryEntity>): PerformanceTrendSummary {
        if (history.isEmpty()) {
            return PerformanceTrendSummary(
                totalReviews = 0,
                correctCount = 0,
                againCount = 0,
                accuracyPercent = 0,
                earlyAccuracyPercent = 0,
                recentAccuracyPercent = 0,
                accuracyDeltaPercent = 0,
                earlyAvgDifficulty = 5.0,
                recentAvgDifficulty = 5.0,
                difficultyDelta = 0.0
            )
        }

        val sorted = history.sortedBy { it.reviewedAt }
        val total = sorted.size
        val again = sorted.count { it.rating == ReviewRating.AGAIN }
        val correct = total - again
        val overallAcc = ((correct.toDouble() / total.toDouble()) * 100.0).roundToInt()

        val splitIdx = (total / 2).coerceAtLeast(1)
        val early = if (total >= 2) sorted.subList(0, splitIdx) else sorted
        val recent = if (total >= 2) sorted.subList(splitIdx, total) else sorted

        val earlyAcc = (((early.count { it.rating != ReviewRating.AGAIN }).toDouble() / early.size) * 100.0).roundToInt()
        val recentAcc = (((recent.count { it.rating != ReviewRating.AGAIN }).toDouble() / recent.size) * 100.0).roundToInt()
        val earlyDiff = early.map { it.difficultyAfter }.average()
        val recentDiff = recent.map { it.difficultyAfter }.average()

        return PerformanceTrendSummary(
            totalReviews = total,
            correctCount = correct,
            againCount = again,
            accuracyPercent = overallAcc,
            earlyAccuracyPercent = earlyAcc,
            recentAccuracyPercent = recentAcc,
            accuracyDeltaPercent = recentAcc - earlyAcc,
            earlyAvgDifficulty = earlyDiff,
            recentAvgDifficulty = recentDiff,
            difficultyDelta = recentDiff - earlyDiff
        )
    }

    fun buildRecommendations(
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        history: List<ReviewHistoryEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): List<ReviewRecommendation> {
        val studyableDecks = decks.filter { !it.isMainDeck }
        val cardsByDeck = cards.groupBy { it.deckId }
        val historyByDeck = history.groupBy { it.deckId }
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L

        return studyableDecks.mapNotNull { deck ->
            val deckCards = cardsByDeck[deck.id].orEmpty()
            if (deckCards.isEmpty()) return@mapNotNull null

            val deckHistory = historyByDeck[deck.id].orEmpty().sortedBy { it.reviewedAt }
            val dueCards = deckCards.count { it.status == CardStatus.NEW || (it.dueAt != null && it.dueAt <= nowMs) }
            val overdueCards = deckCards.count { it.status != CardStatus.NEW && it.dueAt != null && it.dueAt <= nowMs }
            val totalReviews = deckHistory.size
            val againCount = deckHistory.count { it.rating == ReviewRating.AGAIN }
            val failRate = if (totalReviews > 0) againCount.toDouble() / totalReviews.toDouble() else 0.0
            val accuracyPercent = if (totalReviews > 0) {
                (((totalReviews - againCount).toDouble() / totalReviews.toDouble()) * 100.0).roundToInt()
            } else 100

            val reviewedCards = deckCards.filter { it.reviewCount > 0 }
            val avgDifficulty = if (reviewedCards.isNotEmpty()) {
                reviewedCards.map { it.difficulty }.average()
            } else 5.0
            val lowStabilityCount = reviewedCards.count { it.stability < 3.0 }

            val trend = buildPerformanceTrend(deckHistory)
            val decliningAccuracy = totalReviews >= 4 && trend.accuracyDeltaPercent <= -10
            val lastReviewedAt = deckHistory.maxOfOrNull { it.reviewedAt } ?: deck.lastStudiedAt
            val daysSinceReview = lastReviewedAt?.let { ((nowMs - it).coerceAtLeast(0L) / 86_400_000L).toInt() }
            val isStale = lastReviewedAt != null && (nowMs - lastReviewedAt) >= sevenDaysMs

            // Do not penalize high review count alone when accuracy is solid and difficulty is low
            val isHighRepSolid = totalReviews >= 15 && accuracyPercent >= 80 && avgDifficulty < 5.5 && overdueCards == 0

            var score = 0.0
            val reasons = mutableListOf<String>()

            if (overdueCards > 0) {
                score += (overdueCards * 3.0).coerceAtMost(25.0)
                reasons.add("$overdueCards overdue")
            } else if (dueCards > 0) {
                score += (dueCards * 1.2).coerceAtMost(10.0)
                reasons.add("$dueCards due/new")
            }

            if (totalReviews > 0 && failRate >= 0.20) {
                score += failRate * 35.0
                reasons.add("${(failRate * 100).roundToInt()}% Again rate")
            }

            if (reviewedCards.isNotEmpty() && avgDifficulty >= 5.5 && failRate >= 0.10) {
                score += (avgDifficulty - 4.5) * 4.0
                reasons.add("FSRS Diff ${String.format("%.1f", avgDifficulty)}")
            }

            if (lowStabilityCount > 0 && !isHighRepSolid) {
                score += (lowStabilityCount * 1.5).coerceAtMost(12.0)
            }

            if (decliningAccuracy) {
                score += 10.0
                reasons.add("accuracy ${trend.accuracyDeltaPercent}%")
            }

            if (isStale && daysSinceReview != null && (dueCards > 0 || avgDifficulty >= 5.2)) {
                score += (daysSinceReview.toDouble() * 0.8).coerceAtMost(10.0)
                reasons.add("${daysSinceReview}d since review")
            }

            if (score <= 0.5 || reasons.isEmpty()) return@mapNotNull null

            val historyByCard = deckHistory.groupBy { it.cardId }
            var learnedCount = 0
            var difficultCount = 0
            deckCards.forEach { card ->
                when (classifyCardBucket(card, historyByCard[card.id].orEmpty())) {
                    CardMasteryBucket.LEARNED -> learnedCount++
                    CardMasteryBucket.DIFFICULT -> difficultCount++
                    CardMasteryBucket.NEEDS_REVIEW -> Unit
                }
            }
            val totalDeckCards = deckCards.size.coerceAtLeast(1)
            val learnedPct = ((learnedCount.toDouble() / totalDeckCards) * 100.0).roundToInt()
            val difficultPct = ((difficultCount.toDouble() / totalDeckCards) * 100.0).roundToInt()

            ReviewRecommendation(
                deck = deck,
                pathLabel = DeckOrganizer.buildDeckPathLabel(deck.id, decks),
                priorityScore = score,
                reason = reasons.take(3).joinToString(" • "),
                dueCount = dueCards,
                avgFsrsDifficulty = avgDifficulty,
                accuracyPercent = accuracyPercent,
                totalCards = deckCards.size,
                learnedCount = learnedCount,
                difficultCount = difficultCount,
                learnedPercent = learnedPct,
                difficultPercent = difficultPct
            )
        }
            .sortedByDescending { it.priorityScore }
            .take(5)
    }

    fun classifyCardBucket(
        card: CardEntity,
        cardHistory: List<ReviewHistoryEntity>
    ): CardMasteryBucket {
        val againCount = cardHistory.count { it.rating == ReviewRating.AGAIN }
        return when {
            againCount >= 2 || (card.lapses >= 2 && card.difficulty >= 5.5) -> CardMasteryBucket.DIFFICULT
            card.reviewCount > 0 && card.status == CardStatus.REVIEW && (card.stability >= 3.0 || card.intervalDays >= 3.0) && againCount < 2 ->
                CardMasteryBucket.LEARNED
            else -> CardMasteryBucket.NEEDS_REVIEW
        }
    }

    fun buildCategoryProgress(
        categories: List<CategoryEntity>,
        decks: List<DeckEntity>,
        cards: List<CardEntity>,
        history: List<ReviewHistoryEntity>
    ): List<CategoryLearningProgress> {
        if (decks.isEmpty() || cards.isEmpty()) return emptyList()
        val decksById = decks.associateBy { it.id }
        val catById = categories.associateBy { it.id }
        val historyByCard = history.groupBy { it.cardId }

        data class EffectiveDeckCategoryInfo(
            val allCategoryIds: Set<String>,
            val courseCategoryId: String?,
            val topicCategoryId: String?,
            val legacyCategoryId: String?
        )

        fun effectiveCategoryInfo(deckId: String): EffectiveDeckCategoryInfo {
            val result = LinkedHashSet<String>()
            var cur: DeckEntity? = decksById[deckId]
            val visited = HashSet<String>()
            var inheritedLegacy: String? = null
            var inheritedProgram: String? = null
            var inheritedCourse: String? = null
            var inheritedTopic: String? = null
            while (cur != null && visited.add(cur.id)) {
                if (inheritedTopic == null && cur.topicCategoryId != null) inheritedTopic = cur.topicCategoryId
                if (inheritedCourse == null && cur.courseCategoryId != null) inheritedCourse = cur.courseCategoryId
                if (inheritedProgram == null && cur.programCategoryId != null) inheritedProgram = cur.programCategoryId
                if (inheritedLegacy == null && cur.categoryId != null) inheritedLegacy = cur.categoryId
                cur = cur.parentDeckId?.let { decksById[it] }
            }
            inheritedProgram?.let { result.add(it) }
            inheritedCourse?.let { result.add(it) }
            inheritedTopic?.let { result.add(it) }
            inheritedLegacy?.let { result.add(it) }
            // Also include parent categories if a child category links to a parent
            val queue = ArrayDeque(result)
            val seenCats = HashSet<String>(result)
            while (queue.isNotEmpty()) {
                val cid = queue.removeFirst()
                val parentId = catById[cid]?.parentCategoryId
                if (parentId != null && seenCats.add(parentId)) {
                    result.add(parentId)
                    queue.add(parentId)
                }
            }
            return EffectiveDeckCategoryInfo(
                allCategoryIds = result,
                courseCategoryId = inheritedCourse,
                topicCategoryId = inheritedTopic,
                legacyCategoryId = inheritedLegacy
            )
        }

        val cardsByCatId = LinkedHashMap<String, MutableList<CardEntity>>()
        val decksByCatId = LinkedHashMap<String, MutableSet<String>>()
        val courseIdsByTopicId = LinkedHashMap<String, MutableSet<String>>()
        val infoByDeckId = HashMap<String, EffectiveDeckCategoryInfo>(decks.size)

        decks.forEach { deck ->
            val info = effectiveCategoryInfo(deck.id)
            infoByDeckId[deck.id] = info
            info.allCategoryIds.forEach { catId ->
                decksByCatId.getOrPut(catId) { LinkedHashSet() }.add(deck.id)
            }
            val effectiveCourseId = info.courseCategoryId
            val candidateTopicId = info.topicCategoryId
                ?: info.legacyCategoryId?.takeIf { it != effectiveCourseId }
            if (effectiveCourseId != null && candidateTopicId != null && candidateTopicId != effectiveCourseId) {
                courseIdsByTopicId.getOrPut(candidateTopicId) { LinkedHashSet() }.add(effectiveCourseId)
            }
        }
        cards.forEach { card ->
            val info = infoByDeckId[card.deckId] ?: effectiveCategoryInfo(card.deckId)
            info.allCategoryIds.forEach { catId ->
                cardsByCatId.getOrPut(catId) { ArrayList() }.add(card)
            }
        }

        return cardsByCatId.entries.mapNotNull { (catId, rawCards) ->
            val catEntity = catById[catId] ?: return@mapNotNull null
            val catCards = rawCards.distinctBy { it.id }
            if (catCards.isEmpty()) return@mapNotNull null
            var learned = 0
            var difficult = 0
            var needsReview = 0
            var studied = 0
            catCards.forEach { card ->
                val cardHist = historyByCard[card.id].orEmpty()
                if (isCardAttempted(card, cardHist)) studied++
                when (classifyCardBucket(card, cardHist)) {
                    CardMasteryBucket.LEARNED -> learned++
                    CardMasteryBucket.DIFFICULT -> difficult++
                    CardMasteryBucket.NEEDS_REVIEW -> needsReview++
                }
            }
            val total = catCards.size
            val learnedPct = ((learned.toDouble() / total) * 100.0).roundToInt()
            val difficultPct = ((difficult.toDouble() / total) * 100.0).roundToInt()
            val needsReviewPct = (100 - learnedPct - difficultPct).coerceAtLeast(0)

            val resolvedDeckIds = decksByCatId[catId]?.toSet().orEmpty()
            val resolvedTopLevelDeckIds = resolvedDeckIds.filterTo(LinkedHashSet()) { did ->
                val deck = decksById[did]
                deck != null &&
                    deck.deletedAt == null &&
                    (deck.parentDeckId == null || deck.parentDeckId !in resolvedDeckIds)
            }
            val explicitParentCourse = catEntity.parentCategoryId?.takeIf {
                catById[it]?.level == CategoryLevel.COURSE
            }
            val isTopicOrLegacyChild = catEntity.level == CategoryLevel.TOPIC ||
                (catEntity.level == CategoryLevel.GENERAL && (explicitParentCourse != null || !courseIdsByTopicId[catId].isNullOrEmpty()))
            val resolvedCourseIds = if (isTopicOrLegacyChild) {
                when {
                    explicitParentCourse != null -> setOf(explicitParentCourse)
                    else -> courseIdsByTopicId[catId]
                        ?.filter { cid -> cid != catId && catById[cid]?.level == CategoryLevel.COURSE }
                        ?.toSet()
                        .orEmpty()
                }
            } else {
                emptySet()
            }

            CategoryLearningProgress(
                categoryId = catId,
                categoryName = catEntity.name,
                totalCards = total,
                learnedCards = learned,
                difficultCards = difficult,
                needsReviewCards = needsReview,
                learnedPercent = learnedPct,
                difficultPercent = difficultPct,
                needsReviewPercent = needsReviewPct,
                overallPercent = learnedPct,
                deckCount = resolvedDeckIds.size,
                level = catEntity.level,
                studiedCards = studied,
                parentCategoryId = catEntity.parentCategoryId,
                deckIds = resolvedDeckIds,
                courseCategoryIds = resolvedCourseIds,
                topLevelDeckIds = resolvedTopLevelDeckIds
            )
        }.sortedWith(compareBy<CategoryLearningProgress> {
            when (it.level) {
                CategoryLevel.PROGRAM -> 0
                CategoryLevel.COURSE -> 1
                CategoryLevel.TOPIC -> 2
                CategoryLevel.GENERAL -> 3
            }
        }.thenByDescending { it.totalCards })
    }

    /**
     * Sorts categorical learning progress strictly by actual calculated [CategoryLearningProgress.learnedPercent]
     * with deterministic tie-breakers (total cards descending, then name ascending).
     */
    fun sortCategoryProgress(
        items: List<CategoryLearningProgress>,
        sortOrder: ProgressSortOrder
    ): List<CategoryLearningProgress> {
        val comparator = when (sortOrder) {
            ProgressSortOrder.HIGHEST_FIRST ->
                compareByDescending<CategoryLearningProgress> { it.learnedPercent }
                    .thenByDescending { it.totalCards }
                    .thenBy { it.categoryName.lowercase() }
            ProgressSortOrder.LOWEST_FIRST ->
                compareBy<CategoryLearningProgress> { it.learnedPercent }
                    .thenByDescending { it.totalCards }
                    .thenBy { it.categoryName.lowercase() }
        }
        return items.sortedWith(comparator)
    }

    /**
     * Sorts deck summaries strictly by actual calculated [DeckAnalyticsSummary.learnedPercent]
     * with deterministic tie-breakers (card count descending, then title ascending).
     */
    fun sortDeckSummariesByProgress(
        items: List<DeckAnalyticsSummary>,
        sortOrder: ProgressSortOrder
    ): List<DeckAnalyticsSummary> {
        val comparator = when (sortOrder) {
            ProgressSortOrder.HIGHEST_FIRST ->
                compareByDescending<DeckAnalyticsSummary> { it.learnedPercent }
                    .thenByDescending { it.cardCount }
                    .thenBy { it.deck.title.lowercase() }
            ProgressSortOrder.LOWEST_FIRST ->
                compareBy<DeckAnalyticsSummary> { it.learnedPercent }
                    .thenByDescending { it.cardCount }
                    .thenBy { it.deck.title.lowercase() }
        }
        return items.sortedWith(comparator)
    }

    /**
     * Resolves the strictly scoped list of Course categories belonging to [programId]
     * using real category `parentCategoryId` and deck `programCategoryId`/`courseCategoryId` relationships.
     * Never mixes courses from other Programs.
     */
    fun resolveCourseEntitiesForProgram(
        programId: String,
        categories: List<CategoryEntity>,
        decks: List<DeckEntity>
    ): List<CategoryEntity> {
        val activeCats = categories.filter { it.deletedAt == null }
        val catsById = activeCats.associateBy { it.id }
        val decksById = decks.associateBy { it.id }
        val result = LinkedHashMap<String, CategoryEntity>()

        fun isValidSubordinateCourse(cat: CategoryEntity): Boolean {
            if (cat.id == programId) return false
            return cat.level == CategoryLevel.COURSE
        }

        // 1. Direct database parent-child relationship: categories.parentCategoryId == programId
        activeCats.forEach { cat ->
            if (cat.parentCategoryId == programId && isValidSubordinateCourse(cat)) {
                result[cat.id] = cat
            }
        }

        // 2. Deck-level academic relationship (including subdeck inheritance)
        decks.forEach { deck ->
            if (deck.deletedAt != null) return@forEach
            var cur: DeckEntity? = deck
            val visited = HashSet<String>()
            var effectiveProgramId: String? = null
            var effectiveCourseId: String? = null
            while (cur != null && visited.add(cur.id)) {
                if (effectiveCourseId == null && cur.courseCategoryId != null) effectiveCourseId = cur.courseCategoryId
                if (effectiveProgramId == null && cur.programCategoryId != null) effectiveProgramId = cur.programCategoryId
                cur = cur.parentDeckId?.let { decksById[it] }
            }
            if (effectiveProgramId == programId) {
                val candidate = effectiveCourseId?.let { catsById[it] }
                if (candidate != null && isValidSubordinateCourse(candidate)) {
                    val parentCat = candidate.parentCategoryId?.let { catsById[it] }
                    val belongsToDifferentProgram = candidate.parentCategoryId != null &&
                        candidate.parentCategoryId != programId &&
                        parentCat?.level == CategoryLevel.PROGRAM
                    if (!belongsToDifferentProgram) {
                        result[candidate.id] = candidate
                    }
                }
            }
        }

        return result.values.sortedWith(
            compareBy<CategoryEntity> { it.sortOrder }.thenBy { it.name.lowercase() }
        )
    }

    /**
     * Merges a Program's scoped Course entities (including empty courses at 0%) with their
     * stored [CategoryLearningProgress] rows, scoping deck counts to top-level decks only
     * so subdecks are never counted separately beneath their parent deck.
     */
    fun buildProgramCourseProgressItems(
        programId: String,
        scopedCourses: List<CategoryEntity>,
        categoryProgress: List<CategoryLearningProgress>,
        decks: List<DeckEntity> = emptyList()
    ): List<CategoryLearningProgress> {
        val progressById = categoryProgress.mapNotNull { item ->
            item.categoryId?.let { it to item }
        }.toMap()
        val decksById = decks.associateBy { it.id }

        fun deckMatchesCourseAndProgram(deck: DeckEntity, courseId: String): Boolean {
            if (deck.deletedAt != null) return false
            var cur: DeckEntity? = deck
            val visited = HashSet<String>()
            var effProgram: String? = null
            var effCourse: String? = null
            var effLegacy: String? = null
            while (cur != null && visited.add(cur.id)) {
                if (effCourse == null && cur.courseCategoryId != null) effCourse = cur.courseCategoryId
                if (effProgram == null && cur.programCategoryId != null) effProgram = cur.programCategoryId
                if (effLegacy == null && cur.categoryId != null) effLegacy = cur.categoryId
                cur = cur.parentDeckId?.let { decksById[it] }
            }
            val matchesCourse = effCourse == courseId || effLegacy == courseId
            val matchesProgram = effProgram == null || effProgram == programId
            return matchesCourse && matchesProgram
        }

        return scopedCourses
            .distinctBy { it.id }
            .filter { it.id != programId && it.level == CategoryLevel.COURSE }
            .map { course ->
                val scopedDeckIds = if (decks.isNotEmpty()) {
                    decks
                        .filter { deckMatchesCourseAndProgram(it, course.id) }
                        .map { it.id }
                        .toSet()
                } else {
                    emptySet()
                }
                val scopedTopLevelDeckIds = scopedDeckIds.filterTo(LinkedHashSet()) { did ->
                    val d = decksById[did]
                    d != null && d.deletedAt == null && (d.parentDeckId == null || d.parentDeckId !in scopedDeckIds)
                }
                val existing = progressById[course.id]
                if (existing != null) {
                    if (decks.isNotEmpty()) {
                        val effectiveDeckIds = if (scopedDeckIds.isNotEmpty()) scopedDeckIds else existing.deckIds
                        val effectiveTopLevelIds = if (scopedDeckIds.isNotEmpty()) scopedTopLevelDeckIds else existing.topLevelDeckIds
                        existing.copy(
                            parentCategoryId = existing.parentCategoryId ?: programId,
                            deckIds = effectiveDeckIds,
                            topLevelDeckIds = effectiveTopLevelIds
                        )
                    } else {
                        existing
                    }
                } else {
                    CategoryLearningProgress(
                        categoryId = course.id,
                        categoryName = course.name,
                        totalCards = 0,
                        learnedCards = 0,
                        difficultCards = 0,
                        needsReviewCards = 0,
                        learnedPercent = 0,
                        difficultPercent = 0,
                        needsReviewPercent = 0,
                        overallPercent = 0,
                        deckCount = scopedDeckIds.size,
                        level = course.level,
                        studiedCards = 0,
                        parentCategoryId = course.parentCategoryId ?: programId,
                        deckIds = scopedDeckIds,
                        topLevelDeckIds = scopedTopLevelDeckIds
                    )
                }
            }
    }

    /**
     * Resolves how decks directly assigned to a Course (or Program) should be displayed without
     * duplicating a category's single representative main deck or flattening deeper descendants.
     *
     * Rules (based strictly on database hierarchy, never fragile name matching):
     * - Only active decks whose effective category chain matches [categoryId] (and [programId] when set)
     *   are considered directly matched.
     * - Subdecks whose parent deck is also in the matched set are excluded from the top-level list.
     * - If exactly one top-level deck exists and it is marked `isMainDeck` or has active direct child decks,
     *   that deck is returned once as [CategoryDeckHierarchy.representativeMainDeck], with ONLY its direct
     *   children (`parentDeckId == mainDeck.id`) in [CategoryDeckHierarchy.directChildDecks] (no grandchildren).
     * - Otherwise, [CategoryDeckHierarchy.topLevelDecks] returns the directly assigned top-level decks only.
     */
    fun resolveCategoryDeckHierarchy(
        categoryId: String,
        decks: List<DeckEntity>,
        programId: String? = null,
        categories: List<CategoryEntity> = emptyList()
    ): CategoryDeckHierarchy {
        val activeDecks = decks.filter { it.deletedAt == null }
        if (activeDecks.isEmpty()) return CategoryDeckHierarchy()
        val decksById = decks.associateBy { it.id }
        val catsById = categories.filter { it.deletedAt == null }.associateBy { it.id }

        fun deckMatchesCategory(deck: DeckEntity): Boolean {
            var cur: DeckEntity? = deck
            val visited = HashSet<String>()
            var effProgram: String? = null
            var effCourse: String? = null
            var effTopic: String? = null
            var effLegacy: String? = null
            while (cur != null && visited.add(cur.id)) {
                if (effTopic == null && cur.topicCategoryId != null) effTopic = cur.topicCategoryId
                if (effCourse == null && cur.courseCategoryId != null) effCourse = cur.courseCategoryId
                if (effProgram == null && cur.programCategoryId != null) effProgram = cur.programCategoryId
                if (effLegacy == null && cur.categoryId != null) effLegacy = cur.categoryId
                cur = cur.parentDeckId?.let { decksById[it] }
            }
            if (programId != null && effProgram != null && effProgram != programId) {
                return false
            }
            if (effCourse == categoryId || effProgram == categoryId || effLegacy == categoryId) {
                return true
            }
            // Also match decks assigned to a Topic/child category whose DB parentCategoryId is categoryId
            var catCursor = effTopic ?: effLegacy
            val seenCats = HashSet<String>()
            while (catCursor != null && seenCats.add(catCursor)) {
                val parentId = catsById[catCursor]?.parentCategoryId ?: break
                if (parentId == categoryId) return true
                catCursor = parentId
            }
            return false
        }

        val matchedDecks = activeDecks.filter { deckMatchesCategory(it) }
        if (matchedDecks.isEmpty()) return CategoryDeckHierarchy()
        val matchedIds = matchedDecks.mapTo(HashSet()) { it.id }

        val topLevelDecks = matchedDecks
            .filter { it.parentDeckId == null || it.parentDeckId !in matchedIds }
            .sortedWith(compareBy<DeckEntity> { it.sortOrder }.thenBy { it.title.lowercase() })

        val singleTop = topLevelDecks.singleOrNull()
        if (singleTop != null) {
            val directChildren = activeDecks
                .filter { child ->
                    if (child.parentDeckId != singleTop.id) return@filter false
                    val assignedToOtherCourse = child.courseCategoryId != null && child.courseCategoryId != categoryId
                    val assignedToOtherProgram = programId != null &&
                        child.programCategoryId != null &&
                        child.programCategoryId != programId
                    !assignedToOtherCourse && !assignedToOtherProgram
                }
                .sortedWith(compareBy<DeckEntity> { it.sortOrder }.thenBy { it.title.lowercase() })

            if (singleTop.isMainDeck || directChildren.isNotEmpty()) {
                return CategoryDeckHierarchy(
                    representativeMainDeck = singleTop,
                    directChildDecks = directChildren,
                    topLevelDecks = emptyList()
                )
            }
        }

        return CategoryDeckHierarchy(
            representativeMainDeck = null,
            directChildDecks = emptyList(),
            topLevelDecks = topLevelDecks
        )
    }

    /**
     * Resolves the strictly scoped list of Topic (or legacy GENERAL child) categories belonging to [courseId]
     * using real category `parentCategoryId` and deck `courseCategoryId`/`topicCategoryId` relationships.
     * Never mixes topics from other Courses.
     */
    fun resolveTopicEntitiesForCourse(
        courseId: String,
        categories: List<CategoryEntity>,
        decks: List<DeckEntity>
    ): List<CategoryEntity> {
        val activeCats = categories.filter { it.deletedAt == null }
        val catsById = activeCats.associateBy { it.id }
        val normalizedCourseName = catsById[courseId]?.name?.trim()?.lowercase()
        val decksById = decks.associateBy { it.id }
        val result = LinkedHashMap<String, CategoryEntity>()

        fun isValidSubordinateTopic(cat: CategoryEntity): Boolean {
            if (cat.id == courseId) return false
            if (cat.level != CategoryLevel.TOPIC && cat.level != CategoryLevel.GENERAL) return false
            if (
                cat.level == CategoryLevel.GENERAL &&
                cat.parentCategoryId == courseId &&
                normalizedCourseName != null &&
                cat.name.trim().lowercase() == normalizedCourseName
            ) {
                return false
            }
            return true
        }

        // 1. Direct database parent-child relationship: categories.parentCategoryId == courseId
        activeCats.forEach { cat ->
            if (cat.parentCategoryId == courseId && isValidSubordinateTopic(cat)) {
                result[cat.id] = cat
            }
        }

        // 2. Deck-level academic relationship (including subdeck inheritance)
        decks.forEach { deck ->
            if (deck.deletedAt != null) return@forEach
            var cur: DeckEntity? = deck
            val visited = HashSet<String>()
            var effectiveCourseId: String? = null
            var effectiveTopicId: String? = null
            var effectiveLegacyId: String? = null
            while (cur != null && visited.add(cur.id)) {
                if (effectiveTopicId == null && cur.topicCategoryId != null) effectiveTopicId = cur.topicCategoryId
                if (effectiveCourseId == null && cur.courseCategoryId != null) effectiveCourseId = cur.courseCategoryId
                if (effectiveLegacyId == null && cur.categoryId != null) effectiveLegacyId = cur.categoryId
                cur = cur.parentDeckId?.let { decksById[it] }
            }
            if (effectiveCourseId == courseId) {
                val candidateId = effectiveTopicId ?: effectiveLegacyId?.takeIf { it != courseId }
                val candidate = candidateId?.let { catsById[it] }
                if (candidate != null && isValidSubordinateTopic(candidate)) {
                    val parentCat = candidate.parentCategoryId?.let { catsById[it] }
                    val belongsToDifferentCourse = candidate.parentCategoryId != null &&
                        candidate.parentCategoryId != courseId &&
                        parentCat?.level == CategoryLevel.COURSE
                    if (!belongsToDifferentCourse) {
                        result[candidate.id] = candidate
                    }
                }
            }
        }

        return result.values.sortedWith(
            compareBy<CategoryEntity> { it.sortOrder }.thenBy { it.name.lowercase() }
        )
    }

    /**
     * Merges a Course's scoped Topic entities (including empty topics with 0 cards) with their
     * stored [CategoryLearningProgress] rows so the Course Topic Organizer shows accurate progress
     * without dropping empty topics or mixing topics from other Courses.
     */
    fun buildCourseTopicProgressItems(
        courseId: String,
        scopedTopics: List<CategoryEntity>,
        categoryProgress: List<CategoryLearningProgress>,
        decks: List<DeckEntity> = emptyList()
    ): List<CategoryLearningProgress> {
        val progressById = categoryProgress.mapNotNull { item ->
            item.categoryId?.let { it to item }
        }.toMap()
        val decksById = decks.associateBy { it.id }

        fun deckMatchesTopicAndCourse(deck: DeckEntity, topicId: String): Boolean {
            if (deck.deletedAt != null) return false
            var cur: DeckEntity? = deck
            val visited = HashSet<String>()
            var effCourse: String? = null
            var effTopic: String? = null
            var effLegacy: String? = null
            while (cur != null && visited.add(cur.id)) {
                if (effTopic == null && cur.topicCategoryId != null) effTopic = cur.topicCategoryId
                if (effCourse == null && cur.courseCategoryId != null) effCourse = cur.courseCategoryId
                if (effLegacy == null && cur.categoryId != null) effLegacy = cur.categoryId
                cur = cur.parentDeckId?.let { decksById[it] }
            }
            val matchesTopic = effTopic == topicId || effLegacy == topicId
            val matchesCourse = effCourse == null || effCourse == courseId
            return matchesTopic && matchesCourse
        }

        return scopedTopics
            .distinctBy { it.id }
            .filter { it.id != courseId }
            .map { topic ->
                val scopedDeckIds = if (decks.isNotEmpty()) {
                    decks
                        .filter { deckMatchesTopicAndCourse(it, topic.id) }
                        .map { it.id }
                        .toSet()
                } else {
                    emptySet()
                }
                val existing = progressById[topic.id]
                if (existing != null) {
                    if (decks.isNotEmpty() && existing.courseCategoryIds.size > 1) {
                        existing.copy(
                            deckIds = scopedDeckIds,
                            deckCount = scopedDeckIds.size,
                            courseCategoryIds = setOf(courseId)
                        )
                    } else {
                        existing
                    }
                } else {
                    val emptyTopicDeckIds = scopedDeckIds
                    CategoryLearningProgress(
                        categoryId = topic.id,
                        categoryName = topic.name,
                        totalCards = 0,
                        learnedCards = 0,
                        difficultCards = 0,
                        needsReviewCards = 0,
                        learnedPercent = 0,
                        difficultPercent = 0,
                        needsReviewPercent = 0,
                        overallPercent = 0,
                        deckCount = emptyTopicDeckIds.size,
                        level = topic.level,
                        studiedCards = 0,
                        parentCategoryId = topic.parentCategoryId,
                        deckIds = emptyTopicDeckIds,
                        courseCategoryIds = setOf(courseId)
                    )
                }
            }
    }

    fun buildCollectionOverview(
        cards: List<CardEntity>,
        historyByCard: Map<String, List<ReviewHistoryEntity>>
    ): CollectionLearningOverview {
        var learned = 0
        var difficult = 0
        var needsReview = 0
        var newCards = 0
        cards.forEach { card ->
            if (card.reviewCount == 0 && card.status == CardStatus.NEW) {
                newCards++
            } else {
                when (classifyCardBucket(card, historyByCard[card.id].orEmpty())) {
                    CardMasteryBucket.LEARNED -> learned++
                    CardMasteryBucket.DIFFICULT -> difficult++
                    CardMasteryBucket.NEEDS_REVIEW -> needsReview++
                }
            }
        }
        val total = cards.size
        val eligible = (total - newCards).coerceAtLeast(0)
        val pct = if (eligible > 0) {
            ((learned.toDouble() / eligible.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else 0
        return CollectionLearningOverview(
            totalCards = total,
            eligibleCards = eligible,
            learnedCards = learned,
            difficultCards = difficult,
            needsReviewCards = needsReview,
            newCards = newCards,
            overallLearningPercent = pct
        )
    }
}
