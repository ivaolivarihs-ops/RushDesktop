import JSZip from 'jszip';
import type {
  CardEntity,
  CardType,
  CardTypeMetadata,
  DeckNoteEntity,
  McqChoice,
  NoteBlock,
  NoteBlockType,
  NoteRichDocument,
  NoteTextAlign,
} from '../types/rush';
import { createUuid, sha256Hex, syncFingerprint } from './sha256';

export function createNoteBlock(partial: Partial<NoteBlock> = {}): NoteBlock {
  return {
    id: partial.id || createUuid(),
    type: partial.type ?? 'PARAGRAPH',
    text: partial.text ?? '',
    headingLevel: Math.min(3, Math.max(1, partial.headingLevel ?? 1)),
    align: partial.align ?? 'LEFT',
    tableRows: partial.tableRows ?? [],
    tableColumnWidthsDp: partial.tableColumnWidthsDp ?? [],
    displayWidthFraction:
      typeof partial.displayWidthFraction === 'number' && Number.isFinite(partial.displayWidthFraction)
        ? Math.min(1, Math.max(0.28, partial.displayWidthFraction))
        : 1.0,
    attachmentFileName: partial.attachmentFileName ?? null,
    attachmentDisplayName: partial.attachmentDisplayName ?? null,
    attachmentMimeType: partial.attachmentMimeType ?? null,
    attachmentSizeBytes: Math.max(0, partial.attachmentSizeBytes ?? 0),
    attachmentSha256: partial.attachmentSha256 ?? null,
    imageWidth: Math.max(0, partial.imageWidth ?? 0),
    imageHeight: Math.max(0, partial.imageHeight ?? 0),
  };
}

export function emptyNoteDocument(): NoteRichDocument {
  return {
    version: 1,
    blocks: [createNoteBlock({ type: 'PARAGRAPH', text: '' })],
  };
}

export function sanitizeNoteDocument(doc: NoteRichDocument): NoteRichDocument {
  if (!doc || !Array.isArray(doc.blocks) || doc.blocks.length === 0) {
    return emptyNoteDocument();
  }
  const seen = new Set<string>();
  const sanitized: NoteBlock[] = doc.blocks.map((raw) => {
    const trimmed = (raw.id ?? '').trim();
    let id = trimmed;
    if (!id || seen.has(id)) {
      id = createUuid();
      while (seen.has(id)) id = createUuid();
    }
    seen.add(id);

    let tableRows = Array.isArray(raw.tableRows) ? raw.tableRows : [];
    if (raw.type === 'TABLE') {
      if (tableRows.length === 0) {
        tableRows = [
          ['Column 1', 'Column 2'],
          ['', ''],
        ];
      } else {
        const colCount = Math.max(1, ...tableRows.map((r) => (Array.isArray(r) ? r.length : 0)));
        tableRows = tableRows.map((row) => {
          const safe = Array.isArray(row) ? row.map((c) => String(c ?? '')) : [];
          if (safe.length < colCount) {
            return [...safe, ...Array(colCount - safe.length).fill('')];
          }
          return safe.slice(0, colCount);
        });
      }
    }

    const colWidths = Array.isArray(raw.tableColumnWidthsDp)
      ? raw.tableColumnWidthsDp.map((w) =>
          typeof w === 'number' && Number.isFinite(w) && w > 0 ? Math.min(360, Math.max(68, w)) : 132,
        )
      : [];

    const align: NoteTextAlign =
      raw.align === 'CENTER' || raw.align === 'RIGHT' ? raw.align : 'LEFT';

    const type: NoteBlockType = [
      'HEADING',
      'PARAGRAPH',
      'BULLET_LIST',
      'NUMBERED_LIST',
      'BLOCKQUOTE',
      'CODE_BLOCK',
      'DIVIDER',
      'TABLE',
      'IMAGE',
      'DOCUMENT',
    ].includes(raw.type)
      ? raw.type
      : 'PARAGRAPH';

    return createNoteBlock({
      ...raw,
      id,
      type,
      align,
      tableRows,
      tableColumnWidthsDp: colWidths,
    });
  });

  return {
    version: Math.max(1, doc.version || 1),
    blocks: sanitized,
  };
}

export function decodeNoteDocument(rawJson: string | null | undefined): NoteRichDocument {
  if (!rawJson || !rawJson.trim()) return emptyNoteDocument();
  try {
    const parsed = JSON.parse(rawJson) as NoteRichDocument;
    if (parsed && Array.isArray(parsed.blocks)) {
      return sanitizeNoteDocument(parsed);
    }
  } catch {
    // Fall through to plain text wrapper
  }
  return {
    version: 1,
    blocks: [createNoteBlock({ type: 'PARAGRAPH', text: rawJson })],
  };
}

export function encodeNoteDocument(doc: NoteRichDocument): string {
  return JSON.stringify(sanitizeNoteDocument(doc));
}

