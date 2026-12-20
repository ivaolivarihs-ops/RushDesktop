package com.rush.flashcards

import com.rush.flashcards.data.backup.ApkjBackupManager
import com.rush.flashcards.data.backup.ApkjManifest
import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.data.backup.ExportScope
import com.rush.flashcards.data.drive.RushSyncMetadata
import com.rush.flashcards.data.drive.RushSyncPayload
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.Converters
import com.rush.flashcards.data.local.entity.FsrsParameterSetEntity
import com.rush.flashcards.data.local.entity.FsrsParameterSetSource
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.data.local.entity.ReviewType
import com.rush.flashcards.domain.FsrsScheduler
import com.rush.flashcards.domain.SchedulingSettings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FsrsMetadataTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun defaultParameterSetContains21OfficialWeights() {
        val defaultSet = FsrsParameterSetEntity.createDefault(timestamp = 1_700_000_000_000L)
        assertEquals("default_fsrs6_v1", defaultSet.parameterSetId)
        assertEquals("FSRS-6-v1", defaultSet.schedulerVersion)
        assertEquals("FSRS-6", defaultSet.algorithmName)
        assertEquals(FsrsParameterSetSource.DEFAULT, defaultSet.source)
        assertTrue(defaultSet.isActive)
        assertEquals(21, defaultSet.parameters.size)
        assertEquals(0.212, defaultSet.parameters.first(), 0.0)
        assertEquals(0.1542, defaultSet.parameters.last(), 0.0)
    }

    @Test
    fun reviewHistoryDefaultsPreserveBackwardCompatibility() {
        val legacyJson = """
            {
              "id": "rh-legacy-1",
              "cardId": "card-1",
              "deckId": "deck-1",
              "rating": "GOOD",
              "previousIntervalDays": 1.0,
              "newIntervalDays": 4.0,
              "dueAt": 1700345600000,
              "difficultyAfter": 5.0,
              "stabilityAfter": 4.0,
              "reviewedAt": 1700000000000,
              "sessionId": "session-1",
              "durationMs": 2500,
              "deletedAt": null
            }
        """.trimIndent()
        val decoded = json.decodeFromString<ReviewHistoryEntity>(legacyJson)
        assertEquals(ReviewRating.GOOD, decoded.rating)
        assertEquals(ReviewType.SCHEDULED, decoded.reviewType)
        assertEquals("FSRS-6-v1", decoded.schedulerVersion)
        assertEquals("default_fsrs6_v1", decoded.parameterSetId)
    }

    @Test
    fun convertersRoundTripReviewTypeSourceAndParameters() {
        val converters = Converters()
        ReviewType.values().forEach { type ->
            assertEquals(type, converters.toReviewType(converters.fromReviewType(type)))
        }
        assertEquals(ReviewType.SCHEDULED, converters.toReviewType("UNKNOWN_VALUE"))
        assertEquals(
            FsrsParameterSetSource.DEFAULT,
            converters.toFsrsParameterSetSource("UNKNOWN_SOURCE")
        )
        val encoded = converters.fromDoubleList(FsrsParameterSetEntity.DEFAULT_PARAMETERS)
        assertEquals(FsrsParameterSetEntity.DEFAULT_PARAMETERS_JSON, encoded)
        assertEquals(FsrsParameterSetEntity.DEFAULT_PARAMETERS, converters.toDoubleList(encoded))
    }

    @Test
    fun rushArchiveAndSyncMetadataRoundTripParameterSets() {
        val defaultSet = FsrsParameterSetEntity.createDefault(timestamp = 1_700_000_000_000L)
        val payload = ApkjPayload(fsrsParameterSets = listOf(defaultSet))
        val backupManager = ApkjBackupManager()
        val archiveBytes = backupManager.writeToByteArray(payload, ExportScope.FULL)
        val inspected = backupManager.readFromByteArray(archiveBytes)
        assertEquals(ApkjManifest.FORMAT_ID, inspected.manifest.format)
        assertEquals(1, inspected.manifest.parameterSetCount)
        assertEquals(1, inspected.payload.fsrsParameterSets.size)
        assertEquals(defaultSet.parameterSetId, inspected.payload.fsrsParameterSets.first().parameterSetId)

        val syncPayload = RushSyncPayload(fsrsParameterSets = listOf(defaultSet))
        val meta = RushSyncMetadata(
            exportedAt = 1_700_000_000_000L,
            payloadSha256 = RushSyncMetadata.computePayloadSha256(syncPayload),
            payload = syncPayload,
            parameterSetCount = 1
        )
        val decodedMeta = RushSyncMetadata.decode(RushSyncMetadata.encode(meta))
        assertEquals(1, decodedMeta.parameterSetCount)
        assertEquals(1, decodedMeta.payload.fsrsParameterSets.size)
    }

    @Test
    fun reviewTypeEnumHasThreeValuesAndMapsLegacyRecallToScheduled() {
        assertEquals(
            listOf("SCHEDULED", "CRAM", "DIAGNOSTIC"),
            ReviewType.values().map { it.name }
        )
        val converters = Converters()
        assertEquals(ReviewType.SCHEDULED, converters.toReviewType("RECALL"))
        assertEquals(ReviewType.SCHEDULED, converters.toReviewType(" recall "))

        val legacyRecallJson = """
            {
              "id": "rh-recall-legacy",
              "cardId": "card-1",
              "deckId": "deck-1",
              "rating": "GOOD",
              "previousIntervalDays": 1.0,
              "newIntervalDays": 4.0,
              "dueAt": 1700345600000,
              "difficultyAfter": 5.0,
              "stabilityAfter": 4.0,
              "reviewedAt": 1700000000000,
              "sessionId": "session-1",
              "durationMs": 2000,
              "reviewType": "RECALL",
              "deletedAt": null
            }
        """.trimIndent()
        val decoded = json.decodeFromString<ReviewHistoryEntity>(legacyRecallJson)
        assertEquals(ReviewType.SCHEDULED, decoded.reviewType)
    }

    @Test
    fun schedulerWithExplicitDefaultWeightsMatchesDefaultOutput() {
        val card = CardEntity(id = "c1", deckId = "d1", front = "Q", back = "A")
        val settings = SchedulingSettings()
        val nowMs = 1_700_000_000_000L
        val explicitWeights = FsrsScheduler.defaultWeights().toDoubleArray()
        assertTrue(FsrsScheduler.isDefaultWeights(explicitWeights))
        ReviewRating.entries.forEach { rating ->
            val implicit = FsrsScheduler.schedule(card, rating, settings, nowMs)
            val explicit = FsrsScheduler.schedule(card, rating, settings, nowMs, explicitWeights)
            assertEquals(implicit.intervalDays, explicit.intervalDays, 0.0)
            assertEquals(implicit.nextDueAt, explicit.nextDueAt)
            assertEquals(implicit.updatedCard.difficulty, explicit.updatedCard.difficulty, 0.0)
            assertEquals(implicit.updatedCard.stability, explicit.updatedCard.stability, 0.0)
        }
    }

    @Test
    fun syncMetadataVerifiesLegacyWhitespaceAndRejectsTampering() {
        val defaultSet = FsrsParameterSetEntity.createDefault(timestamp = 1_700_000_000_000L)
        val syncPayload = RushSyncPayload(fsrsParameterSets = listOf(defaultSet))
        val meta = RushSyncMetadata(
            exportedAt = 1_700_000_000_000L,
            payloadSha256 = RushSyncMetadata.computePayloadSha256(syncPayload),
            payload = syncPayload,
            parameterSetCount = 1
        )
        val compact = RushSyncMetadata.encode(meta)
        val reformatted = compact
            .replace("{", "{ ")
            .replace("}", " }")
            .replace(",", ", ")
            .replace(":", ": ")
        val decoded = RushSyncMetadata.decode(reformatted)
        assertEquals(1, decoded.payload.fsrsParameterSets.size)

        val tampered = compact.replace("default_fsrs6_v1", "tampered_fsrs6_v1")
        assertThrows(IllegalArgumentException::class.java) {
            RushSyncMetadata.decode(tampered)
        }
    }
}
