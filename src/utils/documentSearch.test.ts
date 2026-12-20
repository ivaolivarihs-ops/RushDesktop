import assert from 'node:assert/strict';
import test from 'node:test';
import { deflateSync } from 'node:zlib';
import type { NoteBlock } from '../types/rush';
import {
  createNoteBlock,
  extractLegacyDocBlocks,
  extractPdfTextBlocksAsync,
} from './noteCodec';
import {
  collectBlockSearchMatches,
  formatSearchCounter,
  stepMatchIndex,
  stripInlineMarkdown,
} from './documentSearch';

const makeBlock = (overrides: Partial<NoteBlock>): NoteBlock => createNoteBlock(overrides);

test('stripInlineMarkdown removes bold/italic/underline/code delimiters cleanly', () => {
  assert.equal(stripInlineMarkdown('**Diabetes** *Mellitus* __Type 2__ `HbA1c`'), 'Diabetes Mellitus Type 2 HbA1c');
});

test('collectBlockSearchMatches finds matches across headings, paragraphs, lists, and tables', () => {
  const blocks: NoteBlock[] = [
    makeBlock({ id: 'h1', type: 'HEADING', headingLevel: 1, text: '**Diabetes** overview' }),
    makeBlock({ id: 'p1', text: 'Diabetes mellitus causes high blood glucose; diabetes type 2 is most common.' }),
    makeBlock({ id: 'img1', type: 'IMAGE', text: 'Diabetes ignored inside image caption' }),
    makeBlock({
      id: 't1',
      type: 'TABLE',
      tableRows: [
        ['Condition', 'Marker'],
        ['Diabetes', 'Diabetes mellitus screen'],
      ],
    }),
  ];

  const hits = collectBlockSearchMatches(blocks, 'diabetes');
  assert.equal(hits.length, 5);
  assert.equal(hits[0].blockId, 'h1');
  assert.equal(hits[0].matchIndexInUnit, 0);
  assert.equal(hits[1].blockId, 'p1');
  assert.equal(hits[1].matchIndexInUnit, 0);
  assert.equal(hits[2].blockId, 'p1');
  assert.equal(hits[2].matchIndexInUnit, 1);
  assert.equal(hits[3].blockId, 't1');
  assert.equal(hits[3].cellKey, '1:0');
  assert.equal(hits[4].blockId, 't1');
  assert.equal(hits[4].cellKey, '1:1');
});

test('formatSearchCounter and stepMatchIndex handle 0, 1, and multiple matches', () => {
  assert.equal(formatSearchCounter(0, 0), '0 of 0');
  assert.equal(formatSearchCounter(0, 1), '1 of 1');
  assert.equal(formatSearchCounter(2, 12), '3 of 12');

  assert.equal(stepMatchIndex(0, 0, 1), 0);
  assert.equal(stepMatchIndex(0, 1, 1), 0);
  assert.equal(stepMatchIndex(0, 1, -1), 0);
  assert.equal(stepMatchIndex(0, 3, -1), 2);
  assert.equal(stepMatchIndex(2, 3, 1), 0);
  assert.equal(stepMatchIndex(1, 3, 1), 2);
});

test('extractPdfTextBlocksAsync decompresses FlateDecode streams, preserves kerning spaces, and counts all 12 matches', async () => {
  const ops = [
    'BT /F1 12 Tf',
    ...Array.from({ length: 6 }, (_, i) => `[(Diabetes) -220 (Mellitus) -200 (case ${i + 1})] TJ`),
    ...Array.from({ length: 6 }, (_, i) => `(Diabetes Mellitus guideline ${i + 1}) Tj`),
    'ET',
  ].join('\n');
  const compressed = deflateSync(Buffer.from(ops, 'latin1'));
  const head = Buffer.from('%PDF-1.4\n1 0 obj << /Filter /FlateDecode >>\nstream\n', 'latin1');
  const tail = Buffer.from('\nendstream\nendobj\n%%EOF', 'latin1');
  const pdfBytes = new Uint8Array(Buffer.concat([head, compressed, tail]));

  const blocks = await extractPdfTextBlocksAsync(pdfBytes);
  assert.ok(blocks.length >= 12, `Expected >=12 blocks, got ${blocks.length}`);

  const matches = collectBlockSearchMatches(blocks, '  Diabetes Mellitus  ');
  assert.equal(matches.length, 12);
  assert.equal(formatSearchCounter(0, matches.length), '1 of 12');
  const next = stepMatchIndex(0, matches.length, 1);
  assert.equal(formatSearchCounter(next, matches.length), '2 of 12');
  const prev = stepMatchIndex(next, matches.length, -1);
  assert.equal(formatSearchCounter(prev, matches.length), '1 of 12');

  const missing = collectBlockSearchMatches(blocks, 'zzzznonexistentterm');
  assert.equal(missing.length, 0);
  assert.equal(formatSearchCounter(0, missing.length), '0 of 0');
});

test('extractLegacyDocBlocks extracts UTF-16LE short headings and >200 paragraphs', () => {
  const parts: number[] = [];
  const pushAscii = (s: string) => {
    for (let i = 0; i < s.length; i++) parts.push(s.charCodeAt(i));
  };
  const pushUtf16Le = (s: string) => {
    for (let i = 0; i < s.length; i++) {
      parts.push(s.charCodeAt(i) & 0xff, 0);
    }
  };
  pushAscii('Root Entry');
  parts.push(0, 0, 0, 0);
  pushUtf16Le('Diabetes Mellitus');
  parts.push(0, 0, 0, 0);
  for (let i = 1; i <= 210; i++) {
    pushAscii(`Section ${i} covers diabetes management`);
    parts.push(0, 0);
  }

  const blocks = extractLegacyDocBlocks(new Uint8Array(parts));
  assert.ok(blocks.some((b) => b.text === 'Diabetes Mellitus'));
  assert.ok(blocks.length >= 210, `Expected >=210 blocks, got ${blocks.length}`);
  assert.equal(collectBlockSearchMatches(blocks, 'diabetes').length, 211);
});
