import test from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_FSRS6_PARAMETERS,
  DEFAULT_PARAMETER_SET_ID,
  DEFAULT_SCHEDULER_VERSION,
  type CardEntity,
  type FsrsParameterSetEntity,
  type ReviewHistoryEntity,
} from '../types/rush';
import {
  DEFAULT_SCHEDULING_SETTINGS,
  classifyRecallDifficulty,
  formatInterval,
  getActiveFsrsParameterSet,
  previewAllFsrs6,
  replayCardScheduleFromHistory,
  resolveEffectiveWeights,
  scheduleCardFsrs6,
} from './fsrsScheduler';

const BASE_TIME = 1_720_000_000_000;
const DAY_MS = 86_400_000;

function makeNewCard(overrides: Partial<CardEntity> = {}): CardEntity {
  return {
    id: 'card-fsrs-1',
    deckId: 'deck-1',
    front: 'What is preload?',
    back: 'End-diastolic ventricular wall stress.',
    notes: '',
    categoryId: null,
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
    createdAt: BASE_TIME,
    updatedAt: BASE_TIME,
    deletedAt: null,
    ...overrides,
  };
}

test('FSRS-6 initial ratings follow learning steps and monotonically order stability/intervals', () => {
  const card = makeNewCard();
  const previews = previewAllFsrs6(card, DEFAULT_SCHEDULING_SETTINGS, BASE_TIME);

  assert.equal(previews.AGAIN.updatedCard.status, 'LEARNING');
  assert.equal(previews.AGAIN.updatedCard.learningStepIndex, 0);
  assert.equal(previews.GOOD.updatedCard.status, 'LEARNING');
  assert.equal(previews.GOOD.updatedCard.learningStepIndex, 1);
  assert.equal(previews.EASY.updatedCard.status, 'REVIEW');

  assert.ok(previews.AGAIN.updatedCard.stability <= previews.HARD.updatedCard.stability);
  assert.ok(previews.HARD.updatedCard.stability <= previews.GOOD.updatedCard.stability);
  assert.ok(previews.GOOD.updatedCard.stability <= previews.EASY.updatedCard.stability);
  assert.ok(previews.EASY.intervalDays >= 1);
});

test('FSRS-6 review graduation and lapse increment lapses and enter RELEARNING', () => {
  const graduated = makeNewCard({
    status: 'REVIEW',
    difficulty: 4.5,
    stability: 8.0,
    intervalDays: 8,
    reviewCount: 4,
    correctCount: 4,
    lapses: 0,
    lastReviewedAt: BASE_TIME,
    dueAt: BASE_TIME + 8 * DAY_MS,
  });

  const goodOut = scheduleCardFsrs6(graduated, 'GOOD', DEFAULT_SCHEDULING_SETTINGS, BASE_TIME + 8 * DAY_MS);
  const easyOut = scheduleCardFsrs6(graduated, 'EASY', DEFAULT_SCHEDULING_SETTINGS, BASE_TIME + 8 * DAY_MS);
  const againOut = scheduleCardFsrs6(graduated, 'AGAIN', DEFAULT_SCHEDULING_SETTINGS, BASE_TIME + 8 * DAY_MS);

  assert.equal(goodOut.updatedCard.status, 'REVIEW');
  assert.ok(goodOut.intervalDays > 8);
  assert.ok(easyOut.intervalDays > goodOut.intervalDays);

  assert.equal(againOut.updatedCard.status, 'RELEARNING');
  assert.equal(againOut.updatedCard.lapses, 1);
  assert.equal(againOut.updatedCard.reviewCount, 5);
  assert.equal(againOut.updatedCard.correctCount, 4);
  assert.ok(againOut.updatedCard.stability < graduated.stability);
});

test('classifyRecallDifficulty and formatInterval match Android contract', () => {
  assert.equal(classifyRecallDifficulty(makeNewCard()), 'NONE');
  assert.equal(
    classifyRecallDifficulty(
      makeNewCard({
        status: 'REVIEW',
        reviewCount: 10,
        correctCount: 9,
        lapses: 0,
        difficulty: 4.0,
      }),
    ),
    'EASY',
  );
  assert.equal(
    classifyRecallDifficulty(
      makeNewCard({
        status: 'RELEARNING',
        reviewCount: 5,
        correctCount: 2,
        lapses: 2,
        difficulty: 6.5,
      }),
    ),
    'DIFFICULT',
  );
  assert.equal(
    classifyRecallDifficulty(
      makeNewCard({
        status: 'LEARNING',
        reviewCount: 2,
        correctCount: 2,
        lapses: 0,
        difficulty: 4.2,
      }),
    ),
    'MODERATE',
  );

  assert.equal(formatInterval(10 / 86_400), '10s');
  assert.equal(formatInterval(10 / 1440), '10m');
  assert.equal(formatInterval(0.5), '12h');
  assert.equal(formatInterval(3), '3d');
  assert.equal(formatInterval(14), '2w');
  assert.equal(formatInterval(60), '2.0mo');
  assert.equal(formatInterval(730), '2.0y');
});

