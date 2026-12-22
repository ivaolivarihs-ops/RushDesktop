import type {
  CardEntity,
  CategoryEntity,
  DeckEntity,
  DeckNoteEntity,
  RushCollection,
} from '../types/rush';

export type UndoAction =
  | { kind: 'card_add'; label: string; card: CardEntity }
  | { kind: 'card_update'; label: string; before: CardEntity; after: CardEntity }
  | { kind: 'card_soft_delete'; label: string; cardId: string; beforeDeletedAt: number | null; afterDeletedAt: number; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'card_restore'; label: string; cardId: string; beforeDeletedAt: number | null; afterDeletedAt: null; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'card_move'; label: string; cardId: string; fromDeckId: string; toDeckId: string; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'card_favorite'; label: string; cardId: string; before: boolean; after: boolean; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'deck_add'; label: string; deck: DeckEntity }
  | { kind: 'deck_update'; label: string; before: DeckEntity; after: DeckEntity }
  | { kind: 'deck_soft_delete'; label: string; deckId: string; beforeDeletedAt: number | null; afterDeletedAt: number; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'deck_restore'; label: string; deckId: string; beforeDeletedAt: number | null; afterDeletedAt: null; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'deck_flag'; label: string; deckId: string; field: 'isPinned' | 'isFavorite' | 'isArchived'; before: boolean; after: boolean; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'category_add'; label: string; category: CategoryEntity }
  | { kind: 'category_update'; label: string; before: CategoryEntity; after: CategoryEntity }
  | {
      kind: 'category_soft_delete';
      label: string;
      categoryId: string;
      beforeDeletedAt: number | null;
      afterDeletedAt: number;
      beforeUpdatedAt: number;
      afterUpdatedAt: number;
      affectedDecks: { id: string; prevCategoryId: string | null; prevUpdatedAt: number }[];
      affectedCards: { id: string; prevCategoryId: string | null; prevUpdatedAt: number }[];
    }
  | { kind: 'category_restore'; label: string; categoryId: string; beforeDeletedAt: number | null; afterDeletedAt: null; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'note_add'; label: string; note: DeckNoteEntity }
  | { kind: 'note_update'; label: string; before: DeckNoteEntity; after: DeckNoteEntity }
  | { kind: 'note_soft_delete'; label: string; noteId: string; beforeDeletedAt: number | null; afterDeletedAt: number; beforeUpdatedAt: number; afterUpdatedAt: number }
  | { kind: 'note_restore'; label: string; noteId: string; beforeDeletedAt: number | null; afterDeletedAt: null; beforeUpdatedAt: number; afterUpdatedAt: number }
  | {
      kind: 'deck_bulk_move';
      label: string;
      changes: {
        id: string;
        beforeParentDeckId: string | null;
        afterParentDeckId: string | null;
        beforeIsMainDeck: boolean;
        afterIsMainDeck: boolean;
        beforeTitle: string;
        afterTitle: string;
        beforeProgramCategoryId: string | null;
        afterProgramCategoryId: string | null;
        beforeCourseCategoryId: string | null;
        afterCourseCategoryId: string | null;
        beforeCategoryId: string | null;
        afterCategoryId: string | null;
        beforeUpdatedAt: number;
        afterUpdatedAt: number;
      }[];
    }
  | {
      kind: 'deck_bulk_soft_delete';
      label: string;
      changes: {
        id: string;
        beforeDeletedAt: number | null;
        afterDeletedAt: number;
        beforeUpdatedAt: number;
        afterUpdatedAt: number;
      }[];
    }
  | {
      kind: 'card_bulk_move';
      label: string;
      changes: {
        id: string;
        fromDeckId: string;
        toDeckId: string;
        beforeUpdatedAt: number;
        afterUpdatedAt: number;
      }[];
    }
  | {
      kind: 'card_bulk_soft_delete';
      label: string;
      changes: {
        id: string;
        beforeDeletedAt: number | null;
        afterDeletedAt: number;
        beforeUpdatedAt: number;
        afterUpdatedAt: number;
      }[];
    };

/**
 * Applies a single reversible command in either `redo` or `undo` direction.
 * Strictly touches only the targeted entity fields so concurrent review logs,
 * diagnostics, settings, and unrelated sync changes are NEVER reverted.
 */
