import {
  DEFAULT_FSRS6_PARAMETERS,
  DEFAULT_PARAMETER_SET_ID,
  DEFAULT_SCHEDULER_VERSION,
  normalizeReviewType,
  type CardEntity,
  type CardStatus,
  type CramDifficulty,
  type FsrsParameterSetEntity,
  type ReviewHistoryEntity,
  type ReviewRating,
} from '../types/rush';

export type ReviewOrder = 'DUE_FIRST' | 'NEW_FIRST' | 'MIXED';

export interface SchedulingSettings {
  fsrsEnabled: boolean;
  desiredRetention: number;
  learningStepsMinutes: number[];
  relearningStepsMinutes: number[];
  maxIntervalDays: number;
  reviewOrder: ReviewOrder;
  newCardsPerDay: number;
  maxReviewsPerDay: number;
  enableFuzz: boolean;
}

export const DEFAULT_SCHEDULING_SETTINGS: SchedulingSettings = {
  fsrsEnabled: true,
  desiredRetention: 0.9,
  learningStepsMinutes: [1, 10],
  relearningStepsMinutes: [10],
  maxIntervalDays: 36500,
  reviewOrder: 'DUE_FIRST',
  newCardsPerDay: 20,
  maxReviewsPerDay: 200,
  enableFuzz: false,
};

export interface SchedulingOutcome {
  updatedCard: CardEntity;
  intervalDays: number;
  nextDueAt: number;
  previewLabel: string;
}

const DAY_MS = 86_400_000;
const MIN_MS = 60_000;

const RATING_CODE: Record<ReviewRating, number> = {
  AGAIN: 1,
  HARD: 2,
  GOOD: 3,
  EASY: 4,
};

const ALL_RATINGS: readonly ReviewRating[] = ['AGAIN', 'HARD', 'GOOD', 'EASY'];

/**
 * Resolve the active FSRS-6 21-parameter weight vector, falling back safely
 * to the official FSRS4Anki v6.1.3 defaults if missing or malformed.
 */
export function resolveEffectiveWeights(candidate?: readonly number[] | null): readonly number[] {
  if (
    Array.isArray(candidate) &&
    candidate.length === DEFAULT_FSRS6_PARAMETERS.length &&
    candidate.every((v) => typeof v === 'number' && Number.isFinite(v))
  ) {
    return candidate;
  }
  return DEFAULT_FSRS6_PARAMETERS;
}

export function getActiveFsrsParameterSet(
  sets?: readonly FsrsParameterSetEntity[] | null,
): { parameterSetId: string; schedulerVersion: string; weights: readonly number[] } {
  const active = Array.isArray(sets) ? sets.find((s) => s.isActive) : undefined;
  if (active) {
    return {
      parameterSetId: active.parameterSetId || DEFAULT_PARAMETER_SET_ID,
      schedulerVersion: active.schedulerVersion || DEFAULT_SCHEDULER_VERSION,
      weights: resolveEffectiveWeights(active.parameters),
    };
  }
  return {
    parameterSetId: DEFAULT_PARAMETER_SET_ID,
    schedulerVersion: DEFAULT_SCHEDULER_VERSION,
    weights: DEFAULT_FSRS6_PARAMETERS,
  };
}

function round2(v: number): number {
  return Math.round(v * 100) / 100;
}

function constrainDifficulty(d: number): number {
  const rounded = round2(d);
  return Math.min(10.0, Math.max(1.0, rounded));
}

export function forgettingCurve(
  elapsedDays: number,
  stability: number,
  weights: readonly number[] = DEFAULT_FSRS6_PARAMETERS,
): number {
  if (stability <= 0) return 0.9;
  const decay = -weights[20];
  const factor = Math.pow(0.9, 1.0 / decay) - 1.0;
  return Math.pow(1.0 + (factor * elapsedDays) / stability, decay);
}

function nextInterval(
  stability: number,
  settings: SchedulingSettings,
  weights: readonly number[] = DEFAULT_FSRS6_PARAMETERS,
): number {
  const r = Math.min(0.95, Math.max(0.75, settings.desiredRetention));
  const decay = -weights[20];
  const factor = Math.pow(0.9, 1.0 / decay) - 1.0;
  const raw = (stability / factor) * (Math.pow(r, 1.0 / decay) - 1.0);
  return Math.min(settings.maxIntervalDays, Math.max(1, Math.round(raw)));
}

function initDifficulty(rating: ReviewRating, w: readonly number[]): number {
  const code = RATING_CODE[rating];
  return constrainDifficulty(w[4] - Math.exp(w[5] * (code - 1)) + 1.0);
}