export function flattenNoteBlocks(doc: NoteRichDocument, maxDepth = 4): NoteBlock[] {
  const out: NoteBlock[] = [];
  const walk = (current: NoteRichDocument, depth: number) => {
    for (const block of current.blocks) {
      out.push(block);
      const trimmed = block.text.trim();
      if (
        depth < maxDepth &&
        block.type === 'DOCUMENT' &&
        trimmed.startsWith('{') &&
        trimmed.includes('"blocks"')
      ) {
        try {
          const nested = JSON.parse(trimmed) as NoteRichDocument;
          if (nested && Array.isArray(nested.blocks)) {
            walk(sanitizeNoteDocument(nested), depth + 1);
          }
        } catch {
          // Ignore invalid nested JSON
        }
      }
    }
  };
  walk(doc, 0);
  return out;
}

export function extractAttachmentFileNames(doc: NoteRichDocument): string[] {
  const names = new Set<string>();
  for (const block of flattenNoteBlocks(doc)) {
    const name = block.attachmentFileName?.trim();
    if (name) names.add(name);
  }
  return Array.from(names);
}

export function buildPlainTextPreview(doc: NoteRichDocument, maxLength = 320): string {
  const parts: string[] = [];
  for (const block of flattenNoteBlocks(doc)) {
    if (block.type === 'TABLE') {
      for (const row of block.tableRows) {
        const line = row.map((c) => c.trim()).join(' | ').trim();
        if (line) parts.push(line);
      }
    } else if (block.type === 'IMAGE') {
      const cap = block.text.trim() || block.attachmentDisplayName || '';
      if (cap) parts.push(cap);
    } else if (block.type === 'DIVIDER') {
      continue;
    } else if (block.type === 'DOCUMENT') {
      const name = block.attachmentDisplayName?.trim() || '';
      if (name) parts.push(name);
      const embedded = block.text.trim().startsWith('{') && block.text.includes('"blocks"');
      if (block.text.trim() && !embedded) parts.push(block.text.trim());
    } else if (block.text.trim()) {
      parts.push(block.text.trim());
    }
  }
  const cleaned = parts
    .join('\n')
    .replace(/\*\*\*(.+?)\*\*\*/g, '$1')
    .replace(/\*\*(.+?)\*\*/g, '$1')
    .replace(/__(.+?)__/g, '$1')
    .replace(/`([^`\n]+)`/g, '$1')
    .replace(/(?<!\*)\*([^\s*](?:[^*\n]*?[^\s*])?)\*(?!\*)/g, '$1')
    .trim();
  return cleaned.length <= maxLength ? cleaned : `${cleaned.slice(0, maxLength).trimEnd()}...`;
}

export function canonicalNoteHashInput(title: string, doc: NoteRichDocument): string {
  const safe = sanitizeNoteDocument(doc);
  let out = `${title.trim().toLowerCase()}\u001e`;
  for (const b of safe.blocks) {
    out += `${b.type}|${b.headingLevel}|${b.align}|${b.text.trim()}|`;
    for (const r of b.tableRows) {
      out += `${r.map((c) => c.trim()).join('\u001f')};`;
    }
    out += `|${b.attachmentSha256 || b.attachmentFileName || ''}|${b.attachmentDisplayName || ''}\n`;
  }
  return out;
}

export async function computeNoteContentHash(title: string, doc: NoteRichDocument): Promise<string> {
  return sha256Hex(canonicalNoteHashInput(title, doc));
}

export function computeNoteContentHashSync(title: string, doc: NoteRichDocument): string {
  return syncFingerprint(canonicalNoteHashInput(title, doc));
}

/**
 * Returns the primary DOCUMENT block if a DeckNote represents an uploaded PDF/DOC/DOCX file
 * that should open directly inside the in-app RUSH Document Viewer on a single tap.
 */
export function getDirectDocumentBlock(note: DeckNoteEntity): NoteBlock | null {
  const doc = decodeNoteDocument(note.contentJson);
  const firstDoc = doc.blocks.find((b) => b.type === 'DOCUMENT' && !!b.attachmentFileName);
  if (!firstDoc) return null;
  const nonDocSubstantialBlocks = doc.blocks.filter(
    (b) => b.id !== firstDoc.id && b.type !== 'DOCUMENT',
  );
  // Treat as direct-opening uploaded document when the note is primarily a document upload
  // (no separate hand-authored note blocks beyond the uploaded document itself).
  const isDocFile = isSupportedDocumentFile(
    firstDoc.attachmentDisplayName || firstDoc.attachmentFileName || '',
    firstDoc.attachmentMimeType || '',
  );
  if (!isDocFile) return null;
  if (nonDocSubstantialBlocks.length === 0) return firstDoc;
  // Also allow direct open if the note only contains empty paragraph placeholders
  const hasRealText = nonDocSubstantialBlocks.some((b) => b.text.trim().length > 0 || b.type === 'TABLE' || b.type === 'IMAGE');
  return hasRealText ? null : firstDoc;
}

export function isSupportedDocumentFile(fileName: string, mimeType = ''): boolean {
  const lower = fileName.toLowerCase();
  const mime = mimeType.toLowerCase();
  return (
    lower.endsWith('.pdf') ||
    lower.endsWith('.doc') ||
    lower.endsWith('.docx') ||
    mime.includes('pdf') ||
    mime.includes('msword') ||
    mime.includes('wordprocessingml')
  );
}

export function getDocumentKind(fileName: string, mimeType = ''): 'PDF' | 'DOCX' | 'DOC' | 'FILE' {
  const lower = fileName.toLowerCase();
  const mime = mimeType.toLowerCase();
  if (lower.endsWith('.pdf') || mime.includes('pdf')) return 'PDF';
  if (lower.endsWith('.docx') || mime.includes('wordprocessingml')) return 'DOCX';
  if (lower.endsWith('.doc') || mime.includes('msword')) return 'DOC';
  return 'FILE';
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

/**
 * Lightweight browser & Node DOCX parser using JSZip + XML token extraction.
 * Preserves headings, paragraphs, bold/italic markers, bullet lists, and tables
 * without loading heavy third-party DOM/Word libraries (4GB RAM safe).
 */
export async function parseDocxArrayBufferToBlocks(buffer: ArrayBuffer | Uint8Array): Promise<NoteBlock[]> {
  const zip = await JSZip.loadAsync(buffer);
  const xmlEntry = zip.file('word/document.xml');
  if (!xmlEntry) {
    throw new Error('Invalid DOCX archive: missing word/document.xml');
  }
  const xml = await xmlEntry.async('text');
  return parseWordDocumentXml(xml);
}

export function parseWordDocumentXml(xml: string): NoteBlock[] {
  const blocks: NoteBlock[] = [];
  // Extract top-level tables and paragraphs in document order
  const bodyMatch = xml.match(/<w:body[^>]*>([\s\S]*?)<\/w:body>/i);
  const body = bodyMatch ? bodyMatch[1] : xml;

  const decodeEntities = (s: string) =>
    s
      .replace(/&amp;/g, '&')
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'");

  const extractParagraphText = (pXml: string): string => {
    const runs = pXml.match(/<w:r[\s>][\s\S]*?<\/w:r>/g) ?? [];
    if (runs.length === 0) {
      const texts = pXml.match(/<w:t[^>]*>([\s\S]*?)<\/w:t>/g) ?? [];
      return texts.map((t) => decodeEntities(t.replace(/<[^>]+>/g, ''))).join('');
    }
    return runs
      .map((run) => {
        const isBold = /<w:b(?:\s+w:val="(?:true|1)")?\s*\/>/i.test(run);
        const isItalic = /<w:i(?:\s+w:val="(?:true|1)")?\s*\/>/i.test(run);
        const isUnderline = /<w:u\s+w:val="(?!none)[^"]+"/i.test(run);
        const tMatches = run.match(/<w:t[^>]*>([\s\S]*?)<\/w:t>/g) ?? [];
        const raw = tMatches.map((t) => decodeEntities(t.replace(/<[^>]+>/g, ''))).join('');
        if (!raw) return '';
        let styled = raw;
        if (raw.trim()) {
          if (isBold && isItalic) styled = `***${raw.trim()}***`;
          else if (isBold) styled = `**${raw.trim()}**`;
          else if (isItalic) styled = `*${raw.trim()}*`;
          if (isUnderline) styled = `__${styled}__`;
          const lead = raw.match(/^\s*/)?.[0] ?? '';
          const trail = raw.match(/\s*$/)?.[0] ?? '';
          styled = `${lead}${styled}${trail}`;
        }
        return styled;
      })
      .join('');
  };

  const tokenRegex = /<w:tbl[\s>][\s\S]*?<\/w:tbl>|<w:p[\s>][\s\S]*?<\/w:p>/g;
  let match: RegExpExecArray | null;
  while ((match = tokenRegex.exec(body)) !== null) {
    const chunk = match[0];
    if (chunk.startsWith('<w:tbl')) {
      const rows = chunk.match(/<w:tr[\s>][\s\S]*?<\/w:tr>/g) ?? [];
      const tableRows: string[][] = [];
      for (const row of rows) {
        const cells = row.match(/<w:tc[\s>][\s\S]*?<\/w:tc>/g) ?? [];
        const parsedCells = cells.map((cell) => {
          const ps = cell.match(/<w:p[\s>][\s\S]*?<\/w:p>/g) ?? [];
          return ps
            .map((p) => extractParagraphText(p).replace(/\*\*|__|[*]/g, '').trim())
            .filter(Boolean)
            .join(' ');
        });
        if (parsedCells.length > 0) tableRows.push(parsedCells);
      }
      if (tableRows.length > 0) {
        blocks.push(createNoteBlock({ type: 'TABLE', tableRows }));
      }
    } else {
      const text = extractParagraphText(chunk).trim();
      if (!text) continue;
      const headingMatch = chunk.match(/<w:pStyle\s+w:val="Heading([1-3])"/i);
      const isTitle = /<w:pStyle\s+w:val="Title"/i.test(chunk);
      const isList = /<w:numPr[\s>]/i.test(chunk);
      const alignMatch = chunk.match(/<w:jc\s+w:val="(center|right)"/i);
      const align: NoteTextAlign =
        alignMatch?.[1]?.toLowerCase() === 'center'
          ? 'CENTER'
          : alignMatch?.[1]?.toLowerCase() === 'right'
            ? 'RIGHT'
            : 'LEFT';

      if (isTitle) {
        blocks.push(createNoteBlock({ type: 'HEADING', headingLevel: 1, text, align }));
      } else if (headingMatch) {
        blocks.push(
          createNoteBlock({
            type: 'HEADING',
            headingLevel: parseInt(headingMatch[1], 10),
            text,
            align,
          }),
        );
      } else if (isList) {
        blocks.push(createNoteBlock({ type: 'BULLET_LIST', text, align }));
      } else {
        blocks.push(createNoteBlock({ type: 'PARAGRAPH', text, align }));
      }
    }
  }
  return blocks;
}

/**
 * Extracts readable ASCII and UTF-16LE text runs from legacy binary `.doc` files without loading Office runtimes.
 */
export function extractLegacyDocBlocks(bytes: Uint8Array): NoteBlock[] {
  const maxScan = Math.min(bytes.length, 4_000_000);
  const candidates: string[] = [];

  const isValidRun = (line: string) => {
    if (line.length < 4) return false;
    const letters = (line.match(/[A-Za-z0-9]/g) ?? []).length;
    if (letters < 3) return false;
    return letters / line.length >= 0.60 && !/^[A-Z0-9_]{20,}$/.test(line);
  };

  // 1. ASCII printable runs
  let asciiBuf = '';
  for (let i = 0; i < maxScan; i++) {
    const b = bytes[i];
    if (b === 10 || b === 13 || b === 9 || (b >= 32 && b <= 126)) {
      asciiBuf += String.fromCharCode(b);
    } else if (asciiBuf) {
      for (const part of asciiBuf.split(/\r?\n+/)) {
        const cleaned = part.replace(/\s+/g, ' ').trim();
        if (isValidRun(cleaned)) candidates.push(cleaned);
      }
      asciiBuf = '';
    }
  }
  if (asciiBuf) {
    for (const part of asciiBuf.split(/\r?\n+/)) {
      const cleaned = part.replace(/\s+/g, ' ').trim();
      if (isValidRun(cleaned)) candidates.push(cleaned);
    }
  }

  // 2. UTF-16LE printable ASCII runs (used by Word 97-2003 binary .doc files)
  let utf16Buf = '';
  let idx = 0;
  while (idx + 1 < maxScan) {
    const lo = bytes[idx];
    const hi = bytes[idx + 1];
    if (hi === 0 && (lo === 10 || lo === 13 || lo === 9 || (lo >= 32 && lo <= 126))) {
      utf16Buf += String.fromCharCode(lo);
      idx += 2;
    } else {
      if (utf16Buf) {
        for (const part of utf16Buf.split(/\r?\n+/)) {
          const cleaned = part.replace(/\s+/g, ' ').trim();
          if (cleaned.length >= 4 && isValidRun(cleaned)) candidates.push(cleaned);
        }
        utf16Buf = '';
      }
      idx += hi === 0 ? 2 : 1;
    }
  }
  if (utf16Buf) {
    for (const part of utf16Buf.split(/\r?\n+/)) {
      const cleaned = part.replace(/\s+/g, ' ').trim();
      if (cleaned.length >= 4 && isValidRun(cleaned)) candidates.push(cleaned);
    }
  }

  const noiseRe =
    /^(Root Entry|WordDocument|SummaryInformation|DocumentSummaryInformation|CompObj|ObjInfo|Microsoft|Times New Roman|Normal\.dot)/i;
  const filtered: string[] = [];
  for (const line of candidates) {
    if (noiseRe.test(line)) continue;
    if (/microsoft/i.test(line) && /word/i.test(line)) continue;
    if (filtered[filtered.length - 1] === line) continue;
    filtered.push(line);
    if (filtered.length >= 2_000) break;
  }
  if (filtered.length === 0) return [];
  return filtered.map((line, i) =>
    createNoteBlock({
      type: i === 0 && line.length < 80 ? 'HEADING' : 'PARAGRAPH',
      headingLevel: 2,
      text: line,
    }),
  );
}

function unescapePdfLiteral(s: string): string {
  return s
    .replace(/\\n/g, '\n')
    .replace(/\\r/g, '\r')
    .replace(/\\t/g, '\t')
    .replace(/\\b/g, '\b')
    .replace(/\\f/g, '\f')
    .replace(/\\\(/g, '(')
    .replace(/\\\)/g, ')')
    .replace(/\\\\/g, '\\')
    .replace(/\\\r?\n/g, '')
    .replace(/\\([0-7]{1,3})/g, (_, oct: string) => String.fromCharCode(parseInt(oct, 8)));
}

function decodePdfHexString(hexRaw: string): string {
  const clean = hexRaw.replace(/\s+/g, '');
  if (!clean) return '';
  const padded = clean.length % 2 === 1 ? `${clean}0` : clean;
  const out = new Uint8Array(padded.length / 2);
  for (let i = 0; i < out.length; i++) {
    const val = parseInt(padded.slice(i * 2, i * 2 + 2), 16);
    if (!Number.isFinite(val)) return '';
    out[i] = val;
  }
  if (out.length >= 2 && out[0] === 0xfe && out[1] === 0xff) {
    let text = '';
    for (let i = 2; i + 1 < out.length; i += 2) {
      text += String.fromCharCode((out[i] << 8) | out[i + 1]);
    }
    return text;
  }
  return new TextDecoder('latin1').decode(out);
}

function extractPdfLinesFromStreamText(raw: string, out: string[], maxLines: number): void {
  const blockRegex = /\(((?:\\.|[^\\()])+)\)\s*Tj|<([0-9A-Fa-f\s]+)>\s*Tj|\[((?:[^\]]*?))\]\s*TJ/g;
  const itemRegex = /\(((?:\\.|[^\\()])*)\)|<([0-9A-Fa-f\s]*)>|(-?\d+(?:\.\d+)?)/g;
  let match: RegExpExecArray | null;
  while ((match = blockRegex.exec(raw)) !== null) {
    if (out.length >= maxLines) return;
    let text = '';
    if (match[1] !== undefined) {
      text = unescapePdfLiteral(match[1]);
    } else if (match[2] !== undefined) {
      text = decodePdfHexString(match[2]);
    } else if (match[3] !== undefined) {
      const parts: string[] = [];
      itemRegex.lastIndex = 0;
      let im: RegExpExecArray | null;
      while ((im = itemRegex.exec(match[3])) !== null) {
        if (im[1] !== undefined) {
          parts.push(unescapePdfLiteral(im[1]));
        } else if (im[2] !== undefined) {
          parts.push(decodePdfHexString(im[2]));
        } else if (im[3] !== undefined) {
          const adjust = Number(im[3]);
          const prev = parts[parts.length - 1] ?? '';
          if (Number.isFinite(adjust) && adjust <= -120 && prev && !/\s$/.test(prev)) {
            parts.push(' ');
          }
        }
      }
      text = parts.join('');
    }
    const cleaned = text.replace(/\s+/g, ' ').trim();
    if (cleaned.length >= 2) {
      out.push(cleaned);
    }
  }
}

function linesToPdfBlocks(lines: string[], maxBlocks = 5_000): NoteBlock[] {
  const filtered: string[] = [];
  for (const line of lines) {
    if (line.length < 2) continue;
    // Skip pure binary-looking noise
    const readable = (line.match(/[\x20-\x7E]/g) ?? []).length;
    if (readable / line.length < 0.70) continue;
    if (filtered[filtered.length - 1] === line) continue;
    filtered.push(line);
    if (filtered.length >= maxBlocks) break;
  }
  return filtered.map((line, idx) =>
    createNoteBlock({
      type: idx === 0 && line.length < 90 ? 'HEADING' : 'PARAGRAPH',
      headingLevel: idx === 0 ? 1 : 2,
      text: line,
    }),
  );
}

/**
 * Synchronously extracts readable text runs from uncompressed PDF content streams.
 * Preserves kerning word boundaries (`<= -120` in `TJ` arrays) and hex/UTF-16BE strings.
 */
export function extractPdfTextBlocks(bytes: Uint8Array): NoteBlock[] {
  const decoder = new TextDecoder('latin1');
  const raw = decoder.decode(bytes.subarray(0, Math.min(bytes.length, 4_000_000)));
  const lines: string[] = [];
  extractPdfLinesFromStreamText(raw, lines, 5_000);
  return linesToPdfBlocks(lines);
}

async function inflatePdfStream(
  slice: Uint8Array,
  format: 'deflate' | 'deflate-raw',
  maxOutputBytes = 2_000_000,
): Promise<Uint8Array | null> {
  if (typeof DecompressionStream === 'undefined') return null;
  try {
    const ds = new DecompressionStream(format);
    const writer = ds.writable.getWriter();
    writer.write(slice as BufferSource).catch(() => {});
    writer.close().catch(() => {});
    const reader = ds.readable.getReader();
    const chunks: Uint8Array[] = [];
    let total = 0;
    while (total < maxOutputBytes) {
      const { value, done } = await reader.read();
      if (done) break;
      if (value && value.length > 0) {
        const remaining = maxOutputBytes - total;
        const chunk = value.length > remaining ? value.subarray(0, remaining) : value;
        chunks.push(chunk);
        total += chunk.length;
      }
    }
    if (total === 0) return null;
    const out = new Uint8Array(total);
    let offset = 0;
    for (const c of chunks) {
      out.set(c, offset);
      offset += c.length;
    }
    return out;
  } catch {
    return null;
  }
}

/**
 * Extracts text blocks from both uncompressed and `/FlateDecode` zlib-compressed PDF streams
 * using native Web/Node `DecompressionStream` (no heavy third-party PDF runtime required).
 */
export async function extractPdfTextBlocksAsync(bytes: Uint8Array): Promise<NoteBlock[]> {
  const maxBytes = Math.min(bytes.length, 16_000_000);
  const view = bytes.length > maxBytes ? bytes.subarray(0, maxBytes) : bytes;
  const decoder = new TextDecoder('latin1');
  const raw = decoder.decode(view);
  const lines: string[] = [];
  const maxLines = 5_000;

  // 1. Scan uncompressed operators directly
  extractPdfLinesFromStreamText(raw, lines, maxLines);

  // 2. Scan and decompress /FlateDecode streams
  let pos = 0;
  while (pos < raw.length && lines.length < maxLines) {
    const streamKw = raw.indexOf('stream', pos);
    if (streamKw < 0) break;
    const header = raw.slice(Math.max(0, streamKw - 256), streamKw);
    let dataStart = -1;
    if (raw.startsWith('\r\n', streamKw + 6)) dataStart = streamKw + 8;
    else if (raw.startsWith('\n', streamKw + 6) || raw.startsWith('\r', streamKw + 6)) dataStart = streamKw + 7;
    else {
      pos = streamKw + 6;
      continue;
    }
    const endKw = raw.indexOf('endstream', dataStart);
    if (endKw < 0) break;
    pos = endKw + 9;

    if (!/FlateDecode/i.test(header) && !header.includes('/Fl')) continue;
    let dataEnd = endKw;
    while (dataEnd > dataStart && (view[dataEnd - 1] === 10 || view[dataEnd - 1] === 13)) {
      dataEnd--;
    }
    if (dataEnd <= dataStart) continue;
    const slice = view.subarray(dataStart, dataEnd);
    const inflated =
      (await inflatePdfStream(slice, 'deflate')) ??
      (await inflatePdfStream(slice, 'deflate-raw'));
    if (!inflated) continue;
    const streamText = decoder.decode(inflated);
    if (streamText.includes('Tj') || streamText.includes('TJ')) {
      extractPdfLinesFromStreamText(streamText, lines, maxLines);
    }
  }

  return linesToPdfBlocks(lines);
}

/**
 * Parses `{{c1::answer::hint}}` cloze syntax into segments for interactive review.
 */
export interface ClozeSegment {
  text: string;
  isCloze: boolean;
  index?: number;
  hint?: string;
}

export function hasClozeSyntax(text: string): boolean {
  return /\{\{c\d+::[^}]+?\}\}/i.test(text);
}

export function parseClozeSegments(text: string): ClozeSegment[] {
  const regex = /\{\{c(\d+)::([^:}]+?)(?:::([^}]+?))?\}\}/gi;
  const result: ClozeSegment[] = [];
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      result.push({ text: text.slice(lastIndex, match.index), isCloze: false });
    }
    result.push({
      text: match[2],
      isCloze: true,
      index: parseInt(match[1], 10),
      hint: match[3],
    });
    lastIndex = match.index + match[0].length;
  }
  if (lastIndex < text.length) {
    result.push({ text: text.slice(lastIndex), isCloze: false });
  }
  return result;
}

export function parseCardTypeMetadata(rawJson: string | null | undefined): CardTypeMetadata | null {
  if (!rawJson) return null;
  try {
    return JSON.parse(rawJson) as CardTypeMetadata;
  } catch {
    return null;
  }
}

const MCQ_ALLOWED_LABELS = ['A', 'B', 'C', 'D', 'E', 'F', 'G', 'H'] as const;

export function hasConsecutiveMcqLabelsFromA(labels: string[]): boolean {
  const normalized = labels.map((l) => l.trim().toUpperCase());
  if (normalized.length < 3 || normalized.length > MCQ_ALLOWED_LABELS.length) return false;
  for (let i = 0; i < normalized.length; i++) {
    if (normalized[i] !== MCQ_ALLOWED_LABELS[i]) return false;
  }
  return true;
}

export interface ParsedPastedMcq {
  question: string;
  choices: McqChoice[];
  correctLabel: string | null;
  rationale: string;
}

/**
 * Android `CardTypeDetector`-compatible MCQ parser for pasted text.
 * - Requires at least 3 consecutive uppercase option labels starting at A (A–H).
 * - Supports line-based (`A. ...`, `A) ...`) and inline (`A. ... B. ... C. ...`) formats.
 * - Strips optional leading `Question:` / `Q:` prefix.
 * - Extracts optional trailing `Answer:` / `Correct Answer:` and `Rationale:` / `Explanation:` blocks.
 * - Never triggers on numbered lists (`1. 2. 3.`) or ordinary prose.
 */
export function parsePastedMcq(rawText: string): ParsedPastedMcq | null {
  const text = rawText.trim();
  if (!text) return null;

  const lines = text.split(/\r?\n/);
  const optionLineRe = /^\s*([A-H])[.)]\s+(.+?)\s*$/;
  const answerHeaderRe = /^\s*(?:correct\s*answer|answer|correct|key)\s*[:\-–]\s*(.+)$/i;
  const rationaleHeaderRe = /^\s*(?:rationale|explanation|explain|note|notes)\s*[:\-–]\s*(.*)$/i;

  let question = '';
  let choices: McqChoice[] = [];
  let correctLabel: string | null = null;
  let rationale = '';

  // Pass 1: Line-based consecutive A, B, C... options
  const firstOptionLine = lines.findIndex((l) => /^\s*A[.)]\s+.+/.test(l));
  if (firstOptionLine !== -1) {
    const lineChoices: McqChoice[] = [];
    let expectedIdx = 0;
    let lastOptionLine = firstOptionLine;
    let stoppedByMeta = false;

    for (let i = firstOptionLine; i < lines.length; i++) {
      const line = lines[i];
      if (!line.trim()) continue;
      if (answerHeaderRe.test(line) || rationaleHeaderRe.test(line)) {
        lastOptionLine = i - 1;
        stoppedByMeta = true;
        break;
      }
      const m = line.match(optionLineRe);
      if (m) {
        const label = m[1].toUpperCase();
        const optText = m[2].trim();
        if (expectedIdx < MCQ_ALLOWED_LABELS.length && label === MCQ_ALLOWED_LABELS[expectedIdx] && optText.length > 0) {
          lineChoices.push({ label, text: optText });
          expectedIdx++;
          lastOptionLine = i;
        } else if (lineChoices.length >= 3) {
          break;
        } else if (label === 'A' && optText.length > 0) {
          lineChoices.length = 0;
          lineChoices.push({ label: 'A', text: optText });
          expectedIdx = 1;
          lastOptionLine = i;
        } else {
          break;
        }
      } else if (lineChoices.length >= 3) {
        break;
      } else if (lineChoices.length > 0) {
        // Multi-line continuation of the current choice text
        lineChoices[lineChoices.length - 1].text = `${lineChoices[lineChoices.length - 1].text} ${line.trim()}`.trim();
        lastOptionLine = i;
      }
    }

    if (lineChoices.length >= 3 && hasConsecutiveMcqLabelsFromA(lineChoices.map((c) => c.label))) {
      choices = lineChoices;
      question = lines
        .slice(0, firstOptionLine)
        .join('\n')
        .replace(/^\s*(?:question|q)\s*[:\-–]\s*/i, '')
        .trim();

      // Parse trailing answer / rationale lines after the options
      const trailingStart = stoppedByMeta ? lastOptionLine + 1 : lastOptionLine + 1;
      const rationaleLines: string[] = [];
      let inRationale = false;

      for (let i = trailingStart; i < lines.length; i++) {
        const line = lines[i];
        if (!inRationale) {
          const ansMatch = line.match(answerHeaderRe);
          if (ansMatch) {
            const rawAns = ansMatch[1].trim();
            const labelHit = rawAns.match(/^([A-H])(?:\b|[.)\s])/i);
            if (labelHit && choices.some((c) => c.label === labelHit[1].toUpperCase())) {
              correctLabel = labelHit[1].toUpperCase();
            } else {
              const textHit = choices.find(
                (c) => c.text.toLowerCase() === rawAns.toLowerCase() || rawAns.toLowerCase().includes(c.text.toLowerCase()),
              );
              if (textHit) correctLabel = textHit.label;
            }
            continue;
          }
          const ratMatch = line.match(rationaleHeaderRe);
          if (ratMatch) {
            inRationale = true;
            if (ratMatch[1].trim()) rationaleLines.push(ratMatch[1].trim());
            continue;
          }
          if (line.trim()) {
            rationaleLines.push(line.trim());
          }
        } else {
          rationaleLines.push(line.trimEnd());
        }
      }
      rationale = rationaleLines.join('\n').trim();
    }
  }

  // Pass 2: Inline options (`Stem? A. foo B. bar C. baz D. qux`)
  if (choices.length < 3) {
    const inlineRe = /(?:^|[\s\n])([A-H])[.)]\s+/g;
    const matches: { label: string; start: number; textStart: number }[] = [];
    let match: RegExpExecArray | null;
    while ((match = inlineRe.exec(text)) !== null) {
      const labelOffset = match[0].indexOf(match[1]);
      matches.push({
        label: match[1].toUpperCase(),
        start: match.index + labelOffset,
        textStart: match.index + match[0].length,
      });
    }

    if (matches.length >= 3) {
      const inlineChoices: McqChoice[] = [];
      let nextExpected = 0;
      let firstInlineStart = -1;
      for (let i = 0; i < matches.length; i++) {
        const current = matches[i];
        if (nextExpected >= MCQ_ALLOWED_LABELS.length || current.label !== MCQ_ALLOWED_LABELS[nextExpected]) {
          if (inlineChoices.length >= 3) break;
          continue;
        }
        if (firstInlineStart === -1) firstInlineStart = current.start;
        const nextMatch = matches[i + 1];
        let rawSlice = text.slice(current.textStart, nextMatch ? nextMatch.start : text.length);

        // Trim any trailing Answer:/Rationale: attached to the last inline option
        if (!nextMatch || (nextExpected + 1 < MCQ_ALLOWED_LABELS.length && nextMatch.label !== MCQ_ALLOWED_LABELS[nextExpected + 1])) {
          const tailSplit = rawSlice.search(/\n?\s*(?:correct\s*answer|answer|correct|key|rationale|explanation|explain|note|notes)\s*[:\-–]/i);
          if (tailSplit !== -1) {
            const tail = rawSlice.slice(tailSplit);
            rawSlice = rawSlice.slice(0, tailSplit);
            const ansMatch = tail.match(/(?:correct\s*answer|answer|correct|key)\s*[:\-–]\s*([^\n]+)/i);
            if (ansMatch) {
              const labelHit = ansMatch[1].trim().match(/^([A-H])(?:\b|[.)\s])/i);
              if (labelHit) correctLabel = labelHit[1].toUpperCase();
            }
            const ratMatch = tail.match(/(?:rationale|explanation|explain|note|notes)\s*[:\-–]\s*([\s\S]+)$/i);
            if (ratMatch) rationale = ratMatch[1].trim();
          }
        }

        const slice = rawSlice.trim().replace(/[,;\s]+$/, '');
        if (!slice) break;
        inlineChoices.push({ label: current.label, text: slice });
        nextExpected++;
      }

      if (inlineChoices.length >= 3 && hasConsecutiveMcqLabelsFromA(inlineChoices.map((c) => c.label))) {
        choices = inlineChoices;
        question = text
          .slice(0, firstInlineStart)
          .replace(/^\s*(?:question|q)\s*[:\-–]\s*/i, '')
          .trim();
        if (correctLabel && !choices.some((c) => c.label === correctLabel)) {
          correctLabel = null;
        }
      }
    }
  }

  if (choices.length < 3 || !hasConsecutiveMcqLabelsFromA(choices.map((c) => c.label))) {
    return null;
  }

  return {
    question: question || text,
    choices,
    correctLabel,
    rationale,
  };
}

export function detectMcqChoicesFromFront(front: string): { question: string; choices: McqChoice[] } | null {
  const parsed = parsePastedMcq(front);
  if (parsed) {
    return { question: parsed.question, choices: parsed.choices };
  }
  const lines = front.split(/\r?\n/);
  const choiceStart = lines.findIndex((l) => /^\s*A[.)]\s+.+/i.test(l));
  if (choiceStart === -1) return null;
  const choices: McqChoice[] = [];
  for (let i = choiceStart; i < lines.length; i++) {
    const m = lines[i].match(/^\s*([A-H])[.)]\s+(.+)/i);
    if (m) {
      choices.push({ label: m[1].toUpperCase(), text: m[2].trim() });
    }
  }
  if (choices.length < 2) return null;
  const question = lines.slice(0, choiceStart).join('\n').trim();
  return { question: question || front.trim(), choices };
}

export function resolveEffectiveCardType(card: Pick<CardEntity, 'front' | 'cardType' | 'typeMetadataJson'>): CardType {
  const meta = parseCardTypeMetadata(card.typeMetadataJson);
  if (meta?.manualOverride) {
    return card.cardType;
  }
  if (card.cardType === 'MULTIPLE_CHOICE' || (meta?.mcq?.choices && meta.mcq.choices.length >= 2)) {
    return 'MULTIPLE_CHOICE';
  }
  if (card.cardType === 'CLOZE' || hasClozeSyntax(card.front)) {
    return 'CLOZE';
  }
  if (parsePastedMcq(card.front)) {
    return 'MULTIPLE_CHOICE';
  }
  return 'BASIC';
}

export function resolveMcqMetadata(card: CardEntity): {
  question: string;
  choices: McqChoice[];
  correctLabel: string;
  rationale: string;
} | null {
  const effective = resolveEffectiveCardType(card);
  if (effective !== 'MULTIPLE_CHOICE') return null;

  const meta = parseCardTypeMetadata(card.typeMetadataJson);
  if (meta?.mcq && meta.mcq.choices.length >= 2) {
    const rawCorrect =
      meta.mcq.correctLabel ||
      (meta.mcq as { correctAnswer?: string }).correctAnswer ||
      'A';
    const labelHit = String(rawCorrect).trim().match(/^([A-H])(?:\b|[.)\s])/i);
    return {
      question: meta.mcq.question || card.front,
      choices: meta.mcq.choices,
      correctLabel: (labelHit ? labelHit[1] : String(rawCorrect)).toUpperCase(),
      rationale: meta.mcq.rationale || '',
    };
  }

  const parsed = parsePastedMcq(card.front);
  if (parsed) {
    const backLabelMatch = card.back.trim().match(/^([A-H])(?:\b|[.)])/i);
    return {
      question: parsed.question,
      choices: parsed.choices,
      correctLabel: parsed.correctLabel || (backLabelMatch ? backLabelMatch[1].toUpperCase() : 'A'),
      rationale: parsed.rationale || card.back.trim(),
    };
  }

  const detected = detectMcqChoicesFromFront(card.front);
  if (!detected) return null;
  const backLabelMatch = card.back.trim().match(/^([A-H])(?:\b|[.)])/i);
  return {
    question: detected.question,
    choices: detected.choices,
    correctLabel: backLabelMatch ? backLabelMatch[1].toUpperCase() : 'A',
    rationale: card.back.trim(),
  };
}
