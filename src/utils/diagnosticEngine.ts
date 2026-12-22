import type { CardEntity, DeckEntity, RushCollection } from '../types/rush';
import { resolveEffectiveCardType, resolveMcqMetadata } from './noteCodec';
import { createUuid } from './sha256';

/**
 * Port of Android `DiagnosticEngine.kt`:
 * - Weekly cadence (7 days) with due indicator cleared upon completion
 * - Adaptive 45% Difficult / 30% Moderate / 25% Never Taken mix of MCQ cards
 * - Easy cards excluded unless total pool requires fallback
 * - Category performance breakdown requiring MIN_CATEGORY_SAMPLE = 3
 */
export const WEEKLY_DIAGNOSTIC_INTERVAL_MS = 7 * 86_400_000;
export const DIAGNOSTIC_QUESTION_LIMIT = 20;
export const DIAGNOSTIC_QUESTION_TIMER_SEC = 60;
export const MIN_CATEGORY_SAMPLE = 3;

export interface DiagnosticQuestionResult {
  id: string;
  cardId: string;
  deckId: string;
  categoryId: string | null;
  selectedLabel: string | null;
  correctLabel: string;
  isCorrect: boolean;
  unanswered: boolean;
  answeredAt: number;
}

export interface DiagnosticCategoryBreakdown {
  categoryId: string | null;
  name: string;
  total: number;
  correct: number;
  accuracyPercent: number;
  sufficientSample: boolean;
}

export interface DiagnosticReport {
  assessmentId: string;
  completedAt: number;
  totalQuestions: number;
  correctCount: number;
  wrongCount: number;
  unansweredCount: number;
  accuracyPercent: number;
  categoryBreakdowns: DiagnosticCategoryBreakdown[];
  recommendedDecks: { deck: DeckEntity; missCount: number }[];
  results: DiagnosticQuestionResult[];
}

export function isWeeklyDiagnosticDue(collection: RushCollection, nowMs = Date.now()): boolean {
  const mcqPool = getEligibleDiagnosticMcqs(collection);
  if (mcqPool.length === 0) return false;
  const last = collection.settings.lastDiagnosticAt;
  if (!last) return true;
  return nowMs - last >= WEEKLY_DIAGNOSTIC_INTERVAL_MS;
}

export function getEligibleDiagnosticMcqs(collection: RushCollection): CardEntity[] {
  const activeDeckIds = new Set(
    collection.decks.filter((d) => !d.deletedAt && !d.isArchived).map((d) => d.id),
  );
  return collection.cards.filter(
    (c) =>
      !c.deletedAt &&
      activeDeckIds.has(c.deckId) &&
      resolveEffectiveCardType(c) === 'MULTIPLE_CHOICE' &&
      resolveMcqMetadata(c) !== null,
  );
}

function deterministicShuffle<T extends { id: string }>(items: readonly T[], seed: number): T[] {
  return [...items]
    .map((item) => {
      let hash = seed;
      for (let i = 0; i < item.id.length; i++) {
        hash = (hash * 31 + item.id.charCodeAt(i)) >>> 0;
      }
      return { item, key: hash };
    })
    .sort((a, b) => a.key - b.key)
    .map((x) => x.item);
}

