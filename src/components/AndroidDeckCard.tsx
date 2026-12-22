import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import {
  Archive,
  BookOpen,
  Check,
  Copy,
  FileText,
  Folder,
  FolderInput,
  ListChecks,
  MoreVertical,
  Pencil,
  Pin,
  RotateCcw,
  Shapes,
  Star,
  Trash2,
  Upload,
  Zap,
} from 'lucide-react';
import type { CramDifficulty, DeckEntity, StudyCardFilter } from '../types/rush';

export interface FormatCardStats {
  total: number;
  newCount: number;
  learningCount: number;
  reviewCount: number;
  dueCount: number;
  easyCount: number;
  moderateCount: number;
  difficultCount: number;
}

interface DeckMenuItem {
  label: string;
  icon: React.ReactNode;
  onClick: () => void;
  danger?: boolean;
}

/**
 * Portals the 3-dot dropdown menu directly into document.body anchored to the
 * trigger button. Prevents `.rush-card` backdrop-filter containing blocks from
 * trapping the overlay or altering the deck card's box when opened.
 */
function DeckOptionsMenu({
  label,
  items,
}: {
  label: string;
  items: DeckMenuItem[];
}) {
  const [open, setOpen] = useState(false);
  const triggerRef = useRef<HTMLButtonElement | null>(null);
  const menuRef = useRef<HTMLDivElement | null>(null);
  const [pos, setPos] = useState<{ top: number; left: number; ready: boolean }>({
    top: 0,
    left: 0,
    ready: false,
  });

  useLayoutEffect(() => {
    if (!open || !triggerRef.current) return;
    const updatePosition = () => {
      const trigger = triggerRef.current;
      if (!trigger) return;
      const rect = trigger.getBoundingClientRect();
      const menuWidth = menuRef.current?.offsetWidth ?? 184;
      const menuHeight = menuRef.current?.offsetHeight ?? Math.min(360, items.length * 36 + 16);
      const margin = 8;

      let left = rect.right - menuWidth;
      if (left < margin) left = margin;
      if (left + menuWidth > window.innerWidth - margin) {
        left = Math.max(margin, window.innerWidth - menuWidth - margin);
      }

      let top = rect.bottom + 6;
      if (top + menuHeight > window.innerHeight - margin && rect.top - menuHeight - 6 >= margin) {
        top = rect.top - menuHeight - 6;
      } else if (top + menuHeight > window.innerHeight - margin) {
        top = Math.max(margin, window.innerHeight - menuHeight - margin);
      }

      setPos({ top, left, ready: true });
    };

    updatePosition();
    const raf = window.requestAnimationFrame(updatePosition);
    return () => window.cancelAnimationFrame(raf);
  }, [open, items.length]);

  useEffect(() => {
    if (!open) return;
    const handlePointerDown = (e: PointerEvent) => {
      const target = e.target as Node | null;
      if (
        (menuRef.current && target && menuRef.current.contains(target)) ||
        (triggerRef.current && target && triggerRef.current.contains(target))
      ) {
        return;
      }
      setOpen(false);
    };
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        setOpen(false);
      }
    };
    const handleClose = () => setOpen(false);

    document.addEventListener('pointerdown', handlePointerDown, true);
    document.addEventListener('keydown', handleKeyDown, true);
    window.addEventListener('resize', handleClose);
    window.addEventListener('scroll', handleClose, true);
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown, true);
      document.removeEventListener('keydown', handleKeyDown, true);
      window.removeEventListener('resize', handleClose);
      window.removeEventListener('scroll', handleClose, true);
    };
  }, [open]);

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        onClick={(e) => {
          e.stopPropagation();
          setOpen((prev) => !prev);
        }}
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={open}
        className="p-1.5 rounded-lg hover:opacity-80 transition-opacity"
      >
        <MoreVertical className="w-5 h-5" style={{ color: 'var(--rush-on-surface)' }} />
      </button>

      {open &&
        typeof document !== 'undefined' &&
        createPortal(
          <div
            ref={menuRef}
            role="menu"
            className="fixed z-[120] w-46 rounded-2xl p-1.5 shadow-2xl border space-y-0.5 backdrop-blur-xl"
            style={{
              top: pos.top,
              left: pos.left,
              visibility: pos.ready ? 'visible' : 'hidden',
              backgroundColor: 'var(--rush-bg-2)',
              borderColor: 'var(--rush-border-strong)',
              color: 'var(--rush-on-surface)',
              boxShadow: '0 18px 42px rgba(0,0,0,0.48)',
            }}
            onClick={(e) => e.stopPropagation()}
          >
            {items.map((item) => (
              <button
                key={item.label}
                type="button"
                role="menuitem"
                onClick={() => {
                  setOpen(false);
                  item.onClick();
                }}
                className={`w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-xs font-medium text-left transition-colors ${
                  item.danger ? 'text-red-500 hover:bg-red-500/10' : 'hover:bg-white/10'
                }`}
              >
                {item.icon}
                <span>{item.label}</span>
              </button>
            ))}
          </div>,
          document.body,
        )}
    </>
  );
}

