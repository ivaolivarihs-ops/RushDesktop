package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.CramEvaluation
import com.rush.flashcards.data.local.entity.CramQuestionStateEntity
import com.rush.flashcards.data.local.entity.CramSessionEntity
import com.rush.flashcards.data.local.entity.CramSessionStatus
import com.rush.flashcards.data.local.entity.StudyCardFilter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.roundToInt

data class CramScoreSummary(
    val totalQuestions: Int,
    val evaluatedCount: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val unevaluatedCount: Int,
    val scoreOutOf100: Int,
    val accuracyPercent: Int,
    val skippedCount: Int = 0
)

object CramSessionEngine {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun canonicalDifficultyFilterKey(filters: Set<CramDifficulty>): String {
        val clean = filters.filter { it != CramDifficulty.NONE }
        if (clean.isEmpty()) return "ALL"
        return clean.map { it.name }.sorted().joinToString(",")
    }

    fun parseDifficultyFilterArg(filterStr: String?): Set<CramDifficulty> {
        if (filterStr.isNullOrBlank() || filterStr.trim().equals("ALL", ignoreCase = true)) {
            return emptySet()
        }
        return filterStr.split(",")
            .mapNotNull { token -> runCatching { CramDifficulty.valueOf(token.trim()) }.getOrNull() }
            .filter { it != CramDifficulty.NONE }
            .toSet()
    }

    fun canonicalCardFilterKey(cardFilter: StudyCardFilter?): String =
        (cardFilter ?: StudyCardFilter.FLASHCARDS).name

    fun encodeCardIdsOrder(cardIds: List<String>): String =
        json.encodeToString(cardIds)

