package com.rush.flashcards.domain

import com.rush.flashcards.data.backup.ApkjPayload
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
import com.rush.flashcards.domain.util.RushJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.security.MessageDigest

@Serializable
enum class SyncDevicePlatform(val displayName: String, val shortLabel: String) {
    ANDROID("Android Phone", "Phone"),
    WINDOWS("Windows Desktop", "Desktop"),
    UNKNOWN("Another Device", "Other Device")
}

@Serializable
enum class SyncEntityType {
    CATEGORY,
    DECK,
    CARD,
    CARD_IMAGE,
    REVIEW_HISTORY,
    DECK_NOTE,
    CRAM_SESSION,
    CRAM_QUESTION_STATE,
    DIAGNOSTIC_ASSESSMENT,
    DIAGNOSTIC_QUESTION_RESULT,
    ACTIVITY_LOG,
    FSRS_PARAMETER_SET,
    SETTING
}

@Serializable
data class SyncRecordIndexEntry(
    val entityType: SyncEntityType,
    val entityId: String,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    val contentHash: String = ""
) {
    val key: String get() = "${entityType.name}:$entityId"
}

@Serializable
data class SyncDeviceMeta(
    val deviceId: String,
    val deviceName: String,
    val platform: SyncDevicePlatform,
    val lastModifiedAt: Long = 0L,
    val revision: Long = 0L,
    val parentRevision: Long? = null
)

@Serializable
data class SyncManifest(
    val format: String = FORMAT_ID,
    val formatVersion: Int = CURRENT_VERSION,
    val revision: Long = 0L,
    val parentRevision: Long? = null,
    val deviceId: String = "",
    val deviceName: String = "",
    val platform: SyncDevicePlatform = SyncDevicePlatform.UNKNOWN,
    val syncedAt: Long = 0L,
    val deckCount: Int = 0,
    val cardCount: Int = 0,
    val reviewCount: Int = 0,
    val noteCount: Int = 0,
    val snapshotSha256: String = "",
    val mediaSha256s: List<String> = emptyList(),
    val records: List<SyncRecordIndexEntry> = emptyList()
) {
    companion object {
        const val FORMAT_ID = "RUSH_CROSS_PLATFORM_SYNC"
        const val CURRENT_VERSION = 1
        const val SYNC_STATE_FILENAME = "sync_state.json"
        const val DELTAS_FOLDER_NAME = "deltas"
        const val MEDIA_FOLDER_NAME = "media"
    }
}

/**
 * Compact incremental delta capturing only records changed since [fromRevision].
 * Media bytes live separately under `RUSH/Sync/media/<sha256>` so unchanged files are never re-uploaded.
 */
@Serializable
data class SyncDelta(
    val deltaId: String,
    val fromRevision: Long,
    val toRevision: Long,
    val deviceId: String,
    val platform: SyncDevicePlatform,
    val createdAt: Long,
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
    val fsrsParameterSets: List<FsrsParameterSetEntity> = emptyList(),
    val uploadedMediaSha256s: List<String> = emptyList()
) {
    fun isEmpty(): Boolean =
        categories.isEmpty() &&
            decks.isEmpty() &&
            cards.isEmpty() &&
            cardImages.isEmpty() &&
            reviewHistory.isEmpty() &&
            settings.isEmpty() &&
            diagnosticAssessments.isEmpty() &&
            diagnosticQuestionResults.isEmpty() &&
            deckNotes.isEmpty() &&
            cramSessions.isEmpty() &&
            cramQuestionStates.isEmpty() &&
            activityLogs.isEmpty() &&
            fsrsParameterSets.isEmpty() &&
            uploadedMediaSha256s.isEmpty()
}

@Serializable
enum class SyncConflictKind {
    EDIT_EDIT,
    EDIT_DELETE,
    DELETE_EDIT,
    DIVERGENT_NO_BASE
}

@Serializable
data class SyncConflictItem(
    val entityType: SyncEntityType,
    val entityId: String,
    val displayLabel: String,
    val kind: SyncConflictKind,
    val localUpdatedAt: Long = 0L,
    val remoteUpdatedAt: Long = 0L
)

enum class SyncResolutionChoice {
    USE_REMOTE,
    KEEP_LOCAL,
    MERGE_NON_CONFLICTING
}

enum class SyncAction {
    NO_OP,
    PUSH_LOCAL,
    PULL_REMOTE,
    AUTO_MERGE,
    CONFLICT
}

