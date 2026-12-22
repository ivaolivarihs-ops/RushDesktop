import React, { useMemo, useRef, useState } from 'react';
import {
  AlertCircle,
  CheckCircle2,
  Download,
  FileArchive,
  Upload,
} from 'lucide-react';
import { RUSH_APKG_ICON_URL } from '../data/themes';
import type { ExportFormat, RushCollection } from '../types/rush';
import {
  RUSHFILE_CURRENT_VERSION,
  RushFileError,
  applyImportPayloadToCollection,
  applyMetadataToCollection,
  buildApkgArchive,
  buildRushFileArchive,
  buildStandardRushFilename,
  buildTextExport,
  detectRushPackageType,
  inspectApkgArchive,
  inspectMetadataJsonFile,
  inspectRushFileArchive,
  type ApkgInspectResult,
  type DuplicateStrategy,
  type ImportSummary,
  type RushFileInspectResult,
} from '../utils/rushfileEngine';
import { resolveEffectiveCardType } from '../utils/noteCodec';
import { readAttachment, saveAttachment, triggerFileDownload } from '../utils/storage';

const EXPORT_FORMATS: {
  id: ExportFormat;
  label: string;
  extension: string;
  description: string;
  usesPackageIcon: boolean;
}[] = [
  {
    id: 'RUSH',
    label: 'RUSH (.rush)',
    extension: 'rush',
    description:
      'Native RUSH backup preserving decks, subdecks, BASIC/CLOZE/MCQ cards, categories, FSRS scheduling, rich notes, original PDF/DOC/DOCX documents, images, versioning, and SHA-256 verification.',
    usesPackageIcon: true,
  },
  {
    id: 'APKG',
    label: 'Anki (.apkg)',
    extension: 'apkg',
    description:
      'Interoperable Anki package with decks, media, cloze cards, automatic RUSH categorization & deck notes extras, and optional study progress.',
    usesPackageIcon: true,
  },
  {
    id: 'CSV',
    label: 'CSV',
    extension: 'csv',
    description: 'Comma-separated spreadsheet export with Front, Back, Notes, CardType, and Deck.',
    usesPackageIcon: false,
  },
  {
    id: 'TSV',
    label: 'TSV',
    extension: 'tsv',
    description: 'Tab-separated text export compatible with spreadsheet and flashcard tools.',
    usesPackageIcon: false,
  },
  {
    id: 'TXT',
    label: 'TXT',
    extension: 'txt',
    description: 'Plain text export (Front [Tab] Back).',
    usesPackageIcon: false,
  },
  {
    id: 'JSON',
    label: 'JSON',
    extension: 'json',
    description: 'Structured JSON export including card types and MCQ metadata.',
    usesPackageIcon: false,
  },
];

async function fetchRushIconBytes(): Promise<Uint8Array | null> {
  try {
    const res = await fetch(RUSH_APKG_ICON_URL);
    if (!res.ok) return null;
    return new Uint8Array(await res.arrayBuffer());
  } catch {
    return null;
  }
}