    fun decodeCardIdsOrder(rawJson: String?): List<String> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(rawJson) }.getOrDefault(emptyList())
    }

    /**
     * Computes Cram statistics from unique per-card evaluations.
     * Multiple records with the same cardId are deduplicated before scoring so
     * changing an evaluation between RIGHT and WRONG never double-counts,
     * and skipped/unanswered questions are tracked separately.
     */
    fun computeScoreSummary(
        totalQuestions: Int,
        states: Collection<CramQuestionStateEntity>
    ): CramScoreSummary {
        val dedupedByCard = LinkedHashMap<String, CramQuestionStateEntity>()
        states.forEach { state ->
            val existing = dedupedByCard[state.cardId]
            if (existing == null || state.updatedAt >= existing.updatedAt) {
                dedupedByCard[state.cardId] = state
            }
        }
        val correct = dedupedByCard.values.count { it.evaluation == CramEvaluation.RIGHT }
        val wrong = dedupedByCard.values.count { it.evaluation == CramEvaluation.WRONG }
        val skipped = dedupedByCard.values.count { it.evaluation == null && it.isSkipped }
        val evaluated = correct + wrong
        val safeTotal = totalQuestions.coerceAtLeast(evaluated + skipped)
        val unevaluated = (safeTotal - evaluated).coerceAtLeast(0)
        val pct = if (evaluated > 0) {
            ((correct * 100.0) / evaluated).roundToInt().coerceIn(0, 100)
        } else {
            0
        }
        return CramScoreSummary(
            totalQuestions = safeTotal,
            evaluatedCount = evaluated,
            correctCount = correct,
            wrongCount = wrong,
            unevaluatedCount = unevaluated,
            scoreOutOf100 = pct,
            accuracyPercent = pct,
            skippedCount = skipped
        )
    }

    fun applyChoiceSelection(
        session: CramSessionEntity,
        existingStates: List<CramQuestionStateEntity>,
        cardId: String,
        orderIndex: Int,
        selectedChoiceLabel: String?,
        autoEvaluation: CramEvaluation?,
        nowMs: Long = System.currentTimeMillis(),
        idProvider: () -> String = { UUID.randomUUID().toString() }
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>> {
        val mutableStates = existingStates.toMutableList()
        val existingIdx = mutableStates.indexOfFirst { it.cardId == cardId }
        val effectiveEvaluation = if (selectedChoiceLabel == null) null else autoEvaluation
        if (existingIdx >= 0) {
            val prev = mutableStates[existingIdx]
            mutableStates[existingIdx] = prev.copy(
                orderIndex = orderIndex.coerceAtLeast(0),
                selectedChoiceLabel = selectedChoiceLabel,
                evaluation = when {
                    selectedChoiceLabel == null -> null
                    effectiveEvaluation != null -> effectiveEvaluation
                    else -> prev.evaluation
                },
                isSkipped = if (effectiveEvaluation != null) false else prev.isSkipped,
                evaluatedAt = when {
                    selectedChoiceLabel == null -> null
                    effectiveEvaluation != null -> nowMs
                    else -> prev.evaluatedAt
                },
                updatedAt = nowMs
            )
        } else {
            mutableStates.add(
                CramQuestionStateEntity(
                    id = idProvider(),
                    sessionId = session.id,
                    cardId = cardId,
                    orderIndex = orderIndex.coerceAtLeast(0),
                    selectedChoiceLabel = selectedChoiceLabel,
                    isRationaleRevealed = false,
                    evaluation = effectiveEvaluation,
                    isSkipped = false,
                    evaluatedAt = if (effectiveEvaluation != null) nowMs else null,
                    updatedAt = nowMs
                )
            )
        }

        val summary = computeScoreSummary(session.totalQuestions, mutableStates)
        val updatedSession = session.copy(
            totalQuestions = summary.totalQuestions,
            evaluatedCount = summary.evaluatedCount,
            correctCount = summary.correctCount,
            wrongCount = summary.wrongCount,
            scoreOutOf100 = summary.scoreOutOf100,
            accuracyPercent = summary.accuracyPercent,
            updatedAt = nowMs
        )
        return updatedSession to mutableStates
    }

    fun applyManualEvaluation(
        session: CramSessionEntity,
        existingStates: List<CramQuestionStateEntity>,
        cardId: String,
        orderIndex: Int,
        evaluation: CramEvaluation,
        nowMs: Long = System.currentTimeMillis(),
        idProvider: () -> String = { UUID.randomUUID().toString() }
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>> {
        val mutableStates = existingStates.toMutableList()
        val existingIdx = mutableStates.indexOfFirst { it.cardId == cardId }
        if (existingIdx >= 0) {
            mutableStates[existingIdx] = mutableStates[existingIdx].copy(
                orderIndex = orderIndex.coerceAtLeast(0),
                isRationaleRevealed = true,
                evaluation = evaluation,
                isSkipped = false,
                evaluatedAt = nowMs,
                updatedAt = nowMs
            )
        } else {
            mutableStates.add(
                CramQuestionStateEntity(
                    id = idProvider(),
                    sessionId = session.id,
                    cardId = cardId,
                    orderIndex = orderIndex.coerceAtLeast(0),
                    selectedChoiceLabel = null,
                    isRationaleRevealed = true,
                    evaluation = evaluation,
                    isSkipped = false,
                    evaluatedAt = nowMs,
                    updatedAt = nowMs
                )
            )
        }

        val summary = computeScoreSummary(session.totalQuestions, mutableStates)
        val updatedSession = session.copy(
            totalQuestions = summary.totalQuestions,
            evaluatedCount = summary.evaluatedCount,
            correctCount = summary.correctCount,
            wrongCount = summary.wrongCount,
            scoreOutOf100 = summary.scoreOutOf100,
            accuracyPercent = summary.accuracyPercent,
            updatedAt = nowMs
        )
        return updatedSession to mutableStates
    }

    fun markQuestionSkippedIfUnevaluated(
        session: CramSessionEntity,
        existingStates: List<CramQuestionStateEntity>,
        cardId: String,
        orderIndex: Int,
        nowMs: Long = System.currentTimeMillis(),
        idProvider: () -> String = { UUID.randomUUID().toString() }
    ): Pair<CramSessionEntity, List<CramQuestionStateEntity>> {
        val mutableStates = existingStates.toMutableList()
        val existingIdx = mutableStates.indexOfFirst { it.cardId == cardId }
        if (existingIdx >= 0) {
            val prev = mutableStates[existingIdx]
            if (prev.evaluation == null && !prev.isSkipped) {
                mutableStates[existingIdx] = prev.copy(
                    orderIndex = orderIndex.coerceAtLeast(0),
                    isSkipped = true,
                    updatedAt = nowMs
                )
            }
        } else {
            mutableStates.add(
                CramQuestionStateEntity(
                    id = idProvider(),
                    sessionId = session.id,
                    cardId = cardId,
                    orderIndex = orderIndex.coerceAtLeast(0),
                    selectedChoiceLabel = null,
                    isRationaleRevealed = false,
                    evaluation = null,
                    isSkipped = true,
                    evaluatedAt = null,
                    updatedAt = nowMs
                )
            )
        }
        val summary = computeScoreSummary(session.totalQuestions, mutableStates)
        val updatedSession = session.copy(
            totalQuestions = summary.totalQuestions,
            evaluatedCount = summary.evaluatedCount,
            correctCount = summary.correctCount,
            wrongCount = summary.wrongCount,
            scoreOutOf100 = summary.scoreOutOf100,
            accuracyPercent = summary.accuracyPercent,
            updatedAt = nowMs
        )
        return updatedSession to mutableStates
    }

    fun finalizeSession(
        session: CramSessionEntity,
        states: List<CramQuestionStateEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): CramSessionEntity {
        val summary = computeScoreSummary(session.totalQuestions, states)
        return session.copy(
            status = CramSessionStatus.COMPLETED,
            totalQuestions = summary.totalQuestions,
            evaluatedCount = summary.evaluatedCount,
            correctCount = summary.correctCount,
            wrongCount = summary.wrongCount,
            scoreOutOf100 = summary.scoreOutOf100,
            accuracyPercent = summary.accuracyPercent,
            completedAt = session.completedAt ?: nowMs,
            updatedAt = nowMs
        )
    }

    fun resolveOrderedQueueCards(
        orderedCardIds: List<String>,
        availableCards: List<CardEntity>
    ): List<CardEntity> {
        if (orderedCardIds.isEmpty()) return emptyList()
        val byId = availableCards.associateBy { it.id }
        return orderedCardIds.mapNotNull { byId[it] }
    }

    fun reorderRemainingCardIds(
        currentOrder: List<String>,
        fromIndex: Int,
        shuffledRemainingIds: List<String>
    ): List<String> {
        val safeIdx = fromIndex.coerceIn(0, currentOrder.size)
        return currentOrder.take(safeIdx) + shuffledRemainingIds
    }
}