data class SyncPlan(
    val action: SyncAction,
    val mergedPayload: ApkjPayload? = null,
    val conflicts: List<SyncConflictItem> = emptyList(),
    val nonConflictingLocalChanges: Int = 0,
    val nonConflictingRemoteChanges: Int = 0,
    val localDeckCount: Int = 0,
    val localCardCount: Int = 0,
    val localReviewCount: Int = 0,
    val remoteDeckCount: Int = 0,
    val remoteCardCount: Int = 0,
    val remoteReviewCount: Int = 0,
    val localMeta: SyncDeviceMeta,
    val remoteMeta: SyncDeviceMeta,
    val isRemoteNewer: Boolean,
    val summary: String
)

data class SyncMergeResult(
    val payload: ApkjPayload,
    val newBaseIndex: List<SyncRecordIndexEntry>,
    val appliedChoice: SyncResolutionChoice?,
    val conflictsResolved: Int,
    val requiresUploadToRemote: Boolean,
    val shouldSavePreReplaceBackup: Boolean
)

/**
 * Pure-Kotlin three-way merge, incremental delta, media deduplication, and conflict detection
 * engine shared identically between RUSH Android and RUSH Windows Desktop.
 *
 * Zero Android imports — fully unit-testable on JVM.
 */
object CrossPlatformSyncEngine {
    private val json = RushJson.coerced

    private val LOCAL_ONLY_SETTING_PREFIXES = listOf(
        "gdrive_",
        "rush_device_",
        "window_",
        "desktop_",
        "sync_local_"
    )

    private val LOCAL_ONLY_SETTING_KEYS = setOf(
        "completed_guides_csv",
        "sync_last_revision",
        "sync_last_manifest_sha256"
    )

    fun isSyncableSettingKey(key: String): Boolean {
        if (key in LOCAL_ONLY_SETTING_KEYS) return false
        return LOCAL_ONLY_SETTING_PREFIXES.none { key.startsWith(it) }
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encodeManifest(manifest: SyncManifest): String = json.encodeToString(manifest)
    fun decodeManifest(raw: String): SyncManifest? = runCatching { json.decodeFromString<SyncManifest>(raw) }.getOrNull()

    fun encodeDelta(delta: SyncDelta): String = json.encodeToString(delta)
    fun decodeDelta(raw: String): SyncDelta? = runCatching { json.decodeFromString<SyncDelta>(raw) }.getOrNull()

    /**
     * Returns only media blob SHA-256 hashes not yet known locally so unchanged attachments
     * are never re-downloaded or re-uploaded.
     */
    fun missingMediaHashes(localKnown: Set<String>, remoteNeeded: Collection<String>): List<String> =
        remoteNeeded.map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it !in localKnown }
            .distinct()
            .sorted()

    fun sanitizePayloadForSync(payload: ApkjPayload): ApkjPayload = payload.copy(
        settings = payload.settings.filter { isSyncableSettingKey(it.key) }
    )