function initStability(rating: ReviewRating, w: readonly number[]): number {
  const code = RATING_CODE[rating];
  return round2(Math.max(w[code - 1], 0.1));
}

function linearDamping(deltaD: number, oldD: number): number {
  return (deltaD * (10.0 - oldD)) / 9.0;
}

function nextDifficulty(d: number, rating: ReviewRating, w: readonly number[]): number {
  const code = RATING_CODE[rating];
  const deltaD = -w[6] * (code - 3);
  const nextD = d + linearDamping(deltaD, d);
  const meanReverted = w[7] * initDifficulty('EASY', w) + (1.0 - w[7]) * nextD;
  return constrainDifficulty(meanReverted);
}

function nextShortTermStability(s: number, rating: ReviewRating, w: readonly number[]): number {
  const code = RATING_CODE[rating];
  let sinc = Math.exp(w[17] * (code - 3 + w[18])) * Math.pow(s, -w[19]);
  if (code >= 3) {
    sinc = Math.max(sinc, 1.0);
  }
  return round2(Math.max(0.1, s * sinc));
}

function nextRecallStability(
  d: number,
  s: number,
  r: number,
  rating: ReviewRating,
  w: readonly number[],
): number {
  const hardPenalty = rating === 'HARD' ? w[15] : 1.0;
  const easyBonus = rating === 'EASY' ? w[16] : 1.0;
  const factor =
    1.0 +
    Math.exp(w[8]) *
      (11.0 - d) *
      Math.pow(s, -w[9]) *
      (Math.exp((1.0 - r) * w[10]) - 1.0) *
      hardPenalty *
      easyBonus;
  return round2(Math.max(0.1, s * factor));
}

function nextForgetStability(d: number, s: number, r: number, w: readonly number[]): number {
  const sMin = s / Math.exp(w[17] * w[18]);
  const next =
    w[11] *
    Math.pow(d, -w[12]) *
    (Math.pow(s + 1.0, w[13]) - 1.0) *
    Math.exp((1.0 - r) * w[14]);
  return round2(Math.max(0.1, Math.min(next, sMin)));
}

function fallbackSm2Interval(currentDays: number, rating: ReviewRating): number {
  const base = Math.max(1.0, currentDays);
  switch (rating) {
    case 'AGAIN':
      return 1.0;
    case 'HARD':
      return base * 1.2;
    case 'GOOD':
      return base * 2.5;
    case 'EASY':
      return base * 3.2;
  }
}

/**
 * Matches Android FsrsScheduler.classifyRecallDifficulty verbatim.
 */
export function classifyRecallDifficulty(card: CardEntity): CramDifficulty {
  if (card.reviewCount <= 0) return 'NONE';
  const accuracy = card.correctCount / card.reviewCount;
  if (card.status === 'RELEARNING' || card.lapses >= 2 || card.difficulty >= 5.8 || accuracy < 0.6) {
    return 'DIFFICULT';
  }
  if (card.lapses === 0 && card.difficulty <= 4.5 && accuracy >= 0.85 && card.status === 'REVIEW') {
    return 'EASY';
  }
  return 'MODERATE';
}

export function formatInterval(days: number): string {
  const seconds = Math.round(days * 86_400);
  const minutes = Math.round(days * 1_440);
  if (seconds < 60) return `${Math.max(10, seconds)}s`;
  if (minutes < 60) return `${minutes}m`;
  if (days < 1.0) return `${Math.max(1, Math.round(days * 24))}h`;
  if (days < 7.0) return `${Math.max(1, Math.round(days))}d`;
  if (days < 30.0) return `${Math.max(1, Math.round(days / 7))}w`;
  if (days < 365.0) return `${(days / 30).toFixed(1)}mo`;
  return `${(days / 365).toFixed(1)}y`;
}

function buildOutcome(params: {
  card: CardEntity;
  rating: ReviewRating;
  status: CardStatus;
  stepIndex: number;
  difficulty: number;
  stability: number;
  intervalDays: number;
  dueAt: number;
  nowMs: number;
}): SchedulingOutcome {
  const { card, rating, status, stepIndex, difficulty, stability, intervalDays, dueAt, nowMs } = params;
  const preliminary: CardEntity = {
    ...card,
    status,
    difficulty,
    stability,
    previousIntervalDays: card.intervalDays,
    intervalDays,
    learningStepIndex: stepIndex,
    reviewCount: card.reviewCount + 1,
    correctCount: card.correctCount + (rating !== 'AGAIN' ? 1 : 0),
    lapses: card.lapses + (rating === 'AGAIN' && card.reviewCount > 0 ? 1 : 0),
    lastReviewedAt: nowMs,
    dueAt,
    updatedAt: nowMs,
  };
  const updatedCard: CardEntity = {
    ...preliminary,
    cramDifficulty: classifyRecallDifficulty(preliminary),
  };
  return {
    updatedCard,
    intervalDays,
    nextDueAt: dueAt,
    previewLabel: formatInterval(intervalDays),
  };
}

