import test from 'node:test';
import assert from 'node:assert/strict';
import type { CardEntity, DeckEntity, ReviewHistoryEntity, RushCollection } from '../types/rush';
import {
  applyConflictResolutions,
  computeCollectionContentDigest,
  createBaseSnapshot,
  diffAndMergeCollections,
} from './syncEngine';

const T0 = 1_720_000_000_000;
const DAY_MS = 86_400_000;

function makeBaseCollection(): RushCollection {
  const deck: DeckEntity = {
    id: 'deck-base',
    title: 'Anatomy Basics',
    description: 'Core bones and nerves',
    categoryId: 'cat-1',
    parentDeckId: null,
    isMainDeck: true,
    coverIcon: 'style',
    sourceType: 'LOCAL',
    sourceUrl: null,
    isPinned: false,
    isFavorite: false,
    isArchived: false,
    sortOrder: 0,
    createdAt: T0,
    updatedAt: T0,
    lastStudiedAt: null,
    deletedAt: null,
  };
  const card: CardEntity = {
    id: 'card-base',
    deckId: 'deck-base',
    front: 'Largest bone in the human body?',
    back: 'Femur',
    notes: 'Original note',
    categoryId: 'cat-1',
    cardType: 'BASIC',
    typeMetadataJson: null,
    isFavorite: false,
    cramDifficulty: 'NONE',
    cramReviewCount: 0,
    lastCramStudiedAt: null,
    status: 'NEW',
    difficulty: 5.0,
    stability: 0.0,
    intervalDays: 0.0,
    previousIntervalDays: 0.0,
    learningStepIndex: 0,
    reviewCount: 0,
    correctCount: 0,
    lapses: 0,
    lastReviewedAt: null,
    dueAt: null,
    sortOrder: 0,
    createdAt: T0,
    updatedAt: T0,
    deletedAt: null,
  };
  return {
    categories: [
      {
        id: 'cat-1',
        name: 'Anatomy',
        parentCategoryId: null,
        level: 'COURSE',
        description: '',
        colorHex: '#A53860',
        sortOrder: 0,
        createdAt: T0,
        updatedAt: T0,
        deletedAt: null,
      },
    ],
    decks: [deck],
    cards: [card],
    cardImages: [],
    reviewHistory: [],
    deckNotes: [],
    settings: {
      themeKey: 'dark_glassy_gloss',
      timerEnabled: false,
      timerSeconds: 30,
      lastDiagnosticAt: null,
    },
  };
}

test('Bidirectional deck/card creation merges automatically without conflicts', async () => {
  const base = makeBaseCollection();
  const snap = await createBaseSnapshot(base, T0);

  const pc: RushCollection = {
    ...base,
    decks: [
      ...base.decks,
      {
        ...base.decks[0],
        id: 'deck-pc',
        title: 'PC Created Deck',
        updatedAt: T0 + 1000,
      },
    ],
  };

  const android: RushCollection = {
    ...base,
    decks: [
      ...base.decks,
      {
        ...base.decks[0],
        id: 'deck-android',
        title: 'Android Created Deck',
        updatedAt: T0 + 2000,
      },
    ],
    cards: [
      ...base.cards,
      {
        ...base.cards[0],
        id: 'card-android',
        deckId: 'deck-android',
        front: 'How many cranial nerves?',
        back: '12 pairs',
        updatedAt: T0 + 2000,
      },
    ],
  };

  const result = diffAndMergeCollections({ baseSnapshot: snap, local: pc, remote: android });
  assert.equal(result.conflicts.length, 0);
  assert.equal(result.autoMergedCollection.decks.length, 3);
  assert.ok(result.autoMergedCollection.decks.some((d) => d.id === 'deck-pc'));
  assert.ok(result.autoMergedCollection.decks.some((d) => d.id === 'deck-android'));
  assert.ok(result.autoMergedCollection.cards.some((c) => c.id === 'card-android'));
});

