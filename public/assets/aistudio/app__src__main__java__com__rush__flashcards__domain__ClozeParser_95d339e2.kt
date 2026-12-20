package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity

data class StudyCardPrompt(
    val card: CardEntity,
    val activeClozeIndex: Int? = null,
    val totalClozeCount: Int = 0
) {
    val promptKey: String get() = if (activeClozeIndex != null) "${card.id}_c$activeClozeIndex" else card.id
}

object ClozeParser {
    private val CLOZE_REGEX = Regex("""\{\{c(\d+)::([^}]*?)(?:::([^}]*?))?\}\}""")

    fun hasClozeSyntax(text: String): Boolean = CLOZE_REGEX.containsMatchIn(text)

    fun extractClozeIndices(text: String): List<Int> {
        return CLOZE_REGEX.findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .distinct()
            .sorted()
            .toList()
    }

    fun nextClozeIndex(text: String): Int {
        val maxIdx = extractClozeIndices(text).maxOrNull() ?: 0
        return maxIdx + 1
    }

    /**
     * Renders the question side for a cloze card:
     * - Clozes matching [activeClozeIndex] (or all clozes if null) are hidden as "[...]" or "[hint]".
     * - Other clozes are shown as their plain answer text so each deletion is tested independently.
     */
    fun renderPrompt(text: String, activeClozeIndex: Int? = null): String {
        return CLOZE_REGEX.replace(text) { match ->
            val idx = match.groupValues[1].toIntOrNull()
            val answer = match.groupValues[2]
            val hint = match.groupValues[3]
            if (activeClozeIndex == null || idx == activeClozeIndex) {
                if (hint.isNotBlank()) "[$hint]" else "[...]"
            } else {
                answer
            }
        }
    }

    /**
     * Renders the revealed answer text for a cloze card, highlighting the revealed cloze term.
     */
    fun renderRevealed(text: String, activeClozeIndex: Int? = null): String {
        return CLOZE_REGEX.replace(text) { match ->
            val idx = match.groupValues[1].toIntOrNull()
            val answer = match.groupValues[2]
            if (activeClozeIndex == null || idx == activeClozeIndex) {
                "**$answer**"
            } else {
                answer
            }
        }
    }

    /**
     * Extracts just the hidden answer(s) for [activeClozeIndex].
     */
    fun extractTargetAnswers(text: String, activeClozeIndex: Int? = null): String {
        val answers = CLOZE_REGEX.findAll(text)
            .filter { activeClozeIndex == null || it.groupValues[1].toIntOrNull() == activeClozeIndex }
            .map { it.groupValues[2].trim() }
            .filter { it.isNotBlank() }
            .toList()
        return answers.joinToString(" • ")
    }

    /**
     * Expands a list of cards into study prompts so multi-cloze cards ({{c1::...}}, {{c2::...}})
     * are tested separately when appropriate.
     */
    fun expandCardsForStudy(cards: List<CardEntity>): List<StudyCardPrompt> {
        val out = mutableListOf<StudyCardPrompt>()
        for (card in cards) {
            val indices = extractClozeIndices(card.front)
            if (indices.isEmpty()) {
                out.add(StudyCardPrompt(card = card, activeClozeIndex = null, totalClozeCount = 0))
            } else {
                indices.forEach { idx ->
                    out.add(StudyCardPrompt(card = card, activeClozeIndex = idx, totalClozeCount = indices.size))
                }
            }
        }
        return out
    }
}
