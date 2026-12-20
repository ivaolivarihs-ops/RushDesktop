package com.rush.flashcards.data.drive

import com.rush.flashcards.data.local.entity.ActivityLogEntity
import com.rush.flashcards.data.local.entity.AppSettingsEntity
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramQuestionStateEntity
import com.rush.flashcards.data.local.entity.CramSessionEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentEntity
import com.rush.flashcards.data.local.entity.DiagnosticQuestionResultEntity
import com.rush.flashcards.data.local.entity.FsrsParameterSetEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

@Serializable
data class RushSyncPayload(
    val categories: List<CategoryEntity> = emptyList(),
    val decks: List<DeckEntity> = emptyList(),
    val cards: List<CardEntity> = emptyList(),
    val cardImages: List<CardImageEntity> = emptyList(),
    val reviewHistory: List<ReviewHistoryEntity> = emptyList(),
    val settings: List<AppSettingsEntity> = emptyList(),
    val activityLogs: List<ActivityLogEntity> = emptyList(),
    val diagnosticAssessments: List<DiagnosticAssessmentEntity> = emptyList(),
    val diagnosticQuestionResults: List<DiagnosticQuestionResultEntity> = emptyList(),
    val deckNotes: List<DeckNoteEntity> = emptyList(),
    val cramSessions: List<CramSessionEntity> = emptyList(),
    val cramQuestionStates: List<CramQuestionStateEntity> = emptyList(),
    val fsrsParameterSets: List<FsrsParameterSetEntity> = emptyList()
)

