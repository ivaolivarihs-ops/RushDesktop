import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import type { CardEntity, DeckEntity, RushCollection } from '../types/rush';
import {
  buildCategoryProgress,
  buildCourseTopicProgressItems,
  buildDeckMetrics,
  buildStreakStats,
  buildStudyHeatmap,
} from './analyticsEngine';
import {
  buildDiagnosticQueue,
  buildDiagnosticReport,
  isWeeklyDiagnosticDue,
  WEEKLY_DIAGNOSTIC_INTERVAL_MS,
} from './diagnosticEngine';
import {
  clampTimerSeconds,
  formatClockMMSS,
  formatTimerLabel,
  resolveSchedulingSettings,
  resolveStudyTimerPreferences,
  TIMER_KEYS,
  upsertTimerAndroidSettings,
} from './studyTimer';

function makeDeck(overrides: Partial<DeckEntity> = {}): DeckEntity {
  return {
    id: overrides.id ?? 'deck-1',
    title: overrides.title ?? 'Cardiology',
    description: overrides.description ?? '',
    categoryId: overrides.categoryId ?? null,
    programCategoryId: overrides.programCategoryId ?? null,
    courseCategoryId: overrides.courseCategoryId ?? null,
    topicCategoryId: overrides.topicCategoryId ?? null,
    parentDeckId: null,
    isMainDeck: true,
    coverIcon: 'style',
    sourceType: 'LOCAL',
    sourceUrl: null,
    isPinned: false,
    isFavorite: false,
    isArchived: false,
    sortOrder: 0,
    createdAt: 1_000,
    updatedAt: 1_000,
    lastStudiedAt: null,
    deletedAt: null,
    ...overrides,
  };
}

function makeMcqCard(id: string, deckId: string, overrides: Partial<CardEntity> = {}): CardEntity {
  return {
    id,
    deckId,
    front: `Question ${id}?`,
    back: 'A. Option A',
    notes: '',
    categoryId: null,
    cardType: 'MULTIPLE_CHOICE',
    typeMetadataJson: JSON.stringify({
      mcq: {
        question: `Question ${id}?`,
        choices: [
          { label: 'A', text: 'Option A' },
          { label: 'B', text: 'Option B' },
        ],
        correctLabel: 'A',
        rationale: 'Because A is correct.',
      },
    }),
    isFavorite: false,
    cramDifficulty: 'NONE',
    cramReviewCount: 0,
    lastCramStudiedAt: null,
    status: 'NEW',
    difficulty: 5,
    stability: 0,
    intervalDays: 0,
    previousIntervalDays: 0,
    learningStepIndex: 0,
    reviewCount: 0,
    correctCount: 0,
    lapses: 0,
    lastReviewedAt: null,
    dueAt: null,
    sortOrder: 0,
    createdAt: 1_000,
    updatedAt: 1_000,
    deletedAt: null,
    ...overrides,
  };
}

function makeBaseCollection(overrides: Partial<RushCollection> = {}): RushCollection {
  return {
    categories: [],
    decks: [makeDeck()],
    cards: [],
    cardImages: [],
    reviewHistory: [],
    deckNotes: [],
    settings: {
      themeKey: 'dark_glassy_gloss',
      timerEnabled: true,
      timerSeconds: 30,
      lastDiagnosticAt: null,
    },
    ...overrides,
  };
}