test('Non-conflicting edits on separate records merge cleanly via 3-way snapshot', async () => {
  const base = makeBaseCollection();
  const snap = await createBaseSnapshot(base, T0);

  const pc: RushCollection = {
    ...base,
    decks: [{ ...base.decks[0], title: 'Anatomy (PC Renamed)', updatedAt: T0 + 1000 }],
  };
  const android: RushCollection = {
    ...base,
    cards: [{ ...base.cards[0], back: 'Femur (thigh bone)', updatedAt: T0 + 2000 }],
  };

  const result = diffAndMergeCollections({ baseSnapshot: snap, local: pc, remote: android });
  assert.equal(result.conflicts.length, 0);
  assert.equal(result.autoMergedCollection.decks[0].title, 'Anatomy (PC Renamed)');
  assert.equal(result.autoMergedCollection.cards[0].back, 'Femur (thigh bone)');
});

test('Simultaneous conflicting edit and DELETE_VS_EDIT never silently overwrite either device', async () => {
  const base = makeBaseCollection();
  const extraCard: CardEntity = {
    ...base.cards[0],
    id: 'card-del',
    front: 'Delete me vs edit me',
    back: 'Initial',
  };
  base.cards.push(extraCard);
  const snap = await createBaseSnapshot(base, T0);

  const pc: RushCollection = {
    ...base,
    cards: [
      { ...base.cards[0], notes: 'PC updated note', updatedAt: T0 + 1000 },
      { ...extraCard, deletedAt: T0 + 1500, updatedAt: T0 + 1500 },
    ],
  };
  const android: RushCollection = {
    ...base,
    cards: [
      { ...base.cards[0], notes: 'Android updated note', updatedAt: T0 + 2000 },
      { ...extraCard, back: 'Android edited answer', updatedAt: T0 + 2500 },
    ],
  };

  const result = diffAndMergeCollections({ baseSnapshot: snap, local: pc, remote: android });
  assert.equal(result.conflicts.length, 2);

  const editConflict = result.conflicts.find((c) => c.entityId === 'card-base');
  const delConflict = result.conflicts.find((c) => c.entityId === 'card-del');
  assert.equal(editConflict?.conflictKind, 'BOTH_MODIFIED');
  assert.equal(delConflict?.conflictKind, 'DELETE_VS_EDIT');

  // Per-record resolution: keep PC for card-base, keep Android for card-del
  const resolved = applyConflictResolutions(result, {
    [editConflict!.key]: 'PC',
    [delConflict!.key]: 'ANDROID',
  });
  assert.equal(resolved.cards.find((c) => c.id === 'card-base')?.notes, 'PC updated note');
  assert.equal(resolved.cards.find((c) => c.id === 'card-del')?.back, 'Android edited answer');
  assert.equal(resolved.cards.find((c) => c.id === 'card-del')?.deletedAt, null);
});

test('Studying the same card on both PC and Android unions reviews and replays FSRS-6 deterministically', async () => {
  const base = makeBaseCollection();
  const snap = await createBaseSnapshot(base, T0);

  const r1: ReviewHistoryEntity = {
    id: 'rh-android-1',
    cardId: 'card-base',
    deckId: 'deck-base',
    rating: 'GOOD',
    previousIntervalDays: 0,
    newIntervalDays: 0.01,
    dueAt: T0 + 600_000,
    difficultyAfter: 3.1,
    stabilityAfter: 2.3,
    reviewedAt: T0 + 5_000,
    sessionId: 'android',
    durationMs: 2000,
    deletedAt: null,
    reviewType: 'SCHEDULED',
  };
  const r2: ReviewHistoryEntity = {
    id: 'rh-pc-1',
    cardId: 'card-base',
    deckId: 'deck-base',
    rating: 'EASY',
    previousIntervalDays: 0.01,
    newIntervalDays: 5,
    dueAt: T0 + 5 * DAY_MS,
    difficultyAfter: 2.2,
    stabilityAfter: 7.5,
    reviewedAt: T0 + 650_000,
    sessionId: 'pc',
    durationMs: 1400,
    deletedAt: null,
    reviewType: 'SCHEDULED',
  };

  const pc: RushCollection = {
    ...base,
    cards: [{ ...base.cards[0], reviewCount: 1, correctCount: 1, dueAt: T0 + 5 * DAY_MS, stability: 7.5 }],
    reviewHistory: [r2],
  };
  const android: RushCollection = {
    ...base,
    cards: [{ ...base.cards[0], reviewCount: 1, correctCount: 1, dueAt: T0 + 600_000, stability: 2.3 }],
    reviewHistory: [r1],
  };

  const forward = diffAndMergeCollections({ baseSnapshot: snap, local: pc, remote: android });
  const reverse = diffAndMergeCollections({ baseSnapshot: snap, local: android, remote: pc });

  assert.equal(forward.conflicts.length, 0);
  assert.equal(forward.autoMergedCollection.reviewHistory.length, 2);
  assert.equal(forward.stats.fsrsReplayedCards, 1);
  assert.equal(forward.autoMergedCollection.cards[0].reviewCount, 2);
  assert.equal(forward.autoMergedCollection.cards[0].correctCount, 2);
  assert.equal(forward.autoMergedCollection.cards[0].dueAt, reverse.autoMergedCollection.cards[0].dueAt);
  assert.equal(forward.autoMergedCollection.cards[0].stability, reverse.autoMergedCollection.cards[0].stability);
});

