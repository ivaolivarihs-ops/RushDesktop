package com.rush.flashcards

import com.rush.flashcards.data.backup.ApkjBackupManager
import com.rush.flashcards.data.drive.DriveBackupFile
import com.rush.flashcards.data.drive.DriveBackupFileType
import com.rush.flashcards.data.drive.DriveFolderRole
import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.data.drive.RushSyncMetadata
import com.rush.flashcards.data.drive.RushSyncPayload
import com.rush.flashcards.data.drive.SyncState
import com.rush.flashcards.data.local.entity.ActivityLogEntity
import com.rush.flashcards.data.local.entity.ActivityType
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.data.local.entity.DeckEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GoogleDriveBackupCoordinatorTest {

    @Test
    fun `buildStandardBackupFilename uses 12-hour local date-time with AM PM and RUSH rush default`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 14, 45, 9)
        }
        val name = GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis)
        assertEquals("2026-12-13 02-45-09 PM RUSH.rush", name)
        assertTrue(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}-\\d{2}-\\d{2} (AM|PM) RUSH\\.rush").matches(name))
        assertEquals(
            "2026-12-13 02-45-09 PM RUSH.apkg",
            GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis, extension = "apkg")
        )
    }

    @Test
    fun `buildStandardBackupFilename formats morning hours with AM and never 24-hour time`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 9, 30, 15)
        }
        val name = GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis)
        assertEquals("2026-12-13 09-30-15 AM RUSH.rush", name)
    }

    @Test
    fun `buildStandardBackupFilename avoids collisions when duplicate filename exists`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 13, 23, 59, 30)
        }
        val first = GoogleDriveBackupCoordinator.buildStandardBackupFilename(cal.timeInMillis)
        assertEquals("2026-12-13 11-59-30 PM RUSH.rush", first)

        val second = GoogleDriveBackupCoordinator.buildStandardBackupFilename(
            cal.timeInMillis,
            existingNames = setOf(first)
        )
        assertFalse(second == first)
        assertTrue(second.endsWith(" RUSH.rush"))
    }

    @Test
    fun `sync state labels reflect required user-facing statuses`() {
        assertEquals("Saved locally", SyncState.SAVED.label)
        assertEquals("Waiting to sync", SyncState.PENDING.label)
        assertEquals("Syncing", SyncState.SYNCING.label)
        assertEquals("Successfully synced", SyncState.SYNCED.label)
        assertEquals("Synchronization failed", SyncState.ERROR.label)
    }

    @Test
    fun `buildManualBackupFilename uses 24-hour HH-mm-ss_dd-MM-yyyy RUSH Backup format`() {
        val afternoon = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 14, 45, 9)
        }
        val afternoonName = GoogleDriveBackupCoordinator.buildManualBackupFilename(afternoon.timeInMillis)
        assertEquals("14-45-09_19-12-2026 RUSH Backup.rush", afternoonName)
        assertTrue(Regex("\\d{2}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{4} RUSH Backup\\.rush").matches(afternoonName))

        val morning = Calendar.getInstance().apply {
            set(2026, Calendar.JANUARY, 4, 9, 5, 3)
        }
        assertEquals(
            "09-05-03_04-01-2026 RUSH Backup.rush",
            GoogleDriveBackupCoordinator.buildManualBackupFilename(morning.timeInMillis)
        )
        assertEquals(
            "09-05-03_04-01-2026 RUSH Backup.rush",
            GoogleDriveBackupCoordinator.buildDatedBackupFilename(morning.timeInMillis)
        )
    }

    @Test
    fun `buildManualBackupFilename appends collision suffix before extension`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 23, 59, 58)
        }
        val first = GoogleDriveBackupCoordinator.buildManualBackupFilename(cal.timeInMillis)
        assertEquals("23-59-58_19-12-2026 RUSH Backup.rush", first)

        val second = GoogleDriveBackupCoordinator.buildManualBackupFilename(
            cal.timeInMillis,
            existingNames = setOf(first)
        )
        assertEquals("23-59-58_19-12-2026 RUSH Backup (2).rush", second)
    }

    @Test
    fun `isAutoSyncFilename and isManualBackupFilename classify filenames accurately`() {
        assertTrue(GoogleDriveBackupCoordinator.isAutoSyncFilename("rush_sync_latest.rush"))
        assertTrue(GoogleDriveBackupCoordinator.isAutoSyncFilename("rush_sync_latest.apkg"))
        assertFalse(GoogleDriveBackupCoordinator.isAutoSyncFilename("14-45-09_19-12-2026 RUSH Backup.rush"))

        assertTrue(GoogleDriveBackupCoordinator.isManualBackupFilename("14-45-09_19-12-2026 RUSH Backup.rush"))
        assertTrue(GoogleDriveBackupCoordinator.isManualBackupFilename("14-45-09_19-12-2026 RUSH Backup (2).rush"))
        assertTrue(GoogleDriveBackupCoordinator.isManualBackupFilename("2026-12-13 02-45-09 PM RUSH.rush"))
        assertTrue(GoogleDriveBackupCoordinator.isManualBackupFilename("RUSH_Backup_20261213.apkg"))
        assertFalse(GoogleDriveBackupCoordinator.isManualBackupFilename("rush_sync_latest.rush"))
    }

    @Test
    fun `selectSyncFiles excludes manual backups and preserves auto-sync and legacy rolling sync`() {
        val syncSnapshot = DriveBackupFile(
            id = "sync-1",
            name = "rush_sync_latest.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 100L,
            modifiedAtMs = 300L,
            folderRole = DriveFolderRole.SYNC
        )
        val misplacedManualInSync = DriveBackupFile(
            id = "manual-in-sync",
            name = "14-45-09_19-12-2026 RUSH Backup.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 200L,
            modifiedAtMs = 400L,
            folderRole = DriveFolderRole.SYNC
        )
        val manualBackup = DriveBackupFile(
            id = "manual-1",
            name = "14-45-09_19-12-2026 RUSH Backup.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 200L,
            modifiedAtMs = 500L,
            folderRole = DriveFolderRole.BACKUPS
        )
        val legacyRolling = DriveBackupFile(
            id = "legacy-sync",
            name = "rush_sync_latest.apkg",
            type = DriveBackupFileType.APKG,
            sizeBytes = 150L,
            modifiedAtMs = 200L,
            folderRole = DriveFolderRole.LEGACY
        )
        val legacyManual = DriveBackupFile(
            id = "legacy-manual",
            name = "2026-12-13 02-45-09 PM RUSH.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 180L,
            modifiedAtMs = 250L,
            folderRole = DriveFolderRole.LEGACY
        )

        val selected = GoogleDriveBackupCoordinator.selectSyncFiles(
            listOf(syncSnapshot, misplacedManualInSync, manualBackup, legacyRolling, legacyManual)
        )
        assertEquals(listOf("sync-1", "legacy-sync"), selected.map { it.id })
    }

    @Test
    fun `mergeBackupListing deduplicates by id and sorts newest first`() {
        val syncFile = DriveBackupFile(
            id = "sync-1",
            name = "rush_sync_latest.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 100L,
            modifiedAtMs = 300L,
            folderRole = DriveFolderRole.SYNC
        )
        val manualNew = DriveBackupFile(
            id = "manual-2",
            name = "15-00-00_19-12-2026 RUSH Backup.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 250L,
            modifiedAtMs = 500L,
            folderRole = DriveFolderRole.BACKUPS
        )
        val dupLegacy = syncFile.copy(folderRole = DriveFolderRole.LEGACY, modifiedAtMs = 100L)
        val legacyOld = DriveBackupFile(
            id = "legacy-1",
            name = "2026-12-13 02-45-09 PM RUSH.rush",
            type = DriveBackupFileType.RUSH,
            sizeBytes = 180L,
            modifiedAtMs = 200L,
            folderRole = DriveFolderRole.LEGACY
        )

        val merged = GoogleDriveBackupCoordinator.mergeBackupListing(
            syncFiles = listOf(syncFile),
            manualFiles = listOf(manualNew),
            legacyFiles = listOf(dupLegacy, legacyOld)
        )
        assertEquals(listOf("manual-2", "sync-1", "legacy-1"), merged.map { it.id })
        assertEquals(DriveFolderRole.SYNC, merged.first { it.id == "sync-1" }.folderRole)
    }

    @Test
    fun `computeSyncContentDigest ignores archive timestamps and BACKUP_SYNCED logs but changes on data updates`() {
        val deck = DeckEntity(
            id = "deck-1",
            title = "Anatomy",
            categoryId = "cat-1",
            createdAt = 1000L,
            updatedAt = 1000L
        )
        val category = CategoryEntity(
            id = "cat-1",
            name = "Medicine",
            createdAt = 1000L,
            updatedAt = 1000L
        )
        val basePayload = RushSyncPayload(
            categories = listOf(category),
            decks = listOf(deck),
            activityLogs = listOf(
                ActivityLogEntity(
                    id = "log-1",
                    type = ActivityType.DECK_CREATED,
                    itemName = "Anatomy",
                    timestamp = 1000L
                )
            )
        )
        val metaOne = RushSyncMetadata(
            exportedAt = 1000L,
            archiveSha256 = "zip-sha-1",
            payload = basePayload,
            categoryCount = 1,
            categorizedDeckCount = 1,
            noteAttachmentCount = 0
        )
        val metaTwoSameData = RushSyncMetadata(
            exportedAt = 9999L,
            archiveSha256 = "zip-sha-2",
            payload = basePayload.copy(
                activityLogs = basePayload.activityLogs + ActivityLogEntity(
                    id = "log-sync",
                    type = ActivityType.BACKUP_SYNCED,
                    itemName = "RUSH/Sync/rush_sync_latest.rush",
                    timestamp = 5000L
                )
            ),
            categoryCount = 1,
            categorizedDeckCount = 1,
            noteAttachmentCount = 0
        )
        val metaThreeChangedDeck = metaOne.copy(
            payload = basePayload.copy(
                decks = listOf(deck.copy(title = "Anatomy Updated", updatedAt = 2000L))
            )
        )

        val digestOne = GoogleDriveBackupCoordinator.computeSyncContentDigest(metaOne)
        val digestTwo = GoogleDriveBackupCoordinator.computeSyncContentDigest(metaTwoSameData)
        val digestThree = GoogleDriveBackupCoordinator.computeSyncContentDigest(metaThreeChangedDeck)

        assertEquals(digestOne, digestTwo)
        assertNotEquals(digestOne, digestThree)
    }

    @Test
    fun `computeSyncContentDigest updates when 3-tier category assignment changes and archive validation rejects truncated rush`() {
        val prog = CategoryEntity(id = "p1", name = "Medicine", level = CategoryLevel.PROGRAM)
        val deck = DeckEntity(id = "d1", title = "Neuro")
        val base = RushSyncMetadata(
            archiveSha256 = "sha-a",
            payload = RushSyncPayload(categories = listOf(prog), decks = listOf(deck)),
            categoryCount = 1,
            categorizedDeckCount = 0
        )
        val categorized = base.copy(
            payload = base.payload.copy(decks = listOf(deck.copy(programCategoryId = "p1"))),
            categorizedDeckCount = 1
        )
        assertNotEquals(
            GoogleDriveBackupCoordinator.computeSyncContentDigest(base),
            GoogleDriveBackupCoordinator.computeSyncContentDigest(categorized)
        )

        val backupManager = ApkjBackupManager()
        val failed = runCatching { backupManager.readFromByteArray(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }
        assertTrue(failed.isFailure)
    }
}