describe('studyTimer parity', () => {
  it('defaults to Android 15s flashcard and 40s MCQ timers independently', () => {
    const prefs = resolveStudyTimerPreferences({
      themeKey: 'dark_glassy_gloss',
      timerEnabled: true,
      timerSeconds: 30,
      lastDiagnosticAt: null,
    });
    assert.equal(prefs.flashcard.enabled, true);
    assert.equal(prefs.flashcard.durationSec, 15);
    assert.equal(prefs.multipleChoice.enabled, true);
    assert.equal(prefs.multipleChoice.durationSec, 40);
    assert.equal(prefs.soundEnabled, true);
  });

  it('preserves duration when toggled off and syncs Android app_settings keys', () => {
    const prefs = resolveStudyTimerPreferences(
      {
        themeKey: 'dark_glassy_gloss',
        timerEnabled: true,
        timerSeconds: 30,
        lastDiagnosticAt: null,
        timerFlashcardEnabled: false,
        timerFlashcardSeconds: 25,
        timerMcqEnabled: true,
        timerMcqSeconds: 90,
      },
      [{ key: TIMER_KEYS.flashcardSeconds, value: '15' }],
    );
    assert.equal(prefs.flashcard.enabled, false);
    assert.equal(prefs.flashcard.durationSec, 25);
    const upserted = upsertTimerAndroidSettings([{ key: 'other_key', value: 'keep' }], prefs);
    const map = new Map(upserted.map((e) => [e.key, e.value]));
    assert.equal(map.get('other_key'), 'keep');
    assert.equal(map.get(TIMER_KEYS.flashcardEnabled), 'false');
    assert.equal(map.get(TIMER_KEYS.flashcardSeconds), '25');
    assert.equal(map.get(TIMER_KEYS.mcqSeconds), '90');
  });

  it('clamps seconds and formats labels accurately', () => {
    assert.equal(clampTimerSeconds(0, 15), 1);
    assert.equal(clampTimerSeconds(999, 40), 600);
    assert.equal(formatTimerLabel(45), '45s');
    assert.equal(formatTimerLabel(120), '2m');
    assert.equal(formatTimerLabel(90), '1m 30s');
    assert.equal(formatClockMMSS(65), '01:05');
  });

  it('clamps FSRS-6 desiredRetention to [0.75, 0.95]', () => {
    const s = resolveSchedulingSettings({
      themeKey: 'dark_glassy_gloss',
      timerEnabled: true,
      timerSeconds: 30,
      lastDiagnosticAt: null,
      desiredRetention: 0.99,
      maxIntervalDays: 365,
      reviewOrder: 'NEW_FIRST',
    });
    assert.equal(s.desiredRetention, 0.95);
    assert.equal(s.maxIntervalDays, 365);
    assert.equal(s.reviewOrder, 'NEW_FIRST');
  });
});

describe('analyticsEngine parity', () => {
  it('computes deck coverage, accuracy threshold (>=3), heatmap, and 3-tier progress', () => {
    const now = Date.now();
    const collection = makeBaseCollection({
      categories: [
        { id: 'prog-1', name: 'Medicine', level: 'PROGRAM', parentCategoryId: null, description: '', colorHex: '#2563eb', sortOrder: 0, createdAt: 1, updatedAt: 1, deletedAt: null },
        { id: 'course-1', name: 'Internal Med', level: 'COURSE', parentCategoryId: 'prog-1', description: '', colorHex: '#16a34a', sortOrder: 1, createdAt: 1, updatedAt: 1, deletedAt: null },
        { id: 'topic-1', name: 'Arrhythmias', level: 'TOPIC', parentCategoryId: 'course-1', description: '', colorHex: '#d97706', sortOrder: 2, createdAt: 1, updatedAt: 1, deletedAt: null },
      ],
      decks: [makeDeck({ id: 'deck-1', programCategoryId: 'prog-1', courseCategoryId: 'course-1', topicCategoryId: 'topic-1' })],
      cards: [
        makeMcqCard('c1', 'deck-1', { status: 'REVIEW', reviewCount: 2, cramDifficulty: 'EASY' }),
        makeMcqCard('c2', 'deck-1', { status: 'RELEARNING', reviewCount: 1, cramDifficulty: 'DIFFICULT' }),
        makeMcqCard('c3', 'deck-1', { status: 'NEW', reviewCount: 0 }),
      ],
      reviewHistory: [
        { id: 'r1', cardId: 'c1', deckId: 'deck-1', rating: 'GOOD', previousIntervalDays: 0, newIntervalDays: 1, dueAt: now + 86400_000, difficultyAfter: 5, stabilityAfter: 1, reviewedAt: now, sessionId: 's1', durationMs: 1000, deletedAt: null, reviewType: 'SCHEDULED' },
        { id: 'r2', cardId: 'c1', deckId: 'deck-1', rating: 'EASY', previousIntervalDays: 1, newIntervalDays: 4, dueAt: now + 86400_000 * 4, difficultyAfter: 4, stabilityAfter: 4, reviewedAt: now, sessionId: 's1', durationMs: 1000, deletedAt: null, reviewType: 'SCHEDULED' },
        { id: 'r3', cardId: 'c2', deckId: 'deck-1', rating: 'AGAIN', previousIntervalDays: 1, newIntervalDays: 0.01, dueAt: now + 60_000, difficultyAfter: 7, stabilityAfter: 0.5, reviewedAt: now, sessionId: 's1', durationMs: 1000, deletedAt: null, reviewType: 'SCHEDULED' },
      ],
    });

    const metrics = buildDeckMetrics(collection);
    assert.equal(metrics.length, 1);
    assert.equal(metrics[0].accuracyPercent, 67);
    assert.equal(metrics[0].attemptedCards, 2);
    assert.equal(metrics[0].coveragePercent, 67);

    const streaks = buildStreakStats(collection, now);
    assert.equal(streaks.currentStreak, 1);
    assert.equal(streaks.reviewedToday, 3);
    assert.equal(streaks.overallAccuracy, 67);

    const heatmap = buildStudyHeatmap(collection, 14, now);
    assert.equal(heatmap.length, 14);
    assert.equal(heatmap[heatmap.length - 1].count, 3);

    const progress = buildCategoryProgress(collection);
    assert.equal(progress.length, 3);
    const topics = buildCourseTopicProgressItems(collection, 'course-1');
    assert.equal(topics.length, 1);
    assert.equal(topics[0].category.name, 'Arrhythmias');
  });
});

