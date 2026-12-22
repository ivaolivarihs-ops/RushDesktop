package com.rush.flashcards.data.drive

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.rush.flashcards.data.local.entity.ActivityType
import com.rush.flashcards.data.repository.RushRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.domain.CrossPlatformSyncEngine
import com.rush.flashcards.domain.SyncAction
import com.rush.flashcards.domain.SyncDeviceMeta
import com.rush.flashcards.domain.SyncDevicePlatform
import com.rush.flashcards.domain.SyncManifest
import com.rush.flashcards.domain.SyncPlan
import com.rush.flashcards.domain.SyncRecordIndexEntry
import com.rush.flashcards.domain.SyncResolutionChoice
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class GoogleDriveBackupCoordinator(
    private val context: Context,
    private val repo: RushRepository,
    private val cacheDir: File,
    private val apiClient: GoogleDriveApiClient = GoogleDriveApiClient(),
    private val authHelper: GoogleDriveAuthHelper = GoogleDriveAuthHelper(context)
) {
    companion object {
        private const val KEY_FOLDER_ID = "gdrive_folder_id"
        private const val KEY_FOLDER_NAME = "gdrive_folder_name"
        private const val KEY_FOLDER_URL = "gdrive_folder_url"
        private const val KEY_ROOT_FOLDER_ID = "gdrive_rush_root_folder_id"
        private const val KEY_SYNC_FOLDER_ID = "gdrive_sync_folder_id"
        private const val KEY_BACKUPS_FOLDER_ID = "gdrive_backups_folder_id"
        private const val KEY_ACCOUNT_NAME = "gdrive_account_name"
        private const val KEY_AUTO_SYNC = "gdrive_auto_sync"
        private const val KEY_LAST_BACKUP_AT = "gdrive_last_backup_at"
        private const val KEY_LAST_SYNCED_AT = "gdrive_last_synced_at"
        private const val KEY_LAST_SHA256 = "gdrive_last_uploaded_sha256"
        private const val KEY_PENDING_CHANGES = "gdrive_pending_changes"
        private const val KEY_SYNC_FILE_ID = "gdrive_sync_file_id"
        private const val KEY_SYNC_META_FILE_ID = "gdrive_sync_meta_file_id"
        private const val KEY_SYNCED_REMOTE_SIGNATURES = "gdrive_synced_remote_signatures"
        private const val KEY_LAST_REMOTE_CHECK_AT = "gdrive_last_remote_check_at"
        private const val KEY_DEVICE_ID = "rush_device_id"
        private const val KEY_SYNC_REVISION = "sync_last_revision"
        private const val KEY_SYNC_STATE_FILE_ID = "gdrive_sync_state_file_id"

        const val RUSH_ROOT_FOLDER_NAME = "RUSH"
        const val RUSH_SYNC_FOLDER_NAME = "Sync"
        const val RUSH_BACKUPS_FOLDER_NAME = "Backups"

        const val ROLLING_SYNC_FILENAME = "rush_sync_latest.rush"
        const val LEGACY_ROLLING_SYNC_FILENAME = "rush_sync_latest.apkg"
        private const val STANDARD_RUSH_BASE_SUFFIX = " RUSH"
        private const val MANUAL_BACKUP_SUFFIX = " RUSH Backup"
        private const val AUTO_SYNC_DEBOUNCE_MS = 8_000L
        private const val REMOTE_CHECK_THROTTLE_MS = 20_000L
        private const val MAX_TRACKED_SIGNATURES = 200

        /**
         * Standard RUSH backup filename format kept for legacy callers:
         * YYYY-MM-DD hh-mm-ss AM/PM RUSH.rush (12-hour local time with seconds).
         */
        fun buildStandardBackupFilename(
            nowMs: Long,
            existingNames: Set<String> = emptySet(),
            extension: String = "rush"
        ): String {
            val ext = extension.trim().trimStart('.').ifBlank { "rush" }
            val fmt = SimpleDateFormat("yyyy-MM-dd hh-mm-ss a", Locale.US)
            val baseName = "${fmt.format(Date(nowMs))}$STANDARD_RUSH_BASE_SUFFIX.$ext"
            if (baseName !in existingNames) return baseName
            var counter = 2
            while (true) {
                val candidate = "${fmt.format(Date(nowMs))} ($counter)$STANDARD_RUSH_BASE_SUFFIX.$ext"
                if (candidate !in existingNames) return candidate
                counter++
            }
        }

        /**
         * Manual backup filename format stored inside `RUSH/Backups`:
         * `HH-mm-ss_DD-MM-YYYY RUSH Backup.rush` (24-hour time).
         */
        fun buildManualBackupFilename(
            nowMs: Long,
            existingNames: Set<String> = emptySet(),
            extension: String = "rush"
        ): String {
            val ext = extension.trim().trimStart('.').ifBlank { "rush" }
            val fmt = SimpleDateFormat("HH-mm-ss_dd-MM-yyyy", Locale.US)
            val stamp = fmt.format(Date(nowMs))
            val baseName = "$stamp$MANUAL_BACKUP_SUFFIX.$ext"
            if (baseName !in existingNames) return baseName
            var counter = 2
            while (true) {
                val candidate = "$stamp$MANUAL_BACKUP_SUFFIX ($counter).$ext"
                if (candidate !in existingNames) return candidate
                counter++
            }
        }

        fun buildDatedBackupFilename(
            nowMs: Long,
            existingNames: Set<String> = emptySet(),
            extension: String = "rush"
        ): String = buildManualBackupFilename(nowMs, existingNames, extension)

        fun isAutoSyncFilename(name: String): Boolean {
            return name.equals(ROLLING_SYNC_FILENAME, ignoreCase = true) ||
                name.equals(LEGACY_ROLLING_SYNC_FILENAME, ignoreCase = true)
        }

        fun isManualBackupFilename(name: String): Boolean {
            val lower = name.lowercase(Locale.US)
            return lower.contains(" rush backup") ||
                lower.endsWith(" rush.rush") ||
                lower.endsWith(" rush.apkg") ||
                lower.startsWith("rush_backup_")
        }

        /**
         * Filters remote Drive files down to intended automatic synchronization files only,
         * never treating historical manual backups as sync data.
         */
        fun selectSyncFiles(
            files: List<DriveBackupFile>,
            knownSyncFileId: String? = null
        ): List<DriveBackupFile> {
            return files.filter { file ->
                when (file.folderRole) {
                    DriveFolderRole.BACKUPS -> false
                    DriveFolderRole.SYNC -> !isManualBackupFilename(file.name)
                    DriveFolderRole.LEGACY -> {
                        (!knownSyncFileId.isNullOrBlank() && file.id == knownSyncFileId) ||
                            isAutoSyncFilename(file.name)
                    }
                }
            }
        }

        /**
         * Combines files from `RUSH/Backups`, `RUSH/Sync`, and any legacy root folder,
         * deduplicated by stable Drive file ID and sorted newest first.
         */
        fun mergeBackupListing(
            syncFiles: List<DriveBackupFile>,
            manualFiles: List<DriveBackupFile>,
            legacyFiles: List<DriveBackupFile>
        ): List<DriveBackupFile> {
            val byId = LinkedHashMap<String, DriveBackupFile>()
            (manualFiles + syncFiles + legacyFiles).forEach { file ->
                if (file.id !in byId) {
                    byId[file.id] = file
                }
            }
            return byId.values.sortedByDescending { it.modifiedAtMs }
        }

        /**
         * Deterministic digest of collection state for auto-sync deduplication.
         * Excludes transient archive timestamps and prior `BACKUP_SYNCED` log entries
         * so identical collection state is not re-uploaded on repeated auto-sync triggers.
         */
        fun computeSyncContentDigest(syncMeta: RushSyncMetadata): String {
            val p = syncMeta.payload
            val normalizedLogs = p.activityLogs.filterNot { it.type == ActivityType.BACKUP_SYNCED }
            val normalized = p.copy(activityLogs = normalizedLogs)
            val payloadEmpty = normalized.categories.isEmpty() &&
                normalized.decks.isEmpty() &&
                normalized.cards.isEmpty() &&
                normalized.cardImages.isEmpty() &&
                normalized.reviewHistory.isEmpty() &&
                normalized.settings.isEmpty() &&
                normalized.activityLogs.isEmpty() &&
                normalized.diagnosticAssessments.isEmpty() &&
                normalized.diagnosticQuestionResults.isEmpty() &&
                normalized.deckNotes.isEmpty() &&
                normalized.cramSessions.isEmpty() &&
                normalized.cramQuestionStates.isEmpty() &&
                normalized.fsrsParameterSets.isEmpty()
            if (payloadEmpty) {
                return syncMeta.effectiveArchiveSha256()
            }
            val payloadSha = RushSyncMetadata.computePayloadSha256(normalized)
            return RushSyncMetadata.sha256Hex(
                "$payloadSha|att=${syncMeta.noteAttachmentCount}|cat=${syncMeta.categoryCount}".toByteArray(Charsets.UTF_8)
            )
        }
    }

    private data class SyncUploadResult(
        val syncMeta: RushSyncMetadata,
        val files: List<DriveBackupFile>,
        val uploadedFileId: String,
        val skippedUnchanged: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private var debounceJob: Job? = null
    private var pendingLinkAfterAuth: String? = null
    private var pendingActionAfterAuth: (() -> Unit)? = null

    private val _status = MutableStateFlow(DriveBackupStatus())
    val status: StateFlow<DriveBackupStatus> = _status.asStateFlow()

    private val _events = MutableStateFlow<String?>(null)
    val events: StateFlow<String?> = _events.asStateFlow()

    private data class PendingCrossPlatformConflictData(
        val plan: SyncPlan,
        val localPayload: ApkjPayload,
        val remotePayload: ApkjPayload,
        val baseIndex: Map<String, SyncRecordIndexEntry>,
        val driveFile: DriveBackupFile,
        val remoteManifest: SyncManifest?,
        val syncFolderId: String
    )

    private var lastDownloadedRestoreFile: File? = null
    private var lastDownloadedMetaFile: File? = null
    private var pendingConflictData: PendingCrossPlatformConflictData? = null
    @Volatile
    private var lastRemoteCheckAtMs: Long = 0L
    @Volatile
    private var hierarchyVerifiedThisSession: Boolean = false

    init {
        repo.onDataMutated = { notifyDataChanged() }
        registerNetworkCallback()
        scope.launch {
            loadPersistedState()
        }
    }

    fun clearEvent() {
        _events.value = null
    }

    fun createChooseAccountIntent() = authHelper.createChooseAccountIntent()

    fun consumeConsentIntent() {
        _status.update { it.copy(pendingConsentIntent = null) }
    }

    fun consumeAccountSelectionRequest() {
        _status.update { it.copy(needsAccountSelection = false) }
    }

    fun onAccountSelected(accountName: String) {
        scope.launch {
            repo.setSetting(KEY_ACCOUNT_NAME, accountName)
            _status.update { it.copy(accountName = accountName, needsAccountSelection = false, lastSyncError = null) }
            val link = pendingLinkAfterAuth
            if (link != null) {
                pendingLinkAfterAuth = null
                connectFolder(link)
            } else {
                pendingActionAfterAuth?.invoke()
                pendingActionAfterAuth = null
            }
        }
    }

    fun onConsentCompleted() {
        scope.launch {
            val link = pendingLinkAfterAuth
            if (link != null) {
                pendingLinkAfterAuth = null
                connectFolder(link)
            } else {
                pendingActionAfterAuth?.invoke()
                pendingActionAfterAuth = null
            }
        }
    }

    private suspend fun loadPersistedState() {
        val folderId = repo.getSettingValue(KEY_FOLDER_ID)
        val folderName = repo.getSettingValue(KEY_FOLDER_NAME)
        val folderUrl = repo.getSettingValue(KEY_FOLDER_URL)
        val rootFolderId = repo.getSettingValue(KEY_ROOT_FOLDER_ID)?.takeIf { it.isNotBlank() }
        val syncFolderId = repo.getSettingValue(KEY_SYNC_FOLDER_ID)?.takeIf { it.isNotBlank() }
        val backupsFolderId = repo.getSettingValue(KEY_BACKUPS_FOLDER_ID)?.takeIf { it.isNotBlank() }
        val accountName = repo.getSettingValue(KEY_ACCOUNT_NAME)
        val autoSync = repo.getSettingValue(KEY_AUTO_SYNC)?.toBooleanStrictOrNull() ?: true
        val lastBackupAt = repo.getSettingValue(KEY_LAST_BACKUP_AT)?.toLongOrNull()
        val lastSyncedAt = repo.getSettingValue(KEY_LAST_SYNCED_AT)?.toLongOrNull() ?: lastBackupAt
        val hasPending = repo.getSettingValue(KEY_PENDING_CHANGES)?.toBooleanStrictOrNull() ?: false
        val isOnline = checkCurrentlyOnline()
        val isConnected = !folderId.isNullOrBlank() || !rootFolderId.isNullOrBlank()

        lastRemoteCheckAtMs = repo.getSettingValue(KEY_LAST_REMOTE_CHECK_AT)?.toLongOrNull() ?: 0L

        _status.update {
            it.copy(
                folderId = folderId,
                folderName = folderName,
                folderUrl = folderUrl,
                rootFolderId = rootFolderId,
                syncFolderId = syncFolderId,
                backupsFolderId = backupsFolderId,
                accountName = accountName,
                isConnected = isConnected,
                autoSyncEnabled = autoSync,
                isOnline = isOnline,
                hasPendingChanges = hasPending,
                lastSyncedAt = lastSyncedAt,
                lastSuccessfulBackupAt = lastBackupAt,
                lastRemoteCheckAt = lastRemoteCheckAtMs.takeIf { ts -> ts > 0L },
                appPackageName = authHelper.getPackageName(),
                appSha1 = authHelper.getSigningSha1(),
                syncState = computeSyncState(isConnected, isOnline, false, hasPending, null, lastSyncedAt),
                statusText = computeStatusText(isConnected, isOnline, false, hasPending, null, lastSyncedAt)
            )
        }

        if (isConnected && isOnline) {
            checkForRemoteChanges(force = true, autoUploadIfClean = hasPending && autoSync)
        }
    }

    fun connectFolder(linkOrId: String) {
        val folderId = GoogleDriveLinkParser.extractFolderId(linkOrId)
        if (folderId == null) {
            _status.update {
                it.copy(
                    lastSyncError = "Invalid Google Drive folder link. Paste a Drive folder URL (e.g. drive.google.com/drive/folders/...).",
                    syncState = SyncState.ERROR,
                    statusText = "Synchronization failed"
                )
            }
            return
        }

        scope.launch {
            _status.update {
                it.copy(
                    isConnecting = true,
                    lastSyncError = null,
                    syncState = SyncState.SYNCING,
                    statusText = "Connecting to Google Drive..."
                )
            }
            val tokenResult = authHelper.acquireToken(_status.value.accountName)
            when (tokenResult) {
                is TokenResult.NeedsUserConsent -> {
                    pendingLinkAfterAuth = linkOrId
                    _status.update {
                        it.copy(
                            isConnecting = false,
                            pendingConsentIntent = tokenResult.intent,
                            syncState = SyncState.PENDING,
                            statusText = "Google Drive permission required"
                        )
                    }
                    return@launch
                }
                is TokenResult.Error -> {
                    if (tokenResult.needsAccountSelection) {
                        pendingLinkAfterAuth = linkOrId
                    }
                    _status.update {
                        it.copy(
                            isConnecting = false,
                            needsAccountSelection = tokenResult.needsAccountSelection,
                            needsApiConsoleSetup = tokenResult.isUnregisteredApiConsole,
                            appPackageName = authHelper.getPackageName(),
                            appSha1 = authHelper.getSigningSha1(),
                            lastSyncError = tokenResult.message,
                            syncState = SyncState.ERROR,
                            statusText = if (tokenResult.isUnregisteredApiConsole) "Google Cloud OAuth setup needed" else "Account sign-in needed"
                        )
                    }
                    return@launch
                }
                is TokenResult.Success -> {
                    runCatching {
                        withDriveToken(tokenResult.accountName) { token ->
                            val folder = apiClient.verifyFolder(folderId, token)
                            val hierarchy = apiClient.ensureRushFolderHierarchy(folder.id, token)
                            val files = listAllAvailableBackups(folder.id, hierarchy, token)
                            Triple(folder, hierarchy, files)
                        }
                    }.onSuccess { (folder, hierarchy, files) ->
                        val canonicalUrl = GoogleDriveLinkParser.canonicalFolderUrl(folder.id)
                        repo.setSetting(KEY_FOLDER_ID, folder.id)
                        repo.setSetting(KEY_FOLDER_NAME, folder.name)
                        repo.setSetting(KEY_FOLDER_URL, canonicalUrl)
                        repo.setSetting(KEY_ROOT_FOLDER_ID, hierarchy.rootFolder.id)
                        repo.setSetting(KEY_SYNC_FOLDER_ID, hierarchy.syncFolder.id)
                        repo.setSetting(KEY_BACKUPS_FOLDER_ID, hierarchy.backupsFolder.id)
                        repo.setSetting(KEY_ACCOUNT_NAME, tokenResult.accountName)
                        repo.setSetting(KEY_SYNC_FILE_ID, "")
                        repo.setSetting(KEY_SYNC_META_FILE_ID, "")
                        hierarchyVerifiedThisSession = true

                        _status.update { st ->
                            st.copy(
                                folderId = folder.id,
                                folderName = folder.name,
                                folderUrl = canonicalUrl,
                                rootFolderId = hierarchy.rootFolder.id,
                                syncFolderId = hierarchy.syncFolder.id,
                                backupsFolderId = hierarchy.backupsFolder.id,
                                accountName = tokenResult.accountName,
                                isConnected = true,
                                isConnecting = false,
                                needsApiConsoleSetup = false,
                                lastSyncError = null,
                                availableBackups = files,
                                syncState = computeSyncState(true, st.isOnline, false, st.hasPendingChanges, null, st.lastSyncedAt),
                                statusText = computeStatusText(true, st.isOnline, false, st.hasPendingChanges, null, st.lastSyncedAt)
                            )
                        }
                        _events.value = "Connected to '${folder.name}' (RUSH/Sync & RUSH/Backups ready • ${files.size} backup(s))"
                    }.onFailure { e ->
                        _status.update {
                            it.copy(
                                isConnecting = false,
                                lastSyncError = e.localizedMessage ?: "Failed to connect to Google Drive folder",
                                syncState = SyncState.ERROR,
                                statusText = "Synchronization failed"
                            )
                        }
                    }
                }
            }
        }
    }

    fun disconnectFolder() {
        scope.launch {
            debounceJob?.cancel()
            listOf(
                KEY_FOLDER_ID, KEY_FOLDER_NAME, KEY_FOLDER_URL,
                KEY_ROOT_FOLDER_ID, KEY_SYNC_FOLDER_ID, KEY_BACKUPS_FOLDER_ID,
                KEY_SYNC_FILE_ID, KEY_SYNC_META_FILE_ID, KEY_LAST_SHA256,
                KEY_PENDING_CHANGES, KEY_SYNCED_REMOTE_SIGNATURES, KEY_LAST_REMOTE_CHECK_AT
            ).forEach { repo.setSetting(it, "") }
            lastRemoteCheckAtMs = 0L
            hierarchyVerifiedThisSession = false
            _status.update {
                it.copy(
                    folderId = null,
                    folderName = null,
                    folderUrl = null,
                    rootFolderId = null,
                    syncFolderId = null,
                    backupsFolderId = null,
                    isConnected = false,
                    isCheckingRemote = false,
                    hasPendingChanges = false,
                    hasRemotePendingChanges = false,
                    pendingRemoteChanges = null,
                    lastRemoteCheckAt = null,
                    lastSyncError = null,
                    availableBackups = emptyList(),
                    syncState = SyncState.SAVED,
                    statusText = "Saved locally"
                )
            }
            _events.value = "Disconnected Google Drive folder"
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        scope.launch {
            repo.setSetting(KEY_AUTO_SYNC, enabled.toString())
            _status.update { it.copy(autoSyncEnabled = enabled) }
            if (enabled && _status.value.isConnected && _status.value.hasPendingChanges && _status.value.isOnline) {
                syncNow(isAuto = true)
            }
        }
    }

    fun notifyDataChanged() {
        scope.launch {
            repo.setSetting(KEY_PENDING_CHANGES, "true")
            _status.update { st ->
                val newState = computeSyncState(st.isConnected, st.isOnline, st.isSyncing, true, null, st.lastSyncedAt)
                st.copy(
                    hasPendingChanges = true,
                    lastSyncError = null,
                    syncState = newState,
                    statusText = computeStatusText(st.isConnected, st.isOnline, st.isSyncing, true, null, st.lastSyncedAt)
                )
            }
            if (_status.value.isConnected && _status.value.autoSyncEnabled) {
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    delay(AUTO_SYNC_DEBOUNCE_MS)
                    if (_status.value.isOnline && _status.value.isConnected && _status.value.autoSyncEnabled) {
                        syncNow(isAuto = true)
                    }
                }
            }
        }
    }

    /**
     * Manual timestamped backup: creates a separate `.rush` snapshot inside `RUSH/Backups`
     * formatted as `HH-mm-ss_DD-MM-YYYY RUSH Backup.rush`. Never overwrites previous backups.
     */
    fun backupNow() {
        syncNow(isAuto = false)
    }

    fun refreshAvailableBackups() {
        val baseFolderId = _status.value.folderId ?: _status.value.rootFolderId ?: return
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _status.update { cur ->
                    cur.copy(
                        isOnline = false,
                        syncState = computeSyncState(cur.isConnected, false, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                        statusText = computeStatusText(cur.isConnected, false, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                    )
                }
                return@launch
            }
            runCatching {
                withDriveToken(_status.value.accountName) { token ->
                    val hierarchy = resolveOrRecoverHierarchy(baseFolderId, token)
                    listAllAvailableBackups(baseFolderId, hierarchy, token)
                }
            }.onSuccess { files ->
                _status.update { it.copy(availableBackups = files, lastSyncError = null) }
            }.onFailure { e ->
                _status.update {
                    it.copy(
                        lastSyncError = e.localizedMessage,
                        syncState = SyncState.ERROR,
                        statusText = "Synchronization failed"
                    )
                }
            }
        }
    }

    /**
     * Checks the connected Google Drive folder for new or updated backup files uploaded from
     * another RUSH device without automatically downloading or overwriting local data.
     */
    fun checkForRemoteChanges(force: Boolean = false, autoUploadIfClean: Boolean = false) {
        val st = _status.value
        val folderId = st.folderId ?: st.rootFolderId
        if (!st.isConnected || folderId.isNullOrBlank() || st.isSyncing || st.isRestoring) return
        val now = System.currentTimeMillis()
        if (!force && (now - lastRemoteCheckAtMs) < REMOTE_CHECK_THROTTLE_MS) return

        scope.launch {
            if (!checkCurrentlyOnline()) {
                _status.update { cur ->
                    cur.copy(
                        isOnline = false,
                        isCheckingRemote = false,
                        syncState = computeSyncState(cur.isConnected, false, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                        statusText = computeStatusText(cur.isConnected, false, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                    )
                }
                return@launch
            }
            _status.update { it.copy(isCheckingRemote = true) }
            runCatching {
                val knownSyncId = repo.getSettingValue(KEY_SYNC_FILE_ID)?.takeIf { it.isNotBlank() }
                val (syncCandidates, allBackups) = withDriveToken(_status.value.accountName) { token ->
                    val hierarchy = resolveOrRecoverHierarchy(folderId, token)
                    val syncFiles = listSyncFilesWithRecovery(hierarchy, folderId, token, knownSyncId)
                    val existingBackups = if (autoUploadIfClean || _status.value.availableBackups.isEmpty()) {
                        listAllAvailableBackups(folderId, hierarchy, token)
                    } else {
                        _status.value.availableBackups
                    }
                    syncFiles to existingBackups
                }
                val knownSignatures = loadSyncedSignatures().toMutableSet()
                val lastSyncedAt = _status.value.lastSyncedAt

                // One-time baseline migration for existing installations that synced before signature tracking existed.
                if (knownSignatures.isEmpty() && lastSyncedAt != null && syncCandidates.isNotEmpty()) {
                    val alreadySyncedBaseline = syncCandidates.filter { it.modifiedAtMs > 0L && it.modifiedAtMs <= lastSyncedAt + 2_000L }
                    if (alreadySyncedBaseline.isNotEmpty()) {
                        alreadySyncedBaseline.forEach { knownSignatures.add(fileSignature(it)) }
                        saveSyncedSignatures(knownSignatures)
                    }
                }

                val pendingFiles = syncCandidates
                    .filter { fileSignature(it) !in knownSignatures }
                    .sortedByDescending { it.modifiedAtMs }

                val pendingInfo = if (pendingFiles.isNotEmpty()) {
                    val newest = pendingFiles.first()
                    val previewMeta = if (newest.name.endsWith(".apkg", ignoreCase = true) && newest.companionMetaFileId != null) {
                        fetchCompanionMetaPreview(newest)
                    } else null
                    val summaryParts = buildList {
                        add("${pendingFiles.size} sync update${if (pendingFiles.size == 1) "" else "s"} in RUSH/Sync")
                        if (previewMeta != null) {
                            add("${previewMeta.deckCount} decks, ${previewMeta.cardCount} cards, ${previewMeta.historyCount} reviews")
                        }
                    }
                    RemotePendingChangesInfo(
                        pendingFiles = pendingFiles,
                        latestModifiedAtMs = pendingFiles.maxOfOrNull { it.modifiedAtMs } ?: 0L,
                        detectedDeckCount = previewMeta?.deckCount,
                        detectedCardCount = previewMeta?.cardCount,
                        detectedReviewCount = previewMeta?.historyCount,
                        detectedNoteCount = previewMeta?.noteCount,
                        summaryText = summaryParts.joinToString(" • ")
                    )
                } else null

                allBackups to pendingInfo
            }.onSuccess { (remoteFiles, pendingInfo) ->
                val checkedAt = System.currentTimeMillis()
                lastRemoteCheckAtMs = checkedAt
                repo.setSetting(KEY_LAST_REMOTE_CHECK_AT, checkedAt.toString())
                val hasRemote = pendingInfo != null
                _status.update { cur ->
                    cur.copy(
                        isOnline = true,
                        isCheckingRemote = false,
                        availableBackups = remoteFiles,
                        hasRemotePendingChanges = hasRemote,
                        pendingRemoteChanges = pendingInfo,
                        lastRemoteCheckAt = checkedAt,
                        lastSyncError = null,
                        statusText = if (hasRemote) {
                            "Changes available on Google Drive"
                        } else {
                            computeStatusText(cur.isConnected, true, cur.isSyncing, cur.hasPendingChanges, null, cur.lastSyncedAt)
                        }
                    )
                }
                if (!hasRemote && autoUploadIfClean && _status.value.hasPendingChanges && _status.value.autoSyncEnabled) {
                    syncNow(isAuto = true)
                }
            }.onFailure {
                _status.update { cur -> cur.copy(isCheckingRemote = false) }
            }
        }
    }

    /**
     * Explicit user-approved sync: re-checks Drive for latest state and merges each pending
     * remote APKG file into Room while preserving IDs, timestamps, FSRS scheduling, and history.
     * Signatures are recorded ONLY after each file merges successfully.
     */
    fun syncPendingRemoteChanges() {
        val st = _status.value
        val folderId = st.folderId ?: st.rootFolderId
        if (!st.isConnected || folderId.isNullOrBlank()) {
            _events.value = "Connect a Google Drive folder first."
            return
        }
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _events.value = "Internet connection required to sync changes from Google Drive."
                return@launch
            }
            syncMutex.withLock {
                val mergeDir = File(cacheDir, "gdrive_pending_sync").apply { mkdirs() }
                var decksAdded = 0
                var cardsAdded = 0
                var reviewsRestored = 0
                var notesRestored = 0
                var mergedCount = 0
                val failedFiles = mutableListOf<String>()

                try {
                    _status.update {
                        it.copy(
                            isRestoring = true,
                            isCheckingRemote = false,
                            lastSyncError = null,
                            syncState = SyncState.SYNCING,
                            statusText = "Checking latest changes on Google Drive..."
                        )
                    }
                    val knownSyncId = repo.getSettingValue(KEY_SYNC_FILE_ID)?.takeIf { it.isNotBlank() }
                    val (syncFiles, allBackups) = withDriveToken(_status.value.accountName) { token ->
                        val hierarchy = resolveOrRecoverHierarchy(folderId, token)
                        val syncOnly = listSyncFilesWithRecovery(hierarchy, folderId, token, knownSyncId)
                        val combined = listAllAvailableBackups(folderId, hierarchy, token)
                        syncOnly to combined
                    }
                    val knownSignatures = loadSyncedSignatures().toMutableSet()
                    val pendingFiles = syncFiles
                        .filter { fileSignature(it) !in knownSignatures }
                        .sortedBy { it.modifiedAtMs }

                    if (pendingFiles.isEmpty()) {
                        _status.update { cur ->
                            cur.copy(
                                isRestoring = false,
                                availableBackups = allBackups,
                                hasRemotePendingChanges = false,
                                pendingRemoteChanges = null,
                                syncState = computeSyncState(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, null, cur.lastSyncedAt),
                                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, null, cur.lastSyncedAt)
                            )
                        }
                        _events.value = "Already up to date with Google Drive."
                        return@withLock
                    }

                    pendingFiles.forEachIndexed { index, file ->
                        _status.update {
                            it.copy(
                                syncState = SyncState.SYNCING,
                                statusText = "Syncing ${index + 1}/${pendingFiles.size}: ${file.name}..."
                            )
                        }
                        val localApkg = File(mergeDir, "sync_${index}_${file.name}")
                        val isLegacyApkg = file.name.endsWith(".apkg", ignoreCase = true)
                        val localMeta = if (isLegacyApkg) {
                            file.companionMetaFileId?.let {
                                File(mergeDir, "sync_${index}_${RushSyncMetadata.companionFilenameFor(file.name)}")
                            }
                        } else null
                        try {
                            withDriveToken(_status.value.accountName) { token ->
                                apiClient.downloadFile(file.id, localApkg, token)
                                if (isLegacyApkg && file.companionMetaFileId != null && localMeta != null) {
                                    apiClient.downloadFile(file.companionMetaFileId, localMeta, token)
                                }
                            }
                            val validated = repo.validateAndInspectApkgBackup(localApkg, localMeta)
                            val remoteMetaPayload = validated.rushMetadata?.payload
                            val remoteApkjPayload = if (remoteMetaPayload != null) {
                                ApkjPayload(
                                    categories = remoteMetaPayload.categories,
                                    decks = remoteMetaPayload.decks,
                                    cards = remoteMetaPayload.cards,
                                    cardImages = remoteMetaPayload.cardImages,
                                    reviewHistory = remoteMetaPayload.reviewHistory,
                                    settings = remoteMetaPayload.settings,
                                    diagnosticAssessments = remoteMetaPayload.diagnosticAssessments,
                                    diagnosticQuestionResults = remoteMetaPayload.diagnosticQuestionResults,
                                    deckNotes = remoteMetaPayload.deckNotes,
                                    cramSessions = remoteMetaPayload.cramSessions,
                                    cramQuestionStates = remoteMetaPayload.cramQuestionStates,
                                    activityLogs = remoteMetaPayload.activityLogs,
                                    fsrsParameterSets = remoteMetaPayload.fsrsParameterSets
                                )
                            } else null

                            if (!isLegacyApkg && remoteApkjPayload != null) {
                                val localPayload = repo.buildLocalApkjPayload()
                                val baseIndex = repo.getSyncRecordBaseIndex()
                                val deviceId = getOrCreateDeviceId()
                                val localRev = repo.getSettingValue(KEY_SYNC_REVISION)?.toLongOrNull() ?: 0L
                                val remoteManifest = tryDownloadRemoteSyncManifest(folderId, tokenFromCache = null, mergeDir = mergeDir)
                                val localMetaObj = SyncDeviceMeta(
                                    deviceId = deviceId,
                                    deviceName = android.os.Build.MODEL ?: "Android Phone",
                                    platform = SyncDevicePlatform.ANDROID,
                                    lastModifiedAt = CrossPlatformSyncEngine.latestMutationTimestamp(localPayload),
                                    revision = localRev
                                )
                                val remoteMetaObj = SyncDeviceMeta(
                                    deviceId = remoteManifest?.deviceId.orEmpty().ifBlank { "remote" },
                                    deviceName = remoteManifest?.deviceName.orEmpty().ifBlank { "Windows Desktop" },
                                    platform = remoteManifest?.platform ?: SyncDevicePlatform.UNKNOWN,
                                    lastModifiedAt = maxOf(
                                        remoteManifest?.syncedAt ?: 0L,
                                        file.modifiedAtMs,
                                        CrossPlatformSyncEngine.latestMutationTimestamp(remoteApkjPayload)
                                    ),
                                    revision = remoteManifest?.revision ?: 0L,
                                    parentRevision = remoteManifest?.parentRevision
                                )
                                val plan = CrossPlatformSyncEngine.planThreeWaySync(
                                    baseIndex = baseIndex,
                                    localPayload = localPayload,
                                    remotePayload = remoteApkjPayload,
                                    localMeta = localMetaObj,
                                    remoteMeta = remoteMetaObj
                                )
                                when (plan.action) {
                                    SyncAction.NO_OP -> {
                                        val nowIdx = CrossPlatformSyncEngine.buildRecordIndex(localPayload)
                                        repo.replaceSyncRecordBaseIndex(nowIdx, System.currentTimeMillis())
                                        mergedCount++
                                    }
                                    SyncAction.PULL_REMOTE, SyncAction.AUTO_MERGE -> {
                                        val merged = plan.mergedPayload ?: remoteApkjPayload
                                        val nowTs = System.currentTimeMillis()
                                        val newIndex = CrossPlatformSyncEngine.buildRecordIndex(merged)
                                        val summary = repo.applyCrossPlatformMergedPayload(merged, newIndex, nowTs)
                                        decksAdded += summary.decksAdded
                                        cardsAdded += summary.cardsAdded
                                        reviewsRestored += summary.historyEntriesRestored
                                        notesRestored += summary.notesRestored
                                        mergedCount++
                                        if (plan.action == SyncAction.AUTO_MERGE) {
                                            publishSyncStateAndSnapshot(folderId, merged, localRev + 1L, remoteManifest?.revision, nowTs, mergeDir)
                                        }
                                    }
                                    SyncAction.PUSH_LOCAL -> {
                                        val nowTs = System.currentTimeMillis()
                                        publishSyncStateAndSnapshot(folderId, localPayload, localRev + 1L, remoteManifest?.revision, nowTs, mergeDir)
                                        repo.replaceSyncRecordBaseIndex(CrossPlatformSyncEngine.buildRecordIndex(localPayload), nowTs)
                                        mergedCount++
                                    }
                                    SyncAction.CONFLICT -> {
                                        pendingConflictData = PendingCrossPlatformConflictData(
                                            plan = plan,
                                            localPayload = localPayload,
                                            remotePayload = remoteApkjPayload,
                                            baseIndex = baseIndex,
                                            driveFile = file,
                                            remoteManifest = remoteManifest,
                                            syncFolderId = _status.value.syncFolderId ?: folderId
                                        )
                                        _status.update { cur ->
                                            cur.copy(
                                                isRestoring = false,
                                                pendingSyncConflict = CrossPlatformSyncConflict(
                                                    remoteDeviceName = plan.remoteMeta.deviceName,
                                                    remotePlatform = plan.remoteMeta.platform,
                                                    remoteTimestampMs = plan.remoteMeta.lastModifiedAt,
                                                    localTimestampMs = plan.localMeta.lastModifiedAt,
                                                    isRemoteNewer = plan.isRemoteNewer,
                                                    localDeckCount = plan.localDeckCount,
                                                    localCardCount = plan.localCardCount,
                                                    localReviewCount = plan.localReviewCount,
                                                    remoteDeckCount = plan.remoteDeckCount,
                                                    remoteCardCount = plan.remoteCardCount,
                                                    remoteReviewCount = plan.remoteReviewCount,
                                                    nonConflictingLocalChanges = plan.nonConflictingLocalChanges,
                                                    nonConflictingRemoteChanges = plan.nonConflictingRemoteChanges,
                                                    conflicts = plan.conflicts,
                                                    summaryText = plan.summary
                                                ),
                                                syncState = SyncState.PENDING,
                                                statusText = "Version conflict — please choose which data to keep"
                                            )
                                        }
                                        _events.value = "Sync conflict detected. Choose which version of RUSH data to use."
                                        return@withLock
                                    }
                                }
                            } else {
                                val summary = repo.restoreFromApkgSyncBackup(
                                    apkgFile = localApkg,
                                    rushMetadata = validated.rushMetadata,
                                    replaceExisting = false
                                )
                                decksAdded += summary.decksAdded
                                cardsAdded += summary.cardsAdded
                                reviewsRestored += summary.historyEntriesRestored
                                notesRestored += summary.notesRestored
                                mergedCount++
                            }

                            // Replace any older signature for this same Drive file ID and persist only on success.
                            knownSignatures.removeAll { it.startsWith("${file.id}:") }
                            knownSignatures.add(fileSignature(file))
                            saveSyncedSignatures(knownSignatures)
                        } catch (e: Exception) {
                            failedFiles.add("${file.name}: ${e.localizedMessage ?: "merge failed"}")
                        } finally {
                            localApkg.delete()
                            localMeta?.delete()
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (mergedCount > 0) {
                        repo.setSetting(KEY_LAST_SYNCED_AT, now.toString())
                        repo.setSetting(KEY_LAST_REMOTE_CHECK_AT, now.toString())
                        lastRemoteCheckAtMs = now
                    }
                    val remainingPending = syncFiles
                        .filter { fileSignature(it) !in knownSignatures }
                        .sortedByDescending { it.modifiedAtMs }
                    val remainingInfo = if (remainingPending.isNotEmpty()) {
                        RemotePendingChangesInfo(
                            pendingFiles = remainingPending,
                            latestModifiedAtMs = remainingPending.maxOfOrNull { it.modifiedAtMs } ?: 0L,
                            summaryText = "${remainingPending.size} sync file(s) still need to sync"
                        )
                    } else null
                    val errText = if (failedFiles.isNotEmpty()) failedFiles.first() else null
                    val syncedAt = if (mergedCount > 0) now else _status.value.lastSyncedAt

                    _status.update { cur ->
                        cur.copy(
                            isRestoring = false,
                            availableBackups = allBackups,
                            hasRemotePendingChanges = remainingInfo != null,
                            pendingRemoteChanges = remainingInfo,
                            lastSyncedAt = syncedAt,
                            lastRemoteCheckAt = if (mergedCount > 0) now else cur.lastRemoteCheckAt,
                            lastSyncError = errText,
                            syncState = when {
                                errText != null -> SyncState.ERROR
                                cur.hasPendingChanges -> SyncState.PENDING
                                else -> SyncState.SYNCED
                            },
                            statusText = when {
                                errText != null -> "Some Drive changes failed to sync"
                                remainingInfo != null -> "Changes available on Google Drive"
                                else -> "Successfully synced"
                            }
                        )
                    }
                    val notesSuffix = if (notesRestored > 0) ", $notesRestored note(s)" else ""
                    _events.value = if (failedFiles.isNotEmpty()) {
                        "Synced $mergedCount/${pendingFiles.size} file(s). Failed: ${failedFiles.first()}"
                    } else {
                        "Synced from Drive: $decksAdded new deck(s), $cardsAdded new card(s), $reviewsRestored review(s)$notesSuffix"
                    }
                } catch (e: Exception) {
                    val msg = e.localizedMessage ?: "Failed to sync changes from Google Drive"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    _events.value = "Sync failed: $msg"
                } finally {
                    mergeDir.deleteRecursively()
                }
            }
        }
    }

    fun syncNow(isAuto: Boolean = false) {
        val st = _status.value
        val folderId = st.folderId ?: st.rootFolderId
        if (!st.isConnected || folderId.isNullOrBlank()) {
            if (!isAuto) _events.value = "Connect a Google Drive folder first."
            return
        }
        // Protect newer remote changes from another device: never auto-upload over pending remote updates.
        if (isAuto && st.hasRemotePendingChanges) {
            return
        }
        if (!checkCurrentlyOnline()) {
            _status.update {
                it.copy(
                    isOnline = false,
                    syncState = if (it.hasPendingChanges) SyncState.PENDING else SyncState.SAVED,
                    statusText = if (it.hasPendingChanges) "Waiting to sync" else "Offline"
                )
            }
            if (!isAuto) _events.value = "Offline — .rush backup will sync automatically when connected."
            return
        }

        scope.launch {
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isSyncing = true,
                        lastSyncError = null,
                        syncState = SyncState.SYNCING,
                        statusText = if (isAuto) "Syncing .rush backup & progress to Google Drive..." else "Creating manual .rush backup..."
                    )
                }
                val syncDir = File(cacheDir, "gdrive_sync").apply { mkdirs() }
                val tempRush = File(syncDir, "rush_upload_stage.rush")

                val outcome = runCatching {
                    val syncMeta = repo.exportAllToRush(tempRush)
                    require(tempRush.exists() && tempRush.length() > 0L) {
                        "Failed to stage .rush archive for upload."
                    }
                    // Validate full .rush archive structure and payload/attachment checksums locally before any Drive upload.
                    repo.validateRushArchiveFile(tempRush)
                    val localLength = tempRush.length()
                    val localMd5 = GoogleDriveApiClient.md5Hex(tempRush)
                    val lastSha = repo.getSettingValue(KEY_LAST_SHA256)

                    withDriveToken(_status.value.accountName) { token ->
                        var hierarchy = resolveOrRecoverHierarchy(folderId, token)
                        val uploadedFile: DriveBackupFile
                        val uploadedFolderRole: DriveFolderRole

                        if (isAuto) {
                            val persistedSyncId = repo.getSettingValue(KEY_SYNC_FILE_ID)?.takeIf { it.isNotBlank() }
                            var targetSyncId: String? = persistedSyncId
                            val currentSha = computeSyncContentDigest(syncMeta)

                            if (targetSyncId != null && currentSha == lastSha) {
                                // Already uploaded identical collection digest; skip redundant upload/API calls.
                                val existingBackups = _status.value.availableBackups
                                return@withDriveToken SyncUploadResult(
                                    syncMeta = syncMeta,
                                    files = existingBackups,
                                    uploadedFileId = targetSyncId,
                                    skippedUnchanged = true
                                )
                            }

                            val syncListBefore = runCatching {
                                apiClient.listBackupFiles(hierarchy.syncFolder.id, token, DriveFolderRole.SYNC)
                            }.getOrElse { err ->
                                if (err is DriveApiException.NotFound) {
                                    hierarchy = resolveOrRecoverHierarchy(folderId, token, forceRefresh = true)
                                    apiClient.listBackupFiles(hierarchy.syncFolder.id, token, DriveFolderRole.SYNC)
                                } else throw err
                            }
                            if (targetSyncId == null) {
                                val syncCandidates = selectSyncFiles(syncListBefore)
                                targetSyncId = syncCandidates.firstOrNull { it.name.equals(ROLLING_SYNC_FILENAME, ignoreCase = true) }?.id
                                    ?: syncCandidates.firstOrNull { isAutoSyncFilename(it.name) }?.id
                                    ?: syncCandidates.firstOrNull()?.id
                            }

                            // Stage upload to a temporary hidden file in RUSH/Sync so any interruption
                            // never leaves the live rush_sync_latest.rush file corrupted.
                            val stagingName = ".rush_sync_staging_${System.currentTimeMillis()}.tmp"
                            val stagedUpload = try {
                                apiClient.uploadOrUpdateFile(
                                    folderId = hierarchy.syncFolder.id,
                                    existingFileId = null,
                                    fileName = stagingName,
                                    localFile = tempRush,
                                    accessToken = token
                                )
                            } catch (_: DriveApiException.NotFound) {
                                hierarchy = resolveOrRecoverHierarchy(folderId, token, forceRefresh = true)
                                apiClient.uploadOrUpdateFile(
                                    folderId = hierarchy.syncFolder.id,
                                    existingFileId = null,
                                    fileName = stagingName,
                                    localFile = tempRush,
                                    accessToken = token
                                )
                            }

                            val md5Matches = stagedUpload.md5Checksum.isNullOrBlank() ||
                                stagedUpload.md5Checksum.equals(localMd5, ignoreCase = true)
                            if (stagedUpload.id.isBlank() || stagedUpload.isTrashed || stagedUpload.sizeBytes != localLength || !md5Matches) {
                                if (stagedUpload.id.isNotBlank()) {
                                    runCatching { apiClient.deleteOrTrashFile(stagedUpload.id, token) }
                                }
                                error(".rush sync staging verification failed (size or checksum mismatch).")
                            }

                            val promotedRush = try {
                                apiClient.renameFile(stagedUpload.id, ROLLING_SYNC_FILENAME, token)
                            } catch (renameErr: Exception) {
                                runCatching { apiClient.deleteOrTrashFile(stagedUpload.id, token) }
                                throw renameErr
                            }
                            require(promotedRush.id.isNotBlank() && promotedRush.sizeBytes == localLength) {
                                ".rush sync promotion verification failed."
                            }

                            repo.setSetting(KEY_SYNC_FILE_ID, promotedRush.id)
                            repo.setSetting(KEY_SYNC_META_FILE_ID, "")

                            // Publish cross-platform sync_state.json alongside the rolling snapshot.
                            runCatching {
                                val nowTs = System.currentTimeMillis()
                                val localRev = (repo.getSettingValue(KEY_SYNC_REVISION)?.toLongOrNull() ?: 0L) + 1L
                                val payload = repo.buildLocalApkjPayload()
                                val manifest = CrossPlatformSyncEngine.buildManifest(
                                    payload = payload,
                                    deviceId = getOrCreateDeviceId(),
                                    deviceName = android.os.Build.MODEL ?: "Android Phone",
                                    platform = SyncDevicePlatform.ANDROID,
                                    revision = localRev,
                                    parentRevision = null,
                                    nowMs = nowTs
                                )
                                val stateFile = File(tempRush.parentFile ?: cacheDir, SyncManifest.SYNC_STATE_FILENAME)
                                stateFile.writeText(CrossPlatformSyncEngine.encodeManifest(manifest), Charsets.UTF_8)
                                val existingStateId = repo.getSettingValue(KEY_SYNC_STATE_FILE_ID)?.takeIf { it.isNotBlank() }
                                    ?: apiClient.findFileIdByName(hierarchy.syncFolder.id, SyncManifest.SYNC_STATE_FILENAME, token)
                                val uploadedState = apiClient.uploadOrUpdateFile(
                                    folderId = hierarchy.syncFolder.id,
                                    existingFileId = existingStateId,
                                    fileName = SyncManifest.SYNC_STATE_FILENAME,
                                    localFile = stateFile,
                                    accessToken = token,
                                    mediaType = "application/json"
                                )
                                repo.setSetting(KEY_SYNC_STATE_FILE_ID, uploadedState.id)
                                repo.setSetting(KEY_SYNC_REVISION, localRev.toString())
                                repo.replaceSyncRecordBaseIndex(CrossPlatformSyncEngine.buildRecordIndex(payload), nowTs)
                                stateFile.delete()
                            }

                            // Remove superseded rolling sync files and any stale staging files inside RUSH/Sync only.
                            val oldSyncIdsToRemove = buildSet {
                                if (!targetSyncId.isNullOrBlank() && targetSyncId != promotedRush.id) {
                                    add(targetSyncId)
                                }
                                selectSyncFiles(syncListBefore).forEach { candidate ->
                                    if (candidate.id != promotedRush.id && isAutoSyncFilename(candidate.name)) {
                                        add(candidate.id)
                                    }
                                }
                            }
                            oldSyncIdsToRemove.forEach { oldId ->
                                runCatching { apiClient.deleteOrTrashFile(oldId, token) }
                            }
                            runCatching {
                                apiClient.listStagingFiles(hierarchy.syncFolder.id, token).forEach { staleId ->
                                    if (staleId != promotedRush.id) {
                                        runCatching { apiClient.deleteOrTrashFile(staleId, token) }
                                    }
                                }
                            }

                            uploadedFile = promotedRush.copy(folderRole = DriveFolderRole.SYNC)
                            uploadedFolderRole = DriveFolderRole.SYNC
                        } else {
                            // Manual backup: ALWAYS verify RUSH/Backups is active and create a new timestamped snapshot.
                            runCatching {
                                apiClient.verifyFolder(hierarchy.backupsFolder.id, token)
                            }.onFailure { err ->
                                if (err is DriveApiException.NotFound) {
                                    hierarchy = resolveOrRecoverHierarchy(folderId, token, forceRefresh = true)
                                } else {
                                    throw err
                                }
                            }
                            val existingBackupNames = try {
                                apiClient.listBackupFiles(hierarchy.backupsFolder.id, token, DriveFolderRole.BACKUPS)
                                    .map { it.name }
                                    .toSet()
                            } catch (_: DriveApiException.NotFound) {
                                hierarchy = resolveOrRecoverHierarchy(folderId, token, forceRefresh = true)
                                apiClient.listBackupFiles(hierarchy.backupsFolder.id, token, DriveFolderRole.BACKUPS)
                                    .map { it.name }
                                    .toSet()
                            }
                            val manualName = buildManualBackupFilename(System.currentTimeMillis(), existingBackupNames)

                            val initialBackupUpload = try {
                                apiClient.uploadOrUpdateFile(
                                    folderId = hierarchy.backupsFolder.id,
                                    existingFileId = null,
                                    fileName = manualName,
                                    localFile = tempRush,
                                    accessToken = token
                                )
                            } catch (_: DriveApiException.NotFound) {
                                hierarchy = resolveOrRecoverHierarchy(folderId, token, forceRefresh = true)
                                val retryNames = apiClient.listBackupFiles(hierarchy.backupsFolder.id, token, DriveFolderRole.BACKUPS)
                                    .map { it.name }
                                    .toSet()
                                apiClient.uploadOrUpdateFile(
                                    folderId = hierarchy.backupsFolder.id,
                                    existingFileId = null,
                                    fileName = buildManualBackupFilename(System.currentTimeMillis(), retryNames),
                                    localFile = tempRush,
                                    accessToken = token
                                )
                            }
                            val uploadedRush = if (initialBackupUpload.isTrashed) {
                                hierarchy = resolveOrRecoverHierarchy(folderId, token, forceRefresh = true)
                                val retryNames = apiClient.listBackupFiles(hierarchy.backupsFolder.id, token, DriveFolderRole.BACKUPS)
                                    .map { it.name }
                                    .toSet()
                                apiClient.uploadOrUpdateFile(
                                    folderId = hierarchy.backupsFolder.id,
                                    existingFileId = null,
                                    fileName = buildManualBackupFilename(System.currentTimeMillis(), retryNames),
                                    localFile = tempRush,
                                    accessToken = token
                                )
                            } else {
                                initialBackupUpload
                            }
                            require(uploadedRush.id.isNotBlank() && uploadedRush.sizeBytes == tempRush.length()) {
                                "Manual .rush backup upload verification failed."
                            }
                            uploadedFile = uploadedRush.copy(folderRole = DriveFolderRole.BACKUPS)
                            uploadedFolderRole = DriveFolderRole.BACKUPS
                        }

                        val targetListFolderId = if (uploadedFolderRole == DriveFolderRole.SYNC) {
                            hierarchy.syncFolder.id
                        } else {
                            hierarchy.backupsFolder.id
                        }
                        val targetVerifyList = apiClient.listBackupFiles(targetListFolderId, token, uploadedFolderRole)
                        require(targetVerifyList.any { it.id == uploadedFile.id }) {
                            "Remote verification failed: uploaded .rush file not visible in Drive folder."
                        }
                        val updatedList = mergeBackupListing(
                            syncFiles = if (uploadedFolderRole == DriveFolderRole.SYNC) targetVerifyList else emptyList(),
                            manualFiles = if (uploadedFolderRole == DriveFolderRole.BACKUPS) targetVerifyList else emptyList(),
                            legacyFiles = _status.value.availableBackups.filterNot {
                                it.id == uploadedFile.id || it.folderRole == uploadedFolderRole
                            }
                        )
                        SyncUploadResult(
                            syncMeta = syncMeta,
                            files = updatedList,
                            uploadedFileId = uploadedFile.id,
                            skippedUnchanged = false
                        )
                    }
                }

                tempRush.delete()

                outcome.onSuccess { result ->
                    val syncMeta = result.syncMeta
                    val files = result.files
                    val uploadedFileId = result.uploadedFileId
                    val skippedUnchanged = result.skippedUnchanged
                    val now = System.currentTimeMillis()
                    if (isAuto) {
                        if (!skippedUnchanged) {
                            repo.setSetting(KEY_LAST_SYNCED_AT, now.toString())
                            repo.setSetting(KEY_LAST_SHA256, computeSyncContentDigest(syncMeta))
                        }
                        repo.setSetting(KEY_PENDING_CHANGES, "false")
                        // Record our own uploaded sync file signature so this device never alerts on its own sync.
                        if (!skippedUnchanged) {
                            val sigs = loadSyncedSignatures().toMutableSet()
                            files.firstOrNull { it.id == uploadedFileId }?.let { uploadedRemote ->
                                sigs.removeAll { it.startsWith("${uploadedRemote.id}:") }
                                sigs.add(fileSignature(uploadedRemote))
                                saveSyncedSignatures(sigs)
                            }
                        }
                    } else {
                        repo.setSetting(KEY_LAST_BACKUP_AT, now.toString())
                    }
                    val remainingInfo = if (isAuto) null else _status.value.pendingRemoteChanges
                    val uploadedName = files.firstOrNull { it.id == uploadedFileId }?.name
                    if (!skippedUnchanged) {
                        val catsPart = if (syncMeta.categoryCount > 0) ", ${syncMeta.categoryCount} categor${if (syncMeta.categoryCount == 1) "y" else "ies"}" else ""
                        val notesPart = if (syncMeta.noteCount > 0) ", ${syncMeta.noteCount} note(s)" else ""
                        repo.logActivity(
                            type = ActivityType.BACKUP_SYNCED,
                            itemName = if (isAuto) "RUSH/Sync/$ROLLING_SYNC_FILENAME" else "RUSH/Backups/${uploadedName ?: "Manual Backup"}",
                            details = "${syncMeta.deckCount} deck(s), ${syncMeta.cardCount} card(s), ${syncMeta.historyCount} review(s)$catsPart$notesPart"
                        )
                    }
                    _status.update { cur ->
                        val backupTime = if (!isAuto) now else cur.lastSuccessfulBackupAt
                        val syncTime = if (isAuto && !skippedUnchanged) now else cur.lastSyncedAt
                        val stillPending = if (isAuto) false else cur.hasPendingChanges
                        cur.copy(
                            isSyncing = false,
                            hasPendingChanges = stillPending,
                            lastSyncedAt = syncTime,
                            lastSuccessfulBackupAt = backupTime,
                            lastSyncError = null,
                            availableBackups = files,
                            hasRemotePendingChanges = remainingInfo != null,
                            pendingRemoteChanges = remainingInfo,
                            syncState = if (isAuto) SyncState.SYNCED else computeSyncState(true, cur.isOnline, false, stillPending, null, syncTime),
                            statusText = if (remainingInfo != null) "Changes available on Google Drive" else computeStatusText(true, cur.isOnline, false, stillPending, null, syncTime)
                        )
                    }
                    if (!isAuto) _events.value = "Saved manual backup to RUSH/Backups/${uploadedName ?: ""}"
                }.onFailure { e ->
                    val errMsg = e.localizedMessage ?: "Google Drive sync failed"
                    _status.update { cur ->
                        cur.copy(
                            isSyncing = false,
                            lastSyncError = errMsg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    if (!isAuto) _events.value = "Backup failed: $errMsg"
                }
            }
        }
    }

    fun prepareRestoreFromDrive(file: DriveBackupFile) {
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _events.value = "Internet connection required to download backup from Google Drive."
                return@launch
            }
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isRestoring = true,
                        lastSyncError = null,
                        syncState = SyncState.SYNCING,
                        statusText = "Downloading & validating ${file.name}..."
                    )
                }
                val restoreDir = File(cacheDir, "gdrive_restore").apply { mkdirs() }
                val localApkg = File(restoreDir, file.name)
                val isLegacyApkg = file.name.endsWith(".apkg", ignoreCase = true)
                val localMeta = if (isLegacyApkg) {
                    file.companionMetaFileId?.let {
                        File(restoreDir, RushSyncMetadata.companionFilenameFor(file.name))
                    }
                } else null

                val outcome = runCatching {
                    withDriveToken(_status.value.accountName) { token ->
                        apiClient.downloadFile(file.id, localApkg, token)
                        if (isLegacyApkg && file.companionMetaFileId != null && localMeta != null) {
                            apiClient.downloadFile(file.companionMetaFileId, localMeta, token)
                        }
                    }
                    lastDownloadedRestoreFile = localApkg
                    lastDownloadedMetaFile = localMeta

                    val localSummary = repo.getLocalDataSummary()
                    val validated = repo.validateAndInspectApkgBackup(localApkg, localMeta)
                    val meta = validated.rushMetadata
                    val backupTimestampMs = meta?.exportedAt
                        ?: file.modifiedAtMs.takeIf { it > 0L }
                        ?: validated.inspection.collectionCreatedAtMs
                    val backupDecks = meta?.deckCount ?: validated.inspection.deckCount
                    val backupCards = meta?.cardCount ?: validated.inspection.cardCount
                    val backupReviews = meta?.historyCount ?: validated.inspection.reviewLogCount
                    val isOlder = localSummary.cardCount > 0 && localSummary.latestActivityAt > backupTimestampMs

                    if (localSummary.deckCount == 0 && localSummary.cardCount == 0) {
                        val restoredSummary = repo.restoreFromApkgSyncBackup(
                            apkgFile = localApkg,
                            rushMetadata = meta,
                            replaceExisting = true
                        )
                        null to listOf(backupDecks, backupCards, restoredSummary.historyEntriesRestored, restoredSummary.notesRestored)
                    } else {
                        RestoreConflictInfo(
                            driveFile = file,
                            validatedSyncMeta = meta,
                            apkgOnlyFallback = (meta == null),
                            localDeckCount = localSummary.deckCount,
                            localCardCount = localSummary.cardCount,
                            localReviewCount = localSummary.reviewCount,
                            localLatestActivityAt = localSummary.latestActivityAt,
                            backupDeckCount = backupDecks,
                            backupCardCount = backupCards,
                            backupReviewCount = backupReviews,
                            backupTimestampMs = backupTimestampMs,
                            isBackupOlderThanLocal = isOlder
                        ) to listOf(backupDecks, backupCards, backupReviews, meta?.noteCount ?: validated.inspection.noteCount)
                    }
                }

                outcome.onSuccess { (conflict, counts) ->
                    if (conflict != null) {
                        _status.update { cur ->
                            cur.copy(
                                isRestoring = false,
                                pendingRestoreConflict = conflict,
                                syncState = computeSyncState(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, null, cur.lastSyncedAt),
                                statusText = "Confirm restore"
                            )
                        }
                    } else {
                        localApkg.delete()
                        localMeta?.delete()
                        lastDownloadedRestoreFile = null
                        lastDownloadedMetaFile = null
                        val restoredNotesPart = if (counts.getOrElse(3) { 0 } > 0) ", ${counts[3]} note(s)" else ""
                        _events.value = "Restored ${counts[0]} deck(s), ${counts[1]} card(s), ${counts[2]} review(s)$restoredNotesPart"
                        _status.update { cur ->
                            cur.copy(
                                isRestoring = false,
                                pendingRestoreConflict = null,
                                hasPendingChanges = false,
                                syncState = SyncState.SYNCED,
                                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, false, null, cur.lastSyncedAt)
                            )
                        }
                    }
                }.onFailure { e ->
                    localApkg.delete()
                    localMeta?.delete()
                    lastDownloadedRestoreFile = null
                    lastDownloadedMetaFile = null
                    val msg = e.localizedMessage ?: "Backup validation or restore failed"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    _events.value = "Restore failed: $msg"
                }
            }
        }
    }

    fun confirmRestoreConflict(replaceExisting: Boolean) {
        val conflict = _status.value.pendingRestoreConflict ?: return
        val localApkg = lastDownloadedRestoreFile
        if (localApkg == null || !localApkg.exists()) {
            _events.value = "Downloaded backup file is no longer available. Please try restoring again."
            cancelRestoreConflict()
            return
        }
        scope.launch {
            syncMutex.withLock {
                _status.update {
                    it.copy(
                        isRestoring = true,
                        pendingRestoreConflict = null,
                        syncState = SyncState.SYNCING,
                        statusText = "Restoring backup..."
                    )
                }
                runCatching {
                    val summary = repo.restoreFromApkgSyncBackup(
                        apkgFile = localApkg,
                        rushMetadata = conflict.validatedSyncMeta,
                        replaceExisting = replaceExisting
                    )
                    val notesSuffix = if (summary.notesRestored > 0) ", ${summary.notesRestored} note(s)" else ""
                    "Restored ${summary.decksAdded} deck(s), ${summary.cardsAdded} card(s), ${summary.historyEntriesRestored} review(s)$notesSuffix"
                }.onSuccess { msg ->
                    val sigs = loadSyncedSignatures().toMutableSet()
                    sigs.removeAll { it.startsWith("${conflict.driveFile.id}:") }
                    sigs.add(fileSignature(conflict.driveFile))
                    saveSyncedSignatures(sigs)
                    lastDownloadedRestoreFile?.delete()
                    lastDownloadedMetaFile?.delete()
                    lastDownloadedRestoreFile = null
                    lastDownloadedMetaFile = null
                    _events.value = msg
                    _status.update { cur ->
                        val remaining = cur.pendingRemoteChanges?.pendingFiles
                            ?.filterNot { it.id == conflict.driveFile.id && it.modifiedAtMs == conflict.driveFile.modifiedAtMs }
                            .orEmpty()
                        val remainingInfo = if (remaining.isNotEmpty()) {
                            cur.pendingRemoteChanges?.copy(
                                pendingFiles = remaining,
                                summaryText = "${remaining.size} new/updated backup file(s)"
                            )
                        } else null
                        cur.copy(
                            isRestoring = false,
                            hasPendingChanges = false,
                            hasRemotePendingChanges = remainingInfo != null,
                            pendingRemoteChanges = remainingInfo,
                            lastSyncError = null,
                            syncState = SyncState.SYNCED,
                            statusText = if (remainingInfo != null) "Changes available on Google Drive" else computeStatusText(cur.isConnected, cur.isOnline, false, false, null, cur.lastSyncedAt)
                        )
                    }
                }.onFailure { e ->
                    val msg = e.localizedMessage ?: "Restore failed"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    _events.value = "Restore failed: $msg"
                }
            }
        }
    }

    fun cancelRestoreConflict() {
        lastDownloadedRestoreFile?.delete()
        lastDownloadedMetaFile?.delete()
        lastDownloadedRestoreFile = null
        lastDownloadedMetaFile = null
        _status.update { cur ->
            cur.copy(
                pendingRestoreConflict = null,
                syncState = computeSyncState(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
            )
        }
    }

    fun resolveSyncConflict(choice: SyncResolutionChoice) {
        val data = pendingConflictData ?: return
        val folderId = _status.value.folderId ?: _status.value.rootFolderId ?: return
        scope.launch {
            syncMutex.withLock {
                val nowTs = System.currentTimeMillis()
                val workDir = File(cacheDir, "gdrive_conflict_resolve").apply { mkdirs() }
                try {
                    _status.update {
                        it.copy(
                            isRestoring = true,
                            pendingSyncConflict = null,
                            syncState = SyncState.SYNCING,
                            statusText = "Saving safety backup before applying choice..."
                        )
                    }

                    // Always preserve a recoverable backup before applying any potentially destructive choice.
                    val safetyFile = File(workDir, buildManualBackupFilename(nowTs))
                    repo.exportAllToRush(safetyFile)
                    runCatching {
                        withDriveToken(_status.value.accountName) { token ->
                            val hierarchy = resolveOrRecoverHierarchy(folderId, token)
                            apiClient.uploadOrUpdateFile(
                                folderId = hierarchy.backupsFolder.id,
                                existingFileId = null,
                                fileName = safetyFile.name,
                                localFile = safetyFile,
                                accessToken = token,
                                mediaType = "application/octet-stream"
                            )
                        }
                    }

                    val result = CrossPlatformSyncEngine.executeResolution(
                        plan = data.plan,
                        choice = choice,
                        localPayload = data.localPayload,
                        remotePayload = data.remotePayload,
                        baseIndex = data.baseIndex
                    )
                    repo.applyCrossPlatformMergedPayload(result.payload, result.newBaseIndex, nowTs)

                    val nextRevision = maxOf(data.plan.localMeta.revision, data.plan.remoteMeta.revision) + 1L
                    if (result.requiresUploadToRemote) {
                        publishSyncStateAndSnapshot(
                            folderId = folderId,
                            payload = result.payload,
                            revision = nextRevision,
                            parentRevision = data.remoteManifest?.revision,
                            nowTs = nowTs,
                            workDir = workDir
                        )
                    } else {
                        repo.setSetting(KEY_SYNC_REVISION, data.plan.remoteMeta.revision.toString())
                    }

                    val sigs = loadSyncedSignatures().toMutableSet()
                    sigs.removeAll { it.startsWith("${data.driveFile.id}:") }
                    sigs.add(fileSignature(data.driveFile))
                    saveSyncedSignatures(sigs)
                    repo.setSetting(KEY_LAST_SYNCED_AT, nowTs.toString())
                    pendingConflictData = null

                    val label = when (choice) {
                        SyncResolutionChoice.USE_REMOTE -> "Updated with ${data.plan.remoteMeta.platform.shortLabel} version"
                        SyncResolutionChoice.KEEP_LOCAL -> "Kept this device's version & synced to Drive"
                        SyncResolutionChoice.MERGE_NON_CONFLICTING -> "Merged non-conflicting changes & synced"
                    }
                    _events.value = "$label (safety backup saved in RUSH/Backups)."
                    _status.update { cur ->
                        cur.copy(
                            isRestoring = false,
                            hasPendingChanges = false,
                            hasRemotePendingChanges = false,
                            pendingRemoteChanges = null,
                            lastSyncedAt = nowTs,
                            lastSyncError = null,
                            syncState = SyncState.SYNCED,
                            statusText = computeStatusText(cur.isConnected, cur.isOnline, false, false, null, nowTs)
                        )
                    }
                } catch (e: Exception) {
                    val msg = e.localizedMessage ?: "Failed to resolve conflict"
                    _status.update {
                        it.copy(
                            isRestoring = false,
                            lastSyncError = msg,
                            syncState = SyncState.ERROR,
                            statusText = "Synchronization failed"
                        )
                    }
                    _events.value = "Conflict resolution failed: $msg"
                } finally {
                    workDir.deleteRecursively()
                }
            }
        }
    }

    fun dismissSyncConflict() {
        pendingConflictData = null
        _status.update { cur ->
            cur.copy(
                pendingSyncConflict = null,
                syncState = computeSyncState(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                statusText = computeStatusText(cur.isConnected, cur.isOnline, false, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
            )
        }
    }

    private suspend fun getOrCreateDeviceId(): String {
        val existing = repo.getSettingValue(KEY_DEVICE_ID)
        if (!existing.isNullOrBlank()) return existing
        val created = "android_${UUID.randomUUID()}"
        repo.setSetting(KEY_DEVICE_ID, created)
        return created
    }

    private suspend fun tryDownloadRemoteSyncManifest(
        folderId: String,
        tokenFromCache: String?,
        mergeDir: File
    ): SyncManifest? {
        return runCatching {
            val stateFile = File(mergeDir, SyncManifest.SYNC_STATE_FILENAME)
            val downloaded = if (tokenFromCache != null) {
                val hierarchy = resolveOrRecoverHierarchy(folderId, tokenFromCache)
                val stateFileId = apiClient.findFileIdByName(
                    hierarchy.syncFolder.id,
                    SyncManifest.SYNC_STATE_FILENAME,
                    tokenFromCache
                ) ?: return@runCatching null
                apiClient.downloadFile(stateFileId, stateFile, tokenFromCache)
            } else {
                withDriveToken(_status.value.accountName) { token ->
                    val hierarchy = resolveOrRecoverHierarchy(folderId, token)
                    val stateFileId = apiClient.findFileIdByName(
                        hierarchy.syncFolder.id,
                        SyncManifest.SYNC_STATE_FILENAME,
                        token
                    ) ?: return@withDriveToken null
                    apiClient.downloadFile(stateFileId, stateFile, token)
                }
            } ?: return@runCatching null
            val raw = downloaded.readText(Charsets.UTF_8)
            downloaded.delete()
            CrossPlatformSyncEngine.decodeManifest(raw)
        }.getOrNull()
    }

    private suspend fun publishSyncStateAndSnapshot(
        folderId: String,
        payload: ApkjPayload,
        revision: Long,
        parentRevision: Long?,
        nowTs: Long,
        workDir: File
    ) {
        val deviceId = getOrCreateDeviceId()
        val manifest = CrossPlatformSyncEngine.buildManifest(
            payload = payload,
            deviceId = deviceId,
            deviceName = android.os.Build.MODEL ?: "Android Phone",
            platform = SyncDevicePlatform.ANDROID,
            revision = revision,
            parentRevision = parentRevision,
            nowMs = nowTs
        )
        val rushFile = File(workDir, ROLLING_SYNC_FILENAME)
        repo.exportAllToRush(rushFile)
        val stateFile = File(workDir, SyncManifest.SYNC_STATE_FILENAME)
        stateFile.writeText(CrossPlatformSyncEngine.encodeManifest(manifest), Charsets.UTF_8)

        withDriveToken(_status.value.accountName) { token ->
            val hierarchy = resolveOrRecoverHierarchy(folderId, token)
            val existingSyncId = repo.getSettingValue(KEY_SYNC_FILE_ID)?.takeIf { it.isNotBlank() }
                ?: apiClient.findFileIdByName(hierarchy.syncFolder.id, ROLLING_SYNC_FILENAME, token)
            val uploadedRush = apiClient.uploadOrUpdateFile(
                folderId = hierarchy.syncFolder.id,
                existingFileId = existingSyncId,
                fileName = ROLLING_SYNC_FILENAME,
                localFile = rushFile,
                accessToken = token,
                mediaType = "application/octet-stream"
            )
            repo.setSetting(KEY_SYNC_FILE_ID, uploadedRush.id)
            val existingStateId = repo.getSettingValue(KEY_SYNC_STATE_FILE_ID)?.takeIf { it.isNotBlank() }
                ?: apiClient.findFileIdByName(hierarchy.syncFolder.id, SyncManifest.SYNC_STATE_FILENAME, token)
            val uploadedState = apiClient.uploadOrUpdateFile(
                folderId = hierarchy.syncFolder.id,
                existingFileId = existingStateId,
                fileName = SyncManifest.SYNC_STATE_FILENAME,
                localFile = stateFile,
                accessToken = token,
                mediaType = "application/json"
            )
            repo.setSetting(KEY_SYNC_STATE_FILE_ID, uploadedState.id)
        }
        repo.setSetting(KEY_SYNC_REVISION, revision.toString())
        rushFile.delete()
        stateFile.delete()
    }

    private suspend fun <T> withDriveToken(accountName: String?, block: suspend (String) -> T): T {
        val res = authHelper.acquireToken(accountName)
        val token = when (res) {
            is TokenResult.Success -> res.token
            is TokenResult.NeedsUserConsent -> {
                _status.update { it.copy(pendingConsentIntent = res.intent) }
                throw DriveApiException.Unauthorized("Please grant Google Drive permission.")
            }
            is TokenResult.Error -> {
                _status.update {
                    it.copy(
                        needsAccountSelection = res.needsAccountSelection,
                        needsApiConsoleSetup = res.isUnregisteredApiConsole,
                        appPackageName = authHelper.getPackageName(),
                        appSha1 = authHelper.getSigningSha1()
                    )
                }
                throw DriveApiException.Unauthorized(res.message)
            }
        }

        return try {
            block(token)
        } catch (unauth: DriveApiException.Unauthorized) {
            authHelper.invalidateToken(token)
            val retryRes = authHelper.acquireToken(accountName)
            if (retryRes is TokenResult.Success) {
                block(retryRes.token)
            } else {
                throw unauth
            }
        }
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _status.update { cur ->
                        cur.copy(
                            isOnline = true,
                            syncState = computeSyncState(cur.isConnected, true, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                            statusText = computeStatusText(cur.isConnected, true, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                        )
                    }
                    val st = _status.value
                    if (st.isConnected) {
                        checkForRemoteChanges(force = false, autoUploadIfClean = st.autoSyncEnabled && st.hasPendingChanges)
                    }
                }

                override fun onLost(network: Network) {
                    val stillOnline = checkCurrentlyOnline()
                    _status.update { cur ->
                        cur.copy(
                            isOnline = stillOnline,
                            syncState = computeSyncState(cur.isConnected, stillOnline, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt),
                            statusText = computeStatusText(cur.isConnected, stillOnline, cur.isSyncing, cur.hasPendingChanges, cur.lastSyncError, cur.lastSyncedAt)
                        )
                    }
                }
            })
        }
    }

    fun massImportApkgFiles(
        files: List<DriveBackupFile>,
        includeProgress: Boolean = true
    ) {
        if (files.isEmpty()) {
            _events.value = "Select at least one .apkg file to import."
            return
        }
        scope.launch {
            if (!checkCurrentlyOnline()) {
                _events.value = "Internet connection required to import files from Google Drive."
                return@launch
            }
            syncMutex.withLock {
                val importDir = File(cacheDir, "gdrive_mass_import").apply { mkdirs() }
                var totalDecks = 0
                var totalCards = 0
                var totalReviews = 0
                var totalNotes = 0
                var filesImported = 0
                val failedFiles = mutableListOf<String>()

                try {
                    files.forEachIndexed { index, file ->
                        _status.update {
                            it.copy(
                                isRestoring = true,
                                lastSyncError = null,
                                syncState = SyncState.SYNCING,
                                statusText = "Importing ${index + 1}/${files.size}: ${file.name}..."
                            )
                        }
                        val localApkg = File(importDir, "import_${index}_${file.name}")
                        try {
                            withDriveToken(_status.value.accountName) { token ->
                                apiClient.downloadFile(file.id, localApkg, token)
                            }
                            val summary = java.io.BufferedInputStream(
                                java.io.FileInputStream(localApkg),
                                65_536
                            ).use { bis ->
                                repo.importPackage(bis, includeProgress = includeProgress)
                            }
                            totalDecks += summary.decksAdded
                            totalCards += summary.cardsAdded
                            totalReviews += summary.reviewsImported
                            totalNotes += summary.notesImported
                            filesImported++
                        } catch (e: Exception) {
                            failedFiles.add("${file.name}: ${e.localizedMessage ?: "failed"}")
                        } finally {
                            localApkg.delete()
                        }
                    }
                } finally {
                    importDir.deleteRecursively()
                }

                if (filesImported > 0) {
                    repo.setSetting(KEY_PENDING_CHANGES, "true")
                }

                val hasErrors = failedFiles.isNotEmpty()
                val errSummary = if (hasErrors) failedFiles.joinToString("; ") else null
                _status.update { cur ->
                    val nextPending = cur.hasPendingChanges || filesImported > 0
                    cur.copy(
                        isRestoring = false,
                        hasPendingChanges = nextPending,
                        lastSyncError = if (filesImported == 0) errSummary else null,
                        syncState = computeSyncState(
                            cur.isConnected,
                            cur.isOnline,
                            false,
                            nextPending,
                            if (filesImported == 0) errSummary else null,
                            cur.lastSyncedAt
                        ),
                        statusText = computeStatusText(
                            cur.isConnected,
                            cur.isOnline,
                            false,
                            nextPending,
                            if (filesImported == 0) errSummary else null,
                            cur.lastSyncedAt
                        )
                    )
                }

                val notesSummary = if (totalNotes > 0) ", $totalNotes note(s)" else ""
                _events.value = if (hasErrors) {
                    "Imported $filesImported/${files.size} file(s) ($totalDecks decks, $totalCards cards$notesSummary). Failed: ${failedFiles.first()}"
                } else {
                    "Mass import complete: $totalDecks deck(s), $totalCards card(s), $totalReviews review(s)$notesSummary from $filesImported file(s)"
                }

                if (filesImported > 0 && _status.value.autoSyncEnabled && _status.value.isConnected && _status.value.isOnline) {
                    notifyDataChanged()
                }
            }
        }
    }

    private suspend fun resolveOrRecoverHierarchy(
        baseFolderId: String?,
        token: String,
        forceRefresh: Boolean = false
    ): DriveFolderHierarchy {
        val cur = _status.value
        val persistedRoot = cur.rootFolderId ?: repo.getSettingValue(KEY_ROOT_FOLDER_ID)?.takeIf { it.isNotBlank() }
        val persistedSync = cur.syncFolderId ?: repo.getSettingValue(KEY_SYNC_FOLDER_ID)?.takeIf { it.isNotBlank() }
        val persistedBackups = cur.backupsFolderId ?: repo.getSettingValue(KEY_BACKUPS_FOLDER_ID)?.takeIf { it.isNotBlank() }

        if (!forceRefresh && !persistedRoot.isNullOrBlank() && !persistedSync.isNullOrBlank() && !persistedBackups.isNullOrBlank()) {
            if (hierarchyVerifiedThisSession) {
                return DriveFolderHierarchy(
                    rootFolder = DriveFolderInfo(persistedRoot, RUSH_ROOT_FOLDER_NAME, true),
                    syncFolder = DriveFolderInfo(persistedSync, RUSH_SYNC_FOLDER_NAME, true),
                    backupsFolder = DriveFolderInfo(persistedBackups, RUSH_BACKUPS_FOLDER_NAME, true)
                )
            }
            val verified = runCatching {
                val rootInfo = apiClient.verifyFolder(persistedRoot, token)
                val syncInfo = apiClient.verifyFolder(persistedSync, token)
                val backupsInfo = apiClient.verifyFolder(persistedBackups, token)
                DriveFolderHierarchy(rootInfo, syncInfo, backupsInfo)
            }.getOrNull()
            if (verified != null) {
                hierarchyVerifiedThisSession = true
                return verified
            }
        }

        val hierarchy = apiClient.ensureRushFolderHierarchy(baseFolderId, token)
        if (hierarchy.syncFolder.id != persistedSync) {
            repo.setSetting(KEY_SYNC_FILE_ID, "")
        }
        repo.setSetting(KEY_ROOT_FOLDER_ID, hierarchy.rootFolder.id)
        repo.setSetting(KEY_SYNC_FOLDER_ID, hierarchy.syncFolder.id)
        repo.setSetting(KEY_BACKUPS_FOLDER_ID, hierarchy.backupsFolder.id)
        hierarchyVerifiedThisSession = true
        _status.update {
            it.copy(
                rootFolderId = hierarchy.rootFolder.id,
                syncFolderId = hierarchy.syncFolder.id,
                backupsFolderId = hierarchy.backupsFolder.id
            )
        }
        return hierarchy
    }

    private suspend fun listSyncFilesWithRecovery(
        hierarchy: DriveFolderHierarchy,
        legacyBaseFolderId: String?,
        token: String,
        knownSyncFileId: String?
    ): List<DriveBackupFile> {
        val syncFolderFiles = try {
            apiClient.listBackupFiles(hierarchy.syncFolder.id, token, DriveFolderRole.SYNC)
        } catch (_: DriveApiException.NotFound) {
            val recovered = resolveOrRecoverHierarchy(legacyBaseFolderId, token, forceRefresh = true)
            apiClient.listBackupFiles(recovered.syncFolder.id, token, DriveFolderRole.SYNC)
        }
        val filteredSync = selectSyncFiles(syncFolderFiles, knownSyncFileId)
        if (filteredSync.isNotEmpty()) return filteredSync

        // Backward compatibility: if RUSH/Sync has no sync file yet, check legacy root folder for auto-sync file ONLY.
        val legacyId = legacyBaseFolderId?.takeIf {
            it.isNotBlank() && it != hierarchy.syncFolder.id && it != hierarchy.backupsFolder.id
        } ?: return emptyList()
        val legacyFiles = runCatching {
            apiClient.listBackupFiles(legacyId, token, DriveFolderRole.LEGACY)
        }.getOrDefault(emptyList())
        return selectSyncFiles(legacyFiles, knownSyncFileId)
    }

    private suspend fun listAllAvailableBackups(
        legacyBaseFolderId: String?,
        hierarchy: DriveFolderHierarchy,
        token: String
    ): List<DriveBackupFile> {
        val activeHierarchy = try {
            val syncFiles = apiClient.listBackupFiles(hierarchy.syncFolder.id, token, DriveFolderRole.SYNC)
            Triple(hierarchy, syncFiles, true)
        } catch (_: DriveApiException.NotFound) {
            val recovered = resolveOrRecoverHierarchy(legacyBaseFolderId, token, forceRefresh = true)
            val syncFiles = apiClient.listBackupFiles(recovered.syncFolder.id, token, DriveFolderRole.SYNC)
            Triple(recovered, syncFiles, true)
        }
        var resolved = activeHierarchy.first
        val syncFiles = activeHierarchy.second
        val backupFiles = try {
            apiClient.listBackupFiles(resolved.backupsFolder.id, token, DriveFolderRole.BACKUPS)
        } catch (_: DriveApiException.NotFound) {
            resolved = resolveOrRecoverHierarchy(legacyBaseFolderId, token, forceRefresh = true)
            runCatching {
                apiClient.listBackupFiles(resolved.backupsFolder.id, token, DriveFolderRole.BACKUPS)
            }.getOrDefault(emptyList())
        }

        val legacyIds = listOfNotNull(legacyBaseFolderId, resolved.rootFolder.id)
            .distinct()
            .filter { it.isNotBlank() && it != resolved.syncFolder.id && it != resolved.backupsFolder.id }
        val legacyFiles = legacyIds.flatMap { id ->
            runCatching {
                apiClient.listBackupFiles(id, token, DriveFolderRole.LEGACY)
            }.getOrDefault(emptyList())
        }
        return mergeBackupListing(syncFiles, backupFiles, legacyFiles)
    }

    private fun fileSignature(file: DriveBackupFile): String =
        "${file.id}:${file.modifiedAtMs}:${file.md5Checksum.orEmpty()}"

    private suspend fun loadSyncedSignatures(): Set<String> {
        val raw = repo.getSettingValue(KEY_SYNCED_REMOTE_SIGNATURES).orEmpty()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private suspend fun saveSyncedSignatures(signatures: Collection<String>) {
        val trimmed = signatures.toList().takeLast(MAX_TRACKED_SIGNATURES)
        repo.setSetting(KEY_SYNCED_REMOTE_SIGNATURES, trimmed.joinToString(","))
    }

    private suspend fun fetchCompanionMetaPreview(file: DriveBackupFile): RushSyncMetadata? {
        val metaId = file.companionMetaFileId ?: return null
        val tempMeta = File(cacheDir, "gdrive_meta_preview_${System.currentTimeMillis()}.json")
        return try {
            withDriveToken(_status.value.accountName) { token ->
                apiClient.downloadFile(metaId, tempMeta, token)
            }
            RushSyncMetadata.decode(tempMeta.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        } finally {
            tempMeta.delete()
        }
    }

    private fun checkCurrentlyOnline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    private fun computeSyncState(
        isConnected: Boolean,
        isOnline: Boolean,
        isSyncing: Boolean,
        hasPending: Boolean,
        lastError: String?,
        lastSyncedAt: Long?
    ): SyncState {
        return when {
            isSyncing -> SyncState.SYNCING
            lastError != null && isConnected -> SyncState.ERROR
            !isConnected -> SyncState.SAVED
            hasPending -> SyncState.PENDING
            lastSyncedAt != null -> SyncState.SYNCED
            else -> SyncState.SAVED
        }
    }

    private fun computeStatusText(
        isConnected: Boolean,
        isOnline: Boolean,
        isSyncing: Boolean,
        hasPending: Boolean,
        lastError: String?,
        lastSyncedAt: Long?
    ): String {
        return when {
            !isConnected -> "Saved locally"
            isSyncing -> "Syncing..."
            !isOnline && hasPending -> "Waiting to sync (offline)"
            !isOnline -> "Offline"
            lastError != null -> "Synchronization failed"
            hasPending -> "Waiting to sync"
            lastSyncedAt != null -> "Successfully synced"
            else -> "Connected (no backup yet)"
        }
    }
}
