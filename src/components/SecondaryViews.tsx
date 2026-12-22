import React, { useMemo, useState } from 'react';
import {
  Activity,
  ArrowRight,
  BookOpen,
  Check,
  Clock,
  Cloud,
  Download,
  FolderPlus,
  Pencil,
  Plus,
  Search,
  Sliders,
  Trash2,
  Upload,
  Volume2,
  X,
} from 'lucide-react';
import { RUSH_THEMES } from '../data/themes';
import type {
  AppSettings,
  CategoryEntity,
  CategoryLevel,
  DeckEntity,
  RushCollection,
  RushThemeKey,
} from '../types/rush';
import {
  buildDeckCategorizationLabel,
  buildStreakStats,
  buildStudyHeatmap,
} from '../utils/analyticsEngine';
import {
  getEligibleDiagnosticMcqs,
  isWeeklyDiagnosticDue,
} from '../utils/diagnosticEngine';
import { createUuid } from '../utils/sha256';
import {
  clampTimerSeconds,
  formatTimerLabel,
  playTimerPopSound,
  resolveStudyTimerPreferences,
  TIMER_BOUNDS,
} from '../utils/studyTimer';
import { RushBrandIcon, RushExportIconBadge } from './RushSurface';
import { StudyHeatmapGrid } from './StatisticsView';

