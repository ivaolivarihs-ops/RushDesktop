export type RushThemeKey =
  | 'soft_apricot'
  | 'light_glossy_pink'
  | 'platinum_slate'
  | 'deep_burgundy'
  | 'muted_violet'
  | 'dark_amethyst'
  | 'dark_glassy_gloss';

export type CardType = 'BASIC' | 'CLOZE' | 'MULTIPLE_CHOICE';
export type StudyCardFilter = 'FLASHCARDS' | 'MCQ';
export type CardStatus = 'NEW' | 'LEARNING' | 'REVIEW' | 'RELEARNING';
export type CramDifficulty = 'NONE' | 'EASY' | 'MODERATE' | 'DIFFICULT';
export type ReviewRating = 'AGAIN' | 'HARD' | 'GOOD' | 'EASY';
export type DeckSourceType = 'LOCAL' | 'QUIZLET' | 'BACKUP';

export type NoteBlockType =
  | 'HEADING'
  | 'PARAGRAPH'
  | 'BULLET_LIST'
  | 'NUMBERED_LIST'
  | 'BLOCKQUOTE'
  | 'CODE_BLOCK'
  | 'DIVIDER'
  | 'TABLE'
  | 'IMAGE'
  | 'DOCUMENT';

export type NoteTextAlign = 'LEFT' | 'CENTER' | 'RIGHT';

export interface McqChoice {
  label: string;
  text: string;
}

export interface CardTypeMetadata {
  manualOverride?: boolean;
  mcq?: {
    question?: string;
    choices: McqChoice[];
    correctLabel: string;
    correctLabels?: string[];
    isSata?: boolean;
    rationale?: string;
  };
}

export type CategoryLevel = 'PROGRAM' | 'COURSE' | 'TOPIC' | 'GENERAL';

export interface CategoryEntity {
  id: string;
  name: string;
  parentCategoryId: string | null;
  level?: CategoryLevel;
  description: string;
  colorHex: string;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  deletedAt: number | null;
}

export interface DeckEntity {
  id: string;
  title: string;
  description: string;
  categoryId: string | null;
  programCategoryId?: string | null;
  courseCategoryId?: string | null;
  topicCategoryId?: string | null;
  parentDeckId: string | null;
  isMainDeck: boolean;
  coverIcon: string;
  sourceType: DeckSourceType;
  sourceUrl: string | null;
  isPinned: boolean;
  isFavorite: boolean;
  isArchived: boolean;
  sortOrder: number;
  activityClearedAt?: number | null;
  createdAt: number;
  updatedAt: number;
  lastStudiedAt: number | null;
  deletedAt: number | null;
}

export interface CardEntity {
  id: string;
  deckId: string;
  front: string;
  back: string;
  notes: string;
  categoryId: string | null;
  cardType: CardType;
  typeMetadataJson: string | null;
  isFavorite: boolean;
  cramDifficulty: CramDifficulty;
  cramReviewCount: number;
  lastCramStudiedAt: number | null;
  status: CardStatus;
  difficulty: number;
  stability: number;
  intervalDays: number;
  previousIntervalDays: number;
  learningStepIndex: number;
  reviewCount: number;
  correctCount: number;
  lapses: number;
  lastReviewedAt: number | null;
  dueAt: number | null;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  deletedAt: number | null;
}

export interface CardImageEntity {
  id: string;
  cardId: string;
  side: 'FRONT' | 'BACK';
  fileName: string;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  sortOrder: number;
  createdAt: number;
}

export type ReviewType = 'SCHEDULED' | 'CRAM' | 'DIAGNOSTIC';
export type FsrsParameterSetSource = 'DEFAULT' | 'PERSONALIZED';

export const DEFAULT_SCHEDULER_VERSION = 'FSRS-6-v1';
export const DEFAULT_PARAMETER_SET_ID = 'default_fsrs6_v1';
export const DEFAULT_FSRS6_ALGORITHM_NAME = 'FSRS-6';

/**
 * Distinct scheduler metadata for the Web client's fixed-interval placeholder reviewer
 * (0.01d / 1d / 4d / 9d), so Web reviews are never mislabeled as genuine FSRS-6 execution.
 */
