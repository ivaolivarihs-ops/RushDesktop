package com.rush.flashcards

import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.data.local.entity.AppSettingsEntity
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.CrossPlatformSyncEngine
import com.rush.flashcards.domain.SyncAction
import com.rush.flashcards.domain.SyncDeviceMeta
import com.rush.flashcards.domain.SyncDevicePlatform
import com.rush.flashcards.domain.SyncResolutionChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 10-scenario JVM verification suite for cross-platform Android <-> Windows synchronization.
 */
class CrossPlatformSyncEngineTest {

    private fun androidMeta(rev: Long, ts: Long) = SyncDeviceMeta(
        deviceId = "android_dev_1",
        deviceName = "Pixel Phone",
        platform = SyncDevicePlatform.ANDROID,
        lastModifiedAt = ts,
        revision = rev
    )

    private fun windowsMeta(rev: Long, ts: Long) = SyncDeviceMeta(
        deviceId = "windows_dev_1",
        deviceName = "Surface Laptop",
        platform = SyncDevicePlatform.WINDOWS,
        lastModifiedAt = ts,
        revision = rev
    )

    private fun deck(id: String, title: String, updatedAt: Long, deletedAt: Long? = null) = DeckEntity(
        id = id,
        title = title,
        createdAt = 1000L,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    private fun card(
        id: String,
        deckId: String,
        front: String,
        back: String,
        updatedAt: Long,
        deletedAt: Long? = null,
        reviewCount: Int = 0,
        stability: Double = 0.0,
        intervalDays: Double = 0.0,
        dueAt: Long? = null,
        status: CardStatus = CardStatus.NEW
    ) = CardEntity(
        id = id,
        deckId = deckId,
        front = front,
        back = back,
        status = status,
        stability = stability,
        intervalDays = intervalDays,
        reviewCount = reviewCount,
        dueAt = dueAt,
        createdAt = 1000L,
        updatedAt = updatedAt,
        deletedAt = deletedAt
    )

    private fun review(id: String, cardId: String, deckId: String, ts: Long) = ReviewHistoryEntity(
        id = id,
        cardId = cardId,
        deckId = deckId,
        rating = ReviewRating.GOOD,
        previousIntervalDays = 1.0,
        newIntervalDays = 3.0,
        dueAt = ts + 86_400_000L * 3,
        difficultyAfter = 4.2,
        stabilityAfter = 3.1,
        reviewedAt = ts,
        sessionId = "sess_1"
    )

    private fun baseMap(payload: ApkjPayload) =
        CrossPlatformSyncEngine.buildRecordIndex(payload).associateBy { it.key }

    // 1. Create a deck on Windows and sync to Android
    @Test
    fun scenario01_createDeckOnWindows_pullsToAndroid() {
        val base = ApkjPayload(decks = listOf(deck("d1", "Anatomy", 1000L)))
        val windows = base.copy(decks = base.decks + deck("d2", "Pharmacology", 2000L))

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = base,
            remotePayload = windows,
            localMeta = androidMeta(1, 1000L),
            remoteMeta = windowsMeta(2, 2000L)
        )

        assertEquals(SyncAction.PULL_REMOTE, plan.action)
        assertNotNull(plan.mergedPayload)
        assertEquals(setOf("d1", "d2"), plan.mergedPayload!!.decks.map { it.id }.toSet())
        assertTrue(plan.conflicts.isEmpty())
    }

    // 2. Edit a card on Android and sync to Windows
    @Test
    fun scenario02_editCardOnAndroid_pushesToWindows() {
        val base = ApkjPayload(
            decks = listOf(deck("d1", "Bio", 1000L)),
            cards = listOf(card("c1", "d1", "ATP", "Energy", 1000L))
        )
        val androidEdited = base.copy(
            cards = listOf(card("c1", "d1", "ATP", "Adenosine triphosphate", 2500L))
        )

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = androidEdited,
            remotePayload = base,
            localMeta = androidMeta(2, 2500L),
            remoteMeta = windowsMeta(1, 1000L)
        )

