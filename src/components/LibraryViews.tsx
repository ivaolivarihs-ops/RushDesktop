import React, { useMemo, useState } from 'react';
import {
  Archive,
  BookOpen,
  Check,
  ChevronDown,
  ClipboardPaste,
  Copy,
  FileText,
  Folder,
  FolderInput,
  FolderTree,
  LayoutGrid,
  List,
  Pin,
  RotateCcw,
  Search,
  Star,
  Trash2,
} from 'lucide-react';
import type {
  CramDifficulty,
  DeckEntity,
  RushCollection,
  StudyCardFilter,
} from '../types/rush';
import { buildDeckCategorizationLabel, buildDeckMetrics } from '../utils/analyticsEngine';
import { MainDeckCard } from './AndroidDeckCard';
import { collectDescendantDeckIds } from './DestinationPickerModal';

export function AllDecksView({
  collection,
  selectedDeckIds = [],
  onSelectDeckIds,
  clipboardDeckCount = 0,
  onCopyDecks,
  onRequestPasteDecks,
  onRequestMoveDecks,
  onRequestDeleteDecks,
  onOpenDeck,
  onOpenDeckNotes,
  onStartStudy,
  onCreateDeck,
  onTogglePin,
  onToggleFavorite,
  onToggleArchive,
  onDeleteDeck,
}: {
  collection: RushCollection;
  selectedDeckIds?: string[];
  onSelectDeckIds?: (ids: string[]) => void;
  clipboardDeckCount?: number;
  onCopyDecks?: (ids: string[]) => void;
  onRequestPasteDecks?: () => void;
  onRequestMoveDecks?: (ids: string[]) => void;
  onRequestDeleteDecks?: (ids: string[]) => void;
  onOpenDeck: (deckId: string) => void;
  onOpenDeckNotes: (deckId: string) => void;
  onStartStudy?: (deckId: string, mode: 'RECALL' | 'CRAM', filter: StudyCardFilter, cramFilter?: CramDifficulty | 'ALL') => void;
  onCreateDeck: () => void;
  onTogglePin: (deckId: string) => void;
  onToggleFavorite: (deckId: string) => void;
  onToggleArchive: (deckId: string) => void;
  onDeleteDeck: (deckId: string) => void;
}) {
  const [query, setQuery] = useState('');
  const [scopeTab, setScopeTab] = useState<'ALL' | 'PINNED' | 'FAVORITES' | 'ARCHIVED'>('ALL');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [sortBy, setSortBy] = useState<'UPDATED' | 'TITLE' | 'DUE' | 'CARDS'>('UPDATED');
  const [layout, setLayout] = useState<'GRID' | 'LIST'>('GRID');
  const [anchorDeckId, setAnchorDeckId] = useState<string | null>(null);
  const selectedSet = useMemo(() => new Set(selectedDeckIds), [selectedDeckIds]);

  const activeCategories = useMemo(
    () => collection.categories.filter((c) => !c.deletedAt),
    [collection.categories],
  );
  const activeCards = useMemo(() => collection.cards.filter((c) => !c.deletedAt), [collection.cards]);
  const activeNotes = useMemo(() => collection.deckNotes.filter((n) => !n.deletedAt), [collection.deckNotes]);

  const decks = useMemo(() => {
    const q = query.trim().toLowerCase();
    const now = Date.now();
    return collection.decks
      .filter((d) => {
        if (d.deletedAt) return false;
        if (scopeTab === 'ARCHIVED') return d.isArchived;
        if (d.isArchived) return false;
        if (scopeTab === 'PINNED' && !d.isPinned) return false;
        if (scopeTab === 'FAVORITES' && !d.isFavorite) return false;
        if (
          categoryFilter &&
          d.categoryId !== categoryFilter &&
          d.programCategoryId !== categoryFilter &&
          d.courseCategoryId !== categoryFilter &&
          d.topicCategoryId !== categoryFilter
        ) {
          return false;
        }
        if (q && !d.title.toLowerCase().includes(q) && !d.description.toLowerCase().includes(q)) return false;
        return true;
      })
      .map((deck) => {
        const activeNonDeleted = collection.decks.filter((d) => !d.deletedAt);
        const subtreeIds = collectDescendantDeckIds(deck.id, activeNonDeleted);
        const cards = activeCards.filter((c) => subtreeIds.has(c.deckId));
        return {
          deck,
          cardCount: cards.length,
          knownCount: cards.filter((c) => c.reviewCount > 0 && c.status === 'REVIEW').length,
          newCount: cards.filter((c) => c.status === 'NEW').length,
          learningCount: cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length,
          reviewCount: cards.filter((c) => c.status === 'REVIEW').length,
          dueCount: cards.filter((c) => !c.dueAt || c.dueAt <= now).length,
          subdeckCount: Math.max(0, subtreeIds.size - 1),
          noteCount: activeNotes.filter((n) => subtreeIds.has(n.deckId)).length,
          categoryLabel: buildDeckCategorizationLabel(deck, activeCategories),
        };
      })
      .sort((a, b) => {
        if (sortBy === 'TITLE') return a.deck.title.localeCompare(b.deck.title);
        if (sortBy === 'DUE') return b.dueCount - a.dueCount;
        if (sortBy === 'CARDS') return b.cardCount - a.cardCount;
        return Number(b.deck.isPinned) - Number(a.deck.isPinned) || b.deck.updatedAt - a.deck.updatedAt;
      });
  }, [activeCards, activeCategories, activeNotes, categoryFilter, collection.decks, query, scopeTab, sortBy]);

  const handleDeckSelectClick = (deckId: string, e: React.MouseEvent) => {
    if (!onSelectDeckIds) {
      onOpenDeck(deckId);
      return;
    }
    const mod = e.ctrlKey || e.metaKey;
    if (e.shiftKey && anchorDeckId) {
      const ids = decks.map((item) => item.deck.id);
      const start = ids.indexOf(anchorDeckId);
      const end = ids.indexOf(deckId);
      if (start !== -1 && end !== -1) {
        const [lo, hi] = start <= end ? [start, end] : [end, start];
        const range = ids.slice(lo, hi + 1);
        onSelectDeckIds(mod ? Array.from(new Set([...selectedDeckIds, ...range])) : range);
        return;
      }
    }
    if (mod) {
      const next = selectedSet.has(deckId)
        ? selectedDeckIds.filter((id) => id !== deckId)
        : [...selectedDeckIds, deckId];
      onSelectDeckIds(next);
      setAnchorDeckId(deckId);
      return;
    }
    if (selectedDeckIds.length > 0) {
      onSelectDeckIds([]);
    }
    onOpenDeck(deckId);
  };

  const handleToggleDeckBadge = (deckId: string) => {
    if (!onSelectDeckIds) return;
    const next = selectedSet.has(deckId)
      ? selectedDeckIds.filter((id) => id !== deckId)
      : [...selectedDeckIds, deckId];
    onSelectDeckIds(next);
    setAnchorDeckId(deckId);
  };

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-6xl mx-auto space-y-5 pb-24">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">All Decks</h1>
          <p className="text-sm tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            {decks.length} shown · Filter by tier, status, or study queue.
          </p>
        </div>
        <button
          type="button"
          onClick={onCreateDeck}
          className="min-h-[40px] px-4 rounded-xl text-sm font-semibold"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          New Deck
        </button>
      </div>

      {/* Controls toolbar */}
      <div className="rounded-2xl p-4 rush-card flex flex-wrap items-center gap-3">
        <div
          className="inline-flex items-center gap-1 p-1 rounded-xl"
          style={{ backgroundColor: 'var(--rush-surface-2)' }}
        >
          {(['ALL', 'PINNED', 'FAVORITES', 'ARCHIVED'] as const).map((tab) => (
            <button
              key={tab}
              type="button"
              onClick={() => setScopeTab(tab)}
              className="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap"
              style={{
                backgroundColor: scopeTab === tab ? 'var(--rush-primary)' : 'transparent',
                color: scopeTab === tab ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
              }}
            >
              {tab.charAt(0) + tab.slice(1).toLowerCase()}
            </button>
          ))}
        </div>

        <div className="flex-1 min-w-[180px] flex items-center gap-2 px-3 py-2 rounded-xl border" style={{ borderColor: 'var(--rush-border)' }}>
          <Search className="w-4 h-4 shrink-0 opacity-60" />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Filter decks..."
            className="w-full bg-transparent text-sm outline-none"
          />
        </div>

        <select
          value={categoryFilter}
          onChange={(e) => setCategoryFilter(e.target.value)}
          aria-label="Filter by category"
          className="px-3 py-2 rounded-xl border text-xs outline-none"
          style={{ borderColor: 'var(--rush-border)' }}
        >
          <option value="">All Categories</option>
          {activeCategories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </select>

        <select
          value={sortBy}
          onChange={(e) => setSortBy(e.target.value as typeof sortBy)}
          aria-label="Sort decks"
          className="px-3 py-2 rounded-xl border text-xs outline-none"
          style={{ borderColor: 'var(--rush-border)' }}
        >
          <option value="UPDATED">Recently Updated</option>
          <option value="DUE">Most Due</option>
          <option value="CARDS">Most Cards</option>
          <option value="TITLE">Title (A–Z)</option>
        </select>

        <div className="inline-flex items-center gap-1 p-1 rounded-xl" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
          <button
            type="button"
            onClick={() => setLayout('GRID')}
            aria-label="Grid view"
            className="p-1.5 rounded-lg"
            style={{ backgroundColor: layout === 'GRID' ? 'var(--rush-primary)' : 'transparent', color: layout === 'GRID' ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)' }}
          >
            <LayoutGrid className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => setLayout('LIST')}
            aria-label="List view"
            className="p-1.5 rounded-lg"
            style={{ backgroundColor: layout === 'LIST' ? 'var(--rush-primary)' : 'transparent', color: layout === 'LIST' ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)' }}
          >
            <List className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      {(selectedDeckIds.length > 0 || clipboardDeckCount > 0) && (
        <div
          className="rounded-2xl px-4 py-2.5 rush-card flex flex-wrap items-center justify-between gap-2.5 text-xs"
          style={{ borderColor: 'var(--rush-primary)' }}
        >
          <div className="font-semibold tabular-nums">
            {selectedDeckIds.length > 0
              ? `${selectedDeckIds.length} deck${selectedDeckIds.length === 1 ? '' : 's'} selected`
              : `${clipboardDeckCount} deck${clipboardDeckCount === 1 ? '' : 's'} copied for move`}
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            {selectedDeckIds.length > 0 && onCopyDecks && (
              <button
                type="button"
                onClick={() => onCopyDecks(selectedDeckIds)}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg font-medium border"
                style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
              >
                <Copy className="w-3.5 h-3.5" />
                <span>Copy</span>
              </button>
            )}
            {clipboardDeckCount > 0 && onRequestPasteDecks && (
              <button
                type="button"
                onClick={onRequestPasteDecks}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                <ClipboardPaste className="w-3.5 h-3.5" />
                <span>Paste Move ({clipboardDeckCount})</span>
              </button>
            )}
            {selectedDeckIds.length > 0 && onRequestMoveDecks && (
              <button
                type="button"
                onClick={() => onRequestMoveDecks(selectedDeckIds)}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg font-medium border"
                style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
              >
                <FolderInput className="w-3.5 h-3.5" />
                <span>Move</span>
              </button>
            )}
            {selectedDeckIds.length > 0 && onRequestDeleteDecks && (
              <button
                type="button"
                onClick={() => onRequestDeleteDecks(selectedDeckIds)}
                className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg font-medium text-red-500 border border-red-500/40 hover:bg-red-500/10"
              >
                <Trash2 className="w-3.5 h-3.5" />
                <span>Delete</span>
              </button>
            )}
            {selectedDeckIds.length > 0 && onSelectDeckIds && (
              <button
                type="button"
                onClick={() => onSelectDeckIds([])}
                className="px-2 py-1.5 rounded-lg hover:opacity-75"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                Clear
              </button>
            )}
          </div>
        </div>
      )}

      {decks.length === 0 ? (
        <div className="rounded-2xl p-10 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          No decks match your current filters.
        </div>
      ) : layout === 'GRID' ? (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4 items-stretch">
          {decks.map(({ deck, cardCount, knownCount, newCount, learningCount, reviewCount, subdeckCount, noteCount }) => (
            <MainDeckCard
              key={deck.id}
              deck={deck}
              subdeckCount={subdeckCount}
              totalCards={cardCount}
              knownCards={knownCount}
              newCards={newCount}
              learningCards={learningCount}
              reviewCards={reviewCount}
              noteCount={noteCount}
              isSelected={selectedSet.has(deck.id)}
              showSelectionBadge={selectedDeckIds.length > 0}
              onSelect={(e) => handleDeckSelectClick(deck.id, e)}
              onToggleSelectBadge={() => handleToggleDeckBadge(deck.id)}
              onOpen={() => {
                if (selectedDeckIds.length > 0 && onSelectDeckIds) onSelectDeckIds([]);
                onOpenDeck(deck.id);
              }}
              onOpenNotes={() => onOpenDeckNotes(deck.id)}
              onToggleFavorite={() => onToggleFavorite(deck.id)}
              onTogglePin={() => onTogglePin(deck.id)}
              onToggleArchive={() => onToggleArchive(deck.id)}
              onCopyForMove={onCopyDecks ? () => onCopyDecks([deck.id]) : undefined}
              onMove={onRequestMoveDecks ? () => onRequestMoveDecks([deck.id]) : undefined}
              onDelete={() => (onRequestDeleteDecks ? onRequestDeleteDecks([deck.id]) : onDeleteDeck(deck.id))}
            />
          ))}
        </div>
      ) : (
        <div className="rounded-2xl rush-card divide-y overflow-hidden" style={{ borderColor: 'var(--rush-border)' }}>
          {decks.map(({ deck, cardCount, dueCount, noteCount, categoryLabel }) => {
            const isSel = selectedSet.has(deck.id);
            return (
              <div
                key={deck.id}
                onClick={(e) => handleDeckSelectClick(deck.id, e)}
                onDoubleClick={(e) => {
                  if ((e.target as HTMLElement).closest('button')) return;
                  onOpenDeck(deck.id);
                }}
                className="p-4 flex items-center justify-between gap-4 cursor-pointer select-none transition-colors"
                style={{
                  borderColor: 'var(--rush-border)',
                  backgroundColor: isSel
                    ? 'color-mix(in srgb, var(--rush-primary) 12%, transparent)'
                    : 'transparent',
                }}
              >
                <div className="flex items-center gap-3 min-w-0 flex-1">
                  <span
                    className="w-4 h-4 rounded-full border flex items-center justify-center shrink-0"
                    style={{
                      backgroundColor: isSel ? 'var(--rush-primary)' : 'transparent',
                      borderColor: isSel ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
                      color: isSel ? 'var(--rush-on-primary)' : 'transparent',
                    }}
                  >
                    {isSel && <Check className="w-2.5 h-2.5 stroke-[3]" />}
                  </span>
                  <div className="min-w-0 flex-1">
                    <div className="text-sm font-semibold truncate">{deck.title}</div>
                    <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                      {categoryLabel} · {cardCount} cards · {dueCount} due · {noteCount} notes
                    </div>
                  </div>
                </div>
                <div className="flex items-center gap-1 shrink-0" onClick={(e) => e.stopPropagation()}>
                  <button type="button" onClick={() => onTogglePin(deck.id)} aria-label="Pin deck" className="p-2 rounded-lg hover:opacity-75">
                    <Pin className="w-4 h-4" style={{ color: deck.isPinned ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }} />
                  </button>
                  <button type="button" onClick={() => onToggleFavorite(deck.id)} aria-label="Favorite deck" className="p-2 rounded-lg hover:opacity-75">
                    <Star className="w-4 h-4" fill={deck.isFavorite ? 'currentColor' : 'none'} style={{ color: deck.isFavorite ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }} />
                  </button>
                  {onRequestMoveDecks && (
                    <button type="button" onClick={() => onRequestMoveDecks([deck.id])} aria-label="Move deck" className="p-2 rounded-lg hover:opacity-75">
                      <FolderInput className="w-4 h-4" style={{ color: 'var(--rush-on-muted)' }} />
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => (onRequestDeleteDecks ? onRequestDeleteDecks([deck.id]) : onDeleteDeck(deck.id))}
                    aria-label="Delete deck"
                    className="p-2 rounded-lg text-red-500 hover:bg-red-500/10"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

export function FavoritesView({
  collection,
  onOpenDeck,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
}) {
  const favDecks = useMemo(
    () => collection.decks.filter((d) => !d.deletedAt && d.isFavorite),
    [collection.decks],
  );
  const favCards = useMemo(
    () => collection.cards.filter((c) => !c.deletedAt && c.isFavorite),
    [collection.cards],
  );
  const deckById = useMemo(() => new Map(collection.decks.map((d) => [d.id, d])), [collection.decks]);

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-5xl mx-auto space-y-6 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Favorites</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Starred decks and high-yield flashcards ready for quick review.
        </p>
      </div>

      <section className="space-y-3">
        <h2 className="text-base font-semibold tabular-nums">Starred Decks ({favDecks.length})</h2>
        {favDecks.length === 0 ? (
          <p className="text-sm rounded-2xl p-6 rush-card" style={{ color: 'var(--rush-on-muted)' }}>
            No starred decks yet. Click the star icon on any deck to save it here.
          </p>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {favDecks.map((d) => (
              <button
                key={d.id}
                type="button"
                onClick={() => onOpenDeck(d.id)}
                className="text-left rounded-2xl p-4 rush-card space-y-1 hover:opacity-90"
              >
                <div className="text-sm font-semibold">{d.title}</div>
                <div className="text-xs line-clamp-2" style={{ color: 'var(--rush-on-muted)' }}>
                  {d.description || 'Open deck to study'}
                </div>
              </button>
            ))}
          </div>
        )}
      </section>

      <section className="space-y-3">
        <h2 className="text-base font-semibold tabular-nums">Starred Cards ({favCards.length})</h2>
        {favCards.length === 0 ? (
          <p className="text-sm rounded-2xl p-6 rush-card" style={{ color: 'var(--rush-on-muted)' }}>
            No starred flashcards yet.
          </p>
        ) : (
          <div className="space-y-2.5">
            {favCards.map((c) => (
              <button
                key={c.id}
                type="button"
                onClick={() => onOpenDeck(c.deckId)}
                className="w-full text-left rounded-2xl p-4 rush-card space-y-1 hover:opacity-90"
              >
                <div className="text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
                  {deckById.get(c.deckId)?.title ?? 'Deck'}
                </div>
                <div className="text-sm font-medium">{c.front}</div>
                <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>{c.back}</div>
              </button>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}

export function RecentlyStudiedView({
  collection,
  onOpenDeck,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
}) {
  const recentDecks = useMemo(
    () =>
      buildDeckMetrics(collection)
        .filter((m) => m.deck.lastStudiedAt != null)
        .sort((a, b) => (b.deck.lastStudiedAt ?? 0) - (a.deck.lastStudiedAt ?? 0)),
    [collection],
  );

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-5xl mx-auto space-y-5 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Recently Studied</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Resume where you left off across desktop and synced Android sessions.
        </p>
      </div>

      {recentDecks.length === 0 ? (
        <div className="rounded-2xl p-8 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          No study sessions recorded yet.
        </div>
      ) : (
        <div className="space-y-3">
          {recentDecks.map((m) => (
            <button
              key={m.deck.id}
              type="button"
              onClick={() => onOpenDeck(m.deck.id)}
              className="w-full text-left rounded-2xl p-5 rush-card flex flex-wrap items-center justify-between gap-4 hover:opacity-90"
            >
              <div className="min-w-0 space-y-1">
                <div className="text-base font-semibold truncate">{m.deck.title}</div>
                <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                  {m.categoryLabel} · Last studied {new Date(m.deck.lastStudiedAt!).toLocaleString()}
                </div>
              </div>
              <div className="text-xs tabular-nums text-right" style={{ color: 'var(--rush-on-muted)' }}>
                <div className="font-semibold" style={{ color: 'var(--rush-on-surface)' }}>
                  {m.dueCards} due · {m.coveragePercent}% covered
                </div>
                <div>{m.newCards} New · {m.learningCards} Learning · {m.reviewCards} Review</div>
              </div>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

export type TrashItemKind = 'deck' | 'card' | 'note' | 'category';

export interface TrashItemRef {
  kind: TrashItemKind;
  id: string;
}

interface TrashEntry {
  key: string;
  kind: TrashItemKind;
  id: string;
  label: string;
  subtitle: string;
  deletedAt: number;
}

interface TrashBatch {
  batchKey: string;
  deletedAt: number;
  items: TrashEntry[];
}

export function TrashView({
  collection,
  onRestoreDeck,
  onRestoreCard,
  onRestoreCategory,
  onRestoreNote,
  onRestoreItems,
  onPurgeDeck,
  onPurgeCard,
  onPurgeCategory,
  onPurgeNote,
  onPurgeItems,
  onEmptyTrash,
}: {
  collection: RushCollection;
  onRestoreDeck: (id: string) => void;
  onRestoreCard: (id: string) => void;
  onRestoreCategory: (id: string) => void;
  onRestoreNote: (id: string) => void;
  onRestoreItems?: (items: TrashItemRef[]) => void;
  onPurgeDeck: (id: string) => void;
  onPurgeCard: (id: string) => void;
  onPurgeCategory: (id: string) => void;
  onPurgeNote: (id: string) => void;
  onPurgeItems?: (items: TrashItemRef[]) => void;
  onEmptyTrash: () => void;
}) {
  const [confirmAction, setConfirmAction] = useState<
    | { mode: 'empty' }
    | { mode: 'items'; items: TrashItemRef[]; label: string }
    | null
  >(null);
  const [expandedBatchKeys, setExpandedBatchKeys] = useState<Set<string>>(() => new Set());
  const [selectedItemKeys, setSelectedItemKeys] = useState<string[]>([]);
  const [anchorKey, setAnchorKey] = useState<string | null>(null);
  const [kindFilter, setKindFilter] = useState<'ALL' | TrashItemKind>('ALL');

  const deckTitleById = useMemo(
    () => new Map(collection.decks.map((d) => [d.id, d.title])),
    [collection.decks],
  );

  const allEntries = useMemo<TrashEntry[]>(() => {
    const out: TrashEntry[] = [];
    for (const d of collection.decks) {
      if (d.deletedAt == null) continue;
      out.push({
        key: `deck:${d.id}`,
        kind: 'deck',
        id: d.id,
        label: d.title,
        subtitle: d.parentDeckId ? `Subdeck of ${deckTitleById.get(d.parentDeckId) ?? 'deleted deck'}` : 'Deck',
        deletedAt: d.deletedAt,
      });
    }
    for (const c of collection.cards) {
      if (c.deletedAt == null) continue;
      out.push({
        key: `card:${c.id}`,
        kind: 'card',
        id: c.id,
        label: c.front || '(Untitled card)',
        subtitle: `Card · ${deckTitleById.get(c.deckId) ?? 'Deleted deck'}`,
        deletedAt: c.deletedAt,
      });
    }
    for (const n of collection.deckNotes) {
      if (n.deletedAt == null) continue;
      out.push({
        key: `note:${n.id}`,
        kind: 'note',
        id: n.id,
        label: n.title || '(Untitled note)',
        subtitle: `Note · ${deckTitleById.get(n.deckId) ?? 'Deleted deck'}`,
        deletedAt: n.deletedAt,
      });
    }
    for (const cat of collection.categories) {
      if (cat.deletedAt == null) continue;
      out.push({
        key: `category:${cat.id}`,
        kind: 'category',
        id: cat.id,
        label: cat.name,
        subtitle: `Category (${(cat.level ?? 'GENERAL').toLowerCase()})`,
        deletedAt: cat.deletedAt,
      });
    }
    return out.sort((a, b) => b.deletedAt - a.deletedAt || a.label.localeCompare(b.label));
  }, [collection.cards, collection.categories, collection.deckNotes, collection.decks, deckTitleById]);

  const filteredEntries = useMemo(
    () => (kindFilter === 'ALL' ? allEntries : allEntries.filter((e) => e.kind === kindFilter)),
    [allEntries, kindFilter],
  );

  // Group items deleted at the exact same timestamp into a deletion batch.
  // Items deleted one at a time have distinct timestamps and appear as individual batches.
  const batches = useMemo<TrashBatch[]>(() => {
    const map = new Map<string, TrashBatch>();
    for (const entry of filteredEntries) {
      const batchKey = String(entry.deletedAt);
      const existing = map.get(batchKey);
      if (existing) {
        existing.items.push(entry);
      } else {
        map.set(batchKey, { batchKey, deletedAt: entry.deletedAt, items: [entry] });
      }
    }
    return Array.from(map.values()).sort((a, b) => b.deletedAt - a.deletedAt);
  }, [filteredEntries]);

  const entryByKey = useMemo(() => new Map(allEntries.map((e) => [e.key, e])), [allEntries]);
  const selectedSet = useMemo(() => new Set(selectedItemKeys), [selectedItemKeys]);
  const validSelectedKeys = useMemo(
    () => selectedItemKeys.filter((k) => entryByKey.has(k)),
    [entryByKey, selectedItemKeys],
  );

  const flatVisibleKeys = useMemo(
    () => batches.flatMap((b) => b.items.map((i) => i.key)),
    [batches],
  );

  const toggleBatchExpand = (batchKey: string) => {
    setExpandedBatchKeys((prev) => {
      const next = new Set(prev);
      if (next.has(batchKey)) next.delete(batchKey);
      else next.add(batchKey);
      return next;
    });
  };

  const toggleBatchSelection = (batch: TrashBatch) => {
    const keys = batch.items.map((i) => i.key);
    const allSelected = keys.every((k) => selectedSet.has(k));
    setSelectedItemKeys((prev) => {
      const set = new Set(prev);
      if (allSelected) {
        for (const k of keys) set.delete(k);
      } else {
        for (const k of keys) set.add(k);
      }
      return Array.from(set);
    });
    if (keys.length > 0) setAnchorKey(keys[keys.length - 1]);
  };

  const handleItemSelect = (key: string, e: React.MouseEvent) => {
    if (e.shiftKey && anchorKey) {
      const start = flatVisibleKeys.indexOf(anchorKey);
      const end = flatVisibleKeys.indexOf(key);
      if (start !== -1 && end !== -1) {
        const [lo, hi] = start <= end ? [start, end] : [end, start];
        const range = flatVisibleKeys.slice(lo, hi + 1);
        setSelectedItemKeys((prev) =>
          e.ctrlKey || e.metaKey ? Array.from(new Set([...prev, ...range])) : range,
        );
        return;
      }
    }
    setSelectedItemKeys((prev) =>
      prev.includes(key) ? prev.filter((k) => k !== key) : [...prev, key],
    );
    setAnchorKey(key);
  };

  const restoreRefs = (refs: TrashItemRef[]) => {
    if (refs.length === 0) return;
    if (onRestoreItems) {
      onRestoreItems(refs);
    } else {
      for (const r of refs) {
        if (r.kind === 'deck') onRestoreDeck(r.id);
        else if (r.kind === 'card') onRestoreCard(r.id);
        else if (r.kind === 'note') onRestoreNote(r.id);
        else onRestoreCategory(r.id);
      }
    }
    const removed = new Set(refs.map((r) => `${r.kind}:${r.id}`));
    setSelectedItemKeys((prev) => prev.filter((k) => !removed.has(k)));
  };

  const purgeRefs = (refs: TrashItemRef[]) => {
    if (refs.length === 0) return;
    if (onPurgeItems) {
      onPurgeItems(refs);
    } else {
      for (const r of refs) {
        if (r.kind === 'deck') onPurgeDeck(r.id);
        else if (r.kind === 'card') onPurgeCard(r.id);
        else if (r.kind === 'note') onPurgeNote(r.id);
        else onPurgeCategory(r.id);
      }
    }
    const removed = new Set(refs.map((r) => `${r.kind}:${r.id}`));
    setSelectedItemKeys((prev) => prev.filter((k) => !removed.has(k)));
  };

  const summarizeBatch = (items: TrashEntry[]): string => {
    const counts = { deck: 0, card: 0, note: 0, category: 0 };
    for (const item of items) counts[item.kind]++;
    const parts: string[] = [];
    if (counts.deck) parts.push(`${counts.deck} deck${counts.deck === 1 ? '' : 's'}`);
    if (counts.card) parts.push(`${counts.card} card${counts.card === 1 ? '' : 's'}`);
    if (counts.note) parts.push(`${counts.note} note${counts.note === 1 ? '' : 's'}`);
    if (counts.category) parts.push(`${counts.category} categor${counts.category === 1 ? 'y' : 'ies'}`);
    return parts.join(' · ');
  };

  const kindIcon = (kind: TrashItemKind) => {
    if (kind === 'deck') return <Folder className="w-4 h-4 shrink-0 opacity-85" />;
    if (kind === 'note') return <BookOpen className="w-4 h-4 shrink-0 opacity-85" />;
    if (kind === 'category') return <FolderTree className="w-4 h-4 shrink-0 opacity-85" />;
    return <FileText className="w-4 h-4 shrink-0 opacity-85" />;
  };

  const total = allEntries.length;
  const counts = {
    ALL: total,
    deck: allEntries.filter((e) => e.kind === 'deck').length,
    card: allEntries.filter((e) => e.kind === 'card').length,
    note: allEntries.filter((e) => e.kind === 'note').length,
    category: allEntries.filter((e) => e.kind === 'category').length,
  };

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Trash &amp; Restore</h1>
          <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            Grouped by deletion batch. Click any batch to recover one item or the entire batch.
          </p>
        </div>
        {total > 0 && (
          <button
            type="button"
            onClick={() => setConfirmAction({ mode: 'empty' })}
            className="min-h-[38px] px-4 rounded-xl text-xs font-semibold text-red-500 border border-red-500/40 hover:bg-red-500/10"
          >
            Empty Trash ({total})
          </button>
        )}
      </div>

      {/* Type filter tabs */}
      {total > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div
            className="inline-flex flex-wrap items-center gap-1 p-1 rounded-xl"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            {(
              [
                { id: 'ALL', label: `All (${counts.ALL})` },
                { id: 'deck', label: `Decks (${counts.deck})` },
                { id: 'card', label: `Cards (${counts.card})` },
                { id: 'note', label: `Notes (${counts.note})` },
                { id: 'category', label: `Categories (${counts.category})` },
              ] as const
            ).map((tab) => (
              <button
                key={tab.id}
                type="button"
                onClick={() => setKindFilter(tab.id)}
                className="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap"
                style={{
                  backgroundColor: kindFilter === tab.id ? 'var(--rush-primary)' : 'transparent',
                  color: kindFilter === tab.id ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
                }}
              >
                {tab.label}
              </button>
            ))}
          </div>

          <button
            type="button"
            onClick={() => {
              if (validSelectedKeys.length === flatVisibleKeys.length && flatVisibleKeys.length > 0) {
                setSelectedItemKeys([]);
              } else {
                setSelectedItemKeys(flatVisibleKeys);
              }
            }}
            className="px-3 py-1.5 rounded-xl border text-xs font-medium hover:opacity-80"
            style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
          >
            {validSelectedKeys.length === flatVisibleKeys.length && flatVisibleKeys.length > 0
              ? 'Deselect All'
              : 'Select All'}
          </button>
        </div>
      )}

      {/* Multi-select bulk action bar */}
      {validSelectedKeys.length > 0 && (
        <div
          className="rounded-2xl px-4 py-2.5 rush-card flex flex-wrap items-center justify-between gap-2.5 text-xs border"
          style={{ borderColor: 'var(--rush-primary)' }}
        >
          <span className="font-semibold tabular-nums">
            {validSelectedKeys.length} item{validSelectedKeys.length === 1 ? '' : 's'} selected
          </span>
          <div className="flex flex-wrap items-center gap-1.5">
            <button
              type="button"
              onClick={() => {
                const refs = validSelectedKeys
                  .map((k) => entryByKey.get(k))
                  .filter((e): e is TrashEntry => Boolean(e))
                  .map((e) => ({ kind: e.kind, id: e.id }));
                restoreRefs(refs);
              }}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg font-semibold"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              <RotateCcw className="w-3.5 h-3.5" />
              <span>Recover Selected</span>
            </button>
            <button
              type="button"
              onClick={() => {
                const refs = validSelectedKeys
                  .map((k) => entryByKey.get(k))
                  .filter((e): e is TrashEntry => Boolean(e))
                  .map((e) => ({ kind: e.kind, id: e.id }));
                setConfirmAction({
                  mode: 'items',
                  items: refs,
                  label: `${refs.length} selected item${refs.length === 1 ? '' : 's'}`,
                });
              }}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg font-medium text-red-500 border border-red-500/40 hover:bg-red-500/10"
            >
              <Trash2 className="w-3.5 h-3.5" />
              <span>Delete Permanently</span>
            </button>
            <button
              type="button"
              onClick={() => setSelectedItemKeys([])}
              className="px-2 py-1.5 rounded-lg hover:opacity-75"
              style={{ color: 'var(--rush-on-muted)' }}
            >
              Clear
            </button>
          </div>
        </div>
      )}

      {batches.length === 0 ? (
        <div className="rounded-2xl p-10 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          {total === 0 ? 'Trash is empty.' : 'No deleted items match this filter.'}
        </div>
      ) : (
        <div className="space-y-3">
          {batches.map((batch) => {
            const isExpanded = expandedBatchKeys.has(batch.batchKey);
            const batchKeys = batch.items.map((i) => i.key);
            const selectedInBatch = batchKeys.filter((k) => selectedSet.has(k)).length;
            const allBatchSelected = selectedInBatch === batchKeys.length;
            const someBatchSelected = selectedInBatch > 0 && !allBatchSelected;
            const isSingle = batch.items.length === 1;
            const titleText = isSingle ? batch.items[0].label : `Batch · ${summarizeBatch(batch.items)}`;
            const batchRefs: TrashItemRef[] = batch.items.map((i) => ({ kind: i.kind, id: i.id }));

            return (
              <div
                key={batch.batchKey}
                className="rounded-2xl rush-card border overflow-hidden transition-colors"
                style={{
                  borderColor: selectedInBatch > 0 ? 'var(--rush-primary)' : 'var(--rush-border)',
                }}
              >
                {/* Batch Header Row */}
                <div
                  className="p-4 flex items-center gap-3 cursor-pointer select-none hover:bg-white/[0.03]"
                  onClick={(e) => {
                    if ((e.target as HTMLElement).closest('button')) return;
                    if (e.ctrlKey || e.metaKey) {
                      toggleBatchSelection(batch);
                      return;
                    }
                    toggleBatchExpand(batch.batchKey);
                  }}
                >
                  <button
                    type="button"
                    role="checkbox"
                    aria-checked={allBatchSelected ? true : someBatchSelected ? 'mixed' : false}
                    aria-label={allBatchSelected ? 'Deselect batch' : 'Select batch'}
                    onClick={(e) => {
                      e.stopPropagation();
                      toggleBatchSelection(batch);
                    }}
                    className="w-5 h-5 rounded-md border flex items-center justify-center shrink-0 transition-colors"
                    style={{
                      backgroundColor:
                        allBatchSelected || someBatchSelected ? 'var(--rush-primary)' : 'transparent',
                      borderColor:
                        allBatchSelected || someBatchSelected
                          ? 'var(--rush-primary)'
                          : 'var(--rush-border-strong)',
                      color:
                        allBatchSelected || someBatchSelected ? 'var(--rush-on-primary)' : 'transparent',
                    }}
                  >
                    {allBatchSelected && <Check className="w-3.5 h-3.5 stroke-[3]" />}
                    {someBatchSelected && <span className="w-2.5 h-0.5 rounded bg-current" />}
                  </button>

                  {isSingle ? kindIcon(batch.items[0].kind) : <Trash2 className="w-4 h-4 shrink-0 opacity-75" />}

                  <div className="min-w-0 flex-1">
                    <div className="text-sm font-semibold truncate">{titleText}</div>
                    <div className="text-[11px] tabular-nums truncate" style={{ color: 'var(--rush-on-muted)' }}>
                      {isSingle ? `${batch.items[0].subtitle} · ` : ''}
                      Deleted {new Date(batch.deletedAt).toLocaleString()}
                    </div>
                  </div>

                  <div className="flex items-center gap-1.5 shrink-0" onClick={(e) => e.stopPropagation()}>
                    <button
                      type="button"
                      onClick={() => restoreRefs(batchRefs)}
                      className="hidden sm:inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs font-medium border hover:opacity-85"
                      style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                    >
                      <RotateCcw className="w-3.5 h-3.5" />
                      <span>{isSingle ? 'Recover' : 'Recover All'}</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => toggleBatchExpand(batch.batchKey)}
                      aria-expanded={isExpanded}
                      aria-label={isExpanded ? 'Collapse batch' : 'Expand batch'}
                      className="p-1.5 rounded-lg hover:opacity-80"
                      style={{ color: 'var(--rush-on-muted)' }}
                    >
                      <ChevronDown
                        className={`w-4 h-4 transition-transform duration-200 ${isExpanded ? 'rotate-180' : ''}`}
                      />
                    </button>
                  </div>
                </div>

                {/* Expanded Batch Options: Recover One or Recover Whole Batch */}
                {isExpanded && (
                  <div
                    className="border-t p-3 space-y-2.5"
                    style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2 px-1">
                      <span className="text-xs font-medium tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                        {isSingle
                          ? 'Choose whether to recover or permanently delete this item:'
                          : `${batch.items.length} items in this batch — recover individually or all at once:`}
                      </span>
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => restoreRefs(batchRefs)}
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold"
                          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
                        >
                          <RotateCcw className="w-3.5 h-3.5" />
                          <span>{isSingle ? 'Recover' : `Recover Whole Batch (${batch.items.length})`}</span>
                        </button>
                        <button
                          type="button"
                          onClick={() =>
                            setConfirmAction({
                              mode: 'items',
                              items: batchRefs,
                              label: isSingle
                                ? `"${batch.items[0].label}"`
                                : `all ${batch.items.length} items in this batch`,
                            })
                          }
                          className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs font-medium text-red-500 border border-red-500/40 hover:bg-red-500/10"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                          <span>Delete {isSingle ? '' : 'Batch'}</span>
                        </button>
                      </div>
                    </div>

                    <div
                      className="rounded-xl border divide-y overflow-hidden"
                      style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface)' }}
                    >
                      {batch.items.map((item) => {
                        const isSel = selectedSet.has(item.key);
                        return (
                          <div
                            key={item.key}
                            onClick={(e) => {
                              if ((e.target as HTMLElement).closest('button')) return;
                              handleItemSelect(item.key, e);
                            }}
                            className="p-3 flex items-center gap-3 cursor-pointer select-none transition-colors"
                            style={{
                              borderColor: 'var(--rush-border)',
                              backgroundColor: isSel
                                ? 'color-mix(in srgb, var(--rush-primary) 10%, transparent)'
                                : 'transparent',
                            }}
                          >
                            <button
                              type="button"
                              role="checkbox"
                              aria-checked={isSel}
                              aria-label={isSel ? `Deselect ${item.label}` : `Select ${item.label}`}
                              onClick={(e) => {
                                e.stopPropagation();
                                handleItemSelect(item.key, e);
                              }}
                              className="w-4 h-4 rounded border flex items-center justify-center shrink-0"
                              style={{
                                backgroundColor: isSel ? 'var(--rush-primary)' : 'transparent',
                                borderColor: isSel ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
                                color: isSel ? 'var(--rush-on-primary)' : 'transparent',
                              }}
                            >
                              {isSel && <Check className="w-3 h-3 stroke-[3]" />}
                            </button>

                            {kindIcon(item.kind)}

                            <div className="min-w-0 flex-1">
                              <div className="text-sm font-medium truncate">{item.label}</div>
                              <div className="text-[11px] truncate" style={{ color: 'var(--rush-on-muted)' }}>
                                {item.subtitle}
                              </div>
                            </div>

                            <div className="flex items-center gap-1.5 shrink-0">
                              <button
                                type="button"
                                onClick={() => restoreRefs([{ kind: item.kind, id: item.id }])}
                                className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs font-medium border hover:opacity-85"
                                style={{ borderColor: 'var(--rush-border)' }}
                              >
                                <RotateCcw className="w-3 h-3" />
                                <span>Recover One</span>
                              </button>
                              <button
                                type="button"
                                onClick={() =>
                                  setConfirmAction({
                                    mode: 'items',
                                    items: [{ kind: item.kind, id: item.id }],
                                    label: `"${item.label}"`,
                                  })
                                }
                                className="p-1.5 rounded-lg text-red-500 hover:bg-red-500/10"
                                aria-label={`Delete ${item.label} permanently`}
                              >
                                <Trash2 className="w-3.5 h-3.5" />
                              </button>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}

      {confirmAction && (
        <div
          className="fixed inset-0 z-50 bg-black/55 flex items-center justify-center p-4"
          onClick={() => setConfirmAction(null)}
        >
          <div
            className="w-full max-w-sm rounded-2xl p-6 rush-card space-y-4"
            onClick={(e) => e.stopPropagation()}
          >
            <h3 className="text-base font-bold">
              {confirmAction.mode === 'empty' ? 'Empty Trash Permanently?' : 'Delete Permanently?'}
            </h3>
            <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
              {confirmAction.mode === 'empty'
                ? `This permanently removes ${total} item${total === 1 ? '' : 's'} from this device. This action cannot be undone.`
                : `This permanently removes ${confirmAction.label} from this device. This action cannot be undone.`}
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmAction(null)}
                className="px-4 py-2 rounded-xl text-sm font-medium border"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  if (confirmAction.mode === 'empty') {
                    onEmptyTrash();
                    setSelectedItemKeys([]);
                  } else {
                    purgeRefs(confirmAction.items);
                  }
                  setConfirmAction(null);
                }}
                className="px-4 py-2 rounded-xl text-sm font-semibold bg-red-600 text-white"
              >
                Delete Permanently
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
