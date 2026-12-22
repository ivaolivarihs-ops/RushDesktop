import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Cloud,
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
import {
  getActiveFsrsParameterSet,
  scheduleCardFsrs6,
} from './utils/fsrsScheduler';
import { inspectRushFileArchive } from './utils/rushfileEngine';
import { createUuid } from './utils/sha256';
import {
  loadCollectionFromStorageAsync,
  saveAttachment,
  saveCollectionToStorage,
} from './utils/storage';
import {
  applyConflictResolutions,
  createBaseSnapshot,
  diffAndMergeCollections,
  loadSyncMetadata,
  saveSyncMetadata,
  type PersistedSyncMetadata,
  type SyncMergeResult,
  type SyncResolutionChoice,
  type SyncState,
} from './utils/syncEngine';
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
import { SyncCenterView } from './components/SyncCenterView';
import { SyncConflictDialog } from './components/SyncConflictDialog';

interface PendingConflictState {
  result: SyncMergeResult;
  onAfterResolve?: (merged: RushCollection) => Promise<void>;
}

export default function App() {
  const [collection, setCollection] = useState<RushCollection | null>(null);
  const [route, setRoute] = useState<Route>({ name: 'home' });
  const [toast, setToast] = useState<string | null>(null);
  const [showCreateDeck, setShowCreateDeck] = useState(false);
  const [newDeckTitle, setNewDeckTitle] = useState('');
  const [newDeckDesc, setNewDeckDesc] = useState('');
  const [newDeckCatId, setNewDeckCatId] = useState('');

  // Cross-device sync state (persisted metadata, access token kept in memory only)
  const [syncMeta, setSyncMeta] = useState<PersistedSyncMetadata>(() => loadSyncMetadata());
  const [syncState, setSyncState] = useState<SyncState>(() =>
    syncMeta.pendingChanges ? 'PENDING' : syncMeta.lastSyncedAt ? 'SYNCED' : 'SAVED',
  );
  const [driveAccessToken, setDriveAccessToken] = useState('');
  const [pendingConflict, setPendingConflict] = useState<PendingConflictState | null>(null);
  const collectionRef = useRef<RushCollection | null>(null);
  collectionRef.current = collection;

  const notify = useCallback((msg: string) => {
    setToast(msg);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(null), 3200);
    return () => clearTimeout(t);
  }, [toast]);

  const updateSyncMeta = useCallback((updater: (prev: PersistedSyncMetadata) => PersistedSyncMetadata) => {
    setSyncMeta((prev) => {
      const next = updater(prev);
      saveSyncMetadata(next);
      return next;
    });
  }, []);

  // Bootstrap collection from Windows desktop filesystem (Electron) or localStorage + IndexedDB
  useEffect(() => {
    let active = true;
    async function init() {
      const saved = await loadCollectionFromStorageAsync();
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

  // Handle opening `.rush` / `.apkg` files directly from Windows Explorer double-click
  useEffect(() => {
    if (typeof window === 'undefined' || !window.rushDesktop?.onExternalFileOpen) return;
    return window.rushDesktop.onExternalFileOpen(async (file) => {
      if (file.fileName.toLowerCase().endsWith('.apkg')) {
        setRoute({ name: 'import' });
        notify(`Opened "${file.fileName}" — ready to import`);
        return;
      }
      const current = collectionRef.current;
      if (!current) return;
      try {
        const inspected = await inspectRushFileArchive(file.bytes);
        for (const att of inspected.attachments.values()) {
          await saveAttachment(att);
        }
        const remoteCollection: RushCollection = {
          categories: inspected.payload.categories,
          decks: inspected.payload.decks,
          cards: inspected.payload.cards,
          cardImages: inspected.payload.cardImages,
          reviewHistory: inspected.payload.reviewHistory,
          deckNotes: inspected.payload.deckNotes,
          settings: current.settings,
          fsrsParameterSets: inspected.payload.fsrsParameterSets,
          ...(inspected.payload.settings ? { androidSettings: inspected.payload.settings } : {}),
          ...(inspected.payload.diagnosticAssessments ? { diagnosticAssessments: inspected.payload.diagnosticAssessments } : {}),
          ...(inspected.payload.diagnosticQuestionResults ? { diagnosticQuestionResults: inspected.payload.diagnosticQuestionResults } : {}),
          ...(inspected.payload.cramSessions ? { cramSessions: inspected.payload.cramSessions } : {}),
          ...(inspected.payload.cramQuestionStates ? { cramQuestionStates: inspected.payload.cramQuestionStates } : {}),
          ...(inspected.payload.activityLogs ? { activityLogs: inspected.payload.activityLogs } : {}),
        };
        const result = diffAndMergeCollections({
          baseSnapshot: syncMeta.baseSnapshot,
          local: current,
          remote: remoteCollection,
        });
        if (result.conflicts.length > 0) {
          setSyncState('CONFLICT');
          setPendingConflict({ result });
        } else {
          setCollection(result.autoMergedCollection);
          saveCollectionToStorage(result.autoMergedCollection);
          notify(`Synced "${file.fileName}" safely`);
        }
      } catch {
        setRoute({ name: 'import' });
        notify(`Could not auto-merge "${file.fileName}" — inspect on Import screen.`);
      }
    });
  }, [notify, syncMeta.baseSnapshot]);

  // Global desktop keyboard shortcuts
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const mod = e.ctrlKey || e.metaKey;
      if (e.key === 'Escape' && showCreateDeck) {
        setShowCreateDeck(false);
        return;
      }
      if (!mod) return;
      const lower = e.key.toLowerCase();
      if (lower === 'k') {
        e.preventDefault();
        setRoute({ name: 'search' });
      } else if (lower === 'n') {
        e.preventDefault();
        setShowCreateDeck(true);
      } else if (lower === 'e') {
        e.preventDefault();
        setRoute({ name: 'export' });
      } else if (lower === 'i') {
        e.preventDefault();
        setRoute({ name: 'import' });
      } else if (lower === 's' && e.shiftKey) {
        e.preventDefault();
        setRoute({ name: 'sync' });
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [showCreateDeck]);

  // Remind user when returning online with pending offline mutations
  useEffect(() => {
    const onOnline = () => {
      if (syncMeta.pendingChanges && syncMeta.autoSyncEnabled && syncMeta.syncFolderId) {
        setSyncState('PENDING');
        notify('Back online — open Sync & Backup to sync pending changes.');
      }
    };
    window.addEventListener('online', onOnline);
    return () => window.removeEventListener('online', onOnline);
  }, [notify, syncMeta.autoSyncEnabled, syncMeta.pendingChanges, syncMeta.syncFolderId]);

  const commit = useCallback(
    (updater: (prev: RushCollection) => RushCollection, markPendingSync = true) => {
      setCollection((prev) => {
        if (!prev) return prev;
        const next = updater(prev);
        saveCollectionToStorage(next);
        return next;
      });
      if (markPendingSync) {
        setSyncState((prev) => (prev === 'CONFLICT' ? 'CONFLICT' : 'PENDING'));
        updateSyncMeta((prev) => ({ ...prev, pendingChanges: true }));
      }
    },
    [updateSyncMeta],
  );

  const handleSelectTheme = (key: RushThemeKey) => {
    applyThemeToDocument(getThemeByKey(key));
    commit(
      (prev) => ({
        ...prev,
        settings: { ...prev.settings, themeKey: key },
      }),
      false,
    );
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

  // Exact FSRS-6 scheduling matching Android FsrsScheduler.kt
  const handleRateCard = (cardId: string, rating: ReviewRating, reviewType: ReviewType = 'SCHEDULED') => {
    const now = Date.now();
    commit((prev) => {
      const target = prev.cards.find((c) => c.id === cardId);
      if (!target) return prev;
      const activeFsrs = getActiveFsrsParameterSet(prev.fsrsParameterSets);
      const outcome = scheduleCardFsrs6(target, rating, undefined, now, activeFsrs.weights);
      const nextCard = outcome.updatedCard;
      return {
        ...prev,
        cards: prev.cards.map((c) => (c.id === cardId ? nextCard : c)),
        decks: prev.decks.map((d) => (d.id === target.deckId ? { ...d, lastStudiedAt: now, updatedAt: now } : d)),
        reviewHistory: [
          ...prev.reviewHistory,
          {
            id: createUuid(),
            cardId,
            deckId: target.deckId,
            rating,
            previousIntervalDays: target.intervalDays,
            newIntervalDays: outcome.intervalDays,
            dueAt: outcome.nextDueAt,
            difficultyAfter: nextCard.difficulty,
            stabilityAfter: nextCard.stability,
            reviewedAt: now,
            sessionId: 'desktop-session',
            durationMs: 2500,
            deletedAt: null,
            reviewType,
            schedulerVersion: activeFsrs.schedulerVersion,
            parameterSetId: activeFsrs.parameterSetId,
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
              updatedAt: now,
            }
          : c,
      ),
    }));
  };

  const finalizeConflictResolution = async (choices: Record<string, SyncResolutionChoice>) => {
    if (!pendingConflict) return;
    const { result, onAfterResolve } = pendingConflict;
    const resolved = applyConflictResolutions(result, choices);
    setCollection(resolved);
    saveCollectionToStorage(resolved);
    setPendingConflict(null);

    if (onAfterResolve) {
      try {
        await onAfterResolve(resolved);
      } catch (err) {
        setSyncState('ERROR');
        notify(err instanceof Error ? err.message : 'Saved locally, but cloud upload failed.');
        return;
      }
    } else {
      const snap = await createBaseSnapshot(resolved);
      updateSyncMeta((prev) => ({ ...prev, baseSnapshot: snap, lastSyncedAt: Date.now(), pendingChanges: false }));
    }
    setSyncState('SYNCED');
    notify('Conflicts resolved and changes preserved.');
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
    { id: 'sync', label: 'Sync', icon: <Cloud className="w-4 h-4" /> },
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
            const now = Date.now();
            commit((prev) => ({
              ...prev,
              cards: prev.cards.map((c) => (c.id === cardId ? { ...c, deletedAt: now, updatedAt: now } : c)),
            }));
            notify('Card deleted');
          }}
          onToggleFavoriteDeck={() => {
            const now = Date.now();
            commit((prev) => ({
              ...prev,
              decks: prev.decks.map((d) =>
                d.id === deck.id ? { ...d, isFavorite: !d.isFavorite, updatedAt: now } : d,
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
            const now = Date.now();
            commit((prev) => ({
              ...prev,
              deckNotes: prev.deckNotes.map((n) =>
                n.id === noteId ? { ...n, deletedAt: now, updatedAt: now } : n,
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
          fsrsParameterSets={collection.fsrsParameterSets}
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
            const now = Date.now();
            commit((prev) => ({
              ...prev,
              categories: prev.categories.map((c) => (c.id === id ? { ...c, deletedAt: now, updatedAt: now } : c)),
              decks: prev.decks.map((d) => (d.categoryId === id ? { ...d, categoryId: null, updatedAt: now } : d)),
              cards: prev.cards.map((c) => (c.categoryId === id ? { ...c, categoryId: null, updatedAt: now } : c)),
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

    if (route.name === 'sync') {
      return (
        <SyncCenterView
          collection={collection}
          syncMeta={syncMeta}
          syncState={syncState}
          accessToken={driveAccessToken}
          onAccessTokenChange={setDriveAccessToken}
          onUpdateSyncMeta={updateSyncMeta}
          onSetSyncState={setSyncState}
          onApplyMergedCollection={(next, msg) => {
            setCollection(next);
            saveCollectionToStorage(next);
            notify(msg);
          }}
          onConflictDetected={(result, onAfterResolve) =>
            setPendingConflict({ result, onAfterResolve })
          }
          onNotify={notify}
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
            setSyncState('PENDING');
            updateSyncMeta((prev) => ({ ...prev, pendingChanges: true }));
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
      <aside className="hidden md:flex flex-col w-60 shrink-0 border-r p-4 gap-6 sticky top-0 h-screen rush-sidebar">
        <button
          type="button"
          onClick={() => setRoute({ name: 'home' })}
          className="flex items-center gap-3 px-2 py-1 text-left"
        >
          <RushBrandIcon themeKey={collection.settings.themeKey} size={34} />
          <div className="min-w-0">
            <span className="text-lg font-bold tracking-tight whitespace-nowrap block leading-none">RUSH</span>
            <span className="text-[10px] tracking-wide uppercase" style={{ color: 'var(--rush-on-muted)' }}>
              {window.rushDesktop?.isDesktop ? 'Windows Desktop' : 'Desktop Studio'}
            </span>
          </div>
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
                <span className="flex-1 text-left">{item.label}</span>
                {item.id === 'sync' && (syncState === 'CONFLICT' || syncState === 'PENDING' || syncState === 'ERROR') && (
                  <span
                    className="w-2 h-2 rounded-full shrink-0"
                    style={{
                      backgroundColor:
                        syncState === 'CONFLICT' ? '#f59e0b' : syncState === 'ERROR' ? '#dc2626' : '#3b82f6',
                    }}
                  />
                )}
              </button>
            );
          })}
        </nav>

        <div
          className="px-3 py-2.5 rounded-xl border text-[11px] space-y-0.5"
          style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-on-muted)' }}
        >
          <div className="font-semibold" style={{ color: 'var(--rush-on-surface)' }}>
            FSRS-6 · Native .rush
          </div>
          <div>Ctrl+K Search · Ctrl+N Deck</div>
        </div>
      </aside>

      {/* Main content */}
      <div className="flex-1 min-w-0 flex flex-col">
        <main className="flex-1 min-w-0">{renderMain()}</main>

        {/* Mobile bottom nav */}
        <nav
          aria-label="Mobile navigation"
          className="md:hidden fixed bottom-0 left-0 right-0 z-30 h-14 border-t grid grid-cols-5 items-center rush-sidebar"
        >
          {navItems
            .filter((i) => i.id !== 'categories' && i.id !== 'search')
            .map((item) => {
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

      {/* Cross-device conflict resolution dialog */}
      {pendingConflict && (
        <SyncConflictDialog
          mergeResult={pendingConflict.result}
          onResolveAll={(choice) =>
            finalizeConflictResolution(
              Object.fromEntries(pendingConflict.result.conflicts.map((c) => [c.key, choice])),
            )
          }
          onResolveIndividual={(choices) => finalizeConflictResolution(choices)}
          onCancel={() => {
            setPendingConflict(null);
            setSyncState('CONFLICT');
            notify('Sync paused — neither device was overwritten.');
          }}
        />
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
