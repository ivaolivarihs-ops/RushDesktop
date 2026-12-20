import React from 'react';
import { RUSH_APKG_ICON_URL, RUSH_FILE_ICON_URL, getThemeByKey } from '../data/themes';
import type { RushThemeKey } from '../types/rush';

export function RushBrandIcon({
  themeKey,
  size = 36,
  className = '',
}: {
  themeKey: RushThemeKey;
  size?: number;
  className?: string;
}) {
  const theme = getThemeByKey(themeKey);
  const radius = Math.round(size * 0.22);
  return (
    <img
      src={theme.iconUrl}
      alt={`RUSH ${theme.displayName} icon`}
      width={size}
      height={size}
      referrerPolicy="no-referrer"
      className={`object-contain shrink-0 select-none shadow-sm ${className}`}
      style={{ width: size, height: size, borderRadius: radius }}
    />
  );
}

/**
 * Official Black Glossy `.rush` archive icon vector matching Android `ic_rush_file_icon.xml`
 * with optional `.apkg` legacy asset fallback via `variant="apkg"`.
 */
export function RushExportIconBadge({
  size = 32,
  label = 'RUSH package icon',
  variant = 'rush',
  className = '',
}: {
  size?: number;
  label?: string;
  variant?: 'rush' | 'apkg';
  className?: string;
}) {
  const radius = Math.round(size * 0.22);
  const src = variant === 'apkg' ? RUSH_APKG_ICON_URL : RUSH_FILE_ICON_URL;
  return (
    <img
      src={src}
      alt={label}
      width={size}
      height={size}
      referrerPolicy="no-referrer"
      className={`shrink-0 select-none shadow-sm ${variant === 'apkg' ? 'object-cover ring-1 ring-white/25' : 'object-contain'} ${className}`}
      style={{ width: size, height: size, borderRadius: radius }}
    />
  );
}

/**
 * Safe inline markdown renderer (`**bold**`, `*italic*`, `__underline__`, `` `code` ``)
 * with optional case-insensitive search highlighting. Never uses raw HTML injection.
 */
export function FormattedInlineText({
  text,
  searchQuery = '',
  activeMatchIndex,
}: {
  text: string;
  searchQuery?: string;
  activeMatchIndex?: number;
}) {
  const tokens = parseInlineTokens(text);
  const q = searchQuery.trim().toLowerCase();
  let matchCursor = 0;

  const renderWithHighlight = (chunk: string, keyPrefix: string) => {
    if (!q) return chunk;
    const lower = chunk.toLowerCase();
    const parts: React.ReactNode[] = [];
    let start = 0;
    let idx = lower.indexOf(q, start);
    let n = 0;
    while (idx !== -1) {
      if (idx > start) parts.push(chunk.slice(start, idx));
      const thisGlobalMatch = matchCursor++;
      const isActive = activeMatchIndex !== undefined && thisGlobalMatch === activeMatchIndex;
      parts.push(
        <mark
          key={`${keyPrefix}-m-${n++}`}
          data-active-match={isActive ? 'true' : 'false'}
          className={
            isActive
              ? 'rounded px-0.5 bg-orange-400 text-neutral-950 font-semibold ring-2 ring-orange-600'
              : 'rounded px-0.5 bg-yellow-200/90 text-neutral-900'
          }
        >
          {chunk.slice(idx, idx + q.length)}
        </mark>,
      );
      start = idx + q.length;
      idx = lower.indexOf(q, start);
    }
    if (start < chunk.length) parts.push(chunk.slice(start));
    return parts;
  };

  return (
    <>
      {tokens.map((tok, i) => {
        const key = `t-${i}`;
        const content = renderWithHighlight(tok.text, key);
        if (tok.code) {
          return (
            <code
              key={key}
              className="font-mono text-[0.9em] px-1 py-0.5 rounded"
              style={{ backgroundColor: 'var(--rush-surface-2)' }}
            >
              {content}
            </code>
          );
        }
        if (tok.bold && tok.italic) {
          return (
            <strong key={key} className="font-semibold italic">
              {content}
            </strong>
          );
        }
        if (tok.bold) {
          return (
            <strong key={key} className="font-semibold">
              {content}
            </strong>
          );
        }
        if (tok.italic) {
          return (
            <em key={key} className="italic">
              {content}
            </em>
          );
        }
        if (tok.underline) {
          return (
            <span key={key} className="underline underline-offset-2">
              {content}
            </span>
          );
        }
        return <React.Fragment key={key}>{content}</React.Fragment>;
      })}
    </>
  );
}

interface InlineToken {
  text: string;
  bold?: boolean;
  italic?: boolean;
  underline?: boolean;
  code?: boolean;
}

function parseInlineTokens(source: string): InlineToken[] {
  const result: InlineToken[] = [];
  const regex = /(\*\*\*[^*]+?\*\*\*|\*\*[^*]+?\*\*|__[^_]+?__|`[^`]+?`|\*[^*\s][^*]*?\*)/g;
  let last = 0;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(source)) !== null) {
    if (m.index > last) {
      result.push({ text: source.slice(last, m.index) });
    }
    const raw = m[0];
    if (raw.startsWith('***') && raw.endsWith('***')) {
      result.push({ text: raw.slice(3, -3), bold: true, italic: true });
    } else if (raw.startsWith('**') && raw.endsWith('**')) {
      result.push({ text: raw.slice(2, -2), bold: true });
    } else if (raw.startsWith('__') && raw.endsWith('__')) {
      result.push({ text: raw.slice(2, -2), underline: true });
    } else if (raw.startsWith('`') && raw.endsWith('`')) {
      result.push({ text: raw.slice(1, -1), code: true });
    } else if (raw.startsWith('*') && raw.endsWith('*')) {
      result.push({ text: raw.slice(1, -1), italic: true });
    } else {
      result.push({ text: raw });
    }
    last = m.index + raw.length;
  }
  if (last < source.length) {
    result.push({ text: source.slice(last) });
  }
  return result;
}
