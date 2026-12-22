import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Activity,
  ArrowLeft,
  CheckCircle2,
  Clock,
  RotateCcw,
  XCircle,
} from 'lucide-react';
import type { CardEntity, RushCollection } from '../types/rush';
import {
  DIAGNOSTIC_QUESTION_TIMER_SEC,
  buildDiagnosticQueue,
  buildDiagnosticReport,
  getEligibleDiagnosticMcqs,
  isWeeklyDiagnosticDue,
  type DiagnosticQuestionResult,
  type DiagnosticReport,
} from '../utils/diagnosticEngine';
import { resolveMcqMetadata } from '../utils/noteCodec';
import { createUuid } from '../utils/sha256';
import { formatClockMMSS, playTimerPopSound, preloadTimerPopSound } from '../utils/studyTimer';

type Phase = 'intro' | 'running' | 'results';

export function DiagnosticView({
  collection,
  onCompleteDiagnostic,
  onOpenDeck,
  onBackHome,
}: {
  collection: RushCollection;
  onCompleteDiagnostic: (report: DiagnosticReport) => void;
  onOpenDeck: (deckId: string) => void;
  onBackHome: () => void;
}) {
  const eligible = useMemo(() => getEligibleDiagnosticMcqs(collection), [collection]);
  const isDue = useMemo(() => isWeeklyDiagnosticDue(collection), [collection]);
  const soundEnabled = collection.settings.timerSoundEnabled ?? true;

  const [phase, setPhase] = useState<Phase>('intro');
  const [queue, setQueue] = useState<CardEntity[]>([]);
  const [index, setIndex] = useState(0);
  const [selectedLabel, setSelectedLabel] = useState<string | null>(null);
  const [expired, setExpired] = useState(false);
  const [remainingSec, setRemainingSec] = useState(DIAGNOSTIC_QUESTION_TIMER_SEC);
  const [results, setResults] = useState<DiagnosticQuestionResult[]>([]);
  const [report, setReport] = useState<DiagnosticReport | null>(null);
  const popPlayedRef = useRef<Set<string>>(new Set());

  const currentCard = queue[index];
  const currentMcq = currentCard ? resolveMcqMetadata(currentCard) : null;

  const startAssessment = () => {
    const nextQueue = buildDiagnosticQueue(collection);
    if (nextQueue.length === 0) return;
    popPlayedRef.current.clear();
    setQueue(nextQueue);
    setIndex(0);
    setSelectedLabel(null);
    setExpired(false);
    setRemainingSec(DIAGNOSTIC_QUESTION_TIMER_SEC);
    setResults([]);
    setReport(null);
    setPhase('running');
  };

  const commitQuestionAndAdvance = (choiceLabel: string | null, isTimeout: boolean) => {
    if (!currentCard || !currentMcq) return;
    const rec: DiagnosticQuestionResult = {
      id: createUuid(),
      cardId: currentCard.id,
      deckId: currentCard.deckId,
      categoryId: currentCard.categoryId,
      selectedLabel: choiceLabel,
      correctLabel: currentMcq.correctLabel,
      isCorrect: choiceLabel !== null && choiceLabel === currentMcq.correctLabel,
      unanswered: isTimeout || choiceLabel === null,
      answeredAt: Date.now(),
    };
    const nextResults = [...results, rec];
    setResults(nextResults);

    if (index + 1 >= queue.length) {
      const built = buildDiagnosticReport(collection, nextResults);
      setReport(built);
      setPhase('results');
      onCompleteDiagnostic(built);
    } else {
      setIndex((i) => i + 1);
      setSelectedLabel(null);
      setExpired(false);
      setRemainingSec(DIAGNOSTIC_QUESTION_TIMER_SEC);
    }
  };

  // Preload trimmed timer pop WAV so it fires instantaneously at 00:00
  useEffect(() => {
    preloadTimerPopSound();
    const unlock = () => preloadTimerPopSound();
    window.addEventListener('pointerdown', unlock, { passive: true, once: true });
    return () => window.removeEventListener('pointerdown', unlock);
  }, []);

  // Isolated 60-second countdown timer per diagnostic question anchored to exact deadline
  useEffect(() => {
    if (phase !== 'running' || !currentCard || selectedLabel !== null || expired) return;
    const initialSec = Math.max(0, remainingSec);
    if (initialSec <= 0) {
      setExpired(true);
      if (!popPlayedRef.current.has(currentCard.id)) {
        popPlayedRef.current.add(currentCard.id);
        playTimerPopSound(soundEnabled);
      }
      return;
    }

    const deadlineMs = Date.now() + initialSec * 1000;
    let lastShownSec = initialSec;
    let fired = false;

    const timer = window.setInterval(() => {
      if (fired) return;
      const msLeft = deadlineMs - Date.now();
      if (msLeft <= 0) {
        fired = true;
        window.clearInterval(timer);
        setRemainingSec(0);
        setExpired(true);
        if (!popPlayedRef.current.has(currentCard.id)) {
          popPlayedRef.current.add(currentCard.id);
          playTimerPopSound(soundEnabled);
        }
        return;
      }
      const nextSec = Math.ceil(msLeft / 1000);
      if (nextSec !== lastShownSec) {
        lastShownSec = nextSec;
        setRemainingSec(nextSec);
      }
    }, 50);
    return () => window.clearInterval(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [currentCard, expired, phase, selectedLabel, soundEnabled]);

  const pastAssessments = useMemo(
    () =>
      [...(collection.diagnosticAssessments ?? [])]
        .sort((a, b) => Number(b.completedAt ?? 0) - Number(a.completedAt ?? 0))
        .slice(0, 5),
    [collection.diagnosticAssessments],
  );

  if (phase === 'intro') {
    return (
      <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-5 pb-24">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={onBackHome}
            aria-label="Back to home"
            className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-80"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Smart Weekly Diagnostic</h1>
            <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
              Adaptive multiple-choice checkup matching your RUSH Android diagnostic engine.
            </p>
          </div>
        </div>

        <section
          className="rounded-2xl p-6 rush-card space-y-4"
          style={isDue ? { borderColor: '#dc2626', boxShadow: '0 0 0 1px rgba(220,38,38,0.45), var(--rush-shadow)' } : undefined}
        >
          <div className="flex items-start gap-3">
            <Activity className="w-6 h-6 shrink-0 mt-0.5" style={{ color: isDue ? '#dc2626' : 'var(--rush-primary)' }} />
            <div className="space-y-1">
              <h2 className="text-lg font-semibold">
                {eligible.length === 0
                  ? 'Add Multiple Choice Cards to Begin'
                  : isDue
                    ? 'Weekly Assessment Due'
                    : 'Assessment Up to Date'}
              </h2>
              <p className="text-sm leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                Pulls up to 20 Multiple Choice questions using an adaptive mix of 45% Difficult, 30% Moderate, and 25% Never Taken cards. Each question uses an isolated 60-second timer that does not alter your Recall or Cram timer settings.
              </p>
              <p className="text-xs tabular-nums pt-1" style={{ color: 'var(--rush-on-muted)' }}>
                {eligible.length} eligible MCQ card{eligible.length === 1 ? '' : 's'}
                {collection.settings.lastDiagnosticAt
                  ? ` · Last completed ${new Date(collection.settings.lastDiagnosticAt).toLocaleDateString()}`
                  : ' · Never taken yet'}
              </p>
            </div>
          </div>

          <div className="pt-2 flex flex-col gap-2.5">
            <button
              type="button"
              disabled={eligible.length === 0}
              onClick={startAssessment}
              className="w-full min-h-[44px] px-5 rounded-xl text-sm font-semibold disabled:opacity-45"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              Start Diagnostic ({Math.min(20, eligible.length)} Q)
            </button>
            <button
              type="button"
              onClick={onBackHome}
              className="w-full min-h-[44px] px-4 rounded-xl text-sm font-medium border"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              Back
            </button>
          </div>
        </section>

        {pastAssessments.length > 0 && (
          <section className="rounded-2xl p-5 rush-card space-y-3">
            <h3 className="text-base font-semibold">Recent Assessments</h3>
            <div className="divide-y" style={{ borderColor: 'var(--rush-border)' }}>
              {pastAssessments.map((item, idx) => (
                <div
                  key={String(item.id ?? idx)}
                  className="py-2.5 flex items-center justify-between text-sm"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  <span style={{ color: 'var(--rush-on-muted)' }}>
                    {item.completedAt ? new Date(Number(item.completedAt)).toLocaleString() : 'Completed'}
                  </span>
                  <span className="font-semibold tabular-nums">
                    {String(item.correctCount ?? 0)}/{String(item.totalQuestions ?? 0)} ({String(item.accuracyPercent ?? 0)}%)
                  </span>
                </div>
              ))}
            </div>
          </section>
        )}
      </div>
    );
  }

  if (phase === 'results' && report) {
    return (
      <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-5 pb-24">
        <div className="space-y-1">
          <h1 className="text-2xl font-bold tracking-tight">Diagnostic Results</h1>
          <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            Completed {new Date(report.completedAt).toLocaleString()} · Saved to your collection for Android sync.
          </p>
        </div>

        <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
          {[
            { label: 'Score', value: `${report.correctCount}/${report.totalQuestions}` },
            { label: 'Accuracy', value: `${report.accuracyPercent}%` },
            { label: 'Incorrect', value: String(report.wrongCount) },
            { label: 'Unanswered', value: String(report.unansweredCount) },
          ].map((stat) => (
            <div key={stat.label} className="rounded-2xl p-4 rush-card space-y-1">
              <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>{stat.label}</div>
              <div className="text-2xl font-bold tabular-nums">{stat.value}</div>
            </div>
          ))}
        </div>

        <section className="rounded-2xl p-5 rush-card space-y-3">
          <h2 className="text-base font-semibold">Category Performance</h2>
          <div className="divide-y" style={{ borderColor: 'var(--rush-border)' }}>
            {report.categoryBreakdowns.map((b) => (
              <div key={b.categoryId ?? b.name} className="py-2.5 flex items-center justify-between gap-3">
                <div className="min-w-0">
                  <div className="text-sm font-medium truncate">{b.name}</div>
                  <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                    {b.correct}/{b.total} correct {!b.sufficientSample ? '· Fewer than 3 samples' : ''}
                  </div>
                </div>
                <span className="text-sm font-bold tabular-nums">{b.accuracyPercent}%</span>
              </div>
            ))}
          </div>
        </section>

        {report.recommendedDecks.length > 0 && (
          <section className="rounded-2xl p-5 rush-card space-y-3">
            <h2 className="text-base font-semibold">Recommended Decks to Review</h2>
            <div className="space-y-2">
              {report.recommendedDecks.map(({ deck, missCount }) => (
                <button
                  key={deck.id}
                  type="button"
                  onClick={() => onOpenDeck(deck.id)}
                  className="w-full p-3.5 rounded-xl border flex items-center justify-between text-left hover:opacity-90"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                >
                  <span className="text-sm font-semibold">{deck.title}</span>
                  <span className="text-xs tabular-nums" style={{ color: '#dc2626' }}>
                    {missCount} missed
                  </span>
                </button>
              ))}
            </div>
          </section>
        )}

        <div className="flex flex-wrap gap-2.5">
          <button
            type="button"
            onClick={startAssessment}
            className="min-h-[44px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-medium border"
            style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
          >
            <RotateCcw className="w-4 h-4" />
            <span>Retake</span>
          </button>
          <button
            type="button"
            onClick={onBackHome}
            className="min-h-[44px] px-5 rounded-xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            Done
          </button>
        </div>
      </div>
    );
  }

  if (!currentCard || !currentMcq) return null;

  const isAnswered = selectedLabel !== null || expired;
  const pct = Math.round(((index + 1) / queue.length) * 100);

  return (
    <div className="px-4 sm:px-6 py-6 max-w-3xl mx-auto space-y-5 pb-24">
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => setPhase('intro')}
            aria-label="Cancel diagnostic"
            className="p-2 rounded-xl hover:opacity-80"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>
          <div className="text-sm font-semibold tabular-nums">
            Diagnostic · Question {index + 1} / {queue.length}
          </div>
        </div>
        <div
          className="inline-flex items-center gap-1.5 text-sm font-mono font-semibold tabular-nums"
          style={{ color: expired ? '#dc2626' : remainingSec <= 10 ? '#d97706' : 'var(--rush-on-surface)' }}
        >
          <Clock className="w-4 h-4" />
          <span>{expired ? "Time's up" : formatClockMMSS(remainingSec)}</span>
        </div>
      </div>

      <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
        <div className="h-full rounded-full" style={{ width: `${pct}%`, backgroundColor: 'var(--rush-primary)' }} />
      </div>

      <section
        className="rounded-3xl p-6 sm:p-8 rush-card space-y-5"
        style={expired ? { borderColor: '#dc2626', boxShadow: '0 0 0 2px rgba(220,38,38,0.45), var(--rush-shadow)' } : undefined}
      >
        <h2 className="text-lg sm:text-xl font-semibold leading-snug">{currentMcq.question}</h2>
        <div className="space-y-2.5">
          {currentMcq.choices.map((ch) => {
            const chosen = selectedLabel === ch.label;
            const correct = ch.label === currentMcq.correctLabel;
            let border = 'var(--rush-border)';
            let bg = 'var(--rush-surface-2)';
            if (isAnswered) {
              if (correct) {
                border = '#16a34a';
                bg = 'rgba(22,163,74,0.14)';
              } else if (chosen && !correct) {
                border = '#dc2626';
                bg = 'rgba(220,38,38,0.14)';
              }
            }
            return (
              <button
                key={ch.label}
                type="button"
                disabled={isAnswered}
                onClick={() => setSelectedLabel(ch.label)}
                className="w-full text-left p-4 rounded-2xl border flex items-start gap-3 transition-colors"
                style={{ borderColor: border, backgroundColor: bg }}
              >
                <span className="font-semibold text-sm w-5 shrink-0">{ch.label}.</span>
                <span className="text-sm flex-1">{ch.text}</span>
                {isAnswered && correct && <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />}
                {isAnswered && chosen && !correct && <XCircle className="w-5 h-5 text-red-500 shrink-0" />}
              </button>
            );
          })}
        </div>

        {isAnswered && (
          <div className="pt-3 border-t space-y-1.5 text-sm" style={{ borderColor: 'var(--rush-border)' }}>
            <div className="font-semibold">
              {expired
                ? `Time expired — Correct answer: ${currentMcq.correctLabel}`
                : selectedLabel === currentMcq.correctLabel
                  ? 'Correct'
                  : `Incorrect — Correct answer: ${currentMcq.correctLabel}`}
            </div>
            {currentMcq.rationale && (
              <p className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                {currentMcq.rationale}
              </p>
            )}
          </div>
        )}
      </section>

      <div className="flex justify-end">
        <button
          type="button"
          onClick={() => commitQuestionAndAdvance(selectedLabel, expired)}
          className="min-h-[46px] px-6 rounded-xl text-sm font-semibold"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          {index + 1 >= queue.length ? 'Finish & View Results' : isAnswered ? 'Next Question' : 'Skip'}
        </button>
      </div>
    </div>
  );
}