export const WEB_PLACEHOLDER_SCHEDULER_VERSION = 'WEB-FIXED-v1';
export const WEB_PLACEHOLDER_PARAMETER_SET_ID = 'web_fixed_placeholder_v1';

/** Exact official FSRS4Anki v6.1.3 (FSRS-6, 21-parameter) default weights matching Android FsrsScheduler.W */
export const DEFAULT_FSRS6_PARAMETERS: readonly number[] = [
  0.212, 1.2931, 2.3065, 8.2956,
  6.4133, 0.8334, 3.0194, 0.001,
  1.8722, 0.1666, 0.796,
  1.4835, 0.0614, 0.2629, 1.6483,
  0.6014, 1.8729,
  0.5425, 0.0912, 0.0658,
  0.1542,
];

export function normalizeReviewType(raw: unknown): ReviewType {
  if (typeof raw !== 'string') return 'SCHEDULED';
  const upper = raw.trim().toUpperCase();
  if (upper === 'CRAM') return 'CRAM';
  if (upper === 'DIAGNOSTIC') return 'DIAGNOSTIC';
  // Legacy RECALL and unknown values map safely to SCHEDULED without discarding history
  return 'SCHEDULED';
}

export interface FsrsParameterSetEntity {
  parameterSetId: string;
  schedulerVersion: string;
  algorithmName: string;
  parameters: number[];
  source: FsrsParameterSetSource;
  createdAt: number;
  activatedAt: number | null;
  isActive: boolean;
}

export function createDefaultFsrsParameterSet(timestamp = Date.now()): FsrsParameterSetEntity {
  return {
    parameterSetId: DEFAULT_PARAMETER_SET_ID,
    schedulerVersion: DEFAULT_SCHEDULER_VERSION,
    algorithmName: DEFAULT_FSRS6_ALGORITHM_NAME,
    parameters: [...DEFAULT_FSRS6_PARAMETERS],
    source: 'DEFAULT',
    createdAt: timestamp,
    activatedAt: timestamp,
    isActive: true,
  };
}

/**
 * Enforces the single-active-parameter-set invariant while preserving every
 * historical parameter set and never overwriting existing parameter weights.
 */
export function normalizeFsrsParameterSets(
  sets: readonly FsrsParameterSetEntity[] | undefined,
  timestamp = Date.now(),
): FsrsParameterSetEntity[] {
  if (!Array.isArray(sets) || sets.length === 0) {
    return [createDefaultFsrsParameterSet(timestamp)];
  }
  const seen = new Set<string>();
  const deduped: FsrsParameterSetEntity[] = [];
  for (const item of sets) {
    if (!item?.parameterSetId || seen.has(item.parameterSetId)) continue;
    seen.add(item.parameterSetId);
    deduped.push({
      ...item,
      parameters: Array.isArray(item.parameters) ? [...item.parameters] : [],
    });
  }
  if (deduped.length === 0) {
    return [createDefaultFsrsParameterSet(timestamp)];
  }
  const activeCandidates = deduped.filter((s) => s.isActive);
  let activeId: string;
  if (activeCandidates.length >= 1) {
    const winner = activeCandidates.reduce((best, cur) => {
      const bestTime = best.activatedAt ?? best.createdAt ?? 0;
      const curTime = cur.activatedAt ?? cur.createdAt ?? 0;
      if (curTime > bestTime) return cur;
      if (curTime === bestTime && (cur.createdAt ?? 0) > (best.createdAt ?? 0)) return cur;
      return best;
    });
    activeId = winner.parameterSetId;
  } else {
    const existingDefault = deduped.find((s) => s.parameterSetId === DEFAULT_PARAMETER_SET_ID);
    if (existingDefault) {
      activeId = existingDefault.parameterSetId;
    } else {
      const created = createDefaultFsrsParameterSet(timestamp);
      deduped.push(created);
      activeId = created.parameterSetId;
    }
  }
  return deduped.map((s) => ({
    ...s,
    isActive: s.parameterSetId === activeId,
    activatedAt: s.parameterSetId === activeId ? (s.activatedAt ?? timestamp) : s.activatedAt,
  }));
}