export function buildDiagnosticQueue(
  collection: RushCollection,
  limit = DIAGNOSTIC_QUESTION_LIMIT,
  seed = Date.now(),
): CardEntity[] {
  const all = getEligibleDiagnosticMcqs(collection);
  if (all.length === 0) return [];
  const cap = Math.min(limit, all.length);

  const difficult = deterministicShuffle(
    all.filter((c) => c.cramDifficulty === 'DIFFICULT' || c.lapses >= 2 || c.status === 'RELEARNING'),
    seed + 1,
  );
  const moderate = deterministicShuffle(
    all.filter(
      (c) =>
        !difficult.includes(c) &&
        (c.cramDifficulty === 'MODERATE' || (c.reviewCount > 0 && c.cramDifficulty !== 'EASY')),
    ),
    seed + 2,
  );
  const neverTaken = deterministicShuffle(
    all.filter((c) => !difficult.includes(c) && !moderate.includes(c) && c.reviewCount === 0 && c.cramReviewCount === 0),
    seed + 3,
  );
  const easyFallback = deterministicShuffle(
    all.filter((c) => !difficult.includes(c) && !moderate.includes(c) && !neverTaken.includes(c)),
    seed + 4,
  );

  const targetDiff = Math.round(cap * 0.45);
  const targetMod = Math.round(cap * 0.30);
  const targetNew = Math.max(0, cap - targetDiff - targetMod);

  const picked: CardEntity[] = [];
  const pickedIds = new Set<string>();
  const take = (pool: readonly CardEntity[], max: number) => {
    for (const c of pool) {
      if (picked.length >= cap || max <= 0) break;
      if (!pickedIds.has(c.id)) {
        picked.push(c);
        pickedIds.add(c.id);
        max--;
      }
    }
  };

  take(difficult, targetDiff);
  take(moderate, targetMod);
  take(neverTaken, targetNew);
  // Redistribute shortfall across remaining pools (Easy last)
  take(difficult, cap - picked.length);
  take(moderate, cap - picked.length);
  take(neverTaken, cap - picked.length);
  if (picked.length < cap) {
    take(easyFallback, cap - picked.length);
  }
  return picked;
}

export function buildDiagnosticReport(
  collection: RushCollection,
  rawResults: readonly DiagnosticQuestionResult[],
  completedAt = Date.now(),
): DiagnosticReport {
  const assessmentId = createUuid();
  const totalQuestions = rawResults.length;
  const correctCount = rawResults.filter((r) => r.isCorrect).length;
  const unansweredCount = rawResults.filter((r) => r.unanswered).length;
  const wrongCount = Math.max(0, totalQuestions - correctCount - unansweredCount);
  const accuracyPercent = totalQuestions > 0 ? Math.round((correctCount / totalQuestions) * 100) : 0;

  const catById = new Map(collection.categories.filter((c) => !c.deletedAt).map((c) => [c.id, c]));
  const deckById = new Map(collection.decks.filter((d) => !d.deletedAt).map((d) => [d.id, d]));

  const catBuckets = new Map<string, { categoryId: string | null; name: string; total: number; correct: number }>();
  const deckMisses = new Map<string, number>();

  for (const r of rawResults) {
    const deck = deckById.get(r.deckId);
    const catId = r.categoryId ?? deck?.topicCategoryId ?? deck?.courseCategoryId ?? deck?.categoryId ?? null;
    const key = catId ?? '__uncategorized__';
    const name = catId ? catById.get(catId)?.name ?? 'Uncategorized' : 'Uncategorized';
    const bucket = catBuckets.get(key) ?? { categoryId: catId, name, total: 0, correct: 0 };
    bucket.total++;
    if (r.isCorrect) bucket.correct++;
    catBuckets.set(key, bucket);

    if (!r.isCorrect && deck) {
      deckMisses.set(deck.id, (deckMisses.get(deck.id) ?? 0) + 1);
    }
  }

  const categoryBreakdowns: DiagnosticCategoryBreakdown[] = [...catBuckets.values()]
    .map((b) => ({
      categoryId: b.categoryId,
      name: b.name,
      total: b.total,
      correct: b.correct,
      accuracyPercent: b.total > 0 ? Math.round((b.correct / b.total) * 100) : 0,
      sufficientSample: b.total >= MIN_CATEGORY_SAMPLE,
    }))
    .sort((a, b) => Number(b.sufficientSample) - Number(a.sufficientSample) || a.accuracyPercent - b.accuracyPercent);

  const recommendedDecks = [...deckMisses.entries()]
    .map(([deckId, missCount]) => ({ deck: deckById.get(deckId)!, missCount }))
    .filter((item) => Boolean(item.deck))
    .sort((a, b) => b.missCount - a.missCount)
    .slice(0, 5);

  return {
    assessmentId,
    completedAt,
    totalQuestions,
    correctCount,
    wrongCount,
    unansweredCount,
    accuracyPercent,
    categoryBreakdowns,
    recommendedDecks,
    results: [...rawResults],
  };
}
