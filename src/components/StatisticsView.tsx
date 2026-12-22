import React, { useMemo, useState } from 'react';
import { FolderOpen, X } from 'lucide-react';
import type { CategoryLevel, RushCollection } from '../types/rush';
import {
  buildCategoryProgress,
  buildCourseTopicProgressItems,
  buildDeckMetrics,
  buildStreakStats,
  buildStudyHeatmap,
  type CategoryProgressItem,
  type HeatmapDay,
} from '../utils/analyticsEngine';

export function StudyHeatmapGrid({
  days,
  compact = false,
}: {
  days: HeatmapDay[];
  compact?: boolean;
}) {
  const weeks = useMemo(() => {
    const cols: HeatmapDay[][] = [];
    for (let i = 0; i < days.length; i += 7) {
      cols.push(days.slice(i, i + 7));
    }
    return cols;
  }, [days]);

  const cellOpacity = (level: HeatmapDay['level']) => {
    if (level === 0) return 0.1;
    if (level === 1) return 0.3;
    if (level === 2) return 0.52;
    if (level === 3) return 0.76;
    return 1.0;
  };

  return (
    <div className="space-y-2.5 overflow-x-auto">
      <div className="inline-flex gap-1.5" role="img" aria-label="12-week study activity heatmap">
        {weeks.map((week, wi) => (
          <div key={wi} className="flex flex-col gap-1.5">
            {week.map((day) => (
              <div
                key={day.dateKey}
                title={`${day.dateKey}: ${day.count} review${day.count === 1 ? '' : 's'}`}
                className={compact ? 'w-3 h-3 rounded-[4px]' : 'w-3.5 h-3.5 sm:w-4 sm:h-4 rounded-[4px]'}
                style={{
                  backgroundColor: 'var(--rush-primary)',
                  opacity: cellOpacity(day.level),
                }}
              />
            ))}
          </div>
        ))}
      </div>
      <div className="flex items-center gap-2 text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
        <span>Less</span>
        {([0, 1, 2, 3, 4] as const).map((lvl) => (
          <span
            key={lvl}
            className="w-2.5 h-2.5 rounded-[3px] inline-block"
            style={{ backgroundColor: 'var(--rush-primary)', opacity: cellOpacity(lvl) }}
          />
        ))}
        <span>More</span>
      </div>
    </div>
  );
}

