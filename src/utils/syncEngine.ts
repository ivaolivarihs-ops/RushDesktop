import {
  normalizeFsrsParameterSets,
  normalizeReviewType,
  type CardEntity,
  type CardImageEntity,
  type CategoryEntity,
  type DeckEntity,
  type DeckNoteEntity,
  type FsrsParameterSetEntity,
  type ReviewHistoryEntity,
  type RushCollection,
} from '../types/rush';
import {
  DEFAULT_SCHEDULING_SETTINGS,
  replayCardScheduleFromHistory,
  type SchedulingSettings,
} from './fsrsScheduler';
import { sha256Hex } from './sha256';

export type SyncState = 'SAVED' | 'SYNCING' | 'SYNCED' | 'PENDING' | 'CONFLICT' | 'ERROR';

export type SyncEntityType = 'category' | 'deck' | 'card' | 'note' | 'review';
export type SyncConflictKind = 'BOTH_MODIFIED' | 'DELETE_VS_EDIT' | 'REVIEW_COLLISION';
export type SyncResolutionChoice = 'PC' | 'ANDROID';

export interface SyncFieldDiff {
  field: string;
  label: string;
  pcValue: string;
  androidValue: string;
}

export interface SyncConflictItem {
  key: string;
  entityType: SyncEntityType;
  entityId: string;
  title: string;
  summary: string;
  conflictKind: SyncConflictKind;
  pcModifiedAt: number;
  androidModifiedAt: number;
  diffs: SyncFieldDiff[];
  pcRecord: unknown;
  androidRecord: unknown;
  baseRecord: unknown | null;
}

export interface SyncMergeStats {
  autoMergedCategories: number;
  autoMergedDecks: number;
  autoMergedCards: number;
  autoMergedNotes: number;
  reviewsMerged: number;
  fsrsReplayedCards: number;
  conflictsCount: number;
}

export interface SyncMergeResult {
  autoMergedCollection: RushCollection;
  conflicts: SyncConflictItem[];
  stats: SyncMergeStats;
}

export interface SyncCheckpoint {
  operation: 'UPLOAD_SYNC' | 'DOWNLOAD_SYNC' | 'MANUAL_BACKUP';
  stage: 'PREPARING' | 'STAGING_UPLOADED' | 'VERIFIED' | 'PROMOTED' | 'DOWNLOADING';
  stagingFileId?: string | null;
  targetFileId?: string | null;
  expectedDigest?: string | null;
  startedAt: number;
  attemptCount: number;
  lastError?: string | null;
}

export interface SyncBaseSnapshot {
  capturedAt: number;
  contentDigest: string;
  categories: Record<string, CategoryEntity>;
  decks: Record<string, DeckEntity>;
  cards: Record<string, CardEntity>;
  deckNotes: Record<string, DeckNoteEntity>;
  reviewIds: string[];
}

export interface PersistedSyncMetadata {
  folderId: string | null;
  folderName: string | null;
  folderUrl: string | null;
  rootFolderId: string | null;
  syncFolderId: string | null;
  backupsFolderId: string | null;
  accountName: string | null;
  autoSyncEnabled: boolean;
  lastSyncedAt: number | null;
  lastSuccessfulBackupAt: number | null;
  lastUploadedDigest: string | null;
  syncFileId: string | null;
  pendingChanges: boolean;
  lastError: string | null;
  checkpoint: SyncCheckpoint | null;
  baseSnapshot: SyncBaseSnapshot | null;
}

const SYNC_STATE_KEY = 'rush_sync_state_v1';

export function createEmptySyncMetadata(): PersistedSyncMetadata {
  return {
    folderId: null,
    folderName: null,
    folderUrl: null,
    rootFolderId: null,
    syncFolderId: null,
    backupsFolderId: null,
    accountName: null,
    autoSyncEnabled: true,
    lastSyncedAt: null,
    lastSuccessfulBackupAt: null,
    lastUploadedDigest: null,
    syncFileId: null,
    pendingChanges: false,
    lastError: null,
    checkpoint: null,
    baseSnapshot: null,
  };
}

