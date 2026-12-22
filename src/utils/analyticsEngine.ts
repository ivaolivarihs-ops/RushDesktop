import {
  normalizeReviewType,
  type CardEntity,
  type CategoryEntity,
  type CategoryLevel,
  type DeckEntity,
  type ReviewHistoryEntity,
  type RushCollection,
} from '../types/rush';

export const MIN_REVIEWS_FOR_PERFORMANCE = 3;

export type CategoryProgressSortOrder = 'HIGHEST_FIRST' | 'LOWEST_FIRST';

export type MasteryBucket = 'UNSTUDIED' | 'LEARNED' | 'NEEDS_REVIEW' | 'DIFFICULT';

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

/** Exact Android StudyHeatmap cell level: -2 out-of-year, -1 future, 0 empty, 1..4 intensity. */
export type YearlyHeatmapLevel = -2 | -1 | 0 | 1 | 2 | 3 | 4;

export interface YearlyHeatmapCell {
  dateKey: string;
  year: number;
  month: number; // 0..11
  day: number; // 1..31
  timestamp: number;
  count: number;
  level: YearlyHeatmapLevel;
}

export interface YearlyHeatmapMonthLabel {
  weekIndex: number;
  label: string;
}

export interface YearlyHeatmapGrid {
  year: number;
  weeks: YearlyHeatmapCell[][];
  monthLabels: YearlyHeatmapMonthLabel[];
  availableYears: number[];
}

export interface YearlyHeatmapStats {
  year: number;
  totalCards: number;
  activeDays: number;
  currentStreak: number;
  totalStudied: number;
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
  topLevelDeckIds: string[];
  deckCount: number;
  totalCards: number;
  studiedCards: number;
  learnedCards: number;
  difficultCards: number;
  needsReviewCards: number;
  unstudiedCards: number;
  progressPercent: number;
  learnedPercent: number;
  difficultPercent: number;
  needsReviewPercent: number;
}

export interface CollectionLearningOverview {
  totalCards: number;
  studiedCards: number;
  learnedCards: number;
  difficultCards: number;
  needsReviewCards: number;
  unstudiedCards: number;
  learnedPercent: number;
  difficultPercent: number;
  needsReviewPercent: number;
}

export interface CategoryDeckHierarchy {
  allDecks: DeckEntity[];
  topLevelDecks: DeckEntity[];
  primaryDeck: DeckEntity | null;
  subdecks: DeckEntity[];
  subdecksByParentId: Map<string, DeckEntity[]>;
}

const MONTH_SHORT_NAMES = [
  'Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun',
  'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec',
] as const;

