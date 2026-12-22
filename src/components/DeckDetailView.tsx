import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Archive,
  ArrowLeft,
  BookOpen,
  Check,
  ClipboardPaste,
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
  Sparkles,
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
import {
  isSataPromptText,
  parseAnswerLabels,
  parsePastedMcq,
  resolveEffectiveCardType,
  resolveMcqMetadata,
} from '../utils/noteCodec';
import { createUuid } from '../utils/sha256';
import { AndroidDeckCard, MainDeckCard, type FormatCardStats } from './AndroidDeckCard';
import { collectDescendantDeckIds } from './DestinationPickerModal';

function computeFormatStats(cards: CardEntity[], now: number): FormatCardStats {
  return {
    total: cards.length,
    newCount: cards.filter((c) => c.status === 'NEW').length,
    learningCount: cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length,
    reviewCount: cards.filter((c) => c.status === 'REVIEW').length,
    dueCount: cards.filter((c) => !c.dueAt || c.dueAt <= now).length,
    easyCount: cards.filter((c) => c.cramDifficulty === 'EASY').length,
    moderateCount: cards.filter((c) => c.cramDifficulty === 'MODERATE').length,
    difficultCount: cards.filter((c) => c.cramDifficulty === 'DIFFICULT').length,
  };
}

interface DeckDetailViewProps {
  deck: DeckEntity;
  allDecks?: DeckEntity[];
  allCards?: CardEntity[];
  allNoteCountsByDeck?: Map<string, number>;
  cards: CardEntity[];
  noteCount: number;
  categories: CategoryEntity[];
  highlightCardId?: string | null;
  onClearHighlightCard?: () => void;
  selectedCardIds?: string[];
  onSelectCardIds?: (ids: string[]) => void;
  clipboardCardCount?: number;
  onCopyCards?: (ids: string[]) => void;
  onRequestPasteCards?: () => void;
  onRequestMoveCards?: (ids: string[]) => void;
  onRequestDeleteCards?: (ids: string[]) => void;
  onOpenSubdeck?: (deckId: string) => void;
  onOpenSubdeckNotes?: (deckId: string) => void;
  onStartSubdeckStudy?: (deckId: string, mode: 'RECALL' | 'CRAM', filter: StudyCardFilter, cramFilter?: CramDifficulty | 'ALL') => void;
  onToggleFavoriteSubdeck?: (deckId: string) => void;
  onTogglePinSubdeck?: (deckId: string) => void;
  onToggleArchiveSubdeck?: (deckId: string) => void;
  onCopySubdeck?: (deckId: string) => void;
  onRequestMoveSubdeck?: (deckId: string) => void;
  onRequestDeleteSubdeck?: (deckId: string) => void;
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
  allCards = [],
  allNoteCountsByDeck,
  cards,
  noteCount,
  categories,
  highlightCardId = null,
  onClearHighlightCard,
  selectedCardIds = [],
  onSelectCardIds,
  clipboardCardCount = 0,
  onCopyCards,
  onRequestPasteCards,
  onRequestMoveCards,
  onRequestDeleteCards,
  onOpenSubdeck,
  onOpenSubdeckNotes,
  onStartSubdeckStudy,
  onToggleFavoriteSubdeck,
  onTogglePinSubdeck,
  onToggleArchiveSubdeck,
  onCopySubdeck,
  onRequestMoveSubdeck,
  onRequestDeleteSubdeck,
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
  const [cardTypeFilter, setCardTypeFilter] = useState<'ALL' | 'BASIC' | 'CLOZE' | 'MULTIPLE_CHOICE' | 'SATA'>('ALL');
  const [editingCard, setEditingCard] = useState<CardEntity | null>(null);
  const [movingCard, setMovingCard] = useState<CardEntity | null>(null);
  const [moveTargetDeckId, setMoveTargetDeckId] = useState('');
  const [showCardModal, setShowCardModal] = useState(false);
  const [showEditDeck, setShowEditDeck] = useState(false);
  const [showQuickCategory, setShowQuickCategory] = useState(false);
  const [visibleCardLimit, setVisibleCardLimit] = useState(80);
  const [anchorCardId, setAnchorCardId] = useState<string | null>(null);
  const [activeHighlightId, setActiveHighlightId] = useState<string | null>(highlightCardId);
  const cardRowRefs = useRef<Map<string, HTMLDivElement>>(new Map());
  const selectedCardSet = useMemo(() => new Set(selectedCardIds), [selectedCardIds]);

  useEffect(() => {
    setVisibleCardLimit(80);
  }, [deck.id, cardQuery, cardTypeFilter]);

  useEffect(() => {
    if (!highlightCardId) return;
    setActiveHighlightId(highlightCardId);
    setCardQuery('');
    setCardTypeFilter('ALL');
    const idx = cards.findIndex((c) => c.id === highlightCardId);
    if (idx >= 80) {
      setVisibleCardLimit(idx + 40);
    }
    const raf = window.requestAnimationFrame(() => {
      const el = cardRowRefs.current.get(highlightCardId);
      if (el) {
        el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      }
    });
    return () => window.cancelAnimationFrame(raf);
  }, [highlightCardId, cards]);

  const otherDecks = useMemo(
    () => allDecks.filter((d) => !d.deletedAt && d.id !== deck.id),
    [allDecks, deck.id],
  );