export function loadSyncMetadata(): PersistedSyncMetadata {
  try {
    const raw = localStorage.getItem(SYNC_STATE_KEY);
    if (!raw) return createEmptySyncMetadata();
    return { ...createEmptySyncMetadata(), ...(JSON.parse(raw) as Partial<PersistedSyncMetadata>) };
  } catch {
    return createEmptySyncMetadata();
  }
}

export function saveSyncMetadata(meta: PersistedSyncMetadata): void {
  try {
    localStorage.setItem(SYNC_STATE_KEY, JSON.stringify(meta));
  } catch {
    // Ignore storage quota errors safely
  }
}

function stableJson(value: unknown): string {
  if (value === null || value === undefined) return 'null';
  if (typeof value !== 'object') return JSON.stringify(value);
  if (Array.isArray(value)) return `[${value.map(stableJson).join(',')}]`;
  const obj = value as Record<string, unknown>;
  const keys = Object.keys(obj).sort();
  return `{${keys
    .filter((k) => obj[k] !== undefined)
    .map((k) => `${JSON.stringify(k)}:${stableJson(obj[k])}`)
    .join(',')}}`;
}

/**
 * Deterministic collection content digest matching Android's
 * `GoogleDriveBackupCoordinator.computeSyncContentDigest` concept:
 * ignores transient UI settings, archive timestamps, and BACKUP_SYNCED logs so
 * unchanged collections never trigger redundant full uploads.
 */
export async function computeCollectionContentDigest(collection: RushCollection): Promise<string> {
  const sortById = <T extends { id: string }>(arr: readonly T[]) =>
    [...arr].sort((a, b) => a.id.localeCompare(b.id));
  const normalizedLogs = (collection.activityLogs ?? []).filter(
    (log) => String(log.type ?? '') !== 'BACKUP_SYNCED',
  );
  const canonical = stableJson({
    categories: sortById(collection.categories),
    decks: sortById(collection.decks),
    cards: sortById(collection.cards),
    cardImages: sortById(collection.cardImages),
    deckNotes: sortById(collection.deckNotes),
    reviewHistory: sortById(collection.reviewHistory),
    fsrsParameterSets: [...(collection.fsrsParameterSets ?? [])].sort((a, b) =>
      a.parameterSetId.localeCompare(b.parameterSetId),
    ),
    activityLogs: normalizedLogs,
  });
  return sha256Hex(canonical);
}

export async function createBaseSnapshot(
  collection: RushCollection,
  capturedAt = Date.now(),
): Promise<SyncBaseSnapshot> {
  const contentDigest = await computeCollectionContentDigest(collection);
  return {
    capturedAt,
    contentDigest,
    categories: Object.fromEntries(collection.categories.map((c) => [c.id, structuredClone(c)])),
    decks: Object.fromEntries(collection.decks.map((d) => [d.id, structuredClone(d)])),
    cards: Object.fromEntries(collection.cards.map((c) => [c.id, structuredClone(c)])),
    deckNotes: Object.fromEntries(collection.deckNotes.map((n) => [n.id, structuredClone(n)])),
    reviewIds: collection.reviewHistory.map((r) => r.id),
  };
}

const SCHEDULING_KEYS = new Set([
  'status',
  'difficulty',
  'stability',
  'intervalDays',
  'previousIntervalDays',
  'learningStepIndex',
  'reviewCount',
  'correctCount',
  'lapses',
  'lastReviewedAt',
  'dueAt',
  'cramDifficulty',
  'updatedAt',
]);

function cardContentFingerprint(c: CardEntity): string {
  const filtered: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(c)) {
    if (!SCHEDULING_KEYS.has(k)) {
      filtered[k] = v ?? null;
    }
  }
  return stableJson(filtered);
}

function entityFingerprint(record: unknown): string {
  if (!record || typeof record !== 'object') return 'null';
  const copy: Record<string, unknown> = { ...(record as Record<string, unknown>) };
  delete copy.updatedAt;
  delete copy.lastStudiedAt;
  return stableJson(copy);
}

function formatVal(v: unknown): string {
  if (v === null || v === undefined || v === '') return '(empty)';
  if (typeof v === 'boolean') return v ? 'Yes' : 'No';
  if (typeof v === 'object') return JSON.stringify(v);
  const str = String(v);
  return str.length > 140 ? `${str.slice(0, 140)}…` : str;
}

