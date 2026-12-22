import test from 'node:test';
import assert from 'node:assert/strict';
import JSZip from 'jszip';
import {
  DEFAULT_FSRS6_ALGORITHM_NAME,
  DEFAULT_FSRS6_PARAMETERS,
  DEFAULT_PARAMETER_SET_ID,
  DEFAULT_SCHEDULER_VERSION,
  WEB_PLACEHOLDER_PARAMETER_SET_ID,
  WEB_PLACEHOLDER_SCHEDULER_VERSION,
  createDefaultFsrsParameterSet,
  normalizeFsrsParameterSets,
  normalizeReviewType,
  type DeckNoteEntity,
  type FsrsParameterSetEntity,
  type RushCollection,
} from '../types/rush';
import { sha256Hex } from './sha256';
import {
  buildPlainTextPreview,
  computeNoteContentHash,
  createNoteBlock,
  encodeNoteDocument,
  extractLegacyDocBlocks,
  getDirectDocumentBlock,
  parseClozeSegments,
  parseDocxArrayBufferToBlocks,
  resolveEffectiveCardType,
  resolveMcqMetadata,
  sanitizeNoteDocument,
} from './noteCodec';
import {
  LEGACY_RUSH_FULL_FORMAT_ID,
  RUSHFILE_CURRENT_VERSION,
  RUSHFILE_EXTENSION,
  RUSHFILE_FORMAT_ID,
  RUSHFILE_MANIFEST_ENTRY,
  RUSHFILE_PAYLOAD_ENTRY,
  RUSH_NATIVE_FORMAT_ID,
  RushFileError,
  applyImportPayloadToCollection,
  buildApkgArchive,
  buildRushFileArchive,
  buildStandardRushFilename,
  buildTextExport,
  detectRushPackageType,
  inspectApkgArchive,
  inspectRushFileArchive,
  type BinaryAttachmentRecord,
} from './rushfileEngine';

