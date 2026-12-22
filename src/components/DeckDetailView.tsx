import React, { useMemo, useState } from 'react';
import {
  Archive,
  ArrowLeft,
  BookOpen,
  Check,
  Copy,
  FolderInput,
  Layers,
  ListChecks,
  Pencil,
  Pin,
  Play,
  Plus,
  Search,
  Settings2,
  Star,
  Trash2,
  Upload,
  X,
  Zap,
} from 'lucide-react';
import type {
  CardEntity,
  CardType,
  CategoryEntity,
  CramDifficulty,
  DeckEntity,
  StudyCardFilter,
} from '../types/rush';
import { buildDeckCategorizationLabel } from '../utils/analyticsEngine';
import { resolveEffectiveCardType } from '../utils/noteCodec';
import { createUuid } from '../utils/sha256';

interface DeckDetailViewProps {
  deck: DeckEntity;
  allDecks?: DeckEntity[];
  cards: CardEntity[];
  noteCount: number;
  categories: CategoryEntity[];
  onBack: () => void;
  onOpenNotes: () => void;
  onExportDeck: () => void;
  onStartStudy: (mode: 'RECALL' | 'CRAM', filter: StudyCardFilter, cramFilter?: CramDifficulty | 'ALL') => void;
  onAddCard: (card: CardEntity) => void;
  onUpdateCard: (card: CardEntity) => void;
  onMoveCard?: (cardId: string, toDeckId: string) => void;
  onDeleteCard: (cardId: string) => void;
  onToggleFavoriteCard: (cardId: string) => void;
  onToggleFavoriteDeck: () => void;
  onTogglePinDeck: () => void;
  onToggleArchiveDeck: () => void;
  onUpdateDeck: (updated: DeckEntity) => void;
  onDeleteDeck: () => void;
}

