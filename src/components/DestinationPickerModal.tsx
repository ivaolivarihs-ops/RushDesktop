import React, { useEffect, useMemo, useState } from 'react';
import { Ban, Check, Folder, Layers, Search, X } from 'lucide-react';
import type { CategoryEntity, DeckEntity } from '../types/rush';
import { buildDeckCategorizationLabel } from '../utils/analyticsEngine';

/**
 * Collects rootDeckId and all of its descendant deck IDs across arbitrary nesting levels
 * with cycle protection (mirrors Android `DeckOrganizer.collectDescendantDeckIds`).
 */
export function collectDescendantDeckIds(rootDeckId: string, allDecks: readonly DeckEntity[]): Set<string> {
  const childrenByParent = new Map<string | null, DeckEntity[]>();
  for (const d of allDecks) {
    if (d.deletedAt != null) continue;
    const list = childrenByParent.get(d.parentDeckId) ?? [];
    list.push(d);
    childrenByParent.set(d.parentDeckId, list);
  }
  const result = new Set<string>();
  const queue: string[] = [rootDeckId];
  result.add(rootDeckId);
  while (queue.length > 0) {
    const current = queue.shift()!;
    for (const child of childrenByParent.get(current) ?? []) {
      if (!result.has(child.id)) {
        result.add(child.id);
        queue.push(child.id);
      }
    }
  }
  return result;
}

/**
 * Resolves a safe non-conflicting deck title inside `targetParentDeckId`
 * (appends `(2)`, `(3)`, ... when an active sibling shares the same title).
 */
export function resolveUniqueDeckTitle(
  desiredTitle: string,
  targetParentDeckId: string | null,
  existingTitlesLower: Set<string>,
): string {
  const clean = desiredTitle.trim() || 'Untitled Deck';
  if (!existingTitlesLower.has(clean.toLowerCase())) {
    return clean;
  }
  let counter = 2;
  while (existingTitlesLower.has(`${clean} (${counter})`.toLowerCase())) {
    counter++;
  }
  return `${clean} (${counter})`;
}

/**
 * Returns the full ancestor deck breadcrumb path from root down to `deck`.
 */
function buildDeckBreadcrumbPath(
  deck: DeckEntity,
  deckById: Map<string, DeckEntity>,
): { depth: number; pathLabel: string } {
  const chain: string[] = [];
  const visited = new Set<string>([deck.id]);
  let cursor: string | null = deck.parentDeckId;
  while (cursor && !visited.has(cursor)) {
    visited.add(cursor);
    const parent = deckById.get(cursor);
    if (!parent || parent.deletedAt != null) break;
    chain.unshift(parent.title);
    cursor = parent.parentDeckId;
  }
  return {
    depth: chain.length,
    pathLabel: chain.join(' › '),
  };
}

interface DestinationPickerModalProps {
  mode: 'decks' | 'cards';
  title: string;
  subtitle: string;
  confirmLabel: string;
  decks: DeckEntity[];
  categories: CategoryEntity[];
  blockedDeckIds: Set<string>;
  allowRoot?: boolean;
  onConfirm: (destinationDeckId: string | null) => void;
  onClose: () => void;
}

