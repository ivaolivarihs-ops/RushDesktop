import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  ChevronDown,
  ChevronUp,
  Download,
  ExternalLink,
  FilePenLine,
  FileText,
  Maximize2,
  Minimize2,
  MoreVertical,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import type { DeckNoteEntity, NoteBlock } from '../types/rush';
import {
  collectBlockSearchMatches,
  formatSearchCounter,
  stepMatchIndex,
} from '../utils/documentSearch';
import {
  decodeNoteDocument,
  extractLegacyDocBlocks,
  extractPdfTextBlocksAsync,
  formatBytes,
  getDocumentKind,
  parseDocxArrayBufferToBlocks,
} from '../utils/noteCodec';
import { getAttachmentObjectUrl, readAttachment, triggerFileDownload } from '../utils/storage';
import { DraggableFastScrollbar } from './DraggableFastScrollbar';
import { FormattedInlineText } from './RushSurface';

interface DocumentViewerModalProps {
  note: DeckNoteEntity;
  docBlock: NoteBlock;
  onClose: () => void;
  onRename: (note: DeckNoteEntity) => void;
  onDelete: (note: DeckNoteEntity) => void;
  onOpenInEditor: (note: DeckNoteEntity) => void;
}

/**
 * Direct single-tap in-app reader for PDF, DOC, DOCX, and other uploaded documents inside RUSH.
 * Supports full-screen mode with a persistent compact search bar, Download button, and scroll preservation.
 */
