import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  BookOpen,
  Download,
  FilePenLine,
  FilePlus2,
  FileText,
  MoreVertical,
  Paperclip,
  Pencil,
  Trash2,
} from 'lucide-react';
import type { DeckEntity, DeckNoteEntity, NoteBlock, NoteRichDocument } from '../types/rush';
import {
  buildPlainTextPreview,
  computeNoteContentHash,
  createNoteBlock,
  decodeNoteDocument,
  emptyNoteDocument,
  encodeNoteDocument,
  formatBytes,
  getDirectDocumentBlock,
  getDocumentKind,
} from '../utils/noteCodec';
import { createUuid, sha256Hex } from '../utils/sha256';
import { deleteAttachment, readAttachment, saveAttachment, triggerFileDownload } from '../utils/storage';
import { DocumentViewerModal } from './DocumentViewerModal';
import { DraggableFastScrollbar } from './DraggableFastScrollbar';
import { NoteEditorView } from './NoteEditorView';

interface DeckNotesViewProps {
  deck: DeckEntity;
  notes: DeckNoteEntity[];
  onBack: () => void;
  onAddNote: (note: DeckNoteEntity) => void;
  onUpdateNote: (note: DeckNoteEntity) => void;
  onDeleteNote: (noteId: string) => void;
  onNotify: (msg: string) => void;
}

