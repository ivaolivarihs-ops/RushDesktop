package com.rush.flashcards.data.backup

import com.rush.flashcards.data.local.entity.*
import kotlinx.serialization.Serializable

@Serializable
data class RushAttachmentDigest(
    val archivePath: String,
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long = 0L
)

@Serializable
data class ApkjManifest(
    val format: String = FORMAT_ID,
    val formatVersion: Int = CURRENT_VERSION,
    val minReaderVersion: Int = MIN_SUPPORTED_VERSION,
    val appName: String = "RUSH",
    val exportedAt: Long = System.currentTimeMillis(),
    val scope: ExportScope = ExportScope.FULL,
    val deckCount: Int = 0,
    val cardCount: Int = 0,
    val historyCount: Int = 0,
    val noteCount: Int = 0,
    val attachmentCount: Int = 0,
    val includeProgress: Boolean = true,
    val payloadSha256: String = "",
    val attachments: List<RushAttachmentDigest> = emptyList(),
    val parameterSetCount: Int = 0,
    val categoryCount: Int = 0,
    val categorizedDeckCount: Int = 0,
    val programCount: Int = 0,
    val courseCount: Int = 0,
    val topicCount: Int = 0
) {
    companion object {
        const val FORMAT_ID = "RUSH_NATIVE_ARCHIVE"
        const val LEGACY_APKJ_FORMAT_ID = "RUSH_APKJ_ARCHIVE"
        const val LEGACY_WEB_FORMAT_ID = "RUSH_FULL_ARCHIVE"
        val SUPPORTED_FORMATS = setOf(FORMAT_ID, LEGACY_APKJ_FORMAT_ID, LEGACY_WEB_FORMAT_ID)
        const val CURRENT_VERSION = 4
        const val MIN_SUPPORTED_VERSION = 1
        const val MANIFEST_ENTRY = "manifest.json"
        const val PAYLOAD_ENTRY = "payload.json"
    }
}

enum class ExportScope { FULL, SELECTED_DECKS }

@Serializable
data class ApkjPayload(
    val categories: List<CategoryEntity> = emptyList(),
    val decks: List<DeckEntity> = emptyList(),
    val cards: List<CardEntity> = emptyList(),
    val cardImages: List<CardImageEntity> = emptyList(),
    val reviewHistory: List<ReviewHistoryEntity> = emptyList(),
    val settings: List<AppSettingsEntity> = emptyList(),
    val diagnosticAssessments: List<DiagnosticAssessmentEntity> = emptyList(),
    val diagnosticQuestionResults: List<DiagnosticQuestionResultEntity> = emptyList(),
    val deckNotes: List<DeckNoteEntity> = emptyList(),
    val cramSessions: List<CramSessionEntity> = emptyList(),
    val cramQuestionStates: List<CramQuestionStateEntity> = emptyList(),
    val activityLogs: List<ActivityLogEntity> = emptyList(),
    val fsrsParameterSets: List<FsrsParameterSetEntity> = emptyList()
)

data class ApkjInspectResult(
    val manifest: ApkjManifest,
    val payload: ApkjPayload,
    val restoredAttachmentCount: Int = 0,
    val missingAttachmentCount: Int = 0
)

data class ApkjRestoreSummary(
    val decksAdded: Int,
    val decksSkippedDuplicate: Int,
    val cardsAdded: Int,
    val historyEntriesRestored: Int,
    val categoriesAdded: Int,
    val notesRestored: Int = 0
)
