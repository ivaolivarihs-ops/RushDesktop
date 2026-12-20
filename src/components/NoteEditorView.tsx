import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AlignCenter,
  AlignLeft,
  AlignRight,
  ArrowDown,
  ArrowLeft,
  ArrowUp,
  Bold,
  Check,
  ChevronDown,
  ChevronUp,
  Code,
  FileText,
  Heading1,
  Heading2,
  Image as ImageIcon,
  Italic,
  List,
  ListOrdered,
  Minus,
  MoreVertical,
  PanelRight,
  Pencil,
  Plus,
  Quote,
  Search,
  Table as TableIcon,
  Trash2,
  Underline,
  X,
} from 'lucide-react';
import type {
  DeckNoteEntity,
  NoteBlock,
  NoteBlockType,
  NoteRichDocument,
  NoteTextAlign,
} from '../types/rush';
import {
  collectBlockSearchMatches,
  formatSearchCounter,
  stepMatchIndex,
} from '../utils/documentSearch';
import {
  createNoteBlock,
  decodeNoteDocument,
  formatBytes,
  getDocumentKind,
  sanitizeNoteDocument,
} from '../utils/noteCodec';
import { sha256Hex } from '../utils/sha256';
import { getAttachmentObjectUrl, saveAttachment } from '../utils/storage';
import { DraggableFastScrollbar } from './DraggableFastScrollbar';
import { FormattedInlineText } from './RushSurface';

interface NoteEditorViewProps {
  note: DeckNoteEntity;
  onBack: () => void;
  onSave: (noteId: string, title: string, doc: NoteRichDocument) => Promise<void>;
  onDelete: (noteId: string) => void;
  onOpenDocument: (note: DeckNoteEntity, block: NoteBlock) => void;
}

function AttachmentImage({ fileName, alt }: { fileName: string; alt: string }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    getAttachmentObjectUrl(fileName).then((u) => {
      if (active) setUrl(u);
    });
    return () => {
      active = false;
    };
  }, [fileName]);

  if (!url) {
    return (
      <div
        className="w-full h-36 rounded-xl flex items-center justify-center text-xs"
        style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-on-muted)' }}
      >
        Loading image...
      </div>
    );
  }
  return (
    <img
      src={url}
      alt={alt}
      referrerPolicy="no-referrer"
      className="max-h-[420px] w-auto max-w-full rounded-xl object-contain"
    />
  );
}