export interface ReviewHistoryEntity {
  id: string;
  cardId: string;
  deckId: string;
  rating: ReviewRating;
  previousIntervalDays: number;
  newIntervalDays: number;
  dueAt: number | null;
  difficultyAfter: number;
  stabilityAfter: number;
  reviewedAt: number;
  sessionId: string;
  durationMs: number;
  deletedAt: number | null;
  /** Additive FSRS-6 metadata (optional for backward compatibility with legacy records) */
  reviewType?: ReviewType;
  schedulerVersion?: string;
  parameterSetId?: string;
}

export interface NoteBlock {
  id: string;
  type: NoteBlockType;
  text: string;
  headingLevel: number;
  align: NoteTextAlign;
  tableRows: string[][];
  tableColumnWidthsDp: number[];
  displayWidthFraction: number;
  attachmentFileName?: string | null;
  attachmentDisplayName?: string | null;
  attachmentMimeType?: string | null;
  attachmentSizeBytes: number;
  attachmentSha256?: string | null;
  imageWidth: number;
  imageHeight: number;
}

export interface NoteRichDocument {
  version: number;
  blocks: NoteBlock[];
}

export interface DeckNoteEntity {
  id: string;
  deckId: string;
  title: string;
  contentJson: string;
  plainTextPreview: string;
  contentHash: string;
  sortOrder: number;
  createdAt: number;
  updatedAt: number;
  deletedAt: number | null;
}

export interface StoredAttachmentMeta {
  fileName: string;
  displayName: string;
  mimeType: string;
  sizeBytes: number;
  sha256: string;
  createdAt: number;
}

export interface AppSettings {
  themeKey: RushThemeKey;
  timerEnabled: boolean;
  timerSeconds: number;
  lastDiagnosticAt: number | null;
  /** Independent Android StudyTimerConfig.kt preferences (optional for backward compatibility) */
  timerFlashcardEnabled?: boolean;
  timerFlashcardSeconds?: number;
  timerMcqEnabled?: boolean;
  timerMcqSeconds?: number;
  timerSoundEnabled?: boolean;
  /** FSRS-6 scheduling preferences matching Android */
  desiredRetention?: number;
  learningStepsMinutes?: number[];
  relearningStepsMinutes?: number[];
  maxIntervalDays?: number;
  reviewOrder?: 'DUE_FIRST' | 'NEW_FIRST' | 'MIXED';
}

export interface AndroidAppSettingEntry {
  key: string;
  value: string;
}

export interface RushCollection {
  categories: CategoryEntity[];
  decks: DeckEntity[];
  cards: CardEntity[];
  cardImages: CardImageEntity[];
  reviewHistory: ReviewHistoryEntity[];
  deckNotes: DeckNoteEntity[];
  settings: AppSettings;
  /** Additive FSRS-6 parameter-set storage (optional for backward compatibility) */
  fsrsParameterSets?: FsrsParameterSetEntity[];
  /** Preserved Android v4 archive collections so round-tripping never drops Android data */
  androidSettings?: AndroidAppSettingEntry[];
  diagnosticAssessments?: Record<string, unknown>[];
  diagnosticQuestionResults?: Record<string, unknown>[];
  cramSessions?: Record<string, unknown>[];
  cramQuestionStates?: Record<string, unknown>[];
  activityLogs?: Record<string, unknown>[];
}

export type ExportFormat = 'RUSH' | 'APKG' | 'CSV' | 'TSV' | 'TXT' | 'JSON';

export type Route =
  | { name: 'home' }
  | { name: 'all_decks' }
  | { name: 'favorites' }
  | { name: 'recent' }
  | { name: 'deck'; deckId: string; highlightCardId?: string }
  | { name: 'notes'; deckId: string }
  | { name: 'review'; deckId: string; mode: 'RECALL' | 'CRAM'; filter: StudyCardFilter; cramFilter?: CramDifficulty | 'ALL' }
  | { name: 'categories' }
  | { name: 'search' }
  | { name: 'stats' }
  | { name: 'diagnostic' }
  | { name: 'trash' }
  | { name: 'sync' }
  | { name: 'export'; preselectedDeckId?: string }
  | { name: 'import' }
  | { name: 'settings' };

