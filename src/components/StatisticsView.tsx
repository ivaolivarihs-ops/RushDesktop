import React, { useMemo, useState } from 'react';
import {
  ArrowDown,
  ArrowLeft,
  ArrowUp,
  ChevronDown,
  ChevronRight,
  FolderOpen,
  Layers,
  X,
} from 'lucide-react';
import type { RushCollection } from '../types/rush';
import {
  buildCategoryProgress,
  buildCollectionLearningOverview,
  buildCourseTopicProgressItems,
  buildDeckMetrics,
  buildProgramCourseProgressItems,
  buildStreakStats,
  resolveCategoryDeckHierarchy,
  sortCategoryProgress,
  type CategoryProgressItem,
  type CategoryProgressSortOrder,
} from '../utils/analyticsEngine';
import { StudyHeatmap } from './StudyHeatmap';

function SegmentedProgressBar({
  learnedPercent,
  needsReviewPercent,
  difficultPercent,
  ariaValue,
}: {
  learnedPercent: number;
  needsReviewPercent: number;
  difficultPercent: number;
  ariaValue: number;
}) {
  return (
    <div
      className="h-2 rounded-full overflow-hidden flex"
      style={{ backgroundColor: 'var(--rush-surface-3)' }}
      role="progressbar"
      aria-valuenow={ariaValue}
      aria-valuemin={0}
      aria-valuemax={100}
    >
      {learnedPercent > 0 && (
        <div
          className="h-full transition-all"
          style={{ width: `${learnedPercent}%`, backgroundColor: '#16a34a' }}
        />
      )}
      {needsReviewPercent > 0 && (
        <div
          className="h-full transition-all"
          style={{ width: `${needsReviewPercent}%`, backgroundColor: '#d97706' }}
        />
      )}
      {difficultPercent > 0 && (
        <div
          className="h-full transition-all"
          style={{ width: `${difficultPercent}%`, backgroundColor: '#dc2626' }}
        />
      )}
    </div>
  );
}