function computeFieldDiffs(
  pc: Record<string, unknown>,
  android: Record<string, unknown>,
  fieldLabels: [string, string][],
): SyncFieldDiff[] {
  const diffs: SyncFieldDiff[] = [];
  for (const [field, label] of fieldLabels) {
    const a = pc[field] ?? null;
    const b = android[field] ?? null;
    if (stableJson(a) !== stableJson(b)) {
      diffs.push({
        field,
        label,
        pcValue: formatVal(a),
        androidValue: formatVal(b),
      });
    }
  }
  return diffs;
}

const CATEGORY_DIFF_FIELDS: [string, string][] = [
  ['name', 'Name'],
  ['parentCategoryId', 'Parent Category'],
  ['level', 'Level'],
  ['description', 'Description'],
  ['colorHex', 'Color'],
  ['deletedAt', 'Status (Deleted At)'],
];

const DECK_DIFF_FIELDS: [string, string][] = [
  ['title', 'Title'],
  ['description', 'Description'],
  ['categoryId', 'Category'],
  ['programCategoryId', 'Program'],
  ['courseCategoryId', 'Course'],
  ['topicCategoryId', 'Topic'],
  ['parentDeckId', 'Parent Deck'],
  ['isPinned', 'Pinned'],
  ['isFavorite', 'Favorite'],
  ['isArchived', 'Archived'],
  ['deletedAt', 'Status (Deleted At)'],
];

const CARD_CONTENT_DIFF_FIELDS: [string, string][] = [
  ['front', 'Front'],
  ['back', 'Back'],
  ['notes', 'Notes'],
  ['cardType', 'Card Type'],
  ['categoryId', 'Category'],
  ['deckId', 'Deck'],
  ['isFavorite', 'Favorite'],
  ['typeMetadataJson', 'MCQ / Override Metadata'],
  ['deletedAt', 'Status (Deleted At)'],
];

const NOTE_DIFF_FIELDS: [string, string][] = [
  ['title', 'Title'],
  ['plainTextPreview', 'Content Preview'],
  ['deckId', 'Deck'],
  ['deletedAt', 'Status (Deleted At)'],
];

function mergeRecordByKey<T extends { id: string; updatedAt: number; deletedAt: number | null }>(params: {
  entityType: SyncEntityType;
  baseMap: Record<string, T> | undefined;
  localList: readonly T[];
  remoteList: readonly T[];
  diffFields: [string, string][];
  getTitle: (r: T) => string;
  fingerprint?: (r: T) => string;
  conflicts: SyncConflictItem[];
}): { merged: T[]; autoMergedCount: number } {
  const {
    entityType,
    baseMap,
    localList,
    remoteList,
    diffFields,
    getTitle,
    fingerprint = entityFingerprint,
    conflicts,
  } = params;

  const localById = new Map(localList.map((r) => [r.id, r]));
  const remoteById = new Map(remoteList.map((r) => [r.id, r]));
  const allIds = new Set<string>([
    ...localById.keys(),
    ...remoteById.keys(),
  ]);

  const merged: T[] = [];
  let autoMergedCount = 0;

  for (const id of allIds) {
    const pc = localById.get(id);
    const android = remoteById.get(id);
    const base = baseMap?.[id];

    // Present only on PC
    if (pc && !android) {
      if (base) {
        // Deleted permanently on Android? Only keep if PC edited it since base
        if (fingerprint(pc) !== fingerprint(base)) {
          merged.push(pc);
          autoMergedCount++;
        }
      } else {
        merged.push(pc);
        autoMergedCount++;
      }
      continue;
    }

    // Present only on Android
    if (!pc && android) {
      if (base) {
        if (fingerprint(android) !== fingerprint(base)) {
          merged.push(android);
          autoMergedCount++;
        }
      } else {
        merged.push(android);
        autoMergedCount++;
      }
      continue;
    }

    if (!pc || !android) continue;

    // Identical content on both devices
    if (fingerprint(pc) === fingerprint(android)) {
      merged.push(android.updatedAt > pc.updatedAt ? android : pc);
      continue;
    }

    // 3-way comparison when base exists
    if (base) {
      const pcChanged = fingerprint(pc) !== fingerprint(base);
      const androidChanged = fingerprint(android) !== fingerprint(base);
      if (pcChanged && !androidChanged) {
        merged.push(pc);
        autoMergedCount++;
        continue;
      }
      if (!pcChanged && androidChanged) {
        merged.push(android);
        autoMergedCount++;
        continue;
      }
    }

    // Both devices modified this record differently -> surface conflict!
    const isDeleteVsEdit = (pc.deletedAt != null) !== (android.deletedAt != null);
    const diffs = computeFieldDiffs(
      pc as unknown as Record<string, unknown>,
      android as unknown as Record<string, unknown>,
      diffFields,
    );

    if (diffs.length === 0 && !isDeleteVsEdit) {
      merged.push(android.updatedAt > pc.updatedAt ? android : pc);
      continue;
    }

    conflicts.push({
      key: `${entityType}:${id}`,
      entityType,
      entityId: id,
      title: getTitle(pc) || getTitle(android) || `${entityType} ${id.slice(0, 8)}`,
      summary: isDeleteVsEdit
        ? pc.deletedAt != null
          ? 'Deleted on Windows PC, edited on Android.'
          : 'Edited on Windows PC, deleted on Android.'
        : `Modified differently on both Windows PC and Android (${diffs.length} field${diffs.length === 1 ? '' : 's'}).`,
      conflictKind: isDeleteVsEdit ? 'DELETE_VS_EDIT' : 'BOTH_MODIFIED',
      pcModifiedAt: pc.updatedAt,
      androidModifiedAt: android.updatedAt,
      diffs,
      pcRecord: pc,
      androidRecord: android,
      baseRecord: base ?? null,
    });
    // Temporarily keep PC copy until user resolves; never auto-discard Android!
    merged.push(pc);
  }

  return { merged, autoMergedCount };
}

