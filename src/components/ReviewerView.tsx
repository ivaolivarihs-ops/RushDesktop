import React, { useEffect, useMemo, useState } from 'react';
import { ArrowLeft, CheckCircle2, RotateCcw, XCircle } from 'lucide-react';
import type {
  CardEntity,
  CramDifficulty,
  DeckEntity,
  FsrsParameterSetEntity,
  ReviewRating,
  StudyCardFilter,
} from '../types/rush';
import { getActiveFsrsParameterSet, previewAllFsrs6 } from '../utils/fsrsScheduler';
import { parseClozeSegments, resolveEffectiveCardType, resolveMcqMetadata } from '../utils/noteCodec';

interface ReviewerViewProps {
  deck: DeckEntity;
  cards: CardEntity[];
  mode: 'RECALL' | 'CRAM';
  filter: StudyCardFilter;
  fsrsParameterSets?: FsrsParameterSetEntity[];
  onRateCard: (cardId: string, rating: ReviewRating) => void;
  onTagCramDifficulty: (cardId: string, difficulty: CramDifficulty) => void;
  onExit: () => void;
}

export function ReviewerView({
  deck,
  cards,
  mode,
  filter,
  fsrsParameterSets,
  onRateCard,
  onTagCramDifficulty,
  onExit,
}: ReviewerViewProps) {
  const queue = useMemo(
    () =>
      cards.filter((c) => {
        const eff = resolveEffectiveCardType(c);
        return filter === 'MCQ' ? eff === 'MULTIPLE_CHOICE' : eff !== 'MULTIPLE_CHOICE';
      }),
    [cards, filter],
  );

  const [index, setIndex] = useState(0);
  const [revealed, setRevealed] = useState(false);
  const [selectedChoice, setSelectedChoice] = useState<string | null>(null);
  const [completed, setCompleted] = useState(0);

  const card = queue[index];

  const advance = () => {
    setRevealed(false);
    setSelectedChoice(null);
    setCompleted((n) => n + 1);
    setIndex((i) => i + 1);
  };

  const activeFsrs = useMemo(
    () => getActiveFsrsParameterSet(fsrsParameterSets),
    [fsrsParameterSets],
  );

  const previews = useMemo(
    () => (card && mode === 'RECALL' ? previewAllFsrs6(card, undefined, Date.now(), activeFsrs.weights) : null),
    [card, mode, activeFsrs.weights],
  );

  const effType = card ? resolveEffectiveCardType(card) : 'BASIC';
  const mcq = card && effType === 'MULTIPLE_CHOICE' ? resolveMcqMetadata(card) : null;
  const clozeSegs = card && effType === 'CLOZE' ? parseClozeSegments(card.front) : null;
  const isCorrect = mcq && selectedChoice ? selectedChoice === mcq.correctLabel : null;

  // Desktop keyboard shortcuts: Space/Enter reveal, A-H pick MCQ choice, 1-4 rate, Esc exit
  useEffect(() => {
    const handleKey = (e: KeyboardEvent) => {
      if (e.target instanceof HTMLInputElement || e.target instanceof HTMLTextAreaElement) return;
      if (e.ctrlKey || e.metaKey || e.altKey) return;
      if (e.key === 'Escape') {
        e.preventDefault();
        onExit();
        return;
      }
      if (!card) return;
      if (!revealed) {
        if (mcq) {
          const upper = e.key.toUpperCase();
          if (upper.length === 1 && mcq.choices.some((ch) => ch.label.toUpperCase() === upper)) {
            e.preventDefault();
            setSelectedChoice(upper);
            setRevealed(true);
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
          onRateCard(card.id, r);
          advance();
        }
      } else {
        const cramMap: Record<string, CramDifficulty> = {
          '1': 'EASY',
          '2': 'MODERATE',
          '3': 'DIFFICULT',
        };
        const d = cramMap[e.key];
        if (d) {
          e.preventDefault();
          onTagCramDifficulty(card.id, d);
          advance();
        }
      }
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [card, mcq, mode, onExit, onRateCard, onTagCramDifficulty, revealed]);

  if (!card || index >= queue.length) {
    return (
      <div className="px-4 py-16 max-w-lg mx-auto text-center space-y-5">
        <div className="rounded-2xl p-8 rush-card space-y-4">
          <CheckCircle2 className="w-12 h-12 mx-auto text-emerald-500" />
          <h1 className="text-xl font-bold">Session Complete</h1>
          <p className="text-sm tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            Reviewed {completed} card{completed === 1 ? '' : 's'} in {deck.title}.
          </p>
          <div className="flex justify-center gap-2.5 pt-2">
            <button
              type="button"
              onClick={() => {
                setIndex(0);
                setCompleted(0);
                setRevealed(false);
                setSelectedChoice(null);
              }}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl text-sm font-medium"
              style={{ backgroundColor: 'var(--rush-surface-2)' }}
            >
              <RotateCcw className="w-4 h-4" />
              <span>Study Again</span>
            </button>
            <button
              type="button"
              onClick={onExit}
              className="px-4 py-2.5 rounded-xl text-sm font-semibold"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              Back to Deck
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="px-4 sm:px-6 py-5 max-w-3xl mx-auto space-y-5 pb-24">
      <div className="flex items-center gap-3">
        <button
          type="button"
          onClick={onExit}
          aria-label="Exit study session"
          className="min-h-[42px] min-w-[42px] rounded-xl flex items-center justify-center hover:opacity-80"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>
        <div className="min-w-0 flex-1">
          <div className="text-sm font-semibold truncate">{deck.title}</div>
          <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            {mode === 'RECALL' ? 'Recall' : 'Cram'} · {filter === 'MCQ' ? 'Multiple Choice' : 'Flashcards'} · {index + 1} / {queue.length}
          </div>
        </div>
      </div>

      {/* Progress bar */}
      <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
        <div
          className="h-full rounded-full transition-transform origin-left"
          style={{
            backgroundColor: 'var(--rush-primary)',
            width: `${Math.round(((index + 1) / queue.length) * 100)}%`,
          }}
        />
      </div>

      {/* Card surface */}
      <div className="rounded-3xl p-6 sm:p-8 rush-card space-y-6">
        {mcq ? (
          <div className="space-y-5">
            <h2 className="text-lg sm:text-xl font-semibold leading-snug">{mcq.question}</h2>
            <div className="space-y-2.5">
              {mcq.choices.map((ch) => {
                const chosen = selectedChoice === ch.label;
                const isAnswer = ch.label === mcq.correctLabel;
                let border = 'var(--rush-border)';
                let bg = 'var(--rush-surface)';
                if (revealed) {
                  if (isAnswer) {
                    border = '#16a34a';
                    bg = 'rgba(22, 163, 74, 0.14)';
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
                      setSelectedChoice(ch.label);
                      setRevealed(true);
                    }}
                    className="w-full text-left p-4 rounded-2xl border flex items-start gap-3 transition-colors"
                    style={{ borderColor: border, backgroundColor: bg }}
                  >
                    <span className="font-semibold text-sm w-5 shrink-0">{ch.label}.</span>
                    <span className="text-sm leading-snug flex-1">{ch.text}</span>
                    {revealed && isAnswer && <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />}
                    {revealed && chosen && !isAnswer && <XCircle className="w-5 h-5 text-red-500 shrink-0" />}
                  </button>
                );
              })}
            </div>

            {revealed && (
              <div className="pt-4 border-t space-y-2.5" style={{ borderColor: 'var(--rush-border)' }}>
                <div className="text-sm font-semibold">
                  {isCorrect ? (
                    <span className="text-emerald-600 dark:text-emerald-400">Correct!</span>
                  ) : (
                    <span className="text-red-500">Incorrect — Correct answer: {mcq.correctLabel}</span>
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
        <button
          type="button"
          onClick={() => setRevealed(true)}
          className="w-full min-h-[50px] rounded-2xl text-sm font-semibold"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          Show Answer <span className="opacity-65 font-normal text-xs ml-1.5">(Space)</span>
        </button>
      ) : mode === 'RECALL' ? (
        <div className="grid grid-cols-4 gap-2">
          {(
            [
              { r: 'AGAIN', label: 'Again', key: '1', sub: previews?.AGAIN.previewLabel ?? '1m', color: '#dc2626' },
              { r: 'HARD', label: 'Hard', key: '2', sub: previews?.HARD.previewLabel ?? '6m', color: '#d97706' },
              { r: 'GOOD', label: 'Good', key: '3', sub: previews?.GOOD.previewLabel ?? '10m', color: '#16a34a' },
              { r: 'EASY', label: 'Easy', key: '4', sub: previews?.EASY.previewLabel ?? '8d', color: '#2563eb' },
            ] as { r: ReviewRating; label: string; key: string; sub: string; color: string }[]
          ).map((btn) => (
            <button
              key={btn.r}
              type="button"
              onClick={() => {
                onRateCard(card.id, btn.r);
                advance();
              }}
              className="min-h-[58px] rounded-2xl border flex flex-col items-center justify-center transition-opacity hover:opacity-85"
              style={{ borderColor: btn.color, backgroundColor: 'var(--rush-surface)' }}
            >
              <span className="text-sm font-semibold" style={{ color: btn.color }}>
                {btn.label}
              </span>
              <span className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {btn.sub} · {btn.key}
              </span>
            </button>
          ))}
        </div>
      ) : (
        <div className="grid grid-cols-3 gap-2">
          {(
            [
              { d: 'EASY', label: 'Easy', key: '1' },
              { d: 'MODERATE', label: 'Moderate', key: '2' },
              { d: 'DIFFICULT', label: 'Difficult', key: '3' },
            ] as { d: CramDifficulty; label: string; key: string }[]
          ).map((btn) => (
            <button
              key={btn.d}
              type="button"
              onClick={() => {
                onTagCramDifficulty(card.id, btn.d);
                advance();
              }}
              className="min-h-[48px] rounded-2xl text-sm font-semibold rush-card hover:opacity-85"
            >
              {btn.label} <span className="opacity-55 font-normal text-xs">({btn.key})</span>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