  const childSubdecks = useMemo(
    () =>
      allDecks
        .filter((d) => !d.deletedAt && d.parentDeckId === deck.id)
        .sort((a, b) => Number(b.isPinned) - Number(a.isPinned) || a.title.localeCompare(b.title)),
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

  const activeAllDecks = useMemo(
    () => allDecks.filter((d) => !d.deletedAt),
    [allDecks],
  );

  const cardsByDeckId = useMemo(() => {
    const map = new Map<string, CardEntity[]>();
    const source = allCards.length > 0 ? allCards : cards;
    for (const c of source) {
      if (c.deletedAt) continue;
      let list = map.get(c.deckId);
      if (!list) {
        list = [];
        map.set(c.deckId, list);
      }
      list.push(c);
    }
    return map;
  }, [allCards, cards]);

  const openedDeckSummary = useMemo(() => {
    const now = Date.now();
    const subtreeIds = collectDescendantDeckIds(deck.id, activeAllDecks);
    const effectiveCards: CardEntity[] = [];
    let totalNotes = allNoteCountsByDeck ? 0 : noteCount;
    for (const id of subtreeIds) {
      const bucket = cardsByDeckId.get(id);
      if (bucket) effectiveCards.push(...bucket);
      if (allNoteCountsByDeck) totalNotes += allNoteCountsByDeck.get(id) ?? 0;
    }
    const flashcardList: CardEntity[] = [];
    const mcqList: CardEntity[] = [];
    for (const c of effectiveCards) {
      if (resolveEffectiveCardType(c) === 'MULTIPLE_CHOICE') mcqList.push(c);
      else flashcardList.push(c);
    }
    return {
      subdeckCount: Math.max(0, subtreeIds.size - 1),
      noteCount: totalNotes,
      flashcards: computeFormatStats(flashcardList, now),
      mcqs: computeFormatStats(mcqList, now),
    };
  }, [activeAllDecks, allNoteCountsByDeck, cardsByDeckId, deck.id, noteCount]);

  const subdeckSummaries = useMemo(() => {
    return childSubdecks.map((sub) => {
      const subtreeIds = collectDescendantDeckIds(sub.id, activeAllDecks);
      let totalCards = 0;
      let knownCards = 0;
      let newCards = 0;
      let learningCards = 0;
      let reviewCards = 0;
      let subNoteCount = 0;
      for (const id of subtreeIds) {
        const bucket = cardsByDeckId.get(id);
        if (bucket) {
          totalCards += bucket.length;
          for (const c of bucket) {
            if (c.status === 'NEW') newCards++;
            else if (c.status === 'LEARNING' || c.status === 'RELEARNING') learningCards++;
            else if (c.status === 'REVIEW') {
              reviewCards++;
              if (c.reviewCount > 0) knownCards++;
            }
          }
        }
        if (allNoteCountsByDeck) subNoteCount += allNoteCountsByDeck.get(id) ?? 0;
      }
      return {
        deck: sub,
        subdeckCount: Math.max(0, subtreeIds.size - 1),
        totalCards,
        knownCards,
        newCards,
        learningCards,
        reviewCards,
        noteCount: subNoteCount,
      };
    });
  }, [activeAllDecks, allNoteCountsByDeck, cardsByDeckId, childSubdecks]);

  const filteredCards = useMemo(() => {
    const q = cardQuery.trim().toLowerCase();
    return cards.filter((c) => {
      const eff = resolveEffectiveCardType(c);
      if (cardTypeFilter === 'SATA') {
        if (eff !== 'MULTIPLE_CHOICE') return false;
        const m = resolveMcqMetadata(c);
        if (!m?.isSata) return false;
      } else if (cardTypeFilter !== 'ALL' && eff !== cardTypeFilter) {
        return false;
      }
      if (!q) return true;
      return (
        c.front.toLowerCase().includes(q) ||
        c.back.toLowerCase().includes(q) ||
        c.notes.toLowerCase().includes(q)
      );
    });
  }, [cardQuery, cardTypeFilter, cards]);

  const displayedCards = useMemo(
    () => filteredCards.slice(0, visibleCardLimit),
    [filteredCards, visibleCardLimit],
  );
  const remainingCardsCount = Math.max(0, filteredCards.length - displayedCards.length);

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

  const handleCardSelectClick = (cardId: string, e: React.MouseEvent) => {
    if (!onSelectCardIds) return;
    const mod = e.ctrlKey || e.metaKey;
    if (e.shiftKey && anchorCardId) {
      const ids = filteredCards.map((c) => c.id);
      const start = ids.indexOf(anchorCardId);
      const end = ids.indexOf(cardId);
      if (start !== -1 && end !== -1) {
        const [lo, hi] = start <= end ? [start, end] : [end, start];
        const range = ids.slice(lo, hi + 1);
        const merged = mod ? Array.from(new Set([...selectedCardIds, ...range])) : range;
        onSelectCardIds(merged);
        return;
      }
    }
    if (mod) {
      if (selectedCardSet.has(cardId)) {
        onSelectCardIds(selectedCardIds.filter((id) => id !== cardId));
      } else {
        onSelectCardIds([...selectedCardIds, cardId]);
      }
      setAnchorCardId(cardId);
      return;
    }
    if (selectedCardIds.length > 0) {
      onSelectCardIds([]);
    }
  };

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-5xl mx-auto space-y-5 pb-24">
      {/* Minimal back navigation */}
      <div className="flex items-center justify-between gap-2">
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-2 text-sm font-medium hover:opacity-75 transition-opacity"
          style={{ color: 'var(--rush-on-muted)' }}
        >
          <ArrowLeft className="w-4 h-4" />
          <span>{deck.parentDeckId ? 'Back to parent deck' : 'Back to decks'}</span>
        </button>
      </div>

      {/* Opened Deck Card (matches the exact 3-state reference format) */}
      <AndroidDeckCard
        deck={deck}
        subdeckCount={openedDeckSummary.subdeckCount}
        noteCount={openedDeckSummary.noteCount}
        categoryPath={categoryLabel}
        flashcards={openedDeckSummary.flashcards}
        mcqs={openedDeckSummary.mcqs}
        isSelected={false}
        hideSelectionBadge
        onSelect={() => undefined}
        onOpen={() => undefined}
        onOpenNotes={onOpenNotes}
        onStartStudy={onStartStudy}
        onToggleFavorite={onToggleFavoriteDeck}
        onTogglePin={onTogglePinDeck}
        onToggleArchive={onToggleArchiveDeck}
        onExport={onExportDeck}
        onEdit={() => setShowEditDeck(true)}
        onClickCategory={() => setShowQuickCategory(true)}
        onCopyForMove={onCopySubdeck ? () => onCopySubdeck(deck.id) : undefined}
        onMove={onRequestMoveSubdeck ? () => onRequestMoveSubdeck(deck.id) : undefined}
        onDelete={onDeleteDeck}
      />

      {/* Subdecks (compact MainDeckCard until clicked) */}
      {subdeckSummaries.length > 0 && (
        <section className="space-y-3">
          <h2 className="text-base font-bold tabular-nums">
            Subdecks ({subdeckSummaries.length})
          </h2>
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4 items-stretch">
            {subdeckSummaries.map((info) => (
              <MainDeckCard
                key={info.deck.id}
                deck={info.deck}
                subdeckCount={info.subdeckCount}
                totalCards={info.totalCards}
                knownCards={info.knownCards}
                newCards={info.newCards}
                learningCards={info.learningCards}
                reviewCards={info.reviewCards}
                noteCount={info.noteCount}
                isSelected={false}
                onSelect={() => onOpenSubdeck?.(info.deck.id)}
                onOpen={() => onOpenSubdeck?.(info.deck.id)}
                onOpenNotes={() => onOpenSubdeckNotes?.(info.deck.id)}
                onToggleFavorite={() => onToggleFavoriteSubdeck?.(info.deck.id)}
                onTogglePin={onTogglePinSubdeck ? () => onTogglePinSubdeck(info.deck.id) : undefined}
                onToggleArchive={onToggleArchiveSubdeck ? () => onToggleArchiveSubdeck(info.deck.id) : undefined}
                onCopyForMove={onCopySubdeck ? () => onCopySubdeck(info.deck.id) : undefined}
                onMove={onRequestMoveSubdeck ? () => onRequestMoveSubdeck(info.deck.id) : undefined}
                onDelete={() => onRequestDeleteSubdeck?.(info.deck.id)}
              />
            ))}
          </div>
        </section>
      )}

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
              <option value="SATA">SATA</option>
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

        {(selectedCardIds.length > 0 || clipboardCardCount > 0) && (
          <div
            className="flex flex-wrap items-center justify-between gap-2 px-3.5 py-2.5 rounded-xl border text-xs"
            style={{
              backgroundColor: 'var(--rush-surface-2)',
              borderColor: selectedCardIds.length > 0 ? 'var(--rush-primary)' : 'var(--rush-border)',
            }}
          >
            <div className="flex items-center gap-2 font-medium tabular-nums">
              {selectedCardIds.length > 0 ? (
                <span>
                  {selectedCardIds.length} card{selectedCardIds.length === 1 ? '' : 's'} selected
                </span>
              ) : (
                <span style={{ color: 'var(--rush-on-muted)' }}>
                  {clipboardCardCount} card{clipboardCardCount === 1 ? '' : 's'} ready to paste
                </span>
              )}
              <span className="hidden sm:inline opacity-65">
                · Ctrl+Click to select · Shift+Click range · Double-click edit
              </span>
            </div>
            <div className="flex flex-wrap items-center gap-1.5">
              {selectedCardIds.length > 0 && onCopyCards && (
                <button
                  type="button"
                  onClick={() => onCopyCards(selectedCardIds)}
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg font-medium border hover:opacity-85"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface)' }}
                  title="Copy selected cards for moving (Ctrl+C)"
                >
                  <Copy className="w-3.5 h-3.5" />
                  <span>Copy</span>
                </button>
              )}
              {clipboardCardCount > 0 && onRequestPasteCards && (
                <button
                  type="button"
                  onClick={onRequestPasteCards}
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg font-semibold hover:opacity-90"
                  style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
                  title="Paste move copied cards (Ctrl+V)"
                >
                  <ClipboardPaste className="w-3.5 h-3.5" />
                  <span>Paste Move ({clipboardCardCount})</span>
                </button>
              )}
              {selectedCardIds.length > 0 && onRequestMoveCards && otherDecks.length > 0 && (
                <button
                  type="button"
                  onClick={() => onRequestMoveCards(selectedCardIds)}
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg font-medium border hover:opacity-85"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface)' }}
                >
                  <FolderInput className="w-3.5 h-3.5" />
                  <span>Move</span>
                </button>
              )}
              {selectedCardIds.length > 0 && onRequestDeleteCards && (
                <button
                  type="button"
                  onClick={() => onRequestDeleteCards(selectedCardIds)}
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg font-medium text-red-500 border border-red-500/30 hover:bg-red-500/10"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>Delete</span>
                </button>
              )}
              {selectedCardIds.length > 0 && onSelectCardIds && (
                <button
                  type="button"
                  onClick={() => onSelectCardIds([])}
                  aria-label="Clear card selection"
                  className="inline-flex items-center gap-1 px-2 py-1.5 rounded-lg hover:opacity-75"
                  style={{ color: 'var(--rush-on-muted)' }}
                >
                  <X className="w-3.5 h-3.5" />
                  <span>Clear</span>
                </button>
              )}
            </div>
          </div>
        )}

        <div className="space-y-2.5">
          {displayedCards.map((card) => {
            const effType = resolveEffectiveCardType(card);
            const mcqMeta = effType === 'MULTIPLE_CHOICE' ? resolveMcqMetadata(card) : null;
            const isSelected = selectedCardSet.has(card.id);
            const isHighlighted = activeHighlightId === card.id;
            return (
              <div
                key={card.id}
                ref={(el) => {
                  if (el) cardRowRefs.current.set(card.id, el);
                  else cardRowRefs.current.delete(card.id);
                }}
                data-card-id={card.id}
                onClick={(e) => {
                  if (isHighlighted) {
                    setActiveHighlightId(null);
                    onClearHighlightCard?.();
                  }
                  handleCardSelectClick(card.id, e);
                }}
                onDoubleClick={() => {
                  setEditingCard(card);
                  setShowCardModal(true);
                }}
                aria-selected={isSelected}
                className="rounded-2xl p-4 rush-card flex items-start gap-3 transition-all select-none cursor-pointer border-2"
                style={{
                  borderColor: isSelected
                    ? 'var(--rush-primary)'
                    : isHighlighted
                      ? 'color-mix(in srgb, var(--rush-on-surface) 75%, transparent)'
                      : 'transparent',
                  backgroundColor: isSelected
                    ? 'color-mix(in srgb, var(--rush-primary) 10%, var(--rush-surface))'
                    : isHighlighted
                      ? 'color-mix(in srgb, var(--rush-on-surface) 14%, var(--rush-surface))'
                      : undefined,
                  boxShadow: isHighlighted && !isSelected
                    ? '0 0 0 1px color-mix(in srgb, var(--rush-on-surface) 45%, transparent), 0 8px 28px color-mix(in srgb, var(--rush-on-surface) 16%, transparent)'
                    : undefined,
                }}
              >
                {onSelectCardIds && (
                  <button
                    type="button"
                    aria-label={isSelected ? 'Deselect card' : 'Select card'}
                    onClick={(e) => {
                      e.stopPropagation();
                      if (isSelected) {
                        onSelectCardIds(selectedCardIds.filter((id) => id !== card.id));
                      } else {
                        onSelectCardIds([...selectedCardIds, card.id]);
                      }
                      setAnchorCardId(card.id);
                    }}
                    className="mt-0.5 w-5 h-5 rounded-full border-2 flex items-center justify-center shrink-0 transition-colors"
                    style={{
                      borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border)',
                      backgroundColor: isSelected ? 'var(--rush-primary)' : 'transparent',
                      color: isSelected ? 'var(--rush-on-primary)' : 'transparent',
                    }}
                  >
                    {isSelected && <Check className="w-3 h-3 stroke-[3]" />}
                  </button>
                )}
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs font-medium tabular-nums">
                    <span style={{ color: 'var(--rush-primary)' }}>
                      {effType === 'MULTIPLE_CHOICE'
                        ? mcqMeta?.isSata
                          ? 'Multiple Choice · SATA'
                          : 'Multiple Choice'
                        : effType === 'CLOZE'
                          ? 'Cloze'
                          : 'Basic'}
                      {card.status !== 'NEW' ? ` · ${card.status.charAt(0) + card.status.slice(1).toLowerCase()}` : ''}
                      {card.cramDifficulty !== 'NONE'
                        ? ` · Cram: ${card.cramDifficulty.charAt(0) + card.cramDifficulty.slice(1).toLowerCase()}`
                        : ''}
                    </span>
                    {isHighlighted && (
                      <span
                        className="text-[11px] font-semibold"
                        style={{ color: 'var(--rush-on-surface)' }}
                      >
                        · Search match
                      </span>
                    )}
                  </div>
                  <div className="text-sm font-medium leading-snug">{mcqMeta ? mcqMeta.question : card.front}</div>
                  <div className="text-xs leading-snug" style={{ color: isHighlighted ? 'var(--rush-on-surface)' : 'var(--rush-on-muted)' }}>
                    {card.back}
                  </div>
                </div>
                <div className="flex items-center gap-0.5 shrink-0" onClick={(e) => e.stopPropagation()}>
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
                        if (onRequestMoveCards) {
                          onRequestMoveCards([card.id]);
                        } else {
                          setMovingCard(card);
                          setMoveTargetDeckId(otherDecks[0].id);
                        }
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
                    onClick={() => {
                      if (onRequestDeleteCards) {
                        onRequestDeleteCards([card.id]);
                      } else {
                        onDeleteCard(card.id);
                      }
                    }}
                    aria-label="Delete card"
                    className="p-2 rounded-lg text-red-500 hover:bg-red-500/10"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            );
          })}
          {remainingCardsCount > 0 && (
            <div className="pt-1 flex justify-center">
              <button
                type="button"
                onClick={() => setVisibleCardLimit((prev) => prev + 100)}
                className="px-4 py-2 rounded-xl border text-xs font-semibold tabular-nums hover:opacity-85 cursor-pointer"
                style={{ borderColor: 'var(--rush-border-strong)', backgroundColor: 'var(--rush-surface-2)' }}
              >
                Show more cards ({remainingCardsCount} remaining)
              </button>
            </div>
          )}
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

