import React, { useMemo, useState } from 'react';
import {
  BookOpen,
  Check,
  Cloud,
  Download,
  FolderPlus,
  Plus,
  Search,
  Trash2,
  Upload,
} from 'lucide-react';
import { RUSH_THEMES } from '../data/themes';
import type {
  CategoryEntity,
  DeckEntity,
  RushCollection,
  RushThemeKey,
} from '../types/rush';
import { createUuid } from '../utils/sha256';
import { triggerFileDownload } from '../utils/storage';
import { RushBrandIcon, RushExportIconBadge } from './RushSurface';

function ChangesZipDownloadBanner() {
  const [activeDownload, setActiveDownload] = useState<'patch' | 'android' | 'changes' | 'full' | null>(null);
  const [lastDone, setLastDone] = useState<'patch' | 'android' | 'changes' | 'full' | null>(null);
  const [message, setMessage] = useState<string>('');

  const handleDownload = async (kind: 'patch' | 'android' | 'changes' | 'full') => {
    const fileName =
      kind === 'patch'
        ? 'rush-connected-patch.zip'
        : kind === 'android'
          ? 'rush-android-project.zip'
          : kind === 'full'
            ? 'rush-full-repo.zip'
            : 'rush-changes-only.zip';
    setActiveDownload(kind);
    setMessage('');
    try {
      const res = await fetch(`/${fileName}`, { cache: 'no-store' });
      if (!res.ok) {
        throw new Error(`HTTP ${res.status}`);
      }
      const bytes = new Uint8Array(await res.arrayBuffer());
      if (bytes.length < 4 || bytes[0] !== 0x50 || bytes[1] !== 0x4b) {
        throw new Error('Server did not return a valid ZIP archive.');
      }
      triggerFileDownload(bytes, fileName, 'application/zip');
      setLastDone(kind);
      const sizeLabel =
        bytes.byteLength >= 1024 * 1024
          ? `${(bytes.byteLength / (1024 * 1024)).toFixed(1)} MB`
          : `${Math.round(bytes.byteLength / 1024)} KB`;
      setMessage(`Downloaded ${fileName} (${sizeLabel})`);
    } catch (err) {
      setMessage(
        err instanceof Error ? err.message : 'Unable to download ZIP archive.',
      );
    } finally {
      setActiveDownload(null);
    }
  };

  return (
    <div
      className="rounded-2xl p-4 rush-card flex flex-col md:flex-row md:items-center justify-between gap-3"
      style={{ backgroundColor: 'var(--rush-surface-2)' }}
    >
      <div className="min-w-0 space-y-0.5">
        <div className="text-sm font-semibold">Latest RUSH Update Package</div>
        <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
          {message || 'Changes Only ZIP (47 added/modified files + manifest listing 9 deleted legacy files, ~349 KB) includes Phases 1–5, Compose 1.7 FlowRow fix, scroll/frame-rate optimizations, nested Scaffold inset fix, and independent Study Timers (Flashcards 15s / MCQ 40s) with bundled pop sound & red expiration border.'}
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-2 shrink-0">
        <button
          type="button"
          onClick={() => handleDownload('changes')}
          disabled={activeDownload !== null}
          data-testid="download-changes-zip-button"
          className="min-h-[42px] inline-flex items-center justify-center gap-2 px-4 rounded-xl text-sm font-semibold whitespace-nowrap transition-opacity hover:opacity-90 disabled:opacity-60"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          {lastDone === 'changes' ? <Check className="w-4 h-4" /> : <Download className="w-4 h-4" />}
          <span>{activeDownload === 'changes' ? 'Preparing...' : 'Changes Only (47 files)'}</span>
        </button>
        <button
          type="button"
          onClick={() => handleDownload('patch')}
          disabled={activeDownload !== null}
          data-testid="download-connected-patch-zip-button"
          className="min-h-[42px] inline-flex items-center justify-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap transition-opacity hover:opacity-85 disabled:opacity-60 border"
          style={{
            backgroundColor: 'var(--rush-surface)',
            borderColor: 'var(--rush-border)',
            color: 'var(--rush-on-surface)',
          }}
        >
          {lastDone === 'patch' ? <Check className="w-4 h-4" /> : <Download className="w-4 h-4" />}
          <span>{activeDownload === 'patch' ? 'Preparing...' : 'Connected Patch (74 files)'}</span>
        </button>
        <button
          type="button"
          onClick={() => handleDownload('android')}
          disabled={activeDownload !== null}
          data-testid="download-android-project-zip-button"
          className="min-h-[42px] inline-flex items-center justify-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap transition-opacity hover:opacity-85 disabled:opacity-60 border"
          style={{
            backgroundColor: 'var(--rush-surface)',
            borderColor: 'var(--rush-border)',
            color: 'var(--rush-on-surface)',
          }}
        >
          {lastDone === 'android' ? <Check className="w-4 h-4" /> : <Download className="w-4 h-4" />}
          <span>{activeDownload === 'android' ? 'Preparing...' : 'Android + Workflow ZIP'}</span>
        </button>
        <button
          type="button"
          onClick={() => handleDownload('full')}
          disabled={activeDownload !== null}
          data-testid="download-full-repo-zip-button"
          className="min-h-[42px] inline-flex items-center justify-center gap-2 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap transition-opacity hover:opacity-85 disabled:opacity-60 border"
          style={{
            backgroundColor: 'var(--rush-surface)',
            borderColor: 'var(--rush-border)',
            color: 'var(--rush-on-surface)',
          }}
        >
          {lastDone === 'full' ? <Check className="w-4 h-4" /> : <Download className="w-4 h-4" />}
          <span>{activeDownload === 'full' ? 'Preparing...' : 'Full Repo + Workflow ZIP'}</span>
        </button>
      </div>
    </div>
  );
}

