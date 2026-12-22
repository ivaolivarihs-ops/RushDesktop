import React, { useMemo, useRef, useState } from 'react';
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  Cloud,
  FileArchive,
  FolderSync,
  HardDriveUpload,
  RefreshCw,
  ShieldCheck,
  Smartphone,
  Upload,
} from 'lucide-react';
import type { RushCollection } from '../types/rush';
import {
  buildManualBackupFilename,
  downloadDriveFileBytes,
  ensureRushDriveHierarchy,
  listDriveBackupFiles,
  parseGoogleDriveFolderId,
  ROLLING_SYNC_FILENAME,
  RUSH_BACKUPS_FOLDER_NAME,
  RUSH_ROOT_FOLDER_NAME,
  RUSH_SYNC_FOLDER_NAME,
  uploadManualBackupFile,
  uploadStagedRushSync,
  type DriveBackupFile,
} from '../utils/googleDriveClient';
import {
  buildRushFileArchive,
  inspectRushFileArchive,
  RushFileError,
} from '../utils/rushfileEngine';
import { readAttachment, saveAttachment, triggerFileDownload } from '../utils/storage';
import {
  computeCollectionContentDigest,
  createBaseSnapshot,
  diffAndMergeCollections,
  type PersistedSyncMetadata,
  type SyncMergeResult,
  type SyncState,
} from '../utils/syncEngine';

interface SyncCenterViewProps {
  collection: RushCollection;
  syncMeta: PersistedSyncMetadata;
  syncState: SyncState;
  accessToken: string;
  onAccessTokenChange: (token: string) => void;
  onUpdateSyncMeta: (updater: (prev: PersistedSyncMetadata) => PersistedSyncMetadata) => void;
  onSetSyncState: (state: SyncState) => void;
  onApplyMergedCollection: (next: RushCollection, message: string) => void;
  onConflictDetected: (result: SyncMergeResult, onAfterResolve?: (merged: RushCollection) => Promise<void>) => void;
  onNotify: (msg: string) => void;
}