export function applyUndoAction(
  collection: RushCollection,
  action: UndoAction,
  direction: 'undo' | 'redo',
): RushCollection {
  const isUndo = direction === 'undo';

  switch (action.kind) {
    case 'card_add': {
      if (isUndo) {
        return {
          ...collection,
          cards: collection.cards.filter((c) => c.id !== action.card.id),
        };
      }
      const exists = collection.cards.some((c) => c.id === action.card.id);
      return {
        ...collection,
        cards: exists
          ? collection.cards.map((c) => (c.id === action.card.id ? action.card : c))
          : [...collection.cards, action.card],
      };
    }

    case 'card_update': {
      const target = isUndo ? action.before : action.after;
      return {
        ...collection,
        cards: collection.cards.map((c) =>
          c.id === target.id
            ? {
                ...c,
                front: target.front,
                back: target.back,
                notes: target.notes,
                cardType: target.cardType,
                typeMetadataJson: target.typeMetadataJson,
                categoryId: target.categoryId,
                deckId: target.deckId,
                isFavorite: target.isFavorite,
                updatedAt: target.updatedAt,
              }
            : c,
        ),
      };
    }

    case 'card_soft_delete': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        cards: collection.cards.map((c) =>
          c.id === action.cardId ? { ...c, deletedAt, updatedAt } : c,
        ),
      };
    }

    case 'card_restore': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        cards: collection.cards.map((c) =>
          c.id === action.cardId ? { ...c, deletedAt, updatedAt } : c,
        ),
      };
    }

    case 'card_move': {
      const deckId = isUndo ? action.fromDeckId : action.toDeckId;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        cards: collection.cards.map((c) =>
          c.id === action.cardId ? { ...c, deckId, updatedAt } : c,
        ),
      };
    }

    case 'card_favorite': {
      const isFavorite = isUndo ? action.before : action.after;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        cards: collection.cards.map((c) =>
          c.id === action.cardId ? { ...c, isFavorite, updatedAt } : c,
        ),
      };
    }

    case 'deck_add': {
      if (isUndo) {
        return {
          ...collection,
          decks: collection.decks.filter((d) => d.id !== action.deck.id),
        };
      }
      const exists = collection.decks.some((d) => d.id === action.deck.id);
      return {
        ...collection,
        decks: exists
          ? collection.decks.map((d) => (d.id === action.deck.id ? action.deck : d))
          : [...collection.decks, action.deck],
      };
    }

    case 'deck_update': {
      const target = isUndo ? action.before : action.after;
      return {
        ...collection,
        decks: collection.decks.map((d) =>
          d.id === target.id
            ? {
                ...d,
                title: target.title,
                description: target.description,
                categoryId: target.categoryId,
                programCategoryId: target.programCategoryId,
                courseCategoryId: target.courseCategoryId,
                topicCategoryId: target.topicCategoryId,
                parentDeckId: target.parentDeckId,
                isMainDeck: target.isMainDeck,
                updatedAt: target.updatedAt,
              }
            : d,
        ),
      };
    }

    case 'deck_soft_delete': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        decks: collection.decks.map((d) =>
          d.id === action.deckId ? { ...d, deletedAt, updatedAt } : d,
        ),
      };
    }

    case 'deck_restore': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        decks: collection.decks.map((d) =>
          d.id === action.deckId ? { ...d, deletedAt, updatedAt } : d,
        ),
      };
    }

    case 'deck_flag': {
      const val = isUndo ? action.before : action.after;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        decks: collection.decks.map((d) =>
          d.id === action.deckId ? { ...d, [action.field]: val, updatedAt } : d,
        ),
      };
    }

    case 'category_add': {
      if (isUndo) {
        return {
          ...collection,
          categories: collection.categories.filter((c) => c.id !== action.category.id),
        };
      }
      const exists = collection.categories.some((c) => c.id === action.category.id);
      return {
        ...collection,
        categories: exists
          ? collection.categories.map((c) => (c.id === action.category.id ? action.category : c))
          : [...collection.categories, action.category],
      };
    }

    case 'category_update': {
      const target = isUndo ? action.before : action.after;
      return {
        ...collection,
        categories: collection.categories.map((c) => (c.id === target.id ? target : c)),
      };
    }

    case 'category_soft_delete': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      const deckMap = new Map(action.affectedDecks.map((d) => [d.id, d]));
      const cardMap = new Map(action.affectedCards.map((c) => [c.id, c]));
      return {
        ...collection,
        categories: collection.categories.map((c) =>
          c.id === action.categoryId ? { ...c, deletedAt, updatedAt } : c,
        ),
        decks: collection.decks.map((d) => {
          const hit = deckMap.get(d.id);
          if (!hit) return d;
          return isUndo
            ? { ...d, categoryId: hit.prevCategoryId, updatedAt: hit.prevUpdatedAt }
            : { ...d, categoryId: null, updatedAt: action.afterUpdatedAt };
        }),
        cards: collection.cards.map((c) => {
          const hit = cardMap.get(c.id);
          if (!hit) return c;
          return isUndo
            ? { ...c, categoryId: hit.prevCategoryId, updatedAt: hit.prevUpdatedAt }
            : { ...c, categoryId: null, updatedAt: action.afterUpdatedAt };
        }),
      };
    }

    case 'category_restore': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        categories: collection.categories.map((c) =>
          c.id === action.categoryId ? { ...c, deletedAt, updatedAt } : c,
        ),
      };
    }

    case 'note_add': {
      if (isUndo) {
        return {
          ...collection,
          deckNotes: collection.deckNotes.filter((n) => n.id !== action.note.id),
        };
      }
      const exists = collection.deckNotes.some((n) => n.id === action.note.id);
      return {
        ...collection,
        deckNotes: exists
          ? collection.deckNotes.map((n) => (n.id === action.note.id ? action.note : n))
          : [...collection.deckNotes, action.note],
      };
    }

    case 'note_update': {
      const target = isUndo ? action.before : action.after;
      return {
        ...collection,
        deckNotes: collection.deckNotes.map((n) => (n.id === target.id ? target : n)),
      };
    }

    case 'note_soft_delete': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        deckNotes: collection.deckNotes.map((n) =>
          n.id === action.noteId ? { ...n, deletedAt, updatedAt } : n,
        ),
      };
    }

    case 'note_restore': {
      const deletedAt = isUndo ? action.beforeDeletedAt : action.afterDeletedAt;
      const updatedAt = isUndo ? action.beforeUpdatedAt : action.afterUpdatedAt;
      return {
        ...collection,
        deckNotes: collection.deckNotes.map((n) =>
          n.id === action.noteId ? { ...n, deletedAt, updatedAt } : n,
        ),
      };
    }

    case 'deck_bulk_move': {
      const byId = new Map(action.changes.map((ch) => [ch.id, ch]));
      return {
        ...collection,
        decks: collection.decks.map((d) => {
          const ch = byId.get(d.id);
          if (!ch) return d;
          return {
            ...d,
            parentDeckId: isUndo ? ch.beforeParentDeckId : ch.afterParentDeckId,
            isMainDeck: isUndo ? ch.beforeIsMainDeck : ch.afterIsMainDeck,
            title: isUndo ? ch.beforeTitle : ch.afterTitle,
            programCategoryId: isUndo ? ch.beforeProgramCategoryId : ch.afterProgramCategoryId,
            courseCategoryId: isUndo ? ch.beforeCourseCategoryId : ch.afterCourseCategoryId,
            categoryId: isUndo ? ch.beforeCategoryId : ch.afterCategoryId,
            updatedAt: isUndo ? ch.beforeUpdatedAt : ch.afterUpdatedAt,
          };
        }),
      };
    }

    case 'deck_bulk_soft_delete': {
      const byId = new Map(action.changes.map((ch) => [ch.id, ch]));
      return {
        ...collection,
        decks: collection.decks.map((d) => {
          const ch = byId.get(d.id);
          if (!ch) return d;
          return {
            ...d,
            deletedAt: isUndo ? ch.beforeDeletedAt : ch.afterDeletedAt,
            updatedAt: isUndo ? ch.beforeUpdatedAt : ch.afterUpdatedAt,
          };
        }),
      };
    }

    case 'card_bulk_move': {
      const byId = new Map(action.changes.map((ch) => [ch.id, ch]));
      return {
        ...collection,
        cards: collection.cards.map((c) => {
          const ch = byId.get(c.id);
          if (!ch) return c;
          return {
            ...c,
            deckId: isUndo ? ch.fromDeckId : ch.toDeckId,
            updatedAt: isUndo ? ch.beforeUpdatedAt : ch.afterUpdatedAt,
          };
        }),
      };
    }

    case 'card_bulk_soft_delete': {
      const byId = new Map(action.changes.map((ch) => [ch.id, ch]));
      return {
        ...collection,
        cards: collection.cards.map((c) => {
          const ch = byId.get(c.id);
          if (!ch) return c;
          return {
            ...c,
            deletedAt: isUndo ? ch.beforeDeletedAt : ch.afterDeletedAt,
            updatedAt: isUndo ? ch.beforeUpdatedAt : ch.afterUpdatedAt,
          };
        }),
      };
    }
  }
}

export const MAX_ACTION_HISTORY = 50;

export interface ActionHistoryState {
  undoStack: UndoAction[];
  redoStack: UndoAction[];
}

export function createActionHistoryState(): ActionHistoryState {
  return { undoStack: [], redoStack: [] };
}

export function pushActionHistory(
  state: ActionHistoryState,
  action: UndoAction,
): ActionHistoryState {
  return {
    undoStack: [...state.undoStack.slice(-(MAX_ACTION_HISTORY - 1)), action],
    redoStack: [],
  };
}
