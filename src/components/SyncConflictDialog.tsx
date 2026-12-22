import React, { useMemo, useState } from 'react';
import {
  AlertTriangle,
  ArrowLeftRight,
  Check,
  Monitor,
  Smartphone,
  X,
} from 'lucide-react';
import type {
  SyncConflictItem,
  SyncMergeResult,
  SyncResolutionChoice,
} from '../utils/syncEngine';

interface SyncConflictDialogProps {
  mergeResult: SyncMergeResult;
  onResolveAll: (choice: SyncResolutionChoice) => void;
  onResolveIndividual: (choices: Record<string, SyncResolutionChoice>) => void;
  onCancel: () => void;
}

const ENTITY_LABEL: Record<SyncConflictItem['entityType'], string> = {
  category: 'Category',
  deck: 'Deck',
  card: 'Card',
  note: 'Deck Note',
  review: 'Review Event',
};

export function SyncConflictDialog({
  mergeResult,
  onResolveAll,
  onResolveIndividual,
  onCancel,
}: SyncConflictDialogProps) {
  const { conflicts, stats } = mergeResult;
  const [reviewing, setReviewing] = useState(false);
  const [choices, setChoices] = useState<Record<string, SyncResolutionChoice>>(() =>
    Object.fromEntries(conflicts.map((c) => [c.key, 'PC'])),
  );

  const countSummary = useMemo(() => {
    const pcCount = Object.values(choices).filter((v) => v === 'PC').length;
    const androidCount = conflicts.length - pcCount;
    return { pcCount, androidCount };
  }, [choices, conflicts.length]);

  const setChoice = (key: string, val: SyncResolutionChoice) => {
    setChoices((prev) => ({ ...prev, [key]: val }));
  };

  return (
    <div
      className="fixed inset-0 z-[80] bg-black/60 backdrop-blur-xs flex items-center justify-center p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby="sync-conflict-title"
      data-testid="sync-conflict-dialog"
    >
      <div className="w-full max-w-2xl max-h-[88vh] flex flex-col rounded-2xl rush-card overflow-hidden">
        {/* Header */}
        <div
          className="p-5 border-b flex items-start justify-between gap-3"
          style={{ borderColor: 'var(--rush-border)' }}
        >
          <div className="flex items-start gap-3 min-w-0">
            <div
              className="w-10 h-10 rounded-xl flex items-center justify-center shrink-0"
              style={{ backgroundColor: 'rgba(217, 119, 6, 0.16)', color: '#f59e0b' }}
            >
              <AlertTriangle className="w-5 h-5" />
            </div>
            <div className="space-y-1 min-w-0">
              <h2 id="sync-conflict-title" className="text-lg font-bold tracking-tight">
                Synchronization Conflict Detected
              </h2>
              <p className="text-sm leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                Your Android device and Windows PC have different changes for some records. Which version would you like to keep?
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onCancel}
            aria-label="Cancel synchronization"
            className="min-h-[36px] min-w-[36px] rounded-xl flex items-center justify-center hover:opacity-80 shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Summary strip */}
        <div
          className="px-5 py-3 text-xs flex flex-wrap items-center gap-x-4 gap-y-1 border-b tabular-nums"
          style={{ backgroundColor: 'var(--rush-surface-2)', borderColor: 'var(--rush-border)', color: 'var(--rush-on-muted)' }}
        >
          <span>
            <strong style={{ color: 'var(--rush-on-surface)' }}>{conflicts.length}</strong> conflict{conflicts.length === 1 ? '' : 's'} need your decision
          </span>
          {(stats.autoMergedDecks > 0 || stats.autoMergedCards > 0 || stats.autoMergedCategories > 0 || stats.autoMergedNotes > 0) && (
            <span>
              Auto-merged safely: {stats.autoMergedDecks} deck(s), {stats.autoMergedCards} card(s), {stats.autoMergedNotes} note(s)
            </span>
          )}
          {stats.reviewsMerged > 0 && (
            <span>
              {stats.reviewsMerged} review event(s) preserved ({stats.fsrsReplayedCards} card{stats.fsrsReplayedCards === 1 ? '' : 's'} recalculated with FSRS-6)
            </span>
          )}
        </div>

        {/* Detailed diff list */}
        {reviewing && (
          <div className="flex-1 overflow-y-auto p-5 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
              <span style={{ color: 'var(--rush-on-muted)' }}>
                Selected: <strong>{countSummary.pcCount} PC</strong> · <strong>{countSummary.androidCount} Android</strong>
              </span>
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={() =>
                    setChoices(Object.fromEntries(conflicts.map((c) => [c.key, 'PC'])))
                  }
                  className="px-2.5 py-1 rounded-lg border text-xs font-medium"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  Select All PC
                </button>
                <button
                  type="button"
                  onClick={() =>
                    setChoices(Object.fromEntries(conflicts.map((c) => [c.key, 'ANDROID'])))
                  }
                  className="px-2.5 py-1 rounded-lg border text-xs font-medium"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  Select All Android
                </button>
              </div>
            </div>

            {conflicts.map((item) => {
              const selected = choices[item.key] ?? 'PC';
              return (
                <div
                  key={item.key}
                  className="rounded-2xl p-4 border space-y-3"
                  style={{ backgroundColor: 'var(--rush-surface-2)', borderColor: 'var(--rush-border)' }}
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="min-w-0 space-y-0.5">
                      <div className="text-xs font-semibold uppercase tracking-wide" style={{ color: 'var(--rush-on-muted)' }}>
                        {ENTITY_LABEL[item.entityType]}
                      </div>
                      <div className="text-sm font-bold break-words">{item.title}</div>
                      <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                        {item.summary}
                      </div>
                    </div>

                    <div className="flex gap-1.5 shrink-0">
                      <button
                        type="button"
                        onClick={() => setChoice(item.key, 'PC')}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-semibold border transition-colors"
                        style={{
                          backgroundColor: selected === 'PC' ? 'var(--rush-primary)' : 'transparent',
                          color: selected === 'PC' ? 'var(--rush-on-primary)' : 'var(--rush-on-surface)',
                          borderColor: selected === 'PC' ? 'var(--rush-primary)' : 'var(--rush-border)',
                        }}
                      >
                        <Monitor className="w-3.5 h-3.5" />
                        <span>PC</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => setChoice(item.key, 'ANDROID')}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-semibold border transition-colors"
                        style={{
                          backgroundColor: selected === 'ANDROID' ? 'var(--rush-primary)' : 'transparent',
                          color: selected === 'ANDROID' ? 'var(--rush-on-primary)' : 'var(--rush-on-surface)',
                          borderColor: selected === 'ANDROID' ? 'var(--rush-primary)' : 'var(--rush-border)',
                        }}
                      >
                        <Smartphone className="w-3.5 h-3.5" />
                        <span>Android</span>
                      </button>
                    </div>
                  </div>

                  {item.diffs.length > 0 && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-2 pt-1">
                      <div
                        className="rounded-xl p-3 border text-xs space-y-1.5"
                        style={{
                          borderColor: selected === 'PC' ? 'var(--rush-primary)' : 'var(--rush-border)',
                          backgroundColor: 'var(--rush-surface)',
                        }}
                      >
                        <div className="flex items-center justify-between font-semibold">
                          <span className="inline-flex items-center gap-1">
                            <Monitor className="w-3.5 h-3.5" /> Windows PC
                          </span>
                          <span className="font-normal opacity-60">
                            {new Date(item.pcModifiedAt).toLocaleString()}
                          </span>
                        </div>
                        {item.diffs.map((d) => (
                          <div key={d.field}>
                            <span style={{ color: 'var(--rush-on-muted)' }}>{d.label}: </span>
                            <span className="break-words">{d.pcValue}</span>
                          </div>
                        ))}
                      </div>

                      <div
                        className="rounded-xl p-3 border text-xs space-y-1.5"
                        style={{
                          borderColor: selected === 'ANDROID' ? 'var(--rush-primary)' : 'var(--rush-border)',
                          backgroundColor: 'var(--rush-surface)',
                        }}
                      >
                        <div className="flex items-center justify-between font-semibold">
                          <span className="inline-flex items-center gap-1">
                            <Smartphone className="w-3.5 h-3.5" /> Android
                          </span>
                          <span className="font-normal opacity-60">
                            {new Date(item.androidModifiedAt).toLocaleString()}
                          </span>
                        </div>
                        {item.diffs.map((d) => (
                          <div key={d.field}>
                            <span style={{ color: 'var(--rush-on-muted)' }}>{d.label}: </span>
                            <span className="break-words">{d.androidValue}</span>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}

        {/* Footer actions */}
        <div
          className="p-5 border-t flex flex-wrap items-center justify-end gap-2.5"
          style={{ borderColor: 'var(--rush-border)' }}
        >
          {!reviewing ? (
            <>
              <button
                type="button"
                onClick={() => setReviewing(true)}
                data-testid="conflict-review-differences-button"
                className="min-h-[42px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-medium border mr-auto"
                style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
              >
                <ArrowLeftRight className="w-4 h-4" />
                <span>Review Differences</span>
              </button>
              <button
                type="button"
                onClick={() => onResolveAll('ANDROID')}
                data-testid="conflict-keep-android-button"
                className="min-h-[42px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-semibold border"
                style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface)' }}
              >
                <Smartphone className="w-4 h-4" />
                <span>Keep Android Changes</span>
              </button>
              <button
                type="button"
                onClick={() => onResolveAll('PC')}
                data-testid="conflict-keep-pc-button"
                className="min-h-[42px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                <Monitor className="w-4 h-4" />
                <span>Keep PC Changes</span>
              </button>
            </>
          ) : (
            <>
              <button
                type="button"
                onClick={() => setReviewing(false)}
                className="min-h-[42px] px-4 rounded-xl text-sm font-medium mr-auto"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Back
              </button>
              <button
                type="button"
                onClick={onCancel}
                className="min-h-[42px] px-4 rounded-xl text-sm font-medium border"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => onResolveIndividual(choices)}
                data-testid="conflict-apply-individual-button"
                className="min-h-[42px] inline-flex items-center gap-2 px-5 rounded-xl text-sm font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                <Check className="w-4 h-4" />
                <span>Apply Selected Resolutions</span>
              </button>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
