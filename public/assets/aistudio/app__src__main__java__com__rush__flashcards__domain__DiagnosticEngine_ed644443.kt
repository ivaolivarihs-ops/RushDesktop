package com.rush.flashcards.domain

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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

enum class DiagnosticCategoryLevel(val label: String) {
    WEAKNESS("Weakness"),
    DEVELOPING("Developing"),
    PROFICIENT("Proficient"),
    INSUFFICIENT_DATA("Insufficient Data")
}

data class HomeDiagnosticState(
    val lastCompletedAt: Long? = null,
    val nextDueAt: Long? = null,
    val isDue: Boolean = true,
    val hasInProgressSession: Boolean = false,
    val inProgressAssessmentId: String? = null,
    val inProgressAnsweredCount: Int = 0,
    val inProgressTotalCount: Int = 0,
    val latestCompletedAssessmentId: String? = null,
    val latestAccuracyPercent: Int? = null,
    val completedCount: Int = 0,
    val eligibleMcqCount: Int = 0,
    val statusBadgeText: String = "Weekly Due",
    val actionLabel: String = "Start Assessment",
    val highlightRedBorder: Boolean = true
)

data class DiagnosticPoolPreview(
    val eligibleTotal: Int = 0,
    val difficultAvailable: Int = 0,
    val moderateAvailable: Int = 0,
    val neverTakenAvailable: Int = 0,
    val excludedEasyCount: Int = 0,
    val uncategorizedAvailable: Int = 0,
    val plannedTotal: Int = 0,
    val plannedDifficult: Int = 0,
    val plannedModerate: Int = 0,
    val plannedNeverTaken: Int = 0,
    val targetTotal: Int = DiagnosticEngine.TARGET_TOTAL_QUESTIONS
)

data class DiagnosticEligibleCandidate(
    val card: CardEntity,
    val deck: DeckEntity,
    val questionText: String,
    val choices: List<McqChoice>,
    val correctAnswerLabelOrText: String,
    val rationale: String,
    val classification: DiagnosticClassification,
    val categoryId: String?,
    val categoryName: String?,
    val wasAutoCategorized: Boolean,
    val needsManualCategorization: Boolean,
    val wasPreviouslyAttempted: Boolean,
    val previousDiagnosticAppearances: Int,
    val previousDiagnosticMisses: Int,
    val lastDiagnosticAt: Long?
)

data class DiagnosticCategoryPerformance(
    val categoryId: String,
    val categoryName: String,
    val totalCount: Int,
    val correctCount: Int,
    val incorrectCount: Int,
    val unansweredCount: Int,
    val accuracyPercent: Int,
    val level: DiagnosticCategoryLevel,
    val previousAccuracyPercent: Int? = null,
    val accuracyDelta: Int? = null,
    val discoveredNewCount: Int = 0,
    val autoCategorizedCount: Int = 0
)

data class DiagnosticClassificationBreakdown(
    val classification: DiagnosticClassification,
    val totalCount: Int,
    val correctCount: Int,
    val incorrectCount: Int,
    val unansweredCount: Int,
    val accuracyPercent: Int
)

data class DiagnosticWeekComparison(
    val previousAssessmentId: String,
    val previousCompletedAt: Long,
    val previousAccuracyPercent: Int,
    val currentAccuracyPercent: Int,
    val accuracyDelta: Int,
    val previousUnansweredCount: Int,
    val currentUnansweredCount: Int
)

data class DiagnosticRecurringMistake(
    val cardId: String,
    val questionPreview: String,
    val deckId: String,
    val deckTitle: String,
    val categoryName: String?,
    val totalAppearances: Int,
    val missedCount: Int
)

data class DiagnosticReviewRecommendation(
    val deckId: String,
    val deckTitle: String,
    val categoryName: String?,
    val reason: String,
    val missedCount: Int,
    val level: DiagnosticCategoryLevel
)

data class DiagnosticResultsReport(
    val assessment: DiagnosticAssessmentEntity,
    val results: List<DiagnosticQuestionResultEntity>,
    val allCompletedHistory: List<DiagnosticAssessmentEntity>,
    val categoryPerformances: List<DiagnosticCategoryPerformance>,
    val classificationBreakdowns: List<DiagnosticClassificationBreakdown>,
    val weekComparison: DiagnosticWeekComparison?,
    val uncategorizedResults: List<DiagnosticQuestionResultEntity>,
    val recurringMistakes: List<DiagnosticRecurringMistake>,
    val recommendations: List<DiagnosticReviewRecommendation>,
    val uncategorizedCorrectCount: Int,
    val uncategorizedIncorrectCount: Int
)

data class DiagnosticClockSyncResult(
    val updatedAssessment: DiagnosticAssessmentEntity,
    val updatedResults: List<DiagnosticQuestionResultEntity>,
    val activeQuestion: DiagnosticQuestionResultEntity?,
    val expiredQuestionIds: List<String>,
    val newlyCompleted: Boolean
)

object OfflineCategoryClassifier {
    private val stopWords = setOf(
        "and", "the", "for", "with", "from", "into", "that", "this", "what", "which",
        "when", "where", "who", "how", "why", "are", "was", "were", "have", "has",
        "had", "not", "but", "can", "will", "about", "your", "their", "them", "these",
        "those", "only", "most", "more", "some", "such", "than", "then", "also",
        "card", "cards", "deck", "decks", "study", "review", "question", "answer",
        "option", "general", "notes", "misc", "other", "unit", "part", "chapter"
    )

    private val nonWordRegex = Regex("""[^a-z0-9\s]""")
    private val whitespaceRegex = Regex("""\s+""")

    data class ClassificationOutcome(
        val category: CategoryEntity?,
        val confidenceScore: Int
    )

    fun normalizeText(input: String): String =
        nonWordRegex.replace(input.lowercase(), " ")
            .replace(whitespaceRegex, " ")
            .trim()