describe('diagnosticEngine parity', () => {
  it('flags weekly due status and builds 45/30/25 adaptive queue and report', () => {
    const now = Date.now();
    const cards = [
      ...Array.from({ length: 10 }, (_, i) => makeMcqCard(`d-${i}`, 'deck-1', { cramDifficulty: 'DIFFICULT', reviewCount: 2 })),
      ...Array.from({ length: 10 }, (_, i) => makeMcqCard(`m-${i}`, 'deck-1', { cramDifficulty: 'MODERATE', reviewCount: 1 })),
      ...Array.from({ length: 10 }, (_, i) => makeMcqCard(`n-${i}`, 'deck-1', { cramDifficulty: 'NONE', reviewCount: 0 })),
      ...Array.from({ length: 5 }, (_, i) => makeMcqCard(`e-${i}`, 'deck-1', { cramDifficulty: 'EASY', reviewCount: 3 })),
    ];
    const collection = makeBaseCollection({ cards });
    assert.equal(isWeeklyDiagnosticDue(collection, now), true);

    const fresh = makeBaseCollection({
      cards,
      settings: { ...collection.settings, lastDiagnosticAt: now - WEEKLY_DIAGNOSTIC_INTERVAL_MS + 10_000 },
    });
    assert.equal(isWeeklyDiagnosticDue(fresh, now), false);

    const queue = buildDiagnosticQueue(collection, 20, 42);
    assert.equal(queue.length, 20);
    // Easy cards must not be selected when non-easy pool fills 20
    assert.equal(queue.some((c) => c.id.startsWith('e-')), false);

    const report = buildDiagnosticReport(
      collection,
      queue.slice(0, 4).map((c, idx) => ({
        id: `res-${idx}`,
        cardId: c.id,
        deckId: c.deckId,
        categoryId: null,
        selectedLabel: idx < 3 ? 'A' : 'B',
        correctLabel: 'A',
        isCorrect: idx < 3,
        unanswered: false,
        answeredAt: now,
      })),
      now,
    );
    assert.equal(report.totalQuestions, 4);
    assert.equal(report.correctCount, 3);
    assert.equal(report.wrongCount, 1);
    assert.equal(report.accuracyPercent, 75);
  });
});
