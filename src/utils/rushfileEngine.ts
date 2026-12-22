import JSZip from 'jszip';
import {
  createDefaultFsrsParameterSet,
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
  computeNoteContentHash,
  decodeNoteDocument,
  extractAttachmentFileNames,
  resolveEffectiveCardType,
} from './noteCodec';
import { createUuid, sha256Hex } from './sha256';

export const RUSH_NATIVE_FORMAT_ID = 'RUSH_NATIVE_ARCHIVE';
export const LEGACY_RUSH_FULL_FORMAT_ID = 'RUSH_FULL_ARCHIVE';
export const LEGACY_RUSH_APKJ_FORMAT_ID = 'RUSH_APKJ_ARCHIVE';
export const SUPPORTED_RUSH_ARCHIVE_FORMATS = new Set<string>([
  RUSH_NATIVE_FORMAT_ID,
  LEGACY_RUSH_FULL_FORMAT_ID,
  LEGACY_RUSH_APKJ_FORMAT_ID,
]);
export const RUSHFILE_FORMAT_ID = RUSH_NATIVE_FORMAT_ID;
export const RUSHFILE_CURRENT_VERSION = 2;
/** Supports reading Android v1-v4 native archives (incl. 3-tier Program/Course/Topic counts & payloads) while rejecting v5+ */
export const RUSHFILE_MAX_SUPPORTED_READ_VERSION = 4;
export const RUSHFILE_EXTENSION = 'rush';
export const RUSHFILE_MANIFEST_ENTRY = 'manifest.json';
export const RUSHFILE_PAYLOAD_ENTRY = 'payload.json';
export const RUSHFILE_MEDIA_PREFIX = 'media/note_attachments/';
export const RUSHFILE_CARD_IMAGE_PREFIX = 'media/card_images/';
export const ANDROID_NOTE_MEDIA_PREFIX = 'note_attachments/';
export const ANDROID_CARD_IMAGE_PREFIX = 'images/';
export const RUSHFILE_ICON_ENTRY = 'rush_apkg_icon.webp';

export const APKG_RUSH_CATEGORIES_ENTRY = 'rush_categories_meta.json';
export const APKG_RUSH_NOTES_ENTRY = 'rush_notes_meta.json';
export const APKG_RUSH_NOTES_MEDIA_PREFIX = 'rush_notes_media/';

export type RushFileErrorCode =
  | 'CORRUPTED_ARCHIVE'
  | 'MISSING_MANIFEST'
  | 'INVALID_MANIFEST'
  | 'UNSUPPORTED_FORMAT'
  | 'INCOMPATIBLE_VERSION'
  | 'MISSING_PAYLOAD'
  | 'INVALID_PAYLOAD'
  | 'CHECKSUM_MISMATCH'
  | 'MISSING_ATTACHMENT';

export class RushFileError extends Error {
  readonly code: RushFileErrorCode;
  constructor(code: RushFileErrorCode, message: string) {
    super(message);
    this.name = 'RushFileError';
    this.code = code;
  }
}

export interface RushFileAttachmentManifest {
  fileName: string;
  archivePath: string;
  displayName: string;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  kind: 'NOTE_ATTACHMENT' | 'CARD_IMAGE';
}

export interface RushFileManifest {
  format: string;
  formatVersion: number;
  minReaderVersion: number;
  appName: 'RUSH';
  appVersion: string;
  exportedAt: number;
  scope: 'FULL' | 'SELECTED_DECKS';
  includeProgress?: boolean;
  deckCount: number;
  cardCount: number;
  cardTypeBreakdown: {
    basic: number;
    cloze: number;
    multipleChoice: number;
  };
  categoryCount: number;
  categorizedDeckCount?: number;
  /** Android v4 3-tier category breakdown */
  programCount?: number;
  courseCount?: number;
  topicCount?: number;
  noteCount: number;
  attachmentCount: number;
  reviewHistoryCount: number;
  /** Android v3/v4 manifest alias for reviewHistoryCount */
  historyCount?: number;
  /** Additive count of exported FSRS parameter sets (optional for legacy readers) */
  parameterSetCount?: number;
  payloadSha256: string;
  attachments: RushFileAttachmentManifest[];
}

export interface RushFilePayload {
  schemaVersion?: number;
  categories: CategoryEntity[];
  decks: DeckEntity[];
  cards: CardEntity[];
  cardImages: CardImageEntity[];
  reviewHistory: ReviewHistoryEntity[];
  deckNotes: DeckNoteEntity[];
  /** Additive FSRS-6 parameter-set storage (optional for backward compatibility) */
  fsrsParameterSets?: FsrsParameterSetEntity[];
  /** Preserved Android v4 archive arrays so round-tripping never drops Android state */
  settings?: { key: string; value: string }[];
  diagnosticAssessments?: Record<string, unknown>[];
  diagnosticQuestionResults?: Record<string, unknown>[];
  cramSessions?: Record<string, unknown>[];
  cramQuestionStates?: Record<string, unknown>[];
  activityLogs?: Record<string, unknown>[];
}

export interface BinaryAttachmentRecord {
  fileName: string;
  displayName: string;
  mimeType: string;
  bytes: Uint8Array;
}

export interface RushFileInspectResult {
  manifest: RushFileManifest;
  payload: RushFilePayload;
  attachments: Map<string, BinaryAttachmentRecord>;
  warnings: string[];
}

export interface ApkgInspectResult {
  format: 'APKG';
  deckCount: number;
  cardCount: number;
  noteCount: number;
  categoryCount: number;
  hasCategorizationMetadata: boolean;
  hasNotesMetadata: boolean;
  hasProgress: boolean;
  payload: RushFilePayload;
  attachments: Map<string, BinaryAttachmentRecord>;
  warnings: string[];
}

export type DuplicateStrategy = 'SKIP' | 'MERGE' | 'KEEP_BOTH';

export interface ImportSummary {
  decksAdded: number;
  decksSkipped: number;
  decksMerged: number;
  cardsAdded: number;
  cardsSkipped: number;
  categoriesAdded: number;
  notesAdded: number;
  notesSkipped: number;
  attachmentsRestored: number;
  historyRestored: number;
}

