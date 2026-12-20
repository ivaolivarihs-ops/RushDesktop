import React, { useMemo, useState } from 'react';
import {
  ArrowLeft,
  BookOpen,
  Download,
  Layers,
  ListChecks,
  Pencil,
  Play,
  Plus,
  Star,
  Trash2,
  Zap,
} from 'lucide-react';
import type {
  CardEntity,
  CardType,
  CategoryEntity,
  DeckEntity,
  StudyCardFilter,
} from '../types/rush';
import { resolveEffectiveCardType } from '../utils/noteCodec';
import { createUuid } from '../utils/sha256';
import { RushExportIconBadge } from './RushSurface';

interface DeckDetailViewProps {
  deck: DeckEntity;
  cards: CardEntity[];
  noteCount: number;
  category?: CategoryEntity;
  onBack: () => void;
  onOpenNotes: () => void;
  onExportDeck: () => void;
  onStartStudy: (mode: 'RECALL' | 'CRAM', filter: StudyCardFilter) => void;
  onAddCard: (card: CardEntity) => void;
  onUpdateCard: (card: CardEntity) => void;
  onDeleteCard: (cardId: string) => void;
  onToggleFavoriteDeck: () => void;
}

export function DeckDetailView({
  deck,
  cards,
  noteCount,
  category,
  onBack,
  onOpenNotes,
  onExportDeck,
  onStartStudy,
  onAddCard,
  onUpdateCard,
  onDeleteCard,
  onToggleFavoriteDeck,
}: DeckDetailViewProps) {
  const [format, setFormat] = useState<StudyCardFilter>('FLASHCARDS');
  const [editingCard, setEditingCard] = useState<CardEntity | null>(null);
  const [showCardModal, setShowCardModal] = useState(false);

  const stats = useMemo(() => {
    const flashcards = cards.filter((c) => resolveEffectiveCardType(c) !== 'MULTIPLE_CHOICE');
    const mcqs = cards.filter((c) => resolveEffectiveCardType(c) === 'MULTIPLE_CHOICE');
    const now = Date.now();
    return {
      total: cards.length,
      flashcardCount: flashcards.length,
      mcqCount: mcqs.length,
      flashcardDue: flashcards.filter((c) => !c.dueAt || c.dueAt <= now).length,
      mcqDue: mcqs.filter((c) => !c.dueAt || c.dueAt <= now).length,
    };
  }, [cards]);

  const activeCount = format === 'FLASHCARDS' ? stats.flashcardCount : stats.mcqCount;

  return (
    <div className="px-4 sm:px-6 py-6 max-w-5xl mx-auto space-y-5 pb-24">
      {/* Deck Header matching RUSH DeckDetailScreen with MenuBook notes button */}
      <div className="rounded-2xl p-5 rush-card space-y-4">
        <div className="flex items-start gap-3">
          <button
            type="button"
            onClick={onBack}
            aria-label="Back to decks"
            className="min-h-[42px] min-w-[42px] rounded-xl flex items-center justify-center hover:opacity-80 shrink-0"
          >
            <ArrowLeft className="w-5 h-5" />
          </button>

          <div className="min-w-0 flex-1 space-y-1">
            <h1 className="text-xl sm:text-2xl font-bold tracking-tight">{deck.title}</h1>
            {deck.description && (
              <p className="text-sm leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                {deck.description}
              </p>
            )}
            <p className="text-xs tabular-nums pt-0.5" style={{ color: 'var(--rush-on-muted)' }}>
              {category ? `${category.name} · ` : ''}
              {stats.total} cards · {noteCount} notes
            </p>
          </div>

          <div className="flex flex-col items-center gap-1 shrink-0">
            <button
              type="button"
              onClick={onToggleFavoriteDeck}
              aria-label={deck.isFavorite ? 'Remove from favorites' : 'Add to favorites'}
              className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              <Star
                className="w-5 h-5"
                fill={deck.isFavorite ? 'currentColor' : 'none'}
                style={{ color: deck.isFavorite ? 'var(--rush-amber)' : 'var(--rush-on-muted)' }}
              />
            </button>
          </div>
        </div>

        {/* Quick actions row */}
        <div className="flex flex-wrap items-center gap-2 pt-1 border-t" style={{ borderColor: 'var(--rush-border)' }}>
          <button
            type="button"
            onClick={onOpenNotes}
            data-testid="open-deck-notes-button"
            className="min-h-[40px] inline-flex items-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            <BookOpen className="w-4 h-4" style={{ color: 'var(--rush-primary)' }} />
            <span>Deck Notes ({noteCount})</span>
          </button>
          <button
            type="button"
            onClick={onExportDeck}
            className="min-h-[40px] inline-flex items-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            <RushExportIconBadge size={18} label="Export icon" />
            <span>Export</span>
            <Download className="w-3.5 h-3.5 opacity-70" />
          </button>
        </div>
      </div>

      {/* Two-Step Study Format Selector */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            onClick={() => setFormat('FLASHCARDS')}
            className="p-3.5 rounded-xl border text-left transition-colors"
            style={{
              backgroundColor: format === 'FLASHCARDS' ? 'var(--rush-primary-container)' : 'var(--rush-surface)',
              color: format === 'FLASHCARDS' ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
              borderColor: format === 'FLASHCARDS' ? 'var(--rush-primary)' : 'var(--rush-border)',
            }}
          >
            <div className="flex items-center gap-2 text-sm font-semibold">
              <Layers className="w-4 h-4" />
              <span>Flashcards</span>
            </div>
            <p className="text-xs tabular-nums mt-1 opacity-80">
              {stats.flashcardCount} cards · {stats.flashcardDue} due
            </p>
          </button>

          <button
            type="button"
            onClick={() => setFormat('MCQ')}
            className="p-3.5 rounded-xl border text-left transition-colors"
            style={{
              backgroundColor: format === 'MCQ' ? 'var(--rush-primary-container)' : 'var(--rush-surface)',
              color: format === 'MCQ' ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
              borderColor: format === 'MCQ' ? 'var(--rush-primary)' : 'var(--rush-border)',
            }}
          >
            <div className="flex items-center gap-2 text-sm font-semibold">
              <ListChecks className="w-4 h-4" />
              <span>Multiple Choice</span>
            </div>
            <p className="text-xs tabular-nums mt-1 opacity-80">
              {stats.mcqCount} cards · {stats.mcqDue} due
            </p>
          </button>
        </div>

        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            disabled={activeCount === 0}
            onClick={() => onStartStudy('RECALL', format)}
            className="min-h-[46px] inline-flex items-center justify-center gap-2 px-4 rounded-xl text-sm font-semibold disabled:opacity-45"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            <Play className="w-4 h-4" />
            <span>Recall</span>
          </button>
          <button
            type="button"
            disabled={activeCount === 0}
            onClick={() => onStartStudy('CRAM', format)}
            className="min-h-[46px] inline-flex items-center justify-center gap-2 px-4 rounded-xl text-sm font-semibold disabled:opacity-45"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-on-surface)' }}
          >
            <Zap className="w-4 h-4" />
            <span>Cram</span>
          </button>
        </div>
      </section>

      {/* Cards list */}
      <section className="space-y-3">
        <div className="flex items-center justify-between">
          <h2 className="text-base font-semibold tabular-nums">Cards ({cards.length})</h2>
          <button
            type="button"
            onClick={() => {
              setEditingCard(null);
              setShowCardModal(true);
            }}
            className="min-h-[38px] inline-flex items-center gap-1.5 px-3.5 rounded-xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            <Plus className="w-4 h-4" />
            <span>Add Card</span>
          </button>
        </div>

        <div className="space-y-2.5">
          {cards.map((card) => {
            const effType = resolveEffectiveCardType(card);
            return (
              <div key={card.id} className="rounded-2xl p-4 rush-card flex items-start gap-3">
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="text-xs font-medium" style={{ color: 'var(--rush-primary)' }}>
                    {effType === 'MULTIPLE_CHOICE'
                      ? 'Multiple Choice'
                      : effType === 'CLOZE'
                        ? 'Cloze'
                        : 'Basic'}
                    {card.status !== 'NEW' ? ` · ${card.status.charAt(0) + card.status.slice(1).toLowerCase()}` : ''}
                  </div>
                  <div className="text-sm font-medium leading-snug">{card.front}</div>
                  <div className="text-xs leading-snug" style={{ color: 'var(--rush-on-muted)' }}>
                    {card.back}
                  </div>
                </div>
                <div className="flex items-center gap-1 shrink-0">
                  <button
                    type="button"
                    onClick={() => {
                      setEditingCard(card);
                      setShowCardModal(true);
                    }}
                    aria-label="Edit card"
                    className="p-2 rounded-lg hover:opacity-75"
                  >
                    <Pencil className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => onDeleteCard(card.id)}
                    aria-label="Delete card"
                    className="p-2 rounded-lg text-red-500 hover:bg-red-500/10"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      </section>

      {showCardModal && (
        <CardEditorModal
          deckId={deck.id}
          categoryId={deck.categoryId}
          initialCard={editingCard}
          onClose={() => setShowCardModal(false)}
          onSave={(saved) => {
            if (editingCard) onUpdateCard(saved);
            else onAddCard(saved);
            setShowCardModal(false);
          }}
        />
      )}
    </div>
  );
}

function CardEditorModal({
  deckId,
  categoryId,
  initialCard,
  onClose,
  onSave,
}: {
  deckId: string;
  categoryId: string | null;
  initialCard: CardEntity | null;
  onClose: () => void;
  onSave: (card: CardEntity) => void;
}) {
  const [cardType, setCardType] = useState<CardType>(initialCard?.cardType ?? 'BASIC');
  const [front, setFront] = useState(initialCard?.front ?? '');
  const [back, setBack] = useState(initialCard?.back ?? '');
  const [notes, setNotes] = useState(initialCard?.notes ?? '');
  const [choices, setChoices] = useState<string[]>(() => {
    try {
      const parsed = initialCard?.typeMetadataJson ? JSON.parse(initialCard.typeMetadataJson) : null;
      if (parsed?.mcq?.choices?.length) {
        return parsed.mcq.choices.map((c: { text: string }) => c.text);
      }
    } catch {
      // ignore
    }
    return ['', '', '', ''];
  });
  const [correctIdx, setCorrectIdx] = useState(() => {
    try {
      const parsed = initialCard?.typeMetadataJson ? JSON.parse(initialCard.typeMetadataJson) : null;
      const lbl = parsed?.mcq?.correctLabel as string | undefined;
      if (lbl) return Math.max(0, lbl.charCodeAt(0) - 65);
    } catch {
      // ignore
    }
    return 0;
  });

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!front.trim()) return;
    const now = Date.now();
    const labels = ['A', 'B', 'C', 'D'];
    const mcqChoices = choices
      .map((text, idx) => ({ label: labels[idx], text: text.trim() }))
      .filter((c) => c.text.length > 0);

    const typeMetadataJson =
      cardType === 'MULTIPLE_CHOICE'
        ? JSON.stringify({
            manualOverride: true,
            mcq: {
              question: front.trim(),
              choices: mcqChoices,
              correctLabel: labels[correctIdx] || 'A',
              rationale: back.trim(),
            },
          })
        : JSON.stringify({ manualOverride: true });

    const finalBack =
      cardType === 'MULTIPLE_CHOICE' && !back.trim()
        ? `${labels[correctIdx]}. ${choices[correctIdx] || ''}`
        : back.trim();

    onSave({
      id: initialCard?.id ?? createUuid(),
      deckId,
      front: front.trim(),
      back: finalBack,
      notes: notes.trim(),
      categoryId: initialCard?.categoryId ?? categoryId,
      cardType,
      typeMetadataJson,
      isFavorite: initialCard?.isFavorite ?? false,
      cramDifficulty: initialCard?.cramDifficulty ?? 'NONE',
      cramReviewCount: initialCard?.cramReviewCount ?? 0,
      lastCramStudiedAt: initialCard?.lastCramStudiedAt ?? null,
      status: initialCard?.status ?? 'NEW',
      difficulty: initialCard?.difficulty ?? 5.0,
      stability: initialCard?.stability ?? 0,
      intervalDays: initialCard?.intervalDays ?? 0,
      previousIntervalDays: initialCard?.previousIntervalDays ?? 0,
      learningStepIndex: initialCard?.learningStepIndex ?? 0,
      reviewCount: initialCard?.reviewCount ?? 0,
      correctCount: initialCard?.correctCount ?? 0,
      lapses: initialCard?.lapses ?? 0,
      lastReviewedAt: initialCard?.lastReviewedAt ?? null,
      dueAt: initialCard?.dueAt ?? null,
      sortOrder: initialCard?.sortOrder ?? 0,
      createdAt: initialCard?.createdAt ?? now,
      updatedAt: now,
      deletedAt: null,
    });
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4">
      <form onSubmit={handleSubmit} className="w-full max-w-lg rounded-2xl p-6 space-y-4 rush-card max-h-[90vh] overflow-y-auto">
        <h2 className="text-lg font-bold">{initialCard ? 'Edit Card' : 'New Card'}</h2>

        <div className="flex gap-2">
          {(['BASIC', 'CLOZE', 'MULTIPLE_CHOICE'] as CardType[]).map((t) => (
            <button
              key={t}
              type="button"
              onClick={() => setCardType(t)}
              className="px-3 py-1.5 rounded-xl text-xs font-medium border"
              style={{
                backgroundColor: cardType === t ? 'var(--rush-primary-container)' : 'transparent',
                color: cardType === t ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                borderColor: cardType === t ? 'var(--rush-primary)' : 'var(--rush-border)',
              }}
            >
              {t === 'MULTIPLE_CHOICE' ? 'MCQ' : t === 'CLOZE' ? 'Cloze' : 'Basic'}
            </button>
          ))}
        </div>

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            {cardType === 'CLOZE' ? 'Front (use {{c1::answer::hint}})' : 'Front / Question'}
          </label>
          <textarea
            value={front}
            onChange={(e) => setFront(e.target.value)}
            rows={2}
            required
            className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />
        </div>

        {cardType === 'MULTIPLE_CHOICE' && (
          <div className="space-y-2">
            <div className="text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
              Choices (select correct answer)
            </div>
            {choices.map((val, idx) => (
              <div key={idx} className="flex items-center gap-2">
                <input
                  type="radio"
                  name="correctChoice"
                  checked={correctIdx === idx}
                  onChange={() => setCorrectIdx(idx)}
                  aria-label={`Mark choice ${String.fromCharCode(65 + idx)} correct`}
                />
                <span className="text-xs font-semibold w-4">{String.fromCharCode(65 + idx)}</span>
                <input
                  type="text"
                  value={val}
                  onChange={(e) => {
                    const next = [...choices];
                    next[idx] = e.target.value;
                    setChoices(next);
                  }}
                  placeholder={`Option ${String.fromCharCode(65 + idx)}`}
                  className="flex-1 px-3 py-1.5 rounded-lg border bg-transparent text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                />
              </div>
            ))}
          </div>
        )}

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            {cardType === 'MULTIPLE_CHOICE' ? 'Rationale / Answer Details' : 'Back / Answer'}
          </label>
          <textarea
            value={back}
            onChange={(e) => setBack(e.target.value)}
            rows={2}
            className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />
        </div>

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            Notes (optional)
          </label>
          <input
            type="text"
            value={notes}
            onChange={(e) => setNotes(e.target.value)}
            className="w-full px-3.5 py-2 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />
        </div>

        <div className="flex justify-end gap-2 pt-1">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-xl text-sm font-medium"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            Cancel
          </button>
          <button
            type="submit"
            className="px-4 py-2 rounded-xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            Save Card
          </button>
        </div>
      </form>
    </div>
  );
}