export function HomeView({
  collection,
  onOpenDeck,
  onOpenDeckNotes,
  onCreateDeck,
  onNavigate,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
  onOpenDeckNotes: (deckId: string) => void;
  onCreateDeck: () => void;
  onNavigate: (dest: 'export' | 'import' | 'search' | 'categories' | 'settings' | 'sync') => void;
}) {
  const activeDecks = useMemo(
    () =>
      collection.decks
        .filter((d) => !d.deletedAt)
        .sort((a, b) => Number(b.isPinned) - Number(a.isPinned) || b.updatedAt - a.updatedAt),
    [collection.decks],
  );
  const activeCards = useMemo(() => collection.cards.filter((c) => !c.deletedAt), [collection.cards]);
  const activeNotes = useMemo(() => collection.deckNotes.filter((n) => !n.deletedAt), [collection.deckNotes]);
  const dueCount = useMemo(
    () => activeCards.filter((c) => !c.dueAt || c.dueAt <= Date.now()).length,
    [activeCards],
  );

  return (
    <div className="px-4 sm:px-6 py-6 max-w-6xl mx-auto space-y-6 pb-24">
      {/* Header row */}
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-3 min-w-0">
          <RushBrandIcon themeKey={collection.settings.themeKey} size={44} />
          <div className="min-w-0">
            <h1 className="text-xl sm:text-2xl font-bold tracking-tight leading-tight">RUSH</h1>
            <p className="text-xs sm:text-sm tabular-nums truncate" style={{ color: 'var(--rush-on-muted)' }}>
              {activeDecks.length} decks · {activeCards.length} cards · {activeNotes.length} notes · {dueCount} due
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onCreateDeck}
          className="min-h-[42px] inline-flex items-center gap-1.5 px-3.5 sm:px-4 rounded-xl text-sm font-semibold whitespace-nowrap shrink-0 transition-opacity hover:opacity-90"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          <Plus className="w-4 h-4" />
          <span className="hidden sm:inline">New Deck</span>
          <span className="sm:hidden">New</span>
        </button>
      </div>

      {/* Direct download for changes-only repository package */}
      <ChangesZipDownloadBanner />

      {/* Quick actions */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <button
          type="button"
          onClick={() => onNavigate('sync')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3.5 hover:-translate-y-[1px] transition-transform"
        >
          <div
            className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
          >
            <Cloud className="w-4 h-4" />
          </div>
          <div className="min-w-0">
            <div className="text-sm font-semibold">Sync Devices</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              Android &amp; Drive sync
            </div>
          </div>
        </button>

        <button
          type="button"
          onClick={() => onNavigate('export')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3.5 hover:-translate-y-[1px] transition-transform"
        >
          <RushExportIconBadge size={34} label="Export icon" />
          <div className="min-w-0">
            <div className="text-sm font-semibold">Export Backup</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              .rush &amp; .apkg formats
            </div>
          </div>
          <Download className="w-4 h-4 ml-auto shrink-0 opacity-60" />
        </button>

        <button
          type="button"
          onClick={() => onNavigate('import')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3.5 hover:-translate-y-[1px] transition-transform"
        >
          <RushExportIconBadge size={34} label="Import icon" />
          <div className="min-w-0">
            <div className="text-sm font-semibold">Import Archive</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              Restore &amp; validate backups
            </div>
          </div>
          <Upload className="w-4 h-4 ml-auto shrink-0 opacity-60" />
        </button>

        <button
          type="button"
          onClick={() => onNavigate('search')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3.5 hover:-translate-y-[1px] transition-transform"
        >
          <div
            className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
          >
            <Search className="w-4 h-4" />
          </div>
          <div className="min-w-0">
            <div className="text-sm font-semibold">Search Library</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              Decks, cards &amp; notes
            </div>
          </div>
        </button>
      </div>

      {/* Decks grid */}
      <section className="space-y-3">
        <h2 className="text-lg font-bold tracking-tight">Your Decks</h2>
        {activeDecks.length === 0 ? (
          <div className="rounded-2xl p-10 text-center rush-card space-y-3">
            <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
              No decks yet. Create your first deck or import a .rush / .apkg backup.
            </p>
            <button
              type="button"
              onClick={onCreateDeck}
              className="px-4 py-2 rounded-xl text-sm font-semibold"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              Create Deck
            </button>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
            {activeDecks.map((deck) => {
              const cards = activeCards.filter((c) => c.deckId === deck.id);
              const notes = activeNotes.filter((n) => n.deckId === deck.id);
              const due = cards.filter((c) => !c.dueAt || c.dueAt <= Date.now()).length;
              const cat = collection.categories.find((c) => !c.deletedAt && c.id === deck.categoryId);

              return (
                <div
                  key={deck.id}
                  className="rounded-2xl p-5 rush-card flex flex-col justify-between gap-4 hover:-translate-y-[1px] transition-transform"
                >
                  <button
                    type="button"
                    onClick={() => onOpenDeck(deck.id)}
                    className="text-left space-y-1.5 flex-1"
                  >
                    <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                      {cat ? cat.name : 'General'}
                      {deck.isPinned ? ' · Pinned' : ''}
                    </div>
                    <h3 className="text-base font-bold leading-snug">{deck.title}</h3>
                    {deck.description && (
                      <p className="text-xs line-clamp-2 leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                        {deck.description}
                      </p>
                    )}
                  </button>

                  <div className="pt-3 border-t flex items-center justify-between gap-2" style={{ borderColor: 'var(--rush-border)' }}>
                    <span className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {cards.length} cards · {due} due · {notes.length} notes
                    </span>
                    <button
                      type="button"
                      onClick={() => onOpenDeckNotes(deck.id)}
                      aria-label={`Open notes for ${deck.title}`}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-semibold whitespace-nowrap"
                      style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
                    >
                      <BookOpen className="w-3.5 h-3.5" />
                      <span>Notes</span>
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}

export function CategoriesView({
  collection,
  onAddCategory,
  onDeleteCategory,
}: {
  collection: RushCollection;
  onAddCategory: (cat: CategoryEntity) => void;
  onDeleteCategory: (id: string) => void;
}) {
  const [name, setName] = useState('');
  const [parentId, setParentId] = useState<string>('');
  const active = useMemo(
    () => collection.categories.filter((c) => !c.deletedAt),
    [collection.categories],
  );

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    const now = Date.now();
    onAddCategory({
      id: createUuid(),
      name: name.trim(),
      parentCategoryId: parentId || null,
      description: '',
      colorHex: '#A53860',
      sortOrder: active.length,
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    });
    setName('');
    setParentId('');
  };

  return (
    <div className="px-4 sm:px-6 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Categories</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Organize decks and cards with parent and child categories. Preserved fully in .rush exports.
        </p>
      </div>

      <form onSubmit={handleSubmit} className="rounded-2xl p-4 rush-card flex flex-wrap gap-2.5">
        <input
          type="text"
          value={name}
          onChange={(e) => setName(e.target.value)}
          placeholder="New category name..."
          aria-label="New category name"
          className="flex-1 min-w-[180px] px-3.5 py-2 rounded-xl border bg-transparent text-sm outline-none"
          style={{ borderColor: 'var(--rush-border)' }}
        />
        <select
          value={parentId}
          onChange={(e) => setParentId(e.target.value)}
          aria-label="Parent category"
          className="px-3 py-2 rounded-xl border bg-transparent text-sm outline-none"
          style={{ borderColor: 'var(--rush-border)' }}
        >
          <option value="">Top-level</option>
          {active.map((c) => (
            <option key={c.id} value={c.id}>
              Inside {c.name}
            </option>
          ))}
        </select>
        <button
          type="submit"
          className="min-h-[40px] inline-flex items-center gap-1.5 px-4 rounded-xl text-sm font-semibold"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          <FolderPlus className="w-4 h-4" />
          <span>Add</span>
        </button>
      </form>

      <div className="space-y-2.5">
        {active.map((cat) => {
          const parent = active.find((p) => p.id === cat.parentCategoryId);
          const deckCount = collection.decks.filter((d) => !d.deletedAt && d.categoryId === cat.id).length;
          const cardCount = collection.cards.filter((c) => !c.deletedAt && c.categoryId === cat.id).length;
          return (
            <div key={cat.id} className="rounded-2xl p-4 rush-card flex items-center gap-3">
              <div className="min-w-0 flex-1">
                <div className="text-sm font-semibold">{cat.name}</div>
                <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                  {parent ? `${parent.name} / ${cat.name} · ` : ''}
                  {deckCount} decks · {cardCount} cards
                </div>
              </div>
              <button
                type="button"
                onClick={() => onDeleteCategory(cat.id)}
                aria-label={`Delete ${cat.name}`}
                className="p-2 rounded-lg text-red-500 hover:bg-red-500/10"
              >
                <Trash2 className="w-4 h-4" />
              </button>
            </div>
          );
        })}
      </div>
    </div>
  );
}

export function SearchView({
  collection,
  onOpenDeck,
  onOpenDeckNotes,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
  onOpenDeckNotes: (deckId: string) => void;
}) {
  const [query, setQuery] = useState('');
  const q = query.trim().toLowerCase();

  const results = useMemo(() => {
    if (!q) return { decks: [] as DeckEntity[], cards: [], notes: [] };
    return {
      decks: collection.decks.filter(
        (d) =>
          !d.deletedAt &&
          (d.title.toLowerCase().includes(q) || d.description.toLowerCase().includes(q)),
      ),
      cards: collection.cards.filter(
        (c) =>
          !c.deletedAt &&
          (c.front.toLowerCase().includes(q) ||
            c.back.toLowerCase().includes(q) ||
            c.notes.toLowerCase().includes(q)),
      ),
      notes: collection.deckNotes.filter(
        (n) =>
          !n.deletedAt &&
          (n.title.toLowerCase().includes(q) || n.plainTextPreview.toLowerCase().includes(q)),
      ),
    };
  }, [collection, q]);

  return (
    <div className="px-4 sm:px-6 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <h1 className="text-2xl font-bold tracking-tight">Search</h1>
      <div className="rounded-2xl p-3 rush-card flex items-center gap-3">
        <Search className="w-5 h-5 shrink-0 ml-1" style={{ color: 'var(--rush-on-muted)' }} />
        <input
          type="text"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Search decks, flashcards, and deck notes..."
          aria-label="Global search"
          autoFocus
          className="flex-1 bg-transparent text-sm outline-none py-1"
        />
      </div>

      {q && (
        <div className="space-y-5">
          {results.decks.length > 0 && (
            <section className="space-y-2">
              <h2 className="text-xs font-semibold" style={{ color: 'var(--rush-on-muted)' }}>
                Decks ({results.decks.length})
              </h2>
              {results.decks.map((d) => (
                <button
                  key={d.id}
                  type="button"
                  onClick={() => onOpenDeck(d.id)}
                  className="w-full text-left rounded-2xl p-4 rush-card hover:opacity-90"
                >
                  <div className="text-sm font-semibold">{d.title}</div>
                  {d.description && (
                    <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                      {d.description}
                    </div>
                  )}
                </button>
              ))}
            </section>
          )}

          {results.notes.length > 0 && (
            <section className="space-y-2">
              <h2 className="text-xs font-semibold" style={{ color: 'var(--rush-on-muted)' }}>
                Deck Notes ({results.notes.length})
              </h2>
              {results.notes.map((n) => (
                <button
                  key={n.id}
                  type="button"
                  onClick={() => onOpenDeckNotes(n.deckId)}
                  className="w-full text-left rounded-2xl p-4 rush-card hover:opacity-90"
                >
                  <div className="text-sm font-semibold">{n.title}</div>
                  {n.plainTextPreview && (
                    <div className="text-xs line-clamp-2" style={{ color: 'var(--rush-on-muted)' }}>
                      {n.plainTextPreview}
                    </div>
                  )}
                </button>
              ))}
            </section>
          )}

          {results.cards.length > 0 && (
            <section className="space-y-2">
              <h2 className="text-xs font-semibold" style={{ color: 'var(--rush-on-muted)' }}>
                Cards ({results.cards.length})
              </h2>
              {results.cards.map((c) => (
                <button
                  key={c.id}
                  type="button"
                  onClick={() => onOpenDeck(c.deckId)}
                  className="w-full text-left rounded-2xl p-4 rush-card hover:opacity-90"
                >
                  <div className="text-sm font-medium">{c.front}</div>
                  <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                    {c.back}
                  </div>
                </button>
              ))}
            </section>
          )}

          {results.decks.length === 0 && results.notes.length === 0 && results.cards.length === 0 && (
            <p className="text-sm text-center py-8" style={{ color: 'var(--rush-on-muted)' }}>
              No matches found for &ldquo;{query}&rdquo;.
            </p>
          )}
        </div>
      )}
    </div>
  );
}

export function SettingsView({
  themeKey,
  onSelectTheme,
}: {
  themeKey: RushThemeKey;
  onSelectTheme: (key: RushThemeKey) => void;
}) {
  return (
    <div className="px-4 sm:px-6 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Settings</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Choose a RUSH theme and matching app icon. Changes apply immediately and persist offline.
        </p>
      </div>

      <section className="rounded-2xl p-5 rush-card space-y-4">
        <h2 className="text-base font-semibold">Theme Gallery</h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          {RUSH_THEMES.map((theme) => {
            const active = theme.key === themeKey;
            return (
              <button
                key={theme.key}
                type="button"
                onClick={() => onSelectTheme(theme.key)}
                className="p-3.5 rounded-2xl border text-left flex items-center gap-3.5 transition-transform hover:-translate-y-[1px]"
                style={{
                  borderColor: active ? 'var(--rush-primary)' : 'var(--rush-border)',
                  backgroundColor: active ? 'var(--rush-surface-2)' : 'var(--rush-surface)',
                }}
              >
                <RushBrandIcon themeKey={theme.key} size={42} />
                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex items-center gap-1.5">
                    <span className="text-sm font-semibold truncate">{theme.displayName}</span>
                    {active && <Check className="w-4 h-4 shrink-0" style={{ color: 'var(--rush-primary)' }} />}
                  </div>
                  <p className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                    {theme.subtitle}
                  </p>
                  <div className="flex items-center gap-1 pt-0.5">
                    {theme.swatches.map((hex) => (
                      <span
                        key={hex}
                        className="w-3.5 h-3.5 rounded-full border border-black/10"
                        style={{ backgroundColor: hex }}
                      />
                    ))}
                  </div>
                </div>
              </button>
            );
          })}
        </div>
      </section>
    </div>
  );
}