export function DeckNotesView({
  deck,
  notes,
  onBack,
  onAddNote,
  onUpdateNote,
  onDeleteNote,
  onNotify,
}: DeckNotesViewProps) {
  const [selectedEditorNoteId, setSelectedEditorNoteId] = useState<string | null>(null);
  const [directDocState, setDirectDocState] = useState<{
    note: DeckNoteEntity;
    block: NoteBlock;
  } | null>(null);
  const [menuOpenNoteId, setMenuOpenNoteId] = useState<string | null>(null);
  const [showCreateModal, setShowCreateModal] = useState(false);
  const [newNoteTitle, setNewNoteTitle] = useState('');
  const [renamingNote, setRenamingNote] = useState<DeckNoteEntity | null>(null);
  const [renameDraft, setRenameDraft] = useState('');
  const [deletingNote, setDeletingNote] = useState<DeckNoteEntity | null>(null);
  const [isUploading, setIsUploading] = useState(false);

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const listScrollRef = useRef<HTMLDivElement | null>(null);

  const sortedNotes = useMemo(
    () => [...notes].sort((a, b) => b.updatedAt - a.updatedAt),
    [notes],
  );

  const selectedEditorNote = useMemo(
    () => sortedNotes.find((n) => n.id === selectedEditorNoteId) ?? null,
    [sortedNotes, selectedEditorNoteId],
  );

  useEffect(() => {
    if (!menuOpenNoteId) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setMenuOpenNoteId(null);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [menuOpenNoteId]);

  const handleCreateNote = async (e: React.FormEvent) => {
    e.preventDefault();
    const title = newNoteTitle.trim() || 'Untitled Note';
    const doc = emptyNoteDocument();
    const now = Date.now();
    const note: DeckNoteEntity = {
      id: createUuid(),
      deckId: deck.id,
      title,
      contentJson: encodeNoteDocument(doc),
      plainTextPreview: '',
      contentHash: await computeNoteContentHash(title, doc),
      sortOrder: notes.length,
      createdAt: now,
      updatedAt: now,
      deletedAt: null,
    };
    onAddNote(note);
    setNewNoteTitle('');
    setShowCreateModal(false);
    setSelectedEditorNoteId(note.id);
  };

  /**
   * Uploads PDF, DOC, or DOCX into offline IndexedDB storage and registers a note entry.
   * Tapping the resulting card opens the document directly inside RUSH on a single tap.
   */
  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;

    const ext = file.name.split('.').pop()?.toLowerCase() ?? '';
    if (!['pdf', 'doc', 'docx'].includes(ext)) {
      onNotify('Supported document formats: PDF, DOC, and DOCX.');
      return;
    }

    setIsUploading(true);
    try {
      const bytes = new Uint8Array(await file.arrayBuffer());
      const digest = await sha256Hex(bytes);
      const storedFileName = `doc_${digest.slice(0, 16)}.${ext}`;
      const mimeType =
        file.type ||
        (ext === 'pdf'
          ? 'application/pdf'
          : ext === 'docx'
            ? 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
            : 'application/msword');

      await saveAttachment({
        fileName: storedFileName,
        displayName: file.name,
        mimeType,
        bytes,
      });

      const title = file.name.replace(/\.[^.]+$/, '').trim() || 'Uploaded Document';
      const docBlock = createNoteBlock({
        type: 'DOCUMENT',
        text: `${ext.toUpperCase()} document preserved`,
        attachmentFileName: storedFileName,
        attachmentDisplayName: file.name,
        attachmentMimeType: mimeType,
        attachmentSizeBytes: bytes.byteLength,
        attachmentSha256: digest,
      });

      const doc: NoteRichDocument = { version: 1, blocks: [docBlock] };
      const now = Date.now();
      const note: DeckNoteEntity = {
        id: createUuid(),
        deckId: deck.id,
        title,
        contentJson: encodeNoteDocument(doc),
        plainTextPreview: buildPlainTextPreview(doc),
        contentHash: await computeNoteContentHash(title, doc),
        sortOrder: notes.length,
        createdAt: now,
        updatedAt: now,
        deletedAt: null,
      };
      onAddNote(note);
      onNotify(`Uploaded "${file.name}". Tap once to open directly.`);
    } catch {
      onNotify('Could not upload this file. Please try again.');
    } finally {
      setIsUploading(false);
    }
  };

  /**
   * Single-tap card opening behavior:
   * - Uploaded PDF, DOC, and DOCX files open IMMEDIATELY inside RUSH DocumentViewerModal
   *   (no intermediate preview screen).
   * - Rich study notes open directly in NoteEditorView.
   */
  const handleCardTap = (note: DeckNoteEntity) => {
    const directDoc = getDirectDocumentBlock(note);
    if (directDoc) {
      setDirectDocState({ note, block: directDoc });
    } else {
      setSelectedEditorNoteId(note.id);
    }
  };

  const handleSaveEditorNote = async (noteId: string, title: string, doc: NoteRichDocument) => {
    const existing = notes.find((n) => n.id === noteId);
    if (!existing) return;
    const updated: DeckNoteEntity = {
      ...existing,
      title,
      contentJson: encodeNoteDocument(doc),
      plainTextPreview: buildPlainTextPreview(doc),
      contentHash: await computeNoteContentHash(title, doc),
      updatedAt: Date.now(),
    };
    onUpdateNote(updated);
    onNotify('Note saved');
  };

  const handleRenameSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!renamingNote || !renameDraft.trim()) return;
    const doc = decodeNoteDocument(renamingNote.contentJson);
    const updated: DeckNoteEntity = {
      ...renamingNote,
      title: renameDraft.trim(),
      contentHash: await computeNoteContentHash(renameDraft.trim(), doc),
      updatedAt: Date.now(),
    };
    onUpdateNote(updated);
    if (directDocState?.note.id === updated.id) {
      setDirectDocState({ ...directDocState, note: updated });
    }
    setRenamingNote(null);
    onNotify('Note renamed');
  };

  const handleConfirmDelete = async () => {
    if (!deletingNote) return;
    const doc = decodeNoteDocument(deletingNote.contentJson);
    const docBlock = doc.blocks.find((b) => b.type === 'DOCUMENT' && b.attachmentFileName);
    if (docBlock?.attachmentFileName) {
      await deleteAttachment(docBlock.attachmentFileName);
    }
    onDeleteNote(deletingNote.id);
    if (selectedEditorNoteId === deletingNote.id) setSelectedEditorNoteId(null);
    if (directDocState?.note.id === deletingNote.id) setDirectDocState(null);
    setDeletingNote(null);
    onNotify('Note removed');
  };

  const handleDownloadOriginal = async (block: NoteBlock) => {
    if (!block.attachmentFileName) return;
    const rec = await readAttachment(block.attachmentFileName);
    if (!rec) {
      onNotify('Original file could not be found in storage.');
      return;
    }
    triggerFileDownload(
      rec.bytes,
      block.attachmentDisplayName || block.attachmentFileName,
      rec.mimeType || block.attachmentMimeType || 'application/octet-stream',
    );
  };

  if (selectedEditorNote) {
    return (
      <div className="h-[calc(100vh-56px)] md:h-screen flex flex-col">
        <NoteEditorView
          note={selectedEditorNote}
          onBack={() => setSelectedEditorNoteId(null)}
          onSave={handleSaveEditorNote}
          onDelete={(id) => {
            const target = notes.find((n) => n.id === id);
            if (target) setDeletingNote(target);
          }}
          onOpenDocument={(n, block) => setDirectDocState({ note: n, block })}
        />
        {directDocState && (
          <DocumentViewerModal
            note={directDocState.note}
            docBlock={directDocState.block}
            onClose={() => setDirectDocState(null)}
            onRename={(n) => {
              setRenameDraft(n.title);
              setRenamingNote(n);
            }}
            onDelete={(n) => setDeletingNote(n)}
            onOpenInEditor={(n) => {
              setDirectDocState(null);
              setSelectedEditorNoteId(n.id);
            }}
          />
        )}
      </div>
    );
  }

  return (
    <div className="h-[calc(100vh-56px)] md:h-screen flex flex-col">
      {/* Header */}
      <div className="px-4 sm:px-6 pt-4 pb-3 shrink-0 max-w-5xl w-full mx-auto">
        <div className="rounded-2xl p-4 sm:p-5 rush-card space-y-4">
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={onBack}
              aria-label="Back to deck"
              className="min-h-[44px] min-w-[44px] rounded-xl flex items-center justify-center hover:opacity-80 focus-visible:outline-none focus-visible:ring-2"
            >
              <ArrowLeft className="w-5 h-5" />
            </button>
            <BookOpen className="w-5 h-5 shrink-0" style={{ color: 'var(--rush-primary)' }} />
            <div className="min-w-0 flex-1">
              <h1 className="text-lg font-bold tracking-tight">Deck Notes</h1>
              <p className="text-xs truncate tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {deck.title} · {sortedNotes.length} {sortedNotes.length === 1 ? 'item' : 'items'}
              </p>
            </div>
          </div>

          <div className="grid grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={() => setShowCreateModal(true)}
              className="min-h-[44px] inline-flex items-center justify-center gap-2 px-4 py-2 rounded-xl text-sm font-semibold whitespace-nowrap transition-opacity hover:opacity-90"
              style={{
                backgroundColor: 'var(--rush-primary)',
                color: 'var(--rush-on-primary)',
              }}
            >
              <FilePlus2 className="w-4 h-4" />
              <span>Add Note</span>
            </button>
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              disabled={isUploading}
              className="min-h-[44px] inline-flex items-center justify-center gap-2 px-4 py-2 rounded-xl text-sm font-semibold whitespace-nowrap transition-opacity hover:opacity-85 disabled:opacity-60"
              style={{
                backgroundColor: 'var(--rush-surface-2)',
                color: 'var(--rush-on-surface)',
              }}
            >
              <Paperclip className="w-4 h-4" />
              <span>{isUploading ? 'Uploading...' : 'Upload File'}</span>
            </button>
            <input
              ref={fileInputRef}
              type="file"
              accept=".pdf,.doc,.docx,application/pdf,application/msword,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
              onChange={handleFileUpload}
              className="hidden"
              data-testid="deck-notes-file-input"
            />
          </div>
        </div>
      </div>

      {/* Scrollable Deck Notes list with right-edge DraggableFastScrollbar */}
      <div className="relative flex-1 min-h-0 max-w-5xl w-full mx-auto">
        <div
          ref={listScrollRef}
          data-testid="deck-notes-list-scroll"
          className="h-full overflow-y-auto rush-custom-scroll px-4 sm:px-6 pb-24 pr-9 space-y-2.5"
        >
          {sortedNotes.length === 0 ? (
            <div className="rounded-2xl p-10 text-center space-y-3 rush-card mt-2">
              <BookOpen className="w-9 h-9 mx-auto" style={{ color: 'var(--rush-primary)' }} />
              <h2 className="text-base font-semibold">No notes for {deck.title} yet</h2>
              <p className="text-sm max-w-sm mx-auto" style={{ color: 'var(--rush-on-muted)' }}>
                Create rich study notes with headings, tables, and images, or upload PDF, DOC, and DOCX files for single-tap reading.
              </p>
            </div>
          ) : (
            sortedNotes.map((note) => {
              const directDoc = getDirectDocumentBlock(note);
              const decoded = decodeNoteDocument(note.contentJson);
              const imgCount = decoded.blocks.filter((b) => b.type === 'IMAGE').length;
              const tableCount = decoded.blocks.filter((b) => b.type === 'TABLE').length;
              const docCount = decoded.blocks.filter((b) => b.type === 'DOCUMENT').length;
              const kind = directDoc
                ? getDocumentKind(directDoc.attachmentDisplayName || directDoc.attachmentFileName || '', directDoc.attachmentMimeType || '')
                : null;
              const updatedLabel = new Date(note.updatedAt).toLocaleDateString(undefined, {
                month: 'short',
                day: 'numeric',
              });

              const metaParts: string[] = [];
              if (directDoc && kind) {
                metaParts.push(kind);
                metaParts.push(formatBytes(directDoc.attachmentSizeBytes));
                metaParts.push('Opens directly');
              } else {
                metaParts.push(`Updated ${updatedLabel}`);
                if (docCount > 0) metaParts.push(`${docCount} file`);
                if (imgCount > 0) metaParts.push(`${imgCount} img`);
                if (tableCount > 0) metaParts.push(`${tableCount} table`);
              }

              return (
                <div
                  key={note.id}
                  className="relative rounded-2xl rush-card transition-transform duration-150 hover:-translate-y-[1px]"
                >
                  {/* Full-card single-tap button for immediate document/note opening */}
                  <button
                    type="button"
                    onClick={() => handleCardTap(note)}
                    data-testid={directDoc ? `doc-card-${kind?.toLowerCase()}` : `note-card-${note.id}`}
                    className="w-full text-left p-4 pr-14 rounded-2xl flex items-start gap-3.5 focus-visible:outline-none focus-visible:ring-2"
                  >
                    <div
                      className="w-10 h-10 rounded-xl flex items-center justify-center shrink-0 mt-0.5"
                      style={{
                        backgroundColor: 'var(--rush-surface-2)',
                        color: 'var(--rush-primary)',
                      }}
                    >
                      {directDoc ? <FileText className="w-5 h-5" /> : <BookOpen className="w-5 h-5" />}
                    </div>

                    <div className="min-w-0 flex-1 space-y-1">
                      <div className="text-[15px] font-semibold truncate">{note.title}</div>
                      {!directDoc && note.plainTextPreview && (
                        <p className="text-xs line-clamp-2 leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                          {note.plainTextPreview.startsWith(note.title)
                            ? note.plainTextPreview.slice(note.title.length).replace(/^[\s\-–—·:]+/, '').trim() || note.plainTextPreview
                            : note.plainTextPreview}
                        </p>
                      )}
                      <div
                        className="text-xs tabular-nums"
                        style={{ color: directDoc ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }}
                      >
                        {metaParts.join(' · ')}
                      </div>
                    </div>
                  </button>

                  {/* Isolated overflow menu for file/note management actions */}
                  <div className="absolute right-2 top-3">
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        setMenuOpenNoteId((cur) => (cur === note.id ? null : note.id));
                      }}
                      aria-label={`Manage ${note.title}`}
                      className="min-h-[40px] min-w-[40px] rounded-xl flex items-center justify-center hover:opacity-75 focus-visible:outline-none focus-visible:ring-2"
                    >
                      <MoreVertical className="w-4 h-4" />
                    </button>

                    {menuOpenNoteId === note.id && (
                      <>
                        <div
                          className="fixed inset-0 z-10"
                          onClick={(e) => {
                            e.stopPropagation();
                            setMenuOpenNoteId(null);
                          }}
                        />
                        <div
                          role="menu"
                          className="absolute right-0 top-11 z-20 w-48 rounded-2xl p-1.5 shadow-xl rush-card"
                          onClick={(e) => e.stopPropagation()}
                        >
                          {directDoc && (
                            <>
                              <button
                                type="button"
                                role="menuitem"
                                onClick={() => {
                                  setMenuOpenNoteId(null);
                                  handleDownloadOriginal(directDoc);
                                }}
                                className="w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm text-left hover:opacity-85"
                              >
                                <Download className="w-4 h-4 shrink-0" />
                                <span>Download Original</span>
                              </button>
                              <button
                                type="button"
                                role="menuitem"
                                onClick={() => {
                                  setMenuOpenNoteId(null);
                                  setSelectedEditorNoteId(note.id);
                                }}
                                className="w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm text-left hover:opacity-85"
                              >
                                <FilePenLine className="w-4 h-4 shrink-0" />
                                <span>Edit as Note</span>
                              </button>
                            </>
                          )}
                          <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                              setMenuOpenNoteId(null);
                              setRenameDraft(note.title);
                              setRenamingNote(note);
                            }}
                            className="w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm text-left hover:opacity-85"
                          >
                            <Pencil className="w-4 h-4 shrink-0" />
                            <span>Rename</span>
                          </button>
                          <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                              setMenuOpenNoteId(null);
                              setDeletingNote(note);
                            }}
                            className="w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-sm text-left text-red-500 hover:bg-red-500/10"
                          >
                            <Trash2 className="w-4 h-4 shrink-0" />
                            <span>Delete</span>
                          </button>
                        </div>
                      </>
                    )}
                  </div>
                </div>
              );
            })
          )}
        </div>

        <DraggableFastScrollbar
          scrollContainerRef={listScrollRef}
          contentKey={sortedNotes.length}
          className="right-1.5 sm:right-3"
        />
      </div>

      {/* Direct single-tap document viewer */}
      {directDocState && (
        <DocumentViewerModal
          note={directDocState.note}
          docBlock={directDocState.block}
          onClose={() => setDirectDocState(null)}
          onRename={(n) => {
            setRenameDraft(n.title);
            setRenamingNote(n);
          }}
          onDelete={(n) => setDeletingNote(n)}
          onOpenInEditor={(n) => {
            setDirectDocState(null);
            setSelectedEditorNoteId(n.id);
          }}
        />
      )}

      {/* Create Note Modal */}
      {showCreateModal && (
        <div className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4">
          <form
            onSubmit={handleCreateNote}
            className="w-full max-w-md rounded-2xl p-6 space-y-4 rush-card"
          >
            <h2 className="text-lg font-bold">New Study Note</h2>
            <div>
              <label htmlFor="new-note-title" className="block text-xs font-medium mb-1.5" style={{ color: 'var(--rush-on-muted)' }}>
                Note Title
              </label>
              <input
                id="new-note-title"
                type="text"
                value={newNoteTitle}
                onChange={(e) => setNewNoteTitle(e.target.value)}
                placeholder="e.g., Pharmacology Summary"
                autoFocus
                className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none focus:ring-2"
                style={{ borderColor: 'var(--rush-border)' }}
              />
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowCreateModal(false)}
                className="px-4 py-2 rounded-xl text-sm font-medium"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Cancel
              </button>
              <button
                type="submit"
                className="px-4 py-2 rounded-xl text-sm font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                Create
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Rename Modal */}
      {renamingNote && (
        <div className="fixed inset-0 z-[60] bg-black/45 backdrop-blur-xs flex items-center justify-center p-4">
          <form
            onSubmit={handleRenameSubmit}
            className="w-full max-w-md rounded-2xl p-6 space-y-4 rush-card"
          >
            <h2 className="text-lg font-bold">Rename</h2>
            <input
              type="text"
              value={renameDraft}
              onChange={(e) => setRenameDraft(e.target.value)}
              aria-label="New title"
              autoFocus
              className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none focus:ring-2"
              style={{ borderColor: 'var(--rush-border)' }}
            />
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setRenamingNote(null)}
                className="px-4 py-2 rounded-xl text-sm font-medium"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={!renameDraft.trim()}
                className="px-4 py-2 rounded-xl text-sm font-semibold disabled:opacity-50"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                Save
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Delete Confirm Modal */}
      {deletingNote && (
        <div className="fixed inset-0 z-[60] bg-black/45 backdrop-blur-xs flex items-center justify-center p-4">
          <div className="w-full max-w-md rounded-2xl p-6 space-y-4 rush-card">
            <h2 className="text-lg font-bold">Delete &ldquo;{deletingNote.title}&rdquo;?</h2>
            <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
              This permanently removes this note and its attached document from {deck.title}.
            </p>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setDeletingNote(null)}
                className="px-4 py-2 rounded-xl text-sm font-medium"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleConfirmDelete}
                className="px-4 py-2 rounded-xl text-sm font-semibold bg-red-600 text-white hover:bg-red-700"
              >
                Delete
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