/**
 * Exact port of Android `FsrsScheduler.schedule` (FSRS4Anki v6.1.3 / FSRS-6 21-parameter engine).
 * Guarantees identical scheduling outcomes between Android and Windows Desktop clients.
 */
export function scheduleCardFsrs6(
  card: CardEntity,
  rating: ReviewRating,
  settings: SchedulingSettings = DEFAULT_SCHEDULING_SETTINGS,
  nowMs = Date.now(),
  weightsInput?: readonly number[] | null,
): SchedulingOutcome {
  const w = resolveEffectiveWeights(weightsInput);
  const elapsedDays =
    card.lastReviewedAt != null ? Math.max(0.0, (nowMs - card.lastReviewedAt) / DAY_MS) : 0.0;

  const isNew = card.status === 'NEW' && card.reviewCount === 0;
  const isLearningOrRelearning =
    card.status === 'NEW' || card.status === 'LEARNING' || card.status === 'RELEARNING';
  const steps =
    card.status === 'RELEARNING' ? settings.relearningStepsMinutes : settings.learningStepsMinutes;

  let newDifficulty: number;
  let newStability: number;
  if (isNew || card.stability <= 0) {
    newDifficulty = initDifficulty(rating, w);
    newStability = initStability(rating, w);
  } else if (isLearningOrRelearning) {
    newDifficulty = nextDifficulty(card.difficulty, rating, w);
    newStability = nextShortTermStability(card.stability, rating, w);
  } else {
    const r = forgettingCurve(elapsedDays, card.stability, w);
    newDifficulty = nextDifficulty(card.difficulty, rating, w);
    newStability =
      rating === 'AGAIN'
        ? nextForgetStability(card.difficulty, card.stability, r, w)
        : nextRecallStability(card.difficulty, card.stability, r, rating, w);
  }

  if (isLearningOrRelearning && steps.length > 0) {
    if (rating === 'AGAIN') {
      const mins = Math.max(1, steps[0]);
      return buildOutcome({
        card,
        rating,
        status: card.status === 'NEW' ? 'LEARNING' : card.status,
        stepIndex: 0,
        difficulty: newDifficulty,
        stability: newStability,
        intervalDays: mins / 1440.0,
        dueAt: nowMs + mins * MIN_MS,
        nowMs,
      });
    }
    if (rating === 'HARD') {
      const idx = Math.min(steps.length - 1, Math.max(0, card.learningStepIndex));
      const mins = Math.max(1, Math.round(steps[idx] * 1.5));
      return buildOutcome({
        card,
        rating,
        status: card.status === 'NEW' ? 'LEARNING' : card.status,
        stepIndex: card.learningStepIndex,
        difficulty: newDifficulty,
        stability: newStability,
        intervalDays: mins / 1440.0,
        dueAt: nowMs + mins * MIN_MS,
        nowMs,
      });
    }
    if (rating === 'GOOD') {
      const nextStepIdx = card.learningStepIndex + 1;
      if (nextStepIdx < steps.length) {
        const mins = Math.max(1, steps[nextStepIdx]);
        return buildOutcome({
          card,
          rating,
          status: card.status === 'NEW' ? 'LEARNING' : card.status,
          stepIndex: nextStepIdx,
          difficulty: newDifficulty,
          stability: newStability,
          intervalDays: mins / 1440.0,
          dueAt: nowMs + mins * MIN_MS,
          nowMs,
        });
      }
    }
  }

  if (rating === 'AGAIN') {
    const relearnMins = settings.relearningStepsMinutes[0] ?? 10;
    return buildOutcome({
      card,
      rating,
      status: 'RELEARNING',
      stepIndex: 0,
      difficulty: newDifficulty,
      stability: newStability,
      intervalDays: relearnMins / 1440.0,
      dueAt: nowMs + relearnMins * MIN_MS,
      nowMs,
    });
  }

  let scheduledDays: number;
  if (settings.fsrsEnabled) {
    const goodS =
      isNew || card.stability <= 0
        ? initStability('GOOD', w)
        : isLearningOrRelearning
          ? nextShortTermStability(card.stability, 'GOOD', w)
          : nextRecallStability(
              card.difficulty,
              card.stability,
              forgettingCurve(elapsedDays, card.stability, w),
              'GOOD',
              w,
            );
    const goodBase = nextInterval(goodS, settings, w);

    if (rating === 'HARD') {
      const hardRaw = nextInterval(newStability, settings, w);
      scheduledDays = Math.min(hardRaw, goodBase);
    } else if (rating === 'GOOD') {
      if (isLearningOrRelearning) {
        scheduledDays = goodBase;
      } else {
        const hardRaw = nextInterval(
          nextRecallStability(
            card.difficulty,
            card.stability,
            forgettingCurve(elapsedDays, card.stability, w),
            'HARD',
            w,
          ),
          settings,
          w,
        );
        const hardClamped = Math.min(hardRaw, goodBase);
        scheduledDays = Math.min(settings.maxIntervalDays, Math.max(goodBase, hardClamped + 1));
      }
    } else {
      const easyRaw = nextInterval(newStability, settings, w);
      scheduledDays = Math.min(settings.maxIntervalDays, Math.max(easyRaw, goodBase + 1));
    }
  } else {
    scheduledDays = Math.min(
      settings.maxIntervalDays,
      Math.max(1, Math.round(fallbackSm2Interval(card.intervalDays, rating))),
    );
  }

  return buildOutcome({
    card,
    rating,
    status: 'REVIEW',
    stepIndex: 0,
    difficulty: newDifficulty,
    stability: newStability,
    intervalDays: scheduledDays,
    dueAt: nowMs + scheduledDays * DAY_MS,
    nowMs,
  });
}