function createTestCollection(): {
  collection: RushCollection;
  attachments: Map<string, BinaryAttachmentRecord>;
} {
  const now = 1700000000000;
  const pdfBytes = new TextEncoder().encode('%PDF-1.4\n1 0 obj << /Type /Catalog >> endobj\n%%EOF');
  const imgBytes = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13]);

  const attachments = new Map<string, BinaryAttachmentRecord>([
    [
      'lecture1.pdf',
      {
        fileName: 'lecture1.pdf',
        displayName: 'Cardiac Cycle Lecture.pdf',
        mimeType: 'application/pdf',
        bytes: pdfBytes,
      },
    ],
    [
      'heart_diagram.png',
      {
        fileName: 'heart_diagram.png',
        displayName: 'heart_diagram.png',
        mimeType: 'image/png',
        bytes: imgBytes,
      },
    ],
  ]);

  const docNoteContent = encodeNoteDocument({
    version: 1,
    blocks: [
      createNoteBlock({
        id: 'doc-blk-1',
        type: 'DOCUMENT',
        text: 'PDF document preserved',
        attachmentFileName: 'lecture1.pdf',
        attachmentDisplayName: 'Cardiac Cycle Lecture.pdf',
        attachmentMimeType: 'application/pdf',
        attachmentSizeBytes: pdfBytes.byteLength,
      }),
    ],
  });

  const richNoteContent = encodeNoteDocument({
    version: 1,
    blocks: [
      createNoteBlock({ id: 'b1', type: 'HEADING', headingLevel: 1, text: 'Cardiac Physiology' }),
      createNoteBlock({ id: 'b2', type: 'PARAGRAPH', text: '**Preload** determines end-diastolic volume.' }),
      createNoteBlock({
        id: 'b3',
        type: 'TABLE',
        tableRows: [
          ['Phase', 'Valves'],
          ['Systole', 'AV closed, Semilunar open'],
        ],
      }),
      createNoteBlock({
        id: 'b4',
        type: 'IMAGE',
        text: 'Cross-section diagram',
        attachmentFileName: 'heart_diagram.png',
        attachmentDisplayName: 'heart_diagram.png',
        attachmentMimeType: 'image/png',
        attachmentSizeBytes: imgBytes.byteLength,
      }),
    ],
  });

  const collection: RushCollection = {
    categories: [
      {
        id: 'cat-med',
        name: 'Medicine',
        parentCategoryId: null,
        description: 'Medical subjects',
        colorHex: '#A53860',
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'cat-cardio',
        name: 'Cardiology',
        parentCategoryId: 'cat-med',
        description: 'Heart and circulation',
        colorHex: '#DA627D',
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    decks: [
      {
        id: 'deck-1',
        title: 'Cardiology Essentials',
        description: 'Core physiology',
        categoryId: 'cat-cardio',
        parentDeckId: null,
        isMainDeck: true,
        coverIcon: 'heart',
        sourceType: 'LOCAL',
        sourceUrl: null,
        isPinned: true,
        isFavorite: true,
        isArchived: false,
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        lastStudiedAt: now,
        deletedAt: null,
      },
    ],
    cards: [
      {
        id: 'card-basic',
        deckId: 'deck-1',
        front: 'What is normal resting HR?',
        back: '60-100 bpm',
        notes: 'Adult baseline',
        categoryId: 'cat-cardio',
        cardType: 'BASIC',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'EASY',
        cramReviewCount: 2,
        lastCramStudiedAt: now,
        status: 'REVIEW',
        difficulty: 4.2,
        stability: 12.5,
        intervalDays: 10,
        previousIntervalDays: 4,
        learningStepIndex: 0,
        reviewCount: 5,
        correctCount: 5,
        lapses: 0,
        lastReviewedAt: now,
        dueAt: now + 86400000,
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'card-cloze',
        deckId: 'deck-1',
        front: 'The {{c1::SA node::pacemaker}} sets normal sinus rhythm.',
        back: 'Located in right atrium',
        notes: '',
        categoryId: 'cat-cardio',
        cardType: 'CLOZE',
        typeMetadataJson: null,
        isFavorite: true,
        cramDifficulty: 'MODERATE',
        cramReviewCount: 1,
        lastCramStudiedAt: now,
        status: 'NEW',
        difficulty: 5.0,
        stability: 0,
        intervalDays: 0,
        previousIntervalDays: 0,
        learningStepIndex: 0,
        reviewCount: 0,
        correctCount: 0,
        lapses: 0,
        lastReviewedAt: null,
        dueAt: null,
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'card-mcq',
        deckId: 'deck-1',
        front: 'Which valve lies between the LA and LV?',
        back: 'B. Mitral valve',
        notes: 'Also known as bicuspid valve',
        categoryId: 'cat-cardio',
        cardType: 'MULTIPLE_CHOICE',
        typeMetadataJson: JSON.stringify({
          manualOverride: true,
          mcq: {
            question: 'Which valve lies between the LA and LV?',
            choices: [
              { label: 'A', text: 'Tricuspid' },
              { label: 'B', text: 'Mitral' },
              { label: 'C', text: 'Aortic' },
              { label: 'D', text: 'Pulmonic' },
            ],
            correctLabel: 'B',
            rationale: 'The mitral (bicuspid) valve guards the left AV orifice.',
          },
        }),
        isFavorite: false,
        cramDifficulty: 'DIFFICULT',
        cramReviewCount: 3,
        lastCramStudiedAt: now,
        status: 'LEARNING',
        difficulty: 6.1,
        stability: 1.5,
        intervalDays: 1,
        previousIntervalDays: 0,
        learningStepIndex: 1,
        reviewCount: 2,
        correctCount: 1,
        lapses: 1,
        lastReviewedAt: now,
        dueAt: now + 3600000,
        sortOrder: 2,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    cardImages: [
      {
        id: 'ci-1',
        cardId: 'card-basic',
        side: 'BACK',
        fileName: 'heart_diagram.png',
        mimeType: 'image/png',
        sizeBytes: imgBytes.byteLength,
        sha256: '',
        sortOrder: 0,
        createdAt: now,
      },
    ],
    reviewHistory: [
      {
        id: 'rh-1',
        cardId: 'card-basic',
        deckId: 'deck-1',
        rating: 'GOOD',
        previousIntervalDays: 4,
        newIntervalDays: 10,
        dueAt: now + 86400000,
        difficultyAfter: 4.2,
        stabilityAfter: 12.5,
        reviewedAt: now,
        sessionId: 'sess-1',
        durationMs: 3200,
        deletedAt: null,
      },
    ],
    deckNotes: [
      {
        id: 'note-doc',
        deckId: 'deck-1',
        title: 'Cardiac Cycle Lecture',
        contentJson: docNoteContent,
        plainTextPreview: 'Cardiac Cycle Lecture.pdf',
        contentHash: '',
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'note-rich',
        deckId: 'deck-1',
        title: 'Cardiac Physiology Notes',
        contentJson: richNoteContent,
        plainTextPreview: 'Cardiac Physiology',
        contentHash: '',
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    settings: {
      themeKey: 'dark_glassy_gloss',
      timerEnabled: false,
      timerSeconds: 30,
      lastDiagnosticAt: null,
    },
  };

  return { collection, attachments };
}

test('getDirectDocumentBlock identifies uploaded PDF/DOC/DOCX notes for single-tap open', () => {
  const { collection } = createTestCollection();
  const docNote = collection.deckNotes[0];
  const richNote = collection.deckNotes[1];

  const direct = getDirectDocumentBlock(docNote);
  assert.ok(direct);
  assert.equal(direct.attachmentDisplayName, 'Cardiac Cycle Lecture.pdf');

  // Rich note with headings, tables, images opens in Note Editor instead
  assert.equal(getDirectDocumentBlock(richNote), null);

  // DOCX single-file note also qualifies for direct single-tap open
  const docxNote: DeckNoteEntity = {
    ...docNote,
    id: 'note-docx',
    contentJson: encodeNoteDocument({
      version: 1,
      blocks: [
        createNoteBlock({
          type: 'DOCUMENT',
          attachmentFileName: 'syllabus.docx',
          attachmentDisplayName: 'Course Syllabus.docx',
          attachmentMimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        }),
      ],
    }),
  };
  assert.ok(getDirectDocumentBlock(docxNote));
});

test('noteCodec sanitizes duplicate block IDs, clamps widths, and computes stable SHA-256 hash', async () => {
  const doc = sanitizeNoteDocument({
    version: 1,
    blocks: [
      createNoteBlock({ id: 'dup', type: 'HEADING', headingLevel: 9, text: 'Title', displayWidthFraction: 99 }),
      createNoteBlock({ id: 'dup', type: 'TABLE', tableRows: [['A', 'B'], ['only-one']] }),
    ],
  });
  assert.notEqual(doc.blocks[0].id, doc.blocks[1].id);
  assert.equal(doc.blocks[0].headingLevel, 3);
  assert.equal(doc.blocks[0].displayWidthFraction, 1);
  assert.equal(doc.blocks[1].tableRows[1].length, 2);

  const h1 = await computeNoteContentHash('My Note', doc);
  const h2 = await computeNoteContentHash('  my note ', doc);
  assert.equal(h1, h2);
  assert.equal(h1.length, 64);

  const preview = buildPlainTextPreview(doc);
  assert.ok(preview.includes('Title'));
  assert.ok(preview.includes('A | B'));
});

test('parseDocxArrayBufferToBlocks extracts headings, bold runs, lists, and tables', async () => {
  const zip = new JSZip();
  zip.file(
    'word/document.xml',
    `<?xml version="1.0" encoding="UTF-8"?>
    <w:document><w:body>
      <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Neuro Anatomy</w:t></w:r></w:p>
      <w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Cerebellum</w:t></w:r><w:r><w:t> coordinates balance.</w:t></w:r></w:p>
      <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>Pons</w:t></w:r></w:p>
      <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Lobe</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Function</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
    </w:body></w:document>`,
  );
  const bytes = await zip.generateAsync({ type: 'uint8array' });
  const blocks = await parseDocxArrayBufferToBlocks(bytes);
  assert.equal(blocks[0].type, 'HEADING');
  assert.equal(blocks[0].text, 'Neuro Anatomy');
  assert.equal(blocks[1].type, 'PARAGRAPH');
  assert.ok(blocks[1].text.includes('**Cerebellum**'));
  assert.equal(blocks[2].type, 'BULLET_LIST');
  assert.equal(blocks[3].type, 'TABLE');
  assert.deepEqual(blocks[3].tableRows[0], ['Lobe', 'Function']);
});

test('extractLegacyDocBlocks extracts readable text from binary DOC payload', () => {
  const sample = new TextEncoder().encode('\x00\x01Pharmacology Review\x00\x02Beta blockers lower heart rate.\x00\xff');
  const blocks = extractLegacyDocBlocks(sample);
  assert.ok(blocks.length >= 2);
  assert.ok(blocks[0].text.includes('Pharmacology Review'));
});

test('Cloze parser and card type resolver handle BASIC, CLOZE, MCQ, and manualOverride', () => {
  const { collection } = createTestCollection();
  assert.equal(resolveEffectiveCardType(collection.cards[0]), 'BASIC');
  assert.equal(resolveEffectiveCardType(collection.cards[1]), 'CLOZE');
  assert.equal(resolveEffectiveCardType(collection.cards[2]), 'MULTIPLE_CHOICE');

  const mcq = resolveMcqMetadata(collection.cards[2]);
  assert.ok(mcq);
  assert.equal(mcq.correctLabel, 'B');
  assert.equal(mcq.choices.length, 4);

  // Manual override prevents auto-MCQ rendering
  const overridden = {
    ...collection.cards[2],
    cardType: 'BASIC' as const,
    typeMetadataJson: JSON.stringify({ manualOverride: true }),
  };
  assert.equal(resolveEffectiveCardType(overridden), 'BASIC');

  const segs = parseClozeSegments('The {{c1::SA node::pacemaker}} fires first.');
  assert.equal(segs.length, 3);
  assert.equal(segs[1].isCloze, true);
  assert.equal(segs[1].text, 'SA node');
  assert.equal(segs[1].hint, 'pacemaker');
});

test('.rush native round-trip preserves all RUSH data, card types, categories, notes, and binary attachments', async () => {
  const { collection, attachments } = createTestCollection();

  assert.equal(RUSHFILE_EXTENSION, 'rush');
  assert.ok(buildStandardRushFilename('rush', 1700000000000).endsWith(' RUSH.rush'));

  const { blobBytes, manifest } = await buildRushFileArchive({
    collection,
    deckIds: null,
    includeProgress: true,
    readAttachment: async (name) => attachments.get(name) ?? null,
    iconBytes: new Uint8Array([1, 2, 3, 4]),
  });

  assert.equal(manifest.format, RUSH_NATIVE_FORMAT_ID);
  assert.equal(manifest.format, RUSHFILE_FORMAT_ID);
  assert.equal(manifest.formatVersion, RUSHFILE_CURRENT_VERSION);
  assert.equal(manifest.deckCount, 1);
  assert.equal(manifest.cardCount, 3);
  assert.deepEqual(manifest.cardTypeBreakdown, { basic: 1, cloze: 1, multipleChoice: 1 });
  assert.equal(manifest.categoryCount, 2);
  assert.equal(manifest.noteCount, 2);
  assert.equal(manifest.attachmentCount, 2);
  assert.equal(await detectRushPackageType(blobBytes), 'RUSH');

  const inspected = await inspectRushFileArchive(blobBytes);
  assert.equal(inspected.payload.decks.length, 1);
  assert.equal(inspected.payload.cards.length, 3);
  assert.equal(inspected.payload.cards[2].cardType, 'MULTIPLE_CHOICE');
  assert.ok(inspected.payload.cards[2].typeMetadataJson?.includes('Mitral'));
  assert.equal(inspected.payload.categories.length, 2);
  assert.equal(inspected.payload.categories[1].parentCategoryId, 'cat-med');
  assert.equal(inspected.payload.deckNotes.length, 2);
  assert.equal(inspected.attachments.size, 2);
  assert.deepEqual(inspected.attachments.get('lecture1.pdf')?.bytes, attachments.get('lecture1.pdf')?.bytes);

  // Restore into an empty collection
  const emptyCollection: RushCollection = {
    categories: [],
    decks: [],
    cards: [],
    cardImages: [],
    reviewHistory: [],
    deckNotes: [],
    settings: collection.settings,
  };
  const { nextCollection, summary } = await applyImportPayloadToCollection({
    existing: emptyCollection,
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: inspected.attachments.size,
  });

  assert.equal(summary.decksAdded, 1);
  assert.equal(summary.cardsAdded, 3);
  assert.equal(summary.categoriesAdded, 2);
  assert.equal(summary.notesAdded, 2);
  assert.equal(summary.historyRestored, 1);
  assert.equal(nextCollection.cards.find((c) => c.id === 'card-mcq')?.cardType, 'MULTIPLE_CHOICE');
});

test('.rushfile validator rejects corrupted, wrong-format, incompatible version, and tampered archives', async () => {
  // 1. Corrupted bytes
  await assert.rejects(
    () => inspectRushFileArchive(new Uint8Array([0, 1, 2, 3, 4])),
    (err: unknown) => err instanceof RushFileError && err.code === 'CORRUPTED_ARCHIVE',
  );

  // 2. Missing manifest
  const noManifestZip = new JSZip();
  noManifestZip.file('other.txt', 'hello');
  const noManifestBytes = await noManifestZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(noManifestBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'MISSING_MANIFEST',
  );

  // 3. Incompatible future version
  const { collection, attachments } = createTestCollection();
  const { blobBytes } = await buildRushFileArchive({
    collection,
    deckIds: null,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });
  const futureZip = await JSZip.loadAsync(blobBytes);
  const manifestObj = JSON.parse(await futureZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  manifestObj.formatVersion = 99;
  futureZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(manifestObj));
  const futureBytes = await futureZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(futureBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'INCOMPATIBLE_VERSION',
  );

  // 4. Tampered payload (SHA-256 mismatch)
  const tamperZip = await JSZip.loadAsync(blobBytes);
  const payloadText = await tamperZip.file(RUSHFILE_PAYLOAD_ENTRY)!.async('text');
  tamperZip.file(RUSHFILE_PAYLOAD_ENTRY, payloadText.replace('Cardiology Essentials', 'TAMPERED'));
  const tamperBytes = await tamperZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(tamperBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'CHECKSUM_MISMATCH',
  );

  // 5. Wrong format ID
  const wrongFmtZip = await JSZip.loadAsync(blobBytes);
  const m2 = JSON.parse(await wrongFmtZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  m2.format = 'OTHER_APP_BACKUP';
  wrongFmtZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(m2));
  const wrongFmtBytes = await wrongFmtZip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(wrongFmtBytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'UNSUPPORTED_FORMAT',
  );
});

test('.apkg compatibility export and import preserves cards, categories, notes, and text exports', async () => {
  const { collection, attachments } = createTestCollection();
  const { blobBytes } = await buildApkgArchive({
    collection,
    deckIds: null,
    includeProgress: false,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });

  const inspected = await inspectApkgArchive(blobBytes);
  assert.equal(inspected.format, 'APKG');
  assert.equal(inspected.hasCategorizationMetadata, true);
  assert.equal(inspected.hasNotesMetadata, true);
  assert.equal(inspected.hasProgress, false);
  assert.equal(inspected.deckCount, 1);
  assert.equal(inspected.cardCount, 3);
  assert.equal(inspected.payload.cards[0].reviewCount, 0);
  assert.equal(inspected.noteCount, 2);

  // Duplicate skip strategy prevents duplicate decks/cards/notes
  const { summary } = await applyImportPayloadToCollection({
    existing: collection,
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(summary.decksSkipped, 1);
  assert.equal(summary.cardsSkipped, 3);
  assert.equal(summary.notesSkipped, 2);

  // Text exports work
  const csv = buildTextExport('CSV', collection.decks, collection.cards);
  assert.ok(csv.content.startsWith('Front,Back,Notes,CardType,Deck'));
  assert.ok(csv.content.includes('MULTIPLE_CHOICE'));
  assert.equal(await detectRushPackageType(blobBytes), 'APKG');
});

test('inspectRushFileArchive accepts legacy RUSH_FULL_ARCHIVE v1 backups', async () => {
  const { collection, attachments } = createTestCollection();
  const { blobBytes } = await buildRushFileArchive({
    collection,
    deckIds: null,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });
  const legacyZip = await JSZip.loadAsync(blobBytes);
  const legacyManifest = JSON.parse(await legacyZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  legacyManifest.format = LEGACY_RUSH_FULL_FORMAT_ID;
  legacyManifest.formatVersion = 1;
  legacyZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(legacyManifest));
  const legacyBytes = await legacyZip.generateAsync({ type: 'uint8array' });

  const inspected = await inspectRushFileArchive(legacyBytes);
  assert.equal(inspected.manifest.format, LEGACY_RUSH_FULL_FORMAT_ID);
  assert.equal(inspected.payload.cards.length, 3);
});

test('FSRS-6 additive metadata round-trips in .rush, preserves legacy compatibility, and never overwrites historical parameter sets', async () => {
  const defaultSet = createDefaultFsrsParameterSet(1_700_000_000_000);
  assert.equal(defaultSet.parameterSetId, DEFAULT_PARAMETER_SET_ID);
  assert.equal(defaultSet.schedulerVersion, DEFAULT_SCHEDULER_VERSION);
  assert.equal(defaultSet.algorithmName, DEFAULT_FSRS6_ALGORITHM_NAME);
  assert.equal(defaultSet.source, 'DEFAULT');
  assert.equal(defaultSet.isActive, true);
  assert.equal(defaultSet.parameters.length, 21);
  assert.deepEqual(defaultSet.parameters, [...DEFAULT_FSRS6_PARAMETERS]);

  const personalizedSet: FsrsParameterSetEntity = {
    parameterSetId: 'personalized_fsrs6_v1',
    schedulerVersion: DEFAULT_SCHEDULER_VERSION,
    algorithmName: DEFAULT_FSRS6_ALGORITHM_NAME,
    parameters: [...DEFAULT_FSRS6_PARAMETERS],
    source: 'PERSONALIZED',
    createdAt: 1_700_100_000_000,
    activatedAt: 1_700_100_000_000,
    isActive: true,
  };

  const { collection, attachments } = createTestCollection();
  const collectionWithMeta: RushCollection = {
    ...collection,
    fsrsParameterSets: [{ ...defaultSet, isActive: false }, personalizedSet],
    reviewHistory: [
      {
        ...collection.reviewHistory[0],
        reviewType: 'SCHEDULED',
        schedulerVersion: DEFAULT_SCHEDULER_VERSION,
        parameterSetId: personalizedSet.parameterSetId,
      },
    ],
  };

  // 1. Export & re-import with progress preserves all existing + new metadata without forbidden fields
  const { blobBytes, manifest } = await buildRushFileArchive({
    collection: collectionWithMeta,
    deckIds: null,
    includeProgress: true,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });
  assert.equal(manifest.parameterSetCount, 2);

  const inspected = await inspectRushFileArchive(blobBytes);
  assert.equal(inspected.payload.fsrsParameterSets?.length, 2);
  assert.equal(inspected.payload.reviewHistory.length, 1);
  const rh = inspected.payload.reviewHistory[0];
  assert.equal(rh.reviewType, 'SCHEDULED');
  assert.equal(rh.schedulerVersion, DEFAULT_SCHEDULER_VERSION);
  assert.equal(rh.parameterSetId, 'personalized_fsrs6_v1');
  // Existing fields intact
  assert.equal(rh.cardId, 'card-basic');
  assert.equal(rh.rating, 'GOOD');
  assert.equal(rh.durationMs, 3200);
  // Forbidden fields must not exist
  assert.equal('selfRatedConfidence' in rh, false);
  assert.equal('responseTimeMs' in rh, false);
  assert.equal('answerChanged' in rh, false);

  // 2. Exporting without progress clears reviewHistory but retains fsrsParameterSets
  const noProg = await buildRushFileArchive({
    collection: collectionWithMeta,
    deckIds: null,
    includeProgress: false,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });
  assert.equal(noProg.payload.reviewHistory.length, 0);
  assert.equal(noProg.payload.fsrsParameterSets?.length, 2);

  // 3. Non-destructive merge preserves existing historical parameter set when incoming ID collides
  const existingHistorical: FsrsParameterSetEntity = {
    ...defaultSet,
    parameters: defaultSet.parameters.map((w, i) => (i === 0 ? 0.999 : w)),
    isActive: true,
  };
  const { nextCollection } = await applyImportPayloadToCollection({
    existing: {
      categories: [],
      decks: [],
      cards: [],
      cardImages: [],
      reviewHistory: [],
      deckNotes: [],
      settings: collection.settings,
      fsrsParameterSets: [existingHistorical],
    },
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(nextCollection.fsrsParameterSets?.length, 2);
  const keptDefault = nextCollection.fsrsParameterSets?.find((p) => p.parameterSetId === DEFAULT_PARAMETER_SET_ID);
  assert.equal(keptDefault?.parameters[0], 0.999);
  assert.equal(keptDefault?.isActive, true);
  const addedPersonalized = nextCollection.fsrsParameterSets?.find((p) => p.parameterSetId === 'personalized_fsrs6_v1');
  assert.ok(addedPersonalized);
  assert.equal(addedPersonalized?.isActive, false);

  // 4. Legacy .rush archive missing reviewType, schedulerVersion, parameterSetId, and fsrsParameterSets still imports cleanly
  const legacyZip = await JSZip.loadAsync(blobBytes);
  const rawPayload = JSON.parse(await legacyZip.file(RUSHFILE_PAYLOAD_ENTRY)!.async('text'));
  delete rawPayload.fsrsParameterSets;
  rawPayload.reviewHistory = rawPayload.reviewHistory.map((item: Record<string, unknown>) => {
    const copy = { ...item };
    delete copy.reviewType;
    delete copy.schedulerVersion;
    delete copy.parameterSetId;
    return copy;
  });
  const legacyPayloadText = JSON.stringify(rawPayload);
  const legacySha = await sha256Hex(legacyPayloadText);
  legacyZip.file(RUSHFILE_PAYLOAD_ENTRY, legacyPayloadText);
  const legacyManifest = JSON.parse(await legacyZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  delete legacyManifest.parameterSetCount;
  legacyManifest.payloadSha256 = legacySha;
  legacyZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(legacyManifest));
  const legacyBytes = await legacyZip.generateAsync({ type: 'uint8array' });

  const legacyInspected = await inspectRushFileArchive(legacyBytes);
  assert.equal(legacyInspected.payload.reviewHistory.length, 1);
  assert.equal(legacyInspected.payload.fsrsParameterSets?.length, 0);
  const mergedLegacy = await applyImportPayloadToCollection({
    existing: {
      categories: [],
      decks: [],
      cards: [],
      cardImages: [],
      reviewHistory: [],
      deckNotes: [],
      settings: collection.settings,
    },
    payload: legacyInspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(mergedLegacy.nextCollection.reviewHistory.length, 1);
  assert.equal(mergedLegacy.nextCollection.fsrsParameterSets?.length, 1);
  assert.equal(mergedLegacy.nextCollection.fsrsParameterSets?.[0].parameterSetId, DEFAULT_PARAMETER_SET_ID);
});

test('Web & Desktop import Android v3/v4 .rush archives, reject v5+, map legacy RECALL to SCHEDULED, enforce single active set, and use distinct placeholder IDs', async () => {
  const { collection, attachments } = createTestCollection();
  const { blobBytes } = await buildRushFileArchive({
    collection: {
      ...collection,
      categories: [
        { ...collection.categories[0], level: 'PROGRAM' },
        { ...collection.categories[1], level: 'COURSE' },
      ],
      decks: [
        {
          ...collection.decks[0],
          programCategoryId: 'cat-med',
          courseCategoryId: 'cat-cardio',
        },
      ],
      fsrsParameterSets: [createDefaultFsrsParameterSet(1_700_000_000_000)],
      reviewHistory: [
        {
          ...collection.reviewHistory[0],
          reviewType: 'RECALL' as unknown as 'SCHEDULED',
          schedulerVersion: DEFAULT_SCHEDULER_VERSION,
          parameterSetId: DEFAULT_PARAMETER_SET_ID,
        },
      ],
      androidSettings: [{ key: 'daily_goal', value: '50' }],
      diagnosticAssessments: [{ id: 'diag-1', completedAt: 1_700_000_100_000 }],
      diagnosticQuestionResults: [{ id: 'dqr-1', assessmentId: 'diag-1', isCorrect: true }],
      cramSessions: [{ id: 'cram-1', deckId: 'deck-1', updatedAt: 1_700_000_200_000 }],
      cramQuestionStates: [{ id: 'cqs-1', sessionId: 'cram-1', isSkipped: false }],
      activityLogs: [{ id: 'log-1', type: 'DECK_CREATED', timestamp: 1_700_000_300_000 }],
    },
    deckIds: null,
    includeProgress: true,
    readAttachment: async (n) => attachments.get(n) ?? null,
  });

  // 1. Android v3 archive (formatVersion: 3, minReaderVersion: 1, historyCount instead of reviewHistoryCount)
  const v3Zip = await JSZip.loadAsync(blobBytes);
  const v3Manifest = JSON.parse(await v3Zip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  v3Manifest.formatVersion = 3;
  v3Manifest.minReaderVersion = 1;
  v3Manifest.historyCount = v3Manifest.reviewHistoryCount;
  delete v3Manifest.reviewHistoryCount;
  v3Zip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(v3Manifest));
  const v3Bytes = await v3Zip.generateAsync({ type: 'uint8array' });

  const v3Inspected = await inspectRushFileArchive(v3Bytes);
  assert.equal(v3Inspected.manifest.formatVersion, 3);
  assert.equal(v3Inspected.manifest.reviewHistoryCount, 1);
  assert.equal(v3Inspected.payload.fsrsParameterSets?.length, 1);
  // Legacy RECALL record is mapped safely to SCHEDULED without dropping it
  assert.equal(v3Inspected.payload.reviewHistory.length, 1);
  assert.equal(v3Inspected.payload.reviewHistory[0].reviewType, 'SCHEDULED');
  assert.equal(normalizeReviewType('RECALL'), 'SCHEDULED');
  assert.equal(normalizeReviewType('recall'), 'SCHEDULED');
  assert.equal(normalizeReviewType('CRAM'), 'CRAM');
  assert.equal(normalizeReviewType('DIAGNOSTIC'), 'DIAGNOSTIC');

  // 2. Android v4 archive (3-tier counts, Android images/ & note_attachments/ prefixes, extra payload tables)
  const v4Zip = await JSZip.loadAsync(blobBytes);
  const v4Manifest = JSON.parse(await v4Zip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  v4Manifest.formatVersion = 4;
  v4Manifest.minReaderVersion = 1;
  v4Manifest.programCount = 1;
  v4Manifest.courseCount = 1;
  v4Manifest.topicCount = 0;
  v4Manifest.historyCount = 1;
  delete v4Manifest.reviewHistoryCount;
  v4Zip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(v4Manifest));
  v4Zip.file('images/android_card_img.png', new Uint8Array([137, 80, 78, 71]));
  v4Zip.file('note_attachments/android_note.pdf', new TextEncoder().encode('%PDF-1.4'));
  const v4Bytes = await v4Zip.generateAsync({ type: 'uint8array' });

  const v4Inspected = await inspectRushFileArchive(v4Bytes);
  assert.equal(v4Inspected.manifest.formatVersion, 4);
  assert.equal(v4Inspected.manifest.reviewHistoryCount, 1);
  assert.equal(v4Inspected.manifest.programCount, 1);
  assert.equal(v4Inspected.manifest.courseCount, 1);
  assert.equal(v4Inspected.payload.categories[0].level, 'PROGRAM');
  assert.equal(v4Inspected.payload.decks[0].programCategoryId, 'cat-med');
  assert.equal(v4Inspected.payload.settings?.length, 1);
  assert.equal(v4Inspected.payload.diagnosticAssessments?.length, 1);
  assert.equal(v4Inspected.payload.diagnosticQuestionResults?.length, 1);
  assert.equal(v4Inspected.payload.cramSessions?.length, 1);
  assert.equal(v4Inspected.payload.cramQuestionStates?.length, 1);
  assert.equal(v4Inspected.payload.activityLogs?.length, 1);
  assert.ok(v4Inspected.attachments.has('android_card_img.png'));
  assert.ok(v4Inspected.attachments.has('android_note.pdf'));

  // 2b. Unsupported future version (formatVersion: 5) must still be rejected
  const v5Zip = await JSZip.loadAsync(blobBytes);
  const v5Manifest = JSON.parse(await v5Zip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  v5Manifest.formatVersion = 5;
  v5Zip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(v5Manifest));
  const v5Bytes = await v5Zip.generateAsync({ type: 'uint8array' });
  await assert.rejects(
    () => inspectRushFileArchive(v5Bytes),
    (err: unknown) => err instanceof RushFileError && err.code === 'INCOMPATIBLE_VERSION',
  );

  // 3. Multiple active parameter sets normalize to strictly ONE active set without overwriting weights
  const olderDefault: FsrsParameterSetEntity = {
    ...createDefaultFsrsParameterSet(1_700_000_000_000),
    parameters: DEFAULT_FSRS6_PARAMETERS.map((w, i) => (i === 0 ? 0.333 : w)),
    isActive: true,
    activatedAt: 1_700_000_000_000,
  };
  const newerCustom: FsrsParameterSetEntity = {
    parameterSetId: 'custom_fsrs6_v2',
    schedulerVersion: DEFAULT_SCHEDULER_VERSION,
    algorithmName: DEFAULT_FSRS6_ALGORITHM_NAME,
    parameters: DEFAULT_FSRS6_PARAMETERS.map((w, i) => (i === 0 ? 0.444 : w)),
    source: 'PERSONALIZED',
    createdAt: 1_700_200_000_000,
    activatedAt: 1_700_200_000_000,
    isActive: true,
  };
  const normalized = normalizeFsrsParameterSets([olderDefault, newerCustom], 1_700_300_000_000);
  assert.equal(normalized.filter((p) => p.isActive).length, 1);
  assert.equal(normalized.find((p) => p.isActive)?.parameterSetId, 'custom_fsrs6_v2');
  assert.equal(
    normalized.find((p) => p.parameterSetId === DEFAULT_PARAMETER_SET_ID)?.parameters[0],
    0.333,
  );

  // 4. Web inactive-only list reactivates default without duplicating or wiping history
  const reactivated = normalizeFsrsParameterSets(
    [{ ...olderDefault, isActive: false }, { ...newerCustom, isActive: false }],
    1_700_300_000_000,
  );
  assert.equal(reactivated.length, 2);
  assert.equal(reactivated.filter((p) => p.isActive).length, 1);
  assert.equal(reactivated.find((p) => p.isActive)?.parameterSetId, DEFAULT_PARAMETER_SET_ID);

  // 5. Importing multiple active incoming sets into an empty store keeps only one active
  const multiActiveImport = await applyImportPayloadToCollection({
    existing: {
      categories: [],
      decks: [],
      cards: [],
      cardImages: [],
      reviewHistory: [
        {
          ...collection.reviewHistory[0],
          reviewType: 'RECALL' as unknown as 'SCHEDULED',
        },
      ],
      deckNotes: [],
      settings: collection.settings,
      fsrsParameterSets: [],
    },
    payload: {
      ...v3Inspected.payload,
      fsrsParameterSets: [olderDefault, newerCustom],
    },
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(
    multiActiveImport.nextCollection.fsrsParameterSets?.filter((p) => p.isActive).length,
    1,
  );
  assert.equal(
    multiActiveImport.nextCollection.reviewHistory.every((r) => r.reviewType === 'SCHEDULED'),
    true,
  );

  // 6. Web fixed-interval placeholder IDs are strictly distinct from official FSRS-6 IDs
  assert.notEqual(WEB_PLACEHOLDER_SCHEDULER_VERSION, DEFAULT_SCHEDULER_VERSION);
  assert.notEqual(WEB_PLACEHOLDER_PARAMETER_SET_ID, DEFAULT_PARAMETER_SET_ID);
});

test('Single-file .rush embeds deck categories with zero sidecar JSON, preserves hierarchy, prevents duplicates, restores soft-deleted IDs, and handles legacy archives', async () => {
  const now = 1_710_000_000_000;
  const baseCollection: RushCollection = {
    categories: [
      {
        id: 'cat-med',
        name: 'Medicine',
        parentCategoryId: null,
        description: 'Medical sciences',
        colorHex: '#A53860',
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'cat-nurs',
        name: 'Nursing',
        parentCategoryId: null,
        description: 'Nursing sciences',
        colorHex: '#3B82F6',
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'cat-med-pharm',
        name: 'Pharmacology',
        parentCategoryId: 'cat-med',
        description: 'Med pharm',
        colorHex: '#DA627D',
        sortOrder: 2,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'cat-nurs-pharm',
        name: 'Pharmacology',
        parentCategoryId: 'cat-nurs',
        description: 'Nursing pharm',
        colorHex: '#60A5FA',
        sortOrder: 3,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
    decks: [
      {
        id: 'deck-med-1',
        title: 'Cardiac Drugs',
        description: '',
        categoryId: 'cat-med-pharm',
        parentDeckId: null,
        isMainDeck: true,
        coverIcon: 'heart',
        sourceType: 'LOCAL',
        sourceUrl: null,
        isPinned: false,
        isFavorite: false,
        isArchived: false,
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        lastStudiedAt: now,
        deletedAt: null,
      },
      {
        id: 'deck-nurs-1',
        title: 'Bedside Meds',
        description: '',
        categoryId: 'cat-nurs-pharm',
        parentDeckId: null,
        isMainDeck: true,
        coverIcon: 'pill',
        sourceType: 'LOCAL',
        sourceUrl: null,
        isPinned: false,
        isFavorite: false,
        isArchived: false,
        sortOrder: 1,
        createdAt: now,
        updatedAt: now,
        lastStudiedAt: null,
        deletedAt: null,
      },
    ],
    cards: [
      {
        id: 'card-m1',
        deckId: 'deck-med-1',
        front: 'ACE inhibitor MOA',
        back: 'Blocks ACE',
        notes: '',
        categoryId: 'cat-med-pharm',
        cardType: 'BASIC',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'NONE',
        cramReviewCount: 0,
        lastCramStudiedAt: null,
        status: 'REVIEW',
        difficulty: 4.5,
        stability: 10,
        intervalDays: 8,
        previousIntervalDays: 3,
        learningStepIndex: 0,
        reviewCount: 4,
        correctCount: 4,
        lapses: 0,
        lastReviewedAt: now,
        dueAt: now + 86400000,
        sortOrder: 0,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
      {
        id: 'card-n1',
        deckId: 'deck-nurs-1',
        front: 'Safe IV flush',
        back: '0.9% NaCl',
        notes: '',
        categoryId: 'cat-nurs-pharm',
        cardType: 'BASIC',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'NONE',
        cramReviewCount: 0,
        lastCramStudiedAt: null,
        status: 'NEW',
        difficulty: 5.0,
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
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      },
    ],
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

  // 1. Export as a single self-contained .rush archive with NO separate JSON sidecars
  const { blobBytes, manifest } = await buildRushFileArchive({
    collection: baseCollection,
    deckIds: null,
    includeProgress: true,
    readAttachment: async () => null,
  });
  assert.equal(manifest.categoryCount, 4);
  assert.equal(manifest.categorizedDeckCount, 2);

  const zip = await JSZip.loadAsync(blobBytes);
  const jsonEntries = Object.keys(zip.files).filter((k) => k.endsWith('.json'));
  assert.deepEqual(
    jsonEntries.sort(),
    [RUSHFILE_MANIFEST_ENTRY, RUSHFILE_PAYLOAD_ENTRY].sort(),
  );
  assert.equal(jsonEntries.some((k) => k.includes('rushmeta')), false);

  // 2. Import into a clean DB: preserves original IDs, parent-child hierarchy, and sibling same-name categories
  const inspected = await inspectRushFileArchive(blobBytes);
  const cleanImport = await applyImportPayloadToCollection({
    existing: {
      categories: [],
      decks: [],
      cards: [],
      cardImages: [],
      reviewHistory: [],
      deckNotes: [],
      settings: baseCollection.settings,
    },
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(cleanImport.summary.categoriesAdded, 4);
  assert.equal(cleanImport.nextCollection.categories.length, 4);
  assert.equal(
    cleanImport.nextCollection.categories.find((c) => c.id === 'cat-med-pharm')?.parentCategoryId,
    'cat-med',
  );
  assert.equal(
    cleanImport.nextCollection.categories.find((c) => c.id === 'cat-nurs-pharm')?.parentCategoryId,
    'cat-nurs',
  );
  assert.equal(
    cleanImport.nextCollection.decks.find((d) => d.id === 'deck-med-1')?.categoryId,
    'cat-med-pharm',
  );
  assert.equal(
    cleanImport.nextCollection.decks.find((d) => d.id === 'deck-nurs-1')?.categoryId,
    'cat-nurs-pharm',
  );

  // 3. Re-import creates zero duplicates
  const reImport = await applyImportPayloadToCollection({
    existing: cleanImport.nextCollection,
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  assert.equal(reImport.summary.categoriesAdded, 0);
  assert.equal(reImport.nextCollection.categories.length, 4);
  assert.equal(reImport.summary.decksSkipped, 2);

  // 4. Soft-deleted local category with matching ID is restored in-place (no duplicate PK, no dangling deck.categoryId)
  const softDeletedDb: RushCollection = {
    categories: [
      { ...baseCollection.categories[0], deletedAt: now - 5000 },
      { ...baseCollection.categories[2], deletedAt: now - 5000 },
    ],
    decks: [
      { ...baseCollection.decks[0], categoryId: null, updatedAt: now + 10000 },
    ],
    cards: [],
    cardImages: [],
    reviewHistory: [],
    deckNotes: [],
    settings: baseCollection.settings,
  };
  const restored = await applyImportPayloadToCollection({
    existing: softDeletedDb,
    payload: inspected.payload,
    strategy: 'SKIP',
    includeCategorization: true,
    attachmentCount: 0,
  });
  const restoredMedPharm = restored.nextCollection.categories.find((c) => c.id === 'cat-med-pharm');
  assert.ok(restoredMedPharm);
  assert.equal(restoredMedPharm.deletedAt, null);
  assert.equal(restoredMedPharm.parentCategoryId, 'cat-med');
  assert.equal(
    restored.nextCollection.categories.filter((c) => c.id === 'cat-med-pharm').length,
    1,
  );
  // Existing active deck with missing categoryId is backfilled even under SKIP
  assert.equal(
    restored.nextCollection.decks.find((d) => d.id === 'deck-med-1')?.categoryId,
    'cat-med-pharm',
  );

  // 5. Legacy .rush archive omitting payload.categories imports gracefully with empty categories
  const legacyZip = await JSZip.loadAsync(blobBytes);
  const rawPayload = JSON.parse(await legacyZip.file(RUSHFILE_PAYLOAD_ENTRY)!.async('text'));
  delete rawPayload.categories;
  const legacyPayloadText = JSON.stringify(rawPayload);
  const legacySha = await sha256Hex(legacyPayloadText);
  legacyZip.file(RUSHFILE_PAYLOAD_ENTRY, legacyPayloadText);
  const legacyManifest = JSON.parse(await legacyZip.file(RUSHFILE_MANIFEST_ENTRY)!.async('text'));
  legacyManifest.payloadSha256 = legacySha;
  legacyZip.file(RUSHFILE_MANIFEST_ENTRY, JSON.stringify(legacyManifest));
  const legacyBytes = await legacyZip.generateAsync({ type: 'uint8array' });

  const legacyInspected = await inspectRushFileArchive(legacyBytes);
  assert.deepEqual(legacyInspected.payload.categories, []);
  assert.equal(legacyInspected.payload.decks.length, 2);
});

