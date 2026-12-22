import React, { useEffect, useMemo, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import type { RushCollection } from '../types/rush';
import {
  buildDailyReviewCounts,
  buildYearlyHeatmapGrid,
  computeYearlyHeatmapStats,
  dayKeyFromMs,
  formatHeatmapDateLabel,
  type YearlyHeatmapLevel,
} from '../utils/analyticsEngine';

const CELL_SIZE = 12;
const CELL_GAP = 3;
const COLUMN_PITCH = CELL_SIZE + CELL_GAP;
const DAY_LABELS = ['M', '', 'W', '', 'F', '', 'S'] as const;

interface StudyHeatmapProps {
  collection: RushCollection;
  /** Optional title navigation handler (used on Home screen to open Statistics). */
  onTitleClick?: () => void;
  titleLabel?: string;
}

export function StudyHeatmap({
  collection,
  onTitleClick,
  titleLabel = 'Study Activity',
}: StudyHeatmapProps) {
  const today = useMemo(() => new Date(), []);
  const currentYear = today.getFullYear();
  const todayKey = useMemo(() => dayKeyFromMs(today.getTime()), [today]);

  const [selectedYear, setSelectedYear] = useState(currentYear);
  const [selectedDateKey, setSelectedDateKey] = useState<string>(todayKey);
  const scrollRef = useRef<HTMLDivElement | null>(null);

  const isDarkGlossy = collection.settings.themeKey === 'dark_glassy_gloss';

  const activeCardsCount = useMemo(
    () => collection.cards.filter((c) => !c.deletedAt).length,
    [collection.cards],
  );

  const counts = useMemo(
    () => buildDailyReviewCounts(collection.reviewHistory),
    [collection.reviewHistory],
  );

  const grid = useMemo(
    () => buildYearlyHeatmapGrid(collection.reviewHistory, selectedYear, today.getTime()),
    [collection.reviewHistory, selectedYear, today],
  );

  const stats = useMemo(
    () =>
      computeYearlyHeatmapStats(
        collection.reviewHistory,
        activeCardsCount,
        selectedYear,
        today.getTime(),
      ),
    [collection.reviewHistory, activeCardsCount, selectedYear, today],
  );

  // Auto-scroll right for current year, left for past years (matching Android StudyHeatmap.kt)
  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    if (selectedYear === currentYear) {
      el.scrollLeft = el.scrollWidth;
    } else {
      el.scrollLeft = 0;
    }
  }, [selectedYear, currentYear, grid.weeks.length]);

  const canGoNext = selectedYear < currentYear;

  const cellStyle = (level: YearlyHeatmapLevel): React.CSSProperties => {
    if (level === -2) {
      return {
        backgroundColor: isDarkGlossy ? 'rgba(255,255,255,0.04)' : 'var(--rush-surface-3)',
        opacity: isDarkGlossy ? 1 : 0.12,
      };
    }
    if (level === -1) {
      return {
        backgroundColor: isDarkGlossy ? 'rgba(255,255,255,0.08)' : 'var(--rush-surface-3)',
        opacity: isDarkGlossy ? 1 : 0.25,
      };
    }
    if (level === 0) {
      return {
        backgroundColor: isDarkGlossy ? 'rgba(255,255,255,0.14)' : 'var(--rush-surface-3)',
        opacity: 1,
      };
    }
    const alpha =
      level === 1 ? 0.30 : level === 2 ? 0.55 : level === 3 ? 0.78 : 1.0;
    return {
      backgroundColor: 'var(--rush-primary)',
      opacity: alpha,
    };
  };

  const selectedCount = counts.get(selectedDateKey) ?? 0;
  const gridPixelWidth = grid.weeks.length * COLUMN_PITCH - CELL_GAP;

  const statTiles = [
    { label: 'Year', value: String(stats.year) },
    { label: 'Cards', value: String(stats.totalCards) },
    { label: 'Active Days', value: String(stats.activeDays) },
    { label: 'Streak', value: `${stats.currentStreak}d` },
    { label: 'Studied', value: String(stats.totalStudied) },
  ];

  return (
    <section
      className="rounded-[18px] p-4 sm:p-5 rush-card space-y-3.5"
      aria-label="Study activity heatmap"
    >
      {/* Header row with title + year switcher */}
      <div className="flex items-center justify-between gap-2">
        {onTitleClick ? (
          <button
            type="button"
            onClick={onTitleClick}
            className="inline-flex items-center gap-1 text-left font-bold text-sm sm:text-base tracking-tight hover:opacity-80"
          >
            <span>{titleLabel}</span>
            <ChevronRight className="w-4 h-4 opacity-70" />
          </button>
        ) : (
          <h2 className="text-sm sm:text-base font-bold tracking-tight">{titleLabel}</h2>
        )}

        <div className="inline-flex items-center gap-1">
          <button
            type="button"
            onClick={() => setSelectedYear((y) => y - 1)}
            aria-label="Previous year"
            className="w-7 h-7 rounded-lg flex items-center justify-center hover:opacity-80"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            <ChevronLeft className="w-4 h-4" />
          </button>
          <span className="text-xs font-semibold tabular-nums min-w-[40px] text-center">
            {selectedYear}
          </span>
          <button
            type="button"
            disabled={!canGoNext}
            onClick={() => setSelectedYear((y) => Math.min(currentYear, y + 1))}
            aria-label="Next year"
            className="w-7 h-7 rounded-lg flex items-center justify-center hover:opacity-80 disabled:opacity-30"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            <ChevronRight className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* 5 Android stat tiles: Year, Cards, Active Days, Streak, Studied */}
      <div className="grid grid-cols-5 gap-1.5 sm:gap-2">
        {statTiles.map((tile) => (
          <div
            key={tile.label}
            className="rounded-xl px-2 py-2 text-center border"
            style={{
              backgroundColor: isDarkGlossy ? 'rgba(255,255,255,0.04)' : 'var(--rush-surface-2)',
              borderColor: 'var(--rush-border)',
            }}
          >
            <div className="text-xs sm:text-sm font-bold tabular-nums leading-tight">
              {tile.value}
            </div>
            <div
              className="text-[10px] leading-tight truncate mt-0.5"
              style={{ color: 'var(--rush-on-muted)' }}
            >
              {tile.label}
            </div>
          </div>
        ))}
      </div>

      {/* Scrollable full-year Monday–Sunday heatmap */}
      <div className="flex items-start gap-2">
        {/* Left day labels aligned with the 7 cell rows */}
        <div
          className="flex flex-col shrink-0 pt-[18px] select-none"
          style={{ gap: `${CELL_GAP}px`, color: 'var(--rush-on-muted)' }}
          aria-hidden="true"
        >
          {DAY_LABELS.map((lbl, idx) => (
            <span
              key={idx}
              className="text-[9px] font-medium leading-none flex items-center justify-end w-3"
              style={{ height: `${CELL_SIZE}px` }}
            >
              {lbl}
            </span>
          ))}
        </div>

        <div ref={scrollRef} className="flex-1 min-w-0 overflow-x-auto pb-1">
          <div className="relative" style={{ width: `${gridPixelWidth}px` }}>
            {/* Month labels row */}
            <div className="relative h-[15px] mb-[3px]" aria-hidden="true">
              {grid.monthLabels.map((ml) => (
                <span
                  key={`${ml.label}-${ml.weekIndex}`}
                  className="absolute top-0 text-[9px] font-medium whitespace-nowrap"
                  style={{
                    left: `${ml.weekIndex * COLUMN_PITCH}px`,
                    color: 'var(--rush-on-muted)',
                  }}
                >
                  {ml.label}
                </span>
              ))}
            </div>

            {/* Week columns */}
            <div
              className="flex"
              style={{ gap: `${CELL_GAP}px` }}
              role="img"
              aria-label={`Yearly study activity heatmap for ${selectedYear}`}
            >
              {grid.weeks.map((week, wi) => (
                <div
                  key={wi}
                  className="flex flex-col shrink-0"
                  style={{ gap: `${CELL_GAP}px` }}
                >
                  {week.map((cell) => {
                    const isOutOrFuture = cell.level < 0;
                    const isSelected = !isOutOrFuture && cell.dateKey === selectedDateKey;
                    const base = cellStyle(cell.level);
                    return (
                      <button
                        key={cell.dateKey}
                        type="button"
                        disabled={isOutOrFuture}
                        onClick={() => setSelectedDateKey(cell.dateKey)}
                        title={
                          isOutOrFuture
                            ? cell.dateKey
                            : `${formatHeatmapDateLabel(cell.dateKey)}: ${cell.count} card${cell.count === 1 ? '' : 's'} studied`
                        }
                        aria-label={
                          isOutOrFuture
                            ? undefined
                            : `${formatHeatmapDateLabel(cell.dateKey)}: ${cell.count} card${cell.count === 1 ? '' : 's'} studied`
                        }
                        className="rounded-[3px] shrink-0 transition-transform disabled:cursor-default focus:outline-none"
                        style={{
                          width: `${CELL_SIZE}px`,
                          height: `${CELL_SIZE}px`,
                          ...base,
                          boxShadow: isSelected
                            ? `inset 0 0 0 1.5px var(--rush-on-surface)`
                            : undefined,
                        }}
                      />
                    );
                  })}
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>

      {/* Footer readout + Less / More legend */}
      <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] pt-0.5">
        <span className="tabular-nums font-medium" style={{ color: 'var(--rush-on-muted)' }}>
          {formatHeatmapDateLabel(selectedDateKey)}:{' '}
          <strong style={{ color: 'var(--rush-on-surface)' }}>
            {selectedCount} card{selectedCount === 1 ? '' : 's'} studied
          </strong>
        </span>

        <div className="inline-flex items-center gap-1" style={{ color: 'var(--rush-on-muted)' }}>
          <span className="mr-0.5">Less</span>
          {([0, 1, 2, 3, 4] as const).map((lvl) => (
            <span
              key={lvl}
              className="rounded-[3px] inline-block"
              style={{
                width: '10px',
                height: '10px',
                ...cellStyle(lvl),
              }}
            />
          ))}
          <span className="ml-0.5">More</span>
        </div>
      </div>
    </section>
  );
}
