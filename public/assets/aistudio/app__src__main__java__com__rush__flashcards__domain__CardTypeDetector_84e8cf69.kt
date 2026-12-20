package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.data.local.entity.StudyCardFilter
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class McqChoice(
    val label: String,
    val text: String
)

@Serializable
data class McqMetadata(
    val question: String,
    val choices: List<McqChoice>,
    val correctAnswer: String? = null,
    val rationale: String? = null
)

@Serializable
private data class CardTypeMetadataEnvelope(
    val manualOverride: Boolean = false,
    val mcq: McqMetadata? = null
)

data class CardDetectionResult(
    val cardType: CardType,
    val mcqMetadata: McqMetadata? = null,
    val metadataJson: String? = null,
    val isManualOverride: Boolean = false
)

object CardTypeDetector {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val allowedLabels = listOf("A", "B", "C", "D", "E", "F", "G", "H")
    private val optionLineRegex = Regex("""^\s*([A-H])\.\s+(.+?)\s*$""")
    private val inlineOptionRegex = Regex("""(?<!\w)([A-H])\.\s+""")

    fun isManualOverride(rawJson: String?): Boolean {
        if (rawJson.isNullOrBlank()) return false
        return runCatching {
            val el = json.parseToJsonElement(rawJson)
            val obj = el as? JsonObject ?: return@runCatching false
            obj["manualOverride"]?.jsonPrimitive?.booleanOrNull ?: false
        }.getOrDefault(false)
    }

    fun detect(
        front: String,
        back: String,
        notes: String = "",
        explicitCardType: CardType? = null,
        existingMetadataJson: String? = null,
        structuredFields: Map<String, String> = emptyMap(),
        isClozeModel: Boolean = false,
        currentCardType: CardType = CardType.BASIC,
        manualOverride: Boolean? = null,
        overrideMcqMetadata: McqMetadata? = null
    ): CardDetectionResult {
        val existingMeta = parseMcqMetadata(existingMetadataJson)
        val effectiveManual = manualOverride ?: isManualOverride(existingMetadataJson)

        if (explicitCardType != null) {
            val resolvedManual = manualOverride ?: true
            val meta = when (explicitCardType) {
                CardType.MULTIPLE_CHOICE -> {
                    overrideMcqMetadata
                        ?: parseStructuredMcq(structuredFields)
                        ?: parseInlineOrLineMcq(front, back, notes, existingMeta)
                        ?: existingMeta
                        ?: fallbackMcqFromCard(front, back, notes)
                }
                CardType.CLOZE, CardType.BASIC -> {
                    overrideMcqMetadata
                        ?: existingMeta
                        ?: parseInlineOrLineMcq(front, back, notes, null)
                }
            }
            return CardDetectionResult(
                cardType = explicitCardType,
                mcqMetadata = meta,
                metadataJson = encodeMetadata(meta, resolvedManual),
                isManualOverride = resolvedManual
            )
        }

        if (effectiveManual) {
            val meta = overrideMcqMetadata
                ?: if (currentCardType == CardType.MULTIPLE_CHOICE) {
                    parseStructuredMcq(structuredFields)
                        ?: parseInlineOrLineMcq(front, back, notes, existingMeta)
                        ?: existingMeta
                } else {
                    existingMeta ?: parseInlineOrLineMcq(front, back, notes, null)
                }
            return CardDetectionResult(
                cardType = currentCardType,
                mcqMetadata = meta,
                metadataJson = encodeMetadata(meta, true),
                isManualOverride = true
            )
        }

        // 1. Check structured Anki MCQ fields if provided
        val structuredMcq = parseStructuredMcq(structuredFields)
        if (structuredMcq != null && structuredMcq.choices.size >= 3) {
            val resolvedMeta = overrideMcqMetadata ?: structuredMcq
            return CardDetectionResult(
                cardType = CardType.MULTIPLE_CHOICE,
                mcqMetadata = resolvedMeta,
                metadataJson = encodeMetadata(resolvedMeta, false),
                isManualOverride = false
            )
        }

        // 2. Strict automatic MCQ detection: consecutive uppercase A., B., C. (optional D.-H.)
        val detectedMcq = parseInlineOrLineMcq(front, back, notes, existingMeta)
        if (detectedMcq != null && hasConsecutiveLabelsFromA(detectedMcq.choices.map { it.label })) {
            val resolvedMeta = overrideMcqMetadata ?: detectedMcq
            return CardDetectionResult(
                cardType = CardType.MULTIPLE_CHOICE,
                mcqMetadata = resolvedMeta,
                metadataJson = encodeMetadata(resolvedMeta, false),
                isManualOverride = false
            )
        }

        // 3. Cloze detection
        if (isClozeModel || ClozeParser.hasClozeSyntax(front)) {
            val resolvedMeta = overrideMcqMetadata ?: existingMeta
            return CardDetectionResult(
                cardType = CardType.CLOZE,
                mcqMetadata = resolvedMeta,
                metadataJson = encodeMetadata(resolvedMeta, false),
                isManualOverride = false
            )
        }

        // 4. Default unidentified cards to BASIC
        val resolvedMeta = overrideMcqMetadata ?: existingMeta
        return CardDetectionResult(
            cardType = CardType.BASIC,
            mcqMetadata = resolvedMeta,
            metadataJson = encodeMetadata(resolvedMeta, false),
            isManualOverride = false
        )
    }

