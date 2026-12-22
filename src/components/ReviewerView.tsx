import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  Clock,
  RotateCcw,
  Star,
  Volume2,
  VolumeX,
  X,
  XCircle,
} from 'lucide-react';
import type {
  CardEntity,
  CramDifficulty,
  DeckEntity,
  FsrsParameterSetEntity,
  ReviewRating,
  StudyCardFilter,
} from '../types/rush';
import {
  DEFAULT_SCHEDULING_SETTINGS,
  getActiveFsrsParameterSet,
  previewAllFsrs6,
  type SchedulingSettings,
} from '../utils/fsrsScheduler';
import { parseClozeSegments, resolveEffectiveCardType, resolveMcqMetadata } from '../utils/noteCodec';
import {
  clampTimerSeconds,
  formatClockMMSS,
  formatTimerLabel,
  playTimerPopSound,
  preloadTimerPopSound,
  TIMER_BOUNDS,
  type StudyTimerPreferences,
} from '../utils/studyTimer';

type CramOutcome = 'RIGHT' | 'WRONG' | 'SKIPPED' | 'UNANSWERED';

interface CardAttemptSnapshot {
  revealed: boolean;
  selectedChoice: string | null;
  selectedChoices?: string[];
  cramOutcome: CramOutcome | null;
  cramDifficulty: CramDifficulty | null;
  recallRating: ReviewRating | null;
  timerExpired: boolean;
  remainingSec: number;
  recordedWrite: boolean;
}

interface ReviewerViewProps {
  deck: DeckEntity;
  cards: CardEntity[];
  mode: 'RECALL' | 'CRAM';
  filter: StudyCardFilter;
  cramFilter?: CramDifficulty | 'ALL';
  fsrsParameterSets?: FsrsParameterSetEntity[];
  schedulingSettings?: SchedulingSettings;
  timerPrefs?: StudyTimerPreferences;
  onToggleTimer?: (kind: StudyCardFilter, enabled: boolean) => void;
  onSelectTimerDuration?: (kind: StudyCardFilter, seconds: number) => void;
  onRestoreTimerDefault?: (kind: StudyCardFilter) => void;
  onRateCard: (cardId: string, rating: ReviewRating) => void;
  onTagCramDifficulty: (cardId: string, difficulty: CramDifficulty) => void;
  onToggleFavoriteCard?: (cardId: string) => void;
  onExit: () => void;
}

const DEFAULT_TIMER_PREFS: StudyTimerPreferences = {
  flashcard: {
    enabled: TIMER_BOUNDS.flashcardDefaultEnabled,
    durationSec: TIMER_BOUNDS.flashcardDefaultSec,
  },
  multipleChoice: {
    enabled: TIMER_BOUNDS.mcqDefaultEnabled,
    durationSec: TIMER_BOUNDS.mcqDefaultSec,
  },
  soundEnabled: true,
};