export function dayKeyFromMs(ms: number): string {
  const d = new Date(ms);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function dayKeyFromDate(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function formatHeatmapDateLabel(dateKey: string): string {
  const parts = dateKey.split('-').map(Number);
  if (parts.length !== 3 || parts.some((n) => Number.isNaN(n))) return dateKey;
  const [y, m, day] = parts;
  return `${MONTH_SHORT_NAMES[Math.max(0, Math.min(11, m - 1))]} ${day}, ${y}`;
}

/** Exact Android StudyHeatmap intensity mapping: 0, 1-4, 5-14, 15-29, 30+. */
export function resolveHeatmapIntensityLevel(count: number): 0 | 1 | 2 | 3 | 4 {
  if (count <= 0) return 0;
  if (count <= 4) return 1;
  if (count <= 14) return 2;
  if (count <= 29) return 3;
  return 4;
}

/** Build local-date review counts map across ALL non-deleted review history entries. */
export function buildDailyReviewCounts(
  reviewHistory: readonly ReviewHistoryEntity[],
): Map<string, number> {
  const counts = new Map<string, number>();
  for (const h of reviewHistory) {
    if (h.deletedAt != null) continue;
    const key = dayKeyFromMs(h.reviewedAt);
    counts.set(key, (counts.get(key) ?? 0) + 1);
  }
  return counts;
}

/**
 * Exact Android `DeckOrganizer.computeYearlyHeatmapStats` parity.
 * Current streak is anchored to today or yesterday across ALL years.
 */
export function computeYearlyHeatmapStats(
  reviewHistory: readonly ReviewHistoryEntity[],
  totalCardsInCollection: number,
  selectedYear: number,
  nowMs = Date.now(),
): YearlyHeatmapStats {
  const counts = buildDailyReviewCounts(reviewHistory);
  const yearPrefix = `${selectedYear}-`;
  let activeDays = 0;
  let totalStudied = 0;

  for (const [key, count] of counts.entries()) {
    if (key.startsWith(yearPrefix) && count > 0) {
      activeDays++;
      totalStudied += count;
    }
  }

  let currentStreak = 0;
  const cursor = new Date(nowMs);
  cursor.setHours(0, 0, 0, 0);
  if ((counts.get(dayKeyFromDate(cursor)) ?? 0) <= 0) {
    cursor.setDate(cursor.getDate() - 1);
  }
  while ((counts.get(dayKeyFromDate(cursor)) ?? 0) > 0) {
    currentStreak++;
    cursor.setDate(cursor.getDate() - 1);
  }

  return {
    year: selectedYear,
    totalCards: totalCardsInCollection,
    activeDays,
    currentStreak,
    totalStudied,
  };
}

/**
 * Exact Android `StudyHeatmap.kt` full-year Monday–Sunday grid builder.
 */
export function buildYearlyHeatmapGrid(
  reviewHistory: readonly ReviewHistoryEntity[],
  selectedYear: number,
  nowMs = Date.now(),
): YearlyHeatmapGrid {
  const counts = buildDailyReviewCounts(reviewHistory);
  const today = new Date(nowMs);
  today.setHours(0, 0, 0, 0);
  const todayMs = today.getTime();
  const currentYear = today.getFullYear();

  const yearSet = new Set<number>([currentYear, selectedYear]);
  for (const key of counts.keys()) {
    const y = Number(key.slice(0, 4));
    if (!Number.isNaN(y) && y >= 2000 && y <= 2100) yearSet.add(y);
  }
  const availableYears = [...yearSet].sort((a, b) => a - b);

  // Start at Monday on or before Jan 1 of selectedYear
  const jan1 = new Date(selectedYear, 0, 1);
  jan1.setHours(0, 0, 0, 0);
  const jan1Day = jan1.getDay(); // 0=Sun..6=Sat
  const offsetToMonday = jan1Day === 0 ? -6 : 1 - jan1Day;
  const gridStart = new Date(selectedYear, 0, 1 + offsetToMonday);
  gridStart.setHours(0, 0, 0, 0);

  // End at Sunday on or after Dec 31 of selectedYear
  const dec31 = new Date(selectedYear, 11, 31);
  dec31.setHours(0, 0, 0, 0);
  const dec31Day = dec31.getDay(); // 0=Sun..6=Sat
  const offsetToSunday = dec31Day === 0 ? 0 : 7 - dec31Day;
  const gridEnd = new Date(selectedYear, 11, 31 + offsetToSunday);
  gridEnd.setHours(0, 0, 0, 0);

  const weeks: YearlyHeatmapCell[][] = [];
  const monthLabels: YearlyHeatmapMonthLabel[] = [];
  let lastLabeledMonth = -1;

  const cursor = new Date(gridStart.getTime());
  while (cursor.getTime() <= gridEnd.getTime()) {
    const weekIndex = weeks.length;
    const week: YearlyHeatmapCell[] = [];

    for (let dow = 0; dow < 7; dow++) {
      const y = cursor.getFullYear();
      const m = cursor.getMonth();
      const day = cursor.getDate();
      const ms = cursor.getTime();
      const dateKey = dayKeyFromDate(cursor);
      const count = counts.get(dateKey) ?? 0;

      let level: YearlyHeatmapLevel;
      if (y !== selectedYear) {
        level = -2;
      } else if (ms > todayMs) {
        level = -1;
      } else {
        level = resolveHeatmapIntensityLevel(count);
      }

      if (y === selectedYear && day === 1 && m !== lastLabeledMonth) {
        monthLabels.push({ weekIndex, label: MONTH_SHORT_NAMES[m] });
        lastLabeledMonth = m;
      } else if (weekIndex === 0 && y === selectedYear && m === 0 && lastLabeledMonth === -1) {
        monthLabels.push({ weekIndex, label: MONTH_SHORT_NAMES[0] });
        lastLabeledMonth = 0;
      }

      week.push({ dateKey, year: y, month: m, day, timestamp: ms, count, level });
      cursor.setDate(cursor.getDate() + 1);
    }
    weeks.push(week);
  }

  return {
    year: selectedYear,
    weeks,
    monthLabels,
    availableYears,
  };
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
  const counts = buildDailyReviewCounts(collection.reviewHistory);
  const today = new Date(nowMs);
  today.setHours(0, 0, 0, 0);
  const out: HeatmapDay[] = [];
  for (let i = days - 1; i >= 0; i--) {
    const dt = new Date(today.getTime() - i * 86_400_000);
    const key = dayKeyFromMs(dt.getTime());
    const count = counts.get(key) ?? 0;
    const level = resolveHeatmapIntensityLevel(count);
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

export function buildAgainCountsByCard(
  reviewHistory: readonly ReviewHistoryEntity[],
): Map<string, number> {
  const map = new Map<string, number>();
  for (const h of reviewHistory) {
    if (h.deletedAt != null) continue;
    if (h.rating === 'AGAIN') {
      map.set(h.cardId, (map.get(h.cardId) ?? 0) + 1);
    }
  }
  return map;
}

/**
 * Exact Android `AnalyticsEngine.classifyCardBucket` mastery formula:
 * - Unstudied: reviewCount === 0 && cramReviewCount === 0
 * - Learned: reviewCount > 0 && status === 'REVIEW' && (stability >= 3 || intervalDays >= 3) && againCount < 2
 * - Difficult: againCount >= 2 || (lapses >= 2 && difficulty >= 5.5) || cramDifficulty === 'DIFFICULT'
 * - Needs Review: everything else that has been attempted
 */
export function classifyCardBucket(
  card: CardEntity,
  againCountsByCard: ReadonlyMap<string, number>,
): MasteryBucket {
  const attempted = card.reviewCount > 0 || card.cramReviewCount > 0;
  if (!attempted) return 'UNSTUDIED';
  const againCount = againCountsByCard.get(card.id) ?? 0;

  if (
    card.reviewCount > 0 &&
    card.status === 'REVIEW' &&
    (card.stability >= 3 || card.intervalDays >= 3) &&
    againCount < 2
  ) {
    return 'LEARNED';
  }
  if (
    againCount >= 2 ||
    (card.lapses >= 2 && card.difficulty >= 5.5) ||
    card.cramDifficulty === 'DIFFICULT'
  ) {
    return 'DIFFICULT';
  }
  return 'NEEDS_REVIEW';
}

function summarizeCardsForProgress(
  cards: readonly CardEntity[],
  againCountsByCard: ReadonlyMap<string, number>,
) {
  const totalCards = cards.length;
  let studiedCards = 0;
  let learnedCards = 0;
  let difficultCards = 0;
  let needsReviewCards = 0;
  let unstudiedCards = 0;

  for (const c of cards) {
    const bucket = classifyCardBucket(c, againCountsByCard);
    if (bucket === 'UNSTUDIED') {
      unstudiedCards++;
      continue;
    }
    studiedCards++;
    if (bucket === 'LEARNED') learnedCards++;
    else if (bucket === 'DIFFICULT') difficultCards++;
    else needsReviewCards++;
  }

  const learnedPercent = totalCards > 0 ? Math.round((learnedCards / totalCards) * 100) : 0;
  const difficultPercent = totalCards > 0 ? Math.round((difficultCards / totalCards) * 100) : 0;
  const needsReviewPercent = totalCards > 0 ? Math.round((needsReviewCards / totalCards) * 100) : 0;
  // Android Categorical Learning Progress headline % matches learned mastery percentage when scheduled,
  // or falls back to studied coverage if cards were only crammed without FSRS maturity yet.
  const progressPercent = learnedPercent;

  return {
    totalCards,
    studiedCards,
    learnedCards,
    difficultCards,
    needsReviewCards,
    unstudiedCards,
    progressPercent,
    learnedPercent,
    difficultPercent,
    needsReviewPercent,
  };
}

export function buildCollectionLearningOverview(
  collection: RushCollection,
): CollectionLearningOverview {
  const activeCards = collection.cards.filter((c) => !c.deletedAt);
  const againCounts = buildAgainCountsByCard(collection.reviewHistory);
  const summary = summarizeCardsForProgress(activeCards, againCounts);
  return {
    totalCards: summary.totalCards,
    studiedCards: summary.studiedCards,
    learnedCards: summary.learnedCards,
    difficultCards: summary.difficultCards,
    needsReviewCards: summary.needsReviewCards,
    unstudiedCards: summary.unstudiedCards,
    learnedPercent: summary.learnedPercent,
    difficultPercent: summary.difficultPercent,
    needsReviewPercent: summary.needsReviewPercent,
  };
}

export function deckBelongsToCategory(deck: DeckEntity, catId: string): boolean {
  return (
    deck.categoryId === catId ||
    deck.programCategoryId === catId ||
    deck.courseCategoryId === catId ||
    deck.topicCategoryId === catId
  );
}

function resolveTopLevelDeckIds(matchingDecks: readonly DeckEntity[]): string[] {
  const idSet = new Set(matchingDecks.map((d) => d.id));
  return matchingDecks
    .filter((d) => !d.parentDeckId || !idSet.has(d.parentDeckId))
    .map((d) => d.id);
}

export function sortCategoryProgress(
  items: readonly CategoryProgressItem[],
  order: CategoryProgressSortOrder,
): CategoryProgressItem[] {
  return [...items].sort((a, b) => {
    const diff =
      order === 'HIGHEST_FIRST'
        ? b.progressPercent - a.progressPercent
        : a.progressPercent - b.progressPercent;
    if (diff !== 0) return diff;
    return a.category.name.localeCompare(b.category.name);
  });
}

export function buildCategoryProgress(collection: RushCollection): CategoryProgressItem[] {
  const activeCats = collection.categories.filter((c) => !c.deletedAt);
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);
  const activeCards = collection.cards.filter((c) => !c.deletedAt);
  const againCounts = buildAgainCountsByCard(collection.reviewHistory);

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
    const topLevelDeckIds = resolveTopLevelDeckIds(matchingDecks);
    const deckIdSet = new Set(deckIds);
    const matchingCards = activeCards.filter(
      (c) => deckIdSet.has(c.deckId) || (c.categoryId != null && childIds.has(c.categoryId)),
    );
    return {
      category: cat,
      level: effectiveCategoryLevel(cat, activeCats),
      deckIds,
      topLevelDeckIds,
      deckCount: deckIds.length,
      ...summarizeCardsForProgress(matchingCards, againCounts),
    };
  });
}

/**
 * Strictly scopes Course entities belonging to a given Program
 * (matching Android `AnalyticsEngine.resolveCourseEntitiesForProgram`).
 */
export function resolveCourseEntitiesForProgram(
  collection: RushCollection,
  programId: string,
): CategoryEntity[] {
  const activeCats = collection.categories.filter((c) => !c.deletedAt);
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);
  const courseIds = new Set<string>();

  for (const cat of activeCats) {
    if (cat.id === programId) continue;
    const lvl = effectiveCategoryLevel(cat, activeCats);
    if (lvl === 'COURSE' && cat.parentCategoryId === programId) {
      courseIds.add(cat.id);
    }
  }

  for (const deck of activeDecks) {
    if (deck.programCategoryId === programId && deck.courseCategoryId && deck.courseCategoryId !== programId) {
      courseIds.add(deck.courseCategoryId);
    }
  }

  return activeCats
    .filter((c) => courseIds.has(c.id))
    .sort((a, b) => a.sortOrder - b.sortOrder || a.name.localeCompare(b.name));
}