interface AndroidDeckCardProps {
  deck: DeckEntity;
  subdeckCount: number;
  noteCount: number;
  categoryPath: string;
  flashcards: FormatCardStats;
  mcqs: FormatCardStats;
  isSelected: boolean;
  showSelectionBadge?: boolean;
  onSelect: (e: React.MouseEvent) => void;
  onToggleSelectBadge?: () => void;
  onOpen: () => void;
  onOpenNotes: () => void;
  onStartStudy?: (mode: 'RECALL' | 'CRAM', filter: StudyCardFilter, cramFilter?: CramDifficulty | 'ALL') => void;
  onToggleFavorite: () => void;
  onTogglePin?: () => void;
  onToggleArchive?: () => void;
  onExport?: () => void;
  onEdit?: () => void;
  onCopyForMove?: () => void;
  onMove?: () => void;
  onDelete: () => void;
  onClickCategory?: () => void;
  hideSelectionBadge?: boolean;
}

/**
 * Matches the RUSH Android Deck Card layout across its three states:
 * 1. Default: Folder + title, subdeck/flashcard/MCQ counts, star, menu, notes, description,
 *    Study Format buttons (Flashcards / Multiple Choice), Mode buttons (RECALL / CRAM), Category pill.
 * 2. RECALL expanded: New / Learning / Review / Due 2x2 colored tiles + START <FORMAT> RECALL CTA.
 * 3. CRAM expanded: Easy / Moderate / Difficult / ALL 2x2 selector + START <FORMAT> CRAM CTA.
 *
 * Selection uses Ctrl+Click (first click selects) and Shift+Click (range).
 * Plain click opens the deck directly.
 */
