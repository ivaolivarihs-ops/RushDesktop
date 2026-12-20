package com.rush.flashcards.domain

import com.rush.flashcards.data.local.dao.CardStatProjection
import com.rush.flashcards.data.local.dao.DeckCardAggregate
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.StudyCardFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

data class YearlyHeatmapStats(
    val year: Int,
    val totalCardsInCollection: Int,
    val activeStudyDays: Int,
    val currentStreak: Int,
    val cardsStudiedInYear: Int
)

data class DeckModeStats(
    val childDeckCount: Int = 0,
    val totalDescendantDecks: Int = 0,
    val totalCards: Int = 0,
    val dueCards: Int = 0,
    val newCards: Int = 0,
    val easyCount: Int = 0,
    val moderateCount: Int = 0,
    val difficultCount: Int = 0,
    val unassignedCount: Int = 0,
    val flashcardCount: Int = 0,
    val flashcardDueCards: Int = 0,
    val flashcardNewCards: Int = 0,
    val flashcardEasyCount: Int = 0,
    val flashcardModerateCount: Int = 0,
    val flashcardDifficultCount: Int = 0,
    val mcqCount: Int = 0,
    val mcqDueCards: Int = 0,
    val mcqNewCards: Int = 0,
    val mcqEasyCount: Int = 0,
    val mcqModerateCount: Int = 0,
    val mcqDifficultCount: Int = 0,
    val learningCards: Int = 0,
    val reviewCards: Int = 0,
    val flashcardLearningCards: Int = 0,
    val flashcardReviewCards: Int = 0,
    val mcqLearningCards: Int = 0,
    val mcqReviewCards: Int = 0
) {
    val hasFlashcards: Boolean get() = flashcardCount > 0
    val hasMcq: Boolean get() = mcqCount > 0

    fun totalCardsFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> totalCards
        StudyCardFilter.FLASHCARDS -> flashcardCount
        StudyCardFilter.MCQ -> mcqCount
    }

    fun dueCardsFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> dueCards
        StudyCardFilter.FLASHCARDS -> flashcardDueCards
        StudyCardFilter.MCQ -> mcqDueCards
    }

    fun newCardsFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> newCards
        StudyCardFilter.FLASHCARDS -> flashcardNewCards
        StudyCardFilter.MCQ -> mcqNewCards
    }

    fun learningCardsFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> learningCards
        StudyCardFilter.FLASHCARDS -> flashcardLearningCards
        StudyCardFilter.MCQ -> mcqLearningCards
    }

    fun reviewCardsFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> reviewCards
        StudyCardFilter.FLASHCARDS -> flashcardReviewCards
        StudyCardFilter.MCQ -> mcqReviewCards
    }

    fun easyCountFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> easyCount
        StudyCardFilter.FLASHCARDS -> flashcardEasyCount
        StudyCardFilter.MCQ -> mcqEasyCount
    }

    fun moderateCountFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> moderateCount
        StudyCardFilter.FLASHCARDS -> flashcardModerateCount
        StudyCardFilter.MCQ -> mcqModerateCount
    }

    fun difficultCountFor(filter: StudyCardFilter?): Int = when (filter) {
        null -> difficultCount
        StudyCardFilter.FLASHCARDS -> flashcardDifficultCount
        StudyCardFilter.MCQ -> mcqDifficultCount
    }
}

object DeckOrganizer {

    enum class DeckSortMode {
        RECENTLY_STUDIED,
        ALPHABETICAL,
        PINNED_AND_FAVORITES,
        COMPLETION_DESC
    }

    fun sortDecks(decks: List<DeckWithStats>, mode: DeckSortMode): List<DeckWithStats> {
        return when (mode) {
            DeckSortMode.RECENTLY_STUDIED -> decks.sortedWith(
                compareByDescending<DeckWithStats> { it.deck.lastStudiedAt ?: 0L }
                    .thenBy { it.deck.title.lowercase() }
            )
            DeckSortMode.ALPHABETICAL -> decks.sortedBy { it.deck.title.lowercase() }
            DeckSortMode.PINNED_AND_FAVORITES -> decks.sortedWith(
                compareByDescending<DeckWithStats> { it.deck.isPinned }
                    .thenByDescending { it.deck.isFavorite }
                    .thenByDescending { it.deck.updatedAt }
            )
            DeckSortMode.COMPLETION_DESC -> decks.sortedByDescending {
                completionPercent(it.totalCards, it.knownCards)
            }
        }
    }

