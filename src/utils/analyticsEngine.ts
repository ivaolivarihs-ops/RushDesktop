import {
  normalizeReviewType,
  type CardEntity,
  type CategoryEntity,
  type CategoryLevel,
  type DeckEntity,
  type RushCollection,
} from '../types/rush';

export const MIN_REVIEWS_FOR_PERFORMANCE = 3;

export interface DeckStudyMetrics {
  deck: DeckEntity;
  totalCards: number;
  newCards: number;
  learningCards: number;
  reviewCards: number;
  dueCards: number;
  attemptedCards: number;
  unstudiedCards: number;
  coveragePercent: number;
  recallAttempts: number;
  recallCorrect: number;
  accuracyPercent: number | null;
  totalActivity: number;
  activityPercent: number;
  categoryLabel: string;
}

export interface HeatmapDay {
  dateKey: string;
  timestamp: number;
  count: number;
  level: 0 | 1 | 2 | 3 | 4;
}

export interface StreakStats {
  currentStreak: number;
  longestStreak: number;
  reviewedToday: number;
  totalReviews: number;
  overallAccuracy: number | null;
  activeDays: number;
}

export interface CategoryProgressItem {
  category: CategoryEntity;
  level: CategoryLevel;
  deckIds: string[];
  deckCount: number;
  totalCards: number;
  studiedCards: number;
  learnedCards: number;
  difficultCards: number;
  needsReviewCards: number;
  unstudiedCards: number;
  progressPercent: number;
}

function dayKeyFromMs(ms: number): string {
  const d = new Date(ms);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function buildDeckCategorizationLabel(
  deck: DeckEntity,
  categories: readonly CategoryEntity[],
): string {
  const byId = new Map(categories.filter((c) => !c.deletedAt).map((c) => [c.id, c]));
  const parts: string[] = [];
  const pushUnique = (id?: string | null) => {
    if (!id) return;
    const cat = byId.get(id);
    if (cat && !parts.includes(cat.name)) parts.push(cat.name);
  };
  pushUnique(deck.programCategoryId);
  pushUnique(deck.courseCategoryId);
  pushUnique(deck.topicCategoryId);
  if (parts.length === 0) pushUnique(deck.categoryId);
  return parts.length > 0 ? parts.join(' / ') : 'General';
}

export function buildDeckMetrics(
  collection: RushCollection,
  nowMs = Date.now(),
): DeckStudyMetrics[] {
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);
  const activeCards = collection.cards.filter((c) => !c.deletedAt);
  const activeHistory = collection.reviewHistory.filter((h) => !h.deletedAt);

  const rawList = activeDecks.map((deck) => {
    const cards = activeCards.filter((c) => c.deckId === deck.id);
    const totalCards = cards.length;
    const newCards = cards.filter((c) => c.status === 'NEW').length;
    const learningCards = cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length;
    const reviewCards = cards.filter((c) => c.status === 'REVIEW').length;
    const dueCards = cards.filter((c) => !c.dueAt || c.dueAt <= nowMs).length;
    const attemptedCards = cards.filter((c) => c.reviewCount > 0 || c.cramReviewCount > 0).length;
    const unstudiedCards = Math.max(0, totalCards - attemptedCards);
    const coveragePercent = totalCards > 0 ? Math.round((attemptedCards / totalCards) * 100) : 0;

    const scheduledEvents = activeHistory.filter(
      (h) => h.deckId === deck.id && normalizeReviewType(h.reviewType) === 'SCHEDULED',
    );
    const recallAttempts = scheduledEvents.length || cards.reduce((s, c) => s + c.reviewCount, 0);
    const recallCorrect = scheduledEvents.length
      ? scheduledEvents.filter((h) => h.rating !== 'AGAIN').length
      : cards.reduce((s, c) => s + c.correctCount, 0);
    const accuracyPercent =
      recallAttempts >= MIN_REVIEWS_FOR_PERFORMANCE
        ? Math.round((recallCorrect / recallAttempts) * 100)
        : null;
    const totalActivity =
      recallAttempts + cards.reduce((s, c) => s + c.cramReviewCount, 0);

    return {
      deck,
      totalCards,
      newCards,
      learningCards,
      reviewCards,
      dueCards,
      attemptedCards,
      unstudiedCards,
      coveragePercent,
      recallAttempts,
      recallCorrect,
      accuracyPercent,
      totalActivity,
      activityPercent: 0,
      categoryLabel: buildDeckCategorizationLabel(deck, collection.categories),
    };
  });

  const maxActivity = Math.max(1, ...rawList.map((d) => d.totalActivity));
  return rawList.map((item) => ({
    ...item,
    activityPercent: item.totalActivity > 0 ? Math.round((item.totalActivity / maxActivity) * 100) : 0,
  }));
}