    fun latestMutationTimestamp(payload: ApkjPayload): Long {
        var maxTs = 0L
        payload.categories.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.deletedAt ?: 0L) }
        payload.decks.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.deletedAt ?: 0L, it.lastStudiedAt ?: 0L) }
        payload.cards.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.deletedAt ?: 0L, it.lastReviewedAt ?: 0L) }
        payload.cardImages.forEach { maxTs = maxOf(maxTs, it.createdAt) }
        payload.reviewHistory.forEach { maxTs = maxOf(maxTs, it.reviewedAt, it.deletedAt ?: 0L) }
        payload.deckNotes.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.deletedAt ?: 0L) }
        payload.cramSessions.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.completedAt ?: 0L) }
        payload.cramQuestionStates.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.evaluatedAt ?: 0L) }
        payload.diagnosticAssessments.forEach { maxTs = maxOf(maxTs, it.updatedAt, it.completedAt ?: 0L) }
        payload.fsrsParameterSets.forEach { maxTs = maxOf(maxTs, it.activatedAt ?: 0L, it.createdAt) }
        return maxTs
    }

    fun buildRecordIndex(payload: ApkjPayload): List<SyncRecordIndexEntry> {
        val clean = sanitizePayloadForSync(payload)
        val out = ArrayList<SyncRecordIndexEntry>(
            clean.categories.size + clean.decks.size + clean.cards.size +
                clean.cardImages.size + clean.reviewHistory.size + clean.deckNotes.size +
                clean.cramSessions.size + clean.cramQuestionStates.size +
                clean.diagnosticAssessments.size + clean.diagnosticQuestionResults.size +
                clean.activityLogs.size + clean.fsrsParameterSets.size + clean.settings.size
        )
        clean.categories.forEach { out += entry(SyncEntityType.CATEGORY, it.id, it.updatedAt, it.deletedAt, hash(it)) }
        clean.decks.forEach { out += entry(SyncEntityType.DECK, it.id, it.updatedAt, it.deletedAt, hash(it)) }
        clean.cards.forEach { out += entry(SyncEntityType.CARD, it.id, it.updatedAt, it.deletedAt, hash(it)) }
        clean.cardImages.forEach { out += entry(SyncEntityType.CARD_IMAGE, it.id, it.createdAt, null, hash(it)) }
        clean.reviewHistory.forEach { out += entry(SyncEntityType.REVIEW_HISTORY, it.id, it.reviewedAt, it.deletedAt, hash(it)) }
        clean.deckNotes.forEach { out += entry(SyncEntityType.DECK_NOTE, it.id, it.updatedAt, it.deletedAt, hash(it)) }
        clean.cramSessions.forEach { out += entry(SyncEntityType.CRAM_SESSION, it.id, it.updatedAt, null, hash(it)) }
        clean.cramQuestionStates.forEach { out += entry(SyncEntityType.CRAM_QUESTION_STATE, it.id, it.updatedAt, null, hash(it)) }
        clean.diagnosticAssessments.forEach { out += entry(SyncEntityType.DIAGNOSTIC_ASSESSMENT, it.id, it.updatedAt, null, hash(it)) }
        clean.diagnosticQuestionResults.forEach { out += entry(SyncEntityType.DIAGNOSTIC_QUESTION_RESULT, it.id, it.answeredAt ?: 0L, null, hash(it)) }
        clean.activityLogs.forEach { out += entry(SyncEntityType.ACTIVITY_LOG, it.id, it.timestamp, null, hash(it)) }
        clean.fsrsParameterSets.forEach { out += entry(SyncEntityType.FSRS_PARAMETER_SET, it.parameterSetId, it.activatedAt ?: it.createdAt, null, hash(it)) }
        clean.settings.forEach { out += entry(SyncEntityType.SETTING, it.key, 0L, null, sha256Hex("${it.key}=${it.value}")) }
        return out.sortedBy { it.key }
    }

    fun buildManifest(
        payload: ApkjPayload,
        deviceId: String,
        deviceName: String,
        platform: SyncDevicePlatform,
        revision: Long,
        parentRevision: Long?,
        mediaSha256s: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): SyncManifest {
        val clean = sanitizePayloadForSync(payload)
        val records = buildRecordIndex(clean)
        val snapshotSha = sha256Hex(records.joinToString("\n") { "${it.key}:${it.contentHash}" })
        return SyncManifest(
            revision = revision,
            parentRevision = parentRevision,
            deviceId = deviceId,
            deviceName = deviceName,
            platform = platform,
            syncedAt = nowMs,
            deckCount = clean.decks.count { it.deletedAt == null },
            cardCount = clean.cards.count { it.deletedAt == null },
            reviewCount = clean.reviewHistory.count { it.deletedAt == null },
            noteCount = clean.deckNotes.count { it.deletedAt == null },
            snapshotSha256 = snapshotSha,
            mediaSha256s = mediaSha256s.distinct().sorted(),
            records = records
        )
    }

    /**
     * Builds an incremental delta containing only records added, edited, or soft-deleted since [baseIndex].
     */
    fun buildDelta(
        baseIndex: Map<String, SyncRecordIndexEntry>,
        currentPayload: ApkjPayload,
        deltaId: String,
        fromRevision: Long,
        toRevision: Long,
        deviceId: String,
        platform: SyncDevicePlatform,
        uploadedMediaSha256s: List<String> = emptyList(),
        nowMs: Long = System.currentTimeMillis()
    ): SyncDelta {
        val clean = sanitizePayloadForSync(currentPayload)
        fun changed(type: SyncEntityType, id: String, contentHash: String): Boolean {
            val prev = baseIndex["${type.name}:$id"] ?: return true
            return prev.contentHash != contentHash
        }

        return SyncDelta(
            deltaId = deltaId,
            fromRevision = fromRevision,
            toRevision = toRevision,
            deviceId = deviceId,
            platform = platform,
            createdAt = nowMs,
            categories = clean.categories.filter { changed(SyncEntityType.CATEGORY, it.id, hash(it)) },
            decks = clean.decks.filter { changed(SyncEntityType.DECK, it.id, hash(it)) },
            cards = clean.cards.filter { changed(SyncEntityType.CARD, it.id, hash(it)) },
            cardImages = clean.cardImages.filter { changed(SyncEntityType.CARD_IMAGE, it.id, hash(it)) },
            reviewHistory = clean.reviewHistory.filter { changed(SyncEntityType.REVIEW_HISTORY, it.id, hash(it)) },
            settings = clean.settings.filter { changed(SyncEntityType.SETTING, it.key, sha256Hex("${it.key}=${it.value}")) },
            diagnosticAssessments = clean.diagnosticAssessments.filter { changed(SyncEntityType.DIAGNOSTIC_ASSESSMENT, it.id, hash(it)) },
            diagnosticQuestionResults = clean.diagnosticQuestionResults.filter { changed(SyncEntityType.DIAGNOSTIC_QUESTION_RESULT, it.id, hash(it)) },
            deckNotes = clean.deckNotes.filter { changed(SyncEntityType.DECK_NOTE, it.id, hash(it)) },
            cramSessions = clean.cramSessions.filter { changed(SyncEntityType.CRAM_SESSION, it.id, hash(it)) },
            cramQuestionStates = clean.cramQuestionStates.filter { changed(SyncEntityType.CRAM_QUESTION_STATE, it.id, hash(it)) },
            activityLogs = clean.activityLogs.filter { changed(SyncEntityType.ACTIVITY_LOG, it.id, hash(it)) },
            fsrsParameterSets = clean.fsrsParameterSets.filter { changed(SyncEntityType.FSRS_PARAMETER_SET, it.parameterSetId, hash(it)) },
            uploadedMediaSha256s = uploadedMediaSha256s.distinct().sorted()
        )
    }

    /**
     * Applies an incremental [delta] idempotently onto [basePayload]. Re-applying the same delta
     * never duplicates rows or regresses newer records.
     */
    fun applyDelta(basePayload: ApkjPayload, delta: SyncDelta): ApkjPayload {
        fun <T> mergeById(existing: List<T>, incoming: List<T>, idOf: (T) -> String, tsOf: (T) -> Long): List<T> {
            val map = LinkedHashMap<String, T>()
            existing.forEach { map[idOf(it)] = it }
            incoming.forEach { inc ->
                val id = idOf(inc)
                val cur = map[id]
                if (cur == null || tsOf(inc) >= tsOf(cur)) {
                    map[id] = inc
                }
            }
            return map.values.toList()
        }

        return basePayload.copy(
            categories = mergeById(basePayload.categories, delta.categories, { it.id }, { maxOf(it.updatedAt, it.deletedAt ?: 0L) }),
            decks = mergeById(basePayload.decks, delta.decks, { it.id }, { maxOf(it.updatedAt, it.deletedAt ?: 0L) }),
            cards = mergeById(basePayload.cards, delta.cards, { it.id }, { maxOf(it.updatedAt, it.deletedAt ?: 0L) }),
            cardImages = mergeById(basePayload.cardImages, delta.cardImages, { it.id }, { it.createdAt }),
            reviewHistory = mergeById(basePayload.reviewHistory, delta.reviewHistory, { it.id }, { maxOf(it.reviewedAt, it.deletedAt ?: 0L) }),
            settings = mergeById(
                basePayload.settings,
                delta.settings.filter { isSyncableSettingKey(it.key) },
                { it.key },
                { 1L }
            ),
            diagnosticAssessments = mergeById(basePayload.diagnosticAssessments, delta.diagnosticAssessments, { it.id }, { it.updatedAt }),
            diagnosticQuestionResults = mergeById(basePayload.diagnosticQuestionResults, delta.diagnosticQuestionResults, { it.id }, { it.answeredAt ?: 0L }),
            deckNotes = mergeById(basePayload.deckNotes, delta.deckNotes, { it.id }, { maxOf(it.updatedAt, it.deletedAt ?: 0L) }),
            cramSessions = mergeById(basePayload.cramSessions, delta.cramSessions, { it.id }, { it.updatedAt }),
            cramQuestionStates = mergeById(basePayload.cramQuestionStates, delta.cramQuestionStates, { it.id }, { it.updatedAt }),
            activityLogs = mergeById(basePayload.activityLogs, delta.activityLogs, { it.id }, { it.timestamp }),
            fsrsParameterSets = mergeById(basePayload.fsrsParameterSets, delta.fsrsParameterSets, { it.parameterSetId }, { it.activatedAt ?: it.createdAt })
        )
    }

    /**
     * Evaluates a genuine three-way diff between [baseIndex] (last mutually synced state),
     * [localPayload], and [remotePayload].
     *
     * - If already identical -> NO_OP (no prompt).
     * - If only local changed -> PUSH_LOCAL (no prompt).
     * - If only remote changed -> PULL_REMOTE (no prompt).
     * - If both changed disjoint records (plus append-only history/logs) -> AUTO_MERGE (no prompt).
     * - If same record edited differently on both sides (or edit-vs-delete) -> CONFLICT (prompt!).
     */
    fun planThreeWaySync(
        baseIndex: Map<String, SyncRecordIndexEntry>,
        localPayload: ApkjPayload,
        remotePayload: ApkjPayload,
        localMeta: SyncDeviceMeta,
        remoteMeta: SyncDeviceMeta
    ): SyncPlan {
        val localClean = sanitizePayloadForSync(localPayload)
        val remoteClean = sanitizePayloadForSync(remotePayload)

        val localIndex = buildRecordIndex(localClean).associateBy { it.key }
        val remoteIndex = buildRecordIndex(remoteClean).associateBy { it.key }

        val localTs = maxOf(localMeta.lastModifiedAt, latestMutationTimestamp(localClean))
        val remoteTs = maxOf(remoteMeta.lastModifiedAt, latestMutationTimestamp(remoteClean))
        val normalizedLocalMeta = localMeta.copy(lastModifiedAt = localTs)
        val normalizedRemoteMeta = remoteMeta.copy(lastModifiedAt = remoteTs)
        val isRemoteNewer = remoteTs > localTs

        val localDecks = localClean.decks.count { it.deletedAt == null }
        val localCards = localClean.cards.count { it.deletedAt == null }
        val localReviews = localClean.reviewHistory.count { it.deletedAt == null }
        val remoteDecks = remoteClean.decks.count { it.deletedAt == null }
        val remoteCards = remoteClean.cards.count { it.deletedAt == null }
        val remoteReviews = remoteClean.reviewHistory.count { it.deletedAt == null }

        val allKeys = (localIndex.keys + remoteIndex.keys + baseIndex.keys).toSortedSet()
        val hasBase = baseIndex.isNotEmpty()

        // First check if local and remote are already byte/content equivalent across all syncable records.
        val differs = allKeys.any { key -> localIndex[key]?.contentHash != remoteIndex[key]?.contentHash }
        if (!differs) {
            return SyncPlan(
                action = SyncAction.NO_OP,
                mergedPayload = preserveLocalOnlySettings(localClean, localPayload.settings),
                localDeckCount = localDecks,
                localCardCount = localCards,
                localReviewCount = localReviews,
                remoteDeckCount = remoteDecks,
                remoteCardCount = remoteCards,
                remoteReviewCount = remoteReviews,
                localMeta = normalizedLocalMeta,
                remoteMeta = normalizedRemoteMeta,
                isRemoteNewer = false,
                summary = "Both devices are already synchronized."
            )
        }

        // First-time link / legacy upgrade: if one side is completely empty, take the non-empty side cleanly.
        val localEmpty = localIndex.isEmpty()
        val remoteEmpty = remoteIndex.isEmpty()
        if (localEmpty && !remoteEmpty) {
            return SyncPlan(
                action = SyncAction.PULL_REMOTE,
                mergedPayload = preserveLocalOnlySettings(remoteClean, localPayload.settings),
                nonConflictingRemoteChanges = remoteIndex.size,
                localDeckCount = localDecks,
                localCardCount = localCards,
                localReviewCount = localReviews,
                remoteDeckCount = remoteDecks,
                remoteCardCount = remoteCards,
                remoteReviewCount = remoteReviews,
                localMeta = normalizedLocalMeta,
                remoteMeta = normalizedRemoteMeta,
                isRemoteNewer = true,
                summary = "Downloading ${remoteDecks} deck(s) and ${remoteCards} card(s) from ${remoteMeta.platform.displayName}."
            )
        }
        if (remoteEmpty && !localEmpty) {
            return SyncPlan(
                action = SyncAction.PUSH_LOCAL,
                mergedPayload = preserveLocalOnlySettings(localClean, localPayload.settings),
                nonConflictingLocalChanges = localIndex.size,
                localDeckCount = localDecks,
                localCardCount = localCards,
                localReviewCount = localReviews,
                remoteDeckCount = remoteDecks,
                remoteCardCount = remoteCards,
                remoteReviewCount = remoteReviews,
                localMeta = normalizedLocalMeta,
                remoteMeta = normalizedRemoteMeta,
                isRemoteNewer = false,
                summary = "Uploading ${localDecks} deck(s) and ${localCards} card(s) to Google Drive."
            )
        }

        val deckLabels = (remoteClean.decks + localClean.decks).associate { it.id to it.title }
        val cardLabels = (remoteClean.cards + localClean.cards).associate { it.id to it.front.take(48).replace('\n', ' ') }
        val catLabels = (remoteClean.categories + localClean.categories).associate { it.id to it.name }
        val noteLabels = (remoteClean.deckNotes + localClean.deckNotes).associate { it.id to it.title }

        var localOnlyCount = 0
        var remoteOnlyCount = 0
        val conflicts = mutableListOf<SyncConflictItem>()

        for (key in allKeys) {
            val base = baseIndex[key]
            val loc = localIndex[key]
            val rem = remoteIndex[key]
            if (loc?.contentHash == rem?.contentHash) continue

            val type = (loc ?: rem ?: base)!!.entityType
            val id = (loc ?: rem ?: base)!!.entityId

            // Append-only records (reviews & activity logs) safely union without raising conflicts.
            val isAppendOnly = type == SyncEntityType.REVIEW_HISTORY || type == SyncEntityType.ACTIVITY_LOG
            val localChanged = if (hasBase) loc?.contentHash != base?.contentHash else loc != null
            val remoteChanged = if (hasBase) rem?.contentHash != base?.contentHash else rem != null

            if (isAppendOnly && (loc == null || rem == null)) {
                if (loc != null) localOnlyCount++ else remoteOnlyCount++
                continue
            }

            if (hasBase) {
                when {
                    localChanged && !remoteChanged -> localOnlyCount++
                    !localChanged && remoteChanged -> remoteOnlyCount++
                    localChanged && remoteChanged -> {
                        val kind = when {
                            loc?.deletedAt != null && rem?.deletedAt == null -> SyncConflictKind.DELETE_EDIT
                            loc?.deletedAt == null && rem?.deletedAt != null -> SyncConflictKind.EDIT_DELETE
                            else -> SyncConflictKind.EDIT_EDIT
                        }
                        conflicts += SyncConflictItem(
                            entityType = type,
                            entityId = id,
                            displayLabel = labelFor(type, id, deckLabels, cardLabels, catLabels, noteLabels),
                            kind = kind,
                            localUpdatedAt = loc?.updatedAt ?: 0L,
                            remoteUpdatedAt = rem?.updatedAt ?: 0L
                        )
                    }
                }
            } else {
                // No shared base ancestor yet (legacy upgrade / two devices initialized separately).
                if (loc != null && rem == null) {
                    localOnlyCount++
                } else if (loc == null && rem != null) {
                    remoteOnlyCount++
                } else {
                    val kind = when {
                        loc?.deletedAt != null && rem?.deletedAt == null -> SyncConflictKind.DELETE_EDIT
                        loc?.deletedAt == null && rem?.deletedAt != null -> SyncConflictKind.EDIT_DELETE
                        else -> SyncConflictKind.DIVERGENT_NO_BASE
                    }
                    conflicts += SyncConflictItem(
                        entityType = type,
                        entityId = id,
                        displayLabel = labelFor(type, id, deckLabels, cardLabels, catLabels, noteLabels),
                        kind = kind,
                        localUpdatedAt = loc?.updatedAt ?: 0L,
                        remoteUpdatedAt = rem?.updatedAt ?: 0L
                    )
                }
            }
        }

        if (conflicts.isNotEmpty()) {
            val summary = if (!hasBase) {
                "Both devices have separate unsynchronized versions (${conflicts.size} overlapping item(s))."
            } else {
                "${conflicts.size} item(s) were changed differently on both devices."
            }
            return SyncPlan(
                action = SyncAction.CONFLICT,
                conflicts = conflicts,
                nonConflictingLocalChanges = localOnlyCount,
                nonConflictingRemoteChanges = remoteOnlyCount,
                localDeckCount = localDecks,
                localCardCount = localCards,
                localReviewCount = localReviews,
                remoteDeckCount = remoteDecks,
                remoteCardCount = remoteCards,
                remoteReviewCount = remoteReviews,
                localMeta = normalizedLocalMeta,
                remoteMeta = normalizedRemoteMeta,
                isRemoteNewer = isRemoteNewer,
                summary = summary
            )
        }

        val action = when {
            localOnlyCount > 0 && remoteOnlyCount == 0 -> SyncAction.PUSH_LOCAL
            localOnlyCount == 0 && remoteOnlyCount > 0 -> SyncAction.PULL_REMOTE
            else -> SyncAction.AUTO_MERGE
        }

        val merged = mergePayloads(
            baseIndex = baseIndex,
            local = localClean,
            remote = remoteClean,
            preferRemoteOnConflict = isRemoteNewer,
            localOriginalSettings = localPayload.settings
        )

        val summary = when (action) {
            SyncAction.PUSH_LOCAL -> "Uploading $localOnlyCount local change(s) to Google Drive."
            SyncAction.PULL_REMOTE -> "Applying $remoteOnlyCount update(s) from ${remoteMeta.platform.displayName}."
            SyncAction.AUTO_MERGE -> "Merged $localOnlyCount local and $remoteOnlyCount remote change(s) without conflicts."
            else -> ""
        }

        return SyncPlan(
            action = action,
            mergedPayload = merged,
            nonConflictingLocalChanges = localOnlyCount,
            nonConflictingRemoteChanges = remoteOnlyCount,
            localDeckCount = localDecks,
            localCardCount = localCards,
            localReviewCount = localReviews,
            remoteDeckCount = remoteDecks,
            remoteCardCount = remoteCards,
            remoteReviewCount = remoteReviews,
            localMeta = normalizedLocalMeta,
            remoteMeta = normalizedRemoteMeta,
            isRemoteNewer = isRemoteNewer,
            summary = summary
        )
    }

    /**
     * Resolves a [SyncPlan] using the user's explicit version choice while computing
     * the new mutually agreed baseline index and whether a safety backup + remote upload are needed.
     */
    fun executeResolution(
        plan: SyncPlan,
        choice: SyncResolutionChoice,
        localPayload: ApkjPayload,
        remotePayload: ApkjPayload,
        baseIndex: Map<String, SyncRecordIndexEntry>
    ): SyncMergeResult {
        val localClean = sanitizePayloadForSync(localPayload)
        val remoteClean = sanitizePayloadForSync(remotePayload)

        val chosenPayload = when (choice) {
            SyncResolutionChoice.USE_REMOTE -> preserveLocalOnlySettings(remoteClean, localPayload.settings)
            SyncResolutionChoice.KEEP_LOCAL -> preserveLocalOnlySettings(localClean, localPayload.settings)
            SyncResolutionChoice.MERGE_NON_CONFLICTING -> mergePayloads(
                baseIndex = baseIndex,
                local = localClean,
                remote = remoteClean,
                preferRemoteOnConflict = plan.isRemoteNewer,
                localOriginalSettings = localPayload.settings
            )
        }

        return SyncMergeResult(
            payload = chosenPayload,
            newBaseIndex = buildRecordIndex(chosenPayload),
            appliedChoice = choice,
            conflictsResolved = plan.conflicts.size,
            requiresUploadToRemote = choice != SyncResolutionChoice.USE_REMOTE,
            shouldSavePreReplaceBackup = true
        )
    }

    private fun mergePayloads(
        baseIndex: Map<String, SyncRecordIndexEntry>,
        local: ApkjPayload,
        remote: ApkjPayload,
        preferRemoteOnConflict: Boolean,
        localOriginalSettings: List<AppSettingsEntity>
    ): ApkjPayload {
        val hasBase = baseIndex.isNotEmpty()

        fun <T> mergeList(
            type: SyncEntityType,
            locList: List<T>,
            remList: List<T>,
            idOf: (T) -> String,
            hashOf: (T) -> String,
            tsOf: (T) -> Long
        ): List<T> {
            val locMap = locList.associateBy(idOf)
            val remMap = remList.associateBy(idOf)
            val ids = (locMap.keys + remMap.keys).toSortedSet()
            val out = ArrayList<T>(ids.size)
            for (id in ids) {
                val loc = locMap[id]
                val rem = remMap[id]
                val picked = when {
                    loc != null && rem == null -> {
                        val base = baseIndex["${type.name}:$id"]
                        // Respect deletions on remote if base previously had this item.
                        if (hasBase && base != null && hashOf(loc) == base.contentHash) null else loc
                    }
                    loc == null && rem != null -> {
                        val base = baseIndex["${type.name}:$id"]
                        // Respect deletions on local if base previously had this item.
                        if (hasBase && base != null && hashOf(rem) == base.contentHash) null else rem
                    }
                    loc != null && rem != null -> {
                        val lh = hashOf(loc)
                        val rh = hashOf(rem)
                        if (lh == rh) loc
                        else {
                            val base = baseIndex["${type.name}:$id"]
                            val locChanged = if (hasBase) lh != base?.contentHash else true
                            val remChanged = if (hasBase) rh != base?.contentHash else true
                            when {
                                locChanged && !remChanged -> loc
                                !locChanged && remChanged -> rem
                                else -> {
                                    val lts = tsOf(loc)
                                    val rts = tsOf(rem)
                                    when {
                                        rts > lts -> rem
                                        lts > rts -> loc
                                        preferRemoteOnConflict -> rem
                                        else -> loc
                                    }
                                }
                            }
                        }
                    }
                    else -> null
                }
                if (picked != null) out += picked
            }
            return out
        }

        val mergedSettings = mergeList(
            SyncEntityType.SETTING,
            local.settings,
            remote.settings,
            { it.key },
            { sha256Hex("${it.key}=${it.value}") },
            { 0L }
        )

        return ApkjPayload(
            categories = mergeList(SyncEntityType.CATEGORY, local.categories, remote.categories, { it.id }, ::hash) { maxOf(it.updatedAt, it.deletedAt ?: 0L) },
            decks = mergeList(SyncEntityType.DECK, local.decks, remote.decks, { it.id }, ::hash) { maxOf(it.updatedAt, it.deletedAt ?: 0L) },
            cards = mergeList(SyncEntityType.CARD, local.cards, remote.cards, { it.id }, ::hash) { maxOf(it.updatedAt, it.deletedAt ?: 0L) },
            cardImages = mergeList(SyncEntityType.CARD_IMAGE, local.cardImages, remote.cardImages, { it.id }, ::hash) { it.createdAt },
            reviewHistory = mergeList(SyncEntityType.REVIEW_HISTORY, local.reviewHistory, remote.reviewHistory, { it.id }, ::hash) { maxOf(it.reviewedAt, it.deletedAt ?: 0L) },
            settings = mergeLocalOnlySettings(mergedSettings, localOriginalSettings),
            diagnosticAssessments = mergeList(SyncEntityType.DIAGNOSTIC_ASSESSMENT, local.diagnosticAssessments, remote.diagnosticAssessments, { it.id }, ::hash) { it.updatedAt },
            diagnosticQuestionResults = mergeList(SyncEntityType.DIAGNOSTIC_QUESTION_RESULT, local.diagnosticQuestionResults, remote.diagnosticQuestionResults, { it.id }, ::hash) { it.answeredAt ?: 0L },
            deckNotes = mergeList(SyncEntityType.DECK_NOTE, local.deckNotes, remote.deckNotes, { it.id }, ::hash) { maxOf(it.updatedAt, it.deletedAt ?: 0L) },
            cramSessions = mergeList(SyncEntityType.CRAM_SESSION, local.cramSessions, remote.cramSessions, { it.id }, ::hash) { it.updatedAt },
            cramQuestionStates = mergeList(SyncEntityType.CRAM_QUESTION_STATE, local.cramQuestionStates, remote.cramQuestionStates, { it.id }, ::hash) { it.updatedAt },
            activityLogs = mergeList(SyncEntityType.ACTIVITY_LOG, local.activityLogs, remote.activityLogs, { it.id }, ::hash) { it.timestamp },
            fsrsParameterSets = mergeList(SyncEntityType.FSRS_PARAMETER_SET, local.fsrsParameterSets, remote.fsrsParameterSets, { it.parameterSetId }, ::hash) { it.activatedAt ?: it.createdAt }
        )
    }

    private fun preserveLocalOnlySettings(payload: ApkjPayload, localOriginal: List<AppSettingsEntity>): ApkjPayload =
        payload.copy(settings = mergeLocalOnlySettings(payload.settings, localOriginal))

    private fun mergeLocalOnlySettings(
        syncableSettings: List<AppSettingsEntity>,
        localOriginal: List<AppSettingsEntity>
    ): List<AppSettingsEntity> {
        val localOnly = localOriginal.filterNot { isSyncableSettingKey(it.key) }
        val byKey = LinkedHashMap<String, AppSettingsEntity>()
        syncableSettings.filter { isSyncableSettingKey(it.key) }.forEach { byKey[it.key] = it }
        localOnly.forEach { byKey[it.key] = it }
        return byKey.values.toList()
    }

    private fun labelFor(
        type: SyncEntityType,
        id: String,
        decks: Map<String, String>,
        cards: Map<String, String>,
        cats: Map<String, String>,
        notes: Map<String, String>
    ): String = when (type) {
        SyncEntityType.DECK -> "Deck: ${decks[id] ?: id.take(8)}"
        SyncEntityType.CARD -> "Card: ${cards[id] ?: id.take(8)}"
        SyncEntityType.CATEGORY -> "Category: ${cats[id] ?: id.take(8)}"
        SyncEntityType.DECK_NOTE -> "Note: ${notes[id] ?: id.take(8)}"
        SyncEntityType.SETTING -> "Setting: $id"
        else -> "${type.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }} (${id.take(8)})"
    }

    private fun entry(type: SyncEntityType, id: String, updatedAt: Long, deletedAt: Long?, contentHash: String) =
        SyncRecordIndexEntry(
            entityType = type,
            entityId = id,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
            contentHash = contentHash
        )

    private inline fun <reified T> hash(value: T): String = sha256Hex(json.encodeToString(value))
}