export function DocumentViewerModal({
  note,
  docBlock,
  onClose,
  onRename,
  onDelete,
  onOpenInEditor,
}: DocumentViewerModalProps) {
  const fileName = docBlock.attachmentDisplayName || docBlock.attachmentFileName || note.title;
  const storedName = docBlock.attachmentFileName || '';
  const mimeType = docBlock.attachmentMimeType || '';
  const kind = getDocumentKind(fileName, mimeType);

  const [blobUrl, setBlobUrl] = useState<string | null>(null);
  const [parsedBlocks, setParsedBlocks] = useState<NoteBlock[] | null>(null);
  const [isExtractingPdf, setIsExtractingPdf] = useState(false);
  const [preferNativePdf, setPreferNativePdf] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [currentMatch, setCurrentMatch] = useState(0);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const blockElsRef = useRef<Map<string, HTMLElement>>(new Map());

  const supportsNativePdf =
    typeof navigator !== 'undefined' && navigator.pdfViewerEnabled === true;

  useEffect(() => {
    let active = true;
    setLoadError(null);
    setBlobUrl(null);
    setParsedBlocks(null);
    setIsExtractingPdf(false);
    setPreferNativePdf(true);

    async function load() {
      if (!storedName) {
        if (active) setLoadError('This document attachment reference is missing.');
        return;
      }

      if (kind === 'PDF') {
        const record = await readAttachment(storedName);
        if (!active) return;
        if (!record) {
          setLoadError('The original PDF file could not be found in offline storage.');
          return;
        }
        const url = await getAttachmentObjectUrl(storedName);
        if (!active) return;
        if (url) setBlobUrl(url);

        // Always extract PDF text (including FlateDecode streams) so in-app search works reliably
        // even on browsers with native PDF iframe plugins.
        setIsExtractingPdf(true);
        try {
          const blocks = await extractPdfTextBlocksAsync(record.bytes);
          if (active) setParsedBlocks(blocks);
        } catch {
          if (active) setParsedBlocks([]);
        } finally {
          if (active) setIsExtractingPdf(false);
        }
        return;
      }

      // Check if structured content was already extracted in sidecar blocks
      const doc = decodeNoteDocument(note.contentJson);
      const extraBlocks = doc.blocks.filter((b) => b.id !== docBlock.id && b.type !== 'DOCUMENT');
      if (extraBlocks.length > 0 && extraBlocks.some((b) => b.text.trim() || b.type === 'TABLE')) {
        if (active) setParsedBlocks(extraBlocks);
        return;
      }

      const record = await readAttachment(storedName);
      if (!active) return;
      if (!record) {
        setLoadError('The original document file could not be found in offline storage.');
        return;
      }

      try {
        if (kind === 'DOCX') {
          const blocks = await parseDocxArrayBufferToBlocks(record.bytes);
          if (active) setParsedBlocks(blocks);
        } else {
          const blocks = extractLegacyDocBlocks(record.bytes);
          if (active) setParsedBlocks(blocks);
        }
      } catch (err) {
        if (active) {
          setLoadError(
            err instanceof Error
              ? err.message
              : 'Unable to parse this document for in-app viewing. You can still download the original file.',
          );
        }
      }
    }

    load();
    return () => {
      active = false;
    };
  }, [storedName, kind, note.contentJson, docBlock.id]);

  const exitFullscreen = () => {
    setIsFullscreen(false);
    if (searchQuery.trim()) {
      setSearchOpen(true);
    }
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        if (menuOpen) setMenuOpen(false);
        else if (isFullscreen) exitFullscreen();
        else onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose, menuOpen, isFullscreen, searchQuery]);

  const handleDownload = async () => {
    if (!storedName) return;
    const record = await readAttachment(storedName);
    if (!record) {
      setLoadError('Original file is unavailable to download.');
      return;
    }
    triggerFileDownload(record.bytes, fileName, record.mimeType || mimeType || 'application/octet-stream');
  };

  const trimmedQuery = searchQuery.trim();
  const searchMatches = useMemo(
    () => (parsedBlocks ? collectBlockSearchMatches(parsedBlocks, trimmedQuery) : []),
    [parsedBlocks, trimmedQuery],
  );
  const totalMatches = searchMatches.length;
  const activeHit = totalMatches > 0 ? searchMatches[Math.min(currentMatch, totalMatches - 1)] : null;

  useEffect(() => {
    setCurrentMatch(0);
  }, [trimmedQuery, parsedBlocks]);

  useEffect(() => {
    if (!activeHit) return;
    const el = blockElsRef.current.get(activeHit.blockId);
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }, [activeHit?.globalIndex, activeHit?.blockId]);

  // Switch PDFs with native plugin to searchable reader text view whenever the user actively searches
  const showNativePdfFrame =
    kind === 'PDF' && supportsNativePdf && preferNativePdf && !trimmedQuery;

  const canSearchDocument = true;

  const renderSearchBar = (compact = false) => (
    <div
      className={
        compact
          ? 'flex items-center gap-1.5 flex-1 min-w-0 px-2.5 py-1 rounded-xl border'
          : 'flex items-center gap-1.5 px-4 py-2 border-b shrink-0'
      }
      style={{
        backgroundColor: compact ? 'var(--rush-surface-2)' : 'var(--rush-surface)',
        borderColor: 'var(--rush-border)',
      }}
      data-testid="doc-search-bar"
    >
      <Search className="w-4 h-4 shrink-0" style={{ color: 'var(--rush-on-muted)' }} />
      <input
        type="text"
        value={searchQuery}
        onChange={(e) => {
          setSearchQuery(e.target.value);
          setCurrentMatch(0);
          if (e.target.value.trim() && kind === 'PDF') {
            setPreferNativePdf(false);
          }
        }}
        placeholder={compact ? 'Search document...' : 'Find text in document...'}
        aria-label="Find text in document"
        autoFocus={!compact}
        className="flex-1 min-w-0 bg-transparent text-sm outline-none"
        style={{ color: 'var(--rush-on-surface)' }}
      />
      {trimmedQuery && (
        <span
          data-testid="doc-search-counter"
          className="text-xs font-medium tabular-nums whitespace-nowrap px-1"
          style={{
            color:
              kind === 'PDF' && isExtractingPdf
                ? 'var(--rush-on-muted)'
                : totalMatches === 0
                  ? '#dc2626'
                  : 'var(--rush-on-muted)',
          }}
        >
          {kind === 'PDF' && isExtractingPdf ? '...' : formatSearchCounter(currentMatch, totalMatches)}
        </span>
      )}
      <button
        type="button"
        onClick={() => setCurrentMatch((prev) => stepMatchIndex(prev, totalMatches, -1))}
        disabled={totalMatches <= 1}
        aria-label="Previous search match"
        data-testid="doc-search-prev"
        className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center transition-opacity hover:opacity-80 disabled:opacity-30"
      >
        <ChevronUp className="w-4 h-4" />
      </button>
      <button
        type="button"
        onClick={() => setCurrentMatch((prev) => stepMatchIndex(prev, totalMatches, 1))}
        disabled={totalMatches <= 1}
        aria-label="Next search match"
        data-testid="doc-search-next"
        className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center transition-opacity hover:opacity-80 disabled:opacity-30"
      >
        <ChevronDown className="w-4 h-4" />
      </button>
      {(searchQuery || !compact) && (
        <button
          type="button"
          onClick={() => {
            setSearchQuery('');
            setCurrentMatch(0);
            if (!compact) setSearchOpen(false);
            if (kind === 'PDF' && supportsNativePdf) setPreferNativePdf(true);
          }}
          aria-label={compact ? 'Clear search' : 'Close search'}
          className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center hover:opacity-75"
        >
          <X className="w-4 h-4" />
        </button>
      )}
    </div>
  );

  return (
    <div
      className="fixed inset-0 z-50 flex flex-col rush-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={`Viewing ${fileName}`}
      data-testid="direct-document-viewer"
    >
      {/* Compact non-overlapping fullscreen header: keeps Search bar always visible + Download + Exit Fullscreen */}
      {isFullscreen ? (
        <header
          className="flex items-center gap-1.5 sm:gap-2 px-2.5 sm:px-3 py-1.5 border-b shrink-0"
          style={{
            backgroundColor: 'var(--rush-sidebar)',
            borderColor: 'var(--rush-border)',
          }}
          data-testid="doc-fullscreen-toolbar"
        >
          {renderSearchBar(true)}
          <button
            type="button"
            onClick={handleDownload}
            aria-label={`Download ${fileName}`}
            title="Download original"
            className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center shrink-0 transition-opacity hover:opacity-85"
            style={{
              backgroundColor: 'var(--rush-surface-2)',
              color: 'var(--rush-on-surface)',
            }}
          >
            <Download className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={exitFullscreen}
            aria-label="Exit full screen"
            title="Exit full screen"
            data-testid="doc-exit-fullscreen-btn"
            className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center shrink-0 transition-opacity hover:opacity-85"
            style={{
              backgroundColor: 'var(--rush-primary-container)',
              color: 'var(--rush-on-primary-container)',
            }}
          >
            <Minimize2 className="w-4 h-4" />
          </button>
        </header>
      ) : (
        <>
          <header
            className="flex items-center gap-2 sm:gap-3 px-3 sm:px-4 py-2.5 border-b shrink-0"
            style={{
              backgroundColor: 'var(--rush-sidebar)',
              borderColor: 'var(--rush-border)',
            }}
          >
            <button
              type="button"
              onClick={onClose}
              aria-label="Back to Deck Notes"
              className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center transition-colors hover:opacity-80 focus-visible:outline-none focus-visible:ring-2"
              style={{ color: 'var(--rush-on-surface)' }}
            >
              <ArrowLeft className="w-5 h-5" />
            </button>

            <div className="min-w-0 flex-1">
              <h1 className="text-base font-semibold truncate" style={{ color: 'var(--rush-on-surface)' }}>
                {note.title || fileName}
              </h1>
              <p
                className="text-xs truncate tabular-nums"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                {kind} · {formatBytes(docBlock.attachmentSizeBytes)} · Direct Reader
              </p>
            </div>

            <div className="flex items-center gap-1 shrink-0">
              {canSearchDocument && (
                <button
                  type="button"
                  onClick={() =>
                    setSearchOpen((v) => {
                      if (v) {
                        setSearchQuery('');
                        setCurrentMatch(0);
                        if (kind === 'PDF' && supportsNativePdf) setPreferNativePdf(true);
                      }
                      return !v;
                    })
                  }
                  aria-label="Search inside document"
                  data-testid="doc-search-toggle"
                  className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center transition-colors hover:opacity-80 focus-visible:outline-none focus-visible:ring-2"
                  style={{
                    color: searchOpen ? 'var(--rush-primary)' : 'var(--rush-on-surface)',
                  }}
                >
                  <Search className="w-5 h-5" />
                </button>
              )}
              <button
                type="button"
                onClick={handleDownload}
                aria-label={`Download ${fileName}`}
                data-testid="doc-download-btn"
                className="flex min-h-[44px] min-w-[44px] items-center justify-center gap-1.5 px-2.5 sm:px-3 rounded-xl text-sm font-medium whitespace-nowrap transition-opacity hover:opacity-85"
                style={{
                  backgroundColor: 'var(--rush-surface-2)',
                  color: 'var(--rush-on-surface)',
                }}
              >
                <Download className="w-4 h-4" />
                <span className="hidden sm:inline">Original</span>
              </button>
              <button
                type="button"
                onClick={() => setIsFullscreen(true)}
                aria-label="Enter full screen"
                title="Full screen"
                data-testid="doc-fullscreen-btn"
                className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center transition-opacity hover:opacity-85"
                style={{
                  backgroundColor: 'var(--rush-surface-2)',
                  color: 'var(--rush-on-surface)',
                }}
              >
                <Maximize2 className="w-4 h-4" />
              </button>

              <div className="relative">
                <button
                  type="button"
                  onClick={() => setMenuOpen((v) => !v)}
                  aria-label="Document actions"
                  className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center transition-colors hover:opacity-80 focus-visible:outline-none focus-visible:ring-2"
                  style={{ color: 'var(--rush-on-surface)' }}
                >
                  <MoreVertical className="w-5 h-5" />
                </button>
                {menuOpen && (
                  <>
                    <div
                      className="fixed inset-0 z-10"
                      onClick={() => setMenuOpen(false)}
                    />
                    <div
                      role="menu"
                      className="absolute right-0 top-12 z-20 w-52 rounded-2xl p-1.5 shadow-xl rush-card"
                    >
                      <button
                        type="button"
                        role="menuitem"
                        onClick={() => {
                          setMenuOpen(false);
                          onOpenInEditor(note);
                        }}
                        className="w-full flex items-center gap-2.5 px-3 py-2.5 rounded-xl text-sm text-left hover:opacity-85"
                        style={{ color: 'var(--rush-on-surface)' }}
                      >
                        <FilePenLine className="w-4 h-4 shrink-0" />
                        <span>Add / Edit Study Notes</span>
                      </button>
                      <button
                        type="button"
                        role="menuitem"
                        onClick={() => {
                          setMenuOpen(false);
                          handleDownload();
                        }}
                        className="w-full flex items-center gap-2.5 px-3 py-2.5 rounded-xl text-sm text-left hover:opacity-85"
                        style={{ color: 'var(--rush-on-surface)' }}
                      >
                        <Download className="w-4 h-4 shrink-0" />
                        <span>Download Original</span>
                      </button>
                      <button
                        type="button"
                        role="menuitem"
                        onClick={() => {
                          setMenuOpen(false);
                          onRename(note);
                        }}
                        className="w-full flex items-center gap-2.5 px-3 py-2.5 rounded-xl text-sm text-left hover:opacity-85"
                        style={{ color: 'var(--rush-on-surface)' }}
                      >
                        <FileText className="w-4 h-4 shrink-0" />
                        <span>Rename</span>
                      </button>
                      <button
                        type="button"
                        role="menuitem"
                        onClick={() => {
                          setMenuOpen(false);
                          onDelete(note);
                        }}
                        className="w-full flex items-center gap-2.5 px-3 py-2.5 rounded-xl text-sm text-left text-red-500 hover:bg-red-500/10"
                      >
                        <Trash2 className="w-4 h-4 shrink-0" />
                        <span>Delete</span>
                      </button>
                    </div>
                  </>
                )}
              </div>
            </div>
          </header>
          {searchOpen && canSearchDocument && renderSearchBar(false)}
        </>
      )}

      {/* Body (keeps scrollRef mounted across fullscreen toggles so scroll position is preserved) */}
      <div className="relative flex-1 min-h-0 overflow-hidden">
        {loadError ? (
          <div className="h-full flex items-center justify-center p-6">
            <div className="max-w-md w-full rounded-2xl p-6 text-center space-y-4 rush-card">
              <FileText className="w-10 h-10 mx-auto" style={{ color: 'var(--rush-primary)' }} />
              <div className="space-y-1">
                <h2 className="text-base font-semibold">Unable to display preview</h2>
                <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
                  {loadError}
                </p>
              </div>
              <button
                type="button"
                onClick={handleDownload}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl text-sm font-medium"
                style={{
                  backgroundColor: 'var(--rush-primary)',
                  color: 'var(--rush-on-primary)',
                }}
              >
                <Download className="w-4 h-4" />
                <span>Download Original File</span>
              </button>
            </div>
          </div>
        ) : showNativePdfFrame ? (
          blobUrl ? (
            <div className="w-full h-full flex flex-col">
              <iframe
                src={blobUrl}
                title={fileName}
                className="w-full flex-1 border-0 bg-white"
              />
              <div
                className="px-4 py-1.5 text-xs flex items-center justify-between border-t shrink-0"
                style={{
                  backgroundColor: 'var(--rush-surface)',
                  borderColor: 'var(--rush-border)',
                  color: 'var(--rush-on-muted)',
                }}
              >
                <span className="truncate">{fileName}</span>
                <a
                  href={blobUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="inline-flex items-center gap-1 font-medium whitespace-nowrap ml-3 hover:underline"
                  style={{ color: 'var(--rush-primary)' }}
                >
                  <ExternalLink className="w-3.5 h-3.5" />
                  <span>Open tab</span>
                </a>
              </div>
            </div>
          ) : (
            <div className="h-full flex items-center justify-center p-6 text-sm" style={{ color: 'var(--rush-on-muted)' }}>
              Loading PDF document...
            </div>
          )
        ) : parsedBlocks === null ? (
          <div className="h-full flex items-center justify-center p-6 text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            Opening {kind} document...
          </div>
        ) : (
          <div className="relative h-full">
            <div
              ref={scrollRef}
              className={`h-full overflow-y-auto rush-custom-scroll ${
                isFullscreen ? 'px-3 sm:px-6 py-4 pr-11' : 'px-4 sm:px-8 py-6 pr-11'
              }`}
            >
              <article className={`${isFullscreen ? 'max-w-5xl' : 'max-w-3xl'} mx-auto rounded-2xl p-5 sm:p-8 space-y-5 rush-card`}>
                {kind === 'PDF' && supportsNativePdf && !preferNativePdf && (
                  <div className="flex items-center justify-between gap-2 pb-2 border-b text-xs" style={{ borderColor: 'var(--rush-border)', color: 'var(--rush-on-muted)' }}>
                    <span>Searchable text view for {fileName}</span>
                    <button
                      type="button"
                      onClick={() => {
                        setPreferNativePdf(true);
                        setSearchQuery('');
                        setCurrentMatch(0);
                      }}
                      className="font-medium hover:underline whitespace-nowrap"
                      style={{ color: 'var(--rush-primary)' }}
                    >
                      Back to PDF layout
                    </button>
                  </div>
                )}
                {parsedBlocks.length === 0 ? (
                  <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
                    No readable text content was extracted from this document. Use Download Original to view the preserved binary file.
                  </p>
                ) : (
                  parsedBlocks.map((block, idx) => {
                    const activeInBlock =
                      activeHit && activeHit.blockId === block.id && !activeHit.cellKey
                        ? activeHit.matchIndexInUnit
                        : undefined;
                    const setBlockRef = (el: HTMLElement | null) => {
                      if (el) blockElsRef.current.set(block.id, el);
                      else blockElsRef.current.delete(block.id);
                    };

                    if (block.type === 'HEADING') {
                      const cls =
                        block.headingLevel === 1
                          ? 'text-2xl font-bold tracking-tight pt-1'
                          : block.headingLevel === 2
                            ? 'text-xl font-semibold pt-2'
                            : 'text-lg font-semibold pt-1';
                      return (
                        <h2 key={block.id} ref={setBlockRef} className={cls} style={{ color: 'var(--rush-on-surface)' }}>
                          <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                        </h2>
                      );
                    }
                    if (block.type === 'BULLET_LIST') {
                      return (
                        <div key={block.id} ref={setBlockRef} className="flex gap-3 text-[15px] leading-relaxed">
                          <span aria-hidden="true" style={{ color: 'var(--rush-primary)' }}>
                            •
                          </span>
                          <p className="flex-1">
                            <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                          </p>
                        </div>
                      );
                    }
                    if (block.type === 'NUMBERED_LIST') {
                      return (
                        <div key={block.id} ref={setBlockRef} className="flex gap-3 text-[15px] leading-relaxed">
                          <span className="tabular-nums font-medium" style={{ color: 'var(--rush-primary)' }}>
                            {idx + 1}.
                          </span>
                          <p className="flex-1">
                            <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                          </p>
                        </div>
                      );
                    }
                    if (block.type === 'TABLE') {
                      return (
                        <div key={block.id} ref={setBlockRef} className="overflow-x-auto rounded-xl border" style={{ borderColor: 'var(--rush-border)' }}>
                          <table className="w-full text-sm border-collapse">
                            <tbody>
                              {block.tableRows.map((row, rIdx) => (
                                <tr
                                  key={rIdx}
                                  className={rIdx === 0 ? 'font-semibold' : ''}
                                  style={{
                                    backgroundColor: rIdx === 0 ? 'var(--rush-surface-2)' : 'transparent',
                                    borderTop: rIdx > 0 ? '1px solid var(--rush-border)' : 'none',
                                  }}
                                >
                                  {row.map((cell, cIdx) => {
                                    const activeInCell =
                                      activeHit &&
                                      activeHit.blockId === block.id &&
                                      activeHit.cellKey === `${rIdx}:${cIdx}`
                                        ? activeHit.matchIndexInUnit
                                        : undefined;
                                    return (
                                      <td
                                        key={cIdx}
                                        className="px-3 py-2 align-top"
                                        style={{ borderLeft: cIdx > 0 ? '1px solid var(--rush-border)' : 'none' }}
                                      >
                                        <FormattedInlineText text={cell} searchQuery={searchQuery} activeMatchIndex={activeInCell} />
                                      </td>
                                    );
                                  })}
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      );
                    }
                    return (
                      <p key={block.id} ref={setBlockRef} className="text-[15px] leading-relaxed">
                        <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                      </p>
                    );
                  })
                )}
              </article>
            </div>
            <DraggableFastScrollbar
              scrollContainerRef={scrollRef}
              activeLabel={kind === 'PDF' ? 'PDF' : undefined}
              contentKey={`${parsedBlocks.length}-${isFullscreen}`}
            />
          </div>
        )}
      </div>
    </div>
  );
}