export function buildStudyHeatmap(
  collection: RushCollection,
  days = 84,
  nowMs = Date.now(),
): HeatmapDay[] {
  const counts = new Map<string, number>();
  for (const h of collection.reviewHistory) {
    if (h.deletedAt != null) continue;
    const k = dayKeyFromMs(h.reviewedAt);
    counts.set(k, (counts.get(k) ?? 0) + 1);
  }
  const today = new Date(nowMs);
  today.setHours(0, 0, 0, 0);
  const out: HeatmapDay[] = [];
  for (let i = days - 1; i >= 0; i--) {
    const dt = new Date(today.getTime() - i * 86_400_000);
    const key = dayKeyFromMs(dt.getTime());
    const count = counts.get(key) ?? 0;
    const level: 0 | 1 | 2 | 3 | 4 =
      count === 0 ? 0 : count <= 3 ? 1 : count <= 8 ? 2 : count <= 15 ? 3 : 4;
    out.push({ dateKey: key, timestamp: dt.getTime(), count, level });
  }
  return out;
}

export function buildStreakStats(collection: RushCollection, nowMs = Date.now()): StreakStats {
  const active = collection.reviewHistory.filter((h) => h.deletedAt == null);
  const daySet = new Set(active.map((h) => dayKeyFromMs(h.reviewedAt)));
  const todayKey = dayKeyFromMs(nowMs);
  const reviewedToday = active.filter((h) => dayKeyFromMs(h.reviewedAt) === todayKey).length;

  let currentStreak = 0;
  const cursor = new Date(nowMs);
  cursor.setHours(0, 0, 0, 0);
  if (!daySet.has(dayKeyFromMs(cursor.getTime()))) {
    cursor.setDate(cursor.getDate() - 1);
  }
  while (daySet.has(dayKeyFromMs(cursor.getTime()))) {
    currentStreak++;
    cursor.setDate(cursor.getDate() - 1);
  }

  const sortedDays = [...daySet].sort();
  let longestStreak = 0;
  let run = 0;
  let prevMs: number | null = null;
  for (const key of sortedDays) {
    const ms = new Date(`${key}T00:00:00`).getTime();
    if (prevMs != null && Math.round((ms - prevMs) / 86_400_000) === 1) {
      run++;
    } else {
      run = 1;
    }
    if (run > longestStreak) longestStreak = run;
    prevMs = ms;
  }

  const scheduled = active.filter((h) => normalizeReviewType(h.reviewType) === 'SCHEDULED');
  const overallAccuracy =
    scheduled.length > 0
      ? Math.round((scheduled.filter((h) => h.rating !== 'AGAIN').length / scheduled.length) * 100)
      : null;

  return {
    currentStreak,
    longestStreak,
    reviewedToday,
    totalReviews: active.length,
    overallAccuracy,
    activeDays: daySet.size,
  };
}

function effectiveCategoryLevel(cat: CategoryEntity, allActive: readonly CategoryEntity[]): CategoryLevel {
  if (cat.level) return cat.level;
  if (!cat.parentCategoryId) return 'PROGRAM';
  const parent = allActive.find((p) => p.id === cat.parentCategoryId);
  if (!parent) return 'GENERAL';
  if (!parent.parentCategoryId) return 'COURSE';
  return 'TOPIC';
}

