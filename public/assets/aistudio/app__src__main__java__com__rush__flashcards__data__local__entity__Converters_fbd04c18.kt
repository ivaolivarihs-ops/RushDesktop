package com.rush.flashcards.data.local.entity

import androidx.room.TypeConverter
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

enum class DeckSourceType { LOCAL, QUIZLET, BACKUP }
enum class CardStatus { NEW, LEARNING, REVIEW, RELEARNING }
enum class ReviewRating(val code: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }
enum class CramDifficulty { NONE, EASY, MODERATE, DIFFICULT }
enum class StudyMode { RECALL, CRAM }

@Serializable(with = ReviewTypeSerializer::class)
enum class ReviewType {
    SCHEDULED,
    CRAM,
    DIAGNOSTIC;

    companion object {
        fun fromRaw(raw: String?): ReviewType = when (raw?.trim()?.uppercase()) {
            "CRAM" -> CRAM
            "DIAGNOSTIC" -> DIAGNOSTIC
            // Legacy RECALL and unknown values map safely to SCHEDULED without losing history
            else -> SCHEDULED
        }
    }
}

object ReviewTypeSerializer : KSerializer<ReviewType> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ReviewType", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: ReviewType) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: Decoder): ReviewType =
        ReviewType.fromRaw(decoder.decodeString())
}

enum class FsrsParameterSetSource { DEFAULT, PERSONALIZED }

enum class CardType(val label: String) {
    BASIC("Basic"),
    CLOZE("Cloze Deletion"),
    MULTIPLE_CHOICE("Multiple Choice")
}

enum class StudyCardFilter(val label: String) {
    FLASHCARDS("Flashcards"),
    MCQ("MCQ")
}

enum class DiagnosticAssessmentStatus {
    IN_PROGRESS,
    COMPLETED,
    ABANDONED
}

enum class DiagnosticClassification(val label: String) {
    DIFFICULT("Difficult"),
    MODERATE("Moderate"),
    NEVER_TAKEN("Never Taken")
}

enum class CramSessionStatus {
    IN_PROGRESS,
    COMPLETED,
    ABANDONED
}

enum class CramEvaluation(val label: String) {
    RIGHT("Right"),
    WRONG("Wrong")
}

enum class CategoryLevel(val label: String) {
    GENERAL("Category"),
    PROGRAM("Program"),
    COURSE("Course / Subject"),
    TOPIC("Topic")
}

class Converters {
    @TypeConverter fun fromDeckSourceType(v: DeckSourceType): String = v.name
    @TypeConverter fun toDeckSourceType(v: String): DeckSourceType =
        runCatching { DeckSourceType.valueOf(v) }.getOrDefault(DeckSourceType.LOCAL)

    @TypeConverter fun fromCardStatus(v: CardStatus): String = v.name
    @TypeConverter fun toCardStatus(v: String): CardStatus =
        runCatching { CardStatus.valueOf(v) }.getOrDefault(CardStatus.NEW)

    @TypeConverter fun fromReviewRating(v: ReviewRating): String = v.name
    @TypeConverter fun toReviewRating(v: String): ReviewRating =
        runCatching { ReviewRating.valueOf(v) }.getOrDefault(ReviewRating.GOOD)

    @TypeConverter fun fromCramDifficulty(v: CramDifficulty): String = v.name
    @TypeConverter fun toCramDifficulty(v: String): CramDifficulty =
        runCatching { CramDifficulty.valueOf(v) }.getOrDefault(CramDifficulty.NONE)

    @TypeConverter fun fromCardType(v: CardType): String = v.name
    @TypeConverter fun toCardType(v: String): CardType =
        runCatching { CardType.valueOf(v) }.getOrDefault(CardType.BASIC)

    @TypeConverter
    fun fromActivityType(value: ActivityType): String = value.name

    @TypeConverter
    fun toActivityType(value: String): ActivityType =
        runCatching { ActivityType.valueOf(value) }.getOrDefault(ActivityType.CARD_ADDED)

    @TypeConverter
    fun fromDiagnosticAssessmentStatus(v: DiagnosticAssessmentStatus): String = v.name

    @TypeConverter
    fun toDiagnosticAssessmentStatus(v: String): DiagnosticAssessmentStatus =
        runCatching { DiagnosticAssessmentStatus.valueOf(v) }.getOrDefault(DiagnosticAssessmentStatus.IN_PROGRESS)

    @TypeConverter
    fun fromDiagnosticClassification(v: DiagnosticClassification): String = v.name

    @TypeConverter
    fun toDiagnosticClassification(v: String): DiagnosticClassification =
        runCatching { DiagnosticClassification.valueOf(v) }.getOrDefault(DiagnosticClassification.MODERATE)

    @TypeConverter
    fun fromCramSessionStatus(v: CramSessionStatus): String = v.name

    @TypeConverter
    fun toCramSessionStatus(v: String): CramSessionStatus =
        runCatching { CramSessionStatus.valueOf(v) }.getOrDefault(CramSessionStatus.IN_PROGRESS)

    @TypeConverter
    fun fromCramEvaluation(v: CramEvaluation?): String? = v?.name

    @TypeConverter
    fun toCramEvaluation(v: String?): CramEvaluation? =
        v?.let { raw -> runCatching { CramEvaluation.valueOf(raw) }.getOrNull() }

    @TypeConverter
    fun fromCategoryLevel(v: CategoryLevel): String = v.name

    @TypeConverter
    fun toCategoryLevel(v: String): CategoryLevel =
        runCatching { CategoryLevel.valueOf(v) }.getOrDefault(CategoryLevel.GENERAL)

    @TypeConverter
    fun fromReviewType(v: ReviewType): String = v.name

    @TypeConverter
    fun toReviewType(v: String): ReviewType = ReviewType.fromRaw(v)

    @TypeConverter
    fun fromFsrsParameterSetSource(v: FsrsParameterSetSource): String = v.name

    @TypeConverter
    fun toFsrsParameterSetSource(v: String): FsrsParameterSetSource =
        runCatching { FsrsParameterSetSource.valueOf(v) }.getOrDefault(FsrsParameterSetSource.DEFAULT)

    @TypeConverter
    fun fromDoubleList(v: List<Double>): String =
        v.joinToString(prefix = "[", postfix = "]", separator = ",")

    @TypeConverter
    fun toDoubleList(v: String): List<Double> {
        val trimmed = v.trim()
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) return emptyList()
        val inner = trimmed.substring(1, trimmed.length - 1).trim()
        if (inner.isEmpty()) return emptyList()
        return inner.split(",").mapNotNull { it.trim().toDoubleOrNull() }
    }
}