export function buildStandardRushFilename(
  extension: 'rush' | 'apkg' | 'rushfile' = 'rush',
  timestamp = Date.now(),
): string {
  const d = new Date(timestamp);
  const pad = (n: number) => String(n).padStart(2, '0');
  let hours = d.getHours();
  const ampm = hours >= 12 ? 'PM' : 'AM';
  hours = hours % 12 || 12;
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(hours)}-${pad(d.getMinutes())}-${pad(d.getSeconds())} ${ampm} RUSH.${extension}`;
}

export async function detectRushPackageType(
  data: Uint8Array | ArrayBuffer,
): Promise<'RUSH' | 'APKG' | 'UNKNOWN'> {
  try {
    const zip = await JSZip.loadAsync(data);
    if (zip.file(RUSHFILE_MANIFEST_ENTRY) && zip.file(RUSHFILE_PAYLOAD_ENTRY)) {
      return 'RUSH';
    }
    if (
      zip.file('collection.anki2.json') ||
      zip.file('collection.anki21b') ||
      zip.file('collection.anki21') ||
      zip.file('collection.anki2')
    ) {
      return 'APKG';
    }
    return 'UNKNOWN';
  } catch {
    return 'UNKNOWN';
  }
}

function selectScopedData(
  collection: RushCollection,
  deckIds: Set<string> | null,
  includeProgress: boolean,
): RushFilePayload {
  const activeDecks = collection.decks.filter((d) => !d.deletedAt);
  const scopedDecks = deckIds ? activeDecks.filter((d) => deckIds.has(d.id)) : activeDecks;
  const scopedDeckIds = new Set(scopedDecks.map((d) => d.id));

  const cards = collection.cards
    .filter((c) => !c.deletedAt && scopedDeckIds.has(c.deckId))
    .map((c) =>
      includeProgress
        ? c
        : {
            ...c,
            status: 'NEW' as const,
            stability: 0,
            intervalDays: 0,
            previousIntervalDays: 0,
            learningStepIndex: 0,
            reviewCount: 0,
            correctCount: 0,
            lapses: 0,
            lastReviewedAt: null,
            dueAt: null,
          },
    );
  const cardIdSet = new Set(cards.map((c) => c.id));
  const cardImages = collection.cardImages.filter((img) => cardIdSet.has(img.cardId));

  const usedCategoryIds = new Set<string>();
  for (const d of scopedDecks) {
    if (d.categoryId) usedCategoryIds.add(d.categoryId);
    if (d.programCategoryId) usedCategoryIds.add(d.programCategoryId);
    if (d.courseCategoryId) usedCategoryIds.add(d.courseCategoryId);
    if (d.topicCategoryId) usedCategoryIds.add(d.topicCategoryId);
  }
  for (const c of cards) if (c.categoryId) usedCategoryIds.add(c.categoryId);

  const activeCategories = collection.categories.filter((cat) => !cat.deletedAt);
  // Preserve full parent chain for included categories
  const categoryMap = new Map(activeCategories.map((c) => [c.id, c]));
  const includedCategoryIds = new Set<string>();
  for (const cid of usedCategoryIds) {
    let cur: string | null = cid;
    let depth = 0;
    while (cur && depth < 12) {
      if (includedCategoryIds.has(cur)) break;
      const cat = categoryMap.get(cur);
      if (!cat) break;
      includedCategoryIds.add(cur);
      cur = cat.parentCategoryId;
      depth++;
    }
  }
  const categories = deckIds
    ? activeCategories.filter((c) => includedCategoryIds.has(c.id))
    : activeCategories;

  const deckNotes = collection.deckNotes.filter((n) => !n.deletedAt && scopedDeckIds.has(n.deckId));
  const reviewHistory = includeProgress
    ? collection.reviewHistory.filter((h) => !h.deletedAt && scopedDeckIds.has(h.deckId) && cardIdSet.has(h.cardId))
    : [];

  const fsrsParameterSets: FsrsParameterSetEntity[] =
    Array.isArray(collection.fsrsParameterSets) && collection.fsrsParameterSets.length > 0
      ? collection.fsrsParameterSets.map((p) => ({ ...p, parameters: [...p.parameters] }))
      : [createDefaultFsrsParameterSet()];

  return {
    schemaVersion: RUSHFILE_CURRENT_VERSION,
    categories,
    decks: scopedDecks,
    cards,
    cardImages,
    reviewHistory,
    deckNotes,
    fsrsParameterSets,
    ...(collection.androidSettings?.length ? { settings: collection.androidSettings } : {}),
    ...(collection.diagnosticAssessments?.length ? { diagnosticAssessments: collection.diagnosticAssessments } : {}),
    ...(collection.diagnosticQuestionResults?.length ? { diagnosticQuestionResults: collection.diagnosticQuestionResults } : {}),
    ...(collection.cramSessions?.length ? { cramSessions: collection.cramSessions } : {}),
    ...(collection.cramQuestionStates?.length ? { cramQuestionStates: collection.cramQuestionStates } : {}),
    ...(collection.activityLogs?.length ? { activityLogs: collection.activityLogs } : {}),
  };
}

/**
 * Builds a complete, versioned, SHA-256 verified `.rushfile` ZIP archive preserving
 * every RUSH-specific entity, card type (BASIC/CLOZE/MCQ), category hierarchy, rich note,
 * original PDF/DOC/DOCX binary, and card/note image.
 */
export async function buildRushFileArchive(params: {
  collection: RushCollection;
  deckIds: Set<string> | null;
  includeProgress?: boolean;
  readAttachment: (fileName: string) => Promise<BinaryAttachmentRecord | null>;
  iconBytes?: Uint8Array | null;
  exportedAt?: number;
}): Promise<{ blobBytes: Uint8Array; manifest: RushFileManifest; payload: RushFilePayload }> {
  const {
    collection,
    deckIds,
    includeProgress = true,
    readAttachment,
    iconBytes = null,
    exportedAt = Date.now(),
  } = params;

  const payload = selectScopedData(collection, deckIds, includeProgress);
  const zip = new JSZip();

  // Embed exact RUSH export icon inside the archive
  if (iconBytes && iconBytes.byteLength > 0) {
    zip.file(RUSHFILE_ICON_ENTRY, iconBytes, { compression: 'STORE' });
  }

  // Collect referenced note attachments and card images (deduplicated by fileName to save storage & RAM)
  const attachmentManifests: RushFileAttachmentManifest[] = [];
  const addedFileNames = new Set<string>();

  for (const note of payload.deckNotes) {
    const doc = decodeNoteDocument(note.contentJson);
    const refs = extractAttachmentFileNames(doc);
    for (const fileName of refs) {
      if (addedFileNames.has(fileName)) continue;
      const archivePath = `${RUSHFILE_MEDIA_PREFIX}${fileName}`;
      const record = await readAttachment(fileName);
      if (!record) continue;
      const digest = await sha256Hex(record.bytes);
      zip.file(archivePath, record.bytes, { compression: 'DEFLATE' });
      addedFileNames.add(fileName);
      attachmentManifests.push({
        fileName,
        archivePath,
        displayName: record.displayName || fileName,
        mimeType: record.mimeType || 'application/octet-stream',
        sizeBytes: record.bytes.byteLength,
        sha256: digest,
        kind: 'NOTE_ATTACHMENT',
      });
    }
  }

  for (const img of payload.cardImages) {
    if (addedFileNames.has(img.fileName)) continue;
    const archivePath = `${RUSHFILE_CARD_IMAGE_PREFIX}${img.fileName}`;
    const record = await readAttachment(img.fileName);
    if (!record) continue;
    const digest = await sha256Hex(record.bytes);
    zip.file(archivePath, record.bytes, { compression: 'STORE' });
    addedFileNames.add(img.fileName);
    attachmentManifests.push({
      fileName: img.fileName,
      archivePath,
      displayName: record.displayName || img.fileName,
      mimeType: img.mimeType || record.mimeType || 'image/png',
      sizeBytes: record.bytes.byteLength,
      sha256: digest,
      kind: 'CARD_IMAGE',
    });
  }

  const payloadJson = JSON.stringify(payload);
  const payloadSha256 = await sha256Hex(payloadJson);
  zip.file(RUSHFILE_PAYLOAD_ENTRY, payloadJson, { compression: 'DEFLATE' });

  const cardTypeBreakdown = {
    basic: payload.cards.filter((c) => resolveEffectiveCardType(c) === 'BASIC').length,
    cloze: payload.cards.filter((c) => resolveEffectiveCardType(c) === 'CLOZE').length,
    multipleChoice: payload.cards.filter((c) => resolveEffectiveCardType(c) === 'MULTIPLE_CHOICE').length,
  };

  const activePayloadCats = payload.categories.filter((c) => !c.deletedAt);
  const manifest: RushFileManifest = {
    format: RUSH_NATIVE_FORMAT_ID,
    formatVersion: RUSHFILE_CURRENT_VERSION,
    minReaderVersion: 1,
    appName: 'RUSH',
    appVersion: '2.2.0',
    exportedAt,
    scope: deckIds ? 'SELECTED_DECKS' : 'FULL',
    includeProgress,
    deckCount: payload.decks.length,
    cardCount: payload.cards.length,
    cardTypeBreakdown,
    categoryCount: activePayloadCats.length,
    categorizedDeckCount: payload.decks.filter(
      (d) =>
        !d.deletedAt &&
        Boolean(d.categoryId || d.programCategoryId || d.courseCategoryId || d.topicCategoryId),
    ).length,
    programCount: activePayloadCats.filter((c) => c.level === 'PROGRAM').length,
    courseCount: activePayloadCats.filter((c) => c.level === 'COURSE').length,
    topicCount: activePayloadCats.filter((c) => c.level === 'TOPIC').length,
    noteCount: payload.deckNotes.length,
    attachmentCount: attachmentManifests.length,
    reviewHistoryCount: payload.reviewHistory.length,
    historyCount: payload.reviewHistory.length,
    parameterSetCount: payload.fsrsParameterSets?.length ?? 0,
    payloadSha256,
    attachments: attachmentManifests,
  };

  zip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(manifest, null, 2), { compression: 'DEFLATE' });

  const blobBytes = await zip.generateAsync({ type: 'uint8array', compression: 'DEFLATE' });
  return { blobBytes, manifest, payload };
}

/**
 * Strictly validates and inspects a `.rushfile` archive, verifying ZIP integrity,
 * format identifier, version compatibility, payload SHA-256 digest, attachment SHA-256
 * digests, and required entity structure.
 */
export async function inspectRushFileArchive(
  data: Uint8Array | ArrayBuffer,
): Promise<RushFileInspectResult> {
  let zip: JSZip;
  try {
    zip = await JSZip.loadAsync(data);
  } catch {
    throw new RushFileError(
      'CORRUPTED_ARCHIVE',
      'This file is not a valid .rush archive or it is corrupted/incomplete.',
    );
  }

  const manifestEntry = zip.file(RUSHFILE_MANIFEST_ENTRY);
  if (!manifestEntry) {
    throw new RushFileError(
      'MISSING_MANIFEST',
      'Missing manifest.json inside the .rush archive. The file may be incomplete or from an unsupported format.',
    );
  }

  let manifest: RushFileManifest;
  try {
    const raw = await manifestEntry.async('text');
    manifest = JSON.parse(raw) as RushFileManifest;
  } catch {
    throw new RushFileError(
      'INVALID_MANIFEST',
      'Could not parse manifest.json. The .rush metadata is corrupted.',
    );
  }

  if (!manifest.format || !SUPPORTED_RUSH_ARCHIVE_FORMATS.has(manifest.format)) {
    throw new RushFileError(
      'UNSUPPORTED_FORMAT',
      `Unsupported archive format "${String(manifest.format ?? 'unknown')}". Expected "${RUSH_NATIVE_FORMAT_ID}".`,
    );
  }

  if (
    typeof manifest.formatVersion !== 'number' ||
    !Number.isInteger(manifest.formatVersion) ||
    manifest.formatVersion < 1 ||
    (typeof manifest.minReaderVersion === 'number' &&
      manifest.minReaderVersion > RUSHFILE_MAX_SUPPORTED_READ_VERSION) ||
    manifest.formatVersion > RUSHFILE_MAX_SUPPORTED_READ_VERSION
  ) {
    throw new RushFileError(
      'INCOMPATIBLE_VERSION',
      `Incompatible .rush version (v${manifest.formatVersion}). This version of RUSH supports v1–v${RUSHFILE_MAX_SUPPORTED_READ_VERSION}.`,
    );
  }

  const payloadEntry = zip.file(RUSHFILE_PAYLOAD_ENTRY);
  if (!payloadEntry) {
    throw new RushFileError(
      'MISSING_PAYLOAD',
      'Missing payload.json inside the .rush archive. The backup appears truncated.',
    );
  }

  const payloadRaw = await payloadEntry.async('text');
  const computedPayloadSha = await sha256Hex(payloadRaw);
  if (manifest.payloadSha256 && computedPayloadSha !== manifest.payloadSha256) {
    throw new RushFileError(
      'CHECKSUM_MISMATCH',
      'Integrity check failed: payload.json checksum does not match manifest.json. The file may be corrupted or modified.',
    );
  }

  let payload: RushFilePayload;
  try {
    payload = JSON.parse(payloadRaw) as RushFilePayload;
  } catch {
    throw new RushFileError(
      'INVALID_PAYLOAD',
      'Could not parse payload.json. The deck data inside this .rush archive is corrupted.',
    );
  }

  if (
    !payload ||
    !Array.isArray(payload.decks) ||
    !Array.isArray(payload.cards)
  ) {
    throw new RushFileError(
      'INVALID_PAYLOAD',
      'Invalid .rush schema: missing required decks or cards arrays.',
    );
  }
  if (!Array.isArray(payload.categories)) {
    payload.categories = [];
  }
  if (!Array.isArray(payload.deckNotes)) {
    payload.deckNotes = [];
  }

  // Validate and extract every attachment listed in the manifest
  const attachments = new Map<string, BinaryAttachmentRecord>();
  const warnings: string[] = [];
  const list = Array.isArray(manifest.attachments) ? manifest.attachments : [];

  for (const meta of list) {
    const entry = zip.file(meta.archivePath);
    if (!entry) {
      throw new RushFileError(
        'MISSING_ATTACHMENT',
        `Archive is incomplete: missing embedded attachment "${meta.displayName || meta.fileName}".`,
      );
    }
    const bytes = await entry.async('uint8array');
    const actualSha = await sha256Hex(bytes);
    if (meta.sha256 && actualSha !== meta.sha256) {
      throw new RushFileError(
        'CHECKSUM_MISMATCH',
        `Integrity check failed for attachment "${meta.displayName || meta.fileName}".`,
      );
    }
    attachments.set(meta.fileName, {
      fileName: meta.fileName,
      displayName: meta.displayName || meta.fileName,
      mimeType: meta.mimeType || guessMimeFromName(meta.fileName),
      bytes,
    });
  }

  // Also capture any Android `images/` or `note_attachments/` entries omitted from legacy manifests
  for (const key of Object.keys(zip.files)) {
    const isAndroidImg = key.startsWith(ANDROID_CARD_IMAGE_PREFIX);
    const isAndroidNote = key.startsWith(ANDROID_NOTE_MEDIA_PREFIX);
    if (!isAndroidImg && !isAndroidNote) continue;
    const entry = zip.file(key);
    if (!entry || entry.dir) continue;
    const fileName = key.slice(isAndroidImg ? ANDROID_CARD_IMAGE_PREFIX.length : ANDROID_NOTE_MEDIA_PREFIX.length);
    if (!fileName || attachments.has(fileName)) continue;
    const bytes = await entry.async('uint8array');
    attachments.set(fileName, {
      fileName,
      displayName: fileName,
      mimeType: guessMimeFromName(fileName),
      bytes,
    });
  }

  if (manifest.deckCount !== payload.decks.length) {
    warnings.push(`Manifest lists ${manifest.deckCount} deck(s) but payload contains ${payload.decks.length}.`);
  }
  if (manifest.cardCount !== payload.cards.length) {
    warnings.push(`Manifest lists ${manifest.cardCount} card(s) but payload contains ${payload.cards.length}.`);
  }

  const normalizedReviewHistory = Array.isArray(payload.reviewHistory)
    ? payload.reviewHistory.map((h) =>
        h && typeof h.reviewType === 'string'
          ? { ...h, reviewType: normalizeReviewType(h.reviewType) }
          : h,
      )
    : [];
  const normalizedManifest: RushFileManifest = {
    ...manifest,
    reviewHistoryCount:
      typeof manifest.reviewHistoryCount === 'number'
        ? manifest.reviewHistoryCount
        : typeof manifest.historyCount === 'number'
          ? manifest.historyCount
          : normalizedReviewHistory.length,
  };

  return {
    manifest: normalizedManifest,
    payload: {
      ...payload,
      cardImages: Array.isArray(payload.cardImages) ? payload.cardImages : [],
      reviewHistory: normalizedReviewHistory,
      fsrsParameterSets: Array.isArray(payload.fsrsParameterSets) ? payload.fsrsParameterSets : [],
    },
    attachments,
    warnings,
  };
}

/**
 * Builds an Anki-interoperable `.apkg` archive preserving APKG compatibility
 * while automatically embedding RUSH categorization metadata, deck notes,
 * note media, and the exact RUSH APKG icon asset.
 */
export async function buildApkgArchive(params: {
  collection: RushCollection;
  deckIds: Set<string> | null;
  includeProgress: boolean;
  readAttachment: (fileName: string) => Promise<BinaryAttachmentRecord | null>;
  iconBytes?: Uint8Array | null;
  exportedAt?: number;
}): Promise<{ blobBytes: Uint8Array; payload: RushFilePayload }> {
  const {
    collection,
    deckIds,
    includeProgress,
    readAttachment,
    iconBytes = null,
    exportedAt = Date.now(),
  } = params;

  const payload = selectScopedData(collection, deckIds, includeProgress);
  const zip = new JSZip();

  if (iconBytes && iconBytes.byteLength > 0) {
    zip.file(RUSHFILE_ICON_ENTRY, iconBytes, { compression: 'STORE' });
  }

  // Standard APKG collection marker + portable deck/card snapshot
  const ankiMediaMap: Record<string, string> = {};
  let mediaIndex = 0;

  for (const img of payload.cardImages) {
    const rec = await readAttachment(img.fileName);
    if (!rec) continue;
    const key = String(mediaIndex++);
    ankiMediaMap[key] = img.fileName;
    zip.file(key, rec.bytes, { compression: 'STORE' });
  }

  // Embed portable Anki-style collection payload
  zip.file(
    'collection.anki2.json',
    JSON.stringify({
      format: 'ANKI_APKG_COMPAT',
      exportedAt,
      includeProgress,
      decks: payload.decks,
      cards: payload.cards,
      reviewHistory: payload.reviewHistory,
      cardImages: payload.cardImages,
      fsrsParameterSets: payload.fsrsParameterSets ?? [],
    }),
    { compression: 'DEFLATE' },
  );
  zip.file('media', JSON.stringify(ankiMediaMap), { compression: 'DEFLATE' });

  // Automatic RUSH categorization metadata (mirrors ApkgPackageManager + v4 3-tier links)
  zip.file(
    APKG_RUSH_CATEGORIES_ENTRY,
    JSON.stringify({
      version: 1,
      categories: payload.categories,
      deckAssignments: Object.fromEntries(
        payload.decks.filter((d) => d.categoryId).map((d) => [d.id, d.categoryId]),
      ),
      deckTierAssignments: Object.fromEntries(
        payload.decks
          .filter((d) => d.programCategoryId || d.courseCategoryId || d.topicCategoryId)
          .map((d) => [
            d.id,
            {
              programCategoryId: d.programCategoryId ?? null,
              courseCategoryId: d.courseCategoryId ?? null,
              topicCategoryId: d.topicCategoryId ?? null,
            },
          ]),
      ),
      cardAssignments: Object.fromEntries(
        payload.cards.filter((c) => c.categoryId).map((c) => [c.id, c.categoryId]),
      ),
    }),
    { compression: 'DEFLATE' },
  );

  // Automatic deck-scoped notes + note media
  zip.file(
    APKG_RUSH_NOTES_ENTRY,
    JSON.stringify({
      version: 1,
      deckNotes: payload.deckNotes,
    }),
    { compression: 'DEFLATE' },
  );

  const addedMedia = new Set<string>();
  for (const note of payload.deckNotes) {
    const doc = decodeNoteDocument(note.contentJson);
    for (const fileName of extractAttachmentFileNames(doc)) {
      if (addedMedia.has(fileName)) continue;
      const rec = await readAttachment(fileName);
      if (!rec) continue;
      zip.file(`${APKG_RUSH_NOTES_MEDIA_PREFIX}${fileName}`, rec.bytes, { compression: 'DEFLATE' });
      addedMedia.add(fileName);
    }
  }

  const blobBytes = await zip.generateAsync({ type: 'uint8array', compression: 'DEFLATE' });
  return { blobBytes, payload };
}

export async function inspectApkgArchive(data: Uint8Array | ArrayBuffer): Promise<ApkgInspectResult> {
  let zip: JSZip;
  try {
    zip = await JSZip.loadAsync(data);
  } catch {
    throw new RushFileError(
      'CORRUPTED_ARCHIVE',
      'This file is not a valid .apkg package or it is corrupted.',
    );
  }

  const compatEntry = zip.file('collection.anki2.json');
  const warnings: string[] = [];
  if (!compatEntry) {
    if (zip.file('collection.anki2') || zip.file('collection.anki21b') || zip.file('collection.anki21')) {
      throw new RushFileError(
        'UNSUPPORTED_FORMAT',
        'SQLite-based Anki .apkg files require the native Android RUSH app. This web preview imports RUSH-exported .apkg and .rushfile archives.',
      );
    }
    throw new RushFileError('MISSING_PAYLOAD', 'No Anki collection data found inside this .apkg archive.');
  }

  let base: {
    includeProgress?: boolean;
    decks?: DeckEntity[];
    cards?: CardEntity[];
    reviewHistory?: ReviewHistoryEntity[];
    cardImages?: CardImageEntity[];
    fsrsParameterSets?: FsrsParameterSetEntity[];
  };
  try {
    base = JSON.parse(await compatEntry.async('text'));
  } catch {
    throw new RushFileError('INVALID_PAYLOAD', 'Could not read Anki collection metadata from .apkg.');
  }

  let categories: CategoryEntity[] = [];
  let deckAssignments: Record<string, string | null> = {};
  let deckTierAssignments: Record<
    string,
    {
      programCategoryId?: string | null;
      courseCategoryId?: string | null;
      topicCategoryId?: string | null;
    }
  > = {};
  let cardAssignments: Record<string, string | null> = {};
  const catEntry = zip.file(APKG_RUSH_CATEGORIES_ENTRY);
  const hasCategorizationMetadata = Boolean(catEntry);
  if (catEntry) {
    try {
      const catJson = JSON.parse(await catEntry.async('text')) as {
        categories?: CategoryEntity[];
        deckAssignments?: Record<string, string | null>;
        deckTierAssignments?: Record<
          string,
          {
            programCategoryId?: string | null;
            courseCategoryId?: string | null;
            topicCategoryId?: string | null;
          }
        >;
        cardAssignments?: Record<string, string | null>;
      };
      categories = Array.isArray(catJson.categories) ? catJson.categories : [];
      if (catJson.deckAssignments && typeof catJson.deckAssignments === 'object') {
        deckAssignments = catJson.deckAssignments;
      }
      if (catJson.deckTierAssignments && typeof catJson.deckTierAssignments === 'object') {
        deckTierAssignments = catJson.deckTierAssignments;
      }
      if (catJson.cardAssignments && typeof catJson.cardAssignments === 'object') {
        cardAssignments = catJson.cardAssignments;
      }
    } catch {
      warnings.push('Could not read embedded RUSH categorization metadata.');
    }
  }

  let deckNotes: DeckNoteEntity[] = [];
  const notesEntry = zip.file(APKG_RUSH_NOTES_ENTRY);
  const hasNotesMetadata = Boolean(notesEntry);
  if (notesEntry) {
    try {
      const notesJson = JSON.parse(await notesEntry.async('text')) as { deckNotes?: DeckNoteEntity[] };
      deckNotes = Array.isArray(notesJson.deckNotes) ? notesJson.deckNotes : [];
    } catch {
      warnings.push('Could not read embedded RUSH deck notes.');
    }
  }

  const attachments = new Map<string, BinaryAttachmentRecord>();
  const mediaKeys = Object.keys(zip.files).filter((k) => k.startsWith(APKG_RUSH_NOTES_MEDIA_PREFIX));
  for (const key of mediaKeys) {
    const entry = zip.file(key);
    if (!entry || entry.dir) continue;
    const fileName = key.slice(APKG_RUSH_NOTES_MEDIA_PREFIX.length);
    const bytes = await entry.async('uint8array');
    attachments.set(fileName, {
      fileName,
      displayName: fileName,
      mimeType: guessMimeFromName(fileName),
      bytes,
    });
  }

  const mediaEntry = zip.file('media');
  if (mediaEntry) {
    try {
      const mediaMap = JSON.parse(await mediaEntry.async('text')) as Record<string, string>;
      for (const [idxKey, fileName] of Object.entries(mediaMap)) {
        const entry = zip.file(idxKey);
        if (!entry) continue;
        const bytes = await entry.async('uint8array');
        attachments.set(fileName, {
          fileName,
          displayName: fileName,
          mimeType: guessMimeFromName(fileName),
          bytes,
        });
      }
    } catch {
      warnings.push('Could not read media manifest from .apkg.');
    }
  }

  const decks = (Array.isArray(base.decks) ? base.decks : []).map((d) => {
    const tier = deckTierAssignments[d.id];
    const assignedCat = deckAssignments[d.id];
    const programCategoryId = d.programCategoryId ?? tier?.programCategoryId ?? null;
    const courseCategoryId = d.courseCategoryId ?? tier?.courseCategoryId ?? null;
    const topicCategoryId = d.topicCategoryId ?? tier?.topicCategoryId ?? null;
    const categoryId =
      d.categoryId ?? assignedCat ?? topicCategoryId ?? courseCategoryId ?? programCategoryId ?? null;
    return {
      ...d,
      categoryId,
      programCategoryId,
      courseCategoryId,
      topicCategoryId,
    };
  });
  const cards = (Array.isArray(base.cards) ? base.cards : []).map((c) => {
    const assignedCat = cardAssignments[c.id];
    return assignedCat && !c.categoryId ? { ...c, categoryId: assignedCat } : c;
  });
  const reviewHistory = Array.isArray(base.reviewHistory) ? base.reviewHistory : [];
  const cardImages = Array.isArray(base.cardImages) ? base.cardImages : [];
  const fsrsParameterSets = Array.isArray(base.fsrsParameterSets) ? base.fsrsParameterSets : [];

  return {
    format: 'APKG',
    deckCount: decks.length,
    cardCount: cards.length,
    noteCount: deckNotes.length,
    categoryCount: categories.length,
    hasCategorizationMetadata,
    hasNotesMetadata,
    hasProgress: Boolean(base.includeProgress || reviewHistory.length > 0),
    payload: {
      schemaVersion: 1,
      categories,
      decks,
      cards,
      cardImages,
      reviewHistory,
      deckNotes,
      fsrsParameterSets,
    },
    attachments,
    warnings,
  };
}

function guessMimeFromName(fileName: string): string {
  const lower = fileName.toLowerCase();
  if (lower.endsWith('.pdf')) return 'application/pdf';
  if (lower.endsWith('.docx')) return 'application/vnd.openxmlformats-officedocument.wordprocessingml.document';
  if (lower.endsWith('.doc')) return 'application/msword';
  if (lower.endsWith('.png')) return 'image/png';
  if (lower.endsWith('.jpg') || lower.endsWith('.jpeg')) return 'image/jpeg';
  if (lower.endsWith('.webp')) return 'image/webp';
  return 'application/octet-stream';
}

/**
 * Pure collection merger for restoring `.rushfile` or `.apkg` payloads with
 * duplicate strategies, case-insensitive category matching, and note hash deduplication.
 */
export async function applyImportPayloadToCollection(params: {
  existing: RushCollection;
  payload: RushFilePayload;
  strategy: DuplicateStrategy;
  includeCategorization: boolean;
  attachmentCount: number;
}): Promise<{ nextCollection: RushCollection; summary: ImportSummary }> {
  const { existing, payload, strategy, includeCategorization, attachmentCount } = params;

  const categories = [...existing.categories];
  const decks = [...existing.decks];
  const cards = [...existing.cards];
  const cardImages = [...existing.cardImages];
  const deckNotes = [...existing.deckNotes];
  const reviewHistory = existing.reviewHistory.map((h) =>
    typeof h.reviewType === 'string' ? { ...h, reviewType: normalizeReviewType(h.reviewType) } : h,
  );

  const summary: ImportSummary = {
    decksAdded: 0,
    decksSkipped: 0,
    decksMerged: 0,
    cardsAdded: 0,
    cardsSkipped: 0,
    categoriesAdded: 0,
    notesAdded: 0,
    notesSkipped: 0,
    attachmentsRestored: attachmentCount,
    historyRestored: 0,
  };

  // Map imported category IDs with topological parent-first resolution, preserving hierarchy & avoiding duplicates
  const categoryIdMap = new Map<string, string>();
  if (includeCategorization) {
    const activeIncomingCats = payload.categories.filter((c) => !c.deletedAt);
    const incomingCatById = new Map(activeIncomingCats.map((c) => [c.id, c]));
    const referencedCatIds = new Set<string>();
    const markWithAncestors = (catId: string | null | undefined) => {
      let cur = catId;
      const visited = new Set<string>();
      while (cur && !visited.has(cur)) {
        visited.add(cur);
        referencedCatIds.add(cur);
        cur = incomingCatById.get(cur)?.parentCategoryId ?? null;
      }
    };
    for (const d of payload.decks) {
      if (!d.deletedAt) {
        markWithAncestors(d.categoryId);
        markWithAncestors(d.programCategoryId);
        markWithAncestors(d.courseCategoryId);
        markWithAncestors(d.topicCategoryId);
      }
    }
    for (const c of payload.cards) {
      if (!c.deletedAt) markWithAncestors(c.categoryId);
    }

    const byId = new Map(categories.map((c) => [c.id, c]));
    const activeByParentAndName = new Map<string, CategoryEntity>();
    const makeKey = (parentId: string | null | undefined, name: string) =>
      `${parentId ?? ''}::${name.trim().toLowerCase()}`;
    for (const c of categories) {
      if (!c.deletedAt) {
        activeByParentAndName.set(makeKey(c.parentCategoryId, c.name), c);
      }
    }

    // Topological sort (parents before children, cycle-safe)
    const orderedCats: CategoryEntity[] = [];
    const remaining = new Map(activeIncomingCats.map((c) => [c.id, c]));
    while (remaining.size > 0) {
      const ready: CategoryEntity[] = [];
      for (const c of remaining.values()) {
        if (!c.parentCategoryId || !remaining.has(c.parentCategoryId)) {
          ready.push(c);
        }
      }
      if (ready.length === 0) {
        orderedCats.push(...remaining.values());
        remaining.clear();
      } else {
        orderedCats.push(...ready);
        for (const c of ready) remaining.delete(c.id);
      }
    }

    for (const cat of orderedCats) {
      const cleanName = cat.name.trim();
      if (!cleanName) continue;
      const resolvedParentId = cat.parentCategoryId
        ? categoryIdMap.get(cat.parentCategoryId) ??
          (byId.get(cat.parentCategoryId) && !byId.get(cat.parentCategoryId)!.deletedAt
            ? cat.parentCategoryId
            : null)
        : null;
      const nameKey = makeKey(resolvedParentId, cleanName);

      const existingById = byId.get(cat.id);
      if (existingById && !existingById.deletedAt) {
        categoryIdMap.set(cat.id, existingById.id);
        if (cat.updatedAt > existingById.updatedAt) {
          const idx = categories.findIndex((c) => c.id === existingById.id);
          if (idx >= 0) {
            const updated: CategoryEntity = {
              ...existingById,
              name: cleanName,
              parentCategoryId: resolvedParentId,
              description: cat.description || existingById.description,
              colorHex: cat.colorHex || existingById.colorHex,
              sortOrder: cat.sortOrder ?? existingById.sortOrder,
              ...(cat.level ? { level: cat.level } : existingById.level ? { level: existingById.level } : {}),
              updatedAt: cat.updatedAt,
            };
            activeByParentAndName.delete(makeKey(existingById.parentCategoryId, existingById.name));
            categories[idx] = updated;
            byId.set(updated.id, updated);
            activeByParentAndName.set(makeKey(updated.parentCategoryId, updated.name), updated);
          }
        }
        continue;
      }

      const existingByName = activeByParentAndName.get(nameKey);
      if (existingByName) {
        categoryIdMap.set(cat.id, existingByName.id);
        continue;
      }

      if (existingById && existingById.deletedAt) {
        if (referencedCatIds.has(cat.id) || cat.updatedAt > existingById.updatedAt) {
          const idx = categories.findIndex((c) => c.id === existingById.id);
          const restored: CategoryEntity = {
            ...existingById,
            name: cleanName,
            parentCategoryId: resolvedParentId,
            description: cat.description || existingById.description,
            colorHex: cat.colorHex || existingById.colorHex,
            sortOrder: cat.sortOrder ?? existingById.sortOrder,
            ...(cat.level ? { level: cat.level } : existingById.level ? { level: existingById.level } : {}),
            updatedAt: Math.max(cat.updatedAt, Date.now()),
            deletedAt: null,
          };
          if (idx >= 0) categories[idx] = restored;
          else categories.push(restored);
          byId.set(restored.id, restored);
          activeByParentAndName.set(nameKey, restored);
          categoryIdMap.set(cat.id, restored.id);
          summary.categoriesAdded++;
        } else {
          categoryIdMap.set(cat.id, existingById.id);
        }
        continue;
      }

      const nextCat: CategoryEntity = {
        ...cat,
        name: cleanName,
        parentCategoryId: resolvedParentId,
        deletedAt: null,
      };
      categories.push(nextCat);
      byId.set(nextCat.id, nextCat);
      activeByParentAndName.set(nameKey, nextCat);
      categoryIdMap.set(cat.id, nextCat.id);
      summary.categoriesAdded++;
    }
  }

  // Merge decks
  const deckIdMap = new Map<string, string>();
  const activeDecksById = new Map(decks.filter((d) => !d.deletedAt).map((d) => [d.id, d]));
  const activeDecksByTitle = new Map(
    decks.filter((d) => !d.deletedAt).map((d) => [d.title.trim().toLowerCase(), d]),
  );

  const activeCatById = new Map(categories.filter((c) => !c.deletedAt).map((c) => [c.id, c]));
  const inferTierLinks = (
    catId: string | null,
    progId: string | null,
    courseId: string | null,
    topicId: string | null,
  ) => {
    let nextProg = progId;
    let nextCourse = courseId;
    let nextTopic = topicId;
    let cursor = catId ? activeCatById.get(catId) ?? null : null;
    const seen = new Set<string>();
    while (cursor && !seen.has(cursor.id)) {
      seen.add(cursor.id);
      if (cursor.level === 'TOPIC' && !nextTopic) nextTopic = cursor.id;
      else if (cursor.level === 'COURSE' && !nextCourse) nextCourse = cursor.id;
      else if (cursor.level === 'PROGRAM' && !nextProg) nextProg = cursor.id;
      cursor = cursor.parentCategoryId ? activeCatById.get(cursor.parentCategoryId) ?? null : null;
    }
    const nextCatId = catId ?? nextTopic ?? nextCourse ?? nextProg ?? null;
    return {
      categoryId: nextCatId,
      programCategoryId: nextProg,
      courseCategoryId: nextCourse,
      topicCategoryId: nextTopic,
    };
  };

  for (const incomingDeck of payload.decks) {
    const mapCat = (id: string | null | undefined) =>
      includeCategorization && id ? categoryIdMap.get(id) ?? null : null;
    const inferred = includeCategorization
      ? inferTierLinks(
          mapCat(incomingDeck.categoryId),
          mapCat(incomingDeck.programCategoryId),
          mapCat(incomingDeck.courseCategoryId),
          mapCat(incomingDeck.topicCategoryId),
        )
      : {
          categoryId: null,
          programCategoryId: null,
          courseCategoryId: null,
          topicCategoryId: null,
        };
    const mappedCatId = inferred.categoryId;
    const mappedProgId = inferred.programCategoryId;
    const mappedCourseId = inferred.courseCategoryId;
    const mappedTopicId = inferred.topicCategoryId;

    const dup =
      activeDecksById.get(incomingDeck.id) ??
      activeDecksByTitle.get(incomingDeck.title.trim().toLowerCase());

    if (dup && strategy === 'SKIP') {
      if (includeCategorization) {
        const idx = decks.findIndex((d) => d.id === dup.id);
        if (idx >= 0) {
          const nextCat = dup.categoryId ?? mappedCatId;
          const nextProg = dup.programCategoryId ?? mappedProgId;
          const nextCourse = dup.courseCategoryId ?? mappedCourseId;
          const nextTopic = dup.topicCategoryId ?? mappedTopicId;
          const changed =
            nextCat !== dup.categoryId ||
            nextProg !== dup.programCategoryId ||
            nextCourse !== dup.courseCategoryId ||
            nextTopic !== dup.topicCategoryId;
          if (changed) {
            decks[idx] = {
              ...dup,
              categoryId: nextCat,
              programCategoryId: nextProg,
              courseCategoryId: nextCourse,
              topicCategoryId: nextTopic,
              updatedAt: Math.max(dup.updatedAt, Date.now()),
            };
          }
        }
      }
      deckIdMap.set(incomingDeck.id, dup.id);
      summary.decksSkipped++;
      continue;
    }

    if (dup && strategy === 'MERGE') {
      deckIdMap.set(incomingDeck.id, dup.id);
      const idx = decks.findIndex((d) => d.id === dup.id);
      if (idx >= 0) {
        decks[idx] = {
          ...dup,
          description: incomingDeck.description || dup.description,
          categoryId: mappedCatId ?? dup.categoryId,
          programCategoryId: mappedProgId ?? dup.programCategoryId ?? null,
          courseCategoryId: mappedCourseId ?? dup.courseCategoryId ?? null,
          topicCategoryId: mappedTopicId ?? dup.topicCategoryId ?? null,
          updatedAt: Math.max(dup.updatedAt, incomingDeck.updatedAt),
        };
      }
      summary.decksMerged++;
      continue;
    }

    const newDeckId = dup && strategy === 'KEEP_BOTH' ? createUuid() : incomingDeck.id;
    const newTitle =
      dup && strategy === 'KEEP_BOTH' ? `${incomingDeck.title} (Imported)` : incomingDeck.title;
    const nextDeck: DeckEntity = {
      ...incomingDeck,
      id: newDeckId,
      title: newTitle,
      categoryId: mappedCatId,
      programCategoryId: mappedProgId,
      courseCategoryId: mappedCourseId,
      topicCategoryId: mappedTopicId,
      deletedAt: null,
    };
    decks.push(nextDeck);
    activeDecksById.set(nextDeck.id, nextDeck);
    activeDecksByTitle.set(nextDeck.title.trim().toLowerCase(), nextDeck);
    deckIdMap.set(incomingDeck.id, newDeckId);
    summary.decksAdded++;
  }

  // Remap parentDeckId for newly added subdecks
  for (let i = 0; i < decks.length; i++) {
    const pd = decks[i].parentDeckId;
    if (pd && deckIdMap.has(pd) && deckIdMap.get(pd) !== decks[i].id) {
      decks[i] = { ...decks[i], parentDeckId: deckIdMap.get(pd)! };
    }
  }

  // Merge cards
  const cardIdMap = new Map<string, string>();
  const existingCardKeys = new Set(
    cards.filter((c) => !c.deletedAt).map((c) => `${c.deckId}::${c.front.trim().toLowerCase()}::${c.back.trim().toLowerCase()}`),
  );
  const existingCardIds = new Set(cards.filter((c) => !c.deletedAt).map((c) => c.id));

  for (const incomingCard of payload.cards) {
    const targetDeckId = deckIdMap.get(incomingCard.deckId);
    if (!targetDeckId) continue;

    const dupKey = `${targetDeckId}::${incomingCard.front.trim().toLowerCase()}::${incomingCard.back.trim().toLowerCase()}`;
    const isDup = existingCardIds.has(incomingCard.id) || existingCardKeys.has(dupKey);

    if (isDup && strategy !== 'KEEP_BOTH') {
      cardIdMap.set(incomingCard.id, incomingCard.id);
      if (strategy === 'MERGE') {
        const idx = cards.findIndex((c) => c.id === incomingCard.id);
        if (idx >= 0) {
          cards[idx] = {
            ...cards[idx],
            ...incomingCard,
            id: cards[idx].id,
            deckId: targetDeckId,
            categoryId:
              includeCategorization && incomingCard.categoryId
                ? categoryIdMap.get(incomingCard.categoryId) ?? cards[idx].categoryId
                : cards[idx].categoryId,
            deletedAt: null,
          };
        }
      }
      summary.cardsSkipped++;
      continue;
    }

    const newCardId = existingCardIds.has(incomingCard.id) ? createUuid() : incomingCard.id;
    const nextCard: CardEntity = {
      ...incomingCard,
      id: newCardId,
      deckId: targetDeckId,
      categoryId:
        includeCategorization && incomingCard.categoryId
          ? categoryIdMap.get(incomingCard.categoryId) ?? null
          : null,
      deletedAt: null,
    };
    cards.push(nextCard);
    existingCardIds.add(newCardId);
    existingCardKeys.add(dupKey);
    cardIdMap.set(incomingCard.id, newCardId);
    summary.cardsAdded++;
  }

  // Merge card images
  const existingImgIds = new Set(cardImages.map((img) => img.id));
  for (const img of payload.cardImages) {
    const targetCardId = cardIdMap.get(img.cardId);
    if (!targetCardId) continue;
    const nextId = existingImgIds.has(img.id) ? createUuid() : img.id;
    if (strategy === 'SKIP' && existingImgIds.has(img.id)) continue;
    cardImages.push({ ...img, id: nextId, cardId: targetCardId });
    existingImgIds.add(nextId);
  }

  // Merge deck notes with canonical SHA-256 contentHash deduplication
  const existingNoteHashesByDeck = new Map<string, Set<string>>();
  for (const n of deckNotes) {
    if (n.deletedAt) continue;
    if (!existingNoteHashesByDeck.has(n.deckId)) {
      existingNoteHashesByDeck.set(n.deckId, new Set());
    }
    if (n.contentHash) existingNoteHashesByDeck.get(n.deckId)!.add(n.contentHash);
  }
  const existingNoteIds = new Set(deckNotes.map((n) => n.id));

  for (const incomingNote of payload.deckNotes) {
    const targetDeckId = deckIdMap.get(incomingNote.deckId);
    if (!targetDeckId) continue;
    const doc = decodeNoteDocument(incomingNote.contentJson);
    const hash = incomingNote.contentHash || (await computeNoteContentHash(incomingNote.title, doc));
    const deckHashes = existingNoteHashesByDeck.get(targetDeckId) ?? new Set<string>();
    if ((deckHashes.has(hash) || existingNoteIds.has(incomingNote.id)) && strategy !== 'KEEP_BOTH') {
      summary.notesSkipped++;
      continue;
    }
    const newNoteId = existingNoteIds.has(incomingNote.id) ? createUuid() : incomingNote.id;
    deckNotes.push({
      ...incomingNote,
      id: newNoteId,
      deckId: targetDeckId,
      contentHash: hash,
      deletedAt: null,
    });
    existingNoteIds.add(newNoteId);
    deckHashes.add(hash);
    existingNoteHashesByDeck.set(targetDeckId, deckHashes);
    summary.notesAdded++;
  }

  // Merge review history (preserving existing fields and mapping legacy RECALL -> SCHEDULED)
  const existingHistoryIds = new Set(reviewHistory.map((h) => h.id));
  for (const h of payload.reviewHistory) {
    const targetDeckId = deckIdMap.get(h.deckId);
    const targetCardId = cardIdMap.get(h.cardId);
    if (!targetDeckId || !targetCardId || existingHistoryIds.has(h.id)) continue;
    reviewHistory.push({
      ...h,
      deckId: targetDeckId,
      cardId: targetCardId,
      ...(typeof h.reviewType === 'string' ? { reviewType: normalizeReviewType(h.reviewType) } : {}),
    });
    existingHistoryIds.add(h.id);
    summary.historyRestored++;
  }

  // Merge FSRS parameter sets non-destructively (never overwrite historical sets, single active set)
  const mergedCandidates: FsrsParameterSetEntity[] =
    Array.isArray(existing.fsrsParameterSets) && existing.fsrsParameterSets.length > 0
      ? existing.fsrsParameterSets.map((p) => ({ ...p, parameters: [...p.parameters] }))
      : [];
  const existingParamSetIds = new Set(mergedCandidates.map((p) => p.parameterSetId));
  let hasActiveParamSet = mergedCandidates.some((p) => p.isActive);
  if (Array.isArray(payload.fsrsParameterSets)) {
    const incomingActiveWinner = payload.fsrsParameterSets
      .filter((s) => s?.parameterSetId && !existingParamSetIds.has(s.parameterSetId) && Boolean(s.isActive))
      .reduce<FsrsParameterSetEntity | null>((best, cur) => {
        if (!best) return cur;
        const bestTime = best.activatedAt ?? best.createdAt ?? 0;
        const curTime = cur.activatedAt ?? cur.createdAt ?? 0;
        return curTime > bestTime ? cur : best;
      }, null);
    for (const incomingSet of payload.fsrsParameterSets) {
      if (!incomingSet?.parameterSetId || existingParamSetIds.has(incomingSet.parameterSetId)) {
        continue;
      }
      const nextIsActive =
        !hasActiveParamSet && incomingActiveWinner?.parameterSetId === incomingSet.parameterSetId;
      mergedCandidates.push({
        ...incomingSet,
        parameters: Array.isArray(incomingSet.parameters) ? [...incomingSet.parameters] : [],
        isActive: nextIsActive,
      });
      existingParamSetIds.add(incomingSet.parameterSetId);
      if (nextIsActive) hasActiveParamSet = true;
    }
  }
  const fsrsParameterSets = normalizeFsrsParameterSets(mergedCandidates);

  // Preserve Android v4 extra collections by merging by unique key/ID without dropping existing records
  const mergeByKey = <T extends Record<string, unknown>>(
    baseArr: T[] | undefined,
    incomingArr: T[] | undefined,
    keyField: string,
  ): T[] | undefined => {
    const out: T[] = [];
    const seen = new Map<string, number>();
    for (const item of baseArr ?? []) {
      const k = String(item[keyField] ?? '');
      if (k) seen.set(k, out.length);
      out.push(item);
    }
    for (const item of incomingArr ?? []) {
      const k = String(item[keyField] ?? '');
      if (k && seen.has(k)) {
        const idx = seen.get(k)!;
        const curUpdated = Number(out[idx]?.updatedAt ?? out[idx]?.completedAt ?? out[idx]?.timestamp ?? 0);
        const nextUpdated = Number(item.updatedAt ?? item.completedAt ?? item.timestamp ?? 0);
        if (nextUpdated >= curUpdated) out[idx] = item;
      } else {
        if (k) seen.set(k, out.length);
        out.push(item);
      }
    }
    return out.length > 0 ? out : undefined;
  };

  const androidSettings = mergeByKey(
    existing.androidSettings as unknown as Record<string, unknown>[] | undefined,
    payload.settings as unknown as Record<string, unknown>[] | undefined,
    'key',
  ) as unknown as { key: string; value: string }[] | undefined;
  const diagnosticAssessments = mergeByKey(existing.diagnosticAssessments, payload.diagnosticAssessments, 'id');
  const diagnosticQuestionResults = mergeByKey(existing.diagnosticQuestionResults, payload.diagnosticQuestionResults, 'id');
  const cramSessions = mergeByKey(existing.cramSessions, payload.cramSessions, 'id');
  const cramQuestionStates = mergeByKey(existing.cramQuestionStates, payload.cramQuestionStates, 'id');
  const activityLogs = mergeByKey(existing.activityLogs, payload.activityLogs, 'id');

  return {
    nextCollection: {
      ...existing,
      categories,
      decks,
      cards,
      cardImages,
      deckNotes,
      reviewHistory,
      fsrsParameterSets,
      ...(androidSettings ? { androidSettings } : {}),
      ...(diagnosticAssessments ? { diagnosticAssessments } : {}),
      ...(diagnosticQuestionResults ? { diagnosticQuestionResults } : {}),
      ...(cramSessions ? { cramSessions } : {}),
      ...(cramQuestionStates ? { cramQuestionStates } : {}),
      ...(activityLogs ? { activityLogs } : {}),
    },
    summary,
  };
}

export function buildTextExport(
  format: 'CSV' | 'TSV' | 'TXT' | 'JSON',
  decks: DeckEntity[],
  cards: CardEntity[],
): { content: string; mimeType: string; extension: string } {
  const cardsByDeck = new Map<string, CardEntity[]>();
  for (const c of cards) {
    if (c.deletedAt) continue;
    if (!cardsByDeck.has(c.deckId)) cardsByDeck.set(c.deckId, []);
    cardsByDeck.get(c.deckId)!.push(c);
  }
  const csvEsc = (v: string) =>
    v.includes(',') || v.includes('"') || v.includes('\n') || v.includes('\r')
      ? `"${v.replace(/"/g, '""')}"`
      : v;
  const tsvEsc = (v: string) => v.replace(/\t/g, '    ').replace(/\r?\n/g, '\\n');

  if (format === 'CSV') {
    const lines = ['Front,Back,Notes,CardType,Deck'];
    for (const d of decks) {
      for (const c of cardsByDeck.get(d.id) ?? []) {
        lines.push([csvEsc(c.front), csvEsc(c.back), csvEsc(c.notes), c.cardType, csvEsc(d.title)].join(','));
      }
    }
    return { content: lines.join('\n'), mimeType: 'text/csv', extension: 'csv' };
  }
  if (format === 'TSV') {
    const lines = ['Front\tBack\tNotes\tCardType\tDeck'];
    for (const d of decks) {
      for (const c of cardsByDeck.get(d.id) ?? []) {
        lines.push([tsvEsc(c.front), tsvEsc(c.back), tsvEsc(c.notes), c.cardType, tsvEsc(d.title)].join('\t'));
      }
    }
    return { content: lines.join('\n'), mimeType: 'text/tab-separated-values', extension: 'tsv' };
  }
  if (format === 'TXT') {
    const lines: string[] = [];
    decks.forEach((d, idx) => {
      if (decks.length > 1) {
        if (idx > 0) lines.push('');
        lines.push(`# Deck: ${d.title}`);
      }
      for (const c of cardsByDeck.get(d.id) ?? []) {
        lines.push(`${c.front.replace(/[\t\n]/g, ' ')}\t${c.back.replace(/[\t\n]/g, ' ')}`);
      }
    });
    return { content: lines.join('\n'), mimeType: 'text/plain', extension: 'txt' };
  }
  const exported = decks.flatMap((d) =>
    (cardsByDeck.get(d.id) ?? []).map((c) => ({
      deck: d.title,
      front: c.front,
      back: c.back,
      notes: c.notes,
      cardType: c.cardType,
      typeMetadataJson: c.typeMetadataJson,
      isFavorite: c.isFavorite,
    })),
  );
  return { content: JSON.stringify(exported, null, 2), mimeType: 'application/json', extension: 'json' };
}

