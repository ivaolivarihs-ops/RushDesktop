package com.rush.flashcards.data.drive

import android.content.Intent
import com.rush.flashcards.domain.SyncConflictItem
import com.rush.flashcards.domain.SyncDevicePlatform

enum class SyncState(val label: String) {
    SAVED("Saved locally"),
    SYNCING("Syncing"),
    SYNCED("Successfully synced"),
    PENDING("Waiting to sync"),
    ERROR("Synchronization failed")
}

enum class DriveBackupFileType {
    RUSH,
    APKG
}

enum class DriveFolderRole {
    LEGACY,
    SYNC,
    BACKUPS
}

data class DriveFolderInfo(
    val id: String,
    val name: String,
    val canEdit: Boolean
)

data class DriveFolderHierarchy(
    val rootFolder: DriveFolderInfo,
    val syncFolder: DriveFolderInfo,
    val backupsFolder: DriveFolderInfo
)

data class DriveBackupFile(
    val id: String,
    val name: String,
    val type: DriveBackupFileType,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val md5Checksum: String? = null,
    val companionMetaFileId: String? = null,
    val folderRole: DriveFolderRole = DriveFolderRole.LEGACY,
    val isTrashed: Boolean = false,
    val parentIds: List<String> = emptyList()
)

data class RestoreConflictInfo(
    val driveFile: DriveBackupFile,
    val validatedSyncMeta: RushSyncMetadata?,
    val apkgOnlyFallback: Boolean = false,
    val localDeckCount: Int,
    val localCardCount: Int,
    val localReviewCount: Int,
    val localLatestActivityAt: Long,
    val backupDeckCount: Int,
    val backupCardCount: Int,
    val backupReviewCount: Int,
    val backupTimestampMs: Long,
    val isBackupOlderThanLocal: Boolean
)

data class CrossPlatformSyncConflict(
    val remoteDeviceName: String,
    val remotePlatform: SyncDevicePlatform,
    val remoteTimestampMs: Long,
    val localTimestampMs: Long,
    val isRemoteNewer: Boolean,
    val localDeckCount: Int,
    val localCardCount: Int,
    val localReviewCount: Int,
    val remoteDeckCount: Int,
    val remoteCardCount: Int,
    val remoteReviewCount: Int,
    val nonConflictingLocalChanges: Int,
    val nonConflictingRemoteChanges: Int,
    val conflicts: List<SyncConflictItem> = emptyList(),
    val summaryText: String = ""
)

data class RemotePendingChangesInfo(
    val pendingFiles: List<DriveBackupFile> = emptyList(),
    val latestModifiedAtMs: Long = 0L,
    val detectedDeckCount: Int? = null,
    val detectedCardCount: Int? = null,
    val detectedReviewCount: Int? = null,
    val detectedNoteCount: Int? = null,
    val summaryText: String = ""
)

data class DriveBackupStatus(
    val folderId: String? = null,
    val folderName: String? = null,
    val folderUrl: String? = null,
    val rootFolderId: String? = null,
    val syncFolderId: String? = null,
    val backupsFolderId: String? = null,
    val accountName: String? = null,
    val isConnected: Boolean = false,
    val autoSyncEnabled: Boolean = true,
    val isOnline: Boolean = true,
    val isSyncing: Boolean = false,
    val isRestoring: Boolean = false,
    val isConnecting: Boolean = false,
    val isCheckingRemote: Boolean = false,
    val hasPendingChanges: Boolean = false,
    val hasRemotePendingChanges: Boolean = false,
    val pendingRemoteChanges: RemotePendingChangesInfo? = null,
    val lastRemoteCheckAt: Long? = null,
    val syncState: SyncState = SyncState.SAVED,
    val lastSyncedAt: Long? = null,
    val lastSuccessfulBackupAt: Long? = null,
    val lastSyncError: String? = null,
    val statusText: String = "Saved locally",
    val availableBackups: List<DriveBackupFile> = emptyList(),
    val pendingRestoreConflict: RestoreConflictInfo? = null,
    val pendingSyncConflict: CrossPlatformSyncConflict? = null,
    val pendingConsentIntent: Intent? = null,
    val needsAccountSelection: Boolean = false,
    val needsApiConsoleSetup: Boolean = false,
    val appPackageName: String = "com.rush.flashcards",
    val appSha1: String? = null
)

sealed class DriveApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unauthorized(message: String = "Google Drive authorization expired. Please reconnect.") : DriveApiException(message)
    class NotFound(message: String = "Google Drive folder or file not found.") : DriveApiException(message)
    class Forbidden(message: String = "Permission denied for this Google Drive folder.") : DriveApiException(message)
    class Network(message: String, cause: Throwable? = null) : DriveApiException(message, cause)
    class ApiError(message: String) : DriveApiException(message)
}