export function ReviewerView({
  deck,
  cards,
  mode,
  filter,
  cramFilter = 'ALL',
  fsrsParameterSets,
  schedulingSettings,
  timerPrefs = DEFAULT_TIMER_PREFS,
  onToggleTimer,
  onSelectTimerDuration,
  onRestoreTimerDefault,
  onRateCard,
  onTagCramDifficulty,
  onToggleFavoriteCard,
  onExit,
}: ReviewerViewProps) {
  const queue = useMemo(() => {
    const typeFiltered = cards.filter((c) => {
      const eff = resolveEffectiveCardType(c);
      return filter === 'MCQ' ? eff === 'MULTIPLE_CHOICE' : eff !== 'MULTIPLE_CHOICE';
    });
    if (mode === 'CRAM' && cramFilter && cramFilter !== 'ALL') {
      const exact = typeFiltered.filter((c) => c.cramDifficulty === cramFilter);
      return exact.length > 0 ? exact : typeFiltered;
    }
    return typeFiltered;
  }, [cards, cramFilter, filter, mode]);

  const activeTimerConfig =
    filter === 'MCQ' ? timerPrefs.multipleChoice : timerPrefs.flashcard;

  const [index, setIndex] = useState(0);
  const [revealed, setRevealed] = useState(false);
  const [selectedChoice, setSelectedChoice] = useState<string | null>(null);
  const [selectedChoices, setSelectedChoices] = useState<string[]>([]);
  const [cramOutcome, setCramOutcome] = useState<CramOutcome | null>(null);
  const [timerExpired, setTimerExpired] = useState(false);
  const [remainingSec, setRemainingSec] = useState(activeTimerConfig.durationSec);
  const [soundMutedSession, setSoundMutedSession] = useState(false);
  const [reviewAnswersOpen, setReviewAnswersOpen] = useState(false);
  const [snapshots, setSnapshots] = useState<Record<number, CardAttemptSnapshot>>({});
  const [timerMenuOpen, setTimerMenuOpen] = useState(false);
  const [customTimerOpen, setCustomTimerOpen] = useState(false);
  const [customTimerInput, setCustomTimerInput] = useState(String(activeTimerConfig.durationSec));
  const timerMenuRef = useRef<HTMLDivElement | null>(null);
  const longPressTimerRef = useRef<number | null>(null);
  const longPressTriggeredRef = useRef(false);

  // Track which queue indices already fired the pop sound or committed DB writes
  const popFiredRef = useRef<Set<number>>(new Set());
  const committedWritesRef = useRef<Set<number>>(new Set());

  const timerDefaultSec =
    filter === 'MCQ' ? TIMER_BOUNDS.mcqDefaultSec : TIMER_BOUNDS.flashcardDefaultSec;
  const timerPresets =
    filter === 'MCQ' ? TIMER_BOUNDS.mcqPresets : TIMER_BOUNDS.flashcardPresets;

  // Keep remaining time aligned when user changes timer duration from the card control
  useEffect(() => {
    if (!revealed && !timerExpired && !snapshots[index]) {
      setRemainingSec(activeTimerConfig.durationSec);
    }
  }, [activeTimerConfig.durationSec, index, revealed, snapshots, timerExpired]);

  // Close timer dropdown on outside click
  useEffect(() => {
    if (!timerMenuOpen) return;
    const onDocClick = (ev: MouseEvent) => {
      if (timerMenuRef.current && !timerMenuRef.current.contains(ev.target as Node)) {
        setTimerMenuOpen(false);
      }
    };
    window.addEventListener('mousedown', onDocClick);
    return () => window.removeEventListener('mousedown', onDocClick);
  }, [timerMenuOpen]);

  const card = queue[index];
  const isFinished = queue.length === 0 || index >= queue.length;

  const activeFsrs = useMemo(
    () => getActiveFsrsParameterSet(fsrsParameterSets),
    [fsrsParameterSets],
  );

  const effectiveScheduling = schedulingSettings ?? DEFAULT_SCHEDULING_SETTINGS;

  const previews = useMemo(
    () =>
      card && mode === 'RECALL'
        ? previewAllFsrs6(card, effectiveScheduling, Date.now(), activeFsrs.weights)
        : null,
    [card, mode, effectiveScheduling, activeFsrs.weights],
  );

  const effType = card ? resolveEffectiveCardType(card) : 'BASIC';
  const mcq = card && effType === 'MULTIPLE_CHOICE' ? resolveMcqMetadata(card) : null;
  const clozeSegs = card && effType === 'CLOZE' ? parseClozeSegments(card.front) : null;
  const isSata = Boolean(mcq?.isSata);
  const correctLabelsSet = useMemo(
    () => new Set((mcq?.correctLabels ?? []).map((l) => l.toUpperCase())),
    [mcq],
  );
  const hasAnySelection = isSata ? selectedChoices.length > 0 : Boolean(selectedChoice);
  const isCorrectChoice = (() => {
    if (!mcq) return null;
    if (isSata) {
      if (selectedChoices.length === 0) return false;
      if (selectedChoices.length !== correctLabelsSet.size) return false;
      return selectedChoices.every((l) => correctLabelsSet.has(l.toUpperCase()));
    }
    return selectedChoice ? selectedChoice === mcq.correctLabel : null;
  })();
  const isCramMcq = mode === 'CRAM' && Boolean(mcq);

  const toggleSataChoice = useCallback((label: string) => {
    const upper = label.toUpperCase();
    setSelectedChoices((prev) => {
      const next = prev.includes(upper)
        ? prev.filter((l) => l !== upper)
        : [...prev, upper].sort();
      setSelectedChoice(next.length > 0 ? next.join(', ') : null);
      return next;
    });
  }, []);

  // Restore snapshot or reset card state when navigating index
  const applyIndexState = useCallback(
    (targetIdx: number, nextSnapshots: Record<number, CardAttemptSnapshot>) => {
      const snap = nextSnapshots[targetIdx];
      if (snap) {
        setRevealed(snap.revealed);
        setSelectedChoice(snap.selectedChoice);
        setSelectedChoices(
          snap.selectedChoices ??
            (snap.selectedChoice
              ? snap.selectedChoice.split(',').map((s) => s.trim().toUpperCase()).filter(Boolean)
              : []),
        );
        setCramOutcome(snap.cramOutcome);
        setTimerExpired(snap.timerExpired);
        setRemainingSec(snap.remainingSec);
      } else {
        setRevealed(false);
        setSelectedChoice(null);
        setSelectedChoices([]);
        setCramOutcome(null);
        setTimerExpired(false);
        setRemainingSec(activeTimerConfig.durationSec);
      }
      setIndex(targetIdx);
    },
    [activeTimerConfig.durationSec],
  );

  const saveCurrentSnapshot = useCallback(
    (overrides?: Partial<CardAttemptSnapshot>): Record<number, CardAttemptSnapshot> => {
      const prev = snapshots[index];
      const nextChoices = overrides?.selectedChoices !== undefined ? overrides.selectedChoices : selectedChoices;
      const nextChoice =
        overrides?.selectedChoice !== undefined
          ? overrides.selectedChoice
          : isSata
            ? (nextChoices.length > 0 ? nextChoices.join(', ') : null)
            : selectedChoice;
      const nextSnap: CardAttemptSnapshot = {
        revealed: overrides?.revealed ?? revealed,
        selectedChoice: nextChoice,
        selectedChoices: nextChoices,
        cramOutcome: overrides?.cramOutcome !== undefined ? overrides.cramOutcome : cramOutcome,
        cramDifficulty: overrides?.cramDifficulty !== undefined ? overrides.cramDifficulty : (prev?.cramDifficulty ?? null),
        recallRating: overrides?.recallRating !== undefined ? overrides.recallRating : (prev?.recallRating ?? null),
        timerExpired: overrides?.timerExpired ?? timerExpired,
        remainingSec: overrides?.remainingSec ?? remainingSec,
        recordedWrite: overrides?.recordedWrite ?? committedWritesRef.current.has(index),
      };
      const merged = { ...snapshots, [index]: nextSnap };
      setSnapshots(merged);
      return merged;
    },
    [cramOutcome, index, isSata, remainingSec, revealed, selectedChoice, selectedChoices, snapshots, timerExpired],
  );

  // Preload & unlock trimmed timer pop audio buffer so expiration sound fires with zero lag
  useEffect(() => {
    preloadTimerPopSound();
    const unlock = () => preloadTimerPopSound();
    window.addEventListener('pointerdown', unlock, { passive: true, once: true });
    window.addEventListener('keydown', unlock, { passive: true, once: true });
    return () => {
      window.removeEventListener('pointerdown', unlock);
      window.removeEventListener('keydown', unlock);
    };
  }, []);

  // Independent countdown timer per card anchored to an exact deadline so 00:00 and the pop sound fire together
  useEffect(() => {
    if (isFinished || !card || !activeTimerConfig.enabled) return;
    if (revealed || timerExpired) return;
    const prevSnap = snapshots[index];
    if (prevSnap?.timerExpired) return;

    const initialSec = Math.max(0, remainingSec);
    if (initialSec <= 0) {
      setTimerExpired(true);
      setRevealed(true);
      if (!popFiredRef.current.has(index)) {
        popFiredRef.current.add(index);
        playTimerPopSound(timerPrefs.soundEnabled && !soundMutedSession);
      }
      return;
    }

    const deadlineMs = Date.now() + initialSec * 1000;
    let lastShownSec = initialSec;
    let fired = false;

    const tick = () => {
      if (fired) return;
      const msLeft = deadlineMs - Date.now();
      if (msLeft <= 0) {
        fired = true;
        window.clearInterval(id);
        setRemainingSec(0);
        setTimerExpired(true);
        setRevealed(true);
        if (!popFiredRef.current.has(index)) {
          popFiredRef.current.add(index);
          playTimerPopSound(timerPrefs.soundEnabled && !soundMutedSession);
        }
        return;
      }
      const nextSec = Math.ceil(msLeft / 1000);
      if (nextSec !== lastShownSec) {
        lastShownSec = nextSec;
        setRemainingSec(nextSec);
      }
    };

    const id = window.setInterval(tick, 50);
    return () => window.clearInterval(id);
    // Intentionally omit remainingSec from deps so deadline is anchored once per card start / resume / duration change
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeTimerConfig.enabled, activeTimerConfig.durationSec, card, index, isFinished, revealed, snapshots, soundMutedSession, timerExpired, timerPrefs.soundEnabled]);

  const handleGoPrevious = useCallback(() => {
    if (index <= 0) return;
    const nextSnaps = saveCurrentSnapshot();
    applyIndexState(index - 1, nextSnaps);
  }, [applyIndexState, index, saveCurrentSnapshot]);

  const handleRecallRate = useCallback(
    (rating: ReviewRating) => {
      if (!card) return;
      if (!committedWritesRef.current.has(index)) {
        committedWritesRef.current.add(index);
        onRateCard(card.id, rating);
      }
      const nextSnaps = saveCurrentSnapshot({
        revealed: true,
        recallRating: rating,
        recordedWrite: true,
      });
      applyIndexState(index + 1, nextSnaps);
    },
    [applyIndexState, card, index, onRateCard, saveCurrentSnapshot],
  );

  const handleCramGrade = useCallback(
    (outcome: CramOutcome, difficulty?: CramDifficulty) => {
      if (!card) return;
      const derivedDiff: CramDifficulty | null =
        difficulty ??
        (outcome === 'RIGHT' ? 'EASY' : outcome === 'WRONG' ? 'DIFFICULT' : null);

      if (derivedDiff && !committedWritesRef.current.has(index)) {
        committedWritesRef.current.add(index);
        onTagCramDifficulty(card.id, derivedDiff);
      }
      const nextSnaps = saveCurrentSnapshot({
        revealed: true,
        cramOutcome: outcome,
        cramDifficulty: derivedDiff,
        recordedWrite: Boolean(derivedDiff) || committedWritesRef.current.has(index),
      });
      applyIndexState(index + 1, nextSnaps);
    },
    [applyIndexState, card, index, onTagCramDifficulty, saveCurrentSnapshot],
  );

  const handleRestart = () => {
    popFiredRef.current.clear();
    committedWritesRef.current.clear();
    setSnapshots({});
    setReviewAnswersOpen(false);
    setIndex(0);
    setRevealed(false);
    setSelectedChoice(null);
    setSelectedChoices([]);
    setCramOutcome(null);
    setTimerExpired(false);
    setRemainingSec(activeTimerConfig.durationSec);
  };

  // Desktop keyboard shortcuts
  useEffect(() => {
    const handleKey = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement) return;
      if (e.ctrlKey || e.metaKey || e.altKey) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        onExit();
        return;
      }
      if (e.key === 'ArrowLeft' && index > 0 && !isFinished) {
        e.preventDefault();
        handleGoPrevious();
        return;
      }
      if (!card || isFinished) return;

      if (!revealed) {
        if (mcq) {
          const upper = e.key.toUpperCase();
          if (upper.length === 1 && mcq.choices.some((ch) => ch.label.toUpperCase() === upper)) {
            e.preventDefault();
            if (isSata) {
              toggleSataChoice(upper);
            } else {
              setSelectedChoice(upper);
              if (!isCramMcq) {
                setRevealed(true);
              }
            }
            return;
          }
        }
        if (e.key === ' ' || e.key === 'Enter') {
          e.preventDefault();
          setRevealed(true);
        }
        return;
      }

      if (mode === 'RECALL') {
        const ratingMap: Record<string, ReviewRating> = {
          '1': 'AGAIN',
          '2': 'HARD',
          '3': 'GOOD',
          '4': 'EASY',
        };
        const r = ratingMap[e.key];
        if (r) {
          e.preventDefault();
          handleRecallRate(r);
        }
      } else if (isCramMcq) {
        if (e.key === '1' || e.key.toLowerCase() === 'w') {
          e.preventDefault();
          handleCramGrade('WRONG', 'DIFFICULT');
        } else if (e.key === '2' || e.key.toLowerCase() === 'r') {
          e.preventDefault();
          handleCramGrade('RIGHT', 'EASY');
        } else if (e.key.toLowerCase() === 's') {
          e.preventDefault();
          handleCramGrade(timerExpired ? 'UNANSWERED' : 'SKIPPED');
        }
      } else {
        const cramMap: Record<string, { outcome: CramOutcome; diff: CramDifficulty }> = {
          '1': { outcome: 'RIGHT', diff: 'EASY' },
          '2': { outcome: 'RIGHT', diff: 'MODERATE' },
          '3': { outcome: 'WRONG', diff: 'DIFFICULT' },
        };
        const entry = cramMap[e.key];
        if (entry) {
          e.preventDefault();
          handleCramGrade(entry.outcome, entry.diff);
        }
      }
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [
    card,
    handleCramGrade,
    handleGoPrevious,
    handleRecallRate,
    index,
    isCramMcq,
    isFinished,
    isSata,
    mcq,
    mode,
    onExit,
    revealed,
    timerExpired,
    toggleSataChoice,
  ]);

  // Compute Cram / Recall session summary stats
  const sessionSummary = useMemo(() => {
    let right = 0;
    let wrong = 0;
    let skipped = 0;
    let unanswered = 0;
    let recallTotal = 0;
    let recallGoodOrEasy = 0;

    for (let i = 0; i < queue.length; i++) {
      const snap = snapshots[i];
      if (!snap) continue;
      if (mode === 'CRAM') {
        if (snap.cramOutcome === 'RIGHT') right++;
        else if (snap.cramOutcome === 'WRONG') wrong++;
        else if (snap.cramOutcome === 'SKIPPED') skipped++;
        else if (snap.cramOutcome === 'UNANSWERED') unanswered++;
      } else if (snap.recallRating) {
        recallTotal++;
        if (snap.recallRating === 'GOOD' || snap.recallRating === 'EASY') recallGoodOrEasy++;
      }
    }

    const total = queue.length;
    const score = total > 0 ? Math.round((right / total) * 100) : 0;
    const attempted = right + wrong;
    const accuracy = attempted > 0 ? Math.round((right / attempted) * 100) : 0;
    const recallAcc = recallTotal > 0 ? Math.round((recallGoodOrEasy / recallTotal) * 100) : 0;

    return { total, right, wrong, skipped, unanswered, score, accuracy, recallTotal, recallAcc };
  }, [mode, queue.length, snapshots]);

  if (queue.length === 0) {
    return (
      <div className="px-4 py-16 max-w-lg mx-auto text-center">
        <div className="rounded-2xl p-8 rush-card space-y-4">
          <h1 className="text-xl font-bold">No matching cards</h1>
          <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            This deck does not have any {filter === 'MCQ' ? 'Multiple Choice' : 'Flashcard'} items to study yet.
          </p>
          <button
            type="button"
            onClick={onExit}
            className="px-5 py-2.5 rounded-xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            Back to Deck
          </button>
        </div>
      </div>
    );
  }

  if (isFinished) {
    return (
      <div className="px-4 sm:px-6 py-10 max-w-3xl mx-auto space-y-5 pb-24">
        <div className="rounded-3xl p-7 rush-card space-y-5">
          <div className="flex items-start gap-3">
            <CheckCircle2 className="w-9 h-9 text-emerald-500 shrink-0 mt-0.5" />
            <div>
              <h1 className="text-2xl font-bold tracking-tight">
                {mode === 'CRAM' ? 'Cram Session Results' : 'Recall Session Complete'}
              </h1>
              <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
                {deck.title} · {filter === 'MCQ' ? 'Multiple Choice' : 'Flashcards'}
              </p>
            </div>
          </div>

          {mode === 'CRAM' ? (
            <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-2.5">
              {[
                { label: 'Total', value: String(sessionSummary.total), color: undefined },
                { label: 'Correct', value: String(sessionSummary.right), color: '#16a34a' },
                { label: 'Wrong', value: String(sessionSummary.wrong), color: '#dc2626' },
                { label: 'Skipped', value: String(sessionSummary.skipped), color: '#d97706' },
                { label: 'Unanswered', value: String(sessionSummary.unanswered), color: '#6b7280' },
                { label: 'Score', value: `${sessionSummary.score}/100`, color: 'var(--rush-primary)' },
              ].map((stat) => (
                <div
                  key={stat.label}
                  className="rounded-2xl p-3.5 border space-y-0.5"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                >
                  <div className="text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
                    {stat.label}
                  </div>
                  <div
                    className="text-lg font-bold tabular-nums"
                    style={stat.color ? { color: stat.color } : undefined}
                  >
                    {stat.value}
                  </div>
                </div>
              ))}
            </div>
          ) : (
            <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
              {[
                { label: 'Reviewed', value: String(sessionSummary.recallTotal) },
                { label: 'Good / Easy Rate', value: `${sessionSummary.recallAcc}%` },
                { label: 'Queue Size', value: String(sessionSummary.total) },
              ].map((stat) => (
                <div
                  key={stat.label}
                  className="rounded-2xl p-4 border space-y-0.5"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                >
                  <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                    {stat.label}
                  </div>
                  <div className="text-xl font-bold tabular-nums">{stat.value}</div>
                </div>
              ))}
            </div>
          )}

          {mode === 'CRAM' && (
            <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
              Accuracy on attempted items: <strong style={{ color: 'var(--rush-on-surface)' }}>{sessionSummary.accuracy}%</strong>
            </div>
          )}

          <div className="flex flex-wrap items-center gap-2.5 pt-2">
            <button
              type="button"
              onClick={() => setReviewAnswersOpen((v) => !v)}
              className="min-h-[42px] px-4 rounded-xl text-sm font-medium border"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              {reviewAnswersOpen ? 'Hide Answers' : 'Review Answers'}
            </button>
            <button
              type="button"
              onClick={handleRestart}
              className="min-h-[42px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-medium border"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              <RotateCcw className="w-4 h-4" />
              <span>Restart</span>
            </button>
            <button
              type="button"
              onClick={onExit}
              className="min-h-[42px] px-5 rounded-xl text-sm font-semibold"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              Back to Deck
            </button>
          </div>
        </div>

        {reviewAnswersOpen && (
          <div className="rounded-2xl rush-card divide-y overflow-hidden" style={{ borderColor: 'var(--rush-border)' }}>
            {queue.map((item, i) => {
              const snap = snapshots[i];
              const m = resolveEffectiveCardType(item) === 'MULTIPLE_CHOICE' ? resolveMcqMetadata(item) : null;
              const statusLabel =
                mode === 'CRAM'
                  ? snap?.cramOutcome ?? '—'
                  : snap?.recallRating ?? '—';
              const statusColor =
                statusLabel === 'RIGHT' || statusLabel === 'GOOD' || statusLabel === 'EASY'
                  ? '#16a34a'
                  : statusLabel === 'WRONG' || statusLabel === 'AGAIN'
                    ? '#dc2626'
                    : '#d97706';
              return (
                <div key={item.id} className="p-4 space-y-1">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      Card {i + 1}
                    </span>
                    <span className="text-xs font-semibold" style={{ color: statusColor }}>
                      {statusLabel}
                    </span>
                  </div>
                  <div className="text-sm font-medium">{m ? m.question : item.front}</div>
                  <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                    {m ? `Answer: ${m.correctLabel}${snap?.selectedChoice ? ` · You picked: ${snap.selectedChoice}` : ''}` : item.back}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    );
  }

  const timerRatio =
    activeTimerConfig.enabled && activeTimerConfig.durationSec > 0
      ? Math.max(0, Math.min(1, remainingSec / activeTimerConfig.durationSec))
      : 1;
  const timerColor = timerExpired
    ? '#dc2626'
    : remainingSec <= Math.min(5, Math.ceil(activeTimerConfig.durationSec * 0.25))
      ? '#d97706'
      : 'var(--rush-primary)';

  return (
    <div className="px-4 sm:px-6 py-5 max-w-3xl mx-auto space-y-4 pb-24">
      {/* Header strip */}
      <div className="flex items-center gap-2.5">
        <button
          type="button"
          onClick={onExit}
          aria-label="Exit study session"
          className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-80 shrink-0"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>

        <div className="min-w-0 flex-1">
          <div className="text-sm font-semibold truncate">{deck.title}</div>
          <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            {mode === 'RECALL' ? 'Recall' : 'Cram'} · {filter === 'MCQ' ? 'Multiple Choice' : 'Flashcards'} · {index + 1} / {queue.length}
            {mode === 'CRAM' && cramFilter !== 'ALL' ? ` · ${cramFilter.charAt(0) + cramFilter.slice(1).toLowerCase()}` : ''}
          </div>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          {index > 0 && (
            <button
              type="button"
              onClick={handleGoPrevious}
              aria-label="Previous card"
              title="Previous card (←)"
              className="min-h-[36px] inline-flex items-center gap-1 px-2.5 rounded-xl text-xs font-medium border hover:opacity-85"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              <ChevronLeft className="w-4 h-4" />
              <span className="hidden sm:inline">Prev</span>
            </button>
          )}
          {onToggleFavoriteCard && (
            <button
              type="button"
              onClick={() => onToggleFavoriteCard(card.id)}
              aria-label={card.isFavorite ? 'Remove card from favorites' : 'Add card to favorites'}
              className="min-h-[36px] min-w-[36px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              <Star
                className="w-4 h-4"
                fill={card.isFavorite ? 'currentColor' : 'none'}
                style={{ color: card.isFavorite ? '#d97706' : 'var(--rush-on-muted)' }}
              />
            </button>
          )}
          {activeTimerConfig.enabled && (
            <button
              type="button"
              onClick={() => setSoundMutedSession((v) => !v)}
              aria-label={soundMutedSession || !timerPrefs.soundEnabled ? 'Unmute timer sound' : 'Mute timer sound'}
              className="min-h-[36px] min-w-[36px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              {soundMutedSession || !timerPrefs.soundEnabled ? (
                <VolumeX className="w-4 h-4" style={{ color: 'var(--rush-on-muted)' }} />
              ) : (
                <Volume2 className="w-4 h-4" style={{ color: 'var(--rush-on-muted)' }} />
              )}
            </button>
          )}
        </div>
      </div>

      {/* Session progress bar */}
      <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
        <div
          className="h-full rounded-full transition-all"
          style={{
            backgroundColor: 'var(--rush-primary)',
            width: `${Math.round(((index + 1) / queue.length) * 100)}%`,
          }}
        />
      </div>

      {/* Inline Interactive Study Timer Bar (matching Android StudyTimerBar.kt) */}
      <div className="space-y-1.5">
        <div className="flex items-center justify-between gap-2 text-xs tabular-nums">
          <div className="relative" ref={timerMenuRef}>
            <div
              className="inline-flex items-center rounded-xl border overflow-hidden"
              style={{
                borderColor: timerExpired
                  ? '#dc2626'
                  : activeTimerConfig.enabled
                    ? 'var(--rush-border-strong)'
                    : 'var(--rush-border)',
                backgroundColor: timerExpired
                  ? 'rgba(220, 38, 38, 0.14)'
                  : 'var(--rush-surface-2)',
              }}
            >
              <button
                type="button"
                data-testid="study-timer-toggle"
                onClick={() => {
                  if (longPressTriggeredRef.current) {
                    longPressTriggeredRef.current = false;
                    return;
                  }
                  const nextEnabled = !activeTimerConfig.enabled;
                  onToggleTimer?.(filter, nextEnabled);
                  if (nextEnabled && !revealed && !timerExpired && remainingSec <= 0) {
                    setRemainingSec(activeTimerConfig.durationSec);
                  }
                }}
                onContextMenu={(e) => {
                  e.preventDefault();
                  setTimerMenuOpen((v) => !v);
                }}
                onPointerDown={() => {
                  longPressTriggeredRef.current = false;
                  if (longPressTimerRef.current) window.clearTimeout(longPressTimerRef.current);
                  longPressTimerRef.current = window.setTimeout(() => {
                    longPressTriggeredRef.current = true;
                    setTimerMenuOpen(true);
                  }, 480);
                }}
                onPointerUp={() => {
                  if (longPressTimerRef.current) {
                    window.clearTimeout(longPressTimerRef.current);
                    longPressTimerRef.current = null;
                  }
                }}
                onPointerLeave={() => {
                  if (longPressTimerRef.current) {
                    window.clearTimeout(longPressTimerRef.current);
                    longPressTimerRef.current = null;
                  }
                }}
                title="Click to toggle timer ON/OFF · Right-click or hold to adjust duration"
                aria-label={
                  !activeTimerConfig.enabled
                    ? 'Timer Off — click to enable'
                    : timerExpired
                      ? "Time's up"
                      : `${formatClockMMSS(remainingSec)} remaining — click to turn off`
                }
                className="inline-flex items-center gap-1.5 px-2.5 py-1 font-mono font-semibold hover:opacity-85 transition-opacity"
                style={{
                  color: !activeTimerConfig.enabled
                    ? 'var(--rush-on-muted)'
                    : timerColor,
                }}
              >
                <Clock className="w-3.5 h-3.5 shrink-0" />
                <span>
                  {!activeTimerConfig.enabled
                    ? 'Timer Off'
                    : timerExpired
                      ? "Time's up"
                      : revealed
                        ? `${formatClockMMSS(remainingSec)} (Stopped)`
                        : formatClockMMSS(remainingSec)}
                </span>
              </button>
              <button
                type="button"
                data-testid="study-timer-menu-button"
                onClick={() => setTimerMenuOpen((v) => !v)}
                aria-label="Adjust study timer duration"
                title="Adjust timer duration"
                className="px-1.5 py-1 border-l hover:opacity-80"
                style={{
                  borderColor: 'var(--rush-border)',
                  color: 'var(--rush-on-muted)',
                }}
              >
                <ChevronDown className="w-3.5 h-3.5" />
              </button>
            </div>

            {timerMenuOpen && (
              <div
                role="menu"
                className="absolute left-0 mt-1.5 z-40 w-60 rounded-2xl p-2 border shadow-xl rush-card space-y-1.5"
                style={{ borderColor: 'var(--rush-border-strong)' }}
              >
                <div className="px-2 pt-1 pb-0.5 flex items-center justify-between text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
                  <span className="font-semibold">
                    {filter === 'MCQ' ? 'MCQ Timer' : 'Flashcard Timer'}
                  </span>
                  <span className="tabular-nums">
                    {formatTimerLabel(activeTimerConfig.durationSec)}
                  </span>
                </div>

                <div className="grid grid-cols-3 gap-1 px-1">
                  {timerPresets.map((sec) => {
                    const selected = activeTimerConfig.durationSec === sec;
                    return (
                      <button
                        key={sec}
                        type="button"
                        role="menuitem"
                        onClick={() => {
                          onSelectTimerDuration?.(filter, sec);
                          if (!revealed && !timerExpired) setRemainingSec(sec);
                          setTimerMenuOpen(false);
                        }}
                        className="px-2 py-1.5 rounded-lg text-xs font-medium tabular-nums border transition-colors"
                        style={{
                          backgroundColor: selected ? 'var(--rush-primary)' : 'var(--rush-surface-2)',
                          color: selected ? 'var(--rush-on-primary)' : 'var(--rush-on-surface)',
                          borderColor: selected ? 'var(--rush-primary)' : 'var(--rush-border)',
                        }}
                      >
                        {formatTimerLabel(sec)}
                      </button>
                    );
                  })}
                </div>

                <div className="border-t pt-1 space-y-0.5" style={{ borderColor: 'var(--rush-border)' }}>
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setCustomTimerInput(String(activeTimerConfig.durationSec));
                      setTimerMenuOpen(false);
                      setCustomTimerOpen(true);
                    }}
                    className="w-full text-left px-2.5 py-1.5 rounded-lg text-xs font-medium hover:opacity-80"
                    style={{ backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    Custom duration...
                  </button>
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      onRestoreTimerDefault?.(filter);
                      if (!revealed && !timerExpired) setRemainingSec(timerDefaultSec);
                      setTimerMenuOpen(false);
                    }}
                    className="w-full text-left px-2.5 py-1.5 rounded-lg text-xs font-medium hover:opacity-80 flex items-center justify-between"
                    style={{ color: 'var(--rush-on-muted)' }}
                  >
                    <span>Restore default</span>
                    <span className="tabular-nums">{formatTimerLabel(timerDefaultSec)}</span>
                  </button>
                </div>
              </div>
            )}
          </div>

          <span style={{ color: 'var(--rush-on-muted)' }}>
            {!activeTimerConfig.enabled
              ? `Saved: ${formatTimerLabel(activeTimerConfig.durationSec)}`
              : revealed && !timerExpired
                ? 'Paused'
                : `${filter === 'MCQ' ? 'MCQ' : 'Flashcard'} timer`}
          </span>
        </div>

        {activeTimerConfig.enabled && (
          <div className="h-1 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
            <div
              className="h-full rounded-full transition-all duration-300"
              style={{
                width: `${timerExpired ? 100 : Math.round(timerRatio * 100)}%`,
                backgroundColor: timerColor,
              }}
            />
          </div>
        )}
      </div>

      {/* Card surface (with red expiration border when timer hits 0) */}
      <div
        className="rounded-3xl p-6 sm:p-8 rush-card space-y-6 transition-shadow"
        style={
          timerExpired
            ? {
                borderColor: '#dc2626',
                boxShadow: '0 0 0 2px rgba(220, 38, 38, 0.5), var(--rush-shadow)',
              }
            : undefined
        }
      >
        {mcq ? (
          <div className="space-y-5">
            <div className="space-y-1.5">
              <h2 className="text-lg sm:text-xl font-semibold leading-snug">{mcq.question}</h2>
              {isSata && (
                <p className="text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
                  Select all that apply
                </p>
              )}
            </div>
            <div className="space-y-2.5">
              {mcq.choices.map((ch) => {
                const upper = ch.label.toUpperCase();
                const chosen = isSata ? selectedChoices.includes(upper) : selectedChoice === ch.label;
                const isAnswer = isSata ? correctLabelsSet.has(upper) : ch.label === mcq.correctLabel;
                const isMissed = revealed && isSata && isAnswer && !chosen;
                let border = 'var(--rush-border)';
                let bg = 'var(--rush-surface-2)';
                let boxShadow: string | undefined;

                if (!revealed && chosen) {
                  // Neutral white selection outline before manual reveal/check
                  border = '#ffffff';
                  boxShadow = '0 0 0 1px #ffffff';
                  bg = 'rgba(255, 255, 255, 0.08)';
                } else if (revealed) {
                  if (isAnswer && (!isSata || chosen)) {
                    border = '#16a34a';
                    bg = 'rgba(22, 163, 74, 0.14)';
                  } else if (isMissed) {
                    border = '#d97706';
                    bg = 'rgba(217, 119, 6, 0.12)';
                  } else if (chosen && !isAnswer) {
                    border = '#dc2626';
                    bg = 'rgba(220, 38, 38, 0.14)';
                  }
                }

                return (
                  <button
                    key={ch.label}
                    type="button"
                    disabled={revealed}
                    onClick={() => {
                      if (isSata) {
                        toggleSataChoice(ch.label);
                      } else {
                        setSelectedChoice(ch.label);
                        if (!isCramMcq) {
                          setRevealed(true);
                        }
                      }
                    }}
                    className="w-full text-left p-4 rounded-2xl border flex items-start gap-3 transition-colors"
                    style={{
                      borderColor: border,
                      borderStyle: isMissed ? 'dashed' : 'solid',
                      backgroundColor: bg,
                      boxShadow,
                    }}
                  >
                    {isSata && (
                      <span
                        aria-hidden="true"
                        className="mt-0.5 w-4 h-4 rounded-[5px] border flex items-center justify-center shrink-0 transition-colors"
                        style={{
                          borderColor: chosen
                            ? revealed
                              ? isAnswer
                                ? '#16a34a'
                                : '#dc2626'
                              : 'var(--rush-on-surface)'
                            : isMissed
                              ? '#d97706'
                              : 'var(--rush-on-muted)',
                          backgroundColor: chosen
                            ? revealed
                              ? isAnswer
                                ? '#16a34a'
                                : '#dc2626'
                              : 'var(--rush-on-surface)'
                            : 'transparent',
                        }}
                      >
                        {chosen && (
                          <svg viewBox="0 0 12 12" className="w-3 h-3" fill="none">
                            <path
                              d="M2.5 6.2L4.9 8.6L9.5 3.6"
                              stroke={revealed ? '#ffffff' : 'var(--rush-surface)'}
                              strokeWidth="1.9"
                              strokeLinecap="round"
                              strokeLinejoin="round"
                            />
                          </svg>
                        )}
                      </span>
                    )}
                    <span className="font-semibold text-sm w-5 shrink-0">{ch.label}.</span>
                    <span className="text-sm leading-snug flex-1">{ch.text}</span>
                    {isMissed && (
                      <span className="text-[11px] font-semibold text-amber-500 shrink-0 self-center">
                        Missed
                      </span>
                    )}
                    {revealed && isAnswer && !isMissed && <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />}
                    {revealed && chosen && !isAnswer && <XCircle className="w-5 h-5 text-red-500 shrink-0" />}
                  </button>
                );
              })}
            </div>

            {revealed && (
              <div className="pt-4 border-t space-y-2.5" style={{ borderColor: 'var(--rush-border)' }}>
                <div className="text-sm font-semibold">
                  {timerExpired && !hasAnySelection ? (
                    <span className="text-red-500">Time expired — Correct answer{isSata ? 's' : ''}: {mcq.correctLabel}</span>
                  ) : isCorrectChoice ? (
                    <span className="text-emerald-500">Correct!</span>
                  ) : (
                    <span className="text-red-500">Incorrect — Correct answer{isSata ? 's' : ''}: {mcq.correctLabel}</span>
                  )}
                </div>
                {mcq.rationale && (
                  <div className="text-sm leading-relaxed">
                    <span className="font-semibold">Rationale: </span>
                    {mcq.rationale}
                  </div>
                )}
                {card.notes && (
                  <div className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                    <span className="font-semibold">Notes: </span>
                    {card.notes}
                  </div>
                )}
              </div>
            )}
          </div>
        ) : (
          <div className="space-y-6">
            <div className="text-lg sm:text-xl font-semibold leading-relaxed">
              {clozeSegs ? (
                clozeSegs.map((seg, i) =>
                  seg.isCloze ? (
                    revealed ? (
                      <span
                        key={i}
                        className="px-1.5 py-0.5 rounded-lg font-bold mx-0.5"
                        style={{
                          backgroundColor: 'var(--rush-primary-container)',
                          color: 'var(--rush-on-primary-container)',
                        }}
                      >
                        {seg.text}
                      </span>
                    ) : (
                      <span
                        key={i}
                        className="px-2 py-0.5 rounded-lg font-semibold mx-0.5"
                        style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
                      >
                        [{seg.hint || '...'}]
                      </span>
                    )
                  ) : (
                    <React.Fragment key={i}>{seg.text}</React.Fragment>
                  ),
                )
              ) : (
                card.front
              )}
            </div>

            {revealed && (
              <div className="pt-5 border-t space-y-3" style={{ borderColor: 'var(--rush-border)' }}>
                <div className="text-base leading-relaxed">{card.back}</div>
                {card.notes && (
                  <p className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                    {card.notes}
                  </p>
                )}
              </div>
            )}
          </div>
        )}
      </div>

      {/* Controls */}
      {!revealed ? (
        <div className="flex gap-2.5">
          <button
            type="button"
            onClick={() => setRevealed(true)}
            className="flex-1 min-h-[50px] rounded-2xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            {isSata
              ? hasAnySelection
                ? 'Check Answers'
                : 'Show Answer'
              : isCramMcq && selectedChoice
                ? 'Check Answer & Reveal Rationale'
                : 'Show Answer'}
          </button>
          {mode === 'CRAM' && (
            <button
              type="button"
              onClick={() => handleCramGrade('SKIPPED')}
              className="px-5 min-h-[50px] rounded-2xl text-sm font-medium border hover:opacity-85"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              Skip
            </button>
          )}
        </div>
      ) : mode === 'RECALL' ? (
        <div className="grid grid-cols-4 gap-2">
          {(
            [
              { r: 'AGAIN', label: 'Again', sub: previews?.AGAIN.previewLabel ?? '1m', color: '#dc2626' },
              { r: 'HARD', label: 'Hard', sub: previews?.HARD.previewLabel ?? '6m', color: '#d97706' },
              { r: 'GOOD', label: 'Good', sub: previews?.GOOD.previewLabel ?? '10m', color: '#16a34a' },
              { r: 'EASY', label: 'Easy', sub: previews?.EASY.previewLabel ?? '8d', color: '#2563eb' },
            ] as { r: ReviewRating; label: string; sub: string; color: string }[]
          ).map((btn) => (
            <button
              key={btn.r}
              type="button"
              onClick={() => handleRecallRate(btn.r)}
              className="min-h-[58px] rounded-2xl border flex flex-col items-center justify-center transition-opacity hover:opacity-85"
              style={{ borderColor: btn.color, backgroundColor: 'var(--rush-surface)' }}
            >
              <span className="text-sm font-semibold" style={{ color: btn.color }}>
                {btn.label}
              </span>
              <span className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {btn.sub}
              </span>
            </button>
          ))}
        </div>
      ) : isCramMcq ? (
        <div className="space-y-2">
          <div className="grid grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={() => handleCramGrade('WRONG', 'DIFFICULT')}
              className="min-h-[52px] rounded-2xl text-sm font-semibold text-white transition-opacity hover:opacity-90"
              style={{ backgroundColor: '#dc2626' }}
            >
              WRONG
            </button>
            <button
              type="button"
              onClick={() => handleCramGrade('RIGHT', 'EASY')}
              className="min-h-[52px] rounded-2xl text-sm font-semibold text-white transition-opacity hover:opacity-90"
              style={{ backgroundColor: '#16a34a' }}
            >
              RIGHT
            </button>
          </div>
          <div className="flex justify-center">
            <button
              type="button"
              onClick={() => handleCramGrade(timerExpired ? 'UNANSWERED' : 'SKIPPED')}
              className="px-4 py-1.5 rounded-xl text-xs font-medium hover:opacity-80"
              style={{ color: 'var(--rush-on-muted)' }}
            >
              {timerExpired ? 'Continue as Unanswered' : 'Skip Question'}
            </button>
          </div>
        </div>
      ) : (
        <div className="grid grid-cols-3 gap-2">
          {(
            [
              { d: 'EASY', outcome: 'RIGHT', label: 'Easy', color: '#16a34a' },
              { d: 'MODERATE', outcome: 'RIGHT', label: 'Moderate', color: '#d97706' },
              { d: 'DIFFICULT', outcome: 'WRONG', label: 'Difficult', color: '#dc2626' },
            ] as { d: CramDifficulty; outcome: CramOutcome; label: string; color: string }[]
          ).map((btn) => (
            <button
              key={btn.d}
              type="button"
              onClick={() => handleCramGrade(btn.outcome, btn.d)}
              className="min-h-[48px] rounded-2xl text-sm font-semibold border rush-card hover:opacity-85"
              style={{ borderColor: btn.color, color: btn.color }}
            >
              {btn.label}
            </button>
          ))}
        </div>
      )}

      {/* Custom Timer Duration Dialog (1–600s, matching Android StudyTimerBar.kt) */}
      {customTimerOpen && (
        <div
          className="fixed inset-0 z-50 bg-black/50 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={() => setCustomTimerOpen(false)}
        >
          <form
            onClick={(e) => e.stopPropagation()}
            onSubmit={(e) => {
              e.preventDefault();
              const clamped = clampTimerSeconds(Number(customTimerInput), timerDefaultSec);
              onSelectTimerDuration?.(filter, clamped);
              if (!revealed && !timerExpired) setRemainingSec(clamped);
              setCustomTimerOpen(false);
            }}
            className="w-full max-w-xs rounded-2xl p-5 rush-card space-y-4"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold">
                Custom {filter === 'MCQ' ? 'MCQ' : 'Flashcard'} Timer
              </h2>
              <button
                type="button"
                onClick={() => setCustomTimerOpen(false)}
                aria-label="Close custom timer dialog"
                className="p-1 rounded-lg hover:opacity-75"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div className="space-y-1.5">
              <label
                htmlFor="custom-timer-seconds"
                className="block text-xs font-medium"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                Seconds ({TIMER_BOUNDS.minSec}–{TIMER_BOUNDS.maxSec})
              </label>
              <input
                id="custom-timer-seconds"
                type="number"
                min={TIMER_BOUNDS.minSec}
                max={TIMER_BOUNDS.maxSec}
                autoFocus
                required
                value={customTimerInput}
                onChange={(e) => setCustomTimerInput(e.target.value)}
                className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm tabular-nums outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              />
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setCustomTimerOpen(false)}
                className="px-3.5 py-2 rounded-xl text-xs font-medium"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Cancel
              </button>
              <button
                type="submit"
                className="px-4 py-2 rounded-xl text-xs font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                Apply
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