function mergeGenericByKey<T extends Record<string, unknown>>(
  localArr: readonly T[] | undefined,
  remoteArr: readonly T[] | undefined,
  keyField: string,
): T[] | undefined {
  const out: T[] = [];
  const idxByKey = new Map<string, number>();
  for (const item of localArr ?? []) {
    const k = String(item[keyField] ?? '');
    if (k) idxByKey.set(k, out.length);
    out.push(item);
  }
  for (const item of remoteArr ?? []) {
    const k = String(item[keyField] ?? '');
    if (k && idxByKey.has(k)) {
      const idx = idxByKey.get(k)!;
      const curT = Number(out[idx].updatedAt ?? out[idx].completedAt ?? out[idx].timestamp ?? 0);
      const nextT = Number(item.updatedAt ?? item.completedAt ?? item.timestamp ?? 0);
      if (nextT >= curT) out[idx] = item;
    } else {
      if (k) idxByKey.set(k, out.length);
      out.push(item);
    }
  }
  return out.length > 0 ? out : undefined;
}

/**
 * Intelligent 3-way cross-device merger between Windows PC (`local`) and Android (`remote`).
 *
 * - Automatically merges all non-conflicting creates, edits, and deletes.
 * - Unions review history by ID and replays SCHEDULED reviews deterministically via FSRS-6.
 * - Detects overlapping content edits, delete-vs-edit collisions, and review ID collisions
 *   without silently overwriting either device.
 */