/**
 * Strictly Program-scoped Course progress items for the Program -> Courses Organizer dialog.
 */
export function buildProgramCourseProgressItems(
  collection: RushCollection,
  programId: string,
): CategoryProgressItem[] {
  const activeCats = collection.categories.filter((c) => !c.deletedAt);
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);
  const activeCards = collection.cards.filter((c) => !c.deletedAt);
  const againCounts = buildAgainCountsByCard(collection.reviewHistory);

  const courses = resolveCourseEntitiesForProgram(collection, programId);
  return courses.map((course) => {
    const descendantIds = new Set<string>([course.id]);
    let changed = true;
    while (changed) {
      changed = false;
      for (const c of activeCats) {
        if (c.parentCategoryId && descendantIds.has(c.parentCategoryId) && !descendantIds.has(c.id)) {
          descendantIds.add(c.id);
          changed = true;
        }
      }
    }

    const scopedDecks = activeDecks.filter((d) => {
      if (d.programCategoryId && d.programCategoryId !== programId) return false;
      return [...descendantIds].some((id) => deckBelongsToCategory(d, id));
    });
    const deckIds = scopedDecks.map((d) => d.id);
    const deckIdSet = new Set(deckIds);
    const cards = activeCards.filter((c) => deckIdSet.has(c.deckId));

    return {
      category: course,
      level: 'COURSE',
      deckIds,
      topLevelDeckIds: resolveTopLevelDeckIds(scopedDecks),
      deckCount: deckIds.length,
      ...summarizeCardsForProgress(cards, againCounts),
    };
  });
}