export function NoteEditorView({
  note,
  onBack,
  onSave,
  onDelete,
  onOpenDocument,
}: NoteEditorViewProps) {
  const initialDoc = useMemo(() => decodeNoteDocument(note.contentJson), [note.contentJson]);
  const [isEditing, setIsEditing] = useState(
    () =>
      initialDoc.blocks.length === 1 &&
      initialDoc.blocks[0].type === 'PARAGRAPH' &&
      !initialDoc.blocks[0].text.trim(),
  );
  const [titleDraft, setTitleDraft] = useState(note.title);
  const [docDraft, setDocDraft] = useState<NoteRichDocument>(initialDoc);
  const [activeBlockId, setActiveBlockId] = useState<string | null>(initialDoc.blocks[0]?.id ?? null);
  const [isSaving, setIsSaving] = useState(false);
  const [showOutline, setShowOutline] = useState(false);
  const [showSearch, setShowSearch] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [currentMatch, setCurrentMatch] = useState(0);
  const [menuOpen, setMenuOpen] = useState(false);
  const [activeHeadingId, setActiveHeadingId] = useState<string>('');
  const [activeHeadingLabel, setActiveHeadingLabel] = useState<string>('');
  const [highlightedHeadingId, setHighlightedHeadingId] = useState<string | null>(null);

  const scrollRef = useRef<HTMLDivElement | null>(null);
  const imageInputRef = useRef<HTMLInputElement | null>(null);
  const headingElsRef = useRef<Map<string, HTMLElement>>(new Map());
  const blockElsRef = useRef<Map<string, HTMLElement>>(new Map());
  const highlightTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (highlightTimerRef.current !== null) {
        window.clearTimeout(highlightTimerRef.current);
      }
    };
  }, []);

  useEffect(() => {
    const decoded = decodeNoteDocument(note.contentJson);
    setTitleDraft(note.title);
    setDocDraft(decoded);
    setActiveBlockId(decoded.blocks[0]?.id ?? null);
  }, [note.id]);

  const outlineItems = useMemo(
    () =>
      docDraft.blocks
        .filter((b) => b.type === 'HEADING' && b.text.trim())
        .map((b) => ({
          id: b.id,
          level: b.headingLevel,
          title: b.text.replace(/\*\*|__|[*`]/g, '').trim(),
        })),
    [docDraft.blocks],
  );

  const searchMatches = useMemo(
    () => collectBlockSearchMatches(docDraft.blocks, searchQuery),
    [docDraft.blocks, searchQuery],
  );
  const totalMatches = searchMatches.length;
  const activeHit = totalMatches > 0 ? searchMatches[Math.min(currentMatch, totalMatches - 1)] : null;

  useEffect(() => {
    setCurrentMatch(0);
  }, [searchQuery]);

  useEffect(() => {
    if (!activeHit) return;
    const el = blockElsRef.current.get(activeHit.blockId) ?? headingElsRef.current.get(activeHit.blockId);
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }
  }, [activeHit?.globalIndex, activeHit?.blockId]);

  const handleScrollTrackHeading = useCallback(() => {
    const container = scrollRef.current;
    if (!container || outlineItems.length === 0) return;
    const containerTop = container.getBoundingClientRect().top;
    let current = outlineItems[0];
    for (const item of outlineItems) {
      const el = headingElsRef.current.get(item.id);
      if (!el) continue;
      if (el.getBoundingClientRect().top - containerTop <= 140) {
        current = item;
      } else {
        break;
      }
    }
    setActiveHeadingId(current.id);
    setActiveHeadingLabel(current.title);
  }, [outlineItems]);

  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    handleScrollTrackHeading();
    el.addEventListener('scroll', handleScrollTrackHeading, { passive: true });
    return () => el.removeEventListener('scroll', handleScrollTrackHeading);
  }, [handleScrollTrackHeading]);

  const handleSave = async () => {
    setIsSaving(true);
    const cleaned = sanitizeNoteDocument(docDraft);
    const safeTitle = titleDraft.trim() || 'Untitled Note';
    await onSave(note.id, safeTitle, cleaned);
    setDocDraft(cleaned);
    setTitleDraft(safeTitle);
    setIsSaving(false);
    setIsEditing(false);
  };

  const updateBlock = (id: string, patch: Partial<NoteBlock>) => {
    setDocDraft((prev) => ({
      ...prev,
      blocks: prev.blocks.map((b) => (b.id === id ? { ...b, ...patch } : b)),
    }));
  };

  const insertBlockAfterActive = (newBlock: NoteBlock) => {
    setDocDraft((prev) => {
      const idx = prev.blocks.findIndex((b) => b.id === activeBlockId);
      const next = [...prev.blocks];
      if (idx >= 0) next.splice(idx + 1, 0, newBlock);
      else next.push(newBlock);
      return { ...prev, blocks: next };
    });
    setActiveBlockId(newBlock.id);
  };

  const removeBlock = (id: string) => {
    setDocDraft((prev) => {
      const remaining = prev.blocks.filter((b) => b.id !== id);
      return {
        ...prev,
        blocks: remaining.length > 0 ? remaining : [createNoteBlock({ type: 'PARAGRAPH', text: '' })],
      };
    });
  };

  const moveBlock = (id: string, delta: -1 | 1) => {
    setDocDraft((prev) => {
      const idx = prev.blocks.findIndex((b) => b.id === id);
      const target = idx + delta;
      if (idx < 0 || target < 0 || target >= prev.blocks.length) return prev;
      const next = [...prev.blocks];
      const [item] = next.splice(idx, 1);
      next.splice(target, 0, item);
      return { ...prev, blocks: next };
    });
  };

  const wrapActiveText = (marker: string) => {
    const active = docDraft.blocks.find((b) => b.id === activeBlockId);
    if (!active) return;
    if (active.type === 'TABLE' || active.type === 'IMAGE' || active.type === 'DOCUMENT' || active.type === 'DIVIDER') return;
    const text = active.text;
    if (!text.trim()) {
      updateBlock(active.id, { text: `${marker}text${marker}` });
    } else {
      updateBlock(active.id, { text: `${marker}${text}${marker}` });
    }
  };

  const handleImagePick = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    const bytes = new Uint8Array(await file.arrayBuffer());
    const digest = await sha256Hex(bytes);
    const ext = file.name.split('.').pop() || 'png';
    const fileName = `img_${digest.slice(0, 16)}.${ext}`;
    await saveAttachment({
      fileName,
      displayName: file.name,
      mimeType: file.type || 'image/png',
      bytes,
    });
    insertBlockAfterActive(
      createNoteBlock({
        type: 'IMAGE',
        text: file.name.replace(/\.[^.]+$/, ''),
        attachmentFileName: fileName,
        attachmentDisplayName: file.name,
        attachmentMimeType: file.type || 'image/png',
        attachmentSizeBytes: bytes.byteLength,
        attachmentSha256: digest,
      }),
    );
  };

  const jumpToHeading = (blockId: string) => {
    const target = headingElsRef.current.get(blockId);
    const item = outlineItems.find((o) => o.id === blockId);
    setActiveHeadingId(blockId);
    if (item) setActiveHeadingLabel(item.title);
    setHighlightedHeadingId(blockId);
    if (highlightTimerRef.current !== null) {
      window.clearTimeout(highlightTimerRef.current);
    }
    highlightTimerRef.current = window.setTimeout(() => {
      setHighlightedHeadingId((prev) => (prev === blockId ? null : prev));
    }, 2600);
    if (target) {
      target.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  };

  const alignClass = (align: NoteTextAlign) =>
    align === 'CENTER' ? 'text-center' : align === 'RIGHT' ? 'text-right' : 'text-left';

  const activeBlock = docDraft.blocks.find((b) => b.id === activeBlockId);

  return (
    <div className="flex flex-col h-full min-h-0">
      {/* Top toolbar */}
      <header
        className="flex items-center gap-2 px-4 py-2.5 border-b shrink-0"
        style={{
          backgroundColor: 'var(--rush-sidebar)',
          borderColor: 'var(--rush-border)',
        }}
      >
        <button
          type="button"
          onClick={onBack}
          aria-label="Back to Deck Notes list"
          className="min-h-[42px] min-w-[42px] rounded-xl flex items-center justify-center hover:opacity-80 focus-visible:outline-none focus-visible:ring-2"
        >
          <ArrowLeft className="w-5 h-5" />
        </button>

        <div className="min-w-0 flex-1">
          {isEditing ? (
            <input
              type="text"
              value={titleDraft}
              onChange={(e) => setTitleDraft(e.target.value)}
              aria-label="Note title"
              placeholder="Note title"
              className="w-full bg-transparent text-base font-semibold outline-none border-b border-transparent focus:border-current pb-0.5"
              style={{ color: 'var(--rush-on-surface)' }}
            />
          ) : (
            <h1 className="text-base font-semibold truncate">{titleDraft}</h1>
          )}
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={() => setShowSearch((v) => !v)}
            aria-label="Search note"
            className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-80"
            style={{ color: showSearch ? 'var(--rush-primary)' : 'var(--rush-on-surface)' }}
          >
            <Search className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => setShowOutline((v) => !v)}
            aria-label="Toggle heading outline"
            className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-80"
            style={{ color: showOutline ? 'var(--rush-primary)' : 'var(--rush-on-surface)' }}
          >
            <PanelRight className="w-4 h-4" />
          </button>

          {isEditing ? (
            <button
              type="button"
              onClick={handleSave}
              disabled={isSaving}
              className="min-h-[40px] inline-flex items-center gap-1.5 px-3.5 rounded-xl text-sm font-semibold whitespace-nowrap transition-opacity hover:opacity-90 disabled:opacity-60"
              style={{
                backgroundColor: 'var(--rush-primary)',
                color: 'var(--rush-on-primary)',
              }}
            >
              <Check className="w-4 h-4" />
              <span>{isSaving ? 'Saving...' : 'Save'}</span>
            </button>
          ) : (
            <button
              type="button"
              onClick={() => setIsEditing(true)}
              className="min-h-[40px] inline-flex items-center gap-1.5 px-3.5 rounded-xl text-sm font-medium whitespace-nowrap hover:opacity-85"
              style={{
                backgroundColor: 'var(--rush-surface-2)',
                color: 'var(--rush-on-surface)',
              }}
            >
              <Pencil className="w-4 h-4" />
              <span>Edit</span>
            </button>
          )}

          <div className="relative">
            <button
              type="button"
              onClick={() => setMenuOpen((v) => !v)}
              aria-label="Note options"
              className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-80"
            >
              <MoreVertical className="w-4 h-4" />
            </button>
            {menuOpen && (
              <>
                <div className="fixed inset-0 z-10" onClick={() => setMenuOpen(false)} />
                <div className="absolute right-0 top-11 z-20 w-44 rounded-2xl p-1.5 shadow-xl rush-card">
                  <button
                    type="button"
                    onClick={() => {
                      setMenuOpen(false);
                      setIsEditing((v) => !v);
                    }}
                    className="w-full flex items-center gap-2 px-3 py-2 rounded-xl text-sm text-left hover:opacity-85"
                  >
                    <Pencil className="w-4 h-4" />
                    <span>{isEditing ? 'Read Mode' : 'Edit Note'}</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setMenuOpen(false);
                      onDelete(note.id);
                    }}
                    className="w-full flex items-center gap-2 px-3 py-2 rounded-xl text-sm text-left text-red-500 hover:bg-red-500/10"
                  >
                    <Trash2 className="w-4 h-4" />
                    <span>Delete Note</span>
                  </button>
                </div>
              </>
            )}
          </div>
        </div>
      </header>

      {/* Search strip */}
      {showSearch && (
        <div
          className="flex items-center gap-1.5 px-4 py-2 border-b shrink-0"
          style={{ backgroundColor: 'var(--rush-surface)', borderColor: 'var(--rush-border)' }}
          data-testid="note-search-bar"
        >
          <Search className="w-4 h-4 shrink-0" style={{ color: 'var(--rush-on-muted)' }} />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => {
              setSearchQuery(e.target.value);
              setCurrentMatch(0);
            }}
            placeholder="Search inside this note..."
            aria-label="Search inside this note"
            autoFocus
            className="flex-1 min-w-0 bg-transparent text-sm outline-none"
          />
          {searchQuery.trim() && (
            <span
              data-testid="note-search-counter"
              className="text-xs font-medium tabular-nums whitespace-nowrap px-1.5"
              style={{ color: totalMatches === 0 ? '#dc2626' : 'var(--rush-on-muted)' }}
            >
              {formatSearchCounter(currentMatch, totalMatches)}
            </span>
          )}
          <button
            type="button"
            onClick={() => setCurrentMatch((prev) => stepMatchIndex(prev, totalMatches, -1))}
            disabled={totalMatches <= 1}
            aria-label="Previous match"
            className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center hover:opacity-80 disabled:opacity-30"
          >
            <ChevronUp className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => setCurrentMatch((prev) => stepMatchIndex(prev, totalMatches, 1))}
            disabled={totalMatches <= 1}
            aria-label="Next match"
            className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center hover:opacity-80 disabled:opacity-30"
          >
            <ChevronDown className="w-4 h-4" />
          </button>
          <button
            type="button"
            onClick={() => {
              setSearchQuery('');
              setCurrentMatch(0);
              setShowSearch(false);
            }}
            aria-label="Close note search"
            className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center hover:opacity-75"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      {/* Rich formatting toolbar (edit mode only) */}
      {isEditing && (
        <div
          className="flex items-center gap-1 px-3 py-1.5 border-b overflow-x-auto shrink-0"
          style={{ backgroundColor: 'var(--rush-surface)', borderColor: 'var(--rush-border)' }}
        >
          <ToolbarBtn label="Heading 1" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'HEADING', headingLevel: 1, text: '' }))}>
            <Heading1 className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Heading 2" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '' }))}>
            <Heading2 className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Paragraph" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'PARAGRAPH', text: '' }))}>
            <Plus className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Bullet list" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'BULLET_LIST', text: '' }))}>
            <List className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Numbered list" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'NUMBERED_LIST', text: '' }))}>
            <ListOrdered className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Quote" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'BLOCKQUOTE', text: '' }))}>
            <Quote className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Code block" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'CODE_BLOCK', text: '' }))}>
            <Code className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Divider" onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'DIVIDER' }))}>
            <Minus className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn
            label="Insert table"
            onClick={() =>
              insertBlockAfterActive(
                createNoteBlock({
                  type: 'TABLE',
                  tableRows: [
                    ['Column 1', 'Column 2'],
                    ['', ''],
                  ],
                }),
              )
            }
          >
            <TableIcon className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Insert image" onClick={() => imageInputRef.current?.click()}>
            <ImageIcon className="w-4 h-4" />
          </ToolbarBtn>
          <input
            ref={imageInputRef}
            type="file"
            accept="image/*"
            onChange={handleImagePick}
            className="hidden"
          />

          <div className="w-px h-5 mx-1 shrink-0" style={{ backgroundColor: 'var(--rush-border)' }} />

          <ToolbarBtn label="Bold" onClick={() => wrapActiveText('**')}>
            <Bold className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Italic" onClick={() => wrapActiveText('*')}>
            <Italic className="w-4 h-4" />
          </ToolbarBtn>
          <ToolbarBtn label="Underline" onClick={() => wrapActiveText('__')}>
            <Underline className="w-4 h-4" />
          </ToolbarBtn>

          <div className="w-px h-5 mx-1 shrink-0" style={{ backgroundColor: 'var(--rush-border)' }} />

          {(['LEFT', 'CENTER', 'RIGHT'] as NoteTextAlign[]).map((align) => (
            <ToolbarBtn
              key={align}
              label={`Align ${align.toLowerCase()}`}
              active={activeBlock?.align === align}
              onClick={() => activeBlock && updateBlock(activeBlock.id, { align })}
            >
              {align === 'LEFT' ? (
                <AlignLeft className="w-4 h-4" />
              ) : align === 'CENTER' ? (
                <AlignCenter className="w-4 h-4" />
              ) : (
                <AlignRight className="w-4 h-4" />
              )}
            </ToolbarBtn>
          ))}
        </div>
      )}

      {/* Main scroll container + right draggable fast scrollbar + optional outline pane */}
      <div className="relative flex flex-1 min-h-0 overflow-hidden">
        <div className="relative flex-1 min-w-0 h-full">
          <div
            ref={scrollRef}
            data-testid="note-editor-scroll-container"
            className="h-full overflow-y-auto rush-custom-scroll px-4 sm:px-8 py-6 pr-10"
          >
            <div className="max-w-3xl mx-auto space-y-4 pb-16 select-text">
              {docDraft.blocks.map((block, index) => {
                const isActive = isEditing && activeBlockId === block.id;
                const commonWrap = `group relative rounded-xl transition-colors ${
                  isActive ? 'ring-1 ring-offset-1 ring-offset-transparent' : ''
                }`;

                const setHeadingRef = (el: HTMLElement | null) => {
                  if (el) headingElsRef.current.set(block.id, el);
                  else headingElsRef.current.delete(block.id);
                };
                const setBlockRef = (el: HTMLElement | null) => {
                  if (el) blockElsRef.current.set(block.id, el);
                  else blockElsRef.current.delete(block.id);
                };
                const activeInBlock =
                  activeHit && activeHit.blockId === block.id && !activeHit.cellKey
                    ? activeHit.matchIndexInUnit
                    : undefined;

                const blockControls = isEditing ? (
                  <div className="absolute -right-1 top-1 flex items-center gap-0.5 opacity-0 group-hover:opacity-100 focus-within:opacity-100 transition-opacity z-10">
                    <button
                      type="button"
                      onClick={() => moveBlock(block.id, -1)}
                      disabled={index === 0}
                      aria-label="Move block up"
                      className="p-1 rounded-lg disabled:opacity-30"
                      style={{ backgroundColor: 'var(--rush-surface-2)' }}
                    >
                      <ArrowUp className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => moveBlock(block.id, 1)}
                      disabled={index === docDraft.blocks.length - 1}
                      aria-label="Move block down"
                      className="p-1 rounded-lg disabled:opacity-30"
                      style={{ backgroundColor: 'var(--rush-surface-2)' }}
                    >
                      <ArrowDown className="w-3.5 h-3.5" />
                    </button>
                    <button
                      type="button"
                      onClick={() => removeBlock(block.id)}
                      aria-label="Delete block"
                      className="p-1 rounded-lg text-red-500"
                      style={{ backgroundColor: 'var(--rush-surface-2)' }}
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                ) : null;

                if (block.type === 'DIVIDER') {
                  return (
                    <div key={block.id} className={`${commonWrap} py-2`}>
                      <hr style={{ borderColor: 'var(--rush-border)' }} />
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'DOCUMENT') {
                  const fileName = block.attachmentDisplayName || block.attachmentFileName || 'Document';
                  const kind = getDocumentKind(fileName, block.attachmentMimeType || '');
                  return (
                    <div key={block.id} className={commonWrap}>
                      <button
                        type="button"
                        onClick={() => onOpenDocument(note, block)}
                        className="w-full text-left flex items-center gap-3.5 p-4 rounded-2xl rush-subsurface transition-opacity hover:opacity-90"
                      >
                        <div
                          className="w-11 h-11 rounded-xl flex items-center justify-center shrink-0"
                          style={{
                            backgroundColor: 'var(--rush-primary-container)',
                            color: 'var(--rush-on-primary-container)',
                          }}
                        >
                          <FileText className="w-5 h-5" />
                        </div>
                        <div className="min-w-0 flex-1">
                          <div className="text-sm font-semibold truncate">{fileName}</div>
                          <div className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                            {kind} · {formatBytes(block.attachmentSizeBytes)} · Tap to open directly
                          </div>
                        </div>
                      </button>
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'IMAGE') {
                  return (
                    <div key={block.id} className={`${commonWrap} space-y-2 py-1`}>
                      {block.attachmentFileName ? (
                        <AttachmentImage fileName={block.attachmentFileName} alt={block.text || 'Note image'} />
                      ) : null}
                      {isEditing ? (
                        <input
                          type="text"
                          value={block.text}
                          onFocus={() => setActiveBlockId(block.id)}
                          onChange={(e) => updateBlock(block.id, { text: e.target.value })}
                          placeholder="Image caption..."
                          className="w-full bg-transparent text-xs outline-none"
                          style={{ color: 'var(--rush-on-muted)' }}
                        />
                      ) : (
                        block.text && (
                          <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                            {block.text}
                          </p>
                        )
                      )}
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'TABLE') {
                  const colCount = block.tableRows[0]?.length ?? 2;
                  return (
                    <div key={block.id} className={`${commonWrap} space-y-2`}>
                      <div
                        className="overflow-x-auto rounded-xl border"
                        style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface)' }}
                      >
                        <table className="w-full text-sm border-collapse">
                          <tbody>
                            {block.tableRows.map((row, rIdx) => (
                              <tr
                                key={rIdx}
                                style={{
                                  backgroundColor: rIdx === 0 ? 'var(--rush-surface-2)' : 'transparent',
                                  borderTop: rIdx > 0 ? '1px solid var(--rush-border)' : 'none',
                                }}
                              >
                                {row.map((cell, cIdx) => (
                                  <td
                                    key={cIdx}
                                    className="p-2 align-top min-w-[110px]"
                                    style={{ borderLeft: cIdx > 0 ? '1px solid var(--rush-border)' : 'none' }}
                                  >
                                    {isEditing ? (
                                      <input
                                        type="text"
                                        value={cell}
                                        onFocus={() => setActiveBlockId(block.id)}
                                        onChange={(e) => {
                                          const nextRows = block.tableRows.map((r, ri) =>
                                            ri === rIdx
                                              ? r.map((v, ci) => (ci === cIdx ? e.target.value : v))
                                              : r,
                                          );
                                          updateBlock(block.id, { tableRows: nextRows });
                                        }}
                                        className={`w-full bg-transparent outline-none text-sm ${rIdx === 0 ? 'font-semibold' : ''}`}
                                      />
                                    ) : (
                                      <span className={rIdx === 0 ? 'font-semibold' : ''}>
                                        <FormattedInlineText
                                          text={cell}
                                          searchQuery={searchQuery}
                                          activeMatchIndex={
                                            activeHit &&
                                            activeHit.blockId === block.id &&
                                            activeHit.cellKey === `${rIdx}:${cIdx}`
                                              ? activeHit.matchIndexInUnit
                                              : undefined
                                          }
                                        />
                                      </span>
                                    )}
                                  </td>
                                ))}
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                      {isEditing && (
                        <div className="flex items-center gap-2 text-xs">
                          <button
                            type="button"
                            onClick={() =>
                              updateBlock(block.id, {
                                tableRows: [...block.tableRows, Array(colCount).fill('')],
                              })
                            }
                            className="px-2.5 py-1 rounded-lg font-medium"
                            style={{ backgroundColor: 'var(--rush-surface-2)' }}
                          >
                            + Row
                          </button>
                          <button
                            type="button"
                            onClick={() =>
                              updateBlock(block.id, {
                                tableRows: block.tableRows.map((r, i) => [
                                  ...r,
                                  i === 0 ? `Column ${colCount + 1}` : '',
                                ]),
                              })
                            }
                            className="px-2.5 py-1 rounded-lg font-medium"
                            style={{ backgroundColor: 'var(--rush-surface-2)' }}
                          >
                            + Column
                          </button>
                        </div>
                      )}
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'CODE_BLOCK') {
                  return (
                    <div key={block.id} className={commonWrap}>
                      {isEditing ? (
                        <textarea
                          value={block.text}
                          rows={Math.max(3, block.text.split('\n').length)}
                          onFocus={() => setActiveBlockId(block.id)}
                          onChange={(e) => updateBlock(block.id, { text: e.target.value })}
                          placeholder="Code or formula..."
                          className="w-full rounded-xl p-4 font-mono text-sm outline-none resize-y border"
                          style={{
                            backgroundColor: 'var(--rush-surface-2)',
                            borderColor: 'var(--rush-border)',
                          }}
                        />
                      ) : (
                        <pre
                          className="rounded-xl p-4 font-mono text-sm overflow-x-auto border leading-relaxed"
                          style={{
                            backgroundColor: 'var(--rush-surface-2)',
                            borderColor: 'var(--rush-border)',
                          }}
                        >
                          {block.text}
                        </pre>
                      )}
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'BLOCKQUOTE') {
                  return (
                    <div
                      key={block.id}
                      ref={setBlockRef}
                      className={`${commonWrap} rounded-xl p-4 border`}
                      style={{
                        backgroundColor: 'var(--rush-surface-2)',
                        borderColor: 'var(--rush-border)',
                      }}
                    >
                      {isEditing ? (
                        <textarea
                          value={block.text}
                          rows={Math.max(2, block.text.split('\n').length)}
                          onFocus={() => setActiveBlockId(block.id)}
                          onChange={(e) => updateBlock(block.id, { text: e.target.value })}
                          placeholder="Key takeaway or quote..."
                          className={`w-full bg-transparent text-[15px] italic leading-relaxed outline-none resize-y ${alignClass(block.align)}`}
                        />
                      ) : (
                        <p className={`text-[15px] italic leading-relaxed ${alignClass(block.align)}`}>
                          <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                        </p>
                      )}
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'HEADING') {
                  const isHighlighted = highlightedHeadingId === block.id;
                  const textSize =
                    block.headingLevel === 1
                      ? 'text-2xl sm:text-3xl font-bold tracking-tight pt-2'
                      : block.headingLevel === 2
                        ? 'text-xl font-semibold pt-4'
                        : 'text-lg font-semibold pt-2';
                  return (
                    <div
                      key={block.id}
                      ref={(el) => {
                        setHeadingRef(el);
                        setBlockRef(el);
                      }}
                      data-heading-highlighted={isHighlighted ? 'true' : 'false'}
                      className={`${commonWrap} scroll-mt-4 transition-all duration-300 ${
                        isHighlighted ? 'px-3 py-2 border-l-4 rounded-xl' : ''
                      }`}
                      style={
                        isHighlighted
                          ? {
                              backgroundColor: 'var(--rush-primary-container)',
                              borderLeftColor: 'var(--rush-primary)',
                            }
                          : undefined
                      }
                    >
                      {isEditing ? (
                        <input
                          type="text"
                          value={block.text}
                          onFocus={() => setActiveBlockId(block.id)}
                          onChange={(e) => updateBlock(block.id, { text: e.target.value })}
                          placeholder={`Heading ${block.headingLevel}`}
                          className={`w-full bg-transparent outline-none ${textSize} ${alignClass(block.align)}`}
                        />
                      ) : (
                        <h2 className={`${textSize} ${alignClass(block.align)}`}>
                          <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                        </h2>
                      )}
                      {blockControls}
                    </div>
                  );
                }

                if (block.type === 'BULLET_LIST' || block.type === 'NUMBERED_LIST') {
                  const numberIndex =
                    block.type === 'NUMBERED_LIST'
                      ? (() => {
                          let count = 1;
                          for (let i = index - 1; i >= 0; i--) {
                            if (docDraft.blocks[i].type === 'NUMBERED_LIST') count++;
                            else break;
                          }
                          return count;
                        })()
                      : 0;

                  return (
                    <div key={block.id} className={`${commonWrap} flex items-start gap-3`}>
                      <span
                        aria-hidden="true"
                        className="mt-0.5 text-[15px] font-medium tabular-nums shrink-0 w-5 text-right"
                        style={{ color: 'var(--rush-primary)' }}
                      >
                        {block.type === 'BULLET_LIST' ? '•' : `${numberIndex}.`}
                      </span>
                      {isEditing ? (
                        <input
                          type="text"
                          value={block.text}
                          onFocus={() => setActiveBlockId(block.id)}
                          onChange={(e) => updateBlock(block.id, { text: e.target.value })}
                          placeholder="List item..."
                          className={`flex-1 bg-transparent text-[15px] leading-relaxed outline-none ${alignClass(block.align)}`}
                        />
                      ) : (
                        <p ref={setBlockRef} className={`flex-1 text-[15px] leading-relaxed ${alignClass(block.align)}`}>
                          <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                        </p>
                      )}
                      {blockControls}
                    </div>
                  );
                }

                // Default PARAGRAPH
                return (
                  <div key={block.id} ref={setBlockRef} className={commonWrap}>
                    {isEditing ? (
                      <textarea
                        value={block.text}
                        rows={Math.max(2, Math.ceil(block.text.length / 80))}
                        onFocus={() => setActiveBlockId(block.id)}
                        onChange={(e) => updateBlock(block.id, { text: e.target.value })}
                        placeholder="Write study notes..."
                        className={`w-full bg-transparent text-[15px] leading-relaxed outline-none resize-y ${alignClass(block.align)}`}
                      />
                    ) : (
                      <p className={`text-[15px] leading-relaxed ${alignClass(block.align)}`}>
                        <FormattedInlineText text={block.text} searchQuery={searchQuery} activeMatchIndex={activeInBlock} />
                      </p>
                    )}
                    {blockControls}
                  </div>
                );
              })}

              {isEditing && (
                <button
                  type="button"
                  onClick={() => insertBlockAfterActive(createNoteBlock({ type: 'PARAGRAPH', text: '' }))}
                  className="w-full py-2.5 rounded-xl border border-dashed text-sm font-medium transition-opacity hover:opacity-80"
                  style={{ borderColor: 'var(--rush-border-strong)', color: 'var(--rush-on-muted)' }}
                >
                  + Add paragraph block
                </button>
              )}
            </div>
          </div>

          <DraggableFastScrollbar
            scrollContainerRef={scrollRef}
            activeLabel={activeHeadingLabel}
            contentKey={`${docDraft.blocks.length}-${isEditing}`}
          />
        </div>

        {/* Slide-over outline navigation pane (works on both desktop and mobile) */}
        {showOutline && (
          <aside
            aria-label="Note heading outline"
            data-testid="note-outline-pane"
            className="absolute sm:static inset-y-0 right-0 z-30 w-64 sm:w-60 shrink-0 border-l overflow-y-auto p-4 space-y-1.5 shadow-xl sm:shadow-none"
            style={{
              backgroundColor: 'var(--rush-sidebar)',
              borderColor: 'var(--rush-border)',
            }}
          >
            <div className="flex items-center justify-between pb-1">
              <span className="text-xs font-semibold" style={{ color: 'var(--rush-on-muted)' }}>
                Outline
              </span>
              <button
                type="button"
                onClick={() => setShowOutline(false)}
                aria-label="Close outline"
                className="p-1 rounded hover:opacity-75"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
            {outlineItems.length === 0 ? (
              <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                Add headings to build an outline.
              </p>
            ) : (
              outlineItems.map((item) => {
                const isActiveHeading = activeHeadingId === item.id;
                return (
                  <button
                    key={item.id}
                    type="button"
                    data-active-heading={isActiveHeading ? 'true' : 'false'}
                    onClick={() => jumpToHeading(item.id)}
                    className="w-full text-left text-xs py-1.5 px-2 rounded-lg truncate transition-colors hover:opacity-85"
                    style={{
                      paddingLeft: item.level === 1 ? 8 : item.level === 2 ? 16 : 24,
                      backgroundColor: isActiveHeading ? 'var(--rush-primary-container)' : 'transparent',
                      color: isActiveHeading ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                      fontWeight: isActiveHeading ? 600 : 400,
                    }}
                  >
                    {item.title}
                  </button>
                );
              })
            )}
          </aside>
        )}
      </div>
    </div>
  );
}

function ToolbarBtn({
  label,
  active,
  onClick,
  children,
}: {
  label: string;
  active?: boolean;
  onClick: () => void;
  children: React.ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-label={label}
      title={label}
      className="min-h-[34px] min-w-[34px] rounded-lg flex items-center justify-center shrink-0 transition-colors hover:opacity-85"
      style={{
        backgroundColor: active ? 'var(--rush-primary-container)' : 'transparent',
        color: active ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
      }}
    >
      {children}
    </button>
  );
}
