import React, { useMemo, useState } from 'react';
import {
  Archive,
  BookOpen,
  LayoutGrid,
  List,
  Pin,
  RotateCcw,
  Search,
  Star,
  Trash2,
} from 'lucide-react';
import type { DeckEntity, RushCollection } from '../types/rush';
import { buildDeckCategorizationLabel, buildDeckMetrics } from '../utils/analyticsEngine';

export function AllDecksView({
  collection,
  onOpenDeck,
  onOpenDeckNotes,
  onCreateDeck,
  onTogglePin,
  onToggleFavorite,
  onToggleArchive,
  onDeleteDeck,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
  onOpenDeckNotes: (deckId: string) => void;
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
        const cards = activeCards.filter((c) => c.deckId === deck.id);
        return {
          deck,
          cardCount: cards.length,
          newCount: cards.filter((c) => c.status === 'NEW').length,
          learningCount: cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length,
          reviewCount: cards.filter((c) => c.status === 'REVIEW').length,
          dueCount: cards.filter((c) => !c.dueAt || c.dueAt <= now).length,
          noteCount: activeNotes.filter((n) => n.deckId === deck.id).length,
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
          className="px-3 py-2 rounded-xl border bg-transparent text-xs outline-none"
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
          className="px-3 py-2 rounded-xl border bg-transparent text-xs outline-none"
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

      {decks.length === 0 ? (
        <div className="rounded-2xl p-10 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          No decks match your current filters.
        </div>
      ) : layout === 'GRID' ? (
        <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
          {decks.map(({ deck, cardCount, newCount, learningCount, reviewCount, dueCount, noteCount, categoryLabel }) => (
            <div key={deck.id} className="rounded-2xl p-5 rush-card flex flex-col justify-between gap-4">
              <button type="button" onClick={() => onOpenDeck(deck.id)} className="text-left space-y-1.5 flex-1">
                <div className="text-[11px] truncate" style={{ color: 'var(--rush-on-muted)' }}>
                  {categoryLabel}{deck.isPinned ? ' · Pinned' : ''}
                </div>
                <h3 className="text-base font-bold leading-snug">{deck.title}</h3>
                {deck.description && (
                  <p className="text-xs line-clamp-2" style={{ color: 'var(--rush-on-muted)' }}>
                    {deck.description}
                  </p>
                )}
              </button>

              <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {newCount} New · {learningCount} Learning · {reviewCount} Review · {dueCount} Due
              </div>

              <div className="pt-3 border-t flex items-center justify-between gap-2" style={{ borderColor: 'var(--rush-border)' }}>
                <span className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                  {cardCount} cards · {noteCount} notes
                </span>
                <div className="flex items-center gap-1">
                  <button type="button" onClick={() => onTogglePin(deck.id)} aria-label="Pin deck" className="p-1.5 rounded-lg hover:opacity-75">
                    <Pin className="w-3.5 h-3.5" style={{ color: deck.isPinned ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }} />
                  </button>
                  <button type="button" onClick={() => onToggleFavorite(deck.id)} aria-label="Favorite deck" className="p-1.5 rounded-lg hover:opacity-75">
                    <Star className="w-3.5 h-3.5" fill={deck.isFavorite ? 'currentColor' : 'none'} style={{ color: deck.isFavorite ? '#d97706' : 'var(--rush-on-muted)' }} />
                  </button>
                  <button type="button" onClick={() => onToggleArchive(deck.id)} aria-label="Archive deck" className="p-1.5 rounded-lg hover:opacity-75">
                    <Archive className="w-3.5 h-3.5" style={{ color: deck.isArchived ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }} />
                  </button>
                  <button type="button" onClick={() => onOpenDeckNotes(deck.id)} aria-label="Deck notes" className="p-1.5 rounded-lg hover:opacity-75">
                    <BookOpen className="w-3.5 h-3.5" style={{ color: 'var(--rush-on-muted)' }} />
                  </button>
                  <button type="button" onClick={() => onDeleteDeck(deck.id)} aria-label="Move deck to trash" className="p-1.5 rounded-lg text-red-500 hover:bg-red-500/10">
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
            </div>
          ))}
        </div>
      ) : (
        <div className="rounded-2xl rush-card divide-y overflow-hidden" style={{ borderColor: 'var(--rush-border)' }}>
          {decks.map(({ deck, cardCount, dueCount, noteCount, categoryLabel }) => (
            <div key={deck.id} className="p-4 flex items-center justify-between gap-4">
              <button type="button" onClick={() => onOpenDeck(deck.id)} className="text-left min-w-0 flex-1">
                <div className="text-sm font-semibold truncate">{deck.title}</div>
                <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                  {categoryLabel} · {cardCount} cards · {dueCount} due · {noteCount} notes
                </div>
              </button>
              <div className="flex items-center gap-1 shrink-0">
                <button type="button" onClick={() => onTogglePin(deck.id)} aria-label="Pin deck" className="p-2 rounded-lg hover:opacity-75">
                  <Pin className="w-4 h-4" style={{ color: deck.isPinned ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }} />
                </button>
                <button type="button" onClick={() => onToggleFavorite(deck.id)} aria-label="Favorite deck" className="p-2 rounded-lg hover:opacity-75">
                  <Star className="w-4 h-4" fill={deck.isFavorite ? 'currentColor' : 'none'} style={{ color: deck.isFavorite ? '#d97706' : 'var(--rush-on-muted)' }} />
                </button>
                <button type="button" onClick={() => onDeleteDeck(deck.id)} aria-label="Delete deck" className="p-2 rounded-lg text-red-500 hover:bg-red-500/10">
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            </div>
          ))}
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

export function TrashView({
  collection,
  onRestoreDeck,
  onRestoreCard,
  onRestoreCategory,
  onRestoreNote,
  onPurgeDeck,
  onPurgeCard,
  onPurgeCategory,
  onPurgeNote,
  onEmptyTrash,
}: {
  collection: RushCollection;
  onRestoreDeck: (id: string) => void;
  onRestoreCard: (id: string) => void;
  onRestoreCategory: (id: string) => void;
  onRestoreNote: (id: string) => void;
  onPurgeDeck: (id: string) => void;
  onPurgeCard: (id: string) => void;
  onPurgeCategory: (id: string) => void;
  onPurgeNote: (id: string) => void;
  onEmptyTrash: () => void;
}) {
  const [confirmEmpty, setConfirmEmpty] = useState(false);

  const deletedDecks = collection.decks.filter((d) => d.deletedAt != null);
  const deletedCards = collection.cards.filter((c) => c.deletedAt != null);
  const deletedCategories = collection.categories.filter((c) => c.deletedAt != null);
  const deletedNotes = collection.deckNotes.filter((n) => n.deletedAt != null);
  const total = deletedDecks.length + deletedCards.length + deletedCategories.length + deletedNotes.length;

  const renderSection = <T extends { id: string; deletedAt: number | null }>(
    title: string,
    items: T[],
    getLabel: (item: T) => string,
    onRestore: (id: string) => void,
    onPurge: (id: string) => void,
  ) =>
    items.length > 0 && (
      <section className="space-y-2.5">
        <h2 className="text-sm font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
          {title} ({items.length})
        </h2>
        <div className="rounded-2xl rush-card divide-y" style={{ borderColor: 'var(--rush-border)' }}>
          {items.map((item) => (
            <div key={item.id} className="p-3.5 flex items-center justify-between gap-3">
              <div className="min-w-0">
                <div className="text-sm font-medium truncate">{getLabel(item)}</div>
                <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                  Deleted {item.deletedAt ? new Date(item.deletedAt).toLocaleString() : ''}
                </div>
              </div>
              <div className="flex items-center gap-1.5 shrink-0">
                <button
                  type="button"
                  onClick={() => onRestore(item.id)}
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs font-medium border"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  <RotateCcw className="w-3.5 h-3.5" />
                  <span>Restore</span>
                </button>
                <button
                  type="button"
                  onClick={() => onPurge(item.id)}
                  className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-xs font-medium text-red-500 hover:bg-red-500/10"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                  <span>Delete</span>
                </button>
              </div>
            </div>
          ))}
        </div>
      </section>
    );

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Trash &amp; Restore</h1>
          <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            Soft-deleted items remain recoverable across devices until permanently emptied.
          </p>
        </div>
        {total > 0 && (
          <button
            type="button"
            onClick={() => setConfirmEmpty(true)}
            className="min-h-[38px] px-4 rounded-xl text-xs font-semibold text-red-500 border border-red-500/40 hover:bg-red-500/10"
          >
            Empty Trash ({total})
          </button>
        )}
      </div>

      {total === 0 ? (
        <div className="rounded-2xl p-10 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Trash is empty.
        </div>
      ) : (
        <div className="space-y-5">
          {renderSection<DeckEntity>('Decks', deletedDecks, (d) => d.title, onRestoreDeck, onPurgeDeck)}
          {renderSection('Categories', deletedCategories, (c) => c.name, onRestoreCategory, onPurgeCategory)}
          {renderSection('Cards', deletedCards, (c) => c.front, onRestoreCard, onPurgeCard)}
          {renderSection('Notes', deletedNotes, (n) => n.title, onRestoreNote, onPurgeNote)}
        </div>
      )}

      {confirmEmpty && (
        <div className="fixed inset-0 z-50 bg-black/55 flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-2xl p-6 rush-card space-y-4">
            <h3 className="text-base font-bold">Empty Trash Permanently?</h3>
            <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
              This permanently removes {total} item{total === 1 ? '' : 's'} from this device. This action cannot be undone.
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setConfirmEmpty(false)}
                className="px-4 py-2 rounded-xl text-sm font-medium border"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  onEmptyTrash();
                  setConfirmEmpty(false);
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