    fun filterCardsByStudyType(
        cards: List<CardEntity>,
        cardFilter: StudyCardFilter?
    ): List<CardEntity> {
        if (cardFilter == null) return cards
        return cards.filter { CardTypeDetector.matchesStudyFilter(it, cardFilter) }
    }

    fun isCardDueForRecall(card: CardEntity, nowMs: Long = System.currentTimeMillis()): Boolean {
        return (card.status == CardStatus.NEW && card.dueAt == null) ||
            (card.dueAt != null && card.dueAt <= nowMs)
    }

    fun nextDueTimestamp(
        cards: List<CardEntity>,
        nowMs: Long = System.currentTimeMillis(),
        cardFilter: StudyCardFilter? = null
    ): Long? {
        return filterCardsByStudyType(cards, cardFilter)
            .mapNotNull { it.dueAt }
            .filter { it > nowMs }
            .minOrNull()
    }

    fun buildStudyQueue(
        cards: List<CardEntity>,
        nowMs: Long = System.currentTimeMillis(),
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> {
        val typed = filterCardsByStudyType(cards, cardFilter)
        val due = typed.filter { it.dueAt != null && it.dueAt <= nowMs }.sortedBy { it.dueAt }
        val newCards = typed.filter { it.status == CardStatus.NEW && it.dueAt == null }
        val seen = HashSet<String>()
        return (due + newCards).filter { seen.add(it.id) }
    }

    /**
     * Collects [rootDeckId] and all descendant deck IDs across arbitrary nesting levels,
     * with cycle protection.
     */
    fun collectDescendantDeckIds(rootDeckId: String, allDecks: List<DeckEntity>): List<String> {
        val childrenByParent = allDecks.groupBy { it.parentDeckId }
        val result = mutableListOf<String>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(rootDeckId)
        visited.add(rootDeckId)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            result.add(current)
            childrenByParent[current].orEmpty().forEach { child ->
                if (visited.add(child.id)) {
                    queue.add(child.id)
                }
            }
        }
        return result
    }

    /**
     * Builds breadcrumb path from top-level ancestor down to [deckId].
     */
    fun buildBreadcrumbs(
        deckId: String,
        allDecks: List<DeckEntity>,
        byId: Map<String, DeckEntity> = allDecks.associateBy { it.id }
    ): List<DeckEntity> {
        val path = mutableListOf<DeckEntity>()
        val visited = HashSet<String>()
        var current = byId[deckId]
        while (current != null && visited.add(current.id)) {
            path.add(current)
            current = current.parentDeckId?.let { byId[it] }
        }
        return path.reversed()
    }

    fun collectDescendantDeckIdsIndexed(
        rootDeckId: String,
        childrenByParent: Map<String?, List<DeckEntity>>
    ): HashSet<String> {
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(rootDeckId)
        visited.add(rootDeckId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            childrenByParent[current].orEmpty().forEach { child ->
                if (visited.add(child.id)) {
                    queue.add(child.id)
                }
            }
        }
        return visited
    }

    /**
     * Returns true if moving [movingDeckId] under [targetParentId] would create a cycle.
     */
    fun wouldCreateCycle(
        movingDeckId: String,
        targetParentId: String?,
        allDecks: List<DeckEntity>
    ): Boolean {
        if (targetParentId == null) return false
        if (movingDeckId == targetParentId) return true
        val descendants = collectDescendantDeckIds(movingDeckId, allDecks).toSet()
        return targetParentId in descendants
    }