export function SyncCenterView({
  collection,
  syncMeta,
  syncState,
  accessToken,
  onAccessTokenChange,
  onUpdateSyncMeta,
  onSetSyncState,
  onApplyMergedCollection,
  onConflictDetected,
  onNotify,
}: SyncCenterViewProps) {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [folderInput, setFolderInput] = useState(syncMeta.folderUrl || syncMeta.folderId || '');
  const [busy, setBusy] = useState(false);
  const [backups, setBackups] = useState<DriveBackupFile[]>([]);
  const [backupsExpanded, setBackupsExpanded] = useState(false);
  const [driveExpanded, setDriveExpanded] = useState(true);
  const [localError, setLocalError] = useState<string | null>(null);
  const [lastSummary, setLastSummary] = useState<string | null>(null);

  const isConnected = Boolean(syncMeta.syncFolderId && accessToken.trim());

  const statsLabel = useMemo(() => {
    const activeDecks = collection.decks.filter((d) => !d.deletedAt).length;
    const activeCards = collection.cards.filter((c) => !c.deletedAt).length;
    const activeCats = collection.categories.filter((c) => !c.deletedAt).length;
    const activeNotes = collection.deckNotes.filter((n) => !n.deletedAt).length;
    return `${activeDecks} decks · ${activeCards} cards · ${activeCats} categories · ${activeNotes} notes · ${collection.reviewHistory.length} reviews`;
  }, [collection]);

  const toRushCollectionFromPayload = (
    payload: Awaited<ReturnType<typeof inspectRushFileArchive>>['payload'],
  ): RushCollection => ({
    categories: payload.categories,
    decks: payload.decks,
    cards: payload.cards,
    cardImages: payload.cardImages,
    reviewHistory: payload.reviewHistory,
    deckNotes: payload.deckNotes,
    settings: collection.settings,
    fsrsParameterSets: payload.fsrsParameterSets,
    ...(payload.settings ? { androidSettings: payload.settings } : {}),
    ...(payload.diagnosticAssessments ? { diagnosticAssessments: payload.diagnosticAssessments } : {}),
    ...(payload.diagnosticQuestionResults ? { diagnosticQuestionResults: payload.diagnosticQuestionResults } : {}),
    ...(payload.cramSessions ? { cramSessions: payload.cramSessions } : {}),
    ...(payload.cramQuestionStates ? { cramQuestionStates: payload.cramQuestionStates } : {}),
    ...(payload.activityLogs ? { activityLogs: payload.activityLogs } : {}),
  });

  const handleConnectDrive = async () => {
    setLocalError(null);
    if (!accessToken.trim()) {
      setLocalError('Paste a valid Google Drive OAuth access token (drive.file / drive scope) to connect.');
      return;
    }
    setBusy(true);
    try {
      const parsedId = folderInput.trim() ? parseGoogleDriveFolderId(folderInput) : null;
      if (folderInput.trim() && !parsedId) {
        throw new Error('Could not find a valid Google Drive folder ID in the pasted link.');
      }
      const hierarchy = await ensureRushDriveHierarchy(parsedId, accessToken.trim());
      onUpdateSyncMeta((prev) => ({
        ...prev,
        folderId: hierarchy.rootFolder.id,
        folderName: hierarchy.rootFolder.name,
        folderUrl: `https://drive.google.com/drive/folders/${hierarchy.rootFolder.id}`,
        rootFolderId: hierarchy.rootFolder.id,
        syncFolderId: hierarchy.syncFolder.id,
        backupsFolderId: hierarchy.backupsFolder.id,
        lastError: null,
      }));
      await refreshBackupList(hierarchy.syncFolder.id, hierarchy.backupsFolder.id, accessToken.trim());
      onSetSyncState('SYNCED');
      onNotify(`Connected to ${RUSH_ROOT_FOLDER_NAME}/${RUSH_SYNC_FOLDER_NAME} & ${RUSH_BACKUPS_FOLDER_NAME}`);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed to connect Google Drive folder.';
      setLocalError(msg);
      onSetSyncState('ERROR');
    } finally {
      setBusy(false);
    }
  };

  const refreshBackupList = async (syncFolderId: string, backupsFolderId: string, token: string) => {
    const [syncFiles, manualFiles] = await Promise.all([
      listDriveBackupFiles(syncFolderId, token, 'SYNC'),
      listDriveBackupFiles(backupsFolderId, token, 'BACKUPS'),
    ]);
    const combined = [...manualFiles, ...syncFiles].sort((a, b) => b.modifiedAtMs - a.modifiedAtMs);
    setBackups(combined);
    return { syncFiles, manualFiles };
  };

  const uploadFinalMergedToDrive = async (target: RushCollection, existingFileId: string | null) => {
    if (!syncMeta.syncFolderId || !accessToken.trim()) return;
    const digest = await computeCollectionContentDigest(target);
    if (digest === syncMeta.lastUploadedDigest && !syncMeta.checkpoint) {
      setLastSummary('Already up to date — skipped redundant full upload.');
      onSetSyncState('SYNCED');
      return;
    }

    onUpdateSyncMeta((prev) => ({
      ...prev,
      checkpoint: {
        operation: 'UPLOAD_SYNC',
        stage: 'PREPARING',
        targetFileId: existingFileId,
        expectedDigest: digest,
        startedAt: Date.now(),
        attemptCount: (prev.checkpoint?.attemptCount ?? 0) + 1,
        lastError: null,
      },
    }));

    const { blobBytes } = await buildRushFileArchive({
      collection: target,
      deckIds: null,
      includeProgress: true,
      readAttachment,
    });

    const uploadRes = await uploadStagedRushSync({
      syncFolderId: syncMeta.syncFolderId,
      existingSyncFileId: existingFileId,
      bytes: blobBytes,
      accessToken: accessToken.trim(),
      onStage: (stage, stagingFileId) => {
        onUpdateSyncMeta((prev) => ({
          ...prev,
          checkpoint: prev.checkpoint
            ? { ...prev.checkpoint, stage, stagingFileId: stagingFileId ?? null }
            : null,
        }));
      },
    });

    const baseSnapshot = await createBaseSnapshot(target);
    onUpdateSyncMeta((prev) => ({
      ...prev,
      syncFileId: uploadRes.fileId,
      lastSyncedAt: Date.now(),
      lastUploadedDigest: digest,
      pendingChanges: false,
      lastError: null,
      checkpoint: null,
      baseSnapshot,
    }));
    onSetSyncState('SYNCED');
  };

  const handleSyncNow = async () => {
    if (!syncMeta.syncFolderId || !syncMeta.backupsFolderId || !accessToken.trim()) {
      setLocalError('Connect your Google Drive account and folder first.');
      return;
    }
    setLocalError(null);
    setBusy(true);
    onSetSyncState('SYNCING');
    try {
      const { syncFiles } = await refreshBackupList(
        syncMeta.syncFolderId,
        syncMeta.backupsFolderId,
        accessToken.trim(),
      );
      const remoteSyncFile =
        syncFiles.find((f) => f.name.toLowerCase() === ROLLING_SYNC_FILENAME) ??
        syncFiles.find((f) => f.id === syncMeta.syncFileId) ??
        null;

      if (!remoteSyncFile) {
        await uploadFinalMergedToDrive(collection, syncMeta.syncFileId);
        setLastSummary(`Uploaded initial ${ROLLING_SYNC_FILENAME} to ${RUSH_ROOT_FOLDER_NAME}/${RUSH_SYNC_FOLDER_NAME}.`);
        onNotify('Initial Google Drive sync completed');
        return;
      }

      const remoteBytes = await downloadDriveFileBytes(remoteSyncFile.id, accessToken.trim());
      const inspected = await inspectRushFileArchive(remoteBytes);
      for (const att of inspected.attachments.values()) {
        await saveAttachment(att);
      }

      const remoteCollection = toRushCollectionFromPayload(inspected.payload);
      const mergeResult = diffAndMergeCollections({
        baseSnapshot: syncMeta.baseSnapshot,
        local: collection,
        remote: remoteCollection,
      });

      if (mergeResult.conflicts.length > 0) {
        onSetSyncState('CONFLICT');
        onConflictDetected(mergeResult, async (resolved) => {
          await uploadFinalMergedToDrive(resolved, remoteSyncFile.id);
          setLastSummary('Resolved conflicts and synchronized with Google Drive.');
        });
        return;
      }

      const merged = mergeResult.autoMergedCollection;
      await uploadFinalMergedToDrive(merged, remoteSyncFile.id);
      onApplyMergedCollection(
        merged,
        `Synced: ${mergeResult.stats.autoMergedDecks} deck(s), ${mergeResult.stats.autoMergedCards} card(s), ${mergeResult.stats.reviewsMerged} review(s) merged.`,
      );
      setLastSummary(
        `Synchronized safely (${mergeResult.stats.autoMergedDecks} decks, ${mergeResult.stats.autoMergedCards} cards, ${mergeResult.stats.reviewsMerged} reviews merged, ${mergeResult.stats.fsrsReplayedCards} FSRS-6 replays).`,
      );
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Synchronization failed.';
      setLocalError(msg);
      onUpdateSyncMeta((prev) => ({
        ...prev,
        pendingChanges: true,
        lastError: msg,
        checkpoint: prev.checkpoint ? { ...prev.checkpoint, lastError: msg } : null,
      }));
      onSetSyncState('ERROR');
    } finally {
      setBusy(false);
    }
  };

  const handleCreateManualBackup = async () => {
    if (!syncMeta.backupsFolderId || !accessToken.trim()) return;
    setLocalError(null);
    setBusy(true);
    try {
      const { blobBytes } = await buildRushFileArchive({
        collection,
        deckIds: null,
        includeProgress: true,
        readAttachment,
      });
      const existingNames = new Set(backups.map((b) => b.name));
      const fileName = buildManualBackupFilename(Date.now(), existingNames, 'rush');
      await uploadManualBackupFile({
        backupsFolderId: syncMeta.backupsFolderId,
        fileName,
        bytes: blobBytes,
        accessToken: accessToken.trim(),
      });
      onUpdateSyncMeta((prev) => ({ ...prev, lastSuccessfulBackupAt: Date.now() }));
      if (syncMeta.syncFolderId) {
        await refreshBackupList(syncMeta.syncFolderId, syncMeta.backupsFolderId, accessToken.trim());
      }
      setLastSummary(`Saved manual snapshot "${fileName}" in ${RUSH_ROOT_FOLDER_NAME}/${RUSH_BACKUPS_FOLDER_NAME}.`);
      onNotify(`Backup saved: ${fileName}`);
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Manual backup failed.');
    } finally {
      setBusy(false);
    }
  };

  const handleRestoreDriveFile = async (file: DriveBackupFile) => {
    setLocalError(null);
    setBusy(true);
    try {
      const bytes = await downloadDriveFileBytes(file.id, accessToken.trim());
      const inspected = await inspectRushFileArchive(bytes);
      for (const att of inspected.attachments.values()) {
        await saveAttachment(att);
      }
      const remoteCollection = toRushCollectionFromPayload(inspected.payload);
      const mergeResult = diffAndMergeCollections({
        baseSnapshot: syncMeta.baseSnapshot,
        local: collection,
        remote: remoteCollection,
      });
      if (mergeResult.conflicts.length > 0) {
        onSetSyncState('CONFLICT');
        onConflictDetected(mergeResult);
      } else {
        const snap = await createBaseSnapshot(mergeResult.autoMergedCollection);
        onUpdateSyncMeta((prev) => ({ ...prev, baseSnapshot: snap, lastSyncedAt: Date.now() }));
        onApplyMergedCollection(mergeResult.autoMergedCollection, `Merged backup "${file.name}"`);
      }
    } catch (err) {
      setLocalError(err instanceof Error ? err.message : 'Could not restore backup file.');
    } finally {
      setBusy(false);
    }
  };

  const handleLocalCompareFile = async (file: File) => {
    setLocalError(null);
    setBusy(true);
    try {
      const buf = await file.arrayBuffer();
      const inspected = await inspectRushFileArchive(buf);
      for (const att of inspected.attachments.values()) {
        await saveAttachment(att);
      }
      const remoteCollection = toRushCollectionFromPayload(inspected.payload);
      const mergeResult = diffAndMergeCollections({
        baseSnapshot: syncMeta.baseSnapshot,
        local: collection,
        remote: remoteCollection,
      });

      if (mergeResult.conflicts.length > 0) {
        onSetSyncState('CONFLICT');
        onConflictDetected(mergeResult, async (resolved) => {
          const snap = await createBaseSnapshot(resolved);
          onUpdateSyncMeta((prev) => ({
            ...prev,
            baseSnapshot: snap,
            lastSyncedAt: Date.now(),
            pendingChanges: false,
          }));
          onSetSyncState('SYNCED');
        });
        return;
      }

      const snap = await createBaseSnapshot(mergeResult.autoMergedCollection);
      onUpdateSyncMeta((prev) => ({ ...prev, baseSnapshot: snap, lastSyncedAt: Date.now(), pendingChanges: false }));
      onSetSyncState('SYNCED');
      onApplyMergedCollection(
        mergeResult.autoMergedCollection,
        `Merged Android archive "${file.name}" with zero conflicts.`,
      );
      setLastSummary(
        `Merged "${file.name}" (v${inspected.manifest.formatVersion}): +${mergeResult.stats.autoMergedDecks} deck(s), +${mergeResult.stats.autoMergedCards} card(s), +${mergeResult.stats.reviewsMerged} review(s), ${mergeResult.stats.fsrsReplayedCards} card(s) replayed with FSRS-6.`,
      );
    } catch (err) {
      if (err instanceof RushFileError) {
        setLocalError(`${err.code}: ${err.message}`);
      } else {
        setLocalError(err instanceof Error ? err.message : 'Failed to inspect .rush archive.');
      }
    } finally {
      setBusy(false);
    }
  };

  const handleExportSyncArchive = async () => {
    setBusy(true);
    try {
      const { blobBytes } = await buildRushFileArchive({
        collection,
        deckIds: null,
        includeProgress: true,
        readAttachment,
      });
      triggerFileDownload(blobBytes, ROLLING_SYNC_FILENAME, 'application/octet-stream');
      onNotify(`Exported ${ROLLING_SYNC_FILENAME}`);
    } catch {
      setLocalError('Failed to generate sync archive.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="px-4 sm:px-6 py-6 max-w-4xl mx-auto space-y-5 pb-24">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-1">
          <h1 className="text-2xl font-bold tracking-tight">Sync &amp; Backup</h1>
          <p className="text-sm" style={{ color: 'var(--rush-on-muted)' }}>
            Shared Android &amp; Windows PC synchronization using native <span className="font-mono">.rush</span> archives inside <span className="font-mono">{RUSH_ROOT_FOLDER_NAME}/{RUSH_SYNC_FOLDER_NAME}</span>.
          </p>
        </div>
        <span
          className="px-3 py-1.5 rounded-xl text-xs font-semibold border"
          style={{
            borderColor:
              syncState === 'CONFLICT'
                ? '#f59e0b'
                : syncState === 'ERROR'
                  ? '#dc2626'
                  : syncState === 'SYNCED'
                    ? '#16a34a'
                    : 'var(--rush-border)',
            backgroundColor: 'var(--rush-surface)',
          }}
        >
          {syncState === 'SYNCING'
            ? 'Syncing…'
            : syncState === 'SYNCED'
              ? 'Synchronized'
              : syncState === 'CONFLICT'
                ? 'Conflict Detected'
                : syncState === 'PENDING'
                  ? 'Waiting to Sync'
                  : syncState === 'ERROR'
                    ? 'Sync Error'
                    : 'Saved Locally'}
        </span>
      </div>

      {/* Resumable interrupted sync notice */}
      {syncMeta.checkpoint && (
        <div
          className="rounded-2xl p-4 border flex flex-wrap items-center justify-between gap-3"
          style={{ borderColor: '#f59e0b', backgroundColor: 'rgba(217, 119, 6, 0.12)' }}
        >
          <div className="text-xs space-y-0.5">
            <div className="font-semibold">Previous sync interrupted ({syncMeta.checkpoint.stage})</div>
            <div style={{ color: 'var(--rush-on-muted)' }}>
              Attempt #{syncMeta.checkpoint.attemptCount} stopped before completion. Your local collection is intact and ready to resume safely.
            </div>
          </div>
          <button
            type="button"
            disabled={busy || !isConnected}
            onClick={handleSyncNow}
            className="min-h-[38px] px-4 rounded-xl text-xs font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            Resume Sync
          </button>
        </div>
      )}

      {localError && (
        <div
          role="alert"
          className="rounded-2xl p-4 flex items-start gap-3 bg-red-500/10 border border-red-500/30 text-sm"
        >
          <AlertCircle className="w-5 h-5 text-red-500 shrink-0 mt-0.5" />
          <span>{localError}</span>
        </div>
      )}

      {lastSummary && (
        <div className="rounded-2xl p-4 flex items-start gap-3 bg-emerald-500/10 border border-emerald-500/30 text-sm">
          <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0 mt-0.5" />
          <span>{lastSummary}</span>
        </div>
      )}

      {/* Local library digest */}
      <section className="rounded-2xl p-5 rush-card space-y-2">
        <div className="flex items-center gap-2.5 text-sm font-semibold">
          <ShieldCheck className="w-4 h-4" style={{ color: 'var(--rush-primary)' }} />
          <span>Local Collection Ready for Cross-Device Sync</span>
        </div>
        <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
          {statsLabel}
        </p>
        {syncMeta.lastSyncedAt && (
          <p className="text-xs tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
            Last synced: {new Date(syncMeta.lastSyncedAt).toLocaleString()}
          </p>
        )}
      </section>

      {/* Google Drive Cloud Sync (Collapsible, exact Android folder layout) */}
      <section className="rounded-2xl p-5 rush-card">
        <button
          type="button"
          onClick={() => setDriveExpanded((prev) => !prev)}
          aria-expanded={driveExpanded}
          aria-controls="gdrive-sync-panel"
          className="w-full flex items-center justify-between gap-3 text-left cursor-pointer"
        >
          <div className="flex items-center gap-3 min-w-0">
            <Cloud className="w-5 h-5 shrink-0" style={{ color: 'var(--rush-primary)' }} />
            <div className="min-w-0">
              <h2 className="text-base font-semibold">Google Drive Synchronization</h2>
              <p className="text-xs truncate" style={{ color: 'var(--rush-on-muted)' }}>
                {driveExpanded ? (
                  <>
                    Uses the exact same <span className="font-mono">{RUSH_ROOT_FOLDER_NAME}/{RUSH_SYNC_FOLDER_NAME}/{ROLLING_SYNC_FILENAME}</span> and <span className="font-mono">{RUSH_ROOT_FOLDER_NAME}/{RUSH_BACKUPS_FOLDER_NAME}</span> folders as RUSH Android.
                  </>
                ) : (
                  `${isConnected ? 'Connected' : 'Not connected'} · Auto-sync ${syncMeta.autoSyncEnabled ? 'on' : 'off'}`
                )}
              </p>
            </div>
          </div>
          <ChevronDown
            className={`w-5 h-5 shrink-0 transition-transform duration-300 ease-in-out ${
              driveExpanded ? 'rotate-180' : 'rotate-0'
            }`}
            style={{ color: 'var(--rush-on-muted)' }}
          />
        </button>

        <div
          id="gdrive-sync-panel"
          className={`grid transition-[grid-template-rows,opacity,margin] duration-300 ease-in-out ${
            driveExpanded
              ? 'grid-rows-[1fr] opacity-100 mt-4'
              : 'grid-rows-[0fr] opacity-0 mt-0'
          }`}
        >
          <div className="overflow-hidden space-y-4 pb-0.5">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <div className="space-y-1">
                <label htmlFor="gdrive-folder-input" className="text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
                  Google Drive Folder URL or ID (optional — defaults to &ldquo;RUSH&rdquo;)
                </label>
                <input
                  id="gdrive-folder-input"
                  type="text"
                  tabIndex={driveExpanded ? 0 : -1}
                  value={folderInput}
                  onChange={(e) => setFolderInput(e.target.value)}
                  placeholder="https://drive.google.com/drive/folders/..."
                  className="w-full px-3.5 py-2 rounded-xl border bg-transparent text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                />
              </div>

              <div className="space-y-1">
                <label htmlFor="gdrive-token-input" className="text-xs font-medium" style={{ color: 'var(--rush-on-muted)' }}>
                  OAuth Access Token (stored in memory only)
                </label>
                <input
                  id="gdrive-token-input"
                  type="password"
                  tabIndex={driveExpanded ? 0 : -1}
                  value={accessToken}
                  onChange={(e) => onAccessTokenChange(e.target.value)}
                  placeholder="Bearer token from Google OAuth"
                  className="w-full px-3.5 py-2 rounded-xl border bg-transparent text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                />
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
              <label className="flex items-center gap-2 text-sm cursor-pointer select-none">
                <input
                  type="checkbox"
                  tabIndex={driveExpanded ? 0 : -1}
                  checked={syncMeta.autoSyncEnabled}
                  onChange={(e) =>
                    onUpdateSyncMeta((prev) => ({ ...prev, autoSyncEnabled: e.target.checked }))
                  }
                  className="w-4 h-4 accent-current"
                />
                <span>Auto-sync changes when online</span>
              </label>

              <div className="flex flex-wrap gap-2">
                <button
                  type="button"
                  disabled={busy}
                  tabIndex={driveExpanded ? 0 : -1}
                  onClick={handleConnectDrive}
                  className="min-h-[40px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-medium border"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                >
                  <FolderSync className="w-4 h-4" />
                  <span>{isConnected ? 'Reconnect Folder' : 'Connect Drive'}</span>
                </button>

                <button
                  type="button"
                  disabled={busy || !isConnected}
                  tabIndex={driveExpanded ? 0 : -1}
                  onClick={handleCreateManualBackup}
                  className="min-h-[40px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-medium border disabled:opacity-50"
                  style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                >
                  <HardDriveUpload className="w-4 h-4" />
                  <span>Backup Snapshot</span>
                </button>

                <button
                  type="button"
                  disabled={busy || !isConnected}
                  tabIndex={driveExpanded ? 0 : -1}
                  onClick={handleSyncNow}
                  className="min-h-[40px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-semibold disabled:opacity-50"
                  style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
                >
                  <RefreshCw className={`w-4 h-4 ${busy ? 'animate-spin' : ''}`} />
                  <span>Sync Now</span>
                </button>
              </div>
            </div>

            {backups.length > 0 && (
              <div className="border-t pt-3 space-y-2" style={{ borderColor: 'var(--rush-border)' }}>
                <button
                  type="button"
                  tabIndex={driveExpanded ? 0 : -1}
                  onClick={() => setBackupsExpanded((v) => !v)}
                  className="text-xs font-semibold flex items-center gap-2"
                  style={{ color: 'var(--rush-on-muted)' }}
                >
                  <span>{backupsExpanded ? 'Hide' : 'Show'} Available Drive Backups ({backups.length})</span>
                </button>
                {backupsExpanded && (
                  <div className="space-y-1.5 max-h-60 overflow-y-auto">
                    {backups.map((b) => (
                      <div
                        key={b.id}
                        className="flex items-center justify-between gap-3 p-3 rounded-xl border text-xs"
                        style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
                      >
                        <div className="min-w-0">
                          <div className="font-semibold truncate">{b.name}</div>
                          <div style={{ color: 'var(--rush-on-muted)' }}>
                            {b.folderRole === 'SYNC' ? 'RUSH/Sync' : 'RUSH/Backups'} · {new Date(b.modifiedAtMs).toLocaleString()} · {Math.max(1, Math.round(b.sizeBytes / 1024))} KB
                          </div>
                        </div>
                        <button
                          type="button"
                          disabled={busy}
                          tabIndex={driveExpanded ? 0 : -1}
                          onClick={() => handleRestoreDriveFile(b)}
                          className="px-3 py-1.5 rounded-lg text-xs font-semibold border shrink-0"
                          style={{ borderColor: 'var(--rush-border)' }}
                        >
                          Merge / Restore
                        </button>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            )}
          </div>
        </div>
      </section>

      {/* Direct Android <-> PC smart merge tool */}
      <section className="rounded-2xl p-5 rush-card space-y-4">
        <div className="flex items-start gap-3">
          <div
            className="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-primary)' }}
          >
            <FileArchive className="w-5 h-5" />
          </div>
          <div className="min-w-0 space-y-1">
            <h2 className="text-base font-semibold">Direct Android .rush Smart Merge</h2>
            <p className="text-xs leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
              Test or perform cross-device synchronization directly with any <span className="font-mono">.rush</span> archive (v1–v4) exported from Android. Non-conflicting changes merge automatically, reviews replay via FSRS-6, and overlapping edits open the Conflict Resolution dialog.
            </p>
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            disabled={busy}
            onClick={() => fileInputRef.current?.click()}
            data-testid="sync-compare-android-file-button"
            className="min-h-[42px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-semibold"
            style={{ backgroundColor: 'var(--rush-primary)', color: 'var(--rush-on-primary)' }}
          >
            <Smartphone className="w-4 h-4" />
            <span>Sync with Android .rush File</span>
          </button>

          <button
            type="button"
            disabled={busy}
            onClick={handleExportSyncArchive}
            className="min-h-[42px] inline-flex items-center gap-2 px-4 rounded-xl text-sm font-medium border"
            style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)' }}
          >
            <Upload className="w-4 h-4" />
            <span>Export {ROLLING_SYNC_FILENAME}</span>
          </button>

          <input
            ref={fileInputRef}
            type="file"
            accept=".rush,.rushfile,.apkj"
            className="hidden"
            onChange={(e) => {
              const f = e.target.files?.[0];
              e.target.value = '';
              if (f) handleLocalCompareFile(f);
            }}
          />
        </div>
      </section>
    </div>
  );
}