export function DeckDetailView({
  deck,
  allDecks = [],
  cards,
  noteCount,
  categories,
  onBack,
  onOpenNotes,
  onExportDeck,
  onStartStudy,
  onAddCard,
  onUpdateCard,
  onMoveCard,
  onDeleteCard,
  onToggleFavoriteCard,
  onToggleFavoriteDeck,
  onTogglePinDeck,
  onToggleArchiveDeck,
  onUpdateDeck,
  onDeleteDeck,
}: DeckDetailViewProps) {
  const [format, setFormat] = useState<StudyCardFilter>('FLASHCARDS');
  const [cramFilter, setCramFilter] = useState<CramDifficulty | 'ALL'>('ALL');
  const [cardQuery, setCardQuery] = useState('');
  const [cardTypeFilter, setCardTypeFilter] = useState<'ALL' | 'BASIC' | 'CLOZE' | 'MULTIPLE_CHOICE'>('ALL');
  const [editingCard, setEditingCard] = useState<CardEntity | null>(null);
  const [movingCard, setMovingCard] = useState<CardEntity | null>(null);
  const [moveTargetDeckId, setMoveTargetDeckId] = useState('');
  const [showCardModal, setShowCardModal] = useState(false);
  const [showEditDeck, setShowEditDeck] = useState(false);

  const otherDecks = useMemo(
    () => allDecks.filter((d) => !d.deletedAt && d.id !== deck.id),
    [allDecks, deck.id],
  );

  const activeCategories = useMemo(
    () => categories.filter((c) => !c.deletedAt),
    [categories],
  );

  const categoryLabel = useMemo(
    () => buildDeckCategorizationLabel(deck, activeCategories),
    [deck, activeCategories],
  );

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
      newCount: cards.filter((c) => c.status === 'NEW').length,
      learningCount: cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length,
      reviewCount: cards.filter((c) => c.status === 'REVIEW').length,
      dueCount: cards.filter((c) => !c.dueAt || c.dueAt <= now).length,
    };
  }, [cards]);

  const filteredCards = useMemo(() => {
    const q = cardQuery.trim().toLowerCase();
    return cards.filter((c) => {
      const eff = resolveEffectiveCardType(c);
      if (cardTypeFilter !== 'ALL' && eff !== cardTypeFilter) return false;
      if (!q) return true;
      return (
        c.front.toLowerCase().includes(q) ||
        c.back.toLowerCase().includes(q) ||
        c.notes.toLowerCase().includes(q)
      );
    });
  }, [cardQuery, cardTypeFilter, cards]);

  const activeCount = format === 'FLASHCARDS' ? stats.flashcardCount : stats.mcqCount;

  const handleCloneCard = (card: CardEntity) => {
    const now = Date.now();
    onAddCard({
      ...card,
      id: createUuid(),
      reviewCount: 0,
      correctCount: 0,
      lapses: 0,
      status: 'NEW',
      stability: 0,
      intervalDays: 0,
      previousIntervalDays: 0,
      learningStepIndex: 0,
      lastReviewedAt: null,
      dueAt: null,
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    });
  };

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-5xl mx-auto space-y-5 pb-24">
      {/* Deck Header */}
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
            <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
              {categoryLabel}
              {deck.isPinned ? ' · Pinned' : ''}
              {deck.isArchived ? ' · Archived' : ''}
            </div>
            <h1 className="text-xl sm:text-2xl font-bold tracking-tight">{deck.title}</h1>
            {deck.description && (
              <p className="text-sm leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                {deck.description}
              </p>
            )}
            <p className="text-xs tabular-nums pt-0.5" style={{ color: 'var(--rush-on-muted)' }}>
              {stats.total} cards · {stats.newCount} New · {stats.learningCount} Learning · {stats.reviewCount} Review · {stats.dueCount} Due · {noteCount} notes
            </p>
          </div>

          <div className="flex items-center gap-1 shrink-0">
            <button
              type="button"
              onClick={onTogglePinDeck}
              aria-label={deck.isPinned ? 'Unpin deck' : 'Pin deck'}
              className="min-h-[38px] min-w-[38px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              <Pin
                className="w-4 h-4"
                style={{ color: deck.isPinned ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }}
              />
            </button>
            <button
              type="button"
              onClick={onToggleFavoriteDeck}
              aria-label={deck.isFavorite ? 'Remove from favorites' : 'Add to favorites'}
              className="min-h-[38px] min-w-[38px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              <Star
                className="w-4 h-4"
                fill={deck.isFavorite ? 'currentColor' : 'none'}
                style={{ color: deck.isFavorite ? '#d97706' : 'var(--rush-on-muted)' }}
              />
            </button>
            <button
              type="button"
              onClick={() => setShowEditDeck(true)}
              aria-label="Edit deck details"
              className="min-h-[38px] min-w-[38px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              <Settings2 className="w-4 h-4" style={{ color: 'var(--rush-on-muted)' }} />
            </button>
          </div>
        </div>

        {/* Quick actions row */}
        <div className="flex flex-wrap items-center gap-2 pt-3 border-t" style={{ borderColor: 'var(--rush-border)' }}>
          <button
            type="button"
            onClick={onOpenNotes}
            data-testid="open-deck-notes-button"
            className="min-h-[38px] inline-flex items-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            <BookOpen className="w-4 h-4" style={{ color: 'var(--rush-primary)' }} />
            <span>Deck Notes ({noteCount})</span>
          </button>
          <button
            type="button"
            onClick={onExportDeck}
            className="min-h-[38px] inline-flex items-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            <Upload className="w-4 h-4" style={{ color: 'var(--rush-primary)' }} />
            <span>Export</span>
          </button>
          <button
            type="button"
            onClick={onToggleArchiveDeck}
            className="min-h-[38px] inline-flex items-center gap-1.5 px-3 rounded-xl text-xs font-medium whitespace-nowrap"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-on-muted)' }}
          >
            <Archive className="w-3.5 h-3.5" />
            <span>{deck.isArchived ? 'Unarchive' : 'Archive'}</span>
          </button>
          <button
            type="button"
            onClick={onDeleteDeck}
            className="min-h-[38px] inline-flex items-center gap-1.5 px-3 rounded-xl text-xs font-medium whitespace-nowrap text-red-500 hover:bg-red-500/10 ml-auto"
          >
            <Trash2 className="w-3.5 h-3.5" />
            <span>Move to Trash</span>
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

        <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
          <span style={{ color: 'var(--rush-on-muted)' }}>Cram filter:</span>
          <div className="inline-flex flex-wrap items-center gap-1.5">
            {(
              [
                {
                  lvl: 'ALL' as const,
                  label: 'All',
                  activeBg: 'var(--rush-primary)',
                  activeFg: 'var(--rush-on-primary)',
                  activeBorder: 'var(--rush-primary)',
                  idleBg: 'var(--rush-surface-2)',
                  idleFg: 'var(--rush-on-muted)',
                  idleBorder: 'var(--rush-border)',
                  dot: null,
                },
                {
                  lvl: 'EASY' as const,
                  label: 'Easy',
                  activeBg: '#16834B',
                  activeFg: '#FFFFFF',
                  activeBorder: '#16834B',
                  idleBg: 'rgba(22, 131, 75, 0.14)',
                  idleFg: 'var(--rush-cram-easy-fg)',
                  idleBorder: 'rgba(22, 131, 75, 0.45)',
                  dot: '#16a34a',
                },
                {
                  lvl: 'MODERATE' as const,
                  label: 'Moderate',
                  activeBg: '#D99B16',
                  activeFg: '#1A1200',
                  activeBorder: '#D99B16',
                  idleBg: 'rgba(201, 154, 25, 0.14)',
                  idleFg: 'var(--rush-cram-moderate-fg)',
                  idleBorder: 'rgba(201, 154, 25, 0.48)',
                  dot: '#d97706',
                },
                {
                  lvl: 'DIFFICULT' as const,
                  label: 'Difficult',
                  activeBg: '#C43E43',
                  activeFg: '#FFFFFF',
                  activeBorder: '#C43E43',
                  idleBg: 'rgba(196, 62, 67, 0.14)',
                  idleFg: 'var(--rush-cram-difficult-fg)',
                  idleBorder: 'rgba(196, 62, 67, 0.45)',
                  dot: '#dc2626',
                },
              ]
            ).map((item) => {
              const selected = cramFilter === item.lvl;
              return (
                <button
                  key={item.lvl}
                  type="button"
                  aria-pressed={selected}
                  onClick={() => setCramFilter(item.lvl)}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg font-semibold border whitespace-nowrap transition-colors"
                  style={{
                    backgroundColor: selected ? item.activeBg : item.idleBg,
                    color: selected ? item.activeFg : item.idleFg,
                    borderColor: selected ? item.activeBorder : item.idleBorder,
                  }}
                >
                  {selected && item.dot ? (
                    <Check className="w-3.5 h-3.5 shrink-0" />
                  ) : item.dot ? (
                    <span
                      className="w-2 h-2 rounded-full shrink-0"
                      style={{ backgroundColor: item.dot }}
                      aria-hidden="true"
                    />
                  ) : null}
                  <span>{item.label}</span>
                </button>
              );
            })}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            disabled={activeCount === 0}
            onClick={() => onStartStudy('RECALL', format, 'ALL')}
            className="min-h-[46px] inline-flex items-center justify-center gap-2 px-4 rounded-xl text-sm font-semibold disabled:opacity-45"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            <Play className="w-4 h-4" />
            <span>Recall</span>
          </button>
          <button
            type="button"
            disabled={activeCount === 0}
            onClick={() => onStartStudy('CRAM', format, cramFilter)}
            className="min-h-[46px] inline-flex items-center justify-center gap-2 px-4 rounded-xl text-sm font-semibold disabled:opacity-45 border"
            style={{ backgroundColor: 'var(--rush-surface-2)', borderColor: 'var(--rush-border)', color: 'var(--rush-on-surface)' }}
          >
            <Zap className="w-4 h-4" />
            <span>Cram</span>
          </button>
        </div>
      </section>

      {/* Cards list */}
      <section className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2.5">
          <h2 className="text-base font-semibold tabular-nums">Cards ({filteredCards.length}/{cards.length})</h2>
          <div className="flex flex-wrap items-center gap-2">
            <div className="flex items-center gap-2 px-3 py-1.5 rounded-xl border" style={{ borderColor: 'var(--rush-border)' }}>
              <Search className="w-3.5 h-3.5 opacity-60" />
              <input
                type="text"
                value={cardQuery}
                onChange={(e) => setCardQuery(e.target.value)}
                placeholder="Search cards..."
                className="bg-transparent text-xs outline-none w-36"
              />
            </div>
            <select
              value={cardTypeFilter}
              onChange={(e) => setCardTypeFilter(e.target.value as typeof cardTypeFilter)}
              aria-label="Filter card type"
              className="px-2.5 py-1.5 rounded-xl border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="ALL">All Types</option>
              <option value="BASIC">Basic</option>
              <option value="CLOZE">Cloze</option>
              <option value="MULTIPLE_CHOICE">MCQ</option>
            </select>
            <button
              type="button"
              onClick={() => {
                setEditingCard(null);
                setShowCardModal(true);
              }}
              className="min-h-[36px] inline-flex items-center gap-1.5 px-3.5 rounded-xl text-xs font-semibold"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              <Plus className="w-4 h-4" />
              <span>Add Card</span>
            </button>
          </div>
        </div>

        <div className="space-y-2.5">
          {filteredCards.map((card) => {
            const effType = resolveEffectiveCardType(card);
            return (
              <div key={card.id} className="rounded-2xl p-4 rush-card flex items-start gap-3">
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="text-xs font-medium tabular-nums" style={{ color: 'var(--rush-primary)' }}>
                    {effType === 'MULTIPLE_CHOICE'
                      ? 'Multiple Choice'
                      : effType === 'CLOZE'
                        ? 'Cloze'
                        : 'Basic'}
                    {card.status !== 'NEW' ? ` · ${card.status.charAt(0) + card.status.slice(1).toLowerCase()}` : ''}
                    {card.cramDifficulty !== 'NONE'
                      ? ` · Cram: ${card.cramDifficulty.charAt(0) + card.cramDifficulty.slice(1).toLowerCase()}`
                      : ''}
                  </div>
                  <div className="text-sm font-medium leading-snug">{card.front}</div>
                  <div className="text-xs leading-snug" style={{ color: 'var(--rush-on-muted)' }}>
                    {card.back}
                  </div>
                </div>
                <div className="flex items-center gap-0.5 shrink-0">
                  <button
                    type="button"
                    onClick={() => onToggleFavoriteCard(card.id)}
                    aria-label={card.isFavorite ? 'Unstar card' : 'Star card'}
                    className="p-2 rounded-lg hover:opacity-75"
                  >
                    <Star
                      className="w-4 h-4"
                      fill={card.isFavorite ? 'currentColor' : 'none'}
                      style={{ color: card.isFavorite ? '#d97706' : 'var(--rush-on-muted)' }}
                    />
                  </button>
                  <button
                    type="button"
                    onClick={() => handleCloneCard(card)}
                    aria-label="Duplicate card"
                    className="p-2 rounded-lg hover:opacity-75"
                  >
                    <Copy className="w-4 h-4" style={{ color: 'var(--rush-on-muted)' }} />
                  </button>
                  {onMoveCard && otherDecks.length > 0 && (
                    <button
                      type="button"
                      onClick={() => {
                        setMovingCard(card);
                        setMoveTargetDeckId(otherDecks[0].id);
                      }}
                      aria-label="Move card to another deck"
                      title="Move to deck"
                      className="p-2 rounded-lg hover:opacity-75"
                    >
                      <FolderInput className="w-4 h-4" style={{ color: 'var(--rush-on-muted)' }} />
                    </button>
                  )}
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
          {filteredCards.length === 0 && (
            <p className="text-sm text-center py-8 rush-card rounded-2xl" style={{ color: 'var(--rush-on-muted)' }}>
              No cards match your filter.
            </p>
          )}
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

      {showEditDeck && (
        <EditDeckModal
          deck={deck}
          categories={activeCategories}
          onClose={() => setShowEditDeck(false)}
          onSave={(updated) => {
            onUpdateDeck(updated);
            setShowEditDeck(false);
          }}
        />
      )}

      {movingCard && onMoveCard && (
        <div
          className="fixed inset-0 z-50 bg-black/50 backdrop-blur-xs flex items-center justify-center p-4"
          onClick={() => setMovingCard(null)}
        >
          <form
            onClick={(e) => e.stopPropagation()}
            onSubmit={(e) => {
              e.preventDefault();
              if (!moveTargetDeckId) return;
              onMoveCard(movingCard.id, moveTargetDeckId);
              setMovingCard(null);
            }}
            className="w-full max-w-sm rounded-2xl p-5 rush-card space-y-4"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold">Move Card to Deck</h2>
              <button
                type="button"
                onClick={() => setMovingCard(null)}
                aria-label="Close move card dialog"
                className="p-1 rounded-lg hover:opacity-75"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <p className="text-xs line-clamp-2" style={{ color: 'var(--rush-on-muted)' }}>
              {movingCard.front}
            </p>
            <select
              value={moveTargetDeckId}
              onChange={(e) => setMoveTargetDeckId(e.target.value)}
              aria-label="Destination deck"
              className="w-full px-3.5 py-2.5 rounded-xl border text-sm outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              {otherDecks.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.title}
                </option>
              ))}
            </select>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setMovingCard(null)}
                className="px-4 py-2 rounded-xl text-xs font-medium"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Cancel
              </button>
              <button
                type="submit"
                className="px-4 py-2 rounded-xl text-xs font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                Move Card
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}

function EditDeckModal({
  deck,
  categories,
  onClose,
  onSave,
}: {
  deck: DeckEntity;
  categories: CategoryEntity[];
  onClose: () => void;
  onSave: (deck: DeckEntity) => void;
}) {
  const [title, setTitle] = useState(deck.title);
  const [description, setDescription] = useState(deck.description);
  const [programId, setProgramId] = useState(deck.programCategoryId ?? '');
  const [courseId, setCourseId] = useState(deck.courseCategoryId ?? '');
  const [topicId, setTopicId] = useState(deck.topicCategoryId ?? '');
  const [generalId, setGeneralId] = useState(deck.categoryId ?? '');

  const programs = categories.filter((c) => c.level === 'PROGRAM');
  const courses = categories.filter((c) => c.level === 'COURSE' && (!programId || !c.parentCategoryId || c.parentCategoryId === programId));
  const topics = categories.filter((c) => c.level === 'TOPIC' && (!courseId || !c.parentCategoryId || c.parentCategoryId === courseId));
  const generalCats = categories.filter((c) => !c.level || c.level === 'GENERAL');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!title.trim()) return;
    onSave({
      ...deck,
      title: title.trim(),
      description: description.trim(),
      programCategoryId: programId || null,
      courseCategoryId: courseId || null,
      topicCategoryId: topicId || null,
      categoryId: topicId || courseId || programId || generalId || null,
      updatedAt: Date.now(),
    });
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/50 backdrop-blur-xs flex items-center justify-center p-4">
      <form onSubmit={handleSubmit} className="w-full max-w-lg rounded-2xl p-6 rush-card space-y-4">
        <h2 className="text-lg font-bold">Edit Deck &amp; Classification</h2>

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            Title
          </label>
          <input
            type="text"
            required
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />
        </div>

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            Description
          </label>
          <textarea
            rows={2}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <div>
            <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
              Program
            </label>
            <select
              value={programId}
              onChange={(e) => {
                setProgramId(e.target.value);
                setCourseId('');
                setTopicId('');
              }}
              className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="">None</option>
              {programs.map((c) => (
                <option key={c.id} value={c.id}>{c.name}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
              Course
            </label>
            <select
              value={courseId}
              onChange={(e) => {
                setCourseId(e.target.value);
                setTopicId('');
              }}
              className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="">None</option>
              {courses.map((c) => (
                <option key={c.id} value={c.id}>{c.name}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
              Topic
            </label>
            <select
              value={topicId}
              onChange={(e) => setTopicId(e.target.value)}
              className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="">None</option>
              {topics.map((c) => (
                <option key={c.id} value={c.id}>{c.name}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
              General Category
            </label>
            <select
              value={generalId}
              onChange={(e) => setGeneralId(e.target.value)}
              className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="">None</option>
              {generalCats.map((c) => (
                <option key={c.id} value={c.id}>{c.name}</option>
              ))}
            </select>
          </div>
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
            Save Changes
          </button>
        </div>
      </form>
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