    fun classifyManually(
        card: CardEntity,
        targetType: CardType,
        overrideMcq: McqMetadata? = null
    ): CardEntity {
        val result = detect(
            front = card.front,
            back = card.back,
            notes = card.notes,
            explicitCardType = targetType,
            existingMetadataJson = card.typeMetadataJson,
            isClozeModel = targetType == CardType.CLOZE,
            currentCardType = targetType,
            manualOverride = true,
            overrideMcqMetadata = overrideMcq
        )
        return card.copy(
            cardType = result.cardType,
            typeMetadataJson = result.metadataJson,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun encodeMetadata(mcq: McqMetadata?, manualOverride: Boolean = false): String? {
        if (mcq == null && !manualOverride) return null
        return json.encodeToString(
            CardTypeMetadataEnvelope(
                manualOverride = manualOverride,
                mcq = mcq
            )
        )
    }

    fun encodeMcqMetadata(meta: McqMetadata, manualOverride: Boolean = false): String {
        return encodeMetadata(meta, manualOverride) ?: json.encodeToString(meta)
    }

    fun parseMcqMetadata(rawJson: String?): McqMetadata? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val el = json.parseToJsonElement(rawJson)
            val obj = el as? JsonObject
            if (obj != null && ("mcq" in obj || "manualOverride" in obj)) {
                val env = json.decodeFromString<CardTypeMetadataEnvelope>(rawJson)
                env.mcq?.takeIf { it.choices.isNotEmpty() || it.question.isNotBlank() || it.correctAnswer != null || it.rationale != null }
            } else {
                val parsed = json.decodeFromString<McqMetadata>(rawJson)
                if (parsed.choices.isNotEmpty() || parsed.question.isNotBlank() || parsed.correctAnswer != null || parsed.rationale != null) {
                    parsed
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun hasConsecutiveLabelsFromA(labels: List<String>): Boolean {
        val normalized = labels.map { it.trim().uppercase() }
        if (normalized.size < 3 || normalized.size > allowedLabels.size) return false
        for (i in normalized.indices) {
            if (normalized[i] != allowedLabels[i]) return false
        }
        return true
    }

    private fun parseStructuredMcq(fields: Map<String, String>): McqMetadata? {
        if (fields.isEmpty()) return null
        val lowerMap = fields.mapKeys { it.key.trim().lowercase() }

        val question = listOf("question", "prompt", "stem", "front", "q")
            .firstNotNullOfOrNull { lowerMap[it]?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        val choices = mutableListOf<McqChoice>()
        for (label in allowedLabels) {
            val lower = label.lowercase()
            val rawOpt = lowerMap["option$lower"]
                ?: lowerMap["option_$lower"]
                ?: lowerMap["choice$lower"]
                ?: lowerMap["choice_$lower"]
                ?: lowerMap[lower]
            val cleanedOpt = rawOpt?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanedOpt != null) {
                choices.add(McqChoice(label = label, text = cleanedOpt))
            } else if (choices.isNotEmpty()) {
                break
            }
        }

        if (choices.size < 3) {
            val combinedOptions = listOf("options", "choices", "answers")
                .firstNotNullOfOrNull { lowerMap[it]?.trim()?.takeIf { s -> s.isNotEmpty() } }
            if (combinedOptions != null) {
                val parsedCombined = extractChoicesFromText(combinedOptions)
                if (parsedCombined.isNotEmpty()) {
                    choices.clear()
                    choices.addAll(parsedCombined)
                }
            }
        }

        if (!hasConsecutiveLabelsFromA(choices.map { it.label })) return null

        val answer = listOf("answer", "correct", "correctanswer", "correct_answer", "key", "back")
            .firstNotNullOfOrNull { lowerMap[it]?.trim()?.takeIf { s -> s.isNotEmpty() } }

        val rationale = listOf("rationale", "explanation", "explain", "notes", "back extra", "back_extra")
            .firstNotNullOfOrNull { lowerMap[it]?.trim()?.takeIf { s -> s.isNotEmpty() } }

        val resolvedQuestion = question.ifBlank {
            lowerMap.entries.firstOrNull { (k, v) ->
                v.isNotBlank() && k !in setOf(
                    "answer", "correct", "correctanswer", "correct_answer", "key",
                    "rationale", "explanation", "explain", "notes", "options", "choices"
                ) && !Regex("""^(option|choice)_?[a-h]$""").matches(k)
            }?.value?.trim().orEmpty()
        }

        return McqMetadata(
            question = resolvedQuestion,
            choices = choices,
            correctAnswer = answer,
            rationale = rationale
        )
    }

    private fun parseInlineOrLineMcq(
        front: String,
        back: String,
        notes: String,
        existingMeta: McqMetadata?
    ): McqMetadata? {
        val extracted = extractChoicesFromText(front)
        if (extracted.isEmpty() || !hasConsecutiveLabelsFromA(extracted.map { it.label })) {
            return null
        }

        val firstLabelPattern = Regex("""(?m)^\s*A\.\s+""")
        val firstMatch = firstLabelPattern.find(front)
        val stem = if (firstMatch != null) {
            front.substring(0, firstMatch.range.first).trim()
        } else {
            val inlineMatch = Regex("""(?<!\w)A\.\s+""").find(front)
            if (inlineMatch != null) front.substring(0, inlineMatch.range.first).trim() else ""
        }

        val answer = back.trim().takeIf { it.isNotEmpty() } ?: existingMeta?.correctAnswer
        val rationale = notes.trim().takeIf { it.isNotEmpty() } ?: existingMeta?.rationale

        return McqMetadata(
            question = stem.ifBlank { existingMeta?.question.orEmpty() },
            choices = extracted,
            correctAnswer = answer,
            rationale = rationale
        )
    }

    private fun extractChoicesFromText(text: String): List<McqChoice> {
        if (text.isBlank()) return emptyList()

        val lines = text.lines()
        val lineMatches = mutableListOf<Pair<String, String>>()
        var expectedIdx = 0

        for (line in lines) {
            val m = optionLineRegex.matchEntire(line)
            if (m != null) {
                val label = m.groupValues[1].uppercase()
                val optText = m.groupValues[2].trim()
                if (expectedIdx < allowedLabels.size && label == allowedLabels[expectedIdx] && optText.isNotEmpty()) {
                    lineMatches.add(label to optText)
                    expectedIdx++
                } else if (lineMatches.size >= 3) {
                    break
                } else if (label == "A" && optText.isNotEmpty()) {
                    lineMatches.clear()
                    lineMatches.add("A" to optText)
                    expectedIdx = 1
                } else if (lineMatches.isNotEmpty()) {
                    break
                }
            } else if (lineMatches.isNotEmpty() && line.isBlank()) {
                continue
            } else if (lineMatches.isNotEmpty()) {
                if (lineMatches.size >= 3) break
            }
        }

        if (lineMatches.size >= 3 && hasConsecutiveLabelsFromA(lineMatches.map { it.first })) {
            return lineMatches.map { (l, t) -> McqChoice(l, t) }
        }

        val matches = inlineOptionRegex.findAll(text).toList()
        if (matches.size >= 3) {
            val inlineChoices = mutableListOf<McqChoice>()
            var nextExpected = 0
            for (i in matches.indices) {
                val label = matches[i].groupValues[1].uppercase()
                if (nextExpected >= allowedLabels.size || label != allowedLabels[nextExpected]) {
                    if (inlineChoices.size >= 3) break
                    continue
                }
                val startIdx = matches[i].range.last + 1
                val endIdx = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
                val slice = text.substring(startIdx, endIdx).trim().trimEnd(',', ';')
                if (slice.isEmpty()) break
                inlineChoices.add(McqChoice(label, slice))
                nextExpected++
            }
            if (inlineChoices.size >= 3 && hasConsecutiveLabelsFromA(inlineChoices.map { it.label })) {
                return inlineChoices
            }
        }

        return emptyList()
    }

    private fun fallbackMcqFromCard(front: String, back: String, notes: String): McqMetadata {
        val parsed = parseInlineOrLineMcq(front, back, notes, null)
        if (parsed != null) return parsed
        val defaultChoices = listOf(
            McqChoice("A", back.trim().ifBlank { "Option A" }),
            McqChoice("B", "Option B"),
            McqChoice("C", "Option C")
        )
        return McqMetadata(
            question = front.trim(),
            choices = defaultChoices,
            correctAnswer = back.trim().takeIf { it.isNotEmpty() },
            rationale = notes.trim().takeIf { it.isNotEmpty() }
        )
    }

    fun resolveEffectiveCardType(card: CardEntity): CardType {
        if (card.cardType == CardType.MULTIPLE_CHOICE) return CardType.MULTIPLE_CHOICE
        if (isManualOverride(card.typeMetadataJson)) return card.cardType
        if (card.cardType == CardType.CLOZE) return CardType.CLOZE
        val detected = detect(
            front = card.front,
            back = card.back,
            notes = card.notes,
            existingMetadataJson = card.typeMetadataJson,
            currentCardType = card.cardType
        )
        return detected.cardType
    }

    fun matchesStudyFilter(card: CardEntity, filter: StudyCardFilter?): Boolean {
        if (filter == null) return true
        val effectiveType = resolveEffectiveCardType(card)
        return when (filter) {
            StudyCardFilter.FLASHCARDS -> effectiveType == CardType.BASIC || effectiveType == CardType.CLOZE
            StudyCardFilter.MCQ -> effectiveType == CardType.MULTIPLE_CHOICE
        }
    }
}