export function diffAndMergeCollections(params: {
  baseSnapshot: SyncBaseSnapshot | null;
  local: RushCollection;
  remote: RushCollection;
  schedulingSettings?: SchedulingSettings;
}): SyncMergeResult {
  const {
    baseSnapshot,
    local,
    remote,
    schedulingSettings = DEFAULT_SCHEDULING_SETTINGS,
  } = params;
  const conflicts: SyncConflictItem[] = [];

  // 1. Categories
  const catMerge = mergeRecordByKey<CategoryEntity>({
    entityType: 'category',
    baseMap: baseSnapshot?.categories,
    localList: local.categories,
    remoteList: remote.categories,
    diffFields: CATEGORY_DIFF_FIELDS,
    getTitle: (c) => c.name,
    conflicts,
  });

  // 2. Decks
  const deckMerge = mergeRecordByKey<DeckEntity>({
    entityType: 'deck',
    baseMap: baseSnapshot?.decks,
    localList: local.decks,
    remoteList: remote.decks,
    diffFields: DECK_DIFF_FIELDS,
    getTitle: (d) => d.title,
    conflicts,
  });

  // 3. Cards (compare content fields separately from scheduling state so FSRS replay handles reviews!)
  const cardMerge = mergeRecordByKey<CardEntity>({
    entityType: 'card',
    baseMap: baseSnapshot?.cards,
    localList: local.cards,
    remoteList: remote.cards,
    diffFields: CARD_CONTENT_DIFF_FIELDS,
    getTitle: (c) => c.front.slice(0, 72) || '(Untitled card)',
    fingerprint: cardContentFingerprint,
    conflicts,
  });

  // 4. Deck notes
  const noteMerge = mergeRecordByKey<DeckNoteEntity>({
    entityType: 'note',
    baseMap: baseSnapshot?.deckNotes,
    localList: local.deckNotes,
    remoteList: remote.deckNotes,
    diffFields: NOTE_DIFF_FIELDS,
    getTitle: (n) => n.title || 'Untitled Note',
    conflicts,
  });

  // 5. Card images (union by ID)
  const imgById = new Map<string, CardImageEntity>();
  for (const img of local.cardImages) imgById.set(img.id, img);
  for (const img of remote.cardImages) {
    if (!imgById.has(img.id)) imgById.set(img.id, img);
  }
  const cardImages = [...imgById.values()];

  // 6. FSRS parameter sets (non-destructive union, single active invariant)
  const paramById = new Map<string, FsrsParameterSetEntity>();
  for (const p of local.fsrsParameterSets ?? []) {
    paramById.set(p.parameterSetId, { ...p, parameters: [...p.parameters] });
  }
  for (const p of remote.fsrsParameterSets ?? []) {
    if (!paramById.has(p.parameterSetId)) {
      paramById.set(p.parameterSetId, { ...p, parameters: [...p.parameters] });
    }
  }
  const fsrsParameterSets = normalizeFsrsParameterSets([...paramById.values()]);

  // 7. Review history (union by ID; flag collisions where same ID has divergent ratings)
  const reviewById = new Map<string, ReviewHistoryEntity>();
  const localHistoryNormalized = local.reviewHistory.map((h) => ({
    ...h,
    reviewType: normalizeReviewType(h.reviewType),
  }));
  const remoteHistoryNormalized = remote.reviewHistory.map((h) => ({
    ...h,
    reviewType: normalizeReviewType(h.reviewType),
  }));

  for (const h of localHistoryNormalized) {
    reviewById.set(h.id, h);
  }
  let reviewsMerged = 0;
  for (const h of remoteHistoryNormalized) {
    const existing = reviewById.get(h.id);
    if (!existing) {
      reviewById.set(h.id, h);
      reviewsMerged++;
      continue;
    }
    if (existing.rating !== h.rating || existing.reviewedAt !== h.reviewedAt) {
      conflicts.push({
        key: `review:${h.id}`,
        entityType: 'review',
        entityId: h.id,
        title: `Review Event (${h.cardId.slice(0, 8)})`,
        summary: 'Both devices recorded conflicting ratings for the same review event ID.',
        conflictKind: 'REVIEW_COLLISION',
        pcModifiedAt: existing.reviewedAt,
        androidModifiedAt: h.reviewedAt,
        diffs: [
          {
            field: 'rating',
            label: 'Rating',
            pcValue: existing.rating,
            androidValue: h.rating,
          },
          {
            field: 'reviewedAt',
            label: 'Reviewed At',
            pcValue: new Date(existing.reviewedAt).toLocaleString(),
            androidValue: new Date(h.reviewedAt).toLocaleString(),
          },
        ],
        pcRecord: existing,
        androidRecord: h,
        baseRecord: null,
      });
    }
  }
  const reviewHistory = [...reviewById.values()].sort(
    (a, b) => a.reviewedAt - b.reviewedAt || a.id.localeCompare(b.id),
  );

  // 8. Replay FSRS-6 deterministically for any card that received reviews from either device
  const localCardMap = new Map(local.cards.map((c) => [c.id, c]));
  const remoteCardMap = new Map(remote.cards.map((c) => [c.id, c]));
  const reviewsByCard = new Map<string, ReviewHistoryEntity[]>();
  for (const ev of reviewHistory) {
    if (ev.deletedAt != null) continue;
    const arr = reviewsByCard.get(ev.cardId) ?? [];
    arr.push(ev);
    reviewsByCard.set(ev.cardId, arr);
  }

  let fsrsReplayedCards = 0;
  const scheduledCards = cardMerge.merged.map((card) => {
    const pcCard = localCardMap.get(card.id);
    const androidCard = remoteCardMap.get(card.id);
    const cardEvents = reviewsByCard.get(card.id) ?? [];
    const scheduledEvents = cardEvents.filter((e) => normalizeReviewType(e.reviewType) === 'SCHEDULED');

    // Merge cram metadata non-destructively
    const latestCram =
      (androidCard?.lastCramStudiedAt ?? 0) > (pcCard?.lastCramStudiedAt ?? 0)
        ? androidCard
        : pcCard;
    const withCram: CardEntity = latestCram
      ? {
          ...card,
          cramDifficulty: latestCram.cramDifficulty,
          cramReviewCount: Math.max(pcCard?.cramReviewCount ?? 0, androidCard?.cramReviewCount ?? 0),
          lastCramStudiedAt:
            Math.max(pcCard?.lastCramStudiedAt ?? 0, androidCard?.lastCramStudiedAt ?? 0) || null,
        }
      : card;

    // If card has scheduled review events and both devices contributed or scheduling diverged -> deterministic FSRS-6 replay
    if (scheduledEvents.length > 0 && pcCard && androidCard) {
      const schedulingDiffers =
        pcCard.reviewCount !== androidCard.reviewCount ||
        pcCard.dueAt !== androidCard.dueAt ||
        pcCard.stability !== androidCard.stability;
      if (schedulingDiffers) {
        fsrsReplayedCards++;
        return replayCardScheduleFromHistory(withCram, scheduledEvents, fsrsParameterSets, schedulingSettings);
      }
    }

    // If card exists only on one side, keep its exact state; if both match, keep latest
    if (androidCard && !pcCard) return withCram;
    if (pcCard && !androidCard) return withCram;
    if (androidCard && pcCard && (androidCard.lastReviewedAt ?? 0) > (pcCard.lastReviewedAt ?? 0)) {
      return {
        ...withCram,
        status: androidCard.status,
        difficulty: androidCard.difficulty,
        stability: androidCard.stability,
        intervalDays: androidCard.intervalDays,
        previousIntervalDays: androidCard.previousIntervalDays,
        learningStepIndex: androidCard.learningStepIndex,
        reviewCount: androidCard.reviewCount,
        correctCount: androidCard.correctCount,
        lapses: androidCard.lapses,
        lastReviewedAt: androidCard.lastReviewedAt,
        dueAt: androidCard.dueAt,
      };
    }
    return withCram;
  });

  // 9. Preserve Android v4 extra tables losslessly
  const androidSettings = mergeGenericByKey(
    local.androidSettings as unknown as Record<string, unknown>[] | undefined,
    remote.androidSettings as unknown as Record<string, unknown>[] | undefined,
    'key',
  ) as RushCollection['androidSettings'];
  const diagnosticAssessments = mergeGenericByKey(local.diagnosticAssessments, remote.diagnosticAssessments, 'id');
  const diagnosticQuestionResults = mergeGenericByKey(
    local.diagnosticQuestionResults,
    remote.diagnosticQuestionResults,
    'id',
  );
  const cramSessions = mergeGenericByKey(local.cramSessions, remote.cramSessions, 'id');
  const cramQuestionStates = mergeGenericByKey(local.cramQuestionStates, remote.cramQuestionStates, 'id');
  const activityLogs = mergeGenericByKey(local.activityLogs, remote.activityLogs, 'id');

  const autoMergedCollection: RushCollection = {
    ...local,
    categories: catMerge.merged,
    decks: deckMerge.merged,
    cards: scheduledCards,
    cardImages,
    deckNotes: noteMerge.merged,
    reviewHistory,
    fsrsParameterSets,
    ...(androidSettings ? { androidSettings } : {}),
    ...(diagnosticAssessments ? { diagnosticAssessments } : {}),
    ...(diagnosticQuestionResults ? { diagnosticQuestionResults } : {}),
    ...(cramSessions ? { cramSessions } : {}),
    ...(cramQuestionStates ? { cramQuestionStates } : {}),
    ...(activityLogs ? { activityLogs } : {}),
  };

  return {
    autoMergedCollection,
    conflicts,
    stats: {
      autoMergedCategories: catMerge.autoMergedCount,
      autoMergedDecks: deckMerge.autoMergedCount,
      autoMergedCards: cardMerge.autoMergedCount,
      autoMergedNotes: noteMerge.autoMergedCount,
      reviewsMerged,
      fsrsReplayedCards,
      conflictsCount: conflicts.length,
    },
  };
}