    fun extractKeywords(input: String): Set<String> =
        normalizeText(input)
            .split(' ')
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 3 && it !in stopWords }
            .flatMap { token ->
                if (token.endsWith("s") && token.length >= 5) {
                    sequenceOf(token, token.dropLast(1))
                } else {
                    sequenceOf(token)
                }
            }
            .toSet()

    fun classify(
        card: CardEntity,
        deck: DeckEntity,
        categories: List<CategoryEntity>
    ): ClassificationOutcome {
        val activeCategories = categories.filter { it.deletedAt == null && it.name.isNotBlank() }
        if (activeCategories.isEmpty()) return ClassificationOutcome(null, 0)

        val deckNormalized = normalizeText("${deck.title} ${deck.description}")
        val cardNormalized = normalizeText("${card.front} ${card.back} ${card.notes}")
        val combinedText = "$deckNormalized $cardNormalized".trim()
        if (combinedText.isBlank()) return ClassificationOutcome(null, 0)

        val deckTokens = extractKeywords(deckNormalized)
        val cardTokens = extractKeywords(cardNormalized)

        val scored = activeCategories.mapNotNull { category ->
            val catPhrase = normalizeText(category.name)
            if (catPhrase.isBlank()) return@mapNotNull null

            val catNameTokens = extractKeywords(category.name)
            val catDescTokens = extractKeywords(category.description)
            var score = 0

            val exactPhraseRegex = Regex("""\b${Regex.escape(catPhrase)}\b""")
            if (catPhrase.length >= 3) {
                if (exactPhraseRegex.containsMatchIn(deckNormalized)) {
                    score += 6
                } else if (exactPhraseRegex.containsMatchIn(cardNormalized)) {
                    score += 5
                }
            }

            for (token in catNameTokens) {
                if (token in deckTokens) score += 3
                else if (token in cardTokens) score += 2
            }

            for (token in catDescTokens) {
                if (token in deckTokens) score += 2
                else if (token in cardTokens) score += 1
            }

            if (score > 0) category to score else null
        }.sortedByDescending { it.second }

        val best = scored.firstOrNull() ?: return ClassificationOutcome(null, 0)
        val secondScore = scored.getOrNull(1)?.second ?: 0

        // Require clear confidence + margin over runner-up so ambiguous cards stay uncategorized
        val confident = best.second >= 3 && (scored.size == 1 || best.second - secondScore >= 2)
        return if (confident) {
            ClassificationOutcome(best.first, best.second)
        } else {
            ClassificationOutcome(null, best.second)
        }
    }
}

object DiagnosticEngine {
    const val TARGET_TOTAL_QUESTIONS = 20
    const val DIFFICULT_TARGET = 9   // 45%
    const val MODERATE_TARGET = 6    // 30%
    const val NEVER_TAKEN_TARGET = 5 // 25%
    const val QUESTION_DURATION_MS = 60_000L
    const val WEEKLY_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L
    const val MIN_CATEGORY_SAMPLE = 3
    const val SETTINGS_LAST_COMPLETED_KEY = "diagnostic_last_completed_at"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeChoices(choices: List<McqChoice>): String = json.encodeToString(choices)

    fun decodeChoices(rawJson: String): List<McqChoice> =
        runCatching { json.decodeFromString<List<McqChoice>>(rawJson) }.getOrDefault(emptyList())

    fun isDiagnosticDue(lastCompletedAt: Long?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (lastCompletedAt == null || lastCompletedAt <= 0L) return true
        return (nowMs - lastCompletedAt) >= WEEKLY_INTERVAL_MS
    }

    fun formatDueCountdown(remainingMs: Long): String {
        val safe = remainingMs.coerceAtLeast(0L)
        val totalHours = safe / (60L * 60L * 1000L)
        val days = totalHours / 24L
        val hours = totalHours % 24L
        val mins = (safe % (60L * 60L * 1000L)) / (60L * 1000L)
        return when {
            days > 0L -> "${days}d ${hours}h"
            hours > 0L -> "${hours}h ${mins}m"
            else -> "${mins.coerceAtLeast(1L)}m"
        }
    }

    fun buildHomeDiagnosticState(
        completedAssessments: List<DiagnosticAssessmentEntity>,
        inProgressAssessment: DiagnosticAssessmentEntity?,
        inProgressResults: List<DiagnosticQuestionResultEntity>,
        persistedLastCompletedAt: Long? = null,
        eligibleMcqCount: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    ): HomeDiagnosticState {
        val latestCompleted = completedAssessments
            .filter { it.status == DiagnosticAssessmentStatus.COMPLETED && it.completedAt != null }
            .maxByOrNull { it.completedAt ?: 0L }
        val effectiveLastCompletedAt = maxOfNotNull(latestCompleted?.completedAt, persistedLastCompletedAt)
        val hasInProgress = inProgressAssessment != null &&
            inProgressAssessment.status == DiagnosticAssessmentStatus.IN_PROGRESS &&
            inProgressResults.isNotEmpty()
        val due = isDiagnosticDue(effectiveLastCompletedAt, nowMs)
        val nextDueAt = effectiveLastCompletedAt?.plus(WEEKLY_INTERVAL_MS)
        val answeredCount = inProgressResults.count { it.selectedAnswer != null || it.isUnanswered }

        val (statusText, actionText) = when {
            hasInProgress -> {
                "In progress • $answeredCount / ${inProgressResults.size} completed" to "Resume Assessment"
            }
            due && effectiveLastCompletedAt == null -> {
                "Weekly check due • Ready to start" to "Start Assessment"
            }
            due -> {
                "Weekly check due • 7+ days elapsed" to "Start Assessment"
            }
            else -> {
                val countdown = formatDueCountdown((nextDueAt ?: nowMs) - nowMs)
                "Last score ${latestCompleted?.accuracyPercent ?: 0}% • Next due in $countdown" to "View Results"
            }
        }

        return HomeDiagnosticState(
            lastCompletedAt = effectiveLastCompletedAt,
            nextDueAt = nextDueAt,
            isDue = due,
            hasInProgressSession = hasInProgress,
            inProgressAssessmentId = inProgressAssessment?.id,
            inProgressAnsweredCount = answeredCount,
            inProgressTotalCount = inProgressResults.size,
            latestCompletedAssessmentId = latestCompleted?.id,
            latestAccuracyPercent = latestCompleted?.accuracyPercent,
            completedCount = completedAssessments.size,
            eligibleMcqCount = eligibleMcqCount,
            statusBadgeText = statusText,
            actionLabel = actionText,
            // Clears ONLY when a completed assessment exists inside the 7-day window and no active session is unfinished.
            highlightRedBorder = due || hasInProgress
        )
    }