test('REVIEW_COLLISION is detected when same review ID diverges and resolved cleanly with replay', async () => {
  const base = makeBaseCollection();
  const snap = await createBaseSnapshot(base, T0);

  const pcRev: ReviewHistoryEntity = {
    id: 'rh-shared',
    cardId: 'card-base',
    deckId: 'deck-base',
    rating: 'AGAIN',
    previousIntervalDays: 0,
    newIntervalDays: 0.001,
    dueAt: T0 + 60_000,
    difficultyAfter: 7,
    stabilityAfter: 0.2,
    reviewedAt: T0 + 10_000,
    sessionId: 's1',
    durationMs: 1000,
    deletedAt: null,
    reviewType: 'SCHEDULED',
  };
  const androidRev: ReviewHistoryEntity = { ...pcRev, rating: 'EASY', dueAt: T0 + 4 * DAY_MS };

  const res = diffAndMergeCollections({
    baseSnapshot: snap,
    local: { ...base, reviewHistory: [pcRev] },
    remote: { ...base, reviewHistory: [androidRev] },
  });
  assert.equal(res.conflicts.length, 1);
  assert.equal(res.conflicts[0].conflictKind, 'REVIEW_COLLISION');

  const resolved = applyConflictResolutions(res, { [res.conflicts[0].key]: 'ANDROID' });
  assert.equal(resolved.reviewHistory[0].rating, 'EASY');
  assert.equal(resolved.cards[0].reviewCount, 1);
  assert.equal(resolved.cards[0].correctCount, 1);
});

test('computeCollectionContentDigest ignores BACKUP_SYNCED logs and preserves Android v4 extra tables on merge', async () => {
  const base = makeBaseCollection();
  const d1 = await computeCollectionContentDigest(base);
  const d2 = await computeCollectionContentDigest({
    ...base,
    activityLogs: [{ id: 'sync-log-1', type: 'BACKUP_SYNCED', timestamp: T0 + 999 }],
  });
  assert.equal(d1, d2);

  const d3 = await computeCollectionContentDigest({
    ...base,
    cards: [{ ...base.cards[0], front: 'Changed question' }],
  });
  assert.notEqual(d1, d3);

  // Merge preserves Android v4 extra tables
  const merged = diffAndMergeCollections({
    baseSnapshot: null,
    local: { ...base, cramSessions: [{ id: 'c1', updatedAt: T0 + 10 }] },
    remote: {
      ...base,
      androidSettings: [{ key: 'theme', value: 'dark_glassy_gloss' }],
      diagnosticAssessments: [{ id: 'diag-1', completedAt: T0 + 20 }],
      cramSessions: [{ id: 'c2', updatedAt: T0 + 30 }],
      activityLogs: [{ id: 'act-1', type: 'REVIEW', timestamp: T0 + 40 }],
    },
  });
  assert.equal(merged.autoMergedCollection.androidSettings?.length, 1);
  assert.equal(merged.autoMergedCollection.diagnosticAssessments?.length, 1);
  assert.equal(merged.autoMergedCollection.cramSessions?.length, 2);
  assert.equal(merged.autoMergedCollection.activityLogs?.length, 1);
});