export function AndroidDeckCard({
  deck,
  subdeckCount,
  noteCount,
  categoryPath,
  flashcards,
  mcqs,
  isSelected,
  showSelectionBadge = false,
  onSelect,
  onToggleSelectBadge,
  onOpen,
  onOpenNotes,
  onStartStudy,
  onToggleFavorite,
  onTogglePin,
  onToggleArchive,
  onExport,
  onEdit,
  onCopyForMove,
  onMove,
  onDelete,
  onClickCategory,
  hideSelectionBadge = false,
}: AndroidDeckCardProps) {
  const [format, setFormat] = useState<StudyCardFilter>(() =>
    flashcards.total > 0 || mcqs.total === 0 ? 'FLASHCARDS' : 'MCQ',
  );
  const [expandedMode, setExpandedMode] = useState<'NONE' | 'RECALL' | 'CRAM'>('NONE');
  const [cramFilter, setCramFilter] = useState<CramDifficulty | 'ALL'>('ALL');

  const menuItems: DeckMenuItem[] = [
    { label: 'Open Deck', icon: <Folder className="w-3.5 h-3.5 shrink-0" />, onClick: onOpen },
    { label: `Deck Notes (${noteCount})`, icon: <BookOpen className="w-3.5 h-3.5 shrink-0" />, onClick: onOpenNotes },
    ...(onEdit ? [{ label: 'Edit', icon: <Pencil className="w-3.5 h-3.5 shrink-0" />, onClick: onEdit }] : []),
    ...(onExport ? [{ label: 'Export', icon: <Upload className="w-3.5 h-3.5 shrink-0" />, onClick: onExport }] : []),
    ...(onCopyForMove ? [{ label: 'Copy for Move', icon: <Copy className="w-3.5 h-3.5 shrink-0" />, onClick: onCopyForMove }] : []),
    ...(onMove ? [{ label: 'Move', icon: <FolderInput className="w-3.5 h-3.5 shrink-0" />, onClick: onMove }] : []),
    ...(onTogglePin ? [{ label: deck.isPinned ? 'Unpin' : 'Pin', icon: <Pin className="w-3.5 h-3.5 shrink-0" />, onClick: onTogglePin }] : []),
    ...(onToggleArchive ? [{ label: deck.isArchived ? 'Unarchive' : 'Archive', icon: <Archive className="w-3.5 h-3.5 shrink-0" />, onClick: onToggleArchive }] : []),
    { label: 'Delete', icon: <Trash2 className="w-3.5 h-3.5 shrink-0" />, onClick: onDelete, danger: true },
  ];

  const activeStats = format === 'FLASHCARDS' ? flashcards : mcqs;
  const formatLabelUpper = format === 'FLASHCARDS' ? 'FLASHCARDS' : 'MULTIPLE CHOICE';

  const cramSelectionCount =
    cramFilter === 'EASY'
      ? activeStats.easyCount
      : cramFilter === 'MODERATE'
        ? activeStats.moderateCount
        : cramFilter === 'DIFFICULT'
          ? activeStats.difficultCount
          : activeStats.total;

  const metaParts: string[] = [];
  if (subdeckCount > 0) {
    metaParts.push(`${subdeckCount} subdeck${subdeckCount === 1 ? '' : 's'}`);
  }
  metaParts.push(`${flashcards.total} flashcard${flashcards.total === 1 ? '' : 's'}`);
  metaParts.push(`${mcqs.total} MCQ`);

  const displayCategory =
    categoryPath && categoryPath !== 'Uncategorized' ? categoryPath : 'No category';

  const handleCardClick = (e: React.MouseEvent) => {
    if ((e.target as HTMLElement).closest('button, [role="menu"]')) return;
    if (e.ctrlKey || e.metaKey || e.shiftKey) {
      onSelect(e);
      return;
    }
    onOpen();
  };

  const handleStart = (mode: 'RECALL' | 'CRAM') => {
    if (onStartStudy) {
      onStartStudy(mode, format, mode === 'CRAM' ? cramFilter : 'ALL');
    } else {
      onOpen();
    }
  };

  return (
    <div
      className="relative group select-none"
      onClick={handleCardClick}
      role="article"
      aria-selected={isSelected}
      tabIndex={0}
      onKeyDown={(e) => {
        if (e.key === 'Enter' && e.target === e.currentTarget) {
          e.preventDefault();
          onOpen();
        }
      }}
    >
      <div
        className="rounded-2xl p-5 rush-card flex flex-col gap-3.5 transition-all cursor-pointer border"
        style={{
          borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
          boxShadow: isSelected
            ? '0 0 0 2px var(--rush-primary), var(--rush-shadow)'
            : 'var(--rush-shadow)',
          backgroundImage: isSelected
            ? 'linear-gradient(0deg, color-mix(in srgb, var(--rush-primary) 9%, transparent), color-mix(in srgb, var(--rush-primary) 9%, transparent))'
            : undefined,
        }}
      >
        {/* Top Row: Folder + Title/Meta on left; Star + Menu + Notes below on right */}
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-start gap-2.5 min-w-0 flex-1">
            <Folder
              className="w-6 h-6 shrink-0 mt-0.5"
              fill="currentColor"
              style={{ color: 'var(--rush-on-surface)' }}
            />
            <div className="min-w-0 flex-1">
              <div className="flex items-center gap-1.5 min-w-0">
                <h3 className="text-lg sm:text-xl font-bold leading-tight tracking-tight truncate">
                  {deck.title}
                </h3>
                {deck.isPinned && (
                  <Pin
                    className="w-3.5 h-3.5 shrink-0 opacity-80"
                    style={{ color: 'var(--rush-primary)' }}
                  />
                )}
              </div>
              <p
                className="text-xs sm:text-[13px] tabular-nums mt-0.5 truncate"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                {metaParts.join(' · ')}
              </p>
            </div>
          </div>

          <div
            className="flex flex-col items-end gap-1.5 shrink-0"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center gap-0.5">
              <button
                type="button"
                onClick={onToggleFavorite}
                aria-label={deck.isFavorite ? 'Remove from favorites' : 'Add to favorites'}
                title={deck.isFavorite ? 'Unfavorite' : 'Favorite'}
                className="p-1.5 rounded-lg hover:opacity-80 transition-opacity"
              >
                <Star
                  className="w-5 h-5"
                  fill={deck.isFavorite ? 'currentColor' : 'none'}
                  style={{ color: deck.isFavorite ? 'var(--rush-primary)' : 'var(--rush-on-surface)' }}
                />
              </button>

              <DeckOptionsMenu label={`Options for ${deck.title}`} items={menuItems} />
            </div>

            <button
              type="button"
              onClick={onOpenNotes}
              aria-label={`Open notes for ${deck.title} (${noteCount})`}
              title={`Deck Notes (${noteCount})`}
              className="p-1 rounded-lg hover:opacity-80 transition-opacity mr-0.5"
            >
              <BookOpen className="w-5 h-5" style={{ color: 'var(--rush-on-surface)' }} />
            </button>
          </div>
        </div>

        {/* Description */}
        {deck.description && (
          <p
            className="text-sm leading-snug line-clamp-2"
            style={{ color: 'var(--rush-on-muted)' }}
          >
            {deck.description}
          </p>
        )}

        {/* Choose Study Format */}
        <div className="space-y-2.5">
          <div
            className="text-[13px] font-medium"
            style={{ color: 'var(--rush-on-muted)' }}
          >
            Choose Study Format
          </div>

          <div className="grid grid-cols-2 gap-2.5" onClick={(e) => e.stopPropagation()}>
            <button
              type="button"
              aria-pressed={format === 'FLASHCARDS'}
              onClick={() => setFormat('FLASHCARDS')}
              className="rounded-xl px-3.5 py-2.5 border text-left flex items-center gap-2.5 transition-all"
              style={{
                borderColor: format === 'FLASHCARDS' ? 'var(--rush-on-surface)' : 'var(--rush-border-strong)',
                background:
                  format === 'FLASHCARDS'
                    ? 'linear-gradient(135deg, color-mix(in srgb, var(--rush-on-surface) 18%, var(--rush-surface-2)) 0%, var(--rush-surface-2) 100%)'
                    : 'var(--rush-surface-2)',
                color: 'var(--rush-on-surface)',
              }}
            >
              <FileText className="w-4 h-4 shrink-0 opacity-90" />
              <div className="min-w-0">
                <div className="text-sm font-bold leading-tight truncate">Flashcards</div>
                <div className="text-[11px] tabular-nums opacity-75">
                  {flashcards.total} card{flashcards.total === 1 ? '' : 's'}
                </div>
              </div>
            </button>

            <button
              type="button"
              aria-pressed={format === 'MCQ'}
              onClick={() => setFormat('MCQ')}
              className="rounded-xl px-3.5 py-2.5 border text-left flex items-center gap-2.5 transition-all"
              style={{
                borderColor: format === 'MCQ' ? 'var(--rush-on-surface)' : 'var(--rush-border-strong)',
                background:
                  format === 'MCQ'
                    ? 'linear-gradient(135deg, color-mix(in srgb, var(--rush-on-surface) 18%, var(--rush-surface-2)) 0%, var(--rush-surface-2) 100%)'
                    : 'var(--rush-surface-2)',
                color: 'var(--rush-on-surface)',
              }}
            >
              <ListChecks className="w-4 h-4 shrink-0 opacity-90" />
              <div className="min-w-0">
                <div className="text-sm font-bold leading-tight truncate">Multiple Choice</div>
                <div className="text-[11px] tabular-nums opacity-75">
                  {mcqs.total} card{mcqs.total === 1 ? '' : 's'}
                </div>
              </div>
            </button>
          </div>

          {/* Mode Toggle Row: RECALL | CRAM */}
          <div className="grid grid-cols-2 gap-2.5" onClick={(e) => e.stopPropagation()}>
            <button
              type="button"
              aria-expanded={expandedMode === 'RECALL'}
              onClick={() => setExpandedMode((prev) => (prev === 'RECALL' ? 'NONE' : 'RECALL'))}
              className="rounded-xl px-4 py-2.5 border flex items-center justify-center gap-2 text-xs sm:text-sm font-bold tracking-wide transition-colors"
              style={
                expandedMode === 'RECALL'
                  ? {
                      backgroundColor: 'var(--rush-on-surface)',
                      color: 'var(--rush-surface)',
                      borderColor: 'var(--rush-on-surface)',
                    }
                  : {
                      backgroundColor: 'var(--rush-surface-2)',
                      color: 'var(--rush-on-surface)',
                      borderColor: 'var(--rush-border-strong)',
                    }
              }
            >
              <RotateCcw className="w-4 h-4 shrink-0" />
              <span>RECALL</span>
            </button>

            <button
              type="button"
              aria-expanded={expandedMode === 'CRAM'}
              onClick={() => setExpandedMode((prev) => (prev === 'CRAM' ? 'NONE' : 'CRAM'))}
              className="rounded-xl px-4 py-2.5 border flex items-center justify-center gap-2 text-xs sm:text-sm font-bold tracking-wide transition-colors"
              style={
                expandedMode === 'CRAM'
                  ? {
                      backgroundColor: 'var(--rush-on-surface)',
                      color: 'var(--rush-surface)',
                      borderColor: 'var(--rush-on-surface)',
                    }
                  : {
                      backgroundColor: 'var(--rush-surface-2)',
                      color: 'var(--rush-on-surface)',
                      borderColor: 'var(--rush-border-strong)',
                    }
              }
            >
              <Zap className="w-4 h-4 shrink-0" />
              <span>CRAM</span>
            </button>
          </div>
        </div>

        {/* Expanded RECALL Panel (matches attached screenshot 2) */}
        {expandedMode === 'RECALL' && (
          <div className="space-y-2.5 pt-0.5" onClick={(e) => e.stopPropagation()}>
            <div className="grid grid-cols-2 gap-2.5">
              <div
                className="rounded-xl px-3 py-2 text-center text-xs sm:text-[13px] font-bold tabular-nums"
                style={{ backgroundColor: '#2E3A4D', color: '#F1F5F9' }}
              >
                New ({activeStats.newCount})
              </div>
              <div
                className="rounded-xl px-3 py-2 text-center text-xs sm:text-[13px] font-bold tabular-nums"
                style={{ backgroundColor: '#D4A017', color: '#FFFFFF' }}
              >
                Learning ({activeStats.learningCount})
              </div>
              <div
                className="rounded-xl px-3 py-2 text-center text-xs sm:text-[13px] font-bold tabular-nums"
                style={{ backgroundColor: '#16834B', color: '#FFFFFF' }}
              >
                Review ({activeStats.reviewCount})
              </div>
              <div
                className="rounded-xl px-3 py-2 text-center text-xs sm:text-[13px] font-bold tabular-nums"
                style={{ backgroundColor: '#C43E43', color: '#FFFFFF' }}
              >
                Due ({activeStats.dueCount})
              </div>
            </div>

            <button
              type="button"
              disabled={activeStats.total === 0}
              onClick={() => handleStart('RECALL')}
              className="w-full py-3 rounded-xl text-xs sm:text-sm font-bold tracking-wider uppercase transition-opacity hover:opacity-90 disabled:opacity-40"
              style={{
                backgroundColor: 'var(--rush-on-surface)',
                color: 'var(--rush-surface)',
              }}
            >
              START {formatLabelUpper} RECALL
            </button>
          </div>
        )}

        {/* Expanded CRAM Panel (matches attached screenshot 3) */}
        {expandedMode === 'CRAM' && (
          <div className="space-y-2.5 pt-0.5" onClick={(e) => e.stopPropagation()}>
            <div className="text-[13px] font-medium" style={{ color: 'var(--rush-on-muted)' }}>
              Select difficulty:
            </div>

            <div className="grid grid-cols-2 gap-2.5">
              {(
                [
                  {
                    lvl: 'EASY' as const,
                    label: `Easy (${activeStats.easyCount})`,
                    fg: 'var(--rush-cram-easy-fg)',
                    border: '#16834B',
                    idleBg: 'rgba(22, 131, 75, 0.14)',
                    activeBg: 'rgba(22, 131, 75, 0.32)',
                  },
                  {
                    lvl: 'MODERATE' as const,
                    label: `Moderate (${activeStats.moderateCount})`,
                    fg: 'var(--rush-cram-moderate-fg)',
                    border: '#D4A017',
                    idleBg: 'rgba(212, 160, 23, 0.14)',
                    activeBg: 'rgba(212, 160, 23, 0.32)',
                  },
                  {
                    lvl: 'DIFFICULT' as const,
                    label: `Difficult (${activeStats.difficultCount})`,
                    fg: 'var(--rush-cram-difficult-fg)',
                    border: '#C43E43',
                    idleBg: 'rgba(196, 62, 67, 0.14)',
                    activeBg: 'rgba(196, 62, 67, 0.32)',
                  },
                  {
                    lvl: 'ALL' as const,
                    label: `ALL (${activeStats.total})`,
                    fg: 'var(--rush-on-surface)',
                    border: 'var(--rush-on-surface)',
                    idleBg: 'var(--rush-surface-2)',
                    activeBg: 'var(--rush-surface-3)',
                  },
                ]
              ).map((item) => {
                const active = cramFilter === item.lvl;
                return (
                  <button
                    key={item.lvl}
                    type="button"
                    aria-pressed={active}
                    onClick={() => setCramFilter(item.lvl)}
                    className="rounded-xl px-3 py-2 text-center text-xs sm:text-[13px] font-bold tabular-nums border transition-all"
                    style={{
                      color: item.fg,
                      borderColor: active ? item.border : `color-mix(in srgb, ${item.border} 45%, transparent)`,
                      backgroundColor: active ? item.activeBg : item.idleBg,
                      boxShadow: active ? `inset 0 0 0 1px ${item.border}` : undefined,
                    }}
                  >
                    {item.label}
                  </button>
                );
              })}
            </div>

            <button
              type="button"
              disabled={cramSelectionCount === 0}
              onClick={() => handleStart('CRAM')}
              className="w-full py-3 rounded-xl text-xs sm:text-sm font-bold tracking-wider uppercase transition-opacity hover:opacity-90 disabled:opacity-40"
              style={{
                backgroundColor: 'var(--rush-on-surface)',
                color: 'var(--rush-surface)',
              }}
            >
              START {formatLabelUpper} CRAM
            </button>
          </div>
        )}

        {/* Bottom Category pill (clickable to edit category when onClickCategory is provided) */}
        <div className="pt-0.5 flex items-center" onClick={(e) => e.stopPropagation()}>
          {onClickCategory ? (
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onClickCategory();
              }}
              title="Click to change category"
              aria-label={`Change category (currently ${displayCategory})`}
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full border text-xs font-medium max-w-full cursor-pointer transition-colors hover:brightness-125"
              style={{
                borderColor: 'var(--rush-border-strong)',
                color: 'var(--rush-on-surface)',
                backgroundColor: 'var(--rush-surface-2)',
              }}
            >
              <Shapes className="w-3.5 h-3.5 shrink-0 opacity-85" />
              <span className="truncate">Category: {displayCategory}</span>
            </button>
          ) : (
            <div
              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full border text-xs font-medium max-w-full"
              style={{
                borderColor: 'var(--rush-border-strong)',
                color: 'var(--rush-on-surface)',
                backgroundColor: 'var(--rush-surface-2)',
              }}
            >
              <Shapes className="w-3.5 h-3.5 shrink-0 opacity-85" />
              <span className="truncate">Category: {displayCategory}</span>
            </div>
          )}
        </div>
      </div>

      {/* Selection badge (shown when selected, in selection mode, or on hover) */}
      {!hideSelectionBadge && (
        <button
          type="button"
          aria-label={isSelected ? `Deselect ${deck.title}` : `Select ${deck.title}`}
          onClick={(e) => {
            e.stopPropagation();
            if (onToggleSelectBadge) {
              onToggleSelectBadge();
            } else {
              onSelect({ ...e, ctrlKey: true } as React.MouseEvent);
            }
          }}
          className={`absolute -top-2 -left-2 w-5 h-5 rounded-full flex items-center justify-center border-2 transition-opacity ${
            showSelectionBadge || isSelected ? 'opacity-100' : 'opacity-0 group-hover:opacity-100'
          }`}
          style={{
            backgroundColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-surface-2)',
            borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
            color: isSelected ? 'var(--rush-on-primary)' : 'transparent',
          }}
        >
          {isSelected && <Check className="w-3 h-3 stroke-[3]" />}
        </button>
      )}
    </div>
  );
}