/**
 * Applies user conflict choices (bulk or per-record) to a `SyncMergeResult`.
 * Preserves all non-conflicting merged data and replays FSRS-6 if any review event changed.
 */
export function applyConflictResolutions(
  result: SyncMergeResult,
  choices: Record<string, SyncResolutionChoice>,
  schedulingSettings: SchedulingSettings = DEFAULT_SCHEDULING_SETTINGS,
): RushCollection {
  const next: RushCollection = {
    ...result.autoMergedCollection,
    categories: [...result.autoMergedCollection.categories],
    decks: [...result.autoMergedCollection.decks],
    cards: [...result.autoMergedCollection.cards],
    deckNotes: [...result.autoMergedCollection.deckNotes],
    reviewHistory: [...result.autoMergedCollection.reviewHistory],
  };

  let needsReviewReplayCardIds = new Set<string>();

  for (const conflict of result.conflicts) {
    const choice = choices[conflict.key] ?? 'PC';
    const winner = choice === 'ANDROID' ? conflict.androidRecord : conflict.pcRecord;
    if (conflict.entityType === 'category') {
      const w = winner as CategoryEntity;
      const idx = next.categories.findIndex((c) => c.id === w.id);
      if (idx >= 0) next.categories[idx] = w;
      else next.categories.push(w);
    } else if (conflict.entityType === 'deck') {
      const w = winner as DeckEntity;
      const idx = next.decks.findIndex((d) => d.id === w.id);
      if (idx >= 0) next.decks[idx] = w;
      else next.decks.push(w);
    } else if (conflict.entityType === 'card') {
      const w = winner as CardEntity;
      const idx = next.cards.findIndex((c) => c.id === w.id);
      if (idx >= 0) {
        // Keep merged scheduling stats while taking the chosen content fields
        const cur = next.cards[idx];
        next.cards[idx] = {
          ...cur,
          front: w.front,
          back: w.back,
          notes: w.notes,
          deckId: w.deckId,
          categoryId: w.categoryId,
          cardType: w.cardType,
          typeMetadataJson: w.typeMetadataJson,
          isFavorite: w.isFavorite,
          deletedAt: w.deletedAt,
          updatedAt: Math.max(cur.updatedAt, w.updatedAt),
        };
      } else {
        next.cards.push(w);
      }
    } else if (conflict.entityType === 'note') {
      const w = winner as DeckNoteEntity;
      const idx = next.deckNotes.findIndex((n) => n.id === w.id);
      if (idx >= 0) next.deckNotes[idx] = w;
      else next.deckNotes.push(w);
    } else if (conflict.entityType === 'review') {
      const w = winner as ReviewHistoryEntity;
      const idx = next.reviewHistory.findIndex((r) => r.id === w.id);
      if (idx >= 0) next.reviewHistory[idx] = w;
      else next.reviewHistory.push(w);
      needsReviewReplayCardIds.add(w.cardId);
    }
  }

  if (needsReviewReplayCardIds.size > 0) {
    next.cards = next.cards.map((card) => {
      if (!needsReviewReplayCardIds.has(card.id)) return card;
      const events = next.reviewHistory.filter((h) => h.cardId === card.id);
      return replayCardScheduleFromHistory(card, events, next.fsrsParameterSets, schedulingSettings);
    });
  }

  return next;
}