/**
 * Resolves decks inside a Course into Android's `Primary Deck` + `Subdecks (N)` hierarchy
 * (or flat top-level deck grid when multiple peer top-level decks exist).
 * Prevents self-nesting and duplicates.
 */
export function resolveCategoryDeckHierarchy(
  collection: RushCollection,
  categoryId: string,
  parentProgramId?: string | null,
): CategoryDeckHierarchy {
  const activeCats = collection.categories.filter((c) => !c.deletedAt);
  const activeDecks = collection.decks.filter((d) => !d.deletedAt && !d.isArchived);

  const descendantIds = new Set<string>([categoryId]);
  let changed = true;
  while (changed) {
    changed = false;
    for (const c of activeCats) {
      if (c.parentCategoryId && descendantIds.has(c.parentCategoryId) && !descendantIds.has(c.id)) {
        descendantIds.add(c.id);
        changed = true;
      }
    }
  }

  const seenDeckIds = new Set<string>();
  const allDecks: DeckEntity[] = [];
  for (const d of activeDecks) {
    if (seenDeckIds.has(d.id)) continue;
    if (parentProgramId && d.programCategoryId && d.programCategoryId !== parentProgramId) continue;
    if ([...descendantIds].some((id) => deckBelongsToCategory(d, id))) {
      seenDeckIds.add(d.id);
      allDecks.push(d);
    }
  }

  const deckIdSet = new Set(allDecks.map((d) => d.id));
  const subdecksByParentId = new Map<string, DeckEntity[]>();
  const topLevelDecks: DeckEntity[] = [];

  for (const d of allDecks) {
    if (d.parentDeckId && d.parentDeckId !== d.id && deckIdSet.has(d.parentDeckId)) {
      const list = subdecksByParentId.get(d.parentDeckId) ?? [];
      list.push(d);
      subdecksByParentId.set(d.parentDeckId, list);
    } else {
      topLevelDecks.push(d);
    }
  }

  topLevelDecks.sort((a, b) => Number(b.isMainDeck) - Number(a.isMainDeck) || a.title.localeCompare(b.title));
  for (const [k, list] of subdecksByParentId.entries()) {
    subdecksByParentId.set(
      k,
      [...list].sort((a, b) => a.sortOrder - b.sortOrder || a.title.localeCompare(b.title)),
    );
  }

  let primaryDeck: DeckEntity | null = null;
  let subdecks: DeckEntity[] = [];
  if (topLevelDecks.length === 1) {
    const candidate = topLevelDecks[0];
    const children = subdecksByParentId.get(candidate.id) ?? [];
    if (children.length > 0 || candidate.isMainDeck) {
      primaryDeck = candidate;
      subdecks = children;
    }
  }

  return {
    allDecks,
    topLevelDecks,
    primaryDeck,
    subdecks,
    subdecksByParentId,
  };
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
  const againCounts = buildAgainCountsByCard(collection.reviewHistory);

  const courseDecks = activeDecks.filter(
    (d) => d.courseCategoryId === courseId || d.categoryId === courseId,
  );
  const topics = activeCats.filter(
    (c) =>
      c.id !== courseId &&
      c.parentCategoryId === courseId &&
      (c.level === 'TOPIC' || c.level === 'GENERAL' || !c.level),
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
      topLevelDeckIds: resolveTopLevelDeckIds(linkedDecks),
      deckCount: deckIds.length,
      ...summarizeCardsForProgress(cards, againCounts),
    };
  });
}