interface MainDeckCardProps {
  deck: DeckEntity;
  subdeckCount: number;
  totalCards: number;
  knownCards: number;
  newCards: number;
  learningCards: number;
  reviewCards: number;
  noteCount?: number;
  isSelected: boolean;
  showSelectionBadge?: boolean;
  onSelect: (e: React.MouseEvent) => void;
  onToggleSelectBadge?: () => void;
  onOpen: () => void;
  onOpenNotes: () => void;
  onToggleFavorite: () => void;
  onTogglePin?: () => void;
  onToggleArchive?: () => void;
  onEdit?: () => void;
  onCopyForMove?: () => void;
  onMove?: () => void;
  onDelete: () => void;
}

/**
 * Matches the RUSH Android Main / Major Deck Card reference:
 * - Top row: outlined `{subdeckCount} Subdecks` pill, Star favorite, Three-dot menu.
 * - Bottom row: Bold title, `{totalCards} Cards`, color-coded New / Learning / Review counts,
 *   and right-aligned circular SVG progress ring with percentage.
 *
 * Selection uses Ctrl+Click (first click selects) and Shift+Click (range).
 * Plain click opens the deck directly.
 */
export function MainDeckCard({
  deck,
  subdeckCount,
  totalCards,
  knownCards,
  newCards,
  learningCards,
  reviewCards,
  noteCount = 0,
  isSelected,
  showSelectionBadge = false,
  onSelect,
  onToggleSelectBadge,
  onOpen,
  onOpenNotes,
  onToggleFavorite,
  onTogglePin,
  onToggleArchive,
  onEdit,
  onCopyForMove,
  onMove,
  onDelete,
}: MainDeckCardProps) {
  const menuItems: DeckMenuItem[] = [
    { label: 'Open Deck', icon: <Folder className="w-3.5 h-3.5 shrink-0" />, onClick: onOpen },
    { label: `Deck Notes (${noteCount})`, icon: <BookOpen className="w-3.5 h-3.5 shrink-0" />, onClick: onOpenNotes },
    ...(onEdit ? [{ label: 'Edit', icon: <Pencil className="w-3.5 h-3.5 shrink-0" />, onClick: onEdit }] : []),
    ...(onCopyForMove ? [{ label: 'Copy for Move', icon: <Copy className="w-3.5 h-3.5 shrink-0" />, onClick: onCopyForMove }] : []),
    ...(onMove ? [{ label: 'Move', icon: <FolderInput className="w-3.5 h-3.5 shrink-0" />, onClick: onMove }] : []),
    ...(onTogglePin ? [{ label: deck.isPinned ? 'Unpin' : 'Pin', icon: <Pin className="w-3.5 h-3.5 shrink-0" />, onClick: onTogglePin }] : []),
    ...(onToggleArchive ? [{ label: deck.isArchived ? 'Unarchive' : 'Archive', icon: <Archive className="w-3.5 h-3.5 shrink-0" />, onClick: onToggleArchive }] : []),
    { label: 'Delete', icon: <Trash2 className="w-3.5 h-3.5 shrink-0" />, onClick: onDelete, danger: true },
  ];

  const progress = totalCards > 0 ? Math.min(100, Math.round((knownCards / totalCards) * 100)) : 0;
  const ringRadius = 27;
  const circumference = 2 * Math.PI * ringRadius;
  const strokeDashoffset = circumference * (1 - progress / 100);

  const handleCardClick = (e: React.MouseEvent) => {
    if ((e.target as HTMLElement).closest('button, [role="menu"]')) return;
    if (e.ctrlKey || e.metaKey || e.shiftKey) {
      onSelect(e);
      return;
    }
    onOpen();
  };

  const titleLen = deck.title.trim().length;
  const titleSizeClass =
    titleLen <= 22
      ? 'text-lg sm:text-xl'
      : titleLen <= 48
        ? 'text-base sm:text-[17px]'
        : 'text-sm sm:text-[15px]';

  return (
    <div
      className="relative group select-none h-full"
      onClick={handleCardClick}
      role="article"
      aria-selected={isSelected}
      tabIndex={0}
      onKeyDown={(e) => {
        if (e.key === 'Enter' && e.target === e.currentTarget) {
          e.preventDefault();
          onOpen();
        }
      }}
    >
      <div
        className="rounded-[22px] p-5 rush-card flex flex-col justify-between gap-4 min-h-[172px] h-full transition-all cursor-pointer border"
        style={{
          borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
          boxShadow: isSelected
            ? '0 0 0 2px var(--rush-primary), var(--rush-shadow)'
            : 'var(--rush-shadow)',
          backgroundImage: isSelected
            ? 'linear-gradient(0deg, color-mix(in srgb, var(--rush-primary) 9%, transparent), color-mix(in srgb, var(--rush-primary) 9%, transparent))'
            : undefined,
        }}
      >
        {/* Top Row: Subdecks badge | Star | Menu */}
        <div className="flex items-center justify-between gap-3">
          <span
            className="inline-flex items-center px-3 py-1 rounded-xl border text-xs sm:text-[13px] font-semibold tabular-nums"
            style={{
              borderColor: 'var(--rush-border-strong)',
              backgroundColor: 'var(--rush-surface-2)',
              color: 'var(--rush-on-surface)',
            }}
          >
            {subdeckCount} Subdeck{subdeckCount === 1 ? '' : 's'}
          </span>

          <div
            className="flex items-center gap-1 shrink-0"
            onClick={(e) => e.stopPropagation()}
          >
            <button
              type="button"
              onClick={onToggleFavorite}
              aria-label={deck.isFavorite ? 'Remove from favorites' : 'Add to favorites'}
              title={deck.isFavorite ? 'Unfavorite' : 'Favorite'}
              className="p-1.5 rounded-lg hover:opacity-80 transition-opacity"
            >
              <Star
                className="w-5 h-5"
                fill={deck.isFavorite ? 'currentColor' : 'none'}
                style={{ color: deck.isFavorite ? 'var(--rush-on-surface)' : 'var(--rush-on-muted)' }}
              />
            </button>

            <DeckOptionsMenu label={`Options for ${deck.title}`} items={menuItems} />
          </div>
        </div>

        {/* Bottom Row: Full wrapping Title + Card count + New/Learning/Review | Circular Progress Ring */}
        <div className="flex items-end justify-between gap-4 mt-auto">
          <div className="min-w-0 flex-1 space-y-1.5">
            <div className="flex items-start gap-1.5 min-w-0">
              <h3 className={`${titleSizeClass} font-bold leading-snug tracking-tight break-words line-clamp-3`}>
                {deck.title}
              </h3>
              {deck.isPinned && (
                <Pin
                  className="w-3.5 h-3.5 shrink-0 opacity-80 mt-1"
                  style={{ color: 'var(--rush-primary)' }}
                />
              )}
            </div>

            <div className="space-y-0.5">
              <div className="text-sm tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {totalCards} Card{totalCards === 1 ? '' : 's'}
              </div>

              <div className="flex items-center gap-1.5 text-sm font-bold tabular-nums">
                <span className="text-[#1D4ED8] dark:text-[#60A5FA]" title="New cards">
                  {newCards}
                </span>
                <span style={{ color: 'var(--rush-on-muted)' }}>/</span>
                <span className="text-[#B45309] dark:text-[#F5C542]" title="Learning cards">
                  {learningCards}
                </span>
                <span style={{ color: 'var(--rush-on-muted)' }}>/</span>
                <span className="text-[#15803D] dark:text-[#34D399]" title="Review cards">
                  {reviewCards}
                </span>
              </div>
            </div>
          </div>

          <div className="relative w-[70px] h-[70px] shrink-0 flex items-center justify-center">
            <svg className="w-[70px] h-[70px] -rotate-90" viewBox="0 0 68 68" aria-hidden="true">
              <circle
                cx="34"
                cy="34"
                r={ringRadius}
                fill="none"
                stroke="var(--rush-surface-3)"
                strokeWidth="5.5"
              />
              <circle
                cx="34"
                cy="34"
                r={ringRadius}
                fill="none"
                stroke="var(--rush-on-surface)"
                strokeWidth="5.5"
                strokeLinecap="round"
                strokeDasharray={circumference}
                strokeDashoffset={strokeDashoffset}
                className="transition-all duration-300"
              />
            </svg>
            <span
              className="absolute text-sm font-bold tabular-nums"
              style={{ color: 'var(--rush-on-surface)' }}
            >
              {progress}%
            </span>
          </div>
        </div>
      </div>

      {/* Selection badge (shown when selected, in selection mode, or on hover) */}
      <button
        type="button"
        aria-label={isSelected ? `Deselect ${deck.title}` : `Select ${deck.title}`}
        onClick={(e) => {
          e.stopPropagation();
          if (onToggleSelectBadge) {
            onToggleSelectBadge();
          } else {
            onSelect({ ...e, ctrlKey: true } as React.MouseEvent);
          }
        }}
        className={`absolute -top-2 -left-2 w-5 h-5 rounded-full flex items-center justify-center border-2 transition-opacity ${
          showSelectionBadge || isSelected ? 'opacity-100' : 'opacity-0 group-hover:opacity-100'
        }`}
        style={{
          backgroundColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-surface-2)',
          borderColor: isSelected ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
          color: isSelected ? 'var(--rush-on-primary)' : 'transparent',
        }}
      >
        {isSelected && <Check className="w-3 h-3 stroke-[3]" />}
      </button>
    </div>
  );
}