export function previewAllFsrs6(
  card: CardEntity,
  settings: SchedulingSettings = DEFAULT_SCHEDULING_SETTINGS,
  nowMs = Date.now(),
  weightsInput?: readonly number[] | null,
): Record<ReviewRating, SchedulingOutcome> {
  const result = {} as Record<ReviewRating, SchedulingOutcome>;
  for (const rating of ALL_RATINGS) {
    result[rating] = scheduleCardFsrs6(card, rating, settings, nowMs, weightsInput);
  }
  return result;
}

/**
 * Deterministically replays all non-deleted SCHEDULED review events for a card
 * in strict chronological order `(reviewedAt, id)` through FSRS-6.
 * Used during cross-device sync so reviews from Android and Windows both survive
 * and converge to the exact same scheduling state regardless of sync arrival order.
 */
export function replayCardScheduleFromHistory(
  card: CardEntity,
  historyEvents: readonly ReviewHistoryEntity[],
  parameterSets?: readonly FsrsParameterSetEntity[] | null,
  settings: SchedulingSettings = DEFAULT_SCHEDULING_SETTINGS,
): CardEntity {
  const paramById = new Map<string, readonly number[]>();
  if (Array.isArray(parameterSets)) {
    for (const ps of parameterSets) {
      if (ps?.parameterSetId) {
        paramById.set(ps.parameterSetId, resolveEffectiveWeights(ps.parameters));
      }
    }
  }
  const activeFallback = getActiveFsrsParameterSet(parameterSets).weights;

  const seenIds = new Set<string>();
  const relevant = historyEvents
    .filter((ev) => {
      if (!ev || ev.deletedAt != null || ev.cardId !== card.id) return false;
      if (seenIds.has(ev.id)) return false;
      seenIds.add(ev.id);
      const rType = normalizeReviewType(ev.reviewType);
      return rType === 'SCHEDULED';
    })
    .sort((a, b) => a.reviewedAt - b.reviewedAt || a.id.localeCompare(b.id));

  if (relevant.length === 0) {
    return card;
  }

  let state: CardEntity = {
    ...card,
    status: 'NEW',
    difficulty: 5.0,
    stability: 0.0,
    intervalDays: 0.0,
    previousIntervalDays: 0.0,
    learningStepIndex: 0,
    reviewCount: 0,
    correctCount: 0,
    lapses: 0,
    lastReviewedAt: null,
    dueAt: null,
  };

  for (const ev of relevant) {
    const weights = (ev.parameterSetId && paramById.get(ev.parameterSetId)) || activeFallback;
    const outcome = scheduleCardFsrs6(state, ev.rating, settings, ev.reviewedAt, weights);
    state = outcome.updatedCard;
  }

  return {
    ...state,
    // Keep non-scheduling content & user-edited metadata intact
    front: card.front,
    back: card.back,
    notes: card.notes,
    categoryId: card.categoryId,
    cardType: card.cardType,
    typeMetadataJson: card.typeMetadataJson,
    isFavorite: card.isFavorite,
    cramReviewCount: card.cramReviewCount,
    lastCramStudiedAt: card.lastCramStudiedAt,
    sortOrder: card.sortOrder,
    createdAt: card.createdAt,
    updatedAt: Math.max(card.updatedAt, state.lastReviewedAt ?? 0),
    deletedAt: card.deletedAt,
  };
}