export interface MetadataDeckAssignment {
  deckId?: string;
  deckTitle?: string;
  categoryId?: string | null;
  programCategoryId?: string | null;
  courseCategoryId?: string | null;
  topicCategoryId?: string | null;
  programName?: string | null;
  courseName?: string | null;
  topicName?: string | null;
  categoryName?: string | null;
}

export interface MetadataInspectResult {
  format: 'METADATA_JSON';
  categories: CategoryEntity[];
  deckAssignments: MetadataDeckAssignment[];
  cardAssignments: Record<string, string | null>;
}

/**
 * Parses a standalone RUSH metadata JSON file (rush_categories.json, Android
 * metadata export, or deck-to-category mapping JSON).
 */
export function inspectMetadataJsonFile(jsonText: string): MetadataInspectResult {
  let parsed: Record<string, unknown>;
  try {
    parsed = JSON.parse(jsonText) as Record<string, unknown>;
  } catch {
    throw new RushFileError('INVALID_PAYLOAD', 'The selected JSON file is not valid JSON.');
  }

  const root =
    parsed.payload && typeof parsed.payload === 'object'
      ? (parsed.payload as Record<string, unknown>)
      : parsed;

  const categories = Array.isArray(root.categories)
    ? (root.categories as CategoryEntity[]).filter(
        (c) => c && typeof c === 'object' && typeof c.name === 'string' && c.name.trim().length > 0,
      )
    : [];

  const deckAssignments: MetadataDeckAssignment[] = [];
  const rawDeckMap =
    root.deckAssignments && typeof root.deckAssignments === 'object'
      ? (root.deckAssignments as Record<string, string | null>)
      : {};
  const rawTierMap =
    root.deckTierAssignments && typeof root.deckTierAssignments === 'object'
      ? (root.deckTierAssignments as Record<
          string,
          { programCategoryId?: string | null; courseCategoryId?: string | null; topicCategoryId?: string | null }
        >)
      : {};

  const seenDeckIds = new Set<string>();
  const rawDecks = Array.isArray(root.decks) ? (root.decks as Array<Record<string, unknown>>) : [];
  for (const d of rawDecks) {
    if (!d || typeof d !== 'object') continue;
    const deckId = typeof d.id === 'string' ? d.id : undefined;
    const deckTitle = typeof d.title === 'string' ? d.title : typeof d.name === 'string' ? d.name : undefined;
    if (deckId) seenDeckIds.add(deckId);
    const tier = deckId ? rawTierMap[deckId] : undefined;
    const entry: MetadataDeckAssignment = {
      deckId,
      deckTitle,
      categoryId:
        (typeof d.categoryId === 'string' ? d.categoryId : null) ??
        (deckId ? rawDeckMap[deckId] ?? null : null),
      programCategoryId:
        (typeof d.programCategoryId === 'string' ? d.programCategoryId : null) ??
        tier?.programCategoryId ??
        null,
      courseCategoryId:
        (typeof d.courseCategoryId === 'string' ? d.courseCategoryId : null) ??
        tier?.courseCategoryId ??
        null,
      topicCategoryId:
        (typeof d.topicCategoryId === 'string' ? d.topicCategoryId : null) ??
        tier?.topicCategoryId ??
        null,
      programName: typeof d.program === 'string' ? d.program.trim() || null : null,
      courseName: typeof d.course === 'string' ? d.course.trim() || null : null,
      topicName: typeof d.topic === 'string' ? d.topic.trim() || null : null,
      categoryName:
        typeof d.category === 'string'
          ? d.category.trim() || null
          : typeof d.categoryName === 'string'
            ? d.categoryName.trim() || null
            : null,
    };
    if (
      entry.categoryId ||
      entry.programCategoryId ||
      entry.courseCategoryId ||
      entry.topicCategoryId ||
      entry.programName ||
      entry.courseName ||
      entry.topicName ||
      entry.categoryName
    ) {
      deckAssignments.push(entry);
    }
  }

  for (const deckId of new Set([...Object.keys(rawDeckMap), ...Object.keys(rawTierMap)])) {
    if (seenDeckIds.has(deckId)) continue;
    const tier = rawTierMap[deckId];
    deckAssignments.push({
      deckId,
      categoryId: rawDeckMap[deckId] ?? null,
      programCategoryId: tier?.programCategoryId ?? null,
      courseCategoryId: tier?.courseCategoryId ?? null,
      topicCategoryId: tier?.topicCategoryId ?? null,
    });
  }

  const cardAssignments =
    root.cardAssignments && typeof root.cardAssignments === 'object'
      ? (root.cardAssignments as Record<string, string | null>)
      : {};

  const hasAnyMetadata =
    categories.length > 0 || deckAssignments.length > 0 || Object.keys(cardAssignments).length > 0;
  if (!hasAnyMetadata) {
    throw new RushFileError(
      'INVALID_PAYLOAD',
      'No RUSH categories or deck categorization mappings were found in this JSON metadata file.',
    );
  }

  return {
    format: 'METADATA_JSON',
    categories,
    deckAssignments,
    cardAssignments,
  };
}