function SegmentedProgressBar({ item }: { item: CategoryProgressItem }) {
  const total = Math.max(1, item.totalCards);
  const learnedPct = (item.learnedCards / total) * 100;
  const reviewPct = (item.needsReviewCards / total) * 100;
  const diffPct = (item.difficultCards / total) * 100;

  return (
    <div
      className="h-2 rounded-full overflow-hidden flex"
      style={{ backgroundColor: 'var(--rush-surface-3)' }}
      role="progressbar"
      aria-valuenow={item.progressPercent}
      aria-valuemin={0}
      aria-valuemax={100}
    >
      {learnedPct > 0 && <div className="h-full" style={{ width: `${learnedPct}%`, backgroundColor: '#16a34a' }} />}
      {reviewPct > 0 && <div className="h-full" style={{ width: `${reviewPct}%`, backgroundColor: '#d97706' }} />}
      {diffPct > 0 && <div className="h-full" style={{ width: `${diffPct}%`, backgroundColor: '#dc2626' }} />}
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
  const [catFilter, setCatFilter] = useState<'ALL' | CategoryLevel>('ALL');
  const [selectedCourseId, setSelectedCourseId] = useState<string | null>(null);

  const heatmap = useMemo(() => buildStudyHeatmap(collection, 84), [collection]);
  const streaks = useMemo(() => buildStreakStats(collection), [collection]);
  const deckMetrics = useMemo(() => buildDeckMetrics(collection), [collection]);
  const categoryProgress = useMemo(() => buildCategoryProgress(collection), [collection]);

  const filteredCategories = useMemo(() => {
    if (catFilter === 'ALL') {
      // Hide course-owned topics in default All view (matching Android LearningHistoryScreen)
      return categoryProgress.filter((item) => item.level !== 'TOPIC');
    }
    return categoryProgress.filter((item) => item.level === catFilter);
  }, [categoryProgress, catFilter]);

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

  const selectedCourse = useMemo(
    () => (selectedCourseId ? collection.categories.find((c) => c.id === selectedCourseId) ?? null : null),
    [collection.categories, selectedCourseId],
  );

  const selectedCourseTopics = useMemo(
    () => (selectedCourseId ? buildCourseTopicProgressItems(collection, selectedCourseId) : []),
    [collection, selectedCourseId],
  );

  const deckById = useMemo(() => new Map(collection.decks.map((d) => [d.id, d])), [collection.decks]);
  const cardById = useMemo(() => new Map(collection.cards.map((c) => [c.id, c])), [collection.cards]);

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-6xl mx-auto space-y-6 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Statistics &amp; Progress</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Study consistency, deck coverage, accuracy, and 3-tier categorical progress.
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
          <div key={kpi.label} className="rounded-2xl p-4 rush-card space-y-1">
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

      {/* Study Heatmap */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h2 className="text-base font-semibold">Study Activity (Last 12 Weeks)</h2>
          <span className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            {streaks.totalReviews} recorded reviews
          </span>
        </div>
        <StudyHeatmapGrid days={heatmap} />
      </section>

      {/* Categorical Learning Progress */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-base font-semibold">Categorical Learning Progress</h2>
            <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
              Select any Course to open its two-column Topic Organizer.
            </p>
          </div>
          <div
            className="inline-flex items-center gap-1 p-1 rounded-xl"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            {(
              [
                { id: 'ALL', label: 'All' },
                { id: 'PROGRAM', label: 'Programs' },
                { id: 'COURSE', label: 'Courses' },
                { id: 'TOPIC', label: 'Topics' },
              ] as const
            ).map((tab) => (
              <button
                key={tab.id}
                type="button"
                onClick={() => setCatFilter(tab.id)}
                className="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap transition-colors"
                style={{
                  backgroundColor: catFilter === tab.id ? 'var(--rush-primary)' : 'transparent',
                  color: catFilter === tab.id ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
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

        {filteredCategories.length === 0 ? (
          <p className="text-sm py-6 text-center" style={{ color: 'var(--rush-on-muted)' }}>
            No categories in this tier yet. Organize decks from the Categories view.
          </p>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {filteredCategories.map((item) => {
              const isCourse = item.level === 'COURSE';
              const topicsCount = isCourse
                ? buildCourseTopicProgressItems(collection, item.category.id).length
                : 0;
              return (
                <button
                  key={item.category.id}
                  type="button"
                  onClick={() => {
                    if (isCourse) setSelectedCourseId(item.category.id);
                    else if (item.deckIds.length === 1) onOpenDeck(item.deckIds[0]);
                  }}
                  className="text-left p-4 rounded-xl border space-y-2.5 transition-transform hover:-translate-y-[1px]"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                >
                  <div className="flex items-baseline justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-sm font-semibold truncate">{item.category.name}</div>
                      <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                        {item.level.charAt(0) + item.level.slice(1).toLowerCase()} · {item.deckCount} deck{item.deckCount === 1 ? '' : 's'}
                        {isCourse && topicsCount > 0 ? ` · View ${topicsCount} topic${topicsCount === 1 ? '' : 's'}` : ''}
                      </div>
                    </div>
                    <span className="text-sm font-bold tabular-nums">{item.progressPercent}%</span>
                  </div>
                  <SegmentedProgressBar item={item} />
                  <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                    {item.studiedCards}/{item.totalCards} studied · {item.learnedCards} learned · {item.difficultCards} difficult
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </section>

      {/* Coverage & Frequency Battery-Health Grids */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <section className="rounded-2xl p-5 rush-card space-y-3">
          <h2 className="text-base font-semibold">Least Reviewed Decks</h2>
          <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
            Ordered by study coverage so unstudied decks surface first.
          </p>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            {leastReviewed.map((m) => (
              <button
                key={m.deck.id}
                type="button"
                onClick={() => onOpenDeck(m.deck.id)}
                className="text-left p-3.5 rounded-xl border space-y-2 hover:opacity-90"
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
        </section>

        <section className="rounded-2xl p-5 rush-card space-y-3">
          <h2 className="text-base font-semibold">Most Repeated Decks</h2>
          <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
            Normalized study frequency across Recall and Cram sessions.
          </p>
          {mostRepeated.length === 0 ? (
            <p className="text-xs py-6 text-center" style={{ color: 'var(--rush-on-muted)' }}>
              Complete a review session to populate frequency rankings.
            </p>
          ) : (
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              {mostRepeated.map((m) => (
                <button
                  key={m.deck.id}
                  type="button"
                  onClick={() => onOpenDeck(m.deck.id)}
                  className="text-left p-3.5 rounded-xl border space-y-2 hover:opacity-90"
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
          )}
        </section>
      </div>

      {/* Accuracy Ranking (min 3 Recall reviews) */}
      {performanceDecks.length > 0 && (
        <section className="rounded-2xl p-5 rush-card space-y-3">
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
      <section className="rounded-2xl p-5 rush-card space-y-3 overflow-x-auto">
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

      {/* Two-Column Course Topic Organizer Modal (matching Android CourseTopicsOrganizerDialog) */}
      {selectedCourse && (
        <div
          className="fixed inset-0 z-50 bg-black/55 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={() => setSelectedCourseId(null)}
        >
          <div
            className="w-full max-w-2xl rounded-3xl p-6 rush-card space-y-4 max-h-[85vh] overflow-y-auto"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="text-lg font-bold">{selectedCourse.name}</h3>
                <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                  Topic Organizer · {selectedCourseTopics.length} topic{selectedCourseTopics.length === 1 ? '' : 's'}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setSelectedCourseId(null)}
                aria-label="Close topic organizer"
                className="p-2 rounded-xl hover:opacity-75"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            {selectedCourseTopics.length === 0 ? (
              <div className="py-10 text-center space-y-2" style={{ color: 'var(--rush-on-muted)' }}>
                <FolderOpen className="w-8 h-8 mx-auto opacity-60" />
                <p className="text-sm">No topics assigned under this course yet.</p>
              </div>
            ) : (
              <div className="grid grid-cols-2 gap-3">
                {selectedCourseTopics.map((topic) => (
                  <button
                    key={topic.category.id}
                    type="button"
                    onClick={() => {
                      if (topic.deckIds.length >= 1) {
                        setSelectedCourseId(null);
                        onOpenDeck(topic.deckIds[0]);
                      }
                    }}
                    className="text-left p-4 rounded-2xl border space-y-2 hover:opacity-90"
                    style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <div className="flex items-baseline justify-between gap-2">
                      <span className="text-sm font-semibold truncate">{topic.category.name}</span>
                      <span className="text-xs font-bold tabular-nums">{topic.progressPercent}%</span>
                    </div>
                    <SegmentedProgressBar item={topic} />
                    <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {topic.deckCount} deck{topic.deckCount === 1 ? '' : 's'} · {topic.studiedCards}/{topic.totalCards} studied
                    </div>
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