    private fun maxOfNotNull(a: Long?, b: Long?): Long? = when {
        a != null && b != null -> maxOf(a, b)
        a != null -> a
        else -> b
    }

    fun remainingTimeMs(item: DiagnosticQuestionResultEntity, nowMs: Long): Long {
        if (item.selectedAnswer != null || item.isUnanswered) return 0L
        val deadline = item.questionDeadlineAt ?: return QUESTION_DURATION_MS
        return (deadline - nowMs).coerceAtLeast(0L)
    }

    fun formatTimerText(remainingMs: Long): String {
        val totalSeconds = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L).coerceIn(0L, 60L)
        val mins = totalSeconds / 60L
        val secs = totalSeconds % 60L
        return "%02d:%02d".format(mins, secs)
    }

    fun resolveMcqParts(card: CardEntity): Triple<String, List<McqChoice>, Pair<String, String>>? {
        if (CardTypeDetector.resolveEffectiveCardType(card) != CardType.MULTIPLE_CHOICE) return null
        val mcq = CardTypeDetector.parseMcqMetadata(card.typeMetadataJson)
            ?: CardTypeDetector.detect(
                front = card.front,
                back = card.back,
                notes = card.notes,
                existingMetadataJson = card.typeMetadataJson,
                currentCardType = card.cardType
            ).mcqMetadata
            ?: return null

        if (mcq.choices.size < 2) return null

        val questionText = mcq.question.trim().ifBlank { card.front.trim() }
        val resolvedLabel = resolveCorrectChoiceLabel(mcq, card.back)
        val answerKey = resolvedLabel ?: mcq.correctAnswer?.trim()?.ifBlank { null } ?: card.back.trim()
        if (answerKey.isBlank()) return null
        val rationale = mcq.rationale?.trim().takeIf { !it.isNullOrEmpty() } ?: card.notes.trim()

        return Triple(questionText, mcq.choices, answerKey to rationale)
    }

    fun resolveCorrectChoiceLabel(mcq: McqMetadata, fallbackBack: String): String? {
        val candidates = listOfNotNull(
            mcq.correctAnswer?.trim()?.takeIf { it.isNotEmpty() },
            fallbackBack.trim().takeIf { it.isNotEmpty() }
        )
        for (raw in candidates) {
            val cleaned = raw
                .removePrefix("Correct Answer:")
                .removePrefix("Answer:")
                .trim()
            val labelMatch = Regex("^([A-Ha-h])(?:[.):\\s]|$)").find(cleaned)
            if (labelMatch != null) {
                val candidateLabel = labelMatch.groupValues[1].uppercase()
                if (mcq.choices.any { it.label.trim().equals(candidateLabel, ignoreCase = true) }) {
                    return candidateLabel
                }
            }
            val textMatch = mcq.choices.firstOrNull {
                it.text.trim().equals(cleaned, ignoreCase = true)
            }
            if (textMatch != null) {
                return textMatch.label.trim().uppercase()
            }
        }
        return null
    }

    fun isChoiceCorrect(selectedLabel: String?, correctAnswerSnapshot: String, choices: List<McqChoice>): Boolean {
        val selected = selectedLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val expected = correctAnswerSnapshot.trim()
        if (selected.equals(expected, ignoreCase = true)) return true
        val selectedChoice = choices.firstOrNull { it.label.trim().equals(selected, ignoreCase = true) }
        if (selectedChoice != null && selectedChoice.text.trim().equals(expected, ignoreCase = true)) return true
        val expectedLabelMatch = Regex("^([A-Ha-h])(?:[.):\\s]|$)").find(expected)?.groupValues?.get(1)
        return expectedLabelMatch != null && selected.equals(expectedLabelMatch, ignoreCase = true)
    }

    fun formatCorrectAnswerDisplay(correctAnswerSnapshot: String, choices: List<McqChoice>): String {
        val matched = choices.firstOrNull { it.label.trim().equals(correctAnswerSnapshot.trim(), ignoreCase = true) }
        return if (matched != null) {
            "${matched.label.trim().uppercase()}. ${matched.text.trim()}"
        } else {
            correctAnswerSnapshot.trim()
        }
    }

    fun resolveExplicitCategory(
        card: CardEntity,
        deck: DeckEntity,
        decksById: Map<String, DeckEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): CategoryEntity? {
        card.categoryId?.let { cid ->
            categoriesById[cid]?.takeIf { it.deletedAt == null }?.let { return it }
        }
        var currentDeck: DeckEntity? = deck
        val visited = HashSet<String>()
        while (currentDeck != null && visited.add(currentDeck.id)) {
            currentDeck.categoryId?.let { cid ->
                categoriesById[cid]?.takeIf { it.deletedAt == null }?.let { return it }
            }
            currentDeck = currentDeck.parentDeckId?.let { decksById[it] }
        }
        return null
    }

    fun classifyCardForDiagnostic(
        card: CardEntity,
        previousDiagnosticAppearances: Int
    ): DiagnosticClassification? {
        if (card.cramDifficulty == CramDifficulty.EASY) return null
        if (card.cramDifficulty == CramDifficulty.DIFFICULT) return DiagnosticClassification.DIFFICULT
        if (card.cramDifficulty == CramDifficulty.MODERATE) return DiagnosticClassification.MODERATE

        val neverTaken = card.reviewCount == 0 &&
            card.cramReviewCount == 0 &&
            card.status == CardStatus.NEW &&
            card.lastReviewedAt == null &&
            card.lastCramStudiedAt == null &&
            previousDiagnosticAppearances == 0

        if (neverTaken) return DiagnosticClassification.NEVER_TAKEN

        val reviewAcc = if (card.reviewCount > 0) {
            card.correctCount.toDouble() / card.reviewCount.toDouble()
        } else {
            1.0
        }
        val struggling = card.status == CardStatus.RELEARNING ||
            card.lapses >= 2 ||
            card.difficulty >= 6.5 ||
            (card.reviewCount > 0 && reviewAcc < 0.60)

        return if (struggling) DiagnosticClassification.DIFFICULT else DiagnosticClassification.MODERATE
    }

    fun buildEligibleCandidates(
        cards: List<CardEntity>,
        decks: List<DeckEntity>,
        categories: List<CategoryEntity>,
        pastCompletedAssessments: List<DiagnosticAssessmentEntity>,
        pastCompletedResults: List<DiagnosticQuestionResultEntity>
    ): Pair<List<DiagnosticEligibleCandidate>, Int> {
        val activeDecks = decks.filter { it.deletedAt == null && !it.isArchived }
        val decksById = activeDecks.associateBy { it.id }
        val activeCategories = categories.filter { it.deletedAt == null }
        val categoriesById = activeCategories.associateBy { it.id }

        val assessmentCompletedAtById = pastCompletedAssessments
            .filter { it.status == DiagnosticAssessmentStatus.COMPLETED }
            .associate { it.id to (it.completedAt ?: it.startedAt) }

        val historyByCardId = pastCompletedResults
            .filter { it.assessmentId in assessmentCompletedAtById }
            .groupBy { it.cardId }

        var excludedEasy = 0
        val candidates = ArrayList<DiagnosticEligibleCandidate>()

        for (card in cards) {
            if (card.deletedAt != null) continue
            val deck = decksById[card.deckId] ?: continue
            val mcqParts = resolveMcqParts(card) ?: continue

            val cardPast = historyByCardId[card.id].orEmpty()
            val prevAppearances = cardPast.size
            val classification = classifyCardForDiagnostic(card, prevAppearances)
            if (classification == null) {
                if (card.cramDifficulty == CramDifficulty.EASY) excludedEasy++
                continue
            }

            val explicitCat = resolveExplicitCategory(card, deck, decksById, categoriesById)
            var resolvedCat = explicitCat
            var wasAutoCategorized = false
            var needsManualCategorization = false

            if (resolvedCat == null) {
                val autoResult = OfflineCategoryClassifier.classify(card, deck, activeCategories)
                if (autoResult.category != null) {
                    resolvedCat = autoResult.category
                    wasAutoCategorized = true
                } else {
                    needsManualCategorization = true
                }
            }

            val prevMisses = cardPast.count { !it.isCorrect }
            val lastDiagAt = cardPast.maxOfOrNull { assessmentCompletedAtById[it.assessmentId] ?: 0L }
            val wasPreviouslyAttempted = card.reviewCount > 0 ||
                card.cramReviewCount > 0 ||
                card.status != CardStatus.NEW ||
                card.lastReviewedAt != null ||
                card.lastCramStudiedAt != null ||
                prevAppearances > 0

            candidates.add(
                DiagnosticEligibleCandidate(
                    card = card,
                    deck = deck,
                    questionText = mcqParts.first,
                    choices = mcqParts.second,
                    correctAnswerLabelOrText = mcqParts.third.first,
                    rationale = mcqParts.third.second,
                    classification = classification,
                    categoryId = resolvedCat?.id,
                    categoryName = resolvedCat?.name,
                    wasAutoCategorized = wasAutoCategorized,
                    needsManualCategorization = needsManualCategorization,
                    wasPreviouslyAttempted = wasPreviouslyAttempted,
                    previousDiagnosticAppearances = prevAppearances,
                    previousDiagnosticMisses = prevMisses,
                    lastDiagnosticAt = lastDiagAt
                )
            )
        }

        return candidates to excludedEasy
    }

    fun selectDiagnosticQuestions(
        candidates: List<DiagnosticEligibleCandidate>,
        pastCompletedAssessments: List<DiagnosticAssessmentEntity>,
        pastCompletedResults: List<DiagnosticQuestionResultEntity>,
        targetTotal: Int = TARGET_TOTAL_QUESTIONS
    ): List<DiagnosticEligibleCandidate> {
        if (candidates.isEmpty() || targetTotal <= 0) return emptyList()

        val uniqueCandidates = candidates.distinctBy { it.card.id }
        if (uniqueCandidates.size <= targetTotal) {
            return interleaveByClassificationAndCategory(uniqueCandidates)
        }

        val latestAssessmentId = pastCompletedAssessments
            .filter { it.status == DiagnosticAssessmentStatus.COMPLETED }
            .maxByOrNull { it.completedAt ?: it.startedAt }
            ?.id
        val recentCardIds = if (latestAssessmentId != null) {
            pastCompletedResults.filter { it.assessmentId == latestAssessmentId }.map { it.cardId }.toSet()
        } else emptySet()

        val weakCategoryIds = buildCategoryWeaknessScores(pastCompletedResults)

        val difficultPool = uniqueCandidates
            .filter { it.classification == DiagnosticClassification.DIFFICULT }
            .sortedWith(candidateComparator(recentCardIds, weakCategoryIds))
            .toMutableList()
        val moderatePool = uniqueCandidates
            .filter { it.classification == DiagnosticClassification.MODERATE }
            .sortedWith(candidateComparator(recentCardIds, weakCategoryIds))
            .toMutableList()
        val neverTakenPool = uniqueCandidates
            .filter { it.classification == DiagnosticClassification.NEVER_TAKEN }
            .sortedWith(candidateComparator(recentCardIds, weakCategoryIds))
            .toMutableList()

        val quotas = mutableMapOf(
            DiagnosticClassification.DIFFICULT to minOf(DIFFICULT_TARGET, difficultPool.size),
            DiagnosticClassification.MODERATE to minOf(MODERATE_TARGET, moderatePool.size),
            DiagnosticClassification.NEVER_TAKEN to minOf(NEVER_TAKEN_TARGET, neverTakenPool.size)
        )

        var allocated = quotas.values.sum()
        val remainingCap = mutableMapOf(
            DiagnosticClassification.DIFFICULT to (difficultPool.size - quotas[DiagnosticClassification.DIFFICULT]!!),
            DiagnosticClassification.MODERATE to (moderatePool.size - quotas[DiagnosticClassification.MODERATE]!!),
            DiagnosticClassification.NEVER_TAKEN to (neverTakenPool.size - quotas[DiagnosticClassification.NEVER_TAKEN]!!)
        )

        // Dynamically redistribute unfilled quota slots evenly across remaining non-empty pools
        val redistributionOrder = listOf(
            DiagnosticClassification.DIFFICULT,
            DiagnosticClassification.MODERATE,
            DiagnosticClassification.NEVER_TAKEN
        )
        while (allocated < targetTotal && remainingCap.values.any { it > 0 }) {
            var addedInPass = false
            for (cls in redistributionOrder) {
                if (allocated >= targetTotal) break
                val cap = remainingCap[cls] ?: 0
                if (cap > 0) {
                    quotas[cls] = (quotas[cls] ?: 0) + 1
                    remainingCap[cls] = cap - 1
                    allocated++
                    addedInPass = true
                }
            }
            if (!addedInPass) break
        }

        val pickedIds = HashSet<String>()
        val selected = ArrayList<DiagnosticEligibleCandidate>(allocated)
        val selectedPerCategory = HashMap<String, Int>()

        fun pickFromPool(pool: MutableList<DiagnosticEligibleCandidate>, count: Int) {
            repeat(count) {
                val eligibleLeft = pool.filter { it.card.id !in pickedIds }
                if (eligibleLeft.isEmpty()) return
                // Prefer candidates from categories with fewer selections so far (category diversity)
                val best = eligibleLeft.minByOrNull { cand ->
                    val catKey = cand.categoryId ?: "__uncategorized__"
                    val catCount = selectedPerCategory[catKey] ?: 0
                    catCount * 10
                } ?: eligibleLeft.first()
                pickedIds.add(best.card.id)
                selected.add(best)
                val catKey = best.categoryId ?: "__uncategorized__"
                selectedPerCategory[catKey] = (selectedPerCategory[catKey] ?: 0) + 1
                pool.removeAll { it.card.id == best.card.id }
            }
        }

        pickFromPool(difficultPool, quotas[DiagnosticClassification.DIFFICULT] ?: 0)
        pickFromPool(moderatePool, quotas[DiagnosticClassification.MODERATE] ?: 0)
        pickFromPool(neverTakenPool, quotas[DiagnosticClassification.NEVER_TAKEN] ?: 0)

        return interleaveByClassificationAndCategory(selected.distinctBy { it.card.id })
    }

    private fun buildCategoryWeaknessScores(results: List<DiagnosticQuestionResultEntity>): Map<String, Double> {
        return results
            .filter { it.categoryIdSnapshot != null }
            .groupBy { it.categoryIdSnapshot!! }
            .filterValues { it.size >= MIN_CATEGORY_SAMPLE }
            .mapValues { (_, list) ->
                val correct = list.count { it.isCorrect }
                1.0 - (correct.toDouble() / list.size.toDouble())
            }
    }

    private fun candidateComparator(
        recentCardIds: Set<String>,
        weakCategoryIds: Map<String, Double>
    ): Comparator<DiagnosticEligibleCandidate> = Comparator { a, b ->
        // 1. Deprioritize cards shown in the immediately previous completed assessment
        val aRecent = if (a.card.id in recentCardIds) 1 else 0
        val bRecent = if (b.card.id in recentCardIds) 1 else 0
        if (aRecent != bRecent) return@Comparator aRecent.compareTo(bRecent)

        // 2. Prioritize fewer diagnostic appearances (rotate pool cleanly)
        if (a.previousDiagnosticAppearances != b.previousDiagnosticAppearances) {
            return@Comparator a.previousDiagnosticAppearances.compareTo(b.previousDiagnosticAppearances)
        }

        // 3. Prioritize weak categories and prior misses
        val aWeak = (a.categoryId?.let { weakCategoryIds[it] } ?: 0.0) + (a.previousDiagnosticMisses * 0.35)
        val bWeak = (b.categoryId?.let { weakCategoryIds[it] } ?: 0.0) + (b.previousDiagnosticMisses * 0.35)
        if (aWeak != bWeak) return@Comparator bWeak.compareTo(aWeak)

        // 4. Older last diagnostic timestamp comes first
        val aLast = a.lastDiagnosticAt ?: 0L
        val bLast = b.lastDiagnosticAt ?: 0L
        if (aLast != bLast) return@Comparator aLast.compareTo(bLast)

        // 5. Higher FSRS difficulty / lapses first
        if (a.card.lapses != b.card.lapses) return@Comparator b.card.lapses.compareTo(a.card.lapses)
        if (a.card.difficulty != b.card.difficulty) return@Comparator b.card.difficulty.compareTo(a.card.difficulty)

        a.card.id.compareTo(b.card.id)
    }

    private fun interleaveByClassificationAndCategory(
        items: List<DiagnosticEligibleCandidate>
    ): List<DiagnosticEligibleCandidate> {
        if (items.size <= 2) return items
        val buckets = mapOf(
            DiagnosticClassification.DIFFICULT to items.filter { it.classification == DiagnosticClassification.DIFFICULT }.toMutableList(),
            DiagnosticClassification.MODERATE to items.filter { it.classification == DiagnosticClassification.MODERATE }.toMutableList(),
            DiagnosticClassification.NEVER_TAKEN to items.filter { it.classification == DiagnosticClassification.NEVER_TAKEN }.toMutableList()
        )
        val result = ArrayList<DiagnosticEligibleCandidate>(items.size)
        val order = listOf(
            DiagnosticClassification.DIFFICULT,
            DiagnosticClassification.MODERATE,
            DiagnosticClassification.NEVER_TAKEN
        )
        while (result.size < items.size) {
            var progressed = false
            for (cls in order) {
                val b = buckets[cls] ?: continue
                if (b.isNotEmpty()) {
                    result.add(b.removeAt(0))
                    progressed = true
                }
            }
            if (!progressed) break
        }
        return result
    }

    fun buildPoolPreview(
        cards: List<CardEntity>,
        decks: List<DeckEntity>,
        categories: List<CategoryEntity>,
        pastCompletedAssessments: List<DiagnosticAssessmentEntity>,
        pastCompletedResults: List<DiagnosticQuestionResultEntity>
    ): DiagnosticPoolPreview {
        val (candidates, excludedEasy) = buildEligibleCandidates(
            cards = cards,
            decks = decks,
            categories = categories,
            pastCompletedAssessments = pastCompletedAssessments,
            pastCompletedResults = pastCompletedResults
        )
        val selected = selectDiagnosticQuestions(
            candidates = candidates,
            pastCompletedAssessments = pastCompletedAssessments,
            pastCompletedResults = pastCompletedResults,
            targetTotal = TARGET_TOTAL_QUESTIONS
        )
        return DiagnosticPoolPreview(
            eligibleTotal = candidates.size,
            difficultAvailable = candidates.count { it.classification == DiagnosticClassification.DIFFICULT },
            moderateAvailable = candidates.count { it.classification == DiagnosticClassification.MODERATE },
            neverTakenAvailable = candidates.count { it.classification == DiagnosticClassification.NEVER_TAKEN },
            excludedEasyCount = excludedEasy,
            uncategorizedAvailable = candidates.count { it.needsManualCategorization },
            plannedTotal = selected.size,
            plannedDifficult = selected.count { it.classification == DiagnosticClassification.DIFFICULT },
            plannedModerate = selected.count { it.classification == DiagnosticClassification.MODERATE },
            plannedNeverTaken = selected.count { it.classification == DiagnosticClassification.NEVER_TAKEN }
        )
    }

    fun createAssessmentAndResults(
        assessmentId: String,
        selected: List<DiagnosticEligibleCandidate>,
        nowMs: Long = System.currentTimeMillis(),
        idGenerator: (Int) -> String
    ): Pair<DiagnosticAssessmentEntity, List<DiagnosticQuestionResultEntity>> {
        val results = selected.mapIndexed { idx, c ->
            DiagnosticQuestionResultEntity(
                id = idGenerator(idx),
                assessmentId = assessmentId,
                orderIndex = idx,
                cardId = c.card.id,
                sourceDeckId = c.deck.id,
                sourceDeckTitleSnapshot = c.deck.title,
                questionTextSnapshot = c.questionText,
                choicesJsonSnapshot = encodeChoices(c.choices),
                correctAnswerSnapshot = c.correctAnswerLabelOrText,
                rationaleSnapshot = c.rationale,
                selectedAnswer = null,
                isCorrect = false,
                isUnanswered = false,
                responseTimeMs = 0L,
                classificationSnapshot = c.classification,
                categoryIdSnapshot = c.categoryId,
                categoryNameSnapshot = c.categoryName,
                wasPreviouslyAttempted = c.wasPreviouslyAttempted,
                previousDiagnosticAppearances = c.previousDiagnosticAppearances,
                wasAutoCategorized = c.wasAutoCategorized,
                needsManualCategorization = c.needsManualCategorization,
                questionStartedAt = if (idx == 0) nowMs else null,
                questionDeadlineAt = if (idx == 0) nowMs + QUESTION_DURATION_MS else null,
                answeredAt = null
            )
        }
        val assessment = DiagnosticAssessmentEntity(
            id = assessmentId,
            startedAt = nowMs,
            completedAt = null,
            status = DiagnosticAssessmentStatus.IN_PROGRESS,
            currentQuestionIndex = 0,
            totalQuestions = results.size,
            difficultCount = results.count { it.classificationSnapshot == DiagnosticClassification.DIFFICULT },
            moderateCount = results.count { it.classificationSnapshot == DiagnosticClassification.MODERATE },
            neverTakenCount = results.count { it.classificationSnapshot == DiagnosticClassification.NEVER_TAKEN },
            discoveredCategorizedCount = results.count {
                it.classificationSnapshot == DiagnosticClassification.NEVER_TAKEN && !it.needsManualCategorization
            },
            discoveredUncategorizedCount = results.count { it.needsManualCategorization },
            updatedAt = nowMs
        )
        return assessment to results
    }

    fun syncSessionClock(
        assessment: DiagnosticAssessmentEntity,
        results: List<DiagnosticQuestionResultEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): DiagnosticClockSyncResult {
        if (assessment.status == DiagnosticAssessmentStatus.COMPLETED || results.isEmpty()) {
            return DiagnosticClockSyncResult(
                updatedAssessment = assessment,
                updatedResults = results,
                activeQuestion = null,
                expiredQuestionIds = emptyList(),
                newlyCompleted = false
            )
        }

        val sorted = results.sortedBy { it.orderIndex }.toMutableList()
        val expiredIds = mutableListOf<String>()

        for (i in sorted.indices) {
            val item = sorted[i]
            val unresolved = item.selectedAnswer == null && !item.isUnanswered
            val deadline = item.questionDeadlineAt
            if (unresolved && deadline != null && nowMs >= deadline) {
                val startedAt = item.questionStartedAt ?: (deadline - QUESTION_DURATION_MS)
                sorted[i] = item.copy(
                    selectedAnswer = null,
                    isCorrect = false,
                    isUnanswered = true,
                    answeredAt = deadline,
                    responseTimeMs = (deadline - startedAt).coerceIn(0L, QUESTION_DURATION_MS)
                )
                expiredIds.add(item.id)
            }
        }

        val nextIdx = sorted.indexOfFirst { it.selectedAnswer == null && !it.isUnanswered }
        if (nextIdx < 0) {
            val finalized = computeFinalizedAssessment(assessment, sorted, completedAt = nowMs)
            return DiagnosticClockSyncResult(
                updatedAssessment = finalized,
                updatedResults = sorted,
                activeQuestion = null,
                expiredQuestionIds = expiredIds,
                newlyCompleted = true
            )
        }

        var active = sorted[nextIdx]
        if (active.questionStartedAt == null || active.questionDeadlineAt == null) {
            active = active.copy(
                questionStartedAt = nowMs,
                questionDeadlineAt = nowMs + QUESTION_DURATION_MS
            )
            sorted[nextIdx] = active
        }

        val updatedAssessment = assessment.copy(
            currentQuestionIndex = active.orderIndex,
            updatedAt = nowMs
        )

        return DiagnosticClockSyncResult(
            updatedAssessment = updatedAssessment,
            updatedResults = sorted,
            activeQuestion = active,
            expiredQuestionIds = expiredIds,
            newlyCompleted = false
        )
    }

    fun computeFinalizedAssessment(
        assessment: DiagnosticAssessmentEntity,
        results: List<DiagnosticQuestionResultEntity>,
        completedAt: Long = System.currentTimeMillis()
    ): DiagnosticAssessmentEntity {
        val total = results.size
        val correct = results.count { it.isCorrect }
        val unanswered = results.count { it.isUnanswered }
        val incorrect = (total - correct - unanswered).coerceAtLeast(0)
        val accuracy = if (total > 0) ((correct * 100.0) / total.toDouble()).roundToInt() else 0
        val totalDuration = results.sumOf { it.responseTimeMs.coerceAtLeast(0L) }

        return assessment.copy(
            completedAt = assessment.completedAt ?: completedAt,
            status = DiagnosticAssessmentStatus.COMPLETED,
            currentQuestionIndex = total,
            totalQuestions = total,
            correctCount = correct,
            incorrectCount = incorrect,
            unansweredCount = unanswered,
            accuracyPercent = accuracy,
            difficultCount = results.count { it.classificationSnapshot == DiagnosticClassification.DIFFICULT },
            moderateCount = results.count { it.classificationSnapshot == DiagnosticClassification.MODERATE },
            neverTakenCount = results.count { it.classificationSnapshot == DiagnosticClassification.NEVER_TAKEN },
            discoveredCategorizedCount = results.count {
                it.classificationSnapshot == DiagnosticClassification.NEVER_TAKEN && it.categoryIdSnapshot != null
            },
            discoveredUncategorizedCount = results.count {
                it.categoryIdSnapshot == null || it.needsManualCategorization
            },
            totalDurationMs = totalDuration,
            updatedAt = completedAt
        )
    }

    fun buildResultsReport(
        assessment: DiagnosticAssessmentEntity,
        results: List<DiagnosticQuestionResultEntity>,
        allCompletedAssessments: List<DiagnosticAssessmentEntity>,
        allCompletedResults: List<DiagnosticQuestionResultEntity>
    ): DiagnosticResultsReport {
        val orderedResults = results.sortedBy { it.orderIndex }
        val sortedHistory = allCompletedAssessments
            .filter { it.status == DiagnosticAssessmentStatus.COMPLETED }
            .sortedByDescending { it.completedAt ?: it.startedAt }

        val currentIdxInHistory = sortedHistory.indexOfFirst { it.id == assessment.id }
        val previousAssessment = if (currentIdxInHistory >= 0 && currentIdxInHistory + 1 < sortedHistory.size) {
            sortedHistory[currentIdxInHistory + 1]
        } else {
            sortedHistory.firstOrNull {
                it.id != assessment.id && (it.completedAt ?: 0L) <= (assessment.completedAt ?: Long.MAX_VALUE)
            }
        }
        val previousResults = previousAssessment?.let { prev ->
            allCompletedResults.filter { it.assessmentId == prev.id }
        }.orEmpty()

        val prevAccuracyByCategory = previousResults
            .filter { it.categoryIdSnapshot != null && it.categoryNameSnapshot != null }
            .groupBy { it.categoryIdSnapshot!! }
            .mapValues { (_, list) ->
                ((list.count { it.isCorrect } * 100.0) / list.size.coerceAtLeast(1)).roundToInt()
            }

        // Category performance strictly excludes uncategorized questions
        val categoryPerformances = orderedResults
            .filter { it.categoryIdSnapshot != null && !it.categoryNameSnapshot.isNullOrBlank() }
            .groupBy { it.categoryIdSnapshot!! }
            .map { (catId, catResults) ->
                val catName = catResults.firstNotNullOfOrNull { it.categoryNameSnapshot } ?: "Category"
                val total = catResults.size
                val correct = catResults.count { it.isCorrect }
                val unanswered = catResults.count { it.isUnanswered }
                val incorrect = (total - correct - unanswered).coerceAtLeast(0)
                val accuracy = if (total > 0) ((correct * 100.0) / total.toDouble()).roundToInt() else 0
                val level = when {
                    total < MIN_CATEGORY_SAMPLE -> DiagnosticCategoryLevel.INSUFFICIENT_DATA
                    accuracy < 60 -> DiagnosticCategoryLevel.WEAKNESS
                    accuracy < 80 -> DiagnosticCategoryLevel.DEVELOPING
                    else -> DiagnosticCategoryLevel.PROFICIENT
                }
                val prevAcc = prevAccuracyByCategory[catId]
                DiagnosticCategoryPerformance(
                    categoryId = catId,
                    categoryName = catName,
                    totalCount = total,
                    correctCount = correct,
                    incorrectCount = incorrect,
                    unansweredCount = unanswered,
                    accuracyPercent = accuracy,
                    level = level,
                    previousAccuracyPercent = prevAcc,
                    accuracyDelta = prevAcc?.let { accuracy - it },
                    discoveredNewCount = catResults.count { it.classificationSnapshot == DiagnosticClassification.NEVER_TAKEN },
                    autoCategorizedCount = catResults.count { it.wasAutoCategorized }
                )
            }
            .sortedWith(
                compareBy<DiagnosticCategoryPerformance> {
                    when (it.level) {
                        DiagnosticCategoryLevel.WEAKNESS -> 0
                        DiagnosticCategoryLevel.DEVELOPING -> 1
                        DiagnosticCategoryLevel.PROFICIENT -> 2
                        DiagnosticCategoryLevel.INSUFFICIENT_DATA -> 3
                    }
                }.thenBy { it.accuracyPercent }.thenBy { it.categoryName.lowercase() }
            )

        val classificationBreakdowns = DiagnosticClassification.entries.mapNotNull { cls ->
            val group = orderedResults.filter { it.classificationSnapshot == cls }
            if (group.isEmpty()) return@mapNotNull null
            val correct = group.count { it.isCorrect }
            val unanswered = group.count { it.isUnanswered }
            val incorrect = (group.size - correct - unanswered).coerceAtLeast(0)
            val acc = ((correct * 100.0) / group.size.toDouble()).roundToInt()
            DiagnosticClassificationBreakdown(
                classification = cls,
                totalCount = group.size,
                correctCount = correct,
                incorrectCount = incorrect,
                unansweredCount = unanswered,
                accuracyPercent = acc
            )
        }

        val weekComparison = previousAssessment?.let { prev ->
            DiagnosticWeekComparison(
                previousAssessmentId = prev.id,
                previousCompletedAt = prev.completedAt ?: prev.startedAt,
                previousAccuracyPercent = prev.accuracyPercent,
                currentAccuracyPercent = assessment.accuracyPercent,
                accuracyDelta = assessment.accuracyPercent - prev.accuracyPercent,
                previousUnansweredCount = prev.unansweredCount,
                currentUnansweredCount = assessment.unansweredCount
            )
        }

        val uncategorizedResults = orderedResults.filter {
            it.categoryIdSnapshot == null || it.needsManualCategorization
        }

        val recurringMistakes = allCompletedResults
            .groupBy { it.cardId }
            .mapNotNull { (cardId, attempts) ->
                val missed = attempts.count { !it.isCorrect }
                if (missed >= 2) {
                    val latest = attempts.first()
                    DiagnosticRecurringMistake(
                        cardId = cardId,
                        questionPreview = latest.questionTextSnapshot,
                        deckId = latest.sourceDeckId,
                        deckTitle = latest.sourceDeckTitleSnapshot,
                        categoryName = latest.categoryNameSnapshot,
                        totalAppearances = attempts.size,
                        missedCount = missed
                    )
                } else {
                    null
                }
            }
            .sortedWith(compareByDescending<DiagnosticRecurringMistake> { it.missedCount }.thenByDescending { it.totalAppearances })
            .take(8)

        val levelByCategoryId = categoryPerformances.associate { it.categoryId to it.level }
        val recommendations = orderedResults
            .filter { !it.isCorrect }
            .groupBy { it.sourceDeckId }
            .map { (deckId, misses) ->
                val first = misses.first()
                val catLevel = first.categoryIdSnapshot?.let { levelByCategoryId[it] }
                    ?: DiagnosticCategoryLevel.INSUFFICIENT_DATA
                val catLabel = first.categoryNameSnapshot
                val reason = when {
                    catLevel == DiagnosticCategoryLevel.WEAKNESS && catLabel != null ->
                        "Weakness in $catLabel (${misses.size} missed)"
                    first.needsManualCategorization || catLabel == null ->
                        "${misses.size} missed (uncategorized deck)"
                    else ->
                        "${misses.size} missed question(s) in this diagnostic"
                }
                DiagnosticReviewRecommendation(
                    deckId = deckId,
                    deckTitle = first.sourceDeckTitleSnapshot,
                    categoryName = catLabel,
                    reason = reason,
                    missedCount = misses.size,
                    level = catLevel
                )
            }
            .sortedWith(
                compareBy<DiagnosticReviewRecommendation> {
                    if (it.level == DiagnosticCategoryLevel.WEAKNESS) 0 else 1
                }.thenByDescending { it.missedCount }
            )

        return DiagnosticResultsReport(
            assessment = assessment,
            results = orderedResults,
            allCompletedHistory = sortedHistory,
            categoryPerformances = categoryPerformances,
            classificationBreakdowns = classificationBreakdowns,
            weekComparison = weekComparison,
            uncategorizedResults = uncategorizedResults,
            recurringMistakes = recurringMistakes,
            recommendations = recommendations,
            uncategorizedCorrectCount = uncategorizedResults.count { it.isCorrect },
            uncategorizedIncorrectCount = uncategorizedResults.count { !it.isCorrect }
        )
    }
}