export function StatisticsView({
  collection,
  onOpenDeck,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
}) {
  // Primary tabs strictly match Android: Programs and Courses ONLY
  const [activeTier, setActiveTier] = useState<'PROGRAM' | 'COURSE'>('PROGRAM');
  const [sortOrder, setSortOrder] = useState<CategoryProgressSortOrder>('HIGHEST_FIRST');
  const [selectedProgramId, setSelectedProgramId] = useState<string | null>(null);
  const [selectedCourseId, setSelectedCourseId] = useState<string | null>(null);
  const [categoriesExpanded, setCategoriesExpanded] = useState(false);
  const [leastReviewedExpanded, setLeastReviewedExpanded] = useState(false);
  const [mostRepeatedExpanded, setMostRepeatedExpanded] = useState(false);

  const streaks = useMemo(() => buildStreakStats(collection), [collection]);
  const overview = useMemo(() => buildCollectionLearningOverview(collection), [collection]);
  const deckMetrics = useMemo(() => buildDeckMetrics(collection), [collection]);
  const categoryProgress = useMemo(() => buildCategoryProgress(collection), [collection]);

  const visibleCategories = useMemo(() => {
    const scoped = categoryProgress.filter((item) => item.level === activeTier);
    return sortCategoryProgress(scoped, sortOrder);
  }, [activeTier, categoryProgress, sortOrder]);

  const selectedProgram = useMemo(
    () =>
      selectedProgramId
        ? collection.categories.find((c) => !c.deletedAt && c.id === selectedProgramId) ?? null
        : null,
    [collection.categories, selectedProgramId],
  );

  const selectedProgramItem = useMemo(
    () =>
      selectedProgramId
        ? categoryProgress.find((i) => i.category.id === selectedProgramId) ?? null
        : null,
    [categoryProgress, selectedProgramId],
  );

  const selectedProgramCourses = useMemo(
    () =>
      selectedProgramId
        ? sortCategoryProgress(
            buildProgramCourseProgressItems(collection, selectedProgramId),
            sortOrder,
          )
        : [],
    [collection, selectedProgramId, sortOrder],
  );

  const selectedCourse = useMemo(
    () =>
      selectedCourseId
        ? collection.categories.find((c) => !c.deletedAt && c.id === selectedCourseId) ?? null
        : null,
    [collection.categories, selectedCourseId],
  );

  const selectedCourseHierarchy = useMemo(
    () =>
      selectedCourseId
        ? resolveCategoryDeckHierarchy(collection, selectedCourseId, selectedProgramId)
        : null,
    [collection, selectedCourseId, selectedProgramId],
  );

  const selectedCourseTopics = useMemo(
    () =>
      selectedCourseId
        ? sortCategoryProgress(
            buildCourseTopicProgressItems(collection, selectedCourseId),
            sortOrder,
          )
        : [],
    [collection, selectedCourseId, sortOrder],
  );

  const leastReviewed = useMemo(
    () =>
      [...deckMetrics]
        .sort((a, b) => a.coveragePercent - b.coveragePercent || a.totalActivity - b.totalActivity)
        .slice(0, 6),
    [deckMetrics],
  );

  const mostRepeated = useMemo(
    () =>
      [...deckMetrics]
        .filter((d) => d.totalActivity > 0)
        .sort((a, b) => b.totalActivity - a.totalActivity)
        .slice(0, 6),
    [deckMetrics],
  );

  const performanceDecks = useMemo(
    () =>
      deckMetrics
        .filter((d) => d.accuracyPercent !== null)
        .sort((a, b) => (a.accuracyPercent ?? 0) - (b.accuracyPercent ?? 0)),
    [deckMetrics],
  );

  const recentHistory = useMemo(
    () =>
      [...collection.reviewHistory]
        .filter((h) => h.deletedAt == null)
        .sort((a, b) => b.reviewedAt - a.reviewedAt)
        .slice(0, 25),
    [collection.reviewHistory],
  );

  const deckById = useMemo(
    () => new Map(collection.decks.map((d) => [d.id, d])),
    [collection.decks],
  );
  const cardById = useMemo(
    () => new Map(collection.cards.map((c) => [c.id, c])),
    [collection.cards],
  );
  const cardCountByDeckId = useMemo(() => {
    const map = new Map<string, number>();
    for (const c of collection.cards) {
      if (c.deletedAt != null) continue;
      map.set(c.deckId, (map.get(c.deckId) ?? 0) + 1);
    }
    return map;
  }, [collection.cards]);

  const closeAllDialogs = () => {
    setSelectedCourseId(null);
    setSelectedProgramId(null);
  };

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-6xl mx-auto space-y-6 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Statistics &amp; Progress</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Study activity, mastery breakdown, and Program / Course learning progress.
        </p>
      </div>

      {/* KPI summary strip */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3.5">
        {[
          { label: 'Current Streak', value: `${streaks.currentStreak}d`, sub: `Longest ${streaks.longestStreak}d` },
          { label: 'Reviewed Today', value: String(streaks.reviewedToday), sub: `${streaks.activeDays} active days` },
          { label: 'Total Reviews', value: String(streaks.totalReviews), sub: 'All study modes' },
          {
            label: 'Recall Accuracy',
            value: streaks.overallAccuracy !== null ? `${streaks.overallAccuracy}%` : '—',
            sub: 'Scheduled FSRS-6',
          },
        ].map((kpi) => (
          <div key={kpi.label} className="rounded-[18px] p-4 rush-card space-y-1">
            <div className="text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
              {kpi.label}
            </div>
            <div className="text-2xl font-bold tabular-nums tracking-tight">{kpi.value}</div>
            <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
              {kpi.sub}
            </div>
          </div>
        ))}
      </div>

      {/* Exact Android Yearly Study Heatmap */}
      <StudyHeatmap collection={collection} titleLabel="Study Activity" />

      {/* Collection-wide Learning Progress Overview (Android AnalyticsEngine formula) */}
      <section className="rounded-[18px] p-5 rush-card space-y-3.5">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <div>
            <h2 className="text-base font-semibold">Learning Progress</h2>
            <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
              {overview.studiedCards}/{overview.totalCards} studied · {overview.unstudiedCards} unstudied
            </p>
          </div>
          <span className="text-xl font-bold tabular-nums">{overview.learnedPercent}%</span>
        </div>
        <SegmentedProgressBar
          learnedPercent={overview.learnedPercent}
          needsReviewPercent={overview.needsReviewPercent}
          difficultPercent={overview.difficultPercent}
          ariaValue={overview.learnedPercent}
        />
        <div className="flex flex-wrap items-center gap-x-5 gap-y-1 text-xs tabular-nums">
          <span className="inline-flex items-center gap-1.5">
            <span className="w-2.5 h-2.5 rounded-[3px] bg-emerald-600" />
            <span>Learned {overview.learnedCards} ({overview.learnedPercent}%)</span>
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="w-2.5 h-2.5 rounded-[3px] bg-amber-600" />
            <span>Needs Review {overview.needsReviewCards} ({overview.needsReviewPercent}%)</span>
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="w-2.5 h-2.5 rounded-[3px] bg-red-600" />
            <span>Difficult {overview.difficultCards} ({overview.difficultPercent}%)</span>
          </span>
        </div>
      </section>

      {/* Categorical Learning Progress — Programs and Courses ONLY */}
      <section className="rounded-[18px] p-5 rush-card space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-base font-semibold">Categorical Learning Progress</h2>
              <button
                type="button"
                onClick={() =>
                  setSortOrder((prev) =>
                    prev === 'HIGHEST_FIRST' ? 'LOWEST_FIRST' : 'HIGHEST_FIRST',
                  )
                }
                title={sortOrder === 'HIGHEST_FIRST' ? 'Sorted highest first' : 'Sorted lowest first'}
                aria-label={`Sort ${sortOrder === 'HIGHEST_FIRST' ? 'lowest first' : 'highest first'}`}
                className="inline-flex items-center justify-center p-0.5 bg-transparent border-0 shadow-none hover:opacity-70 transition-opacity cursor-pointer"
                style={{ color: 'var(--rush-on-surface)' }}
              >
                {sortOrder === 'HIGHEST_FIRST' ? (
                  <ArrowDown className="w-4 h-4" />
                ) : (
                  <ArrowUp className="w-4 h-4" />
                )}
              </button>
            </div>
            <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
              {activeTier === 'PROGRAM'
                ? 'Open a Program to view its associated Courses.'
                : 'Open a Course to view its decks, subdecks, and topics.'}
            </p>
          </div>

          {/* Primary tabs: Programs & Courses ONLY */}
          <div
            className="inline-flex items-center gap-1 p-1 rounded-xl"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
            role="tablist"
            aria-label="Categorical learning progress tier"
          >
            {(
              [
                { id: 'PROGRAM', label: 'Programs' },
                { id: 'COURSE', label: 'Courses' },
              ] as const
            ).map((tab) => (
              <button
                key={tab.id}
                type="button"
                role="tab"
                aria-selected={activeTier === tab.id}
                onClick={() => setActiveTier(tab.id)}
                className="px-3.5 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap transition-colors"
                style={{
                  backgroundColor: activeTier === tab.id ? 'var(--rush-primary)' : 'transparent',
                  color: activeTier === tab.id ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
                }}
              >
                {tab.label}
              </button>
            ))}
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
          <span className="inline-flex items-center gap-1.5">
            <span className="w-2.5 h-2.5 rounded-[3px] bg-emerald-600" /> Learned
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="w-2.5 h-2.5 rounded-[3px] bg-amber-600" /> Needs Review
          </span>
          <span className="inline-flex items-center gap-1.5">
            <span className="w-2.5 h-2.5 rounded-[3px] bg-red-600" /> Difficult
          </span>
        </div>

        {visibleCategories.length === 0 ? (
          <p className="text-sm py-8 text-center" style={{ color: 'var(--rush-on-muted)' }}>
            No {activeTier === 'PROGRAM' ? 'Programs' : 'Courses'} yet. Organize decks from the Categories view.
          </p>
        ) : (
          <div className="space-y-3">
            <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
              {(categoriesExpanded ? visibleCategories : visibleCategories.slice(0, 1)).map((item) => {
                const subtitle =
                  activeTier === 'PROGRAM'
                    ? `${buildProgramCourseProgressItems(collection, item.category.id).length} course(s) · ${item.deckCount} deck${item.deckCount === 1 ? '' : 's'}`
                    : `${item.deckCount} deck${item.deckCount === 1 ? '' : 's'}`;
                return (
                  <button
                    key={item.category.id}
                    type="button"
                    onClick={() => {
                      if (activeTier === 'PROGRAM') {
                        setSelectedProgramId(item.category.id);
                        setSelectedCourseId(null);
                      } else {
                        setSelectedProgramId(null);
                        setSelectedCourseId(item.category.id);
                      }
                    }}
                    className="text-left p-4 rounded-2xl border space-y-2.5 transition-transform hover:-translate-y-[1px]"
                    style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0">
                        <div className="text-sm font-semibold truncate">{item.category.name}</div>
                        <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                          {subtitle}
                        </div>
                      </div>
                      <div className="flex items-center gap-1 shrink-0">
                        <span className="text-sm font-bold tabular-nums">{item.progressPercent}%</span>
                        <ChevronRight className="w-3.5 h-3.5 opacity-60" />
                      </div>
                    </div>
                    <SegmentedProgressBar
                      learnedPercent={item.learnedPercent}
                      needsReviewPercent={item.needsReviewPercent}
                      difficultPercent={item.difficultPercent}
                      ariaValue={item.progressPercent}
                    />
                    <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {item.learnedCards}/{item.totalCards} learned · {item.needsReviewCards} review · {item.difficultCards} difficult
                    </div>
                  </button>
                );
              })}
            </div>
            {visibleCategories.length > 1 && (
              <button
                type="button"
                onClick={() => setCategoriesExpanded((prev) => !prev)}
                aria-expanded={categoriesExpanded}
                className="w-full py-2 rounded-xl border text-xs font-semibold inline-flex items-center justify-center gap-1.5 hover:opacity-85 transition-opacity"
                style={{
                  borderColor: 'var(--rush-border)',
                  backgroundColor: 'var(--rush-surface-2)',
                  color: 'var(--rush-on-muted)',
                }}
              >
                <span>
                  {categoriesExpanded
                    ? 'Show less'
                    : `Show all ${visibleCategories.length} ${activeTier === 'PROGRAM' ? 'Programs' : 'Courses'}`}
                </span>
                <ChevronDown
                  className={`w-4 h-4 transition-transform duration-200 ${categoriesExpanded ? 'rotate-180' : ''}`}
                />
              </button>
            )}
          </div>
        )}
      </section>

      {/* Coverage & Frequency Battery-Health Grids */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 items-start">
        <section className="rounded-[18px] p-5 rush-card space-y-3">
          <div className="flex items-start justify-between gap-2">
            <div>
              <h2 className="text-base font-semibold">Least Reviewed Decks</h2>
              <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                Ordered by study coverage so unstudied decks surface first.
              </p>
            </div>
            {leastReviewed.length > 1 && (
              <button
                type="button"
                onClick={() => setLeastReviewedExpanded((prev) => !prev)}
                aria-expanded={leastReviewedExpanded}
                aria-label={leastReviewedExpanded ? 'Collapse least reviewed decks' : 'Expand least reviewed decks'}
                className="p-1 rounded-lg hover:opacity-75 transition-opacity shrink-0"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                <ChevronDown
                  className={`w-4 h-4 transition-transform duration-200 ${leastReviewedExpanded ? 'rotate-180' : ''}`}
                />
              </button>
            )}
          </div>
          {leastReviewed.length === 0 ? (
            <p className="text-xs py-6 text-center" style={{ color: 'var(--rush-on-muted)' }}>
              No active decks yet.
            </p>
          ) : (
            <div className="space-y-2.5">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                {(leastReviewedExpanded ? leastReviewed : leastReviewed.slice(0, 1)).map((m) => (
                  <button
                    key={m.deck.id}
                    type="button"
                    onClick={() => onOpenDeck(m.deck.id)}
                    className={`text-left p-3.5 rounded-xl border space-y-2 hover:opacity-90 ${
                      !leastReviewedExpanded ? 'sm:col-span-2' : ''
                    }`}
                    style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <div className="flex items-baseline justify-between gap-2">
                      <span className="text-xs font-semibold truncate">{m.deck.title}</span>
                      <span className="text-xs font-bold tabular-nums">{m.coveragePercent}%</span>
                    </div>
                    <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface-3)' }}>
                      <div
                        className="h-full rounded-full"
                        style={{
                          width: `${m.coveragePercent}%`,
                          backgroundColor: m.coveragePercent >= 70 ? '#16a34a' : m.coveragePercent >= 30 ? '#d97706' : '#dc2626',
                        }}
                      />
                    </div>
                    <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {m.attemptedCards}/{m.totalCards} cards attempted
                    </div>
                  </button>
                ))}
              </div>
              {leastReviewed.length > 1 && (
                <button
                  type="button"
                  onClick={() => setLeastReviewedExpanded((prev) => !prev)}
                  className="w-full py-1.5 rounded-xl border text-xs font-semibold inline-flex items-center justify-center gap-1 hover:opacity-85 transition-opacity"
                  style={{
                    borderColor: 'var(--rush-border)',
                    backgroundColor: 'var(--rush-surface-2)',
                    color: 'var(--rush-on-muted)',
                  }}
                >
                  <span>{leastReviewedExpanded ? 'Show less' : `Show all ${leastReviewed.length}`}</span>
                  <ChevronDown
                    className={`w-3.5 h-3.5 transition-transform duration-200 ${leastReviewedExpanded ? 'rotate-180' : ''}`}
                  />
                </button>
              )}
            </div>
          )}
        </section>

        <section className="rounded-[18px] p-5 rush-card space-y-3">
          <div className="flex items-start justify-between gap-2">
            <div>
              <h2 className="text-base font-semibold">Most Repeated Decks</h2>
              <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                Normalized study frequency across Recall and Cram sessions.
              </p>
            </div>
            {mostRepeated.length > 1 && (
              <button
                type="button"
                onClick={() => setMostRepeatedExpanded((prev) => !prev)}
                aria-expanded={mostRepeatedExpanded}
                aria-label={mostRepeatedExpanded ? 'Collapse most repeated decks' : 'Expand most repeated decks'}
                className="p-1 rounded-lg hover:opacity-75 transition-opacity shrink-0"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                <ChevronDown
                  className={`w-4 h-4 transition-transform duration-200 ${mostRepeatedExpanded ? 'rotate-180' : ''}`}
                />
              </button>
            )}
          </div>
          {mostRepeated.length === 0 ? (
            <p className="text-xs py-6 text-center" style={{ color: 'var(--rush-on-muted)' }}>
              Complete a review session to populate frequency rankings.
            </p>
          ) : (
            <div className="space-y-2.5">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                {(mostRepeatedExpanded ? mostRepeated : mostRepeated.slice(0, 1)).map((m) => (
                  <button
                    key={m.deck.id}
                    type="button"
                    onClick={() => onOpenDeck(m.deck.id)}
                    className={`text-left p-3.5 rounded-xl border space-y-2 hover:opacity-90 ${
                      !mostRepeatedExpanded ? 'sm:col-span-2' : ''
                    }`}
                    style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <div className="flex items-baseline justify-between gap-2">
                      <span className="text-xs font-semibold truncate">{m.deck.title}</span>
                      <span className="text-xs font-bold tabular-nums">{m.totalActivity}</span>
                    </div>
                    <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface-3)' }}>
                      <div
                        className="h-full rounded-full"
                        style={{ width: `${m.activityPercent}%`, backgroundColor: 'var(--rush-primary)' }}
                      />
                    </div>
                    <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {m.recallAttempts} Recall · {m.totalActivity - m.recallAttempts} Cram
                    </div>
                  </button>
                ))}
              </div>
              {mostRepeated.length > 1 && (
                <button
                  type="button"
                  onClick={() => setMostRepeatedExpanded((prev) => !prev)}
                  className="w-full py-1.5 rounded-xl border text-xs font-semibold inline-flex items-center justify-center gap-1 hover:opacity-85 transition-opacity"
                  style={{
                    borderColor: 'var(--rush-border)',
                    backgroundColor: 'var(--rush-surface-2)',
                    color: 'var(--rush-on-muted)',
                  }}
                >
                  <span>{mostRepeatedExpanded ? 'Show less' : `Show all ${mostRepeated.length}`}</span>
                  <ChevronDown
                    className={`w-3.5 h-3.5 transition-transform duration-200 ${mostRepeatedExpanded ? 'rotate-180' : ''}`}
                  />
                </button>
              )}
            </div>
          )}
        </section>
      </div>

      {/* Accuracy Ranking (min 3 Recall reviews) */}
      {performanceDecks.length > 0 && (
        <section className="rounded-[18px] p-5 rush-card space-y-3">
          <h2 className="text-base font-semibold">Recommended to Review (Accuracy)</h2>
          <div className="divide-y" style={{ borderColor: 'var(--rush-border)' }}>
            {performanceDecks.map((m) => (
              <button
                key={m.deck.id}
                type="button"
                onClick={() => onOpenDeck(m.deck.id)}
                className="w-full py-2.5 flex items-center justify-between gap-4 text-left hover:opacity-80"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <div className="min-w-0">
                  <div className="text-sm font-medium truncate">{m.deck.title}</div>
                  <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                    {m.categoryLabel} · {m.recallAttempts} reviews
                  </div>
                </div>
                <span
                  className="text-sm font-bold tabular-nums shrink-0"
                  style={{
                    color:
                      (m.accuracyPercent ?? 0) >= 80
                        ? '#16a34a'
                        : (m.accuracyPercent ?? 0) >= 60
                          ? '#d97706'
                          : '#dc2626',
                  }}
                >
                  {m.accuracyPercent}%
                </span>
              </button>
            ))}
          </div>
        </section>
      )}

      {/* Review History Table */}
      <section className="rounded-[18px] p-5 rush-card space-y-3 overflow-x-auto">
        <h2 className="text-base font-semibold">Recent Review History</h2>
        {recentHistory.length === 0 ? (
          <p className="text-xs py-6 text-center" style={{ color: 'var(--rush-on-muted)' }}>
            No recorded reviews yet. Start a Recall or Cram session to track progress.
          </p>
        ) : (
          <table className="w-full text-xs min-w-[600px]">
            <thead>
              <tr className="text-left border-b" style={{ borderColor: 'var(--rush-border)', color: 'var(--rush-on-muted)' }}>
                <th className="py-2 pr-3 font-medium">Time</th>
                <th className="py-2 pr-3 font-medium">Deck</th>
                <th className="py-2 pr-3 font-medium">Card</th>
                <th className="py-2 pr-3 font-medium">Mode</th>
                <th className="py-2 pr-3 font-medium">Rating</th>
                <th className="py-2 font-medium text-right">Interval</th>
              </tr>
            </thead>
            <tbody className="divide-y" style={{ borderColor: 'var(--rush-border)' }}>
              {recentHistory.map((h) => {
                const deck = deckById.get(h.deckId);
                const card = cardById.get(h.cardId);
                return (
                  <tr key={h.id}>
                    <td className="py-2.5 pr-3 tabular-nums whitespace-nowrap" style={{ color: 'var(--rush-on-muted)' }}>
                      {new Date(h.reviewedAt).toLocaleString()}
                    </td>
                    <td className="py-2.5 pr-3 font-medium truncate max-w-[140px]">{deck?.title ?? 'Deleted deck'}</td>
                    <td className="py-2.5 pr-3 truncate max-w-[220px]">{card?.front ?? '(Removed card)'}</td>
                    <td className="py-2.5 pr-3 whitespace-nowrap" style={{ color: 'var(--rush-on-muted)' }}>
                      {h.reviewType ?? 'SCHEDULED'}
                    </td>
                    <td className="py-2.5 pr-3 font-semibold whitespace-nowrap">{h.rating}</td>
                    <td className="py-2.5 text-right tabular-nums whitespace-nowrap">
                      {h.newIntervalDays >= 1 ? `${Math.round(h.newIntervalDays)}d` : `${Math.max(1, Math.round(h.newIntervalDays * 1440))}m`}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </section>

      {/* Program -> Courses Organizer Dialog (matching Android ProgramCoursesOrganizerDialog) */}
      {selectedProgram && !selectedCourse && (
        <div
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={closeAllDialogs}
        >
          <div
            className="w-full max-w-2xl rounded-3xl p-6 rush-card space-y-4 max-h-[85vh] overflow-y-auto"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div className="min-w-0">
                <div className="text-[11px] font-semibold uppercase tracking-wider" style={{ color: 'var(--rush-on-muted)' }}>
                  Program
                </div>
                <h3 className="text-lg font-bold truncate">{selectedProgram.name}</h3>
                {selectedProgramItem && (
                  <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                    {selectedProgramCourses.length} course{selectedProgramCourses.length === 1 ? '' : 's'} · {selectedProgramItem.learnedCards}/{selectedProgramItem.totalCards} cards learned ({selectedProgramItem.progressPercent}%)
                  </p>
                )}
              </div>
              <button
                type="button"
                onClick={closeAllDialogs}
                aria-label="Close program organizer"
                className="p-2 rounded-xl hover:opacity-75"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {selectedProgramCourses.length === 0 ? (
              <div className="py-10 text-center space-y-2" style={{ color: 'var(--rush-on-muted)' }}>
                <FolderOpen className="w-8 h-8 mx-auto opacity-60" />
                <p className="text-sm">No Courses assigned under this Program yet.</p>
              </div>
            ) : (
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                {selectedProgramCourses.map((course: CategoryProgressItem) => (
                  <button
                    key={course.category.id}
                    type="button"
                    onClick={() => setSelectedCourseId(course.category.id)}
                    className="text-left p-4 rounded-2xl border space-y-2 hover:opacity-90"
                    style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <span className="text-sm font-semibold truncate">{course.category.name}</span>
                      <span className="text-xs font-bold tabular-nums shrink-0">{course.progressPercent}%</span>
                    </div>
                    <SegmentedProgressBar
                      learnedPercent={course.learnedPercent}
                      needsReviewPercent={course.needsReviewPercent}
                      difficultPercent={course.difficultPercent}
                      ariaValue={course.progressPercent}
                    />
                    <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {course.deckCount} deck{course.deckCount === 1 ? '' : 's'} · {course.learnedCards}/{course.totalCards} learned
                    </div>
                  </button>
                ))}
              </div>
            )}

            <div className="flex justify-end pt-1">
              <button
                type="button"
                onClick={closeAllDialogs}
                className="px-4 py-2 rounded-xl text-xs font-semibold"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Close
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Course -> Decks / Subdecks / Topics Organizer Dialog (matching Android CourseDecksOrganizerDialog) */}
      {selectedCourse && selectedCourseHierarchy && (
        <div
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={closeAllDialogs}
        >
          <div
            className="w-full max-w-2xl rounded-3xl p-6 rush-card space-y-5 max-h-[85vh] overflow-y-auto"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div className="flex items-start gap-2.5 min-w-0">
                {selectedProgram && (
                  <button
                    type="button"
                    onClick={() => setSelectedCourseId(null)}
                    aria-label={`Back to ${selectedProgram.name}`}
                    className="p-1.5 rounded-xl hover:opacity-75 mt-0.5 shrink-0"
                    style={{ backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <ArrowLeft className="w-4 h-4" />
                  </button>
                )}
                <div className="min-w-0">
                  <div className="text-[11px] font-semibold uppercase tracking-wider truncate" style={{ color: 'var(--rush-on-muted)' }}>
                    {selectedProgram ? `${selectedProgram.name} · Course` : 'Course'}
                  </div>
                  <h3 className="text-lg font-bold truncate">{selectedCourse.name}</h3>
                  <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                    {selectedCourseHierarchy.allDecks.length} deck{selectedCourseHierarchy.allDecks.length === 1 ? '' : 's'}
                    {selectedCourseTopics.length > 0
                      ? ` · ${selectedCourseTopics.length} topic${selectedCourseTopics.length === 1 ? '' : 's'}`
                      : ''}
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={closeAllDialogs}
                aria-label="Close course organizer"
                className="p-2 rounded-xl hover:opacity-75"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {/* Decks hierarchy (Primary Deck + Subdecks when applicable, else 2-col top-level grid) */}
            {selectedCourseHierarchy.allDecks.length === 0 && selectedCourseTopics.length === 0 ? (
              <div className="py-10 text-center space-y-2" style={{ color: 'var(--rush-on-muted)' }}>
                <FolderOpen className="w-8 h-8 mx-auto opacity-60" />
                <p className="text-sm">No decks or topics assigned under this Course yet.</p>
              </div>
            ) : (
              <div className="space-y-5">
                {selectedCourseHierarchy.primaryDeck ? (
                  <div className="space-y-3">
                    <div className="text-xs font-semibold" style={{ color: 'var(--rush-on-muted)' }}>
                      Primary Deck
                    </div>
                    <button
                      type="button"
                      onClick={() => {
                        const id = selectedCourseHierarchy.primaryDeck!.id;
                        closeAllDialogs();
                        onOpenDeck(id);
                      }}
                      className="w-full text-left p-4 rounded-2xl border flex items-center justify-between gap-3 hover:opacity-90"
                      style={{
                        borderColor: 'var(--rush-primary)',
                        backgroundColor: 'var(--rush-primary-container)',
                        color: 'var(--rush-on-primary-container)',
                      }}
                    >
                      <div className="flex items-center gap-3 min-w-0">
                        <Layers className="w-5 h-5 shrink-0" />
                        <div className="min-w-0">
                          <div className="text-sm font-bold truncate">
                            {selectedCourseHierarchy.primaryDeck.title}
                          </div>
                          <div className="text-xs opacity-80 tabular-nums">
                            {cardCountByDeckId.get(selectedCourseHierarchy.primaryDeck.id) ?? 0} cards
                          </div>
                        </div>
                      </div>
                      <ChevronRight className="w-4 h-4 shrink-0" />
                    </button>

                    {selectedCourseHierarchy.subdecks.length > 0 && (
                      <div className="space-y-2">
                        <div className="text-xs font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                          Subdecks ({selectedCourseHierarchy.subdecks.length})
                        </div>
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                          {selectedCourseHierarchy.subdecks.map((sd) => (
                            <button
                              key={sd.id}
                              type="button"
                              onClick={() => {
                                closeAllDialogs();
                                onOpenDeck(sd.id);
                              }}
                              className="text-left p-3.5 rounded-2xl border hover:opacity-90 space-y-1"
                              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                            >
                              <div className="text-sm font-semibold truncate">{sd.title}</div>
                              <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                                {cardCountByDeckId.get(sd.id) ?? 0} cards
                              </div>
                            </button>
                          ))}
                        </div>
                      </div>
                    )}
                  </div>
                ) : (
                  selectedCourseHierarchy.topLevelDecks.length > 0 && (
                    <div className="space-y-2">
                      <div className="text-xs font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                        Decks ({selectedCourseHierarchy.topLevelDecks.length})
                      </div>
                      <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                        {selectedCourseHierarchy.topLevelDecks.map((d) => {
                          const childCount = selectedCourseHierarchy.subdecksByParentId.get(d.id)?.length ?? 0;
                          return (
                            <button
                              key={d.id}
                              type="button"
                              onClick={() => {
                                closeAllDialogs();
                                onOpenDeck(d.id);
                              }}
                              className="text-left p-3.5 rounded-2xl border hover:opacity-90 space-y-1"
                              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                            >
                              <div className="text-sm font-semibold truncate">{d.title}</div>
                              <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                                {cardCountByDeckId.get(d.id) ?? 0} cards
                                {childCount > 0 ? ` · ${childCount} subdeck${childCount === 1 ? '' : 's'}` : ''}
                              </div>
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )
                )}

                {/* Scoped Topics inside the opened Course only (never shown as top-level tab) */}
                {selectedCourseTopics.length > 0 && (
                  <div className="space-y-2 pt-2 border-t" style={{ borderColor: 'var(--rush-border)' }}>
                    <div className="text-xs font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      Topics ({selectedCourseTopics.length})
                    </div>
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                      {selectedCourseTopics.map((topic) => (
                        <button
                          key={topic.category.id}
                          type="button"
                          onClick={() => {
                            if (topic.deckIds.length >= 1) {
                              closeAllDialogs();
                              onOpenDeck(topic.deckIds[0]);
                            }
                          }}
                          className="text-left p-3.5 rounded-2xl border space-y-2 hover:opacity-90"
                          style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                        >
                          <div className="flex items-baseline justify-between gap-2">
                            <span className="text-sm font-semibold truncate">{topic.category.name}</span>
                            <span className="text-xs font-bold tabular-nums">{topic.progressPercent}%</span>
                          </div>
                          <SegmentedProgressBar
                            learnedPercent={topic.learnedPercent}
                            needsReviewPercent={topic.needsReviewPercent}
                            difficultPercent={topic.difficultPercent}
                            ariaValue={topic.progressPercent}
                          />
                          <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                            {topic.deckCount} deck{topic.deckCount === 1 ? '' : 's'} · {topic.learnedCards}/{topic.totalCards} learned
                          </div>
                        </button>
                      ))}
                    </div>
                  </div>
                )}
              </div>
            )}

            <div className="flex justify-end pt-1">
              <button
                type="button"
                onClick={closeAllDialogs}
                className="px-4 py-2 rounded-xl text-xs font-semibold"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