      {showQuickCategory && (
        <QuickCategoryModal
          deck={deck}
          categories={activeCategories}
          onClose={() => setShowQuickCategory(false)}
          onSave={(updated) => {
            onUpdateDeck(updated);
            setShowQuickCategory(false);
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

function QuickCategoryModal({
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
  const activeCats = useMemo(() => categories.filter((c) => !c.deletedAt), [categories]);
  const programs = useMemo(() => activeCats.filter((c) => c.level === 'PROGRAM'), [activeCats]);
  const allCourses = useMemo(() => activeCats.filter((c) => c.level === 'COURSE'), [activeCats]);
  const allTopics = useMemo(() => activeCats.filter((c) => c.level === 'TOPIC'), [activeCats]);
  const generals = useMemo(() => activeCats.filter((c) => !c.level || c.level === 'GENERAL'), [activeCats]);

  const programIds = useMemo(() => new Set(programs.map((p) => p.id)), [programs]);
  const courseIds = useMemo(() => new Set(allCourses.map((c) => c.id)), [allCourses]);

  const [programId, setProgramId] = useState(() => {
    if (deck.programCategoryId && programIds.has(deck.programCategoryId)) return deck.programCategoryId;
    if (deck.categoryId && programIds.has(deck.categoryId)) return deck.categoryId;
    return '';
  });
  const [courseId, setCourseId] = useState(() => {
    if (deck.courseCategoryId && courseIds.has(deck.courseCategoryId)) return deck.courseCategoryId;
    if (deck.categoryId && courseIds.has(deck.categoryId)) return deck.categoryId;
    return '';
  });
  const [topicId, setTopicId] = useState(() => {
    if (deck.topicCategoryId && allTopics.some((t) => t.id === deck.topicCategoryId)) return deck.topicCategoryId;
    if (deck.categoryId && allTopics.some((t) => t.id === deck.categoryId)) return deck.categoryId;
    return '';
  });
  const [generalId, setGeneralId] = useState(() => {
    if (deck.categoryId && generals.some((g) => g.id === deck.categoryId)) return deck.categoryId;
    return '';
  });

  const visibleCourses = useMemo(
    () => (programId ? allCourses.filter((c) => !c.parentCategoryId || c.parentCategoryId === programId) : allCourses),
    [allCourses, programId],
  );

  const visibleTopics = useMemo(
    () => (courseId ? allTopics.filter((t) => !t.parentCategoryId || t.parentCategoryId === courseId) : allTopics),
    [allTopics, courseId],
  );

  const handleProgramChange = (next: string) => {
    setProgramId(next);
    setGeneralId('');
    if (next && courseId) {
      const c = allCourses.find((x) => x.id === courseId);
      if (c?.parentCategoryId && c.parentCategoryId !== next) {
        setCourseId('');
        setTopicId('');
      }
    }
  };

  const handleCourseChange = (next: string) => {
    setCourseId(next);
    setGeneralId('');
    if (next) {
      const chosen = allCourses.find((c) => c.id === next);
      if (chosen?.parentCategoryId && programIds.has(chosen.parentCategoryId)) {
        setProgramId(chosen.parentCategoryId);
      }
      if (topicId) {
        const t = allTopics.find((x) => x.id === topicId);
        if (t?.parentCategoryId && t.parentCategoryId !== next) {
          setTopicId('');
        }
      }
    }
  };

  const handleTopicChange = (next: string) => {
    setTopicId(next);
    setGeneralId('');
    if (next) {
      const chosen = allTopics.find((t) => t.id === next);
      if (chosen?.parentCategoryId && courseIds.has(chosen.parentCategoryId)) {
        setCourseId(chosen.parentCategoryId);
        const parentCourse = allCourses.find((c) => c.id === chosen.parentCategoryId);
        if (parentCourse?.parentCategoryId && programIds.has(parentCourse.parentCategoryId)) {
          setProgramId(parentCourse.parentCategoryId);
        }
      }
    }
  };

  const handleGeneralChange = (next: string) => {
    setGeneralId(next);
    if (next) {
      setProgramId('');
      setCourseId('');
      setTopicId('');
    }
  };

  const handleClearAll = () => {
    setProgramId('');
    setCourseId('');
    setTopicId('');
    setGeneralId('');
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const resolvedCategoryId = generalId || topicId || courseId || programId || null;
    onSave({
      ...deck,
      programCategoryId: generalId ? null : programId || null,
      courseCategoryId: generalId ? null : courseId || null,
      topicCategoryId: generalId ? null : topicId || null,
      categoryId: resolvedCategoryId,
      updatedAt: Date.now(),
    });
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4" onClick={onClose}>
      <form
        onClick={(e) => e.stopPropagation()}
        onSubmit={handleSubmit}
        className="w-full max-w-md rounded-2xl p-6 rush-card space-y-4"
      >
        <div className="flex items-center justify-between gap-2">
          <div className="min-w-0">
            <h2 className="text-base font-bold">Change Deck Category</h2>
            <p className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              {deck.title}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close category dialog"
            className="p-1.5 rounded-lg hover:opacity-75"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="space-y-3">
          <div>
            <label htmlFor="quick-cat-program" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
              Program
            </label>
            <select
              id="quick-cat-program"
              value={programId}
              onChange={(e) => handleProgramChange(e.target.value)}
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
            <label htmlFor="quick-cat-course" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
              Course
            </label>
            <select
              id="quick-cat-course"
              value={courseId}
              onChange={(e) => handleCourseChange(e.target.value)}
              className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="">None</option>
              {visibleCourses.map((c) => (
                <option key={c.id} value={c.id}>{c.name}</option>
              ))}
            </select>
          </div>

          {allTopics.length > 0 && (
            <div>
              <label htmlFor="quick-cat-topic" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Topic
              </label>
              <select
                id="quick-cat-topic"
                value={topicId}
                onChange={(e) => handleTopicChange(e.target.value)}
                className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <option value="">None</option>
                {visibleTopics.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          )}

          {generals.length > 0 && (
            <div>
              <label htmlFor="quick-cat-general" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                General Category
              </label>
              <select
                id="quick-cat-general"
                value={generalId}
                onChange={(e) => handleGeneralChange(e.target.value)}
                className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <option value="">None (use Program/Course/Topic or Default General)</option>
                {generals.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          )}
        </div>

        <div className="flex items-center justify-between gap-2 pt-1">
          <button
            type="button"
            onClick={handleClearAll}
            className="px-3 py-2 rounded-xl text-xs font-medium hover:opacity-80"
            style={{ color: 'var(--rush-on-muted)' }}
          >
            Set to General
          </button>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onClose}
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
              Save Category
            </button>
          </div>
        </div>
      </form>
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

  const programs = useMemo(
    () => categories.filter((c) => !c.deletedAt && c.level === 'PROGRAM'),
    [categories],
  );
  const programIds = useMemo(() => new Set(programs.map((p) => p.id)), [programs]);

  const allCourses = useMemo(
    () => categories.filter((c) => !c.deletedAt && c.level === 'COURSE'),
    [categories],
  );

  // Resolve initial Program & Course cleanly from existing deck metadata
  const initialCourseId = useMemo(() => {
    if (deck.courseCategoryId && allCourses.some((c) => c.id === deck.courseCategoryId)) {
      return deck.courseCategoryId;
    }
    if (deck.categoryId && allCourses.some((c) => c.id === deck.categoryId)) {
      return deck.categoryId;
    }
    return '';
  }, [allCourses, deck.categoryId, deck.courseCategoryId]);

  const initialProgramId = useMemo(() => {
    if (deck.programCategoryId && programIds.has(deck.programCategoryId)) {
      return deck.programCategoryId;
    }
    if (initialCourseId) {
      const course = allCourses.find((c) => c.id === initialCourseId);
      if (course?.parentCategoryId && programIds.has(course.parentCategoryId)) {
        return course.parentCategoryId;
      }
    }
    if (deck.categoryId && programIds.has(deck.categoryId)) {
      return deck.categoryId;
    }
    return '';
  }, [allCourses, deck.categoryId, deck.programCategoryId, initialCourseId, programIds]);

  const [programId, setProgramId] = useState(initialProgramId);
  const [courseId, setCourseId] = useState(initialCourseId);

  const visibleCourses = useMemo(() => {
    if (!programId) return allCourses;
    return allCourses.filter((c) => !c.parentCategoryId || c.parentCategoryId === programId);
  }, [allCourses, programId]);

  const handleProgramChange = (nextProgramId: string) => {
    setProgramId(nextProgramId);
    if (nextProgramId && courseId) {
      const currentCourse = allCourses.find((c) => c.id === courseId);
      if (currentCourse?.parentCategoryId && currentCourse.parentCategoryId !== nextProgramId) {
        setCourseId('');
      }
    }
  };

  const handleCourseChange = (nextCourseId: string) => {
    setCourseId(nextCourseId);
    if (nextCourseId) {
      const chosenCourse = allCourses.find((c) => c.id === nextCourseId);
      if (chosenCourse?.parentCategoryId && programIds.has(chosenCourse.parentCategoryId)) {
        setProgramId(chosenCourse.parentCategoryId);
      }
    }
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!title.trim()) return;
    onSave({
      ...deck,
      title: title.trim(),
      description: description.trim(),
      programCategoryId: programId || null,
      courseCategoryId: courseId || null,
      // Preserve existing synced topicCategoryId untouched if already present
      topicCategoryId: deck.topicCategoryId ?? null,
      categoryId: courseId || programId || null,
      updatedAt: Date.now(),
    });
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/50 backdrop-blur-xs flex items-center justify-center p-4" onClick={onClose}>
      <form
        onClick={(e) => e.stopPropagation()}
        onSubmit={handleSubmit}
        className="w-full max-w-lg rounded-2xl p-6 rush-card space-y-4"
      >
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

        <div className="space-y-2">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label htmlFor="edit-deck-program" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Program
              </label>
              <select
                id="edit-deck-program"
                value={programId}
                onChange={(e) => handleProgramChange(e.target.value)}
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
              <label htmlFor="edit-deck-course" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Course
              </label>
              <select
                id="edit-deck-course"
                value={courseId}
                onChange={(e) => handleCourseChange(e.target.value)}
                className="w-full px-3 py-2 rounded-xl border text-xs outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <option value="">None</option>
                {visibleCourses.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          </div>
          <p className="text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
            Hierarchy: Program &rarr; Course &rarr; Decks &amp; Subdecks. Selecting a course automatically assigns its parent program.
          </p>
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

const MCQ_LABELS = ['A', 'B', 'C', 'D', 'E', 'F', 'G', 'H'] as const;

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
  const [isSata, setIsSata] = useState<boolean>(() => {
    if (!initialCard) return false;
    const resolved = resolveMcqMetadata(initialCard);
    return Boolean(resolved?.isSata);
  });
  const [front, setFront] = useState(() => {
    if (initialCard?.cardType === 'MULTIPLE_CHOICE' && initialCard?.typeMetadataJson) {
      try {
        const parsed = JSON.parse(initialCard.typeMetadataJson);
        if (parsed?.mcq?.question) return String(parsed.mcq.question);
      } catch {
        // ignore
      }
    }
    return initialCard?.front ?? '';
  });
  const [back, setBack] = useState(() => {
    if (initialCard?.cardType === 'MULTIPLE_CHOICE' && initialCard?.typeMetadataJson) {
      try {
        const parsed = JSON.parse(initialCard.typeMetadataJson);
        if (typeof parsed?.mcq?.rationale === 'string' && parsed.mcq.rationale.length > 0) {
          return parsed.mcq.rationale;
        }
      } catch {
        // ignore
      }
    }
    return initialCard?.back ?? '';
  });
  const [notes, setNotes] = useState(initialCard?.notes ?? '');
  const [pasteBox, setPasteBox] = useState('');
  const [autoDetectedRaw, setAutoDetectedRaw] = useState<string | null>(null);
  const [autoDetectedKind, setAutoDetectedKind] = useState<'MCQ' | 'SATA'>('MCQ');
  const [pasteFeedback, setPasteFeedback] = useState<string | null>(null);
  const [suppressedAutoMcq, setSuppressedAutoMcq] = useState(false);

  const [choices, setChoices] = useState<string[]>(() => {
    try {
      const parsed = initialCard?.typeMetadataJson ? JSON.parse(initialCard.typeMetadataJson) : null;
      if (Array.isArray(parsed?.mcq?.choices) && parsed.mcq.choices.length >= 2) {
        const mapped = parsed.mcq.choices.map((c: { text?: string }) => String(c?.text ?? ''));
        return mapped.slice(0, 8);
      }
    } catch {
      // ignore
    }
    return ['', '', '', ''];
  });
  const [correctIndices, setCorrectIndices] = useState<number[]>(() => {
    if (initialCard) {
      const resolved = resolveMcqMetadata(initialCard);
      if (resolved && resolved.correctLabels.length > 0) {
        const idxs = resolved.correctLabels
          .map((lbl) => lbl.charCodeAt(0) - 65)
          .filter((i) => i >= 0 && i < 8);
        if (idxs.length > 0) return idxs;
      }
    }
    return [0];
  });

  const applyParsedMcq = (raw: string, source: 'auto' | 'paste-box') => {
    const parsed = parsePastedMcq(raw);
    if (!parsed) {
      if (source === 'paste-box') {
        setPasteFeedback('Paste a question followed by consecutive options A., B., C. (up to H.).');
      }
      return false;
    }

    const nextChoices = parsed.choices.slice(0, 8).map((c) => c.text);
    while (nextChoices.length < 3) nextChoices.push('');

    setCardType('MULTIPLE_CHOICE');
    setIsSata(parsed.isSata);
    setFront(parsed.question);
    setChoices(nextChoices);
    if (parsed.correctLabels.length > 0) {
      const idxs = parsed.correctLabels
        .map((lbl) => lbl.charCodeAt(0) - 65)
        .filter((idx) => idx >= 0 && idx < nextChoices.length);
      if (idxs.length > 0) {
        setCorrectIndices(idxs);
      }
    } else if (correctIndices.every((i) => i >= nextChoices.length)) {
      setCorrectIndices([0]);
    }
    if (parsed.rationale) {
      setBack(parsed.rationale);
    }

    setAutoDetectedKind(parsed.isSata ? 'SATA' : 'MCQ');
    if (source === 'auto') {
      setAutoDetectedRaw(raw);
      setPasteFeedback(null);
    } else {
      const ansText = parsed.correctLabels.length > 0 ? ` · Answer: ${parsed.correctLabels.join(', ')}` : '';
      setPasteFeedback(
        `Parsed ${parsed.isSata ? 'SATA' : 'MCQ'} (${nextChoices.length} option${nextChoices.length === 1 ? '' : 's'}${ansText}${parsed.rationale ? ' · Rationale added' : ''}).`,
      );
      setPasteBox('');
    }
    return true;
  };

  const handleFrontChange = (val: string) => {
    setFront(val);
    if (cardType !== 'MULTIPLE_CHOICE' && !suppressedAutoMcq) {
      applyParsedMcq(val, 'auto');
    } else if (cardType === 'MULTIPLE_CHOICE' && isSataPromptText(val)) {
      setIsSata(true);
    }
  };

  const handleFrontPaste = (e: React.ClipboardEvent<HTMLTextAreaElement>) => {
    if (cardType === 'MULTIPLE_CHOICE' || suppressedAutoMcq) return;
    const pasted = e.clipboardData.getData('text');
    if (!pasted) return;
    const el = e.currentTarget;
    const start = el.selectionStart ?? front.length;
    const end = el.selectionEnd ?? front.length;
    const combined = `${front.slice(0, start)}${pasted}${front.slice(end)}`;
    if (parsePastedMcq(combined)) {
      e.preventDefault();
      applyParsedMcq(combined, 'auto');
    }
  };

  const handleBackChange = (val: string) => {
    setBack(val);
    // Auto-detect SATA when the user types/pastes multiple answer letters like "A, C, D" or "Answer: B and D"
    if (cardType === 'MULTIPLE_CHOICE') {
      const validLabels = choices.map((_, idx) => MCQ_LABELS[idx]);
      const detectedLabels = parseAnswerLabels(val, validLabels);
      if (detectedLabels.length >= 2) {
        const idxs = detectedLabels
          .map((lbl) => lbl.charCodeAt(0) - 65)
          .filter((i) => i >= 0 && i < choices.length);
        if (idxs.length >= 2) {
          setIsSata(true);
          setCorrectIndices(idxs);
        }
      }
    }
  };

  const handleRevertToBasic = () => {
    if (autoDetectedRaw !== null) {
      setFront(autoDetectedRaw);
    }
    setCardType('BASIC');
    setIsSata(false);
    setAutoDetectedRaw(null);
    setSuppressedAutoMcq(true);
  };

  const handleToggleChoiceCorrect = (idx: number) => {
    if (isSata) {
      setCorrectIndices((prev) => {
        if (prev.includes(idx)) {
          return prev.length > 1 ? prev.filter((i) => i !== idx) : prev;
        }
        return [...prev, idx].sort((a, b) => a - b);
      });
    } else {
      setCorrectIndices([idx]);
    }
  };

  const handleAddOption = () => {
    if (choices.length >= MCQ_LABELS.length) return;
    setChoices([...choices, '']);
  };

  const handleRemoveOption = (idx: number) => {
    if (choices.length <= 3) return;
    const next = choices.filter((_, i) => i !== idx);
    setChoices(next);
    setCorrectIndices((prev) => {
      const updated = prev
        .filter((i) => i !== idx)
        .map((i) => (i > idx ? i - 1 : i));
      return updated.length > 0 ? updated : [0];
    });
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmedFront = front.trim();
    if (!trimmedFront) return;
    const now = Date.now();

    const autoParsedMcq =
      cardType !== 'MULTIPLE_CHOICE' && !suppressedAutoMcq ? parsePastedMcq(trimmedFront) : null;
    const effectiveCardType: CardType = autoParsedMcq ? 'MULTIPLE_CHOICE' : cardType;

    let finalFront = trimmedFront;
    let finalBack = back.trim();
    let typeMetadataJson: string | null = null;

    if (effectiveCardType === 'MULTIPLE_CHOICE') {
      const mcqChoices = autoParsedMcq
        ? autoParsedMcq.choices.slice(0, 8).map((c, idx) => ({
            label: MCQ_LABELS[idx],
            text: c.text.trim(),
          }))
        : choices
            .map((text, idx) => ({ label: MCQ_LABELS[idx], text: text.trim() }))
            .filter((c) => c.text.length > 0);

      finalFront = autoParsedMcq ? autoParsedMcq.question.trim() || trimmedFront : trimmedFront;
      const validLabels: string[] = mcqChoices.map((c) => c.label);

      // Detect SATA/multi-answer labels from parsed text, back/answer field, or checkbox selections
      const answerLabelsFromBack = parseAnswerLabels(back.trim(), validLabels);
      let resolvedLabels: string[] = [];

      if (autoParsedMcq && autoParsedMcq.correctLabels.length > 0) {
        resolvedLabels = autoParsedMcq.correctLabels.filter((l) => validLabels.includes(l));
      } else if (answerLabelsFromBack.length >= 2) {
        resolvedLabels = answerLabelsFromBack;
      } else {
        resolvedLabels = correctIndices
          .map((i) => MCQ_LABELS[i])
          .filter((lbl): lbl is typeof MCQ_LABELS[number] => Boolean(lbl) && validLabels.includes(lbl));
        if (resolvedLabels.length === 0 && answerLabelsFromBack.length > 0) {
          resolvedLabels = answerLabelsFromBack;
        }
        if (resolvedLabels.length === 0) {
          resolvedLabels = [validLabels[0] || 'A'];
        }
      }

      const finalIsSata =
        Boolean(autoParsedMcq?.isSata) ||
        isSata ||
        resolvedLabels.length >= 2 ||
        isSataPromptText(finalFront);

      const finalCorrectLabel = finalIsSata ? resolvedLabels.join(',') : resolvedLabels[0];

      const rationaleText =
        autoParsedMcq && autoParsedMcq.rationale.trim()
          ? autoParsedMcq.rationale.trim()
          : back.trim();

      typeMetadataJson = JSON.stringify({
        manualOverride: true,
        mcq: {
          question: finalFront,
          choices: mcqChoices,
          correctLabel: finalCorrectLabel,
          correctLabels: resolvedLabels,
          isSata: finalIsSata,
          rationale: rationaleText,
        },
      });

      if (!finalBack) {
        if (rationaleText) {
          finalBack = rationaleText;
        } else if (finalIsSata) {
          finalBack = resolvedLabels
            .map((lbl) => {
              const hit = mcqChoices.find((c) => c.label === lbl);
              return hit ? `${hit.label}. ${hit.text}` : lbl;
            })
            .join('; ');
        } else {
          const hit = mcqChoices.find((c) => c.label === resolvedLabels[0]) ?? mcqChoices[0];
          finalBack = hit ? `${hit.label}. ${hit.text}` : resolvedLabels[0];
        }
      }
    } else if (suppressedAutoMcq) {
      typeMetadataJson = JSON.stringify({ manualOverride: true });
    } else {
      typeMetadataJson = null;
    }

    onSave({
      id: initialCard?.id ?? createUuid(),
      deckId,
      front: finalFront,
      back: finalBack,
      notes: notes.trim(),
      categoryId: initialCard?.categoryId ?? categoryId,
      cardType: effectiveCardType,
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

  const activeModePill = cardType === 'MULTIPLE_CHOICE' ? (isSata ? 'SATA' : 'MCQ') : cardType;

  return (
    <div className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4" onClick={onClose}>
      <form
        onClick={(e) => e.stopPropagation()}
        onSubmit={handleSubmit}
        className="w-full max-w-xl rounded-2xl p-6 space-y-4 rush-card max-h-[90vh] overflow-y-auto"
      >
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-bold">{initialCard ? 'Edit Card' : 'New Card'}</h2>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close card editor"
            className="p-1.5 rounded-lg hover:opacity-75"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex flex-wrap gap-2">
          {(
            [
              { id: 'BASIC', label: 'Basic' },
              { id: 'CLOZE', label: 'Cloze' },
              { id: 'MCQ', label: 'MCQ' },
              { id: 'SATA', label: 'SATA' },
            ] as const
          ).map((pill) => {
            const active = activeModePill === pill.id;
            return (
              <button
                key={pill.id}
                type="button"
                onClick={() => {
                  if (pill.id === 'BASIC' || pill.id === 'CLOZE') {
                    setCardType(pill.id);
                    setIsSata(false);
                    setAutoDetectedRaw(null);
                  } else if (pill.id === 'MCQ') {
                    setCardType('MULTIPLE_CHOICE');
                    setIsSata(false);
                    setCorrectIndices((prev) => (prev.length > 0 ? [prev[0]] : [0]));
                  } else {
                    setCardType('MULTIPLE_CHOICE');
                    setIsSata(true);
                  }
                }}
                className="px-3 py-1.5 rounded-xl text-xs font-medium border"
                style={{
                  backgroundColor: active ? 'var(--rush-primary-container)' : 'transparent',
                  color: active ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                  borderColor: active ? 'var(--rush-primary)' : 'var(--rush-border)',
                }}
              >
                {pill.label}
              </button>
            );
          })}
        </div>

        {autoDetectedRaw !== null && cardType === 'MULTIPLE_CHOICE' && (
          <div
            className="flex flex-wrap items-center justify-between gap-2 px-3.5 py-2.5 rounded-xl border text-xs"
            style={{
              backgroundColor: 'var(--rush-primary-container)',
              color: 'var(--rush-on-primary-container)',
              borderColor: 'var(--rush-primary)',
            }}
          >
            <div className="flex items-center gap-2 font-medium">
              <Sparkles className="w-3.5 h-3.5 shrink-0" />
              <span>
                {autoDetectedKind === 'SATA'
                  ? 'SATA (Select All That Apply) detected from answer automatically.'
                  : 'MCQ detected — switched to Multiple Choice automatically.'}
              </span>
            </div>
            <button
              type="button"
              onClick={handleRevertToBasic}
              className="px-2.5 py-1 rounded-lg font-semibold border hover:opacity-85"
              style={{ borderColor: 'currentColor', backgroundColor: 'transparent' }}
            >
              Keep as Basic
            </button>
          </div>
        )}

        {cardType === 'MULTIPLE_CHOICE' && (
          <div
            className="p-3.5 rounded-xl border space-y-2"
            style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
          >
            <div className="flex items-center justify-between gap-2">
              <label htmlFor="mcq-paste-box" className="text-xs font-semibold flex items-center gap-1.5">
                <Sparkles className="w-3.5 h-3.5" style={{ color: 'var(--rush-primary)' }} />
                <span>Paste Full {isSata ? 'SATA' : 'MCQ'} Question &amp; Options</span>
              </label>
              <button
                type="button"
                disabled={!pasteBox.trim()}
                onClick={() => applyParsedMcq(pasteBox, 'paste-box')}
                className="px-2.5 py-1 rounded-lg text-[11px] font-semibold disabled:opacity-40"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                Parse
              </button>
            </div>
            <textarea
              id="mcq-paste-box"
              rows={3}
              value={pasteBox}
              onChange={(e) => setPasteBox(e.target.value)}
              onPaste={(e) => {
                const pasted = e.clipboardData.getData('text');
                if (pasted && parsePastedMcq(pasted)) {
                  e.preventDefault();
                  applyParsedMcq(pasted, 'paste-box');
                }
              }}
              placeholder={
                isSata
                  ? 'Question (Select all that apply):\nA. Option 1\nB. Option 2\nC. Option 3\nD. Option 4\nAnswer: A, C, D\nRationale: ...'
                  : 'Question: Which nerve innervates...\nA. Option 1\nB. Option 2\nC. Option 3\nD. Option 4\nAnswer: B\nRationale: ...'
              }
              className="w-full px-3 py-2 rounded-lg border text-xs outline-none"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface)' }}
            />
            {pasteFeedback && (
              <p className="text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
                {pasteFeedback}
              </p>
            )}
          </div>
        )}

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            {cardType === 'CLOZE'
              ? 'Front (use {{c1::answer::hint}})'
              : cardType === 'MULTIPLE_CHOICE'
                ? isSata
                  ? 'Question Stem (Select All That Apply)'
                  : 'Question Stem'
                : 'Front / Question (paste an MCQ or SATA to auto-convert)'}
          </label>
          <textarea
            value={front}
            onChange={(e) => handleFrontChange(e.target.value)}
            onPaste={handleFrontPaste}
            rows={cardType === 'BASIC' ? 3 : 2}
            required
            className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />
        </div>

        {cardType === 'MULTIPLE_CHOICE' && (
          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
                {isSata
                  ? `Choices (check all correct answers · ${correctIndices.length} selected)`
                  : 'Choices (select correct answer)'}
              </span>
              {choices.length < MCQ_LABELS.length && (
                <button
                  type="button"
                  onClick={handleAddOption}
                  className="inline-flex items-center gap-1 text-[11px] font-semibold hover:opacity-80"
                  style={{ color: 'var(--rush-primary)' }}
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Add Option {MCQ_LABELS[choices.length]}</span>
                </button>
              )}
            </div>
            {choices.map((val, idx) => (
              <div key={idx} className="flex items-center gap-2">
                <input
                  type={isSata ? 'checkbox' : 'radio'}
                  name={isSata ? undefined : 'correctChoice'}
                  checked={correctIndices.includes(idx)}
                  onChange={() => handleToggleChoiceCorrect(idx)}
                  aria-label={`Mark choice ${MCQ_LABELS[idx]} correct`}
                />
                <span className="text-xs font-semibold w-4">{MCQ_LABELS[idx]}</span>
                <input
                  type="text"
                  value={val}
                  onChange={(e) => {
                    const next = [...choices];
                    next[idx] = e.target.value;
                    setChoices(next);
                  }}
                  placeholder={`Option ${MCQ_LABELS[idx]}`}
                  className="flex-1 px-3 py-1.5 rounded-lg border bg-transparent text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                />
                {choices.length > 3 && (
                  <button
                    type="button"
                    onClick={() => handleRemoveOption(idx)}
                    aria-label={`Remove option ${MCQ_LABELS[idx]}`}
                    className="p-1.5 rounded-lg hover:opacity-75"
                    style={{ color: 'var(--rush-on-muted)' }}
                  >
                    <X className="w-3.5 h-3.5" />
                  </button>
                )}
              </div>
            ))}
          </div>
        )}

        <div>
          <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
            {cardType === 'MULTIPLE_CHOICE'
              ? isSata
                ? 'Rationale / Answer Details (e.g. A, C, D)'
                : 'Rationale / Answer Details'
              : 'Back / Answer'}
          </label>
          <textarea
            value={back}
            onChange={(e) => handleBackChange(e.target.value)}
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
