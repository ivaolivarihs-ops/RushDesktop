import React, { useMemo, useState } from 'react';
import {
  ArrowRight,
  BarChart2,
  Check,
  ChevronDown,
  ClipboardPaste,
  Copy,
  Download,
  Folder,
  FolderInput,
  FolderPlus,
  Pencil,
  Plus,
  Search,
  Sliders,
  Star,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import { RUSH_THEMES } from '../data/themes';
import type {
  AppSettings,
  CategoryEntity,
  CategoryLevel,
  CramDifficulty,
  DeckEntity,
  RushCollection,
  RushThemeKey,
  StudyCardFilter,
} from '../types/rush';
import { buildDeckCategorizationLabel } from '../utils/analyticsEngine';
import type { AppUpdateSnapshot } from '../utils/appUpdater';
import { AppUpdateSection } from './AppUpdateSection';
import {
  getEligibleDiagnosticMcqs,
  isWeeklyDiagnosticDue,
} from '../utils/diagnosticEngine';
import { resolveEffectiveCardType, resolveMcqMetadata } from '../utils/noteCodec';
import { createUuid } from '../utils/sha256';
import { MainDeckCard } from './AndroidDeckCard';
import { collectDescendantDeckIds } from './DestinationPickerModal';
import { RushBrandIcon } from './RushSurface';
import { StudyHeatmap } from './StudyHeatmap';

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
  selectedDeckIds = [],
  onSelectDeckIds,
  clipboardDeckCount = 0,
  onCopyDecks,
  onRequestPasteDecks,
  onRequestMoveDecks,
  onRequestDeleteDecks,
  onToggleFavoriteDeck,
  onTogglePinDeck,
  onToggleArchiveDeck,
  onOpenDeck,
  onOpenDeckNotes,
  onStartStudy,
  onCreateDeck,
  onNavigate,
}: {
  collection: RushCollection;
  selectedDeckIds?: string[];
  onSelectDeckIds?: (ids: string[]) => void;
  clipboardDeckCount?: number;
  onCopyDecks?: (ids: string[]) => void;
  onRequestPasteDecks?: () => void;
  onRequestMoveDecks?: (ids: string[]) => void;
  onRequestDeleteDecks?: (ids: string[]) => void;
  onToggleFavoriteDeck?: (deckId: string) => void;
  onTogglePinDeck?: (deckId: string) => void;
  onToggleArchiveDeck?: (deckId: string) => void;
  onOpenDeck: (deckId: string) => void;
  onOpenDeckNotes: (deckId: string) => void;
  onStartStudy?: (deckId: string, mode: 'RECALL' | 'CRAM', filter: StudyCardFilter, cramFilter?: CramDifficulty | 'ALL') => void;
  onCreateDeck: () => void;
  onNavigate: (
    dest: 'all_decks' | 'favorites' | 'stats' | 'diagnostic' | 'export' | 'import' | 'search' | 'categories' | 'settings' | 'sync',
  ) => void;
}) {
  const [anchorDeckId, setAnchorDeckId] = useState<string | null>(null);
  const activeDecks = useMemo(
    () =>
      collection.decks
        .filter((d) => !d.deletedAt && !d.isArchived)
        .sort((a, b) => Number(b.isPinned) - Number(a.isPinned) || b.updatedAt - a.updatedAt),
    [collection.decks],
  );
  const mainDecks = useMemo(() => {
    const activeIds = new Set(activeDecks.map((d) => d.id));
    return activeDecks.filter((d) => !d.parentDeckId || !activeIds.has(d.parentDeckId));
  }, [activeDecks]);
  const activeCards = useMemo(() => collection.cards.filter((c) => !c.deletedAt), [collection.cards]);
  const activeNotes = useMemo(() => collection.deckNotes.filter((n) => !n.deletedAt), [collection.deckNotes]);
  const activeCategories = useMemo(
    () => collection.categories.filter((c) => !c.deletedAt),
    [collection.categories],
  );
  const favoriteDecks = useMemo(
    () => activeDecks.filter((d) => d.isFavorite),
    [activeDecks],
  );
  const diagnosticDue = useMemo(() => isWeeklyDiagnosticDue(collection), [collection]);
  const eligibleMcqCount = useMemo(() => getEligibleDiagnosticMcqs(collection).length, [collection]);

  const homeDecks = mainDecks.slice(0, 6);
  const selectedSet = useMemo(() => new Set(selectedDeckIds), [selectedDeckIds]);

  const handleDeckSelectClick = (deckId: string, e: React.MouseEvent) => {
    if (!onSelectDeckIds) {
      onOpenDeck(deckId);
      return;
    }
    const mod = e.ctrlKey || e.metaKey;
    if (e.shiftKey && anchorDeckId) {
      const ids = homeDecks.map((d) => d.id);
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
    <div className="px-4 sm:px-6 lg:px-8 py-5 max-w-5xl mx-auto space-y-5 pb-24">
      {/* 1. Full-width Study Activity Heatmap */}
      <StudyHeatmap
        collection={collection}
        titleLabel="Study Activity"
        onTitleClick={() => onNavigate('stats')}
      />

      {/* 2. Full-width Smart Weekly Diagnostic Assessment Banner */}
      <button
        type="button"
        onClick={() => onNavigate('diagnostic')}
        className="w-full rounded-[22px] p-5 rush-card text-left flex flex-col gap-3 hover:-translate-y-[1px] transition-all"
        style={
          diagnosticDue
            ? {
                borderColor: '#ef4444',
                backgroundImage:
                  'linear-gradient(180deg, rgba(220,38,38,0.20) 0%, rgba(220,38,38,0.06) 100%)',
                boxShadow: '0 0 24px rgba(220,38,38,0.28), var(--rush-shadow)',
              }
            : {
                borderColor: 'var(--rush-border-strong)',
              }
        }
      >
        <div className="flex items-center gap-3">
          <div
            className="w-7 h-7 rounded-lg flex items-center justify-center shrink-0"
            style={{
              backgroundColor: 'var(--rush-on-surface)',
              color: 'var(--rush-surface)',
            }}
          >
            <BarChart2 className="w-4 h-4 stroke-[2.5]" />
          </div>
          <h2 className="text-lg sm:text-xl font-bold tracking-tight leading-tight">
            Smart Weekly Diagnostic Assessment
          </h2>
        </div>

        <p className="text-sm leading-snug" style={{ color: 'var(--rush-on-muted)' }}>
          Discover your weak areas and track your learning progress.
        </p>

        <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5 text-sm">
          <span style={{ color: diagnosticDue ? '#fca5a5' : 'var(--rush-on-muted)' }}>
            {diagnosticDue
              ? 'Weekly check due · Ready to start'
              : eligibleMcqCount === 0
                ? 'Add MCQs to unlock weekly check'
                : `Up to date · ${eligibleMcqCount} eligible MCQ${eligibleMcqCount === 1 ? '' : 's'}`}
          </span>
          <span
            className="inline-flex items-center gap-1.5 font-bold whitespace-nowrap"
            style={{ color: 'var(--rush-on-surface)' }}
          >
            <span>Start Assessment</span>
            <ArrowRight className="w-4 h-4" />
          </span>
        </div>
      </button>

      {/* 3. Favorites card with folder pills and View All */}
      <section className="rounded-[22px] p-5 rush-card space-y-4">
        <div className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-2">
            <Star
              className="w-5 h-5"
              fill="currentColor"
              style={{ color: 'var(--rush-on-surface)' }}
            />
            <h2 className="text-lg font-bold tracking-tight">Favorites</h2>
          </div>
          <button
            type="button"
            onClick={() => onNavigate('favorites')}
            className="text-sm font-semibold hover:opacity-75 transition-opacity"
            style={{ color: 'var(--rush-on-surface)' }}
          >
            View All
          </button>
        </div>

        {favoriteDecks.length === 0 ? (
          <p className="text-xs sm:text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            Star any deck to keep quick shortcuts here.
          </p>
        ) : (
          <div className="flex flex-wrap gap-2">
            {favoriteDecks.map((fav) => {
              const subtreeCount = collectDescendantDeckIds(fav.id, activeDecks).size - 1;
              return (
                <button
                  key={fav.id}
                  type="button"
                  onClick={() => onOpenDeck(fav.id)}
                  className="inline-flex items-center gap-2 px-4 py-2 rounded-full border text-xs sm:text-sm font-bold transition-colors hover:opacity-85 max-w-full"
                  style={{
                    backgroundColor: 'var(--rush-surface-3)',
                    borderColor: 'var(--rush-border)',
                    color: 'var(--rush-on-surface)',
                  }}
                >
                  <Folder className="w-4 h-4 shrink-0" fill="currentColor" />
                  <span className="truncate">
                    {fav.title}
                    {subtreeCount > 0 ? ` (${subtreeCount} subdeck${subtreeCount === 1 ? '' : 's'})` : ''}
                  </span>
                </button>
              );
            })}
          </div>
        )}
      </section>

      {/* 4. Equal-width Import | + Create | Export row */}
      <div className="grid grid-cols-3 gap-3 items-stretch">
        <button
          type="button"
          onClick={() => onNavigate('import')}
          className="h-12 rounded-2xl px-3 flex items-center justify-center gap-2 text-sm font-bold transition-opacity hover:opacity-90 border"
          style={{
            backgroundColor: 'var(--rush-on-surface)',
            color: 'var(--rush-surface)',
            borderColor: 'var(--rush-on-surface)',
          }}
        >
          <Download className="w-4 h-4 shrink-0" />
          <span>Import</span>
        </button>

        <button
          type="button"
          onClick={onCreateDeck}
          className="h-12 rounded-2xl px-3 rush-card flex items-center justify-center gap-2 text-sm font-bold transition-opacity hover:opacity-90 border"
          style={{ borderColor: 'var(--rush-border-strong)' }}
        >
          <Plus className="w-4 h-4 shrink-0" />
          <span>Create</span>
        </button>

        <button
          type="button"
          onClick={() => onNavigate('export')}
          className="h-12 rounded-2xl px-3 rush-card flex items-center justify-center gap-2 text-sm font-bold transition-opacity hover:opacity-90 border"
          style={{ borderColor: 'var(--rush-border-strong)' }}
        >
          <Upload className="w-4 h-4 shrink-0" />
          <span>Export</span>
        </button>
      </div>

      {/* 5. Decks grid */}
      <section className="space-y-3 pt-1">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <h2 className="text-xl font-bold tracking-tight">Decks</h2>
            <span className="hidden sm:inline text-[11px]" style={{ color: 'var(--rush-on-muted)' }}>
              Click to open · Ctrl+Click to select · Shift+Click range
            </span>
          </div>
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

        {(selectedDeckIds.length > 0 || clipboardDeckCount > 0) && (
          <div
            className="rounded-2xl px-4 py-2.5 rush-card flex flex-wrap items-center justify-between gap-2.5 text-xs"
            style={{ borderColor: 'var(--rush-primary)' }}
          >
            <div className="flex items-center gap-2 font-semibold tabular-nums">
              {selectedDeckIds.length > 0 ? (
                <span>{selectedDeckIds.length} deck{selectedDeckIds.length === 1 ? '' : 's'} selected</span>
              ) : (
                <span style={{ color: 'var(--rush-on-muted)' }}>
                  {clipboardDeckCount} deck{clipboardDeckCount === 1 ? '' : 's'} ready to move
                </span>
              )}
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
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4 items-stretch">
            {homeDecks.map((deck) => {
              const subtreeIds = collectDescendantDeckIds(deck.id, activeDecks);
              const cards = activeCards.filter((c) => subtreeIds.has(c.deckId));
              const notes = activeNotes.filter((n) => subtreeIds.has(n.deckId));
              const knownCount = cards.filter((c) => c.reviewCount > 0 && c.status === 'REVIEW').length;
              const newCount = cards.filter((c) => c.status === 'NEW').length;
              const learningCount = cards.filter((c) => c.status === 'LEARNING' || c.status === 'RELEARNING').length;
              const reviewCount = cards.filter((c) => c.status === 'REVIEW').length;
              const subdeckCount = subtreeIds.size - 1;

              return (
                <MainDeckCard
                  key={deck.id}
                  deck={deck}
                  subdeckCount={subdeckCount}
                  totalCards={cards.length}
                  knownCards={knownCount}
                  newCards={newCount}
                  learningCards={learningCount}
                  reviewCards={reviewCount}
                  noteCount={notes.length}
                  isSelected={selectedSet.has(deck.id)}
                  showSelectionBadge={selectedDeckIds.length > 0}
                  onSelect={(e) => handleDeckSelectClick(deck.id, e)}
                  onToggleSelectBadge={() => handleToggleDeckBadge(deck.id)}
                  onOpen={() => {
                    if (selectedDeckIds.length > 0 && onSelectDeckIds) onSelectDeckIds([]);
                    onOpenDeck(deck.id);
                  }}
                  onOpenNotes={() => onOpenDeckNotes(deck.id)}
                  onToggleFavorite={() => onToggleFavoriteDeck?.(deck.id)}
                  onTogglePin={onTogglePinDeck ? () => onTogglePinDeck(deck.id) : undefined}
                  onToggleArchive={onToggleArchiveDeck ? () => onToggleArchiveDeck(deck.id) : undefined}
                  onCopyForMove={onCopyDecks ? () => onCopyDecks([deck.id]) : undefined}
                  onMove={onRequestMoveDecks ? () => onRequestMoveDecks([deck.id]) : undefined}
                  onDelete={() => (onRequestDeleteDecks ? onRequestDeleteDecks([deck.id]) : undefined)}
                />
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
  onBulkUpdateCategories,
  onDeleteCategory,
}: {
  collection: RushCollection;
  onAddCategory: (cat: CategoryEntity) => void;
  onUpdateCategory: (cat: CategoryEntity) => void;
  onBulkUpdateCategories?: (cats: CategoryEntity[]) => void;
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
  const [editLevel, setEditLevel] = useState<CategoryLevel>('PROGRAM');
  const [editParentId, setEditParentId] = useState('');
  const [editColor, setEditColor] = useState('');

  // Multi-select & bulk Change Category controls
  const [multiSelectMode, setMultiSelectMode] = useState(false);
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [showBulkChangeModal, setShowBulkChangeModal] = useState(false);
  const [bulkLevel, setBulkLevel] = useState<CategoryLevel>('COURSE');
  const [bulkParentId, setBulkParentId] = useState('');

  const active = useMemo(
    () => collection.categories.filter((c) => !c.deletedAt),
    [collection.categories],
  );
  const activeById = useMemo(() => new Map(active.map((c) => [c.id, c])), [active]);

  // Pre-compute deck & card counts in O(N) once instead of O(categories * items) per render
  const { deckCountsByCat, cardCountsByCat } = useMemo(() => {
    const deckCounts = new Map<string, number>();
    const cardCounts = new Map<string, number>();
    const bump = (map: Map<string, number>, id?: string | null) => {
      if (!id) return;
      map.set(id, (map.get(id) ?? 0) + 1);
    };
    for (const d of collection.decks) {
      if (d.deletedAt) continue;
      const seen = new Set<string>();
      for (const id of [d.categoryId, d.programCategoryId, d.courseCategoryId, d.topicCategoryId]) {
        if (id && !seen.has(id)) {
          seen.add(id);
          bump(deckCounts, id);
        }
      }
    }
    for (const c of collection.cards) {
      if (c.deletedAt) continue;
      bump(cardCounts, c.categoryId);
    }
    return { deckCountsByCat: deckCounts, cardCountsByCat: cardCounts };
  }, [collection.cards, collection.decks]);

  const parentOptions = useMemo(() => {
    if (level === 'COURSE') return active.filter((c) => c.level === 'PROGRAM');
    if (level === 'TOPIC') return active.filter((c) => c.level === 'COURSE');
    if (level === 'GENERAL') return active.filter((c) => !c.level || c.level === 'GENERAL');
    return [];
  }, [active, level]);

  const editParentOptions = useMemo(() => {
    if (!editing) return [];
    if (editLevel === 'COURSE') return active.filter((c) => c.level === 'PROGRAM' && c.id !== editing.id);
    if (editLevel === 'TOPIC') return active.filter((c) => c.level === 'COURSE' && c.id !== editing.id);
    if (editLevel === 'GENERAL') return active.filter((c) => (!c.level || c.level === 'GENERAL') && c.id !== editing.id);
    return [];
  }, [active, editLevel, editing]);

  const selectedSet = useMemo(() => new Set(selectedIds), [selectedIds]);

  const bulkParentOptions = useMemo(() => {
    if (bulkLevel === 'COURSE') return active.filter((c) => c.level === 'PROGRAM' && !selectedSet.has(c.id));
    if (bulkLevel === 'TOPIC') return active.filter((c) => c.level === 'COURSE' && !selectedSet.has(c.id));
    if (bulkLevel === 'GENERAL') return active.filter((c) => (!c.level || c.level === 'GENERAL') && !selectedSet.has(c.id));
    return [];
  }, [active, bulkLevel, selectedSet]);

  const visible = useMemo(() => {
    if (filterLevel === 'ALL') return active;
    return active.filter((c) => (c.level ?? 'GENERAL') === filterLevel);
  }, [active, filterLevel]);

  const allVisibleSelected = visible.length > 0 && visible.every((c) => selectedSet.has(c.id));

  const toggleSelect = (id: string) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]));
  };

  const toggleSelectAllVisible = () => {
    if (allVisibleSelected) {
      const visSet = new Set(visible.map((v) => v.id));
      setSelectedIds((prev) => prev.filter((id) => !visSet.has(id)));
    } else {
      const merged = new Set([...selectedIds, ...visible.map((v) => v.id)]);
      setSelectedIds(Array.from(merged));
    }
  };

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
      level: editLevel,
      parentCategoryId: editLevel === 'PROGRAM' ? null : editParentId || null,
      colorHex: editColor || editing.colorHex,
      updatedAt: Date.now(),
    });
    setEditing(null);
  };

  const handleApplyBulkChange = (e: React.FormEvent) => {
    e.preventDefault();
    const targets = active.filter((c) => selectedSet.has(c.id));
    if (targets.length === 0) return;
    const now = Date.now();
    const updatedList: CategoryEntity[] = targets.map((cat) => ({
      ...cat,
      level: bulkLevel,
      parentCategoryId: bulkLevel === 'PROGRAM' ? null : bulkParentId || null,
      updatedAt: now,
    }));
    if (onBulkUpdateCategories) {
      onBulkUpdateCategories(updatedList);
    } else {
      for (const u of updatedList) onUpdateCategory(u);
    }
    setShowBulkChangeModal(false);
    setSelectedIds([]);
    setMultiSelectMode(false);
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
            className="px-3 py-2 rounded-xl border text-sm outline-none"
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
              className="px-3 py-2 rounded-xl border text-sm outline-none"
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

      {/* Tier filter tabs + upper-right Multi-Select & Change Category controls */}
      <div className="flex flex-wrap items-center justify-between gap-2.5">
        <div className="inline-flex flex-wrap items-center gap-1 p-1 rounded-xl" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
          {(['ALL', 'PROGRAM', 'COURSE', 'TOPIC', 'GENERAL'] as const).map((tab) => (
            <button
              key={tab}
              type="button"
              onClick={() => setFilterLevel(tab)}
              className="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap cursor-pointer"
              style={{
                backgroundColor: filterLevel === tab ? 'var(--rush-primary)' : 'transparent',
                color: filterLevel === tab ? 'var(--rush-on-primary)' : 'var(--rush-on-muted)',
              }}
            >
              {tab === 'ALL' ? 'All' : `${tab.charAt(0) + tab.slice(1).toLowerCase()}s`}
            </button>
          ))}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {multiSelectMode && visible.length > 0 && (
            <button
              type="button"
              onClick={toggleSelectAllVisible}
              className="px-3 py-1.5 rounded-xl border text-xs font-medium hover:opacity-85 cursor-pointer"
              style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
            >
              {allVisibleSelected ? 'Clear All' : 'Select All'}
            </button>
          )}
          <button
            type="button"
            aria-pressed={multiSelectMode}
            onClick={() => {
              if (multiSelectMode) {
                setMultiSelectMode(false);
                setSelectedIds([]);
              } else {
                setMultiSelectMode(true);
              }
            }}
            className="px-3 py-1.5 rounded-xl border text-xs font-medium transition-colors hover:opacity-85 cursor-pointer"
            style={{
              borderColor: multiSelectMode ? 'var(--rush-primary)' : 'var(--rush-border)',
              backgroundColor: multiSelectMode ? 'var(--rush-primary-container)' : 'var(--rush-surface-2)',
              color: multiSelectMode ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
            }}
          >
            {multiSelectMode ? `Selecting (${selectedIds.length})` : 'Multi-select'}
          </button>
          <button
            type="button"
            disabled={selectedIds.length === 0}
            onClick={() => {
              const first = activeById.get(selectedIds[0]);
              setBulkLevel(first?.level ?? 'COURSE');
              setBulkParentId(first?.parentCategoryId ?? '');
              setShowBulkChangeModal(true);
            }}
            className="px-3.5 py-1.5 rounded-xl text-xs font-semibold disabled:opacity-40 hover:opacity-90 transition-opacity cursor-pointer disabled:cursor-default"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            {selectedIds.length > 0 ? `Change Category (${selectedIds.length})` : 'Change Category'}
          </button>
        </div>
      </div>

      <div className="space-y-2.5">
        {visible.length === 0 ? (
          <div className="rounded-2xl p-8 text-center rush-card text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            No categories in this tier yet.
          </div>
        ) : (
          visible.map((cat) => {
            const parent = cat.parentCategoryId ? activeById.get(cat.parentCategoryId) : undefined;
            const lvl = cat.level ?? 'GENERAL';
            const deckCount = deckCountsByCat.get(cat.id) ?? 0;
            const cardCount = cardCountsByCat.get(cat.id) ?? 0;
            const isSelected = selectedSet.has(cat.id);
            return (
              <div
                key={cat.id}
                onClick={(e) => {
                  if (multiSelectMode || e.ctrlKey || e.metaKey) {
                    if (!multiSelectMode) setMultiSelectMode(true);
                    toggleSelect(cat.id);
                  }
                }}
                aria-selected={isSelected}
                className={`rounded-2xl p-4 rush-card flex items-center gap-3.5 border transition-colors ${
                  multiSelectMode ? 'cursor-pointer select-none' : ''
                }`}
                style={{
                  borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border)',
                  backgroundColor: isSelected
                    ? 'color-mix(in srgb, var(--rush-primary) 10%, var(--rush-surface))'
                    : undefined,
                }}
              >
                {multiSelectMode && (
                  <button
                    type="button"
                    aria-label={isSelected ? `Deselect ${cat.name}` : `Select ${cat.name}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      toggleSelect(cat.id);
                    }}
                    className="w-5 h-5 rounded-full border-2 flex items-center justify-center shrink-0 transition-colors"
                    style={{
                      borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
                      backgroundColor: isSelected ? 'var(--rush-primary)' : 'transparent',
                      color: isSelected ? 'var(--rush-on-primary)' : 'transparent',
                    }}
                  >
                    {isSelected && <Check className="w-3 h-3 stroke-[3]" />}
                  </button>
                )}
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
                <div className="flex items-center gap-1 shrink-0" onClick={(e) => e.stopPropagation()}>
                  <button
                    type="button"
                    onClick={() => {
                      setEditing(cat);
                      setEditName(cat.name);
                      setEditLevel(cat.level ?? 'GENERAL');
                      setEditParentId(cat.parentCategoryId ?? '');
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
        <div className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4" onClick={() => setEditing(null)}>
          <form onClick={(e) => e.stopPropagation()} onSubmit={handleSaveEdit} className="w-full max-w-sm rounded-2xl p-6 rush-card space-y-4">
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
            <div>
              <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Category Tier
              </label>
              <select
                value={editLevel}
                onChange={(e) => {
                  setEditLevel(e.target.value as CategoryLevel);
                  setEditParentId('');
                }}
                className="w-full px-3 py-2 rounded-xl border text-sm outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <option value="PROGRAM">Program</option>
                <option value="COURSE">Course</option>
                <option value="TOPIC">Topic</option>
                <option value="GENERAL">General</option>
              </select>
            </div>
            {editLevel !== 'PROGRAM' && (
              <div>
                <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                  Parent Category
                </label>
                <select
                  value={editParentId}
                  onChange={(e) => setEditParentId(e.target.value)}
                  className="w-full px-3 py-2 rounded-xl border text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  <option value="">No parent</option>
                  {editParentOptions.map((c) => (
                    <option key={c.id} value={c.id}>
                      Inside {c.name}
                    </option>
                  ))}
                </select>
              </div>
            )}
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

      {showBulkChangeModal && (
        <div
          className="fixed inset-0 z-50 bg-black/50 flex items-center justify-center p-4"
          onClick={() => setShowBulkChangeModal(false)}
        >
          <form
            onClick={(e) => e.stopPropagation()}
            onSubmit={handleApplyBulkChange}
            className="w-full max-w-sm rounded-2xl p-6 rush-card space-y-4"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-base font-bold">
                Change Category ({selectedIds.length})
              </h2>
              <button
                type="button"
                onClick={() => setShowBulkChangeModal(false)}
                aria-label="Close bulk change dialog"
                className="p-1.5 rounded-lg hover:opacity-75"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            <div>
              <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                Move selected to tier
              </label>
              <select
                value={bulkLevel}
                onChange={(e) => {
                  setBulkLevel(e.target.value as CategoryLevel);
                  setBulkParentId('');
                }}
                className="w-full px-3 py-2 rounded-xl border text-sm outline-none"
                style={{ borderColor: 'var(--rush-border)' }}
              >
                <option value="PROGRAM">Program</option>
                <option value="COURSE">Course</option>
                <option value="TOPIC">Topic</option>
                <option value="GENERAL">General</option>
              </select>
            </div>
            {bulkLevel !== 'PROGRAM' && (
              <div>
                <label className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                  Parent Category
                </label>
                <select
                  value={bulkParentId}
                  onChange={(e) => setBulkParentId(e.target.value)}
                  className="w-full px-3 py-2 rounded-xl border text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  <option value="">No parent</option>
                  {bulkParentOptions.map((c) => (
                    <option key={c.id} value={c.id}>
                      Inside {c.name}
                    </option>
                  ))}
                </select>
              </div>
            )}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowBulkChangeModal(false)}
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
                Apply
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
  onOpenCard,
  onOpenDeckNotes,
}: {
  collection: RushCollection;
  onOpenDeck: (deckId: string) => void;
  onOpenCard?: (deckId: string, cardId: string) => void;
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
              {results.cards.map((c) => {
                const eff = resolveEffectiveCardType(c);
                const mcqMeta = eff === 'MULTIPLE_CHOICE' ? resolveMcqMetadata(c) : null;
                const typeLabel =
                  eff === 'MULTIPLE_CHOICE'
                    ? mcqMeta?.isSata
                      ? 'SATA'
                      : 'MCQ'
                    : eff === 'CLOZE'
                      ? 'Cloze'
                      : 'Basic';
                const deckTitle = collection.decks.find((d) => d.id === c.deckId)?.title;
                return (
                  <button
                    key={c.id}
                    type="button"
                    onClick={() => (onOpenCard ? onOpenCard(c.deckId, c.id) : onOpenDeck(c.deckId))}
                    className="w-full text-left rounded-2xl p-4 rush-card hover:opacity-90 space-y-1 transition-all"
                  >
                    <div className="flex items-center gap-2 text-[11px] font-semibold" style={{ color: 'var(--rush-primary)' }}>
                      <span>{typeLabel}</span>
                      {deckTitle && (
                        <span className="truncate font-normal" style={{ color: 'var(--rush-on-muted)' }}>
                          · {deckTitle}
                        </span>
                      )}
                    </div>
                    <div className="text-sm font-medium">{mcqMeta ? mcqMeta.question : c.front}</div>
                    <div className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                      {c.back}
                    </div>
                  </button>
                );
              })}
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
  appUpdate,
}: {
  collection: RushCollection;
  onSelectTheme: (key: RushThemeKey) => void;
  onUpdateSettings: (patch: Partial<AppSettings>) => void;
  appUpdate?: {
    snapshot: AppUpdateSnapshot;
    onCheckForUpdates: () => void;
    onDownloadUpdate: () => void;
    onInstallUpdate: () => void;
    onTogglePrereleases: (enabled: boolean) => void;
    onOpenReleases: (url?: string) => void;
  };
}) {
  const { settings } = collection;
  const desiredRetention = settings.desiredRetention ?? 0.9;
  const maxIntervalDays = settings.maxIntervalDays ?? 36500;
  const reviewOrder = settings.reviewOrder ?? 'DUE_FIRST';
  const [fsrsExpanded, setFsrsExpanded] = useState(false);
  const [themeGalleryExpanded, setThemeGalleryExpanded] = useState(true);
  const reviewOrderLabel =
    reviewOrder === 'NEW_FIRST' ? 'New First' : reviewOrder === 'MIXED' ? 'Mixed' : 'Due First';
  const activeTheme = useMemo(
    () => RUSH_THEMES.find((t) => t.key === settings.themeKey) ?? RUSH_THEMES[0],
    [settings.themeKey],
  );

  return (
    <div className="px-4 sm:px-6 lg:px-8 py-6 max-w-4xl mx-auto space-y-6 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Settings</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Appearance, FSRS-6 scheduling, and in-app updates. Adjust study timers directly from the flashcard screen.
        </p>
      </div>

      {appUpdate && (
        <AppUpdateSection
          snapshot={appUpdate.snapshot}
          onCheckForUpdates={appUpdate.onCheckForUpdates}
          onDownloadUpdate={appUpdate.onDownloadUpdate}
          onInstallUpdate={appUpdate.onInstallUpdate}
          onTogglePrereleases={appUpdate.onTogglePrereleases}
          onOpenReleases={appUpdate.onOpenReleases}
        />
      )}

      {/* FSRS-6 Scheduling (Collapsible, collapsed by default to prevent accidental edits) */}
      <section className="rounded-2xl p-5 rush-card">
        <button
          type="button"
          onClick={() => setFsrsExpanded((prev) => !prev)}
          aria-expanded={fsrsExpanded}
          aria-controls="fsrs-scheduling-panel"
          className="w-full flex items-center justify-between gap-3 text-left cursor-pointer"
        >
          <div className="flex items-center gap-2.5 min-w-0">
            <Sliders className="w-5 h-5 shrink-0" style={{ color: 'var(--rush-primary)' }} />
            <div className="min-w-0">
              <h2 className="text-base font-semibold">FSRS-6 Scheduling</h2>
              <p className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                {fsrsExpanded
                  ? '21-parameter FSRS-6 engine matching Android FsrsScheduler.kt.'
                  : `Retention ${Math.round(desiredRetention * 100)}% · Max ${maxIntervalDays}d · ${reviewOrderLabel}`}
              </p>
            </div>
          </div>
          <ChevronDown
            className={`w-5 h-5 shrink-0 transition-transform duration-300 ease-in-out ${
              fsrsExpanded ? 'rotate-180' : 'rotate-0'
            }`}
            style={{ color: 'var(--rush-on-muted)' }}
          />
        </button>

        <div
          id="fsrs-scheduling-panel"
          className={`grid transition-[grid-template-rows,opacity,margin] duration-300 ease-in-out ${
            fsrsExpanded
              ? 'grid-rows-[1fr] opacity-100 mt-4'
              : 'grid-rows-[0fr] opacity-0 mt-0'
          }`}
        >
          <div className="overflow-hidden">
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-4 pb-0.5">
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
                  tabIndex={fsrsExpanded ? 0 : -1}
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
                  tabIndex={fsrsExpanded ? 0 : -1}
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
                  tabIndex={fsrsExpanded ? 0 : -1}
                  value={reviewOrder}
                  onChange={(e) =>
                    onUpdateSettings({ reviewOrder: e.target.value as 'DUE_FIRST' | 'NEW_FIRST' | 'MIXED' })
                  }
                  className="w-full px-3 py-2 rounded-xl border text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                >
                  <option value="DUE_FIRST">Due First</option>
                  <option value="NEW_FIRST">New First</option>
                  <option value="MIXED">Mixed</option>
                </select>
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* Theme Gallery (Collapsible) */}
      <section className="rounded-2xl p-5 rush-card">
        <button
          type="button"
          onClick={() => setThemeGalleryExpanded((prev) => !prev)}
          aria-expanded={themeGalleryExpanded}
          aria-controls="theme-gallery-panel"
          className="w-full flex items-center justify-between gap-3 text-left cursor-pointer"
        >
          <div className="min-w-0">
            <h2 className="text-base font-semibold">Theme Gallery</h2>
            {!themeGalleryExpanded && (
              <p className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                Active: {activeTheme.displayName}
              </p>
            )}
          </div>
          <ChevronDown
            className={`w-5 h-5 shrink-0 transition-transform duration-300 ease-in-out ${
              themeGalleryExpanded ? 'rotate-180' : 'rotate-0'
            }`}
            style={{ color: 'var(--rush-on-muted)' }}
          />
        </button>

        <div
          id="theme-gallery-panel"
          className={`grid transition-[grid-template-rows,opacity,margin] duration-300 ease-in-out ${
            themeGalleryExpanded
              ? 'grid-rows-[1fr] opacity-100 mt-4'
              : 'grid-rows-[0fr] opacity-0 mt-0'
          }`}
        >
          <div className="overflow-hidden">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pb-0.5">
              {RUSH_THEMES.map((theme) => {
                const active = theme.key === settings.themeKey;
                return (
                  <button
                    key={theme.key}
                    type="button"
                    tabIndex={themeGalleryExpanded ? 0 : -1}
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
          </div>
        </div>
      </section>
    </div>
  );
}
