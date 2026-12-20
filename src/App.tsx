import React, { useCallback, useEffect, useState } from 'react';
import {
  Download,
  FolderTree,
  Home,
  Search,
  Settings,
  Upload,
} from 'lucide-react';
import { createSeedData } from './data/seedData';
import { applyThemeToDocument, getThemeByKey } from './data/themes';
import {
  WEB_PLACEHOLDER_PARAMETER_SET_ID,
  WEB_PLACEHOLDER_SCHEDULER_VERSION,
  type CardEntity,
  type CategoryEntity,
  type CramDifficulty,
  type DeckEntity,
  type DeckNoteEntity,
  type ReviewRating,
  type ReviewType,
  type Route,
  type RushCollection,
  type RushThemeKey,
} from './types/rush';
import { createUuid } from './utils/sha256';
import {
  loadCollectionFromStorage,
  saveAttachment,
  saveCollectionToStorage,
} from './utils/storage';
import { DeckDetailView } from './components/DeckDetailView';
import { DeckNotesView } from './components/DeckNotesView';
import { ExportView, ImportView } from './components/ExportImportViews';
import { ReviewerView } from './components/ReviewerView';
import { RushBrandIcon } from './components/RushSurface';
import {
  CategoriesView,
  HomeView,
  SearchView,
  SettingsView,
} from './components/SecondaryViews';