const CATEGORY_SWATCHES = [
  '#A53860',
  '#2563eb',
  '#16a34a',
  '#d97706',
  '#7c3aed',
  '#0891b2',
  '#dc2626',
  '#64748b',
] as const;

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
  onNavigate: (
    dest: 'all_decks' | 'stats' | 'diagnostic' | 'export' | 'import' | 'search' | 'categories' | 'settings' | 'sync',
  ) => void;
}) {
  const activeDecks = useMemo(
    () =>
      collection.decks
        .filter((d) => !d.deletedAt && !d.isArchived)
        .sort((a, b) => Number(b.isPinned) - Number(a.isPinned) || b.updatedAt - a.updatedAt),
    [collection.decks],
  );
  const activeCards = useMemo(() => collection.cards.filter((c) => !c.deletedAt), [collection.cards]);
  const activeNotes = useMemo(() => collection.deckNotes.filter((n) => !n.deletedAt), [collection.deckNotes]);
  const activeCategories = useMemo(
    () => collection.categories.filter((c) => !c.deletedAt),
    [collection.categories],
  );
  const dueCount = useMemo(
    () => activeCards.filter((c) => !c.dueAt || c.dueAt <= Date.now()).length,
    [activeCards],
  );
  const streaks = useMemo(() => buildStreakStats(collection), [collection]);
  const heatmap = useMemo(() => buildStudyHeatmap(collection, 84), [collection]);
  const diagnosticDue = useMemo(() => isWeeklyDiagnosticDue(collection), [collection]);
  const eligibleMcqCount = useMemo(() => getEligibleDiagnosticMcqs(collection).length, [collection]);

  const homeDecks = activeDecks.slice(0, 6);

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-6xl mx-auto space-y-6 pb-24">
      {/* Header row */}
      <div className="flex items-center justify-between gap-4">
        <div className="flex items-center gap-3.5 min-w-0">
          <RushBrandIcon themeKey={collection.settings.themeKey} size={46} />
          <div className="min-w-0">
            <h1 className="text-2xl font-bold tracking-tight leading-tight">RUSH</h1>
            <p className="text-xs sm:text-sm tabular-nums truncate" style={{ color: 'var(--rush-on-muted)' }}>
              {activeDecks.length} decks · {activeCards.length} cards · {activeNotes.length} notes · {dueCount} due today
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onCreateDeck}
          className="min-h-[42px] inline-flex items-center gap-1.5 px-4 rounded-xl text-sm font-semibold whitespace-nowrap shrink-0 transition-opacity hover:opacity-90"
          style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
        >
          <Plus className="w-4 h-4" />
          <span className="hidden sm:inline">New Deck</span>
          <span className="sm:hidden">New</span>
        </button>
      </div>

      {/* Overview row: Compact Study Heatmap + Weekly Diagnostic card */}
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4">
        <button
          type="button"
          onClick={() => onNavigate('stats')}
          className="lg:col-span-2 rounded-2xl p-5 rush-card text-left space-y-3.5 hover:-translate-y-[1px] transition-transform"
        >
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold">Study Activity</h2>
              <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {streaks.currentStreak}d streak · {streaks.reviewedToday} reviewed today ·{' '}
                {streaks.overallAccuracy !== null ? `${streaks.overallAccuracy}% accuracy` : 'No Recall reviews yet'}
              </p>
            </div>
            <span className="inline-flex items-center gap-1 text-xs font-medium" style={{ color: 'var(--rush-primary)' }}>
              <span>Statistics</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </span>
          </div>
          <StudyHeatmapGrid days={heatmap} compact />
        </button>

        <button
          type="button"
          onClick={() => onNavigate('diagnostic')}
          className="rounded-2xl p-5 rush-card text-left flex flex-col justify-between gap-4 hover:-translate-y-[1px] transition-transform"
          style={
            diagnosticDue
              ? { borderColor: '#dc2626', boxShadow: '0 0 0 1px rgba(220,38,38,0.45), var(--rush-shadow)' }
              : undefined
          }
        >
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <Activity className="w-5 h-5" style={{ color: diagnosticDue ? '#dc2626' : 'var(--rush-primary)' }} />
              <span
                className="text-[11px] font-semibold"
                style={{ color: diagnosticDue ? '#dc2626' : 'var(--rush-on-muted)' }}
              >
                {diagnosticDue ? 'Due now' : eligibleMcqCount === 0 ? 'Add MCQs' : 'Up to date'}
              </span>
            </div>
            <h2 className="text-base font-bold leading-snug">Weekly Diagnostic</h2>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
              {eligibleMcqCount === 0
                ? 'Create Multiple Choice cards to unlock adaptive 20-question weekly assessments.'
                : `Adaptive 45/30/25 checkup across ${eligibleMcqCount} eligible MCQ card${eligibleMcqCount === 1 ? '' : 's'}.`}
            </p>
          </div>
          <span
            className="inline-flex items-center gap-1 text-xs font-semibold"
            style={{ color: diagnosticDue ? '#dc2626' : 'var(--rush-primary)' }}
          >
            <span>{diagnosticDue ? 'Take Assessment' : 'Open Diagnostic'}</span>
            <ArrowRight className="w-3.5 h-3.5" />
          </span>
        </button>
      </div>

      {/* Quick actions */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3">
        <button
          type="button"
          onClick={() => onNavigate('sync')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3 hover:-translate-y-[1px] transition-transform"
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
              Android &amp; Drive
            </div>
          </div>
        </button>

        <button
          type="button"
          onClick={() => onNavigate('export')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3 hover:-translate-y-[1px] transition-transform"
        >
          <RushExportIconBadge size={34} label="Export icon" />
          <div className="min-w-0 flex-1">
            <div className="text-sm font-semibold">Export</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              .rush &amp; .apkg
            </div>
          </div>
          <Download className="w-4 h-4 shrink-0 opacity-60 hidden sm:block" />
        </button>

        <button
          type="button"
          onClick={() => onNavigate('import')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3 hover:-translate-y-[1px] transition-transform"
        >
          <RushExportIconBadge size={34} label="Import icon" />
          <div className="min-w-0 flex-1">
            <div className="text-sm font-semibold">Import</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              Restore backups
            </div>
          </div>
          <Upload className="w-4 h-4 shrink-0 opacity-60 hidden sm:block" />
        </button>

        <button
          type="button"
          onClick={() => onNavigate('search')}
          className="rounded-2xl p-4 rush-card text-left flex items-center gap-3 hover:-translate-y-[1px] transition-transform"
        >
          <div
            className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
          >
            <Search className="w-4 h-4" />
          </div>
          <div className="min-w-0">
            <div className="text-sm font-semibold">Search</div>
            <div className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
              Decks &amp; cards
            </div>
          </div>
        </button>
      </div>

      {/* Decks grid */}
      <section className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-lg font-bold tracking-tight">Your Decks</h2>
          {activeDecks.length > 0 && (
            <button
              type="button"
              onClick={() => onNavigate('all_decks')}
              className="inline-flex items-center gap-1 text-xs font-semibold hover:opacity-80"
              style={{ color: 'var(--rush-primary)' }}
            >
              <span>View all ({activeDecks.length})</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </button>
          )}
        </div>

        {homeDecks.length === 0 ? (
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
          <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
            {homeDecks.map((deck) => {
              const cards = activeCards.filter((c) => c.deckId === deck.id);
              const notes = activeNotes.filter((n) => n.deckId === deck.id);
              const newCount = cards.filter((c) => c.status === 'NEW').length;
              const learningCount = cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length;
              const reviewCount = cards.filter((c) => c.status === 'REVIEW').length;
              const due = cards.filter((c) => !c.dueAt || c.dueAt <= Date.now()).length;
              const catLabel = buildDeckCategorizationLabel(deck, activeCategories);

              return (
                <div
                  key={deck.id}
                  className="rounded-2xl p-5 rush-card flex flex-col justify-between gap-3.5 hover:-translate-y-[1px] transition-transform"
                >
                  <button
                    type="button"
                    onClick={() => onOpenDeck(deck.id)}
                    className="text-left space-y-1.5 flex-1"
                  >
                    <div className="text-[11px] truncate" style={{ color: 'var(--rush-on-muted)' }}>
                      {catLabel}
                      {deck.isPinned ? ' · Pinned' : ''}
                    </div>
                    <h3 className="text-base font-bold leading-snug">{deck.title}</h3>
                    {deck.description && (
                      <p className="text-xs line-clamp-2 leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                        {deck.description}
                      </p>
                    )}
                  </button>

                  <div className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                    {newCount} New · {learningCount} Learning · {reviewCount} Review · {due} Due
                  </div>

                  <div className="pt-3 border-t flex items-center justify-between gap-2" style={{ borderColor: 'var(--rush-border)' }}>
                    <span className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                      {cards.length} cards · {notes.length} notes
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
  onUpdateCategory,
  onDeleteCategory,
}: {
  collection: RushCollection;
  onAddCategory: (cat: CategoryEntity) => void;
  onUpdateCategory: (cat: CategoryEntity) => void;
  onDeleteCategory: (id: string) => void;
}) {
  const [name, setName] = useState('');
  const [level, setLevel] = useState<CategoryLevel>('PROGRAM');
  const [parentId, setParentId] = useState<string>('');
  const [colorHex, setColorHex] = useState<string>(CATEGORY_SWATCHES[0]);
  const [filterLevel, setFilterLevel] = useState<'ALL' | CategoryLevel>('ALL');
  const [errorMsg, setErrorMsg] = useState('');
  const [editing, setEditing] = useState<CategoryEntity | null>(null);
  const [editName, setEditName] = useState('');
  const [editColor, setEditColor] = useState('');

  const active = useMemo(
    () => collection.categories.filter((c) => !c.deletedAt),
    [collection.categories],
  );

  const parentOptions = useMemo(() => {
    if (level === 'COURSE') return active.filter((c) => c.level === 'PROGRAM');
    if (level === 'TOPIC') return active.filter((c) => c.level === 'COURSE');
    if (level === 'GENERAL') return active.filter((c) => !c.level || c.level === 'GENERAL');
    return [];
  }, [active, level]);

  const visible = useMemo(() => {
    if (filterLevel === 'ALL') return active;
    return active.filter((c) => (c.level ?? 'GENERAL') === filterLevel);
  }, [active, filterLevel]);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) return;
    const duplicate = active.some(
      (c) =>
        c.name.toLowerCase() === trimmed.toLowerCase() &&
        (c.level ?? 'GENERAL') === level &&
        (c.parentCategoryId ?? '') === (parentId || ''),
    );
    if (duplicate) {
      setErrorMsg(`"${trimmed}" already exists in this tier.`);
      return;
    }
    setErrorMsg('');
    const now = Date.now();
    onAddCategory({
      id: createUuid(),
      name: trimmed,
      level,
      parentCategoryId: parentId || null,
      description: '',
      colorHex,
      sortOrder: active.length,
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    });
    setName('');
    setParentId('');
  };

  const handleSaveEdit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!editing || !editName.trim()) return;
    onUpdateCategory({
      ...editing,
      name: editName.trim(),
      colorHex: editColor || editing.colorHex,
      updatedAt: Date.now(),
    });
    setEditing(null);
  };

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-5xl mx-auto space-y-5 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Categories</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          3-tier hierarchy (Program → Course → Topic) plus general categories. Synced intact in .rush backups.
        </p>
      </div>

      <form onSubmit={handleSubmit} className="rounded-2xl p-5 rush-card space-y-3.5">
        <div className="flex flex-wrap gap-2.5">
          <select
            value={level}
            onChange={(e) => {
              setLevel(e.target.value as CategoryLevel);
              setParentId('');
            }}
            aria-label="Category tier"
            className="px-3 py-2 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          >
            <option value="PROGRAM">Program</option>
            <option value="COURSE">Course</option>
            <option value="TOPIC">Topic</option>
            <option value="GENERAL">General</option>
          </select>

          <input
            type="text"
            value={name}
            onChange={(e) => {
              setName(e.target.value);
              if (errorMsg) setErrorMsg('');
            }}
            placeholder={`New ${level.toLowerCase()} name...`}
            aria-label="New category name"
            className="flex-1 min-w-[180px] px-3.5 py-2 rounded-xl border bg-transparent text-sm outline-none"
            style={{ borderColor: 'var(--rush-border)' }}
          />

          {parentOptions.length > 0 && (
            <select
              value={parentId}
              onChange={(e) => setParentId(e.target.value)}
              aria-label="Parent category"
              className="px-3 py-2 rounded-xl border bg-transparent text-sm outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="">No parent</option>
              {parentOptions.map((c) => (
                <option key={c.id} value={c.id}>
                  Inside {c.name}
                </option>
              ))}
            </select>
          )}

          <button
            type="submit"
            className="min-h-[40px] inline-flex items-center gap-1.5 px-4 rounded-xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            <FolderPlus className="w-4 h-4" />
            <span>Add</span>
          </button>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <span className="text-xs mr-1" style={{ color: 'var(--rush-on-muted)' }}>Color:</span>
            {CATEGORY_SWATCHES.map((hex) => (
              <button
                key={hex}
                type="button"
                onClick={() => setColorHex(hex)}
                aria-label={`Select color ${hex}`}
                className="w-5 h-5 rounded-full border-2 transition-transform hover:scale-110"
                style={{
                  backgroundColor: hex,
                  borderColor: colorHex === hex ? '#ffffff' : 'transparent',
                }}
              />
            ))}
          </div>
          {errorMsg && <span className="text-xs text-red-500">{errorMsg}</span>}
        </div>
      </form>

      {/* Tier filter tabs */}
      <div className="inline-flex flex-wrap items-center gap-1 p-1 rounded-xl" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
        {(['ALL', 'PROGRAM', 'COURSE', 'TOPIC', 'GENERAL'] as const).map((tab) => (
          <button
            key={tab}
            type="button"
            onClick={() => setFilterLevel(tab)}
            className="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap"
            style={{
              backgroundColor: filterLevel === tab ? 'var(--rush-primary)' : 'transparent',
              color: filterLevel === tab ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
            }}
          >
            {tab === 'ALL' ? 'All' : `${tab.charAt(0) + tab.slice(1).toLowerCase()}s`}
          </button>
        ))}
      </div>

      <div className="space-y-2.5">
        {visible.length === 0 ? (
          <div className="rounded-2xl p-8 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            No categories in this tier yet.
          </div>
        ) : (
          visible.map((cat) => {
            const parent = active.find((p) => p.id === cat.parentCategoryId);
            const lvl = cat.level ?? 'GENERAL';
            const deckCount = collection.decks.filter(
              (d) =>
                !d.deletedAt &&
                (d.categoryId === cat.id ||
                  d.programCategoryId === cat.id ||
                  d.courseCategoryId === cat.id ||
                  d.topicCategoryId === cat.id),
            ).length;
            const cardCount = collection.cards.filter((c) => !c.deletedAt && c.categoryId === cat.id).length;
            return (
              <div key={cat.id} className="rounded-2xl p-4 rush-card flex items-center gap-3.5">
                <span
                  className="w-3 h-3 rounded-full shrink-0"
                  style={{ backgroundColor: cat.colorHex || '#A53860' }}
                />
                <div className="min-w-0 flex-1">
                  <div className="text-sm font-semibold truncate">{cat.name}</div>
                  <div className="text-xs tabular-nums truncate" style={{ color: 'var(--rush-on-muted)' }}>
                    {lvl.charAt(0) + lvl.slice(1).toLowerCase()}
                    {parent ? ` · inside ${parent.name}` : ''} · {deckCount} deck{deckCount === 1 ? '' : 's'} · {cardCount} card{cardCount === 1 ? '' : 's'}
                  </div>
                </div>
                <div className="flex items-center gap-1 shrink-0">
                  <button
                    type="button"
                    onClick={() => {
                      setEditing(cat);
                      setEditName(cat.name);
                      setEditColor(cat.colorHex || CATEGORY_SWATCHES[0]);
                    }}
                    aria-label={`Edit ${cat.name}`}
                    className="p-2 rounded-lg hover:opacity-75"
                  >
                    <Pencil className="w-4 h-4" />
                  </button>
                  <button
                    type="button"
                    onClick={() => onDeleteCategory(cat.id)}
                    aria-label={`Delete ${cat.name}`}
                    className="p-2 rounded-lg text-red-500 hover:bg-red-500/10"
                  >
                    <Trash2 className="w-4 h-4" />
                  </button>
                </div>
              </div>
            );
          })
        )}
      </div>

      {editing && (
        <div className="fixed inset-0 z-50 bg-black/50 backdrop-blur-xs flex items-center justify-center p-4">
          <form onSubmit={handleSaveEdit} className="w-full max-w-sm rounded-2xl p-6 rush-card space-y-4">
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold">Edit Category</h2>
              <button type="button" onClick={() => setEditing(null)} className="p-1.5 rounded-lg hover:opacity-75">
                <X className="w-4 h-4" />
              </button>
            </div>
            <div>
              <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Name
              </label>
              <input
                type="text"
                required
                autoFocus
                value={editName}
                onChange={(e) => setEditName(e.target.value)}
                className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              />
            </div>
            <div className="flex items-center gap-2">
              {CATEGORY_SWATCHES.map((hex) => (
                <button
                  key={hex}
                  type="button"
                  onClick={() => setEditColor(hex)}
                  aria-label={`Color ${hex}`}
                  className="w-6 h-6 rounded-full border-2"
                  style={{
                    backgroundColor: hex,
                    borderColor: editColor === hex ? '#ffffff' : 'transparent',
                  }}
                />
              ))}
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setEditing(null)}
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
                Save
              </button>
            </div>
          </form>
        </div>
      )}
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
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-5 pb-24">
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
              <h2 className="text-xs font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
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
              <h2 className="text-xs font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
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
              <h2 className="text-xs font-semibold tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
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
  collection,
  onSelectTheme,
  onUpdateSettings,
}: {
  collection: RushCollection;
  onSelectTheme: (key: RushThemeKey) => void;
  onUpdateSettings: (patch: Partial<AppSettings>) => void;
}) {
  const { settings } = collection;
  const timerPrefs = resolveStudyTimerPreferences(settings, collection.androidSettings);
  const desiredRetention = settings.desiredRetention ?? 0.9;
  const maxIntervalDays = settings.maxIntervalDays ?? 36500;
  const reviewOrder = settings.reviewOrder ?? 'DUE_FIRST';

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-6 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Settings</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Appearance, independent study timers, and FSRS-6 scheduling. Changes apply immediately and sync with Android.
        </p>
      </div>

      {/* Independent Study Timers (matching Android StudyTimerConfig.kt) */}
      <section className="rounded-2xl p-5 rush-card space-y-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <Clock className="w-5 h-5" style={{ color: 'var(--rush-primary)' }} />
            <div>
              <h2 className="text-base font-semibold">Study Timers</h2>
              <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                Flashcards and Multiple Choice timers are saved independently. Toggling off keeps your duration.
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            <label className="inline-flex items-center gap-2 text-xs cursor-pointer">
              <input
                type="checkbox"
                checked={timerPrefs.soundEnabled}
                onChange={(e) => onUpdateSettings({ timerSoundEnabled: e.target.checked })}
              />
              <span>Pop sound</span>
            </label>
            <button
              type="button"
              onClick={() => playTimerPopSound(true)}
              className="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg text-xs font-medium border hover:opacity-80"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              <Volume2 className="w-3.5 h-3.5" />
              <span>Test</span>
            </button>
          </div>
        </div>

        {/* Flashcards Timer */}
        <div className="p-4 rounded-xl border space-y-3" style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}>
          <div className="flex items-center justify-between gap-3">
            <div>
              <div className="text-sm font-semibold">Flashcards Timer (Basic &amp; Cloze)</div>
              <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                Default 15s · Current: {formatTimerLabel(timerPrefs.flashcard.durationSec)}
              </div>
            </div>
            <label className="inline-flex items-center gap-2 text-xs font-medium cursor-pointer">
              <input
                type="checkbox"
                checked={timerPrefs.flashcard.enabled}
                onChange={(e) => onUpdateSettings({ timerFlashcardEnabled: e.target.checked })}
              />
              <span>{timerPrefs.flashcard.enabled ? 'Enabled' : 'Disabled'}</span>
            </label>
          </div>

          <div className="flex flex-wrap items-center gap-1.5">
            {TIMER_BOUNDS.flashcardPresets.map((sec) => {
              const active = timerPrefs.flashcard.durationSec === sec;
              return (
                <button
                  key={sec}
                  type="button"
                  onClick={() => onUpdateSettings({ timerFlashcardSeconds: sec })}
                  className="px-2.5 py-1 rounded-lg text-xs font-medium tabular-nums border"
                  style={{
                    backgroundColor: active ? 'var(--rush-primary)' : 'transparent',
                    color: active ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
                    borderColor: active ? 'var(--rush-primary)' : 'var(--rush-border)',
                  }}
                >
                  {formatTimerLabel(sec)}
                </button>
              );
            })}
            <input
              type="number"
              min={TIMER_BOUNDS.minSec}
              max={TIMER_BOUNDS.maxSec}
              value={timerPrefs.flashcard.durationSec}
              onChange={(e) =>
                onUpdateSettings({
                  timerFlashcardSeconds: clampTimerSeconds(Number(e.target.value), TIMER_BOUNDS.flashcardDefaultSec),
                })
              }
              aria-label="Custom flashcard timer seconds"
              className="w-20 px-2.5 py-1 rounded-lg border bg-transparent text-xs tabular-nums outline-none ml-auto"
              style={{ borderColor: 'var(--rush-border)' }}
            />
          </div>
        </div>

        {/* Multiple Choice Timer */}
        <div className="p-4 rounded-xl border space-y-3" style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}>
          <div className="flex items-center justify-between gap-3">
            <div>
              <div className="text-sm font-semibold">Multiple Choice Timer (MCQ)</div>
              <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                Default 40s · Current: {formatTimerLabel(timerPrefs.multipleChoice.durationSec)}
              </div>
            </div>
            <label className="inline-flex items-center gap-2 text-xs font-medium cursor-pointer">
              <input
                type="checkbox"
                checked={timerPrefs.multipleChoice.enabled}
                onChange={(e) => onUpdateSettings({ timerMcqEnabled: e.target.checked })}
              />
              <span>{timerPrefs.multipleChoice.enabled ? 'Enabled' : 'Disabled'}</span>
            </label>
          </div>

          <div className="flex flex-wrap items-center gap-1.5">
            {TIMER_BOUNDS.mcqPresets.map((sec) => {
              const active = timerPrefs.multipleChoice.durationSec === sec;
              return (
                <button
                  key={sec}
                  type="button"
                  onClick={() => onUpdateSettings({ timerMcqSeconds: sec })}
                  className="px-2.5 py-1 rounded-lg text-xs font-medium tabular-nums border"
                  style={{
                    backgroundColor: active ? 'var(--rush-primary)' : 'transparent',
                    color: active ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
                    borderColor: active ? 'var(--rush-primary)' : 'var(--rush-border)',
                  }}
                >
                  {formatTimerLabel(sec)}
                </button>
              );
            })}
            <input
              type="number"
              min={TIMER_BOUNDS.minSec}
              max={TIMER_BOUNDS.maxSec}
              value={timerPrefs.multipleChoice.durationSec}
              onChange={(e) =>
                onUpdateSettings({
                  timerMcqSeconds: clampTimerSeconds(Number(e.target.value), TIMER_BOUNDS.mcqDefaultSec),
                })
              }
              aria-label="Custom MCQ timer seconds"
              className="w-20 px-2.5 py-1 rounded-lg border bg-transparent text-xs tabular-nums outline-none ml-auto"
              style={{ borderColor: 'var(--rush-border)' }}
            />
          </div>
        </div>
      </section>

      {/* FSRS-6 Scheduling */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <div className="flex items-center gap-2.5">
          <Sliders className="w-5 h-5" style={{ color: 'var(--rush-primary)' }} />
          <div>
            <h2 className="text-base font-semibold">FSRS-6 Scheduling</h2>
            <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
              21-parameter FSRS-6 engine matching Android FsrsScheduler.kt.
            </p>
          </div>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
          <div className="space-y-1.5">
            <label className="flex items-center justify-between text-xs font-medium">
              <span style={{ color: 'var(--rush-on-muted)' }}>Desired Retention</span>
              <span className="tabular-nums font-semibold">{Math.round(desiredRetention * 100)}%</span>
            </label>
            <input
              type="range"
              min={0.75}
              max={0.95}
              step={0.01}
              value={desiredRetention}
              onChange={(e) => onUpdateSettings({ desiredRetention: Number(e.target.value) })}
              className="w-full"
            />
          </div>

          <div className="space-y-1.5">
            <label className="block text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
              Max Interval (days)
            </label>
            <input
              type="number"
              min={30}
              max={36500}
              value={maxIntervalDays}
              onChange={(e) =>
                onUpdateSettings({ maxIntervalDays: Math.max(30, Math.min(36500, Math.round(Number(e.target.value) || 36500))) })
              }
              className="w-full px-3 py-2 rounded-xl border bg-transparent text-sm tabular-nums outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            />
          </div>

          <div className="space-y-1.5">
            <label className="block text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
              Review Order
            </label>
            <select
              value={reviewOrder}
              onChange={(e) =>
                onUpdateSettings({ reviewOrder: e.target.value as 'DUE_FIRST' | 'NEW_FIRST' | 'MIXED' })
              }
              className="w-full px-3 py-2 rounded-xl border bg-transparent text-sm outline-none"
              style={{ borderColor: 'var(--rush-border)' }}
            >
              <option value="DUE_FIRST">Due First</option>
              <option value="NEW_FIRST">New First</option>
              <option value="MIXED">Mixed</option>
            </select>
          </div>
        </div>
      </section>

      {/* Theme Gallery */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <h2 className="text-base font-semibold">Theme Gallery</h2>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          {RUSH_THEMES.map((theme) => {
            const active = theme.key === settings.themeKey;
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