/**
 * Applies a standalone JSON metadata file directly to an existing collection,
 * creating/matching categories (parent-first) and immediately categorizing
 * every matching deck (by ID or title) and card.
 */
export function applyMetadataToCollection(
  existing: RushCollection,
  metadata: MetadataInspectResult,
): {
  nextCollection: RushCollection;
  categoriesAdded: number;
  decksCategorized: number;
  cardsCategorized: number;
} {
  const now = Date.now();
  const categories = [...existing.categories];
  const byId = new Map(categories.map((c) => [c.id, c]));
  const makeKey = (parentId: string | null | undefined, name: string) =>
    `${parentId ?? ''}::${name.trim().toLowerCase()}`;
  const activeByParentAndName = new Map<string, CategoryEntity>();
  for (const c of categories) {
    if (!c.deletedAt) activeByParentAndName.set(makeKey(c.parentCategoryId, c.name), c);
  }

  let categoriesAdded = 0;
  const categoryIdMap = new Map<string, string>();

  const remaining = new Map(metadata.categories.filter((c) => !c.deletedAt).map((c) => [c.id, c]));
  const ordered: CategoryEntity[] = [];
  while (remaining.size > 0) {
    const ready: CategoryEntity[] = [];
    for (const c of remaining.values()) {
      if (!c.parentCategoryId || !remaining.has(c.parentCategoryId)) ready.push(c);
    }
    if (ready.length === 0) {
      ordered.push(...remaining.values());
      remaining.clear();
    } else {
      ordered.push(...ready);
      for (const c of ready) remaining.delete(c.id);
    }
  }

  for (const cat of ordered) {
    const cleanName = cat.name.trim();
    if (!cleanName) continue;
    const resolvedParentId = cat.parentCategoryId
      ? categoryIdMap.get(cat.parentCategoryId) ??
        (byId.get(cat.parentCategoryId) && !byId.get(cat.parentCategoryId)!.deletedAt
          ? cat.parentCategoryId
          : null)
      : null;
    const key = makeKey(resolvedParentId, cleanName);
    const existingById = byId.get(cat.id);
    if (existingById && !existingById.deletedAt) {
      categoryIdMap.set(cat.id, existingById.id);
      continue;
    }
    const existingByName = activeByParentAndName.get(key);
    if (existingByName) {
      categoryIdMap.set(cat.id, existingByName.id);
      continue;
    }
    const nextCat: CategoryEntity = {
      id: existingById ? cat.id : cat.id || createUuid(),
      name: cleanName,
      level: cat.level ?? 'GENERAL',
      parentCategoryId: resolvedParentId,
      description: cat.description ?? '',
      colorHex: cat.colorHex || '#A53860',
      sortOrder: cat.sortOrder ?? categories.length,
      createdAt: cat.createdAt ?? now,
      updatedAt: now,
      deletedAt: null,
    };
    const existingIdx = categories.findIndex((c) => c.id === nextCat.id);
    if (existingIdx >= 0) categories[existingIdx] = nextCat;
    else categories.push(nextCat);
    byId.set(nextCat.id, nextCat);
    activeByParentAndName.set(key, nextCat);
    categoryIdMap.set(cat.id, nextCat.id);
    categoriesAdded++;
  }

  const ensureCategoryByName = (
    name: string,
    level: CategoryEntity['level'],
    parentId: string | null,
  ): string => {
    const clean = name.trim();
    const key = makeKey(parentId, clean);
    const found =
      activeByParentAndName.get(key) ??
      categories.find(
        (c) => !c.deletedAt && c.name.trim().toLowerCase() === clean.toLowerCase() && (!level || c.level === level),
      );
    if (found) return found.id;
    const created: CategoryEntity = {
      id: createUuid(),
      name: clean,
      level: level ?? 'GENERAL',
      parentCategoryId: parentId,
      description: '',
      colorHex: '#A53860',
      sortOrder: categories.length,
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    };
    categories.push(created);
    byId.set(created.id, created);
    activeByParentAndName.set(key, created);
    categoriesAdded++;
    return created.id;
  };

  const activeCatById = new Map(categories.filter((c) => !c.deletedAt).map((c) => [c.id, c]));
  const mapCat = (id: string | null | undefined) =>
    id ? categoryIdMap.get(id) ?? (activeCatById.has(id) ? id : null) : null;

  const decks = [...existing.decks];
  let decksCategorized = 0;

  for (const assignment of metadata.deckAssignments) {
    let idx = assignment.deckId
      ? decks.findIndex((d) => !d.deletedAt && d.id === assignment.deckId)
      : -1;
    if (idx < 0 && assignment.deckTitle) {
      const targetTitle = assignment.deckTitle.trim().toLowerCase();
      idx = decks.findIndex((d) => !d.deletedAt && d.title.trim().toLowerCase() === targetTitle);
    }
    if (idx < 0) continue;

    let progId = mapCat(assignment.programCategoryId);
    let courseId = mapCat(assignment.courseCategoryId);
    let topicId = mapCat(assignment.topicCategoryId);
    let catId = mapCat(assignment.categoryId);

    if (!progId && assignment.programName) {
      progId = ensureCategoryByName(assignment.programName, 'PROGRAM', null);
    }
    if (!courseId && assignment.courseName) {
      courseId = ensureCategoryByName(assignment.courseName, 'COURSE', progId);
    }
    if (!topicId && assignment.topicName) {
      topicId = ensureCategoryByName(assignment.topicName, 'TOPIC', courseId ?? progId);
    }
    if (!catId && assignment.categoryName) {
      catId = ensureCategoryByName(assignment.categoryName, 'GENERAL', null);
    }

    let cursor = catId ? byId.get(catId) ?? null : null;
    const seen = new Set<string>();
    while (cursor && !seen.has(cursor.id)) {
      seen.add(cursor.id);
      if (cursor.level === 'TOPIC' && !topicId) topicId = cursor.id;
      else if (cursor.level === 'COURSE' && !courseId) courseId = cursor.id;
      else if (cursor.level === 'PROGRAM' && !progId) progId = cursor.id;
      cursor = cursor.parentCategoryId ? byId.get(cursor.parentCategoryId) ?? null : null;
    }

    const finalCatId = catId ?? topicId ?? courseId ?? progId ?? null;
    const current = decks[idx];
    if (
      finalCatId !== current.categoryId ||
      progId !== (current.programCategoryId ?? null) ||
      courseId !== (current.courseCategoryId ?? null) ||
      topicId !== (current.topicCategoryId ?? null)
    ) {
      decks[idx] = {
        ...current,
        categoryId: finalCatId ?? current.categoryId,
        programCategoryId: progId ?? current.programCategoryId ?? null,
        courseCategoryId: courseId ?? current.courseCategoryId ?? null,
        topicCategoryId: topicId ?? current.topicCategoryId ?? null,
        updatedAt: now,
      };
      decksCategorized++;
    }
  }

  let cardsCategorized = 0;
  const cards = existing.cards.map((card) => {
    const rawCat = metadata.cardAssignments[card.id];
    const mapped = mapCat(rawCat);
    if (mapped && mapped !== card.categoryId) {
      cardsCategorized++;
      return { ...card, categoryId: mapped, updatedAt: now };
    }
    return card;
  });

  return {
    nextCollection: { ...existing, categories, decks, cards },
    categoriesAdded,
    decksCategorized,
    cardsCategorized,
  };
}