        assertEquals(SyncAction.PUSH_LOCAL, plan.action)
        assertTrue(plan.conflicts.isEmpty())
    }

    // 3. Delete a card/deck via tombstone and ensure deletion propagates cleanly
    @Test
    fun scenario03_tombstoneDeletion_propagatesToPeer() {
        val base = ApkjPayload(
            decks = listOf(deck("d1", "Chem", 1000L)),
            cards = listOf(card("c1", "d1", "H2O", "Water", 1000L))
        )
        val remoteDeleted = base.copy(
            cards = listOf(card("c1", "d1", "H2O", "Water", 3000L, deletedAt = 3000L))
        )

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = base,
            remotePayload = remoteDeleted,
            localMeta = androidMeta(1, 1000L),
            remoteMeta = windowsMeta(2, 3000L)
        )

        assertEquals(SyncAction.PULL_REMOTE, plan.action)
        assertEquals(3000L, plan.mergedPayload!!.cards.single().deletedAt)
    }

    // 4. FSRS progress and review_history deduplicate without inflating counts
    @Test
    fun scenario04_fsrsAndReviewHistory_mergeAndDeduplicate() {
        val cBase = card("c1", "d1", "Na", "Sodium", 1000L)
        val base = ApkjPayload(decks = listOf(deck("d1", "Elements", 1000L)), cards = listOf(cBase))
        val rShared = review("r_shared", "c1", "d1", 1500L)
        val rLocal = review("r_local", "c1", "d1", 2000L)
        val rRemote = review("r_remote", "c1", "d1", 2200L)

        val local = base.copy(reviewHistory = listOf(rShared, rLocal))
        val remote = base.copy(reviewHistory = listOf(rShared, rRemote))

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = local,
            remotePayload = remote,
            localMeta = androidMeta(2, 2000L),
            remoteMeta = windowsMeta(2, 2200L)
        )

        assertEquals(SyncAction.AUTO_MERGE, plan.action)
        assertEquals(setOf("r_shared", "r_local", "r_remote"), plan.mergedPayload!!.reviewHistory.map { it.id }.toSet())
    }

    // 5. Categories, notes, attachments & missingMediaHashes SHA-256 dedup
    @Test
    fun scenario05_categoriesNotesAndMediaDeduplication() {
        val cat = CategoryEntity(id = "cat1", name = "Medicine", level = CategoryLevel.PROGRAM, updatedAt = 1500L)
        val doc = NoteRichDocument(
            blocks = listOf(
                NoteBlock(
                    type = NoteBlockType.DOCUMENT,
                    text = "Lecture notes",
                    attachmentFileName = "abc.pdf",
                    attachmentSha256 = "sha_pdf_1"
                )
            )
        )
        val note = DeckNoteEntity(
            id = "n1",
            deckId = "d1",
            title = "Week 1",
            contentJson = NoteRichCodec.encode(doc),
            updatedAt = 2000L
        )
        val img = CardImageEntity(id = "img1", cardId = "c1", side = CardSide.FRONT, fileName = "heart.webp", createdAt = 2000L)

        val base = ApkjPayload(decks = listOf(deck("d1", "Med", 1000L)))
        val remote = base.copy(categories = listOf(cat), deckNotes = listOf(note), cardImages = listOf(img))

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = base,
            remotePayload = remote,
            localMeta = androidMeta(1, 1000L),
            remoteMeta = windowsMeta(2, 2000L)
        )

        assertEquals(SyncAction.PULL_REMOTE, plan.action)
        assertEquals(1, plan.mergedPayload!!.categories.size)
        assertEquals(1, plan.mergedPayload!!.deckNotes.size)
        assertEquals(1, plan.mergedPayload!!.cardImages.size)

        val missing = CrossPlatformSyncEngine.missingMediaHashes(
            localKnown = setOf("sha_existing"),
            remoteNeeded = listOf("sha_existing", "sha_pdf_1", "sha_pdf_2")
        )
        assertEquals(listOf("sha_pdf_1", "sha_pdf_2"), missing)
    }

    // 6. Disjoint edits on both platforms auto-merge cleanly with NO conflict prompt
    @Test
    fun scenario06_disjointEdits_autoMergeWithoutConflictPrompt() {
        val base = ApkjPayload(
            decks = listOf(deck("d1", "Pathology", 1000L)),
            cards = listOf(
                card("c1", "d1", "Q1", "A1", 1000L),
                card("c2", "d1", "Q2", "A2", 1000L)
            )
        )
        val android = base.copy(cards = listOf(card("c1", "d1", "Q1 edited", "A1", 2000L), card("c2", "d1", "Q2", "A2", 1000L)))
        val windows = base.copy(cards = listOf(card("c1", "d1", "Q1", "A1", 1000L), card("c2", "d1", "Q2", "A2 edited", 2100L)))

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = android,
            remotePayload = windows,
            localMeta = androidMeta(2, 2000L),
            remoteMeta = windowsMeta(2, 2100L)
        )

        assertEquals(SyncAction.AUTO_MERGE, plan.action)
        assertTrue(plan.conflicts.isEmpty())
        val mergedById = plan.mergedPayload!!.cards.associateBy { it.id }
        assertEquals("Q1 edited", mergedById["c1"]?.front)
        assertEquals("A2 edited", mergedById["c2"]?.back)
    }

    // 7. Conflicting edits to the same card trigger CONFLICT and respect all 3 resolution choices
    @Test
    fun scenario07_sameCardConflict_triggersPromptAndSupportsResolutions() {
        val base = ApkjPayload(
            decks = listOf(deck("d1", "Neuro", 1000L)),
            cards = listOf(
                card("c1", "d1", "Lobe", "Original", 1000L),
                card("c2", "d1", "Side", "Unchanged", 1000L)
            )
        )
        val android = base.copy(
            cards = listOf(
                card("c1", "d1", "Lobe", "Phone edit", 2000L),
                card("c2", "d1", "Side", "Phone side note", 2000L)
            )
        )
        val windows = base.copy(
            cards = listOf(
                card("c1", "d1", "Lobe", "Desktop edit", 2500L),
                card("c2", "d1", "Side", "Unchanged", 1000L)
            )
        )

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(base),
            localPayload = android,
            remotePayload = windows,
            localMeta = androidMeta(2, 2000L),
            remoteMeta = windowsMeta(2, 2500L)
        )

        assertEquals(SyncAction.CONFLICT, plan.action)
        assertTrue(plan.isRemoteNewer)
        assertEquals(1, plan.conflicts.size)

        val useRemote = CrossPlatformSyncEngine.executeResolution(plan, SyncResolutionChoice.USE_REMOTE, android, windows, baseMap(base))
        assertEquals("Desktop edit", useRemote.payload.cards.first { it.id == "c1" }.back)
        assertTrue(useRemote.shouldSavePreReplaceBackup)
        assertFalse(useRemote.requiresUploadToRemote)

        val keepLocal = CrossPlatformSyncEngine.executeResolution(plan, SyncResolutionChoice.KEEP_LOCAL, android, windows, baseMap(base))
        assertEquals("Phone edit", keepLocal.payload.cards.first { it.id == "c1" }.back)
        assertTrue(keepLocal.requiresUploadToRemote)

        val merged = CrossPlatformSyncEngine.executeResolution(plan, SyncResolutionChoice.MERGE_NON_CONFLICTING, android, windows, baseMap(base))
        val byId = merged.payload.cards.associateBy { it.id }
        assertEquals("Desktop edit", byId["c1"]?.back)
        assertEquals("Phone side note", byId["c2"]?.back)
        assertTrue(merged.requiresUploadToRemote)
    }

    // 8. Offline edits queue locally and converge cleanly on reconnect
    @Test
    fun scenario08_offlineDeltaBuildAndReconnect_convergesCleanly() {
        val base = ApkjPayload(decks = listOf(deck("d1", "Law", 1000L)))
        val offlineEdited = base.copy(
            decks = base.decks + deck("d2", "Torts", 3000L),
            cards = listOf(card("c1", "d2", "Duty", "Standard of care", 3000L))
        )

        val delta = CrossPlatformSyncEngine.buildDelta(
            baseIndex = baseMap(base),
            currentPayload = offlineEdited,
            fromRevision = 1L,
            toRevision = 2L,
            deviceId = "windows_dev_1",
            platform = SyncDevicePlatform.WINDOWS,
            nowMs = 3000L,
            deltaId = "delta_1_2"
        )
        assertFalse(delta.isEmpty())
        assertEquals(1, delta.decks.size)
        assertEquals(1, delta.cards.size)

        val roundTripped = CrossPlatformSyncEngine.decodeDelta(CrossPlatformSyncEngine.encodeDelta(delta))
        assertNotNull(roundTripped)
        val reconnected = CrossPlatformSyncEngine.applyDelta(base, roundTripped!!)
        assertEquals(setOf("d1", "d2"), reconnected.decks.map { it.id }.toSet())
        assertEquals(listOf("c1"), reconnected.cards.map { it.id })
    }

    // 9. Interrupted sync retry (applying the same delta/state twice) is idempotent
    @Test
    fun scenario09_interruptedSyncRetry_isIdempotent() {
        val base = ApkjPayload(decks = listOf(deck("d1", "Hist", 1000L)))
        val updated = base.copy(cards = listOf(card("c1", "d1", "1776", "US", 2000L)))
        val delta = CrossPlatformSyncEngine.buildDelta(
            baseIndex = baseMap(base),
            currentPayload = updated,
            fromRevision = 1L,
            toRevision = 2L,
            deviceId = "android_dev_1",
            platform = SyncDevicePlatform.ANDROID,
            nowMs = 2000L,
            deltaId = "delta_retry"
        )

        val once = CrossPlatformSyncEngine.applyDelta(base, delta)
        val twice = CrossPlatformSyncEngine.applyDelta(once, delta)
        assertEquals(once.cards, twice.cards)
        assertEquals(once.decks, twice.decks)

        val noOpPlan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = baseMap(updated),
            localPayload = updated,
            remotePayload = twice,
            localMeta = androidMeta(2, 2000L),
            remoteMeta = windowsMeta(2, 2000L)
        )
        assertEquals(SyncAction.NO_OP, noOpPlan.action)
    }

    // 10. Legacy empty-base bootstrap & device-local setting exclusion
    @Test
    fun scenario10_legacyEmptyBaseAndLocalSettingsExclusion() {
        assertFalse(CrossPlatformSyncEngine.isSyncableSettingKey("gdrive_folder_id"))
        assertFalse(CrossPlatformSyncEngine.isSyncableSettingKey("rush_device_id"))
        assertFalse(CrossPlatformSyncEngine.isSyncableSettingKey("sync_last_revision"))
        assertTrue(CrossPlatformSyncEngine.isSyncableSettingKey("daily_goal"))

        val local = ApkjPayload(
            decks = listOf(deck("d1", "LegacyDeck", 1000L)),
            settings = listOf(
                AppSettingsEntity("gdrive_folder_id", "local_folder_abc"),
                AppSettingsEntity("daily_goal", "30")
            )
        )
        val remote = ApkjPayload(
            decks = listOf(deck("d2", "DesktopDeck", 2000L)),
            settings = listOf(
                AppSettingsEntity("gdrive_folder_id", "desktop_folder_xyz"),
                AppSettingsEntity("daily_goal", "30")
            )
        )

        val plan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = emptyMap(),
            localPayload = local,
            remotePayload = remote,
            localMeta = androidMeta(0, 1000L),
            remoteMeta = windowsMeta(1, 2000L)
        )
        assertEquals(SyncAction.AUTO_MERGE, plan.action)
        assertEquals(setOf("d1", "d2"), plan.mergedPayload!!.decks.map { it.id }.toSet())
        val folderSetting = plan.mergedPayload!!.settings.first { it.key == "gdrive_folder_id" }.value
        assertEquals("local_folder_abc", folderSetting)

        val divergent = remote.copy(
            settings = listOf(
                AppSettingsEntity("gdrive_folder_id", "desktop_folder_xyz"),
                AppSettingsEntity("daily_goal", "50")
            )
        )
        val conflictPlan = CrossPlatformSyncEngine.planThreeWaySync(
            baseIndex = emptyMap(),
            localPayload = local,
            remotePayload = divergent,
            localMeta = androidMeta(0, 1000L),
            remoteMeta = windowsMeta(1, 2000L)
        )
        assertEquals(SyncAction.CONFLICT, conflictPlan.action)
    }
}