    /**
     * Builds a combined RECALL queue from [rootDeckId] and all descendant decks.
     * Prioritizes due/new cards, interleaves across decks, respects [cardFilter],
     * and guarantees zero duplicate cards.
     */
    fun buildCombinedRecursiveQueue(
        rootDeckId: String,
        allDecks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>,
        nowMs: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> {
        val scopeIds = collectDescendantDeckIds(rootDeckId, allDecks)
        val scopedMap = scopeIds.associateWith { cardsByDeck[it].orEmpty() }
        return buildCombinedMainDeckQueue(scopedMap, nowMs, random, cardFilter)
    }

    /**
     * Builds a combined study queue across subdecks: prioritizes due/new cards, interleaves
     * round-robin so all subdecks are represented, enforces [cardFilter], and prevents duplicate cards.
     */
    fun buildCombinedMainDeckQueue(
        cardsBySubdeck: Map<String, List<CardEntity>>,
        nowMs: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> {
        val buckets = cardsBySubdeck.values
            .filter { it.isNotEmpty() }
            .map { subCards ->
                val dueAndNew = filterCardsByStudyType(subCards, cardFilter)
                    .filter { isCardDueForRecall(it, nowMs) }
                    .sortedBy { it.dueAt ?: Long.MAX_VALUE }
                ArrayDeque(dueAndNew)
            }
            .filter { it.isNotEmpty() }
            .shuffled(random)

        val result = mutableListOf<CardEntity>()
        val seenIds = HashSet<String>()
        var anyRemaining = true
        while (anyRemaining) {
            anyRemaining = false
            for (q in buckets) {
                if (q.isNotEmpty()) {
                    anyRemaining = true
                    val card = q.removeFirst()
                    if (seenIds.add(card.id)) {
                        result.add(card)
                    }
                }
            }
        }
        return result
    }

    /**
     * Builds a CRAM study queue for a deck (and optional descendants).
     * Strictly enforces [cardFilter] (FLASHCARDS = BASIC/CLOZE only, MCQ = MULTIPLE_CHOICE only).
     */
    fun buildCramQueue(
        cards: List<CardEntity>,
        filterDifficulty: CramDifficulty? = null,
        random: Random = Random.Default,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> = buildCramQueue(
        cards = cards,
        filterDifficulties = if (filterDifficulty != null) setOf(filterDifficulty) else emptySet(),
        random = random,
        cardFilter = cardFilter
    )

    fun buildCramQueue(
        cards: List<CardEntity>,
        filterDifficulties: Set<CramDifficulty>,
        random: Random = Random.Default,
        cardFilter: StudyCardFilter? = null
    ): List<CardEntity> {
        val seen = HashSet<String>()
        val unique = filterCardsByStudyType(cards, cardFilter).filter { seen.add(it.id) }
        return if (filterDifficulties.isNotEmpty()) {
            val filtered = unique.filter { it.cramDifficulty in filterDifficulties }
            if (filterDifficulties.size == 1) {
                filtered.shuffled(random)
            } else {
                val difficult = filtered.filter { it.cramDifficulty == CramDifficulty.DIFFICULT }
                    .sortedByDescending { it.difficulty }
                val moderate = filtered.filter { it.cramDifficulty == CramDifficulty.MODERATE }
                    .sortedByDescending { it.difficulty }
                val easy = filtered.filter { it.cramDifficulty == CramDifficulty.EASY }
                    .sortedByDescending { it.difficulty }
                difficult + moderate + easy
            }
        } else {
            val difficult = unique.filter { it.cramDifficulty == CramDifficulty.DIFFICULT }
                .sortedByDescending { it.difficulty }
            val moderate = unique.filter { it.cramDifficulty == CramDifficulty.MODERATE }
                .sortedByDescending { it.difficulty }
            val unassigned = unique.filter { it.cramDifficulty == CramDifficulty.NONE }.shuffled(random)
            val easy = unique.filter { it.cramDifficulty == CramDifficulty.EASY }
                .sortedByDescending { it.difficulty }
            difficult + moderate + unassigned + easy
        }
    }

    fun computeDeckModeStats(
        rootDeckId: String,
        allDecks: List<DeckEntity>,
        allCards: List<CardEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): DeckModeStats {
        val descendantIds = collectDescendantDeckIds(rootDeckId, allDecks)
        val scopeSet = descendantIds.toSet()
        val directChildren = allDecks.count { it.parentDeckId == rootDeckId }
        val scopedCards = allCards.filter { it.deckId in scopeSet }
        val seen = HashSet<String>()
        val uniqueCards = scopedCards.filter { seen.add(it.id) }

        var due = 0
        var newCount = 0
        var learning = 0
        var review = 0
        var easy = 0
        var moderate = 0
        var difficult = 0
        var unassigned = 0

        var fcTotal = 0
        var fcDue = 0
        var fcNew = 0
        var fcLearning = 0
        var fcReview = 0
        var fcEasy = 0
        var fcModerate = 0
        var fcDifficult = 0

        var mcqTotal = 0
        var mcqDue = 0
        var mcqNew = 0
        var mcqLearning = 0
        var mcqReview = 0
        var mcqEasy = 0
        var mcqModerate = 0
        var mcqDifficult = 0

        for (c in uniqueCards) {
            val isNew = c.status == CardStatus.NEW
            val isLearning = c.status == CardStatus.LEARNING || c.status == CardStatus.RELEARNING
            val isReview = c.status == CardStatus.REVIEW
            val isDue = !isNew && (c.dueAt != null && c.dueAt <= nowMs)
            if (isNew) newCount++ else if (isDue) due++
            if (isLearning) learning++
            if (isReview) review++

            when (c.cramDifficulty) {
                CramDifficulty.EASY -> easy++
                CramDifficulty.MODERATE -> moderate++
                CramDifficulty.DIFFICULT -> difficult++
                CramDifficulty.NONE -> unassigned++
            }

            val isMcq = CardTypeDetector.resolveEffectiveCardType(c) == CardType.MULTIPLE_CHOICE
            if (isMcq) {
                mcqTotal++
                if (isNew) mcqNew++ else if (isDue) mcqDue++
                if (isLearning) mcqLearning++
                if (isReview) mcqReview++
                when (c.cramDifficulty) {
                    CramDifficulty.EASY -> mcqEasy++
                    CramDifficulty.MODERATE -> mcqModerate++
                    CramDifficulty.DIFFICULT -> mcqDifficult++
                    CramDifficulty.NONE -> Unit
                }
            } else {
                fcTotal++
                if (isNew) fcNew++ else if (isDue) fcDue++
                if (isLearning) fcLearning++
                if (isReview) fcReview++
                when (c.cramDifficulty) {
                    CramDifficulty.EASY -> fcEasy++
                    CramDifficulty.MODERATE -> fcModerate++
                    CramDifficulty.DIFFICULT -> fcDifficult++
                    CramDifficulty.NONE -> Unit
                }
            }
        }

        return DeckModeStats(
            childDeckCount = directChildren,
            totalDescendantDecks = (descendantIds.size - 1).coerceAtLeast(0),
            totalCards = uniqueCards.size,
            dueCards = due,
            newCards = newCount,
            easyCount = easy,
            moderateCount = moderate,
            difficultCount = difficult,
            unassignedCount = unassigned,
            flashcardCount = fcTotal,
            flashcardDueCards = fcDue,
            flashcardNewCards = fcNew,
            flashcardEasyCount = fcEasy,
            flashcardModerateCount = fcModerate,
            flashcardDifficultCount = fcDifficult,
            mcqCount = mcqTotal,
            mcqDueCards = mcqDue,
            mcqNewCards = mcqNew,
            mcqEasyCount = mcqEasy,
            mcqModerateCount = mcqModerate,
            mcqDifficultCount = mcqDifficult,
            learningCards = learning,
            reviewCards = review,
            flashcardLearningCards = fcLearning,
            flashcardReviewCards = fcReview,
            mcqLearningCards = mcqLearning,
            mcqReviewCards = mcqReview
        )
    }

    fun buildDeckPathLabel(
        deckId: String,
        allDecks: List<DeckEntity>,
        byId: Map<String, DeckEntity> = allDecks.associateBy { it.id }
    ): String {
        val crumbs = buildBreadcrumbs(deckId, allDecks, byId)
        return crumbs.joinToString(" / ") { it.title }
    }

    fun buildHeatmapCounts(
        timestamps: List<Long>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Map<LocalDate, Int> {
        val counts = HashMap<LocalDate, Int>()
        for (ts in timestamps) {
            val date = Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate()
            counts[date] = (counts[date] ?: 0) + 1
        }
        return counts
    }

    fun computeYearlyHeatmapStats(
        dailyCounts: Map<LocalDate, Int>,
        selectedYear: Int,
        totalCardsInCollection: Int,
        today: LocalDate = LocalDate.now()
    ): YearlyHeatmapStats {
        var activeDays = 0
        var totalStudiedInYear = 0
        for ((date, count) in dailyCounts) {
            if (date.year == selectedYear && count > 0) {
                activeDays++
                totalStudiedInYear += count
            }
        }

        var streak = 0
        var cursor = if ((dailyCounts[today] ?: 0) > 0) today else today.minusDays(1)
        while ((dailyCounts[cursor] ?: 0) > 0) {
            streak++
            cursor = cursor.minusDays(1)
        }

        return YearlyHeatmapStats(
            year = selectedYear,
            totalCardsInCollection = totalCardsInCollection,
            activeStudyDays = activeDays,
            currentStreak = streak,
            cardsStudiedInYear = totalStudiedInYear
        )
    }

    private data class DeckAggregateRollup(
        val total: Int,
        val known: Int,
        val difficult: Int,
        val newCards: Int,
        val learningCards: Int,
        val reviewCards: Int
    )

    fun buildDeckCategorizationLabel(
        deck: DeckEntity,
        categoriesById: Map<String, CategoryEntity>
    ): String? {
        val parts = listOfNotNull(
            deck.programCategoryId?.let { categoriesById[it]?.name?.trim() }?.takeIf { it.isNotEmpty() },
            deck.courseCategoryId?.let { categoriesById[it]?.name?.trim() }?.takeIf { it.isNotEmpty() },
            deck.topicCategoryId?.let { categoriesById[it]?.name?.trim() }?.takeIf { it.isNotEmpty() }
        ).distinct()
        if (parts.isNotEmpty()) return parts.joinToString(" › ")
        return deck.categoryId?.let { categoriesById[it]?.name?.trim() }?.takeIf { it.isNotEmpty() }
    }

    fun computeHierarchicalDeckStatsFromAggregates(
        allDecks: List<DeckEntity>,
        aggregates: List<DeckCardAggregate>,
        allCategories: List<CategoryEntity> = emptyList()
    ): Map<String, DeckWithStats> {
        val categoriesById = allCategories.associateBy { it.id }
        val aggByDeck = aggregates.associateBy { it.deckId }
        val childrenByParent = allDecks.groupBy { it.parentDeckId }
        val memo = HashMap<String, DeckAggregateRollup>(allDecks.size)
        val visiting = HashSet<String>()

        fun rollup(deckId: String): DeckAggregateRollup {
            memo[deckId]?.let { return it }
            if (!visiting.add(deckId)) return DeckAggregateRollup(0, 0, 0, 0, 0, 0)
            val own = aggByDeck[deckId]
            var total = own?.totalCount ?: 0
            var known = own?.knownCount ?: 0
            var difficult = own?.difficultCount ?: 0
            var newCards = own?.newCount ?: 0
            var learningCards = own?.learningCount ?: 0
            var reviewCards = own?.reviewCount ?: 0
            childrenByParent[deckId]?.forEach { child ->
                val childRoll = rollup(child.id)
                total += childRoll.total
                known += childRoll.known
                difficult += childRoll.difficult
                newCards += childRoll.newCards
                learningCards += childRoll.learningCards
                reviewCards += childRoll.reviewCards
            }
            visiting.remove(deckId)
            return DeckAggregateRollup(
                total = total,
                known = known,
                difficult = difficult,
                newCards = newCards,
                learningCards = learningCards,
                reviewCards = reviewCards
            ).also { memo[deckId] = it }
        }

        return allDecks.associate { deck ->
            val r = rollup(deck.id)
            val programName = deck.programCategoryId?.let { categoriesById[it]?.name }
            val courseName = deck.courseCategoryId?.let { categoriesById[it]?.name }
            val topicName = deck.topicCategoryId?.let { categoriesById[it]?.name }
            deck.id to DeckWithStats(
                deck = deck,
                totalCards = r.total,
                knownCards = r.known,
                difficultCards = r.difficult,
                categoryName = buildDeckCategorizationLabel(deck, categoriesById),
                subdeckCount = childrenByParent[deck.id]?.size ?: 0,
                newCards = r.newCards,
                learningCards = r.learningCards,
                reviewCards = r.reviewCards,
                programName = programName,
                courseName = courseName,
                topicName = topicName
            )
        }
    }

    fun resolveEffectiveStudyCardFilter(
        selectedFilter: StudyCardFilter?,
        modeStats: DeckModeStats
    ): StudyCardFilter = when {
        selectedFilter == StudyCardFilter.MCQ -> StudyCardFilter.MCQ
        selectedFilter == StudyCardFilter.FLASHCARDS -> StudyCardFilter.FLASHCARDS
        modeStats.hasFlashcards -> StudyCardFilter.FLASHCARDS
        modeStats.hasMcq -> StudyCardFilter.MCQ
        else -> StudyCardFilter.FLASHCARDS
    }

    fun computeDeckModeStatsFromAggregates(
        rootDeckId: String,
        allDecks: List<DeckEntity>,
        aggregates: List<DeckCardAggregate>,
        legacyBasicCards: List<CardEntity> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): DeckModeStats {
        val descendantIds = collectDescendantDeckIds(rootDeckId, allDecks)
        val aggByDeck = aggregates.associateBy { it.deckId }
        val directChildren = allDecks.count { it.parentDeckId == rootDeckId }

        var total = 0
        var due = 0
        var newCount = 0
        var learningCount = 0
        var reviewCount = 0
        var easy = 0
        var moderate = 0
        var difficult = 0

        var fcTotal = 0
        var fcDue = 0
        var fcNew = 0
        var fcLearning = 0
        var fcReview = 0
        var fcEasy = 0
        var fcModerate = 0
        var fcDifficult = 0

        var mcqTotal = 0
        var mcqDue = 0
        var mcqNew = 0
        var mcqLearning = 0
        var mcqReview = 0
        var mcqEasy = 0
        var mcqModerate = 0
        var mcqDifficult = 0

        for (did in descendantIds) {
            val agg = aggByDeck[did] ?: continue
            total += agg.totalCount
            due += agg.dueCount
            newCount += agg.newCount
            learningCount += agg.learningCount
            reviewCount += agg.reviewCount
            easy += agg.cramEasyCount
            moderate += agg.cramModerateCount
            difficult += agg.cramDifficultCount

            fcTotal += agg.flashcardCount
            fcDue += agg.flashcardDueCount
            fcNew += agg.flashcardNewCount
            fcLearning += agg.flashcardLearningCount
            fcReview += agg.flashcardReviewCount
            fcEasy += agg.flashcardCramEasyCount
            fcModerate += agg.flashcardCramModerateCount
            fcDifficult += agg.flashcardCramDifficultCount

            mcqTotal += agg.mcqCount
            mcqDue += agg.mcqDueCount
            mcqNew += agg.mcqNewCount
            mcqLearning += agg.mcqLearningCount
            mcqReview += agg.mcqReviewCount
            mcqEasy += agg.mcqCramEasyCount
            mcqModerate += agg.mcqCramModerateCount
            mcqDifficult += agg.mcqCramDifficultCount
        }

        if (legacyBasicCards.isNotEmpty()) {
            val seenIds = HashSet<String>(legacyBasicCards.size)
            for (card in legacyBasicCards) {
                if (card.deletedAt != null) continue
                if (card.deckId !in descendantIds) continue
                if (card.cardType != CardType.BASIC) continue
                if (!seenIds.add(card.id)) continue
                if (CardTypeDetector.resolveEffectiveCardType(card) != CardType.MULTIPLE_CHOICE) continue

                fcTotal = (fcTotal - 1).coerceAtLeast(0)
                mcqTotal += 1

                if (card.status == CardStatus.NEW) {
                    fcNew = (fcNew - 1).coerceAtLeast(0)
                    mcqNew += 1
                } else if (card.dueAt == null || card.dueAt <= nowMs) {
                    fcDue = (fcDue - 1).coerceAtLeast(0)
                    mcqDue += 1
                }

                if (card.status == CardStatus.LEARNING || card.status == CardStatus.RELEARNING) {
                    fcLearning = (fcLearning - 1).coerceAtLeast(0)
                    mcqLearning += 1
                } else if (card.status == CardStatus.REVIEW) {
                    fcReview = (fcReview - 1).coerceAtLeast(0)
                    mcqReview += 1
                }

                when (card.cramDifficulty) {
                    CramDifficulty.EASY -> {
                        fcEasy = (fcEasy - 1).coerceAtLeast(0)
                        mcqEasy += 1
                    }
                    CramDifficulty.MODERATE -> {
                        fcModerate = (fcModerate - 1).coerceAtLeast(0)
                        mcqModerate += 1
                    }
                    CramDifficulty.DIFFICULT -> {
                        fcDifficult = (fcDifficult - 1).coerceAtLeast(0)
                        mcqDifficult += 1
                    }
                    CramDifficulty.NONE -> Unit
                }
            }
        }
        val unassigned = (total - easy - moderate - difficult).coerceAtLeast(0)

        return DeckModeStats(
            childDeckCount = directChildren,
            totalDescendantDecks = (descendantIds.size - 1).coerceAtLeast(0),
            totalCards = total,
            dueCards = due,
            newCards = newCount,
            easyCount = easy,
            moderateCount = moderate,
            difficultCount = difficult,
            unassignedCount = unassigned,
            flashcardCount = fcTotal,
            flashcardDueCards = fcDue,
            flashcardNewCards = fcNew,
            flashcardEasyCount = fcEasy,
            flashcardModerateCount = fcModerate,
            flashcardDifficultCount = fcDifficult,
            mcqCount = mcqTotal,
            mcqDueCards = mcqDue,
            mcqNewCards = mcqNew,
            mcqEasyCount = mcqEasy,
            mcqModerateCount = mcqModerate,
            mcqDifficultCount = mcqDifficult,
            learningCards = learningCount,
            reviewCards = reviewCount,
            flashcardLearningCards = fcLearning,
            flashcardReviewCards = fcReview,
            mcqLearningCards = mcqLearning,
            mcqReviewCards = mcqReview
        )
    }

    fun computeHierarchicalDeckStatsFromProjections(
        allDecks: List<DeckEntity>,
        projections: List<CardStatProjection>,
        allCategories: List<CategoryEntity>
    ): Map<String, DeckWithStats> {
        val categoriesById = allCategories.associateBy { it.id }
        val cardsByDeck = projections.groupBy { it.deckId }
        val directChildCountByParent = allDecks.groupingBy { it.parentDeckId }.eachCount()

        return allDecks.associate { deck ->
            val scopeIds = collectDescendantDeckIds(deck.id, allDecks)
            val seen = HashSet<String>()
            var total = 0
            var known = 0
            var difficult = 0
            var newCards = 0
            var learningCards = 0
            var reviewCards = 0
            for (did in scopeIds) {
                cardsByDeck[did]?.forEach { card ->
                    if (seen.add(card.id)) {
                        total++
                        when (card.status) {
                            CardStatus.REVIEW -> {
                                known++
                                reviewCards++
                            }
                            CardStatus.LEARNING, CardStatus.RELEARNING -> {
                                difficult++
                                learningCards++
                            }
                            CardStatus.NEW -> newCards++
                        }
                    }
                }
            }
            deck.id to DeckWithStats(
                deck = deck,
                totalCards = total,
                knownCards = known,
                difficultCards = difficult,
                categoryName = buildDeckCategorizationLabel(deck, categoriesById),
                subdeckCount = directChildCountByParent[deck.id] ?: 0,
                newCards = newCards,
                learningCards = learningCards,
                reviewCards = reviewCards,
                programName = deck.programCategoryId?.let { categoriesById[it]?.name },
                courseName = deck.courseCategoryId?.let { categoriesById[it]?.name },
                topicName = deck.topicCategoryId?.let { categoriesById[it]?.name }
            )
        }
    }

    fun computeDeckModeStatsFromProjections(
        rootDeckId: String,
        allDecks: List<DeckEntity>,
        projections: List<CardStatProjection>,
        nowMs: Long = System.currentTimeMillis()
    ): DeckModeStats {
        val descendantIds = collectDescendantDeckIds(rootDeckId, allDecks)
        val scopeSet = descendantIds.toSet()
        val directChildren = allDecks.count { it.parentDeckId == rootDeckId }
        val seen = HashSet<String>()

        var total = 0
        var due = 0
        var newCount = 0
        var learningCount = 0
        var reviewCount = 0
        var easy = 0
        var moderate = 0
        var difficult = 0
        var unassigned = 0

        var fcTotal = 0
        var fcDue = 0
        var fcNew = 0
        var fcLearning = 0
        var fcReview = 0
        var fcEasy = 0
        var fcModerate = 0
        var fcDifficult = 0

        var mcqTotal = 0
        var mcqDue = 0
        var mcqNew = 0
        var mcqLearning = 0
        var mcqReview = 0
        var mcqEasy = 0
        var mcqModerate = 0
        var mcqDifficult = 0

        for (c in projections) {
            if (c.deckId !in scopeSet || !seen.add(c.id)) continue
            total++
            val isNew = c.status == CardStatus.NEW
            val isLearning = c.status == CardStatus.LEARNING || c.status == CardStatus.RELEARNING
            val isReview = c.status == CardStatus.REVIEW
            val isDue = !isNew && (c.dueAt != null && c.dueAt <= nowMs)
            if (isNew) newCount++ else if (isDue) due++
            if (isLearning) learningCount++
            if (isReview) reviewCount++

            when (c.cramDifficulty) {
                CramDifficulty.EASY -> easy++
                CramDifficulty.MODERATE -> moderate++
                CramDifficulty.DIFFICULT -> difficult++
                CramDifficulty.NONE -> unassigned++
            }

            if (c.cardType == CardType.MULTIPLE_CHOICE) {
                mcqTotal++
                if (isNew) mcqNew++ else if (isDue) mcqDue++
                if (isLearning) mcqLearning++
                if (isReview) mcqReview++
                when (c.cramDifficulty) {
                    CramDifficulty.EASY -> mcqEasy++
                    CramDifficulty.MODERATE -> mcqModerate++
                    CramDifficulty.DIFFICULT -> mcqDifficult++
                    CramDifficulty.NONE -> Unit
                }
            } else {
                fcTotal++
                if (isNew) fcNew++ else if (isDue) fcDue++
                if (isLearning) fcLearning++
                if (isReview) fcReview++
                when (c.cramDifficulty) {
                    CramDifficulty.EASY -> fcEasy++
                    CramDifficulty.MODERATE -> fcModerate++
                    CramDifficulty.DIFFICULT -> fcDifficult++
                    CramDifficulty.NONE -> Unit
                }
            }
        }

        return DeckModeStats(
            childDeckCount = directChildren,
            totalDescendantDecks = (descendantIds.size - 1).coerceAtLeast(0),
            totalCards = total,
            dueCards = due,
            newCards = newCount,
            easyCount = easy,
            moderateCount = moderate,
            difficultCount = difficult,
            unassignedCount = unassigned,
            flashcardCount = fcTotal,
            flashcardDueCards = fcDue,
            flashcardNewCards = fcNew,
            flashcardEasyCount = fcEasy,
            flashcardModerateCount = fcModerate,
            flashcardDifficultCount = fcDifficult,
            mcqCount = mcqTotal,
            mcqDueCards = mcqDue,
            mcqNewCards = mcqNew,
            mcqEasyCount = mcqEasy,
            mcqModerateCount = mcqModerate,
            mcqDifficultCount = mcqDifficult,
            learningCards = learningCount,
            reviewCards = reviewCount,
            flashcardLearningCards = fcLearning,
            flashcardReviewCards = fcReview,
            mcqLearningCards = mcqLearning,
            mcqReviewCards = mcqReview
        )
    }

    fun computeHierarchicalDeckStats(
        allDecks: List<DeckEntity>,
        allCards: List<CardEntity>,
        allCategories: List<CategoryEntity>
    ): Map<String, DeckWithStats> {
        val categoriesById = allCategories.associateBy { it.id }
        val cardsByDeck = allCards.groupBy { it.deckId }
        val directChildCountByParent = allDecks.groupingBy { it.parentDeckId }.eachCount()

        return allDecks.associate { deck ->
            val scopeIds = collectDescendantDeckIds(deck.id, allDecks)
            val seen = HashSet<String>()
            val uniqueCards = ArrayList<CardEntity>()
            for (did in scopeIds) {
                cardsByDeck[did]?.forEach { card ->
                    if (seen.add(card.id)) {
                        uniqueCards.add(card)
                    }
                }
            }
            val newCards = uniqueCards.count { it.status == CardStatus.NEW }
            val known = uniqueCards.count { it.status == CardStatus.REVIEW }
            val difficult = uniqueCards.count {
                it.status == CardStatus.LEARNING || it.status == CardStatus.RELEARNING
            }
            deck.id to DeckWithStats(
                deck = deck,
                totalCards = uniqueCards.size,
                knownCards = known,
                difficultCards = difficult,
                categoryName = buildDeckCategorizationLabel(deck, categoriesById),
                subdeckCount = directChildCountByParent[deck.id] ?: 0,
                newCards = newCards,
                learningCards = difficult,
                reviewCards = known,
                programName = deck.programCategoryId?.let { categoriesById[it]?.name },
                courseName = deck.courseCategoryId?.let { categoriesById[it]?.name },
                topicName = deck.topicCategoryId?.let { categoriesById[it]?.name }
            )
        }
    }

    fun completionPercent(totalCards: Int, knownCards: Int): Int {
        if (totalCards <= 0) return 0
        return ((knownCards.toFloat() / totalCards.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }
}