export function DestinationPickerModal({
  mode,
  title,
  subtitle,
  confirmLabel,
  decks,
  categories,
  blockedDeckIds,
  allowRoot = false,
  onConfirm,
  onClose,
}: DestinationPickerModalProps) {
  const [query, setQuery] = useState('');
  const [selectedId, setSelectedId] = useState<string | null | undefined>(allowRoot ? null : undefined);

  const activeDecks = useMemo(
    () => decks.filter((d) => d.deletedAt == null),
    [decks],
  );
  const activeCategories = useMemo(
    () => categories.filter((c) => c.deletedAt == null),
    [categories],
  );

  const deckById = useMemo(() => new Map(activeDecks.map((d) => [d.id, d])), [activeDecks]);

  // Build ordered hierarchy list (parent -> children DFS) for intuitive visual browsing
  const orderedEntries = useMemo(() => {
    const childrenByParent = new Map<string | null, DeckEntity[]>();
    for (const d of activeDecks) {
      const parentKey = d.parentDeckId && deckById.has(d.parentDeckId) ? d.parentDeckId : null;
      const list = childrenByParent.get(parentKey) ?? [];
      list.push(d);
      childrenByParent.set(parentKey, list);
    }
    for (const list of childrenByParent.values()) {
      list.sort((a, b) => a.title.localeCompare(b.title));
    }

    const out: {
      deck: DeckEntity;
      depth: number;
      pathLabel: string;
      categoryLabel: string;
      blocked: boolean;
      subdeckCount: number;
    }[] = [];

    const visited = new Set<string>();
    const walk = (parentKey: string | null, depth: number) => {
      for (const d of childrenByParent.get(parentKey) ?? []) {
        if (visited.has(d.id)) continue;
        visited.add(d.id);
        const bc = buildDeckBreadcrumbPath(d, deckById);
        const cat = buildDeckCategorizationLabel(d, activeCategories);
        out.push({
          deck: d,
          depth,
          pathLabel: bc.pathLabel,
          categoryLabel: cat,
          blocked: blockedDeckIds.has(d.id),
          subdeckCount: (childrenByParent.get(d.id) ?? []).length,
        });
        walk(d.id, depth + 1);
      }
    };
    walk(null, 0);
    return out;
  }, [activeCategories, activeDecks, blockedDeckIds, deckById]);

  const filteredEntries = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return orderedEntries;
    return orderedEntries.filter(
      (entry) =>
        entry.deck.title.toLowerCase().includes(q) ||
        entry.pathLabel.toLowerCase().includes(q) ||
        entry.categoryLabel.toLowerCase().includes(q),
    );
  }, [orderedEntries, query]);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      } else if (e.key === 'Enter' && selectedId !== undefined) {
        if (selectedId !== null && blockedDeckIds.has(selectedId)) return;
        e.preventDefault();
        onConfirm(selectedId);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [blockedDeckIds, onClose, onConfirm, selectedId]);

  const canConfirm =
    selectedId !== undefined && (selectedId === null ? allowRoot : !blockedDeckIds.has(selectedId));

  return (
    <div
      className="fixed inset-0 z-50 bg-black/55 backdrop-blur-xs flex items-center justify-center p-4"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-lg rounded-2xl p-5 rush-card flex flex-col max-h-[82vh] space-y-3.5"
      >
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 className="text-base font-bold leading-tight">{title}</h2>
            <p className="text-xs mt-0.5" style={{ color: 'var(--rush-on-muted)' }}>
              {subtitle}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close destination picker"
            className="p-1.5 rounded-lg hover:opacity-75 shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Search input */}
        <div
          className="flex items-center gap-2.5 px-3.5 py-2.5 rounded-xl border"
          style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
        >
          <Search className="w-4 h-4 shrink-0 opacity-65" />
          <input
            type="text"
            autoFocus
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search destination deck by name or category..."
            aria-label="Search destination decks"
            className="flex-1 bg-transparent text-sm outline-none"
          />
          {query && (
            <button
              type="button"
              onClick={() => setQuery('')}
              aria-label="Clear search"
              className="p-0.5 hover:opacity-75"
            >
              <X className="w-3.5 h-3.5" />
            </button>
          )}
        </div>

        {/* Hierarchy list */}
        <div
          className="flex-1 overflow-y-auto rounded-xl border divide-y min-h-[180px]"
          style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
        >
          {allowRoot && !query.trim() && (
            <button
              type="button"
              onClick={() => setSelectedId(null)}
              className="w-full px-3.5 py-2.5 text-left flex items-center gap-3 transition-colors"
              style={{
                borderColor: 'var(--rush-border)',
                backgroundColor: selectedId === null ? 'var(--rush-primary-container)' : 'transparent',
                color: selectedId === null ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
              }}
            >
              <Folder className="w-4 h-4 shrink-0" style={{ color: 'var(--rush-primary)' }} />
              <div className="min-w-0 flex-1">
                <div className="text-sm font-semibold">Top Level (Main Deck)</div>
                <div className="text-[11px] opacity-75">Move outside of any parent deck</div>
              </div>
              {selectedId === null && <Check className="w-4 h-4 shrink-0" />}
            </button>
          )}

          {filteredEntries.length === 0 ? (
            <div className="px-4 py-10 text-center text-xs" style={{ color: 'var(--rush-on-muted)' }}>
              No matching decks found.
            </div>
          ) : (
            filteredEntries.map((entry) => {
              const isSelected = selectedId === entry.deck.id;
              return (
                <button
                  key={entry.deck.id}
                  type="button"
                  disabled={entry.blocked}
                  onClick={() => setSelectedId(entry.deck.id)}
                  className="w-full py-2.5 pr-3.5 text-left flex items-center gap-2.5 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
                  style={{
                    paddingLeft: `${14 + Math.min(entry.depth, 5) * 18}px`,
                    borderColor: 'var(--rush-border)',
                    backgroundColor: isSelected ? 'var(--rush-primary-container)' : 'transparent',
                    color: isSelected ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                  }}
                >
                  {entry.blocked ? (
                    <Ban className="w-4 h-4 shrink-0 opacity-70" />
                  ) : entry.deck.isMainDeck || entry.subdeckCount > 0 ? (
                    <Folder className="w-4 h-4 shrink-0" style={{ color: 'var(--rush-primary)' }} />
                  ) : (
                    <Layers className="w-4 h-4 shrink-0 opacity-75" />
                  )}
                  <div className="min-w-0 flex-1">
                    <div className="text-sm font-medium truncate">
                      {entry.deck.title}
                      {entry.blocked && mode === 'decks' && (
                        <span className="ml-1.5 text-[10px] font-normal opacity-75">(invalid destination)</span>
                      )}
                    </div>
                    <div className="text-[11px] truncate opacity-75">
                      {entry.pathLabel ? `${entry.pathLabel} · ` : ''}
                      {entry.categoryLabel}
                      {entry.subdeckCount > 0 ? ` · ${entry.subdeckCount} subdeck${entry.subdeckCount === 1 ? '' : 's'}` : ''}
                    </div>
                  </div>
                  {isSelected && <Check className="w-4 h-4 shrink-0" />}
                </button>
              );
            })
          )}
        </div>

        <div className="flex items-center justify-end gap-2 pt-1">
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2 rounded-xl text-xs font-medium"
            style={{ backgroundColor: 'var(--rush-surface-2)' }}
          >
            Cancel
          </button>
          <button
            type="button"
            disabled={!canConfirm}
            onClick={() => canConfirm && onConfirm(selectedId ?? null)}
            className="px-4 py-2 rounded-xl text-xs font-semibold disabled:opacity-40"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            {confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}