test('resolveEffectiveWeights and getActiveFsrsParameterSet safely reject malformed weights', () => {
  assert.deepEqual(resolveEffectiveWeights([1, 2, 3]), DEFAULT_FSRS6_PARAMETERS);
  assert.deepEqual(
    resolveEffectiveWeights(DEFAULT_FSRS6_PARAMETERS.map((w, i) => (i === 0 ? Number.NaN : w))),
    DEFAULT_FSRS6_PARAMETERS,
  );

  const validCustom: FsrsParameterSetEntity = {
    parameterSetId: 'custom_v1',
    schedulerVersion: DEFAULT_SCHEDULER_VERSION,
    algorithmName: 'FSRS-6',
    parameters: DEFAULT_FSRS6_PARAMETERS.map((w, i) => (i === 0 ? 0.5 : w)),
    source: 'PERSONALIZED',
    createdAt: BASE_TIME,
    activatedAt: BASE_TIME,
    isActive: true,
  };
  const resolved = getActiveFsrsParameterSet([validCustom]);
  assert.equal(resolved.parameterSetId, 'custom_v1');
  assert.equal(resolved.weights[0], 0.5);

  const fallback = getActiveFsrsParameterSet([]);
  assert.equal(fallback.parameterSetId, DEFAULT_PARAMETER_SET_ID);
  assert.deepEqual(fallback.weights, DEFAULT_FSRS6_PARAMETERS);
});

test('replayCardScheduleFromHistory is deterministic and order-independent across shuffled review arrays', () => {
  const card = makeNewCard({ front: 'Edited front on PC', back: 'Updated back' });
  const events: ReviewHistoryEntity[] = [
    {
      id: 'ev-1',
      cardId: card.id,
      deckId: card.deckId,
      rating: 'GOOD',
      previousIntervalDays: 0,
      newIntervalDays: 0.01,
      dueAt: BASE_TIME + 600_000,
      difficultyAfter: 0,
      stabilityAfter: 0,
      reviewedAt: BASE_TIME + 1_000,
      sessionId: 'android-s1',
      durationMs: 2000,
      deletedAt: null,
      reviewType: 'SCHEDULED',
    },
    {
      id: 'ev-2',
      cardId: card.id,
      deckId: card.deckId,
      rating: 'GOOD',
      previousIntervalDays: 0.01,
      newIntervalDays: 3,
      dueAt: BASE_TIME + 3 * DAY_MS,
      difficultyAfter: 0,
      stabilityAfter: 0,
      reviewedAt: BASE_TIME + 601_000,
      sessionId: 'pc-s1',
      durationMs: 1800,
      deletedAt: null,
      reviewType: 'SCHEDULED',
    },
    {
      id: 'ev-3',
      cardId: card.id,
      deckId: card.deckId,
      rating: 'EASY',
      previousIntervalDays: 3,
      newIntervalDays: 10,
      dueAt: BASE_TIME + 13 * DAY_MS,
      difficultyAfter: 0,
      stabilityAfter: 0,
      reviewedAt: BASE_TIME + 3 * DAY_MS,
      sessionId: 'android-s2',
      durationMs: 1500,
      deletedAt: null,
      reviewType: 'SCHEDULED',
    },
    // CRAM event must not affect FSRS-6 scheduling state
    {
      id: 'ev-cram',
      cardId: card.id,
      deckId: card.deckId,
      rating: 'AGAIN',
      previousIntervalDays: 10,
      newIntervalDays: 0,
      dueAt: BASE_TIME,
      difficultyAfter: 0,
      stabilityAfter: 0,
      reviewedAt: BASE_TIME + 4 * DAY_MS,
      sessionId: 'cram-1',
      durationMs: 900,
      deletedAt: null,
      reviewType: 'CRAM',
    },
  ];

  const ordered = replayCardScheduleFromHistory(card, events);
  const shuffled = replayCardScheduleFromHistory(card, [events[3], events[2], events[0], events[1]]);
  const duplicated = replayCardScheduleFromHistory(card, [...events, events[1]]);

  assert.equal(ordered.front, 'Edited front on PC');
  assert.equal(ordered.reviewCount, 3);
  assert.equal(ordered.correctCount, 3);
  assert.equal(ordered.lapses, 0);
  assert.deepEqual(shuffled, ordered);
  assert.deepEqual(duplicated, ordered);
});
