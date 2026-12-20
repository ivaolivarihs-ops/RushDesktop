package com.rush.flashcards

import com.rush.flashcards.data.drive.RushSyncMetadata
import com.rush.flashcards.data.drive.RushSyncPayload
import com.rush.flashcards.data.local.entity.ActivityLogEntity
import com.rush.flashcards.data.local.entity.ActivityType
import com.rush.flashcards.data.local.entity.AppSettingsEntity
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CramDifficulty
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class RushSyncMetadataTest {

    @Test
    fun `companionFilenameFor maps rush and apkg to rushmeta json`() {
        assertEquals(
            "rush_sync_latest.rushmeta.json",
            RushSyncMetadata.companionFilenameFor("rush_sync_latest.rush")
        )
        assertEquals(
            "2026-12-13 09-30-15 AM RUSH.rushmeta.json",
            RushSyncMetadata.companionFilenameFor("2026-12-13 09-30-15 AM RUSH.rush")
        )
        assertEquals(
            "rush_sync_latest.rushmeta.json",
            RushSyncMetadata.companionFilenameFor("rush_sync_latest.apkg")
        )
        assertEquals(
            "legacy_deck.rushmeta.json",
            RushSyncMetadata.companionFilenameFor("legacy_deck.apkj")
        )
    }

    @Test
    fun `encode and decode preserve complete study progress and verify checksum`() {
        val payload = RushSyncPayload(
            categories = listOf(CategoryEntity(id = "cat-1", name = "Anatomy")),
            decks = listOf(
                DeckEntity(
                    id = "deck-1",
                    title = "Upper Limb",
                    categoryId = "cat-1",
                    parentDeckId = null,
                    isFavorite = true
                )
            ),
            cards = listOf(
                CardEntity(
                    id = "card-1",
                    deckId = "deck-1",
                    front = "{{c1::Brachial plexus}} innervates the upper limb",
                    back = "C5-T1 roots",
                    isFavorite = true,
                    cramDifficulty = CramDifficulty.MODERATE,
                    cramReviewCount = 2,
                    status = CardStatus.REVIEW,
                    difficulty = 4.2,
                    stability = 14.5,
                    intervalDays = 12.0,
                    reviewCount = 5,
                    lapses = 1,
                    dueAt = 1798000000000L
                )
            ),
            reviewHistory = listOf(
                ReviewHistoryEntity(
                    id = "rev-1",
                    cardId = "card-1",
                    deckId = "deck-1",
                    rating = ReviewRating.GOOD,
                    previousIntervalDays = 6.0,
                    newIntervalDays = 12.0,
                    dueAt = 1798000000000L,
                    difficultyAfter = 4.2,
                    stabilityAfter = 14.5,
                    reviewedAt = 1797000000000L,
                    sessionId = "sess-1",
                    durationMs = 3400L
                )
            ),
            settings = listOf(AppSettingsEntity(key = "daily_goal", value = "60")),
            activityLogs = listOf(
                ActivityLogEntity(
                    id = "log-1",
                    type = ActivityType.BACKUP_SYNCED,
                    itemName = "rush_sync_latest.apkg",
                    details = "Synced APKG backup",
                    timestamp = 1797000100000L
                )
            )
        )

        val meta = RushSyncMetadata(
            deckCount = payload.decks.size,
            cardCount = payload.cards.size,
            historyCount = payload.reviewHistory.size,
            payloadSha256 = RushSyncMetadata.computePayloadSha256(payload),
            apkgSha256 = "abc123",
            payload = payload
        )

        val encoded = RushSyncMetadata.encode(meta)
        val decoded = RushSyncMetadata.decode(encoded)

        assertEquals(1, decoded.deckCount)
        assertEquals(1, decoded.cardCount)
        assertEquals(1, decoded.historyCount)
        assertEquals(14.5, decoded.payload.cards.first().stability, 0.0001)
        assertEquals(4.2, decoded.payload.cards.first().difficulty, 0.0001)
        assertEquals(12.0, decoded.payload.cards.first().intervalDays, 0.0001)
        assertEquals(1798000000000L, decoded.payload.cards.first().dueAt)
        assertEquals(CramDifficulty.MODERATE, decoded.payload.cards.first().cramDifficulty)
        assertEquals(ReviewRating.GOOD, decoded.payload.reviewHistory.first().rating)
        assertEquals("60", decoded.payload.settings.first().value)
        assertEquals(ActivityType.BACKUP_SYNCED, decoded.payload.activityLogs.first().type)
    }

    @Test
    fun `decode rejects tampered payload checksum`() {
        val payload = RushSyncPayload(
            categories = listOf(CategoryEntity(id = "cat-1", name = "Anatomy"))
        )
        val meta = RushSyncMetadata(
            payloadSha256 = "0000000000000000000000000000000000000000000000000000000000000000",
            payload = payload
        )
        val encoded = RushSyncMetadata.encode(meta)
        assertThrows(IllegalArgumentException::class.java) {
            RushSyncMetadata.decode(encoded)
        }
    }

    @Test
    fun `streaming sha256Hex on file matches in-memory bytes across multiple chunks`() {
        val data = ByteArray(150_000) { idx -> (idx % 251).toByte() }
        val tmp = File.createTempFile("rush_sha_test", ".apkg")
        try {
            tmp.writeBytes(data)
            assertEquals(RushSyncMetadata.sha256Hex(data), RushSyncMetadata.sha256Hex(tmp))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `metadata defaults categoryCount and categorizedDeckCount to zero and preserves explicit counts`() {
        val payload = RushSyncPayload(
            categories = listOf(CategoryEntity(id = "cat-1", name = "Anatomy")),
            decks = listOf(DeckEntity(id = "d-1", title = "Neuro", categoryId = "cat-1"))
        )
        val meta = RushSyncMetadata(
            deckCount = 1,
            categoryCount = 1,
            categorizedDeckCount = 1,
            payloadSha256 = RushSyncMetadata.computePayloadSha256(payload),
            payload = payload
        )
        val decoded = RushSyncMetadata.decode(RushSyncMetadata.encode(meta))
        assertEquals(1, decoded.categoryCount)
        assertEquals(1, decoded.categorizedDeckCount)

        val defaultMeta = RushSyncMetadata(
            payloadSha256 = RushSyncMetadata.computePayloadSha256(RushSyncPayload())
        )
        val decodedDefault = RushSyncMetadata.decode(RushSyncMetadata.encode(defaultMeta))
        assertEquals(0, decodedDefault.categoryCount)
        assertEquals(0, decodedDefault.categorizedDeckCount)
    }
}