@Serializable
data class RushSyncMetadata(
    val format: String = FORMAT_ID,
    val formatVersion: Int = CURRENT_VERSION,
    val appName: String = "RUSH",
    val exportedAt: Long = System.currentTimeMillis(),
    val deckCount: Int = 0,
    val cardCount: Int = 0,
    val historyCount: Int = 0,
    val payloadSha256: String = "",
    val apkgSha256: String = "",
    val archiveSha256: String = "",
    val payload: RushSyncPayload = RushSyncPayload(),
    val noteCount: Int = 0,
    val noteAttachmentCount: Int = 0,
    val parameterSetCount: Int = 0,
    val categoryCount: Int = 0,
    val categorizedDeckCount: Int = 0
) {
    fun effectiveArchiveSha256(): String = archiveSha256.ifBlank { apkgSha256 }

    companion object {
        const val FORMAT_ID = "RUSH_APKG_SYNC_META"
        const val CURRENT_VERSION = 1
        const val EMBEDDED_ENTRY_NAME = "rush_sync_meta.json"
        const val COMPANION_SUFFIX = ".rushmeta.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        fun companionFilenameFor(archiveFilename: String): String {
            val lower = archiveFilename.lowercase()
            return when {
                lower.endsWith(".rush") -> archiveFilename.dropLast(5) + COMPANION_SUFFIX
                lower.endsWith(".apkg") -> archiveFilename.dropLast(5) + COMPANION_SUFFIX
                lower.endsWith(".apkj") -> archiveFilename.dropLast(5) + COMPANION_SUFFIX
                lower.endsWith(".rushfile") -> archiveFilename.dropLast(9) + COMPANION_SUFFIX
                else -> archiveFilename + COMPANION_SUFFIX
            }
        }

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun sha256Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65_536)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    md.update(buffer, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun encode(meta: RushSyncMetadata): String = json.encodeToString(meta)

        private fun stripJsonWhitespace(input: String): String {
            val sb = StringBuilder(input.length)
            var inString = false
            var escaped = false
            for (ch in input) {
                if (escaped) {
                    sb.append(ch)
                    escaped = false
                    continue
                }
                if (inString) {
                    sb.append(ch)
                    if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                if (ch == '"') {
                    inString = true
                    sb.append(ch)
                } else if (!ch.isWhitespace()) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun extractRawJsonObjectField(rawJson: String, fieldName: String): String? {
            var depth = 0
            var inString = false
            var escaped = false
            var i = 0
            val len = rawJson.length
            while (i < len) {
                val ch = rawJson[i]
                if (escaped) {
                    escaped = false
                    i++
                    continue
                }
                if (inString) {
                    if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                    i++
                    continue
                }
                when (ch) {
                    '"' -> {
                        if (depth == 1) {
                            val keyStart = i + 1
                            var j = keyStart
                            var keyEscaped = false
                            while (j < len) {
                                val kc = rawJson[j]
                                if (keyEscaped) {
                                    keyEscaped = false
                                } else if (kc == '\\') {
                                    keyEscaped = true
                                } else if (kc == '"') {
                                    break
                                }
                                j++
                            }
                            if (j < len && rawJson.substring(keyStart, j) == fieldName) {
                                var k = j + 1
                                while (k < len && rawJson[k].isWhitespace()) k++
                                if (k < len && rawJson[k] == ':') {
                                    k++
                                    while (k < len && rawJson[k].isWhitespace()) k++
                                    if (k < len && rawJson[k] == '{') {
                                        val valueStart = k
                                        var objDepth = 0
                                        var objInStr = false
                                        var objEsc = false
                                        while (k < len) {
                                            val vc = rawJson[k]
                                            if (objEsc) {
                                                objEsc = false
                                            } else if (objInStr) {
                                                if (vc == '\\') objEsc = true
                                                else if (vc == '"') objInStr = false
                                            } else {
                                                when (vc) {
                                                    '"' -> objInStr = true
                                                    '{' -> objDepth++
                                                    '}' -> {
                                                        objDepth--
                                                        if (objDepth == 0) {
                                                            return rawJson.substring(valueStart, k + 1)
                                                        }
                                                    }
                                                }
                                            }
                                            k++
                                        }
                                        return null
                                    }
                                }
                            }
                            i = j
                        } else {
                            inString = true
                        }
                    }
                    '{' -> depth++
                    '}' -> depth--
                }
                i++
            }
            return null
        }

        fun decode(rawJson: String): RushSyncMetadata {
            val parsed = json.decodeFromString<RushSyncMetadata>(rawJson)
            require(parsed.format == FORMAT_ID) {
                "Unsupported RUSH sync metadata format: ${parsed.format}"
            }
            if (parsed.payloadSha256.isNotBlank()) {
                val encodedPayload = json.encodeToString(parsed.payload)
                val actualPayloadHash = sha256Hex(encodedPayload.toByteArray(Charsets.UTF_8))
                val matches = if (actualPayloadHash == parsed.payloadSha256) {
                    true
                } else {
                    val rawSlice = extractRawJsonObjectField(rawJson, "payload")
                    val rawSliceHash = rawSlice?.let { sha256Hex(it.toByteArray(Charsets.UTF_8)) }
                    val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
                    val rawPayloadJson = root?.get("payload")?.toString()
                    val rawPayloadHash = rawPayloadJson?.let { sha256Hex(it.toByteArray(Charsets.UTF_8)) }
                    val strippedRawPayloadHash = rawPayloadJson?.let {
                        sha256Hex(stripJsonWhitespace(it).toByteArray(Charsets.UTF_8))
                    }
                    val strippedEncodedPayloadHash = sha256Hex(
                        stripJsonWhitespace(encodedPayload).toByteArray(Charsets.UTF_8)
                    )
                    rawSliceHash == parsed.payloadSha256 ||
                        rawPayloadHash == parsed.payloadSha256 ||
                        strippedRawPayloadHash == parsed.payloadSha256 ||
                        strippedEncodedPayloadHash == parsed.payloadSha256
                }
                require(matches) {
                    "RUSH sync metadata checksum mismatch (backup may be corrupted)."
                }
            }
            return parsed
        }

        fun computePayloadSha256(payload: RushSyncPayload): String {
            return sha256Hex(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
        }
    }
}
