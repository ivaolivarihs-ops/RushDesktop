import type { NoteBlock } from '../types/rush';

export interface SearchMatchHit {
  blockId: string;
  blockIndex: number;
  cellKey?: string;
  matchIndexInUnit: number;
  globalIndex: number;
}

/** Strips lightweight inline markup markers so match offsets align with rendered text. */
export function stripInlineMarkdown(source: string): string {
  return source
    .replace(/\*\*\*([^*]+?)\*\*\*/g, '$1')
    .replace(/\*\*([^*]+?)\*\*/g, '$1')
    .replace(/__([^_]+?)__/g, '$1')
    .replace(/`([^`]+?)`/g, '$1')
    .replace(/\*([^*\s][^*]*?)\*/g, '$1');
}

function countOccurrences(haystack: string, needleLower: string): number {
  if (!needleLower) return 0;
  const lower = haystack.toLowerCase();
  let count = 0;
  let pos = lower.indexOf(needleLower);
  while (pos !== -1) {
    count++;
    pos = lower.indexOf(needleLower, pos + needleLower.length);
  }
  return count;
}

/**
 * Collects ordered, deterministic search matches across all blocks (including tables)
 * so both PDF/DOC/DOCX viewers and Deck Notes can display `X of Y`, jump via Prev/Next,
 * and visually distinguish the single active match from secondary matches.
 */
export function collectBlockSearchMatches(blocks: NoteBlock[], rawQuery: string): SearchMatchHit[] {
  const query = rawQuery.trim().toLowerCase();
  if (!query) return [];

  const hits: SearchMatchHit[] = [];
  blocks.forEach((block, blockIndex) => {
    if (block.type === 'IMAGE' || block.type === 'DOCUMENT' || block.type === 'DIVIDER') {
      return;
    }
    if (block.type === 'TABLE') {
      block.tableRows.forEach((row, rIdx) => {
        row.forEach((cell, cIdx) => {
          const count = countOccurrences(stripInlineMarkdown(cell), query);
          for (let i = 0; i < count; i++) {
            hits.push({
              blockId: block.id,
              blockIndex,
              cellKey: `${rIdx}:${cIdx}`,
              matchIndexInUnit: i,
              globalIndex: hits.length,
            });
          }
        });
      });
      return;
    }
    const count = countOccurrences(stripInlineMarkdown(block.text), query);
    for (let i = 0; i < count; i++) {
      hits.push({
        blockId: block.id,
        blockIndex,
        matchIndexInUnit: i,
        globalIndex: hits.length,
      });
    }
  });
  return hits;
}

export function stepMatchIndex(current: number, total: number, delta: -1 | 1): number {
  if (total <= 1) return 0;
  const safeCurrent = ((current % total) + total) % total;
  return (safeCurrent + delta + total) % total;
}

export function formatSearchCounter(current: number, total: number): string {
  if (total <= 0) return '0 of 0';
  const clamped = Math.min(total - 1, Math.max(0, current));
  return `${clamped + 1} of ${total}`;
}