export function ExportView({
  collection,
  preselectedDeckId,
  onNotify,
}: {
  collection: RushCollection;
  preselectedDeckId?: string;
  onNotify: (msg: string) => void;
}) {
  const activeDecks = useMemo(
    () => collection.decks.filter((d) => !d.deletedAt),
    [collection.decks],
  );
  const [selectedFormat, setSelectedFormat] = useState<ExportFormat>('RUSH');
  const [exportAll, setExportAll] = useState(!preselectedDeckId);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(() =>
    preselectedDeckId ? new Set([preselectedDeckId]) : new Set(activeDecks.map((d) => d.id)),
  );
  const [includeProgress, setIncludeProgress] = useState(true);
  const [showApkgOptions, setShowApkgOptions] = useState(false);
  const [isExporting, setIsExporting] = useState(false);
  const [lastResult, setLastResult] = useState<string | null>(null);

  const selectedMeta = EXPORT_FORMATS.find((f) => f.id === selectedFormat)!;

  const stats = useMemo(() => {
    const deckIdSet = exportAll ? new Set(activeDecks.map((d) => d.id)) : selectedIds;
    const cards = collection.cards.filter((c) => !c.deletedAt && deckIdSet.has(c.deckId));
    const notes = collection.deckNotes.filter((n) => !n.deletedAt && deckIdSet.has(n.deckId));
    return {
      deckCount: deckIdSet.size,
      cardCount: cards.length,
      basicCount: cards.filter((c) => resolveEffectiveCardType(c) === 'BASIC').length,
      clozeCount: cards.filter((c) => resolveEffectiveCardType(c) === 'CLOZE').length,
      mcqCount: cards.filter((c) => resolveEffectiveCardType(c) === 'MULTIPLE_CHOICE').length,
      noteCount: notes.length,
    };
  }, [activeDecks, collection.cards, collection.deckNotes, exportAll, selectedIds]);

  const toggleDeck = (id: string) => {
    setSelectedIds((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const runExport = async (progressFlag: boolean) => {
    setIsExporting(true);
    setLastResult(null);
    const scopeIds = exportAll ? null : selectedIds;
    try {
      if (selectedFormat === 'RUSH') {
        const iconBytes = await fetchRushIconBytes();
        const { blobBytes, manifest } = await buildRushFileArchive({
          collection,
          deckIds: scopeIds,
          includeProgress: progressFlag,
          readAttachment,
          iconBytes,
        });
        const fileName = buildStandardRushFilename('rush');
        triggerFileDownload(blobBytes, fileName, 'application/octet-stream');
        const msg = `Exported ${fileName} (v${manifest.formatVersion} · ${manifest.deckCount} decks, ${manifest.cardCount} cards, ${manifest.categoryCount} categories, ${manifest.noteCount} notes, ${manifest.attachmentCount} files)`;
        setLastResult(msg);
        onNotify('Exported .rush backup');
      } else if (selectedFormat === 'APKG') {
        const iconBytes = await fetchRushIconBytes();
        const { blobBytes, payload } = await buildApkgArchive({
          collection,
          deckIds: scopeIds,
          includeProgress: progressFlag,
          readAttachment,
          iconBytes,
        });
        const fileName = buildStandardRushFilename('apkg');
        triggerFileDownload(blobBytes, fileName, 'application/octet-stream');
        const msg = `Exported ${fileName} (${payload.decks.length} decks, ${payload.cards.length} cards, ${progressFlag ? 'with' : 'without'} progress)`;
        setLastResult(msg);
        onNotify('Exported .apkg package');
      } else {
        const targetDecks = scopeIds ? activeDecks.filter((d) => scopeIds.has(d.id)) : activeDecks;
        const { content, mimeType, extension } = buildTextExport(
          selectedFormat,
          targetDecks,
          collection.cards,
        );
        const base = exportAll
          ? 'rush-collection'
          : (targetDecks[0]?.title || 'rush-decks').replace(/[^a-zA-Z0-9_-]/g, '_');
        const fileName = `${base}.${extension}`;
        triggerFileDownload(content, fileName, mimeType);
        const msg = `Exported ${fileName} (${stats.cardCount} cards)`;
        setLastResult(msg);
        onNotify(`Exported ${fileName}`);
      }
    } catch {
      onNotify('Export failed. Please try again.');
    } finally {
      setIsExporting(false);
    }
  };

  return (
    <div className="px-4 sm:px-6 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Export</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Use .rush for full-fidelity RUSH backups or .apkg for Anki compatibility.
        </p>
      </div>

      {/* Format selection */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <h2 className="text-base font-semibold">Format</h2>
        <div className="flex flex-wrap gap-2">
          {EXPORT_FORMATS.map((fmt) => {
            const active = selectedFormat === fmt.id;
            return (
              <button
                key={fmt.id}
                type="button"
                onClick={() => setSelectedFormat(fmt.id)}
                data-testid={`export-format-${fmt.id.toLowerCase()}`}
                className="min-h-[40px] inline-flex items-center gap-2 px-3.5 py-2 rounded-xl text-sm font-medium whitespace-nowrap transition-colors border"
                style={{
                  backgroundColor: active ? 'var(--rush-primary-container)' : 'var(--rush-surface)',
                  color: active ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                  borderColor: active ? 'var(--rush-primary)' : 'var(--rush-border)',
                }}
              >
                {fmt.usesPackageIcon && (
                  <FileArchive className="w-4 h-4 shrink-0" style={{ color: 'var(--rush-primary)' }} />
                )}
                <span>{fmt.label}</span>
              </button>
            );
          })}
        </div>

        <div
          className="flex items-start gap-3.5 p-4 rounded-xl"
          style={{ backgroundColor: 'var(--rush-surface-2)' }}
        >
          <div
            className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--rush-surface)', color: 'var(--rush-primary)' }}
          >
            {selectedMeta.usesPackageIcon ? (
              <FileArchive className="w-5 h-5" />
            ) : (
              <Upload className="w-5 h-5" />
            )}
          </div>
          <div className="space-y-1 min-w-0">
            <div className="text-sm font-semibold">
              {selectedMeta.label}
              {selectedFormat === 'RUSH' && (
                <span className="font-normal ml-2 text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                  Format v{RUSHFILE_CURRENT_VERSION} · SHA-256 verified
                </span>
              )}
            </div>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
              {selectedMeta.description}
            </p>
          </div>
        </div>

        {selectedFormat === 'RUSH' && (
          <label className="flex items-center gap-2.5 text-sm cursor-pointer select-none pt-1">
            <input
              type="checkbox"
              checked={includeProgress}
              onChange={(e) => setIncludeProgress(e.target.checked)}
              className="w-4 h-4 accent-current"
            />
            <span>Include FSRS scheduling, intervals, and review history</span>
          </label>
        )}
      </section>

      {/* Scope */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-base font-semibold">Scope</h2>
          <span className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            {stats.deckCount} decks · {stats.cardCount} cards ({stats.basicCount} Basic / {stats.clozeCount} Cloze / {stats.mcqCount} MCQ) · {stats.noteCount} notes
          </span>
        </div>

        <div className="flex gap-2">
          <button
            type="button"
            onClick={() => setExportAll(true)}
            className="min-h-[38px] px-3.5 rounded-xl text-sm font-medium border"
            style={{
              backgroundColor: exportAll ? 'var(--rush-primary-container)' : 'transparent',
              color: exportAll ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
              borderColor: exportAll ? 'var(--rush-primary)' : 'var(--rush-border)',
            }}
          >
            All Decks ({activeDecks.length})
          </button>
          <button
            type="button"
            onClick={() => setExportAll(false)}
            className="min-h-[38px] px-3.5 rounded-xl text-sm font-medium border"
            style={{
              backgroundColor: !exportAll ? 'var(--rush-primary-container)' : 'transparent',
              color: !exportAll ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
              borderColor: !exportAll ? 'var(--rush-primary)' : 'var(--rush-border)',
            }}
          >
            Select Decks
          </button>
        </div>

        {!exportAll && (
          <div className="border-t pt-3 space-y-1.5" style={{ borderColor: 'var(--rush-border)' }}>
            {activeDecks.map((d) => {
              const count = collection.cards.filter((c) => !c.deletedAt && c.deckId === d.id).length;
              return (
                <label
                  key={d.id}
                  className="flex items-center gap-3 px-2 py-2 rounded-xl cursor-pointer hover:opacity-85"
                >
                  <input
                    type="checkbox"
                    checked={selectedIds.has(d.id)}
                    onChange={() => toggleDeck(d.id)}
                    className="w-4 h-4 accent-current"
                  />
                  <span className="text-sm font-medium flex-1">{d.title}</span>
                  <span className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                    {count} cards
                  </span>
                </label>
              );
            })}
          </div>
        )}

        <button
          type="button"
          disabled={isExporting || stats.deckCount === 0}
          onClick={() => {
            if (selectedFormat === 'APKG') setShowApkgOptions(true);
            else runExport(includeProgress);
          }}
          data-testid="export-submit-button"
          className="w-full min-h-[48px] inline-flex items-center justify-center gap-2 px-5 rounded-xl text-sm font-semibold transition-opacity hover:opacity-90 disabled:opacity-50"
          style={{
            backgroundColor: 'var(--rush-primary)',
            color: 'var(--rush-on-primary)',
          }}
        >
          <Upload className="w-4 h-4" />
          <span>{isExporting ? 'Preparing archive...' : `Export ${selectedMeta.label}`}</span>
        </button>

        {lastResult && (
          <div className="flex items-start gap-2.5 p-3.5 rounded-xl bg-emerald-500/10 border border-emerald-500/25 text-sm">
            <CheckCircle2 className="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0 mt-0.5" />
            <span>{lastResult}</span>
          </div>
        )}
      </section>

      {/* APKG Progress Options Dialog (matches existing RUSH APKG export workflow) */}
      {showApkgOptions && (
        <div className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4">
          <div className="w-full max-w-md rounded-2xl p-6 space-y-4 rush-card">
            <div className="flex items-center gap-3">
              <div
                className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
                style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
              >
                <FileArchive className="w-5 h-5" />
              </div>
              <h2 className="text-lg font-bold">APKG Export Options</h2>
            </div>

            <div className="space-y-2.5">
              <label className="flex items-start gap-3 p-3 rounded-xl border cursor-pointer" style={{ borderColor: includeProgress ? 'var(--rush-primary)' : 'var(--rush-border)' }}>
                <input
                  type="radio"
                  name="apkgProgress"
                  checked={includeProgress}
                  onChange={() => setIncludeProgress(true)}
                  className="mt-1"
                />
                <div>
                  <div className="text-sm font-semibold">Export with Progress</div>
                  <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                    Includes review history, intervals, due dates, media, and cloze cards.
                  </p>
                </div>
              </label>

              <label className="flex items-start gap-3 p-3 rounded-xl border cursor-pointer" style={{ borderColor: !includeProgress ? 'var(--rush-primary)' : 'var(--rush-border)' }}>
                <input
                  type="radio"
                  name="apkgProgress"
                  checked={!includeProgress}
                  onChange={() => setIncludeProgress(false)}
                  className="mt-1"
                />
                <div>
                  <div className="text-sm font-semibold">Export without Progress</div>
                  <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                    Exports flashcard content, formatting, media, and cloze cards only.
                  </p>
                </div>
              </label>

              <p className="text-xs" style={{ color: 'var(--rush-on-muted)' }}>
                RUSH categories and deck notes are included automatically. Standard Anki apps ignore RUSH-specific extras.
              </p>
            </div>

            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowApkgOptions(false)}
                className="px-4 py-2 rounded-xl text-sm font-medium"
                style={{ backgroundColor: 'var(--rush-surface-2)' }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={() => {
                  setShowApkgOptions(false);
                  runExport(includeProgress);
                }}
                className="px-4 py-2 rounded-xl text-sm font-semibold"
                style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
              >
                Continue
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

export function ImportView({
  collection,
  onApplyImport,
  onNotify,
}: {
  collection: RushCollection;
  onApplyImport: (next: RushCollection, summary: ImportSummary) => void;
  onNotify: (msg: string) => void;
}) {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [isDragging, setIsDragging] = useState(false);
  const [error, setError] = useState<{ title: string; detail: string } | null>(null);
  const [pendingRush, setPendingRush] = useState<RushFileInspectResult | null>(null);
  const [pendingApkg, setPendingApkg] = useState<ApkgInspectResult | null>(null);
  const [metadataBanner, setMetadataBanner] = useState<string | null>(null);
  const [strategy, setStrategy] = useState<DuplicateStrategy>('SKIP');
  const [includeCategorization, setIncludeCategorization] = useState(true);
  const [isWorking, setIsWorking] = useState(false);
  const [summary, setSummary] = useState<ImportSummary | null>(null);

  const inspectUploadedFile = async (file: File) => {
    setError(null);
    setSummary(null);
    setMetadataBanner(null);
    setPendingRush(null);
    setPendingApkg(null);
    setIsWorking(true);

    try {
      const lower = file.name.toLowerCase();

      if (lower.endsWith('.json')) {
        const text = await file.text();
        const meta = inspectMetadataJsonFile(text);
        const applied = applyMetadataToCollection(collection, meta);
        onApplyImport(applied.nextCollection, {
          decksAdded: 0,
          decksSkipped: 0,
          decksMerged: applied.decksCategorized,
          cardsAdded: 0,
          cardsSkipped: 0,
          categoriesAdded: applied.categoriesAdded,
          notesAdded: 0,
          notesSkipped: 0,
          attachmentsRestored: 0,
          historyRestored: 0,
        });
        const msg = `Read ${meta.categories.length} categor${meta.categories.length === 1 ? 'y' : 'ies'} and instantly categorized ${applied.decksCategorized} deck(s) and ${applied.cardsCategorized} card(s).`;
        setMetadataBanner(msg);
        onNotify(`Categorized ${applied.decksCategorized} deck(s) from ${file.name}`);
        return;
      }

      const buffer = await file.arrayBuffer();

      const isRushExt = lower.endsWith('.rush') || lower.endsWith('.rushfile') || lower.endsWith('.apkj');
      const isApkgExt = lower.endsWith('.apkg');

      if (isRushExt) {
        const result = await inspectRushFileArchive(buffer);
        setIncludeCategorization(true);
        setPendingRush(result);
      } else if (isApkgExt) {
        const result = await inspectApkgArchive(buffer);
        setIncludeCategorization(result.hasCategorizationMetadata);
        setPendingApkg(result);
      } else {
        const detected = await detectRushPackageType(buffer);
        if (detected === 'RUSH') {
          const result = await inspectRushFileArchive(buffer);
          setIncludeCategorization(true);
          setPendingRush(result);
        } else if (detected === 'APKG') {
          const result = await inspectApkgArchive(buffer);
          setIncludeCategorization(result.hasCategorizationMetadata);
          setPendingApkg(result);
        } else {
          setError({
            title: 'Unsupported file format',
            detail: `Selected "${file.name}". Please choose a .rush backup (or legacy .rushfile) or an .apkg Anki package.`,
          });
        }
      }
    } catch (err) {
      if (err instanceof RushFileError) {
        setError({
          title: `Validation failed (${err.code})`,
          detail: err.message,
        });
      } else {
        setError({
          title: 'Could not read archive',
          detail: err instanceof Error ? err.message : 'The selected file could not be opened.',
        });
      }
    } finally {
      setIsWorking(false);
    }
  };

  const handleConfirmImport = async () => {
    const active = pendingRush ?? pendingApkg;
    if (!active) return;
    setIsWorking(true);
    try {
      for (const rec of active.attachments.values()) {
        await saveAttachment(rec);
      }
      const { nextCollection, summary: importSummary } = await applyImportPayloadToCollection({
        existing: collection,
        payload: active.payload,
        strategy,
        includeCategorization,
        attachmentCount: active.attachments.size,
      });
      onApplyImport(nextCollection, importSummary);
      setSummary(importSummary);
      setPendingRush(null);
      setPendingApkg(null);
      onNotify(`Imported ${importSummary.decksAdded} deck(s), ${importSummary.cardsAdded} card(s), ${importSummary.notesAdded} note(s).`);
    } catch (err) {
      setError({
        title: 'Import failed',
        detail: err instanceof Error ? err.message : 'Failed to restore archive contents.',
      });
    } finally {
      setIsWorking(false);
    }
  };

  const pending = pendingRush ?? pendingApkg;

  return (
    <div className="px-4 sm:px-6 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="space-y-1">
        <h1 className="text-2xl font-bold tracking-tight">Import</h1>
        <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
          Restore complete .rush backups (with SHA-256 verification) or import .apkg packages.
        </p>
      </div>

      {/* Dropzone */}
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setIsDragging(true);
        }}
        onDragLeave={() => setIsDragging(false)}
        onDrop={(e) => {
          e.preventDefault();
          setIsDragging(false);
          const file = e.dataTransfer.files?.[0];
          if (file) inspectUploadedFile(file);
        }}
        className="rounded-2xl p-8 text-center border-2 border-dashed transition-colors rush-card space-y-4"
        style={{
          borderColor: isDragging ? 'var(--rush-primary)' : 'var(--rush-border-strong)',
        }}
      >
        <div className="flex justify-center">
          <div
            className="w-12 h-12 rounded-2xl flex items-center justify-center"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
          >
            <Download className="w-6 h-6" />
          </div>
        </div>
        <div className="space-y-1">
          <h2 className="text-base font-semibold">Select a .rush, .apkg, or metadata .json file</h2>
          <p className="text-xs max-w-md mx-auto" style={{ color: 'var(--rush-on-muted)' }}>
            RUSH validates archives and attachments before restoring. Uploading a category metadata JSON file instantly reads and categorizes matching decks.
          </p>
        </div>
        <button
          type="button"
          disabled={isWorking}
          onClick={() => fileInputRef.current?.click()}
          className="min-h-[44px] inline-flex items-center gap-2 px-5 rounded-xl text-sm font-semibold transition-opacity hover:opacity-90 disabled:opacity-50"
          style={{
            backgroundColor: 'var(--rush-primary)',
            color: 'var(--rush-on-primary)',
          }}
        >
          <Download className="w-4 h-4" />
          <span>{isWorking ? 'Validating...' : 'Choose File'}</span>
        </button>
        <input
          ref={fileInputRef}
          type="file"
          accept=".rush,.apkg,.rushfile,.apkj,.json"
          data-testid="import-file-input"
          onChange={(e) => {
            const file = e.target.files?.[0];
            e.target.value = '';
            if (file) inspectUploadedFile(file);
          }}
          className="hidden"
        />
      </div>

      {metadataBanner && (
        <div
          role="status"
          className="rounded-2xl p-4 flex items-start gap-3 bg-emerald-500/10 border border-emerald-500/30"
        >
          <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0 mt-0.5" />
          <div className="space-y-0.5">
            <h3 className="text-sm font-semibold text-emerald-700 dark:text-emerald-300">
              Categories Applied
            </h3>
            <p className="text-xs" style={{ color: 'var(--rush-on-surface)' }}>
              {metadataBanner}
            </p>
          </div>
        </div>
      )}

      {/* Validation error */}
      {error && (
        <div
          role="alert"
          data-testid="import-error-banner"
          className="rounded-2xl p-4 flex items-start gap-3 bg-red-500/10 border border-red-500/30"
        >
          <AlertCircle className="w-5 h-5 text-red-500 shrink-0 mt-0.5" />
          <div className="space-y-1">
            <h3 className="text-sm font-semibold text-red-600 dark:text-red-400">{error.title}</h3>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-surface)' }}>
              {error.detail}
            </p>
          </div>
        </div>
      )}

      {/* Import summary */}
      {summary && (
        <div
          data-testid="import-summary-banner"
          className="rounded-2xl p-5 space-y-2 bg-emerald-500/10 border border-emerald-500/30"
        >
          <div className="flex items-center gap-2 text-emerald-700 dark:text-emerald-300 font-semibold text-sm">
            <CheckCircle2 className="w-5 h-5" />
            <span>Import Complete</span>
          </div>
          <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-surface)' }}>
            Added {summary.decksAdded} deck(s), {summary.cardsAdded} card(s), {summary.categoriesAdded} category(s), {summary.notesAdded} note(s), and restored {summary.attachmentsRestored} file(s).
            {(summary.decksSkipped > 0 || summary.cardsSkipped > 0 || summary.notesSkipped > 0) &&
              ` Skipped ${summary.decksSkipped} duplicate deck(s), ${summary.cardsSkipped} card(s), ${summary.notesSkipped} note(s).`}
          </p>
        </div>
      )}

      {/* Preview / Confirm Import Panel */}
      {pending && (
        <section className="rounded-2xl p-5 rush-card space-y-4" data-testid="import-preview-card">
          <div className="flex items-center gap-3">
            <div
              className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
              style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
            >
              <FileArchive className="w-5 h-5" />
            </div>
            <div>
              <h2 className="text-base font-bold">
                {pendingRush
                  ? `Verified .rush Backup (v${pendingRush.manifest.formatVersion})`
                  : 'APKG Package Ready to Import'}
              </h2>
              <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                {pending.payload.decks.length} decks · {pending.payload.cards.length} cards · {pending.payload.categories.length} categories · {pending.payload.deckNotes.length} notes · {pending.attachments.size} attachments
              </p>
            </div>
          </div>

          {pendingRush && (
            <div className="text-xs tabular-nums p-3 rounded-xl" style={{ backgroundColor: 'var(--rush-surface-2)' }}>
              Card types: {pendingRush.manifest.cardTypeBreakdown.basic} Basic · {pendingRush.manifest.cardTypeBreakdown.cloze} Cloze · {pendingRush.manifest.cardTypeBreakdown.multipleChoice} Multiple Choice · Integrity SHA-256 verified
            </div>
          )}

          {pendingApkg && pendingApkg.hasCategorizationMetadata && (
            <label className="flex items-center gap-2.5 text-sm cursor-pointer select-none">
              <input
                type="checkbox"
                checked={includeCategorization}
                onChange={(e) => setIncludeCategorization(e.target.checked)}
                className="w-4 h-4 accent-current"
              />
              <span>Include RUSH Categorization ({pendingApkg.categoryCount} categories detected)</span>
            </label>
          )}

          <div className="space-y-2">
            <div className="text-xs font-semibold" style={{ color: 'var(--rush-on-muted)' }}>
              Duplicate Handling
            </div>
            <div className="flex flex-wrap gap-2">
              {(
                [
                  { id: 'SKIP', label: 'Skip Duplicates' },
                  { id: 'MERGE', label: 'Merge / Update' },
                  { id: 'KEEP_BOTH', label: 'Keep Both' },
                ] as { id: DuplicateStrategy; label: string }[]
              ).map((opt) => (
                <button
                  key={opt.id}
                  type="button"
                  onClick={() => setStrategy(opt.id)}
                  className="min-h-[38px] px-3.5 rounded-xl text-xs font-medium border"
                  style={{
                    backgroundColor: strategy === opt.id ? 'var(--rush-primary-container)' : 'transparent',
                    color: strategy === opt.id ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                    borderColor: strategy === opt.id ? 'var(--rush-primary)' : 'var(--rush-border)',
                  }}
                >
                  {opt.label}
                </button>
              ))}
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => {
                setPendingRush(null);
                setPendingApkg(null);
              }}
              className="px-4 py-2 rounded-xl text-sm font-medium"
              style={{ backgroundColor: 'var(--rush-surface-2)' }}
            >
              Cancel
            </button>
            <button
              type="button"
              disabled={isWorking}
              onClick={handleConfirmImport}
              data-testid="confirm-import-button"
              className="px-5 py-2 rounded-xl text-sm font-semibold disabled:opacity-50"
              style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
            >
              {isWorking ? 'Restoring...' : 'Import Archive'}
            </button>
          </div>
        </section>
      )}
    </div>
  );
}