function summarizeCardsForProgress(cards: readonly CardEntity[]) {
  const totalCards = cards.length;
  let studiedCards = 0;
  let learnedCards = 0;
  let difficultCards = 0;
  let needsReviewCards = 0;
  let unstudiedCards = 0;

  for (const c of cards) {
    const attempted = c.reviewCount > 0 || c.cramReviewCount > 0;
    if (!attempted) {
      unstudiedCards++;
      continue;
    }
    studiedCards++;
    if (c.status === 'REVIEW' && c.lapses === 0 && c.cramDifficulty !== 'DIFFICULT') {
      learnedCards++;
    } else if (c.cramDifficulty === 'DIFFICULT' || c.lapses >= 2 || c.status === 'RELEARNING') {
      difficultCards++;
    } else {
      needsReviewCards++;
    }
  }

  const progressPercent = totalCards > 0 ? Math.round((studiedCards / totalCards) * 100) : 0;
  return { totalCards, studiedCards, learnedCards, difficultCards, needsReviewCards, unstudiedCards, progressPercent };
}

export function deckBelongsToCategory(deck: DeckEntity, catId: string): boolean {
  return (
    deck.categoryId === catId ||
    deck.programCategoryId === catId ||
    deck.courseCategoryId === catId ||
    deck.topicCategoryId === catId
  );
}

export function buildCategoryProgress(collection: RushCollection): CategoryProgressItem[] {
  const activeCats = collection.categories.filter((c) => !c.deletedAt);
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);
  const activeCards = collection.cards.filter((c) => !c.deletedAt);

  return activeCats.map((cat) => {
    const childIds = new Set<string>([cat.id]);
    let changed = true;
    while (changed) {
      changed = false;
      for (const c of activeCats) {
        if (c.parentCategoryId && childIds.has(c.parentCategoryId) && !childIds.has(c.id)) {
          childIds.add(c.id);
          changed = true;
        }
      }
    }
    const matchingDecks = activeDecks.filter((d) =>
      [...childIds].some((id) => deckBelongsToCategory(d, id)),
    );
    const deckIds = matchingDecks.map((d) => d.id);
    const deckIdSet = new Set(deckIds);
    const matchingCards = activeCards.filter(
      (c) => deckIdSet.has(c.deckId) || (c.categoryId != null && childIds.has(c.categoryId)),
    );
    return {
      category: cat,
      level: effectiveCategoryLevel(cat, activeCats),
      deckIds,
      deckCount: deckIds.length,
      ...summarizeCardsForProgress(matchingCards),
    };
  });
}

/**
 * Strictly course-scoped topic organizer matching Android `AnalyticsEngine.buildCourseTopicProgressItems`.
 * Never leaks decks from another course even when legacy topic links exist.
 */
export function buildCourseTopicProgressItems(
  collection: RushCollection,
  courseId: string,
): CategoryProgressItem[] {
  const activeCats = collection.categories.filter((c) => !c.deletedAt);
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);
  const activeCards = collection.cards.filter((c) => !c.deletedAt);

  const courseDecks = activeDecks.filter(
    (d) => d.courseCategoryId === courseId || d.categoryId === courseId,
  );
  const topics = activeCats.filter(
    (c) => c.parentCategoryId === courseId && (c.level === 'TOPIC' || c.level === 'GENERAL' || !c.level),
  );

  return topics.map((topic) => {
    const linkedDecks = courseDecks.filter(
      (d) => d.topicCategoryId === topic.id || d.categoryId === topic.id,
    );
    const deckIds = linkedDecks.map((d) => d.id);
    const deckIdSet = new Set(deckIds);
    const cards = activeCards.filter((c) => deckIdSet.has(c.deckId));
    return {
      category: topic,
      level: topic.level ?? 'TOPIC',
      deckIds,
      deckCount: deckIds.length,
      ...summarizeCardsForProgress(cards),
    };
  });
}