export default function App() {
  const [collection, setCollection] = useState<RushCollection | null>(null);
  const [route, setRoute] = useState<Route>({ name: 'home' });
  const [toast, setToast] = useState<string | null>(null);
  const [showCreateDeck, setShowCreateDeck] = useState(false);
  const [newDeckTitle, setNewDeckTitle] = useState('');
  const [newDeckDesc, setNewDeckDesc] = useState('');
  const [newDeckCatId, setNewDeckCatId] = useState('');

  const notify = useCallback((msg: string) => {
    setToast(msg);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(null), 3200);
    return () => clearTimeout(t);
  }, [toast]);

  // Bootstrap collection from localStorage + seed IndexedDB attachments once
  useEffect(() => {
    let active = true;
    async function init() {
      const saved = loadCollectionFromStorage();
      if (saved) {
        if (active) {
          setCollection(saved);
          applyThemeToDocument(getThemeByKey(saved.settings.themeKey));
        }
        return;
      }
      const seeded = await createSeedData();
      for (const att of seeded.attachments) {
        await saveAttachment(att);
      }
      saveCollectionToStorage(seeded.collection);
      if (active) {
        setCollection(seeded.collection);
        applyThemeToDocument(getThemeByKey(seeded.collection.settings.themeKey));
      }
    }
    init();
    return () => {
      active = false;
    };
  }, []);

  const commit = useCallback((updater: (prev: RushCollection) => RushCollection) => {
    setCollection((prev) => {
      if (!prev) return prev;
      const next = updater(prev);
      saveCollectionToStorage(next);
      return next;
    });
  }, []);

  const handleSelectTheme = (key: RushThemeKey) => {
    applyThemeToDocument(getThemeByKey(key));
    commit((prev) => ({
      ...prev,
      settings: { ...prev.settings, themeKey: key },
    }));
  };

  const handleCreateDeckSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newDeckTitle.trim()) return;
    const now = Date.now();
    const deck: DeckEntity = {
      id: createUuid(),
      title: newDeckTitle.trim(),
      description: newDeckDesc.trim(),
      categoryId: newDeckCatId || null,
      parentDeckId: null,
      isMainDeck: true,
      coverIcon: 'style',
      sourceType: 'LOCAL',
      sourceUrl: null,
      isPinned: false,
      isFavorite: false,
      isArchived: false,
      sortOrder: collection?.decks.length ?? 0,
      createdAt: now,
      updatedAt: now,
      lastStudiedAt: null,
      deletedAt: null,
    };
    commit((prev) => ({ ...prev, decks: [...prev.decks, deck] }));
    setNewDeckTitle('');
    setNewDeckDesc('');
    setNewDeckCatId('');
    setShowCreateDeck(false);
    setRoute({ name: 'deck', deckId: deck.id });
    notify(`Created "${deck.title}"`);
  };

  const handleRateCard = (cardId: string, rating: ReviewRating, reviewType: ReviewType = 'SCHEDULED') => {
    const now = Date.now();
    const day = 86_400_000;
    const mult = rating === 'AGAIN' ? 0.01 : rating === 'HARD' ? 1 : rating === 'GOOD' ? 4 : 9;
    commit((prev) => {
      const target = prev.cards.find((c) => c.id === cardId);
      if (!target) return prev;
      const nextCard: CardEntity = {
        ...target,
        status: rating === 'AGAIN' ? 'RELEARNING' : 'REVIEW',
        intervalDays: mult,
        previousIntervalDays: target.intervalDays,
        reviewCount: target.reviewCount + 1,
        correctCount: target.correctCount + (rating === 'AGAIN' ? 0 : 1),
        lapses: target.lapses + (rating === 'AGAIN' ? 1 : 0),
        lastReviewedAt: now,
        dueAt: now + mult * day,
        updatedAt: now,
      };
      return {
        ...prev,
        cards: prev.cards.map((c) => (c.id === cardId ? nextCard : c)),
        decks: prev.decks.map((d) => (d.id === target.deckId ? { ...d, lastStudiedAt: now } : d)),
        reviewHistory: [
          ...prev.reviewHistory,
          {
            id: createUuid(),
            cardId,
            deckId: target.deckId,
            rating,
            previousIntervalDays: target.intervalDays,
            newIntervalDays: mult,
            dueAt: now + mult * day,
            difficultyAfter: target.difficulty,
            stabilityAfter: Math.max(target.stability, mult),
            reviewedAt: now,
            sessionId: 'web-session',
            durationMs: 2500,
            deletedAt: null,
            reviewType,
            schedulerVersion: WEB_PLACEHOLDER_SCHEDULER_VERSION,
            parameterSetId: WEB_PLACEHOLDER_PARAMETER_SET_ID,
          },
        ],
      };
    });
  };

  const handleTagCram = (cardId: string, difficulty: CramDifficulty) => {
    const now = Date.now();
    commit((prev) => ({
      ...prev,
      cards: prev.cards.map((c) =>
        c.id === cardId
          ? {
              ...c,
              cramDifficulty: difficulty,
              cramReviewCount: c.cramReviewCount + 1,
              lastCramStudiedAt: now,
            }
          : c,
      ),
    }));
  };

  if (!collection) {
    return (
      <div className="min-h-screen flex items-center justify-center rush-backdrop text-sm">
        Loading RUSH...
      </div>
    );
  }

  const navItems: { id: Route['name']; label: string; icon: React.ReactNode }[] = [
    { id: 'home', label: 'Decks', icon: <Home className="w-4 h-4" /> },
    { id: 'categories', label: 'Categories', icon: <FolderTree className="w-4 h-4" /> },
    { id: 'search', label: 'Search', icon: <Search className="w-4 h-4" /> },
    { id: 'export', label: 'Export', icon: <Download className="w-4 h-4" /> },
    { id: 'import', label: 'Import', icon: <Upload className="w-4 h-4" /> },
    { id: 'settings', label: 'Settings', icon: <Settings className="w-4 h-4" /> },
  ];

  const isNavActive = (id: Route['name']) => {
    if (id === 'home' && (route.name === 'home' || route.name === 'deck' || route.name === 'notes' || route.name === 'review')) {
      return true;
    }
    return route.name === id;
  };

  const renderMain = () => {
    if (route.name === 'deck') {
      const deck = collection.decks.find((d) => !d.deletedAt && d.id === route.deckId);
      if (!deck) {
        return (
          <HomeView
            collection={collection}
            onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
            onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
            onCreateDeck={() => setShowCreateDeck(true)}
            onNavigate={(dest) => setRoute({ name: dest } as Route)}
          />
        );
      }
      return (
        <DeckDetailView
          deck={deck}
          cards={collection.cards.filter((c) => !c.deletedAt && c.deckId === deck.id)}
          noteCount={collection.deckNotes.filter((n) => !n.deletedAt && n.deckId === deck.id).length}
          category={collection.categories.find((c) => !c.deletedAt && c.id === deck.categoryId)}
          onBack={() => setRoute({ name: 'home' })}
          onOpenNotes={() => setRoute({ name: 'notes', deckId: deck.id })}
          onExportDeck={() => setRoute({ name: 'export', preselectedDeckId: deck.id })}
          onStartStudy={(mode, filter) => setRoute({ name: 'review', deckId: deck.id, mode, filter })}
          onAddCard={(card) => {
            commit((prev) => ({ ...prev, cards: [...prev.cards, card] }));
            notify('Card added');
          }}
          onUpdateCard={(card) => {
            commit((prev) => ({
              ...prev,
              cards: prev.cards.map((c) => (c.id === card.id ? card : c)),
            }));
            notify('Card updated');
          }}
          onDeleteCard={(cardId) => {
            commit((prev) => ({
              ...prev,
              cards: prev.cards.map((c) => (c.id === cardId ? { ...c, deletedAt: Date.now() } : c)),
            }));
            notify('Card deleted');
          }}
          onToggleFavoriteDeck={() => {
            commit((prev) => ({
              ...prev,
              decks: prev.decks.map((d) =>
                d.id === deck.id ? { ...d, isFavorite: !d.isFavorite } : d,
              ),
            }));
          }}
        />
      );
    }

    if (route.name === 'notes') {
      const deck = collection.decks.find((d) => !d.deletedAt && d.id === route.deckId);
      if (!deck) return null;
      return (
        <DeckNotesView
          deck={deck}
          notes={collection.deckNotes.filter((n) => !n.deletedAt && n.deckId === deck.id)}
          onBack={() => setRoute({ name: 'deck', deckId: deck.id })}
          onAddNote={(note: DeckNoteEntity) => {
            commit((prev) => ({ ...prev, deckNotes: [...prev.deckNotes, note] }));
          }}
          onUpdateNote={(note: DeckNoteEntity) => {
            commit((prev) => ({
              ...prev,
              deckNotes: prev.deckNotes.map((n) => (n.id === note.id ? note : n)),
            }));
          }}
          onDeleteNote={(noteId: string) => {
            commit((prev) => ({
              ...prev,
              deckNotes: prev.deckNotes.map((n) =>
                n.id === noteId ? { ...n, deletedAt: Date.now() } : n,
              ),
            }));
          }}
          onNotify={notify}
        />
      );
    }

    if (route.name === 'review') {
      const deck = collection.decks.find((d) => !d.deletedAt && d.id === route.deckId);
      if (!deck) return null;
      return (
        <ReviewerView
          deck={deck}
          cards={collection.cards.filter((c) => !c.deletedAt && c.deckId === deck.id)}
          mode={route.mode}
          filter={route.filter}
          onRateCard={(cardId, rating) =>
            handleRateCard(cardId, rating, route.mode === 'CRAM' ? 'CRAM' : 'SCHEDULED')
          }
          onTagCramDifficulty={handleTagCram}
          onExit={() => setRoute({ name: 'deck', deckId: deck.id })}
        />
      );
    }

    if (route.name === 'categories') {
      return (
        <CategoriesView
          collection={collection}
          onAddCategory={(cat: CategoryEntity) => {
            commit((prev) => ({ ...prev, categories: [...prev.categories, cat] }));
            notify(`Added category "${cat.name}"`);
          }}
          onDeleteCategory={(id) => {
            commit((prev) => ({
              ...prev,
              categories: prev.categories.map((c) => (c.id === id ? { ...c, deletedAt: Date.now() } : c)),
              decks: prev.decks.map((d) => (d.categoryId === id ? { ...d, categoryId: null } : d)),
              cards: prev.cards.map((c) => (c.categoryId === id ? { ...c, categoryId: null } : c)),
            }));
            notify('Category removed');
          }}
        />
      );
    }

    if (route.name === 'search') {
      return (
        <SearchView
          collection={collection}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
          onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
        />
      );
    }

    if (route.name === 'export') {
      return (
        <ExportView
          collection={collection}
          preselectedDeckId={route.preselectedDeckId}
          onNotify={notify}
        />
      );
    }

    if (route.name === 'import') {
      return (
        <ImportView
          collection={collection}
          onApplyImport={(next) => {
            setCollection(next);
            saveCollectionToStorage(next);
          }}
          onNotify={notify}
        />
      );
    }

    if (route.name === 'settings') {
      return (
        <SettingsView
          themeKey={collection.settings.themeKey}
          onSelectTheme={handleSelectTheme}
        />
      );
    }

    return (
      <HomeView
        collection={collection}
        onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
        onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
        onCreateDeck={() => setShowCreateDeck(true)}
        onNavigate={(dest) => setRoute({ name: dest } as Route)}
      />
    );
  };

  return (
    <div className="min-h-screen flex rush-backdrop">
      {/* Desktop sidebar */}
      <aside
        className="hidden md:flex flex-col w-60 shrink-0 border-r p-4 gap-6 sticky top-0 h-screen rush-sidebar"
      >
        <button
          type="button"
          onClick={() => setRoute({ name: 'home' })}
          className="flex items-center gap-3 px-2 py-1 text-left"
        >
          <RushBrandIcon themeKey={collection.settings.themeKey} size={34} />
          <span className="text-lg font-bold tracking-tight whitespace-nowrap">RUSH</span>
        </button>

        <nav className="flex flex-col gap-1 flex-1" aria-label="Primary navigation">
          {navItems.map((item) => {
            const active = isNavActive(item.id);
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setRoute({ name: item.id } as Route)}
                className="flex items-center gap-3 px-3 py-2.5 rounded-xl text-sm font-medium transition-colors whitespace-nowrap"
                style={{
                  backgroundColor: active ? 'var(--rush-primary-container)' : 'transparent',
                  color: active ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                }}
              >
                {item.icon}
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>
      </aside>

      {/* Main content */}
      <div className="flex-1 min-w-0 flex flex-col">
        <main className="flex-1 min-w-0">{renderMain()}</main>

        {/* Mobile bottom nav (<= 15% sticky height cap) */}
        <nav
          aria-label="Mobile navigation"
          className="md:hidden fixed bottom-0 left-0 right-0 z-30 h-14 border-t grid grid-cols-5 items-center rush-sidebar"
        >
          {navItems.filter((i) => i.id !== 'categories').map((item) => {
            const active = isNavActive(item.id);
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setRoute({ name: item.id } as Route)}
                className="flex flex-col items-center justify-center gap-0.5 h-full text-[10px] font-medium whitespace-nowrap"
                style={{ color: active ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }}
              >
                {item.icon}
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>
      </div>

      {/* Create Deck modal */}
      {showCreateDeck && (
        <div className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4">
          <form onSubmit={handleCreateDeckSubmit} className="w-full max-w-md rounded-2xl p-6 space-y-4 rush-card">
            <h2 className="text-lg font-bold">Create Deck</h2>
            <div>
              <label htmlFor="deck-title-input" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Title
              </label>
              <input
                id="deck-title-input"
                type="text"
                required
                value={newDeckTitle}
                onChange={(e) => setNewDeckTitle(e.target.value)}
                placeholder="e.g., Pharmacology"
                autoFocus
                className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              />
            </div>
            <div>
              <label htmlFor="deck-desc-input" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Description (optional)
              </label>
              <input
                id="deck-desc-input"
                type="text"
                value={newDeckDesc}
                onChange={(e) => setNewDeckDesc(e.target.value)}
                className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              />
            </div>
            <div>
              <label htmlFor="deck-cat-select" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Category
              </label>
              <select
                id="deck-cat-select"
                value={newDeckCatId}
                onChange={(e) => setNewDeckCatId(e.target.value)}
                className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <option value="">None</option>
                {collection.categories
                  .filter((c) => !c.deletedAt)
                  .map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name}
                    </option>
                  ))}
              </select>
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowCreateDeck(false)}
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
                Create
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Subtle toast feedback */}
      {toast && (
        <div
          role="status"
          className="fixed bottom-18 md:bottom-6 right-4 z-[70] px-4 py-2.5 rounded-xl text-xs font-medium shadow-lg rush-card"
        >
          {toast}
        </div>
      )}
    </div>
  );
}
