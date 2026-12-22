import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Activity,
  BarChart3,
  Clock,
  Cloud,
  CloudOff,
  Download,
  FolderTree,
  Home,
  LayoutGrid,
  RefreshCw,
  Search,
  Settings,
  Star,
  Trash2,
  Upload,
} from 'lucide-react';
import { createSeedData } from './data/seedData';
import { applyThemeToDocument, getThemeByKey } from './data/themes';
import {
  type AppSettings,
  type CategoryEntity,
  type CramDifficulty,
  type DeckEntity,
  type DeckNoteEntity,
  type ReviewRating,
  type ReviewType,
  type Route,
  type RushCollection,
  type RushThemeKey,
  type StudyCardFilter,
} from './types/rush';
import {
  applyUndoAction,
  createActionHistoryState,
  pushActionHistory,
  type ActionHistoryState,
  type UndoAction,
} from './utils/actionHistory';
import {
  createInitialUpdateSnapshot,
  GITHUB_RELEASES_API_URL,
  GITHUB_RELEASES_URL,
  parseGitHubReleasePayload,
  type AppUpdateSnapshot,
} from './utils/appUpdater';
import { isWeeklyDiagnosticDue, type DiagnosticReport } from './utils/diagnosticEngine';
import {
  getActiveFsrsParameterSet,
  scheduleCardFsrs6,
} from './utils/fsrsScheduler';
import { inspectRushFileArchive } from './utils/rushfileEngine';
import { createUuid } from './utils/sha256';
import {
  loadCollectionFromStorageAsync,
  saveAttachment,
  saveCollectionToStorage,
} from './utils/storage';
import {
  resolveSchedulingSettings,
  resolveStudyTimerPreferences,
  TIMER_BOUNDS,
  upsertTimerAndroidSettings,
} from './utils/studyTimer';
import {
  applyConflictResolutions,
  createBaseSnapshot,
  diffAndMergeCollections,
  loadSyncMetadata,
  saveSyncMetadata,
  type PersistedSyncMetadata,
  type SyncMergeResult,
  type SyncResolutionChoice,
  type SyncState,
} from './utils/syncEngine';
import { DeckDetailView } from './components/DeckDetailView';
import { DeckNotesView } from './components/DeckNotesView';
import {
  collectDescendantDeckIds,
  DestinationPickerModal,
  resolveUniqueDeckTitle,
} from './components/DestinationPickerModal';
import { DiagnosticView } from './components/DiagnosticView';
import { ExportView, ImportView } from './components/ExportImportViews';
import {
  AllDecksView,
  FavoritesView,
  RecentlyStudiedView,
  TrashView,
} from './components/LibraryViews';
import { ReviewerView } from './components/ReviewerView';
import { RushBrandIcon } from './components/RushSurface';
import {
  CategoriesView,
  HomeView,
  SearchView,
  SettingsView,
} from './components/SecondaryViews';
import { StatisticsView } from './components/StatisticsView';
import { SyncCenterView } from './components/SyncCenterView';
import { SyncConflictDialog } from './components/SyncConflictDialog';

interface PendingConflictState {
  result: SyncMergeResult;
  onAfterResolve?: (merged: RushCollection) => Promise<void>;
}

export default function App() {
  const [collection, setCollection] = useState<RushCollection | null>(null);
  const [route, setRoute] = useState<Route>({ name: 'home' });
  const [toast, setToast] = useState<string | null>(null);
  const [updateSnapshot, setUpdateSnapshot] = useState<AppUpdateSnapshot>(() =>
    createInitialUpdateSnapshot('2.2.0'),
  );
  const [showCreateDeck, setShowCreateDeck] = useState(false);
  const [newDeckTitle, setNewDeckTitle] = useState('');
  const [newDeckDesc, setNewDeckDesc] = useState('');
  const [newDeckProgramId, setNewDeckProgramId] = useState('');
  const [newDeckCourseId, setNewDeckCourseId] = useState('');

  // Multi-selection, clipboard-based move workflow, and bulk confirmation dialogs
  const [selectedDeckIds, setSelectedDeckIds] = useState<string[]>([]);
  const [selectedCardIds, setSelectedCardIds] = useState<string[]>([]);
  const [clipboard, setClipboard] = useState<{
    kind: 'decks' | 'cards';
    ids: string[];
    sourceDeckId?: string;
  } | null>(null);
  const [moveDialog, setMoveDialog] = useState<{
    kind: 'decks' | 'cards';
    ids: string[];
    fromClipboard?: boolean;
  } | null>(null);
  const [deleteConfirm, setDeleteConfirm] = useState<{
    kind: 'decks' | 'cards';
    ids: string[];
  } | null>(null);

  // Action-based Undo / Redo command history (never reverts unrelated review logs or sync state)
  const historyRef = useRef<ActionHistoryState>(createActionHistoryState());
  const [historyMeta, setHistoryMeta] = useState<{
    pastCount: number;
    futureCount: number;
    nextUndoLabel: string | null;
    nextRedoLabel: string | null;
  }>({ pastCount: 0, futureCount: 0, nextUndoLabel: null, nextRedoLabel: null });

  // Cross-device sync state (persisted metadata, access token kept in memory only)
  const [syncMeta, setSyncMeta] = useState<PersistedSyncMetadata>(() => loadSyncMetadata());
  const [syncState, setSyncState] = useState<SyncState>(() =>
    syncMeta.pendingChanges ? 'PENDING' : syncMeta.lastSyncedAt ? 'SYNCED' : 'SAVED',
  );
  const [driveAccessToken, setDriveAccessToken] = useState('');
  const [pendingConflict, setPendingConflict] = useState<PendingConflictState | null>(null);
  const collectionRef = useRef<RushCollection | null>(null);
  collectionRef.current = collection;

  const notify = useCallback((msg: string) => {
    setToast(msg);
  }, []);

  useEffect(() => {
    if (!toast) return;
    const t = setTimeout(() => setToast(null), 3200);
    return () => clearTimeout(t);
  }, [toast]);

  // Clear card selection whenever navigating to a different deck or leaving deck detail view
  const activeDeckRouteId = route.name === 'deck' ? route.deckId : null;
  useEffect(() => {
    setSelectedCardIds([]);
  }, [activeDeckRouteId]);

  const updateSyncMeta = useCallback((updater: (prev: PersistedSyncMetadata) => PersistedSyncMetadata) => {
    setSyncMeta((prev) => {
      const next = updater(prev);
      saveSyncMetadata(next);
      return next;
    });
  }, []);

  const syncHistoryMeta = useCallback(() => {
    const h = historyRef.current;
    setHistoryMeta({
      pastCount: h.undoStack.length,
      futureCount: h.redoStack.length,
      nextUndoLabel: h.undoStack.length > 0 ? h.undoStack[h.undoStack.length - 1].label : null,
      nextRedoLabel: h.redoStack.length > 0 ? h.redoStack[0].label : null,
    });
  }, []);

  const commit = useCallback(
    (
      updater: (prev: RushCollection) => RushCollection,
      options?: { markPendingSync?: boolean },
    ) => {
      const markPendingSync = options?.markPendingSync ?? true;

      setCollection((prev) => {
        if (!prev) return prev;
        const next = updater(prev);
        if (next === prev) return prev;
        saveCollectionToStorage(next);
        return next;
      });
      if (markPendingSync) {
        setSyncState((prev) => (prev === 'CONFLICT' ? 'CONFLICT' : 'PENDING'));
        updateSyncMeta((prev) => ({ ...prev, pendingChanges: true }));
      }
    },
    [updateSyncMeta],
  );

  const executeUndoableAction = useCallback(
    (action: UndoAction) => {
      historyRef.current = pushActionHistory(historyRef.current, action);
      syncHistoryMeta();
      commit((prev) => applyUndoAction(prev, action, 'redo'), { markPendingSync: true });
    },
    [commit, syncHistoryMeta],
  );

  const handleUndo = useCallback(() => {
    const h = historyRef.current;
    if (h.undoStack.length === 0) return;
    const action = h.undoStack[h.undoStack.length - 1];
    historyRef.current = {
      undoStack: h.undoStack.slice(0, -1),
      redoStack: [action, ...h.redoStack],
    };
    syncHistoryMeta();
    commit((prev) => applyUndoAction(prev, action, 'undo'), { markPendingSync: true });
    notify(`Undid: ${action.label}`);
  }, [commit, notify, syncHistoryMeta]);

  const handleRedo = useCallback(() => {
    const h = historyRef.current;
    if (h.redoStack.length === 0) return;
    const action = h.redoStack[0];
    historyRef.current = {
      undoStack: [...h.undoStack, action],
      redoStack: h.redoStack.slice(1),
    };
    syncHistoryMeta();
    commit((prev) => applyUndoAction(prev, action, 'redo'), { markPendingSync: true });
    notify(`Redid: ${action.label}`);
  }, [commit, notify, syncHistoryMeta]);

  // Bootstrap collection from Windows desktop filesystem (Electron) or localStorage + IndexedDB
  useEffect(() => {
    let active = true;
    async function init() {
      const saved = await loadCollectionFromStorageAsync();
      if (saved) {
        if (active) {
          setCollection(saved);
          applyThemeToDocument(getThemeByKey(saved.settings.themeKey));
        }
        return;
      }
      const seeded = await createSeedData();
      for (const att of seeded.attachments) {
        await saveAttachment(att);
      }
      saveCollectionToStorage(seeded.collection);
      if (active) {
        setCollection(seeded.collection);
        applyThemeToDocument(getThemeByKey(seeded.collection.settings.themeKey));
      }
    }
    init();
    return () => {
      active = false;
    };
  }, []);

  // Subscribe to Electron differential auto-updater events & Help menu navigation
  useEffect(() => {
    if (typeof window === 'undefined' || !window.rushDesktop?.isDesktop) return;
    let active = true;
    window.rushDesktop
      .getUpdateState?.()
      .then((snap) => {
        if (active && snap) setUpdateSnapshot(snap);
      })
      .catch(() => {});
    const unsubStatus = window.rushDesktop.onUpdateStatus?.((snap) => {
      if (active && snap) setUpdateSnapshot(snap);
    });
    const unsubNav = window.rushDesktop.onNavigateSettingsUpdates?.(() => {
      if (active) setRoute({ name: 'settings' });
    });
    return () => {
      active = false;
      unsubStatus?.();
      unsubNav?.();
    };
  }, []);

  const handleCheckForUpdates = useCallback(async () => {
    if (typeof window !== 'undefined' && window.rushDesktop?.checkForUpdates) {
      const snap = await window.rushDesktop.checkForUpdates();
      if (snap) setUpdateSnapshot(snap);
      return;
    }
    // Web / non-Electron preview fallback: query public GitHub Releases read-only
    setUpdateSnapshot((prev) => ({ ...prev, status: 'checking', error: null }));
    try {
      const res = await fetch(GITHUB_RELEASES_API_URL, {
        headers: { Accept: 'application/vnd.github+json' },
      });
      if (!res.ok) {
        if (res.status === 404) {
          throw new Error(
            'Cannot access GitHub Releases for ivaolivarihs-ops/RushDesktop (HTTP 404). Make sure the repository is Public and has a published release.',
          );
        }
        throw new Error(`GitHub Releases responded with HTTP ${res.status}`);
      }
      const json = await res.json();
      setUpdateSnapshot((prev) => {
        const parsed = parseGitHubReleasePayload(json, prev.currentVersion, prev.includePrereleases);
        return {
          ...prev,
          status: parsed.hasUpdate ? 'available' : 'up-to-date',
          availableVersion: parsed.hasUpdate ? parsed.latestVersion : null,
          releaseDate: parsed.releaseDate,
          releaseNotes: parsed.releaseNotes,
          releaseUrl: parsed.releaseUrl,
          fullInstallerBytes: parsed.fullInstallerBytes,
          progress: null,
          error: null,
          lastCheckedAt: Date.now(),
        };
      });
    } catch (err) {
      setUpdateSnapshot((prev) => ({
        ...prev,
        status: 'error',
        lastCheckedAt: Date.now(),
        error: err instanceof Error ? err.message : 'Unable to check GitHub Releases.',
      }));
    }
  }, []);

  const handleDownloadUpdate = useCallback(async () => {
    if (typeof window !== 'undefined' && window.rushDesktop?.downloadUpdate) {
      const snap = await window.rushDesktop.downloadUpdate();
      if (snap) setUpdateSnapshot(snap);
    }
  }, []);

  const handleInstallUpdate = useCallback(async () => {
    if (typeof window !== 'undefined' && window.rushDesktop?.installUpdate) {
      await window.rushDesktop.installUpdate();
    }
  }, []);

  const handleToggleUpdatePrereleases = useCallback(async (enabled: boolean) => {
    if (typeof window !== 'undefined' && window.rushDesktop?.setIncludePrereleases) {
      const snap = await window.rushDesktop.setIncludePrereleases(enabled);
      if (snap) setUpdateSnapshot(snap);
      return;
    }
    setUpdateSnapshot((prev) => ({ ...prev, includePrereleases: enabled }));
  }, []);

  const handleOpenReleases = useCallback((url?: string) => {
    const target = url && url.startsWith('https://github.com/') ? url : GITHUB_RELEASES_URL;
    if (typeof window !== 'undefined' && window.rushDesktop?.openReleasesPage) {
      window.rushDesktop.openReleasesPage(target);
      return;
    }
    const anchor = document.createElement('a');
    anchor.href = target;
    anchor.target = '_blank';
    anchor.rel = 'noopener noreferrer';
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
  }, []);

  // Handle opening `.rush` / `.apkg` files directly from Windows Explorer double-click
  useEffect(() => {
    if (typeof window === 'undefined' || !window.rushDesktop?.onExternalFileOpen) return;
    return window.rushDesktop.onExternalFileOpen(async (file) => {
      if (file.fileName.toLowerCase().endsWith('.apkg')) {
        setRoute({ name: 'import' });
        notify(`Opened "${file.fileName}" — ready to import`);
        return;
      }
      const current = collectionRef.current;
      if (!current) return;
      try {
        const inspected = await inspectRushFileArchive(file.bytes);
        for (const att of inspected.attachments.values()) {
          await saveAttachment(att);
        }
        const remoteCollection: RushCollection = {
          categories: inspected.payload.categories,
          decks: inspected.payload.decks,
          cards: inspected.payload.cards,
          cardImages: inspected.payload.cardImages,
          reviewHistory: inspected.payload.reviewHistory,
          deckNotes: inspected.payload.deckNotes,
          settings: current.settings,
          fsrsParameterSets: inspected.payload.fsrsParameterSets,
          ...(inspected.payload.settings ? { androidSettings: inspected.payload.settings } : {}),
          ...(inspected.payload.diagnosticAssessments ? { diagnosticAssessments: inspected.payload.diagnosticAssessments } : {}),
          ...(inspected.payload.diagnosticQuestionResults ? { diagnosticQuestionResults: inspected.payload.diagnosticQuestionResults } : {}),
          ...(inspected.payload.cramSessions ? { cramSessions: inspected.payload.cramSessions } : {}),
          ...(inspected.payload.cramQuestionStates ? { cramQuestionStates: inspected.payload.cramQuestionStates } : {}),
          ...(inspected.payload.activityLogs ? { activityLogs: inspected.payload.activityLogs } : {}),
        };
        const result = diffAndMergeCollections({
          baseSnapshot: syncMeta.baseSnapshot,
          local: current,
          remote: remoteCollection,
        });
        if (result.conflicts.length > 0) {
          setSyncState('CONFLICT');
          setPendingConflict({ result });
        } else {
          setCollection(result.autoMergedCollection);
          saveCollectionToStorage(result.autoMergedCollection);
          notify(`Synced "${file.fileName}" safely`);
        }
      } catch {
        setRoute({ name: 'import' });
        notify(`Could not auto-merge "${file.fileName}" — inspect on Import screen.`);
      }
    });
  }, [notify, syncMeta.baseSnapshot]);

  // Global desktop keyboard shortcuts
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const target = e.target;
      const isEditingText =
        target instanceof HTMLInputElement ||
        target instanceof HTMLTextAreaElement ||
        target instanceof HTMLSelectElement ||
        (target instanceof HTMLElement && target.isContentEditable);

      const mod = e.ctrlKey || e.metaKey;
      if (e.key === 'Escape') {
        if (moveDialog) {
          setMoveDialog(null);
          return;
        }
        if (deleteConfirm) {
          setDeleteConfirm(null);
          return;
        }
        if (showCreateDeck) {
          setShowCreateDeck(false);
          return;
        }
        if (!isEditingText && (selectedDeckIds.length > 0 || selectedCardIds.length > 0)) {
          setSelectedDeckIds([]);
          setSelectedCardIds([]);
        }
        return;
      }
      if (!mod) return;
      const lower = e.key.toLowerCase();
      if (lower === 'k') {
        e.preventDefault();
        setRoute({ name: 'search' });
      } else if (lower === 'n') {
        e.preventDefault();
        setShowCreateDeck(true);
      } else if (lower === 'e') {
        e.preventDefault();
        setRoute({ name: 'export' });
      } else if (lower === 'i') {
        e.preventDefault();
        setRoute({ name: 'import' });
      } else if (lower === 's' && e.shiftKey) {
        e.preventDefault();
        setRoute({ name: 'sync' });
      } else if (lower === 'z' && !e.shiftKey && !isEditingText) {
        e.preventDefault();
        handleUndo();
      } else if ((lower === 'y' || (lower === 'z' && e.shiftKey)) && !isEditingText) {
        e.preventDefault();
        handleRedo();
      } else if (lower === 'c' && !isEditingText) {
        const hasTextSelection = Boolean(window.getSelection()?.toString().trim());
        if (hasTextSelection) return;
        if ((route.name === 'home' || route.name === 'all_decks') && selectedDeckIds.length > 0) {
          e.preventDefault();
          setClipboard({ kind: 'decks', ids: selectedDeckIds });
          notify(`Copied ${selectedDeckIds.length} deck${selectedDeckIds.length === 1 ? '' : 's'} — press Ctrl+V to move.`);
        } else if (route.name === 'deck' && selectedCardIds.length > 0) {
          e.preventDefault();
          setClipboard({ kind: 'cards', ids: selectedCardIds, sourceDeckId: route.deckId });
          notify(`Copied ${selectedCardIds.length} card${selectedCardIds.length === 1 ? '' : 's'} — press Ctrl+V to move.`);
        }
      } else if (lower === 'v' && !isEditingText && clipboard && clipboard.ids.length > 0) {
        e.preventDefault();
        setMoveDialog({ kind: clipboard.kind, ids: clipboard.ids, fromClipboard: true });
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    clipboard,
    deleteConfirm,
    handleRedo,
    handleUndo,
    moveDialog,
    notify,
    route,
    selectedCardIds,
    selectedDeckIds,
    showCreateDeck,
  ]);

  // Remind user when returning online with pending offline mutations
  useEffect(() => {
    const onOnline = () => {
      if (syncMeta.pendingChanges && syncMeta.autoSyncEnabled && syncMeta.syncFolderId) {
        setSyncState('PENDING');
        notify('Back online — open Sync & Backup to sync pending changes.');
      }
    };
    window.addEventListener('online', onOnline);
    return () => window.removeEventListener('online', onOnline);
  }, [notify, syncMeta.autoSyncEnabled, syncMeta.pendingChanges, syncMeta.syncFolderId]);

  const handleSelectTheme = (key: RushThemeKey) => {
    applyThemeToDocument(getThemeByKey(key));
    commit(
      (prev) => ({
        ...prev,
        settings: { ...prev.settings, themeKey: key },
      }),
      { markPendingSync: false },
    );
  };

  const handleUpdateSettings = (patch: Partial<AppSettings>) => {
    commit(
      (prev) => {
        const nextSettings: AppSettings = { ...prev.settings, ...patch };
        const timerPrefs = resolveStudyTimerPreferences(nextSettings, prev.androidSettings);
        const nextAndroidSettings = upsertTimerAndroidSettings(prev.androidSettings, timerPrefs);
        return {
          ...prev,
          settings: nextSettings,
          androidSettings: nextAndroidSettings,
        };
      },
      { markPendingSync: true },
    );
  };

  const handleToggleTimer = (kind: StudyCardFilter, enabled: boolean) => {
    if (kind === 'MCQ') {
      handleUpdateSettings({ timerMcqEnabled: enabled });
    } else {
      handleUpdateSettings({ timerFlashcardEnabled: enabled });
    }
  };

  const handleSelectTimerDuration = (kind: StudyCardFilter, seconds: number) => {
    if (kind === 'MCQ') {
      handleUpdateSettings({ timerMcqSeconds: seconds });
    } else {
      handleUpdateSettings({ timerFlashcardSeconds: seconds });
    }
  };

  const handleRestoreTimerDefault = (kind: StudyCardFilter) => {
    if (kind === 'MCQ') {
      handleUpdateSettings({ timerMcqSeconds: TIMER_BOUNDS.mcqDefaultSec });
    } else {
      handleUpdateSettings({ timerFlashcardSeconds: TIMER_BOUNDS.flashcardDefaultSec });
    }
  };

  const handleCreateDeckSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newDeckTitle.trim()) return;
    const now = Date.now();
    const deck: DeckEntity = {
      id: createUuid(),
      title: newDeckTitle.trim(),
      description: newDeckDesc.trim(),
      categoryId: newDeckCourseId || newDeckProgramId || null,
      programCategoryId: newDeckProgramId || null,
      courseCategoryId: newDeckCourseId || null,
      topicCategoryId: null,
      parentDeckId: null,
      isMainDeck: true,
      coverIcon: 'style',
      sourceType: 'LOCAL',
      sourceUrl: null,
      isPinned: false,
      isFavorite: false,
      isArchived: false,
      sortOrder: collection?.decks.length ?? 0,
      createdAt: now,
      updatedAt: now,
      lastStudiedAt: null,
      deletedAt: null,
    };
    executeUndoableAction({ kind: 'deck_add', label: `Create deck "${deck.title}"`, deck });
    setNewDeckTitle('');
    setNewDeckDesc('');
    setNewDeckProgramId('');
    setNewDeckCourseId('');
    setShowCreateDeck(false);
    setRoute({ name: 'deck', deckId: deck.id });
    notify(`Created "${deck.title}"`);
  };

  // Exact FSRS-6 scheduling matching Android FsrsScheduler.kt
  const handleRateCard = (cardId: string, rating: ReviewRating, reviewType: ReviewType = 'SCHEDULED') => {
    const now = Date.now();
    commit(
      (prev) => {
        const target = prev.cards.find((c) => c.id === cardId);
        if (!target) return prev;
        const activeFsrs = getActiveFsrsParameterSet(prev.fsrsParameterSets);
        const scheduling = resolveSchedulingSettings(prev.settings);
        const outcome = scheduleCardFsrs6(target, rating, scheduling, now, activeFsrs.weights);
        const nextCard = outcome.updatedCard;
        return {
          ...prev,
          cards: prev.cards.map((c) => (c.id === cardId ? nextCard : c)),
          decks: prev.decks.map((d) => (d.id === target.deckId ? { ...d, lastStudiedAt: now, updatedAt: now } : d)),
          reviewHistory: [
            ...prev.reviewHistory,
            {
              id: createUuid(),
              cardId,
              deckId: target.deckId,
              rating,
              previousIntervalDays: target.intervalDays,
              newIntervalDays: outcome.intervalDays,
              dueAt: outcome.nextDueAt,
              difficultyAfter: nextCard.difficulty,
              stabilityAfter: nextCard.stability,
              reviewedAt: now,
              sessionId: 'desktop-session',
              durationMs: 2500,
              deletedAt: null,
              reviewType,
              schedulerVersion: activeFsrs.schedulerVersion,
              parameterSetId: activeFsrs.parameterSetId,
            },
          ],
        };
      },
      { markPendingSync: true },
    );
  };

  const handleTagCram = (cardId: string, difficulty: CramDifficulty) => {
    const now = Date.now();
    commit(
      (prev) => ({
        ...prev,
        cards: prev.cards.map((c) =>
          c.id === cardId
            ? {
                ...c,
                cramDifficulty: difficulty,
                cramReviewCount: c.cramReviewCount + 1,
                lastCramStudiedAt: now,
                updatedAt: now,
              }
            : c,
        ),
        decks: prev.decks.map((d) =>
          d.id === prev.cards.find((c) => c.id === cardId)?.deckId
            ? { ...d, lastStudiedAt: now, updatedAt: now }
            : d,
        ),
      }),
      { markPendingSync: true },
    );
  };

  const handleCompleteDiagnostic = (report: DiagnosticReport) => {
    commit(
      (prev) => {
        const assessmentRecord: Record<string, unknown> = {
          id: report.assessmentId,
          completedAt: report.completedAt,
          totalQuestions: report.totalQuestions,
          correctCount: report.correctCount,
          wrongCount: report.wrongCount,
          unansweredCount: report.unansweredCount,
          accuracyPercent: report.accuracyPercent,
          createdAt: report.completedAt,
          updatedAt: report.completedAt,
        };
        const resultRecords: Record<string, unknown>[] = report.results.map((r) => ({
          id: r.id,
          assessmentId: report.assessmentId,
          cardId: r.cardId,
          deckId: r.deckId,
          categoryId: r.categoryId,
          selectedLabel: r.selectedLabel,
          correctLabel: r.correctLabel,
          isCorrect: r.isCorrect,
          unanswered: r.unanswered,
          answeredAt: r.answeredAt,
        }));
        return {
          ...prev,
          settings: { ...prev.settings, lastDiagnosticAt: report.completedAt },
          diagnosticAssessments: [...(prev.diagnosticAssessments ?? []), assessmentRecord],
          diagnosticQuestionResults: [...(prev.diagnosticQuestionResults ?? []), ...resultRecords],
        };
      },
      { markPendingSync: true },
    );
    notify(`Diagnostic saved (${report.correctCount}/${report.totalQuestions}, ${report.accuracyPercent}%)`);
  };

  const handleTogglePinDeck = (deckId: string) => {
    const deck = collectionRef.current?.decks.find((d) => d.id === deckId);
    if (!deck) return;
    executeUndoableAction({
      kind: 'deck_flag',
      label: deck.isPinned ? `Unpin "${deck.title}"` : `Pin "${deck.title}"`,
      deckId,
      field: 'isPinned',
      before: deck.isPinned,
      after: !deck.isPinned,
      beforeUpdatedAt: deck.updatedAt,
      afterUpdatedAt: Date.now(),
    });
  };

  const handleToggleFavoriteDeck = (deckId: string) => {
    const deck = collectionRef.current?.decks.find((d) => d.id === deckId);
    if (!deck) return;
    executeUndoableAction({
      kind: 'deck_flag',
      label: deck.isFavorite ? `Unfavorite "${deck.title}"` : `Favorite "${deck.title}"`,
      deckId,
      field: 'isFavorite',
      before: deck.isFavorite,
      after: !deck.isFavorite,
      beforeUpdatedAt: deck.updatedAt,
      afterUpdatedAt: Date.now(),
    });
  };

  const handleToggleArchiveDeck = (deckId: string) => {
    const deck = collectionRef.current?.decks.find((d) => d.id === deckId);
    if (!deck) return;
    executeUndoableAction({
      kind: 'deck_flag',
      label: deck.isArchived ? `Unarchive "${deck.title}"` : `Archive "${deck.title}"`,
      deckId,
      field: 'isArchived',
      before: deck.isArchived,
      after: !deck.isArchived,
      beforeUpdatedAt: deck.updatedAt,
      afterUpdatedAt: Date.now(),
    });
  };

  const handleDeleteDeckToTrash = (deckId: string) => {
    const deck = collectionRef.current?.decks.find((d) => d.id === deckId);
    if (!deck) return;
    const now = Date.now();
    executeUndoableAction({
      kind: 'deck_soft_delete',
      label: `Delete deck "${deck.title}"`,
      deckId,
      beforeDeletedAt: deck.deletedAt ?? null,
      afterDeletedAt: now,
      beforeUpdatedAt: deck.updatedAt,
      afterUpdatedAt: now,
    });
    notify('Moved deck to Trash');
  };

  const handleToggleFavoriteCard = (cardId: string) => {
    const card = collectionRef.current?.cards.find((c) => c.id === cardId);
    if (!card) return;
    executeUndoableAction({
      kind: 'card_favorite',
      label: card.isFavorite ? 'Unstar card' : 'Star card',
      cardId,
      before: card.isFavorite,
      after: !card.isFavorite,
      beforeUpdatedAt: card.updatedAt,
      afterUpdatedAt: Date.now(),
    });
  };

  const handleMoveCard = (cardId: string, toDeckId: string) => {
    const current = collectionRef.current;
    const card = current?.cards.find((c) => c.id === cardId);
    const targetDeck = current?.decks.find((d) => d.id === toDeckId);
    if (!card || !targetDeck || card.deckId === toDeckId) return;
    executeUndoableAction({
      kind: 'card_move',
      label: `Move card to "${targetDeck.title}"`,
      cardId,
      fromDeckId: card.deckId,
      toDeckId,
      beforeUpdatedAt: card.updatedAt,
      afterUpdatedAt: Date.now(),
    });
    notify(`Moved card to "${targetDeck.title}"`);
  };

  const handleCopyDecks = useCallback(
    (ids: string[]) => {
      if (ids.length === 0) return;
      setClipboard({ kind: 'decks', ids });
      notify(`Copied ${ids.length} deck${ids.length === 1 ? '' : 's'} — press Ctrl+V or click Paste Move.`);
    },
    [notify],
  );

  const handleCopyCards = useCallback(
    (ids: string[], sourceDeckId: string) => {
      if (ids.length === 0) return;
      setClipboard({ kind: 'cards', ids, sourceDeckId });
      notify(`Copied ${ids.length} card${ids.length === 1 ? '' : 's'} — press Ctrl+V or click Paste Move.`);
    },
    [notify],
  );

  const executeBulkMoveDecks = useCallback(
    (deckIds: string[], targetParentDeckId: string | null, fromClipboard?: boolean) => {
      const current = collectionRef.current;
      if (!current) return;
      const activeDecks = current.decks.filter((d) => d.deletedAt == null);
      const selectedSet = new Set(deckIds);

      // Block moving any deck into itself or any of its descendants
      const blocked = new Set<string>();
      for (const id of selectedSet) {
        for (const descId of collectDescendantDeckIds(id, activeDecks)) {
          blocked.add(descId);
        }
      }
      if (targetParentDeckId !== null && blocked.has(targetParentDeckId)) {
        notify('Cannot move a deck into itself or one of its subdecks.');
        return;
      }

      const targetParent = targetParentDeckId
        ? activeDecks.find((d) => d.id === targetParentDeckId) ?? null
        : null;

      // Only move top-most selected decks so nested selected subdecks stay intact inside their parent
      const deckById = new Map(activeDecks.map((d) => [d.id, d]));
      const rootsToMove = activeDecks.filter((d) => {
        if (!selectedSet.has(d.id)) return false;
        let cursor = d.parentDeckId;
        const visited = new Set<string>([d.id]);
        while (cursor && !visited.has(cursor)) {
          visited.add(cursor);
          if (selectedSet.has(cursor)) return false;
          cursor = deckById.get(cursor)?.parentDeckId ?? null;
        }
        return true;
      });

      if (rootsToMove.length === 0) return;

      const siblingTitlesLower = new Set(
        activeDecks
          .filter(
            (d) =>
              (d.parentDeckId ?? null) === (targetParentDeckId ?? null) &&
              !selectedSet.has(d.id),
          )
          .map((d) => d.title.trim().toLowerCase()),
      );

      const now = Date.now();
      const changes = rootsToMove
        .filter((d) => (d.parentDeckId ?? null) !== (targetParentDeckId ?? null))
        .map((d) => {
          const nextTitle = resolveUniqueDeckTitle(d.title, targetParentDeckId, siblingTitlesLower);
          siblingTitlesLower.add(nextTitle.toLowerCase());
          return {
            id: d.id,
            beforeParentDeckId: d.parentDeckId ?? null,
            afterParentDeckId: targetParentDeckId,
            beforeIsMainDeck: d.isMainDeck,
            afterIsMainDeck: targetParentDeckId === null,
            beforeTitle: d.title,
            afterTitle: nextTitle,
            beforeProgramCategoryId: d.programCategoryId ?? null,
            afterProgramCategoryId: d.programCategoryId ?? targetParent?.programCategoryId ?? null,
            beforeCourseCategoryId: d.courseCategoryId ?? null,
            afterCourseCategoryId: d.courseCategoryId ?? targetParent?.courseCategoryId ?? null,
            beforeCategoryId: d.categoryId ?? null,
            afterCategoryId: d.categoryId ?? targetParent?.categoryId ?? null,
            beforeUpdatedAt: d.updatedAt,
            afterUpdatedAt: now,
          };
        });

      if (changes.length === 0) {
        notify('Selected decks are already in that destination.');
        setMoveDialog(null);
        return;
      }

      const destLabel = targetParent ? `"${targetParent.title}"` : 'Top Level';
      executeUndoableAction({
        kind: 'deck_bulk_move',
        label: `Move ${changes.length} deck${changes.length === 1 ? '' : 's'} to ${destLabel}`,
        changes,
      });

      if (fromClipboard) setClipboard(null);
      setSelectedDeckIds([]);
      setMoveDialog(null);
      notify(`Moved ${changes.length} deck${changes.length === 1 ? '' : 's'} to ${destLabel}.`);
    },
    [executeUndoableAction, notify],
  );

  const executeBulkMoveCards = useCallback(
    (cardIds: string[], targetDeckId: string, fromClipboard?: boolean) => {
      const current = collectionRef.current;
      if (!current) return;
      const targetDeck = current.decks.find((d) => d.deletedAt == null && d.id === targetDeckId);
      if (!targetDeck) return;
      const idSet = new Set(cardIds);
      const now = Date.now();
      const changes = current.cards
        .filter((c) => c.deletedAt == null && idSet.has(c.id) && c.deckId !== targetDeckId)
        .map((c) => ({
          id: c.id,
          fromDeckId: c.deckId,
          toDeckId: targetDeckId,
          beforeUpdatedAt: c.updatedAt,
          afterUpdatedAt: now,
        }));

      if (changes.length === 0) {
        notify('Selected cards are already in that deck.');
        setMoveDialog(null);
        return;
      }

      executeUndoableAction({
        kind: 'card_bulk_move',
        label: `Move ${changes.length} card${changes.length === 1 ? '' : 's'} to "${targetDeck.title}"`,
        changes,
      });

      if (fromClipboard) setClipboard(null);
      setSelectedCardIds([]);
      setMoveDialog(null);
      notify(`Moved ${changes.length} card${changes.length === 1 ? '' : 's'} to "${targetDeck.title}".`);
    },
    [executeUndoableAction, notify],
  );

  const executeBulkDeleteDecks = useCallback(
    (deckIds: string[]) => {
      const current = collectionRef.current;
      if (!current) return;
      const activeDecks = current.decks.filter((d) => d.deletedAt == null);
      const allAffectedIds = new Set<string>();
      for (const id of deckIds) {
        for (const descId of collectDescendantDeckIds(id, activeDecks)) {
          allAffectedIds.add(descId);
        }
      }
      const now = Date.now();
      const changes = activeDecks
        .filter((d) => allAffectedIds.has(d.id))
        .map((d) => ({
          id: d.id,
          beforeDeletedAt: d.deletedAt ?? null,
          afterDeletedAt: now,
          beforeUpdatedAt: d.updatedAt,
          afterUpdatedAt: now,
        }));

      if (changes.length === 0) {
        setDeleteConfirm(null);
        return;
      }

      executeUndoableAction({
        kind: 'deck_bulk_soft_delete',
        label: `Delete ${changes.length} deck${changes.length === 1 ? '' : 's'}`,
        changes,
      });

      setSelectedDeckIds([]);
      setClipboard((prev) =>
        prev?.kind === 'decks' ? null : prev,
      );
      setDeleteConfirm(null);
      if (route.name === 'deck' && allAffectedIds.has(route.deckId)) {
        setRoute({ name: 'home' });
      }
      notify(`Moved ${changes.length} deck${changes.length === 1 ? '' : 's'} to Trash.`);
    },
    [executeUndoableAction, notify, route],
  );

  const executeBulkDeleteCards = useCallback(
    (cardIds: string[]) => {
      const current = collectionRef.current;
      if (!current) return;
      const idSet = new Set(cardIds);
      const now = Date.now();
      const changes = current.cards
        .filter((c) => c.deletedAt == null && idSet.has(c.id))
        .map((c) => ({
          id: c.id,
          beforeDeletedAt: c.deletedAt ?? null,
          afterDeletedAt: now,
          beforeUpdatedAt: c.updatedAt,
          afterUpdatedAt: now,
        }));

      if (changes.length === 0) {
        setDeleteConfirm(null);
        return;
      }

      executeUndoableAction({
        kind: 'card_bulk_soft_delete',
        label: `Delete ${changes.length} card${changes.length === 1 ? '' : 's'}`,
        changes,
      });

      setSelectedCardIds([]);
      setClipboard((prev) => (prev?.kind === 'cards' ? null : prev));
      setDeleteConfirm(null);
      notify(`Moved ${changes.length} card${changes.length === 1 ? '' : 's'} to Trash.`);
    },
    [executeUndoableAction, notify],
  );

  const finalizeConflictResolution = async (choices: Record<string, SyncResolutionChoice>) => {
    if (!pendingConflict) return;
    const { result, onAfterResolve } = pendingConflict;
    const resolved = applyConflictResolutions(result, choices);
    setCollection(resolved);
    saveCollectionToStorage(resolved);
    setPendingConflict(null);

    if (onAfterResolve) {
      try {
        await onAfterResolve(resolved);
      } catch (err) {
        setSyncState('ERROR');
        notify(err instanceof Error ? err.message : 'Saved locally, but cloud upload failed.');
        return;
      }
    } else {
      const snap = await createBaseSnapshot(resolved);
      updateSyncMeta((prev) => ({ ...prev, baseSnapshot: snap, lastSyncedAt: Date.now(), pendingChanges: false }));
    }
    setSyncState('SYNCED');
    notify('Conflicts resolved and changes preserved.');
  };

  const diagnosticDue = useMemo(
    () => (collection ? isWeeklyDiagnosticDue(collection) : false),
    [collection],
  );

  const trashCount = useMemo(() => {
    if (!collection) return 0;
    return (
      collection.decks.filter((d) => d.deletedAt != null).length +
      collection.cards.filter((c) => c.deletedAt != null).length +
      collection.categories.filter((c) => c.deletedAt != null).length +
      collection.deckNotes.filter((n) => n.deletedAt != null).length
    );
  }, [collection]);

  if (!collection) {
    return (
      <div className="min-h-screen flex items-center justify-center rush-backdrop text-sm">
        Loading RUSH...
      </div>
    );
  }

  const navGroups: {
    heading: string;
    items: { id: Route['name']; label: string; icon: React.ReactNode; badge?: string | number; alert?: boolean }[];
  }[] = [
    {
      heading: 'Library',
      items: [
        { id: 'home', label: 'Home', icon: <Home className="w-4 h-4" /> },
        { id: 'all_decks', label: 'All Decks', icon: <LayoutGrid className="w-4 h-4" /> },
        { id: 'favorites', label: 'Favorites', icon: <Star className="w-4 h-4" /> },
        { id: 'recent', label: 'Recent', icon: <Clock className="w-4 h-4" /> },
        { id: 'categories', label: 'Categories', icon: <FolderTree className="w-4 h-4" /> },
        { id: 'search', label: 'Search', icon: <Search className="w-4 h-4" /> },
      ],
    },
    {
      heading: 'Insights',
      items: [
        { id: 'stats', label: 'Statistics', icon: <BarChart3 className="w-4 h-4" /> },
        { id: 'diagnostic', label: 'Diagnostic', icon: <Activity className="w-4 h-4" />, alert: diagnosticDue },
      ],
    },
    {
      heading: 'System',
      items: [
        { id: 'sync', label: 'Sync', icon: <Cloud className="w-4 h-4" /> },
        { id: 'export', label: 'Export', icon: <Upload className="w-4 h-4" /> },
        { id: 'import', label: 'Import', icon: <Download className="w-4 h-4" /> },
        { id: 'trash', label: 'Trash', icon: <Trash2 className="w-4 h-4" />, badge: trashCount > 0 ? trashCount : undefined },
        { id: 'settings', label: 'Settings', icon: <Settings className="w-4 h-4" /> },
      ],
    },
  ];

  const isNavActive = (id: Route['name']) => {
    if (id === 'home' && (route.name === 'home' || route.name === 'deck' || route.name === 'notes' || route.name === 'review')) {
      return true;
    }
    return route.name === id;
  };

  const renderMain = () => {
    if (route.name === 'all_decks') {
      return (
        <AllDecksView
          collection={collection}
          selectedDeckIds={selectedDeckIds}
          onSelectDeckIds={setSelectedDeckIds}
          clipboardDeckCount={clipboard?.kind === 'decks' ? clipboard.ids.length : 0}
          onCopyDecks={handleCopyDecks}
          onRequestPasteDecks={() => {
            if (clipboard?.kind === 'decks' && clipboard.ids.length > 0) {
              setMoveDialog({ kind: 'decks', ids: clipboard.ids, fromClipboard: true });
            }
          }}
          onRequestMoveDecks={(ids) => setMoveDialog({ kind: 'decks', ids })}
          onRequestDeleteDecks={(ids) => setDeleteConfirm({ kind: 'decks', ids })}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
          onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
          onStartStudy={(deckId, mode, filter, cramFilter) =>
            setRoute({ name: 'review', deckId, mode, filter, cramFilter })
          }
          onCreateDeck={() => setShowCreateDeck(true)}
          onTogglePin={handleTogglePinDeck}
          onToggleFavorite={handleToggleFavoriteDeck}
          onToggleArchive={handleToggleArchiveDeck}
          onDeleteDeck={(id) => setDeleteConfirm({ kind: 'decks', ids: [id] })}
        />
      );
    }

    if (route.name === 'favorites') {
      return (
        <FavoritesView
          collection={collection}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
        />
      );
    }

    if (route.name === 'recent') {
      return (
        <RecentlyStudiedView
          collection={collection}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
        />
      );
    }

    if (route.name === 'stats') {
      return (
        <StatisticsView
          collection={collection}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
        />
      );
    }

    if (route.name === 'diagnostic') {
      return (
        <DiagnosticView
          collection={collection}
          onCompleteDiagnostic={handleCompleteDiagnostic}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
          onBackHome={() => setRoute({ name: 'home' })}
        />
      );
    }

    if (route.name === 'trash') {
      const now = Date.now();
      return (
        <TrashView
          collection={collection}
          onRestoreDeck={(id) => {
            const deck = collection.decks.find((d) => d.id === id);
            if (!deck) return;
            executeUndoableAction({
              kind: 'deck_restore',
              label: `Restore deck "${deck.title}"`,
              deckId: id,
              beforeDeletedAt: deck.deletedAt ?? null,
              afterDeletedAt: null,
              beforeUpdatedAt: deck.updatedAt,
              afterUpdatedAt: now,
            });
            notify('Deck restored');
          }}
          onRestoreCard={(id) => {
            const card = collection.cards.find((c) => c.id === id);
            if (!card) return;
            executeUndoableAction({
              kind: 'card_restore',
              label: 'Restore card',
              cardId: id,
              beforeDeletedAt: card.deletedAt ?? null,
              afterDeletedAt: null,
              beforeUpdatedAt: card.updatedAt,
              afterUpdatedAt: now,
            });
            notify('Card restored');
          }}
          onRestoreCategory={(id) => {
            const cat = collection.categories.find((c) => c.id === id);
            if (!cat) return;
            executeUndoableAction({
              kind: 'category_restore',
              label: `Restore category "${cat.name}"`,
              categoryId: id,
              beforeDeletedAt: cat.deletedAt ?? null,
              afterDeletedAt: null,
              beforeUpdatedAt: cat.updatedAt,
              afterUpdatedAt: now,
            });
            notify('Category restored');
          }}
          onRestoreNote={(id) => {
            const note = collection.deckNotes.find((n) => n.id === id);
            if (!note) return;
            executeUndoableAction({
              kind: 'note_restore',
              label: `Restore note "${note.title}"`,
              noteId: id,
              beforeDeletedAt: note.deletedAt ?? null,
              afterDeletedAt: null,
              beforeUpdatedAt: note.updatedAt,
              afterUpdatedAt: now,
            });
            notify('Note restored');
          }}
          onRestoreItems={(items) => {
            if (items.length === 0) return;
            const deckIds = new Set(items.filter((i) => i.kind === 'deck').map((i) => i.id));
            const cardIds = new Set(items.filter((i) => i.kind === 'card').map((i) => i.id));
            const noteIds = new Set(items.filter((i) => i.kind === 'note').map((i) => i.id));
            const catIds = new Set(items.filter((i) => i.kind === 'category').map((i) => i.id));
            const ts = Date.now();
            commit((prev) => ({
              ...prev,
              decks: prev.decks.map((d) =>
                deckIds.has(d.id) ? { ...d, deletedAt: null, updatedAt: ts } : d,
              ),
              cards: prev.cards.map((c) =>
                cardIds.has(c.id) ? { ...c, deletedAt: null, updatedAt: ts } : c,
              ),
              deckNotes: prev.deckNotes.map((n) =>
                noteIds.has(n.id) ? { ...n, deletedAt: null, updatedAt: ts } : n,
              ),
              categories: prev.categories.map((cat) =>
                catIds.has(cat.id) ? { ...cat, deletedAt: null, updatedAt: ts } : cat,
              ),
            }));
            notify(`Recovered ${items.length} item${items.length === 1 ? '' : 's'}`);
          }}
          onPurgeDeck={(id) => {
            commit((prev) => ({
              ...prev,
              decks: prev.decks.filter((d) => d.id !== id),
              cards: prev.cards.filter((c) => c.deckId !== id),
              deckNotes: prev.deckNotes.filter((n) => n.deckId !== id),
            }));
            notify('Deck permanently deleted');
          }}
          onPurgeCard={(id) => {
            commit((prev) => ({
              ...prev,
              cards: prev.cards.filter((c) => c.id !== id),
            }));
            notify('Card permanently deleted');
          }}
          onPurgeCategory={(id) => {
            commit((prev) => ({
              ...prev,
              categories: prev.categories.filter((c) => c.id !== id),
            }));
            notify('Category permanently deleted');
          }}
          onPurgeNote={(id) => {
            commit((prev) => ({
              ...prev,
              deckNotes: prev.deckNotes.filter((n) => n.id !== id),
            }));
            notify('Note permanently deleted');
          }}
          onPurgeItems={(items) => {
            if (items.length === 0) return;
            const deckIds = new Set(items.filter((i) => i.kind === 'deck').map((i) => i.id));
            const cardIds = new Set(items.filter((i) => i.kind === 'card').map((i) => i.id));
            const noteIds = new Set(items.filter((i) => i.kind === 'note').map((i) => i.id));
            const catIds = new Set(items.filter((i) => i.kind === 'category').map((i) => i.id));
            commit((prev) => ({
              ...prev,
              decks: prev.decks.filter((d) => !deckIds.has(d.id)),
              cards: prev.cards.filter((c) => !cardIds.has(c.id) && !deckIds.has(c.deckId)),
              deckNotes: prev.deckNotes.filter((n) => !noteIds.has(n.id) && !deckIds.has(n.deckId)),
              categories: prev.categories.filter((cat) => !catIds.has(cat.id)),
            }));
            notify(`Permanently deleted ${items.length} item${items.length === 1 ? '' : 's'}`);
          }}
          onEmptyTrash={() => {
            commit((prev) => ({
              ...prev,
              decks: prev.decks.filter((d) => d.deletedAt == null),
              cards: prev.cards.filter((c) => c.deletedAt == null),
              categories: prev.categories.filter((c) => c.deletedAt == null),
              deckNotes: prev.deckNotes.filter((n) => n.deletedAt == null),
            }));
            notify('Trash emptied');
          }}
        />
      );
    }

    if (route.name === 'deck') {
      const deck = collection.decks.find((d) => !d.deletedAt && d.id === route.deckId);
      if (!deck) {
        return (
          <HomeView
            collection={collection}
            selectedDeckIds={selectedDeckIds}
            onSelectDeckIds={setSelectedDeckIds}
            clipboardDeckCount={clipboard?.kind === 'decks' ? clipboard.ids.length : 0}
            onCopyDecks={handleCopyDecks}
            onRequestPasteDecks={() => {
              if (clipboard?.kind === 'decks' && clipboard.ids.length > 0) {
                setMoveDialog({ kind: 'decks', ids: clipboard.ids, fromClipboard: true });
              }
            }}
            onRequestMoveDecks={(ids) => setMoveDialog({ kind: 'decks', ids })}
            onRequestDeleteDecks={(ids) => setDeleteConfirm({ kind: 'decks', ids })}
            onToggleFavoriteDeck={handleToggleFavoriteDeck}
            onTogglePinDeck={handleTogglePinDeck}
            onToggleArchiveDeck={handleToggleArchiveDeck}
            onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
            onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
            onStartStudy={(deckId, mode, filter, cramFilter) =>
              setRoute({ name: 'review', deckId, mode, filter, cramFilter })
            }
            onCreateDeck={() => setShowCreateDeck(true)}
            onNavigate={(dest) => setRoute({ name: dest } as Route)}
          />
        );
      }
      const noteCountsByDeck = new Map<string, number>();
      for (const n of collection.deckNotes) {
        if (n.deletedAt) continue;
        noteCountsByDeck.set(n.deckId, (noteCountsByDeck.get(n.deckId) ?? 0) + 1);
      }
      return (
        <DeckDetailView
          deck={deck}
          allDecks={collection.decks}
          allCards={collection.cards}
          allNoteCountsByDeck={noteCountsByDeck}
          cards={collection.cards.filter((c) => !c.deletedAt && c.deckId === deck.id)}
          noteCount={noteCountsByDeck.get(deck.id) ?? 0}
          categories={collection.categories}
          highlightCardId={route.highlightCardId ?? null}
          onClearHighlightCard={() => {
            if (route.highlightCardId) setRoute({ name: 'deck', deckId: deck.id });
          }}
          selectedCardIds={selectedCardIds}
          onSelectCardIds={setSelectedCardIds}
          clipboardCardCount={clipboard?.kind === 'cards' ? clipboard.ids.length : 0}
          onCopyCards={(ids) => handleCopyCards(ids, deck.id)}
          onRequestPasteCards={() => {
            if (clipboard?.kind === 'cards' && clipboard.ids.length > 0) {
              setMoveDialog({ kind: 'cards', ids: clipboard.ids, fromClipboard: true });
            }
          }}
          onRequestMoveCards={(ids) => setMoveDialog({ kind: 'cards', ids })}
          onRequestDeleteCards={(ids) => setDeleteConfirm({ kind: 'cards', ids })}
          onOpenSubdeck={(subId) => setRoute({ name: 'deck', deckId: subId })}
          onOpenSubdeckNotes={(subId) => setRoute({ name: 'notes', deckId: subId })}
          onStartSubdeckStudy={(subId, mode, filter, cramFilter) =>
            setRoute({ name: 'review', deckId: subId, mode, filter, cramFilter })
          }
          onToggleFavoriteSubdeck={handleToggleFavoriteDeck}
          onTogglePinSubdeck={handleTogglePinDeck}
          onToggleArchiveSubdeck={handleToggleArchiveDeck}
          onCopySubdeck={(subId) => handleCopyDecks([subId])}
          onRequestMoveSubdeck={(subId) => setMoveDialog({ kind: 'decks', ids: [subId] })}
          onRequestDeleteSubdeck={(subId) => setDeleteConfirm({ kind: 'decks', ids: [subId] })}
          onBack={() => setRoute(deck.parentDeckId ? { name: 'deck', deckId: deck.parentDeckId } : { name: 'home' })}
          onOpenNotes={() => setRoute({ name: 'notes', deckId: deck.id })}
          onExportDeck={() => setRoute({ name: 'export', preselectedDeckId: deck.id })}
          onStartStudy={(mode, filter, cramFilter) =>
            setRoute({ name: 'review', deckId: deck.id, mode, filter, cramFilter })
          }
          onAddCard={(card) => {
            executeUndoableAction({ kind: 'card_add', label: 'Add card', card });
            notify('Card added');
          }}
          onUpdateCard={(card) => {
            const before = collection.cards.find((c) => c.id === card.id);
            if (!before) return;
            executeUndoableAction({ kind: 'card_update', label: 'Edit card', before, after: card });
            notify('Card updated');
          }}
          onMoveCard={handleMoveCard}
          onDeleteCard={(cardId) => {
            const card = collection.cards.find((c) => c.id === cardId);
            if (!card) return;
            const now = Date.now();
            executeUndoableAction({
              kind: 'card_soft_delete',
              label: 'Delete card',
              cardId,
              beforeDeletedAt: card.deletedAt ?? null,
              afterDeletedAt: now,
              beforeUpdatedAt: card.updatedAt,
              afterUpdatedAt: now,
            });
            notify('Card moved to Trash');
          }}
          onToggleFavoriteCard={handleToggleFavoriteCard}
          onToggleFavoriteDeck={() => handleToggleFavoriteDeck(deck.id)}
          onTogglePinDeck={() => handleTogglePinDeck(deck.id)}
          onToggleArchiveDeck={() => handleToggleArchiveDeck(deck.id)}
          onUpdateDeck={(updated) => {
            executeUndoableAction({
              kind: 'deck_update',
              label: `Edit deck "${updated.title}"`,
              before: deck,
              after: updated,
            });
            notify('Deck updated');
          }}
          onDeleteDeck={() => {
            handleDeleteDeckToTrash(deck.id);
            setRoute({ name: 'home' });
          }}
        />
      );
    }

    if (route.name === 'notes') {
      const deck = collection.decks.find((d) => !d.deletedAt && d.id === route.deckId);
      if (!deck) return null;
      return (
        <DeckNotesView
          deck={deck}
          notes={collection.deckNotes.filter((n) => !n.deletedAt && n.deckId === deck.id)}
          onBack={() => setRoute({ name: 'deck', deckId: deck.id })}
          onAddNote={(note: DeckNoteEntity) => {
            executeUndoableAction({ kind: 'note_add', label: `Create note "${note.title}"`, note });
          }}
          onUpdateNote={(note: DeckNoteEntity) => {
            const before = collection.deckNotes.find((n) => n.id === note.id);
            if (!before) return;
            executeUndoableAction({
              kind: 'note_update',
              label: `Edit note "${note.title}"`,
              before,
              after: note,
            });
          }}
          onDeleteNote={(noteId: string) => {
            const note = collection.deckNotes.find((n) => n.id === noteId);
            if (!note) return;
            const now = Date.now();
            executeUndoableAction({
              kind: 'note_soft_delete',
              label: `Delete note "${note.title}"`,
              noteId,
              beforeDeletedAt: note.deletedAt ?? null,
              afterDeletedAt: now,
              beforeUpdatedAt: note.updatedAt,
              afterUpdatedAt: now,
            });
          }}
          onNotify={notify}
        />
      );
    }

    if (route.name === 'review') {
      const deck = collection.decks.find((d) => !d.deletedAt && d.id === route.deckId);
      if (!deck) return null;
      return (
        <ReviewerView
          deck={deck}
          cards={collection.cards.filter((c) => !c.deletedAt && c.deckId === deck.id)}
          mode={route.mode}
          filter={route.filter}
          cramFilter={route.cramFilter}
          fsrsParameterSets={collection.fsrsParameterSets}
          schedulingSettings={resolveSchedulingSettings(collection.settings)}
          timerPrefs={resolveStudyTimerPreferences(collection.settings, collection.androidSettings)}
          onToggleTimer={handleToggleTimer}
          onSelectTimerDuration={handleSelectTimerDuration}
          onRestoreTimerDefault={handleRestoreTimerDefault}
          onRateCard={(cardId, rating) =>
            handleRateCard(cardId, rating, route.mode === 'CRAM' ? 'CRAM' : 'SCHEDULED')
          }
          onTagCramDifficulty={handleTagCram}
          onToggleFavoriteCard={handleToggleFavoriteCard}
          onExit={() => setRoute({ name: 'deck', deckId: deck.id })}
        />
      );
    }

    if (route.name === 'categories') {
      return (
        <CategoriesView
          collection={collection}
          onAddCategory={(cat: CategoryEntity) => {
            executeUndoableAction({
              kind: 'category_add',
              label: `Create category "${cat.name}"`,
              category: cat,
            });
            notify(`Added "${cat.name}"`);
          }}
          onUpdateCategory={(cat: CategoryEntity) => {
            const before = collection.categories.find((c) => c.id === cat.id);
            if (!before) return;
            executeUndoableAction({
              kind: 'category_update',
              label: `Edit category "${cat.name}"`,
              before,
              after: cat,
            });
            notify(`Updated "${cat.name}"`);
          }}
          onBulkUpdateCategories={(updatedList: CategoryEntity[]) => {
            if (updatedList.length === 0) return;
            const byId = new Map(updatedList.map((u) => [u.id, u]));
            commit((prev) => ({
              ...prev,
              categories: prev.categories.map((c) => byId.get(c.id) ?? c),
            }));
            notify(`Updated ${updatedList.length} categor${updatedList.length === 1 ? 'y' : 'ies'}`);
          }}
          onDeleteCategory={(id) => {
            const cat = collection.categories.find((c) => c.id === id);
            if (!cat) return;
            const now = Date.now();
            executeUndoableAction({
              kind: 'category_soft_delete',
              label: `Delete category "${cat.name}"`,
              categoryId: id,
              beforeDeletedAt: cat.deletedAt ?? null,
              afterDeletedAt: now,
              beforeUpdatedAt: cat.updatedAt,
              afterUpdatedAt: now,
              affectedDecks: collection.decks
                .filter((d) => d.categoryId === id)
                .map((d) => ({ id: d.id, prevCategoryId: d.categoryId, prevUpdatedAt: d.updatedAt })),
              affectedCards: collection.cards
                .filter((c) => c.categoryId === id)
                .map((c) => ({ id: c.id, prevCategoryId: c.categoryId, prevUpdatedAt: c.updatedAt })),
            });
            notify('Category moved to Trash');
          }}
        />
      );
    }

    if (route.name === 'search') {
      return (
        <SearchView
          collection={collection}
          onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
          onOpenCard={(deckId, cardId) => setRoute({ name: 'deck', deckId, highlightCardId: cardId })}
          onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
        />
      );
    }

    if (route.name === 'sync') {
      return (
        <SyncCenterView
          collection={collection}
          syncMeta={syncMeta}
          syncState={syncState}
          accessToken={driveAccessToken}
          onAccessTokenChange={setDriveAccessToken}
          onUpdateSyncMeta={updateSyncMeta}
          onSetSyncState={setSyncState}
          onApplyMergedCollection={(next, msg) => {
            setCollection(next);
            saveCollectionToStorage(next);
            notify(msg);
          }}
          onConflictDetected={(result, onAfterResolve) =>
            setPendingConflict({ result, onAfterResolve })
          }
          onNotify={notify}
        />
      );
    }

    if (route.name === 'export') {
      return (
        <ExportView
          collection={collection}
          preselectedDeckId={route.preselectedDeckId}
          onNotify={notify}
        />
      );
    }

    if (route.name === 'import') {
      return (
        <ImportView
          collection={collection}
          onApplyImport={(next) => {
            setCollection(next);
            saveCollectionToStorage(next);
            setSyncState('PENDING');
            updateSyncMeta((prev) => ({ ...prev, pendingChanges: true }));
          }}
          onNotify={notify}
        />
      );
    }

    if (route.name === 'settings') {
      return (
        <SettingsView
          collection={collection}
          onSelectTheme={handleSelectTheme}
          onUpdateSettings={handleUpdateSettings}
          appUpdate={{
            snapshot: updateSnapshot,
            onCheckForUpdates: handleCheckForUpdates,
            onDownloadUpdate: handleDownloadUpdate,
            onInstallUpdate: handleInstallUpdate,
            onTogglePrereleases: handleToggleUpdatePrereleases,
            onOpenReleases: handleOpenReleases,
          }}
        />
      );
    }

    return (
      <HomeView
        collection={collection}
        selectedDeckIds={selectedDeckIds}
        onSelectDeckIds={setSelectedDeckIds}
        clipboardDeckCount={clipboard?.kind === 'decks' ? clipboard.ids.length : 0}
        onCopyDecks={handleCopyDecks}
        onRequestPasteDecks={() => {
          if (clipboard?.kind === 'decks' && clipboard.ids.length > 0) {
            setMoveDialog({ kind: 'decks', ids: clipboard.ids, fromClipboard: true });
          }
        }}
        onRequestMoveDecks={(ids) => setMoveDialog({ kind: 'decks', ids })}
        onRequestDeleteDecks={(ids) => setDeleteConfirm({ kind: 'decks', ids })}
        onToggleFavoriteDeck={handleToggleFavoriteDeck}
        onTogglePinDeck={handleTogglePinDeck}
        onToggleArchiveDeck={handleToggleArchiveDeck}
        onOpenDeck={(id) => setRoute({ name: 'deck', deckId: id })}
        onOpenDeckNotes={(id) => setRoute({ name: 'notes', deckId: id })}
        onStartStudy={(deckId, mode, filter, cramFilter) =>
          setRoute({ name: 'review', deckId, mode, filter, cramFilter })
        }
        onCreateDeck={() => setShowCreateDeck(true)}
        onNavigate={(dest) => setRoute({ name: dest } as Route)}
      />
    );
  };

  const mobileNavItems: { id: Route['name']; label: string; icon: React.ReactNode }[] = [
    { id: 'home', label: 'Home', icon: <Home className="w-4 h-4" /> },
    { id: 'all_decks', label: 'Decks', icon: <LayoutGrid className="w-4 h-4" /> },
    { id: 'stats', label: 'Stats', icon: <BarChart3 className="w-4 h-4" /> },
    { id: 'sync', label: 'Sync', icon: <Cloud className="w-4 h-4" /> },
    { id: 'settings', label: 'Settings', icon: <Settings className="w-4 h-4" /> },
  ];

  return (
    <div className="min-h-screen flex flex-col rush-backdrop">
      {/* Full-width top header bar: RUSH logo on upper-left, icon-only Sync / Undo / Redo / Search on upper-right */}
      {route.name !== 'review' && (() => {
        const lastSyncLabel = syncMeta.lastSyncedAt
          ? ` · Last synced ${new Date(syncMeta.lastSyncedAt).toLocaleString()}`
          : '';
        const syncTooltip =
          syncState === 'SYNCING'
            ? 'Syncing with Google Drive...'
            : syncState === 'ERROR'
              ? `Sync error — click to open Sync & Backup${lastSyncLabel}`
              : syncState === 'CONFLICT'
                ? `Sync conflict — click to resolve${lastSyncLabel}`
                : syncState === 'PENDING'
                  ? `Pending local changes — click to sync${lastSyncLabel}`
                  : syncState === 'SYNCED'
                    ? `Synced${lastSyncLabel}`
                    : 'Saved locally — click to open Sync & Backup';

        return (
          <header
            className="h-14 border-b px-4 sm:px-6 flex items-center justify-between gap-4 sticky top-0 z-30 rush-sidebar shrink-0"
            style={{ borderColor: 'var(--rush-border)' }}
          >
            <button
              type="button"
              onClick={() => setRoute({ name: 'home' })}
              className="flex items-center gap-2.5 text-left min-w-0 hover:opacity-85 transition-opacity cursor-pointer"
              aria-label="Go to Home"
            >
              <RushBrandIcon themeKey={collection.settings.themeKey} size={34} />
              <div className="min-w-0 flex items-baseline gap-2">
                <span className="text-lg font-extrabold tracking-tight whitespace-nowrap leading-none">RUSH</span>
                <span
                  className="hidden sm:inline text-[10px] tracking-wider uppercase whitespace-nowrap"
                  style={{ color: 'var(--rush-on-muted)' }}
                >
                  {window.rushDesktop?.isDesktop ? 'Windows Desktop' : 'Desktop Studio'}
                </span>
              </div>
            </button>

            <div className="inline-flex items-center gap-3.5 sm:gap-5 shrink-0">
              <button
                type="button"
                onClick={() => setRoute({ name: 'sync' })}
                title={syncTooltip}
                aria-label={syncTooltip}
                data-testid="header-sync-button"
                className="relative p-1.5 hover:opacity-80 transition-opacity inline-flex items-center justify-center cursor-pointer"
              >
                {syncState === 'SYNCING' ? (
                  <RefreshCw className="w-[22px] h-[22px] animate-spin" style={{ color: 'var(--rush-primary)' }} />
                ) : syncState === 'ERROR' ? (
                  <CloudOff className="w-[22px] h-[22px] text-red-500" />
                ) : (
                  <svg
                    viewBox="0 0 24 24"
                    className="w-6 h-6"
                    aria-hidden="true"
                    style={{
                      color: syncState === 'CONFLICT' ? '#f59e0b' : 'var(--rush-on-surface)',
                    }}
                  >
                    <path
                      fill="currentColor"
                      d="M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96z"
                    />
                    {syncState !== 'PENDING' && syncState !== 'CONFLICT' && (
                      <path
                        d="M9.6 13.4l1.8 1.8 3.6-3.8"
                        fill="none"
                        stroke="var(--rush-surface)"
                        strokeWidth="2.1"
                        strokeLinecap="round"
                        strokeLinejoin="round"
                      />
                    )}
                  </svg>
                )}
                {(syncState === 'PENDING' || syncState === 'CONFLICT') && (
                  <span
                    aria-hidden="true"
                    className="w-2 h-2 rounded-full absolute top-0.5 right-0.5"
                    style={{ backgroundColor: '#f59e0b' }}
                  />
                )}
              </button>
              <button
                type="button"
                disabled={historyMeta.pastCount === 0}
                onClick={handleUndo}
                title={historyMeta.nextUndoLabel ? `Undo: ${historyMeta.nextUndoLabel} (Ctrl+Z)` : 'Undo (Ctrl+Z)'}
                aria-label="Undo last action"
                className="p-1.5 inline-flex items-center justify-center disabled:opacity-35 hover:opacity-80 transition-opacity cursor-pointer disabled:cursor-default"
                style={{ color: 'var(--rush-on-surface)' }}
              >
                <svg viewBox="0 0 24 24" className="w-[22px] h-[22px]" aria-hidden="true">
                  <path
                    fill="currentColor"
                    d="M12.5 8c-2.65 0-5.05.99-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5l2.37-.78C21.08 11.03 17.15 8 12.5 8z"
                  />
                </svg>
              </button>
              <button
                type="button"
                disabled={historyMeta.futureCount === 0}
                onClick={handleRedo}
                title={historyMeta.nextRedoLabel ? `Redo: ${historyMeta.nextRedoLabel} (Ctrl+Y)` : 'Redo (Ctrl+Y)'}
                aria-label="Redo last undone action"
                className="p-1.5 inline-flex items-center justify-center disabled:opacity-35 hover:opacity-80 transition-opacity cursor-pointer disabled:cursor-default"
                style={{ color: 'var(--rush-on-surface)' }}
              >
                <svg viewBox="0 0 24 24" className="w-[22px] h-[22px]" aria-hidden="true">
                  <path
                    fill="currentColor"
                    d="M18.4 10.6C16.55 8.99 14.15 8 11.5 8c-4.65 0-8.58 3.03-9.96 7.22L3.9 16c1.05-3.19 4.05-5.5 7.6-5.5 1.95 0 3.73.72 5.12 1.88L13 16h9V7l-3.6 3.6z"
                  />
                </svg>
              </button>
              <button
                type="button"
                onClick={() => setRoute({ name: 'search' })}
                title="Search (Ctrl+K)"
                aria-label="Search decks, cards, and notes"
                className="p-1.5 inline-flex items-center justify-center hover:opacity-80 transition-opacity cursor-pointer"
                style={{ color: 'var(--rush-on-surface)' }}
              >
                <Search className="w-[21px] h-[21px]" strokeWidth={2.3} />
              </button>
            </div>
          </header>
        );
      })()}

      <div className="flex-1 min-h-0 flex">
      {/* Grouped Desktop Sidebar */}
      <aside
        className={`hidden md:flex flex-col w-[240px] shrink-0 border-r p-3.5 gap-4 sticky rush-sidebar overflow-y-auto ${
          route.name === 'review' ? 'top-0 h-screen' : 'top-14 h-[calc(100vh-3.5rem)]'
        }`}
      >
        <nav className="flex flex-col gap-4 flex-1" aria-label="Primary navigation">
          {navGroups.map((group) => (
            <div key={group.heading} className="space-y-0.5">
              <div
                className="px-3 pb-1 text-[10px] font-semibold tracking-wider uppercase"
                style={{ color: 'var(--rush-on-muted)' }}
              >
                {group.heading}
              </div>
              {group.items.map((item) => {
                const active = isNavActive(item.id);
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => setRoute({ name: item.id } as Route)}
                    className="w-full flex items-center gap-2.5 px-3 py-2 rounded-xl text-[13px] font-medium transition-colors whitespace-nowrap"
                    style={{
                      backgroundColor: active ? 'var(--rush-primary-container)' : 'transparent',
                      color: active ? 'var(--rush-on-primary-container)' : 'var(--rush-on-surface)',
                    }}
                  >
                    {item.icon}
                    <span className="flex-1 text-left">{item.label}</span>
                    {item.badge !== undefined && (
                      <span className="text-[11px] tabular-nums" style={{ color: 'var(--rush-on-muted)' }}>
                        {item.badge}
                      </span>
                    )}
                    {item.alert && (
                      <span className="text-[10px] font-semibold" style={{ color: '#dc2626' }}>
                        Due
                      </span>
                    )}
                    {item.id === 'sync' && (syncState === 'CONFLICT' || syncState === 'PENDING' || syncState === 'ERROR') && (
                      <span
                        className="text-[10px] font-semibold"
                        style={{
                          color:
                            syncState === 'CONFLICT' ? '#f59e0b' : syncState === 'ERROR' ? '#dc2626' : 'var(--rush-on-muted)',
                        }}
                      >
                        {syncState === 'CONFLICT' ? '!' : syncState === 'ERROR' ? 'Err' : '•'}
                      </span>
                    )}
                    {item.id === 'settings' && (updateSnapshot.status === 'available' || updateSnapshot.status === 'downloaded') && (
                      <span
                        className="text-[10px] font-semibold"
                        style={{ color: updateSnapshot.status === 'downloaded' ? '#16a34a' : 'var(--rush-primary)' }}
                      >
                        {updateSnapshot.status === 'downloaded' ? 'Ready' : 'New'}
                      </span>
                    )}
                  </button>
                );
              })}
            </div>
          ))}
        </nav>

        <div
          className="px-3 py-2 rounded-xl border text-[11px] space-y-0.5 shrink-0"
          style={{ borderColor: 'var(--rush-border)', backgroundColor: 'var(--rush-surface-2)', color: 'var(--rush-on-muted)' }}
        >
          <div className="font-semibold" style={{ color: 'var(--rush-on-surface)' }}>
            FSRS-6 · Native .rush
          </div>
          <div>Ctrl+K Search · Ctrl+N Deck</div>
        </div>
      </aside>

      {/* Main content */}
      <div className="flex-1 min-w-0 flex flex-col">
        <main className="flex-1 min-w-0">{renderMain()}</main>

        {/* Mobile bottom nav */}
        <nav
          aria-label="Mobile navigation"
          className="md:hidden fixed bottom-0 left-0 right-0 z-30 h-14 border-t grid grid-cols-5 items-center rush-sidebar"
        >
          {mobileNavItems.map((item) => {
            const active = isNavActive(item.id);
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setRoute({ name: item.id } as Route)}
                className="flex flex-col items-center justify-center gap-0.5 h-full text-[10px] font-medium whitespace-nowrap"
                style={{ color: active ? 'var(--rush-primary)' : 'var(--rush-on-muted)' }}
              >
                {item.icon}
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>
      </div>
      </div>

      {/* Create Deck modal */}
      {showCreateDeck && (() => {
        const activeCats = collection.categories.filter((c) => !c.deletedAt);
        const programs = activeCats.filter((c) => c.level === 'PROGRAM');
        const programIds = new Set(programs.map((p) => p.id));
        const allCourses = activeCats.filter((c) => c.level === 'COURSE');
        const visibleCourses = newDeckProgramId
          ? allCourses.filter((c) => !c.parentCategoryId || c.parentCategoryId === newDeckProgramId)
          : allCourses;

        return (
          <div className="fixed inset-0 z-50 bg-black/45 backdrop-blur-xs flex items-center justify-center p-4" onClick={() => setShowCreateDeck(false)}>
            <form
              onClick={(e) => e.stopPropagation()}
              onSubmit={handleCreateDeckSubmit}
              className="w-full max-w-md rounded-2xl p-6 space-y-4 rush-card"
            >
              <h2 className="text-lg font-bold">Create Deck</h2>
              <div>
                <label htmlFor="deck-title-input" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                  Title
                </label>
                <input
                  id="deck-title-input"
                  type="text"
                  required
                  value={newDeckTitle}
                  onChange={(e) => setNewDeckTitle(e.target.value)}
                  placeholder="e.g., Pharmacology"
                  autoFocus
                  className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                />
              </div>
              <div>
                <label htmlFor="deck-desc-input" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                  Description (optional)
                </label>
                <input
                  id="deck-desc-input"
                  type="text"
                  value={newDeckDesc}
                  onChange={(e) => setNewDeckDesc(e.target.value)}
                  className="w-full px-3.5 py-2.5 rounded-xl border bg-transparent text-sm outline-none"
                  style={{ borderColor: 'var(--rush-border)' }}
                />
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div>
                  <label htmlFor="deck-program-select" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                    Program
                  </label>
                  <select
                    id="deck-program-select"
                    value={newDeckProgramId}
                    onChange={(e) => {
                      const nextProg = e.target.value;
                      setNewDeckProgramId(nextProg);
                      if (nextProg && newDeckCourseId) {
                        const chosen = allCourses.find((c) => c.id === newDeckCourseId);
                        if (chosen?.parentCategoryId && chosen.parentCategoryId !== nextProg) {
                          setNewDeckCourseId('');
                        }
                      }
                    }}
                    className="w-full px-3 py-2.5 rounded-xl border text-sm outline-none"
                    style={{ borderColor: 'var(--rush-border)' }}
                  >
                    <option value="">None</option>
                    {programs.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label htmlFor="deck-course-select" className="block text-xs font-medium mb-1" style={{ color: 'var(--rush-on-muted)' }}>
                    Course
                  </label>
                  <select
                    id="deck-course-select"
                    value={newDeckCourseId}
                    onChange={(e) => {
                      const nextCourse = e.target.value;
                      setNewDeckCourseId(nextCourse);
                      if (nextCourse) {
                        const chosen = allCourses.find((c) => c.id === nextCourse);
                        if (chosen?.parentCategoryId && programIds.has(chosen.parentCategoryId)) {
                          setNewDeckProgramId(chosen.parentCategoryId);
                        }
                      }
                    }}
                    className="w-full px-3 py-2.5 rounded-xl border text-sm outline-none"
                    style={{ borderColor: 'var(--rush-border)' }}
                  >
                    <option value="">None</option>
                    {visibleCourses.map((c) => (
                      <option key={c.id} value={c.id}>
                        {c.name}
                      </option>
                    ))}
                  </select>
                </div>
              </div>
              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setShowCreateDeck(false)}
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
        );
      })()}

      {/* Searchable Destination Picker for moving/pasting decks or cards */}
      {moveDialog && (() => {
        const activeDecks = collection.decks.filter((d) => d.deletedAt == null);
        const blockedIds = new Set<string>();
        if (moveDialog.kind === 'decks') {
          for (const id of moveDialog.ids) {
            for (const descId of collectDescendantDeckIds(id, activeDecks)) {
              blockedIds.add(descId);
            }
          }
        }
        const count = moveDialog.ids.length;
        const labelWord = moveDialog.kind === 'decks'
          ? `deck${count === 1 ? '' : 's'}`
          : `card${count === 1 ? '' : 's'}`;

        return (
          <DestinationPickerModal
            mode={moveDialog.kind}
            title={`${moveDialog.fromClipboard ? 'Paste Move' : 'Move'} ${count} ${labelWord}`}
            subtitle={
              moveDialog.kind === 'decks'
                ? 'Choose a parent deck or Top Level. Cards, subdecks, history, and metadata are preserved.'
                : 'Choose the destination deck. Scheduling and review history are preserved.'
            }
            confirmLabel={moveDialog.fromClipboard ? 'Move Here' : 'Move'}
            decks={activeDecks}
            categories={collection.categories}
            blockedDeckIds={blockedIds}
            allowRoot={moveDialog.kind === 'decks'}
            onConfirm={(destId) => {
              if (moveDialog.kind === 'decks') {
                executeBulkMoveDecks(moveDialog.ids, destId, moveDialog.fromClipboard);
              } else if (destId) {
                executeBulkMoveCards(moveDialog.ids, destId, moveDialog.fromClipboard);
              }
            }}
            onClose={() => setMoveDialog(null)}
          />
        );
      })()}

      {/* Bulk / single delete confirmation modal */}
      {deleteConfirm && (() => {
        const isDecks = deleteConfirm.kind === 'decks';
        const activeDecks = collection.decks.filter((d) => d.deletedAt == null);
        let affectedSubdeckCount = 0;
        let affectedCardCount = 0;
        let affectedNoteCount = 0;
        let totalDeckCount = deleteConfirm.ids.length;

        if (isDecks) {
          const idSet = new Set(deleteConfirm.ids);
          const allAffected = new Set<string>();
          for (const id of deleteConfirm.ids) {
            for (const descId of collectDescendantDeckIds(id, activeDecks)) {
              allAffected.add(descId);
            }
          }
          totalDeckCount = allAffected.size;
          affectedSubdeckCount = Array.from(allAffected).filter((id) => !idSet.has(id)).length;
          affectedCardCount = collection.cards.filter((c) => c.deletedAt == null && allAffected.has(c.deckId)).length;
          affectedNoteCount = collection.deckNotes.filter((n) => n.deletedAt == null && allAffected.has(n.deckId)).length;
        } else {
          affectedCardCount = deleteConfirm.ids.length;
        }

        return (
          <div
            className="fixed inset-0 z-50 bg-black/55 backdrop-blur-xs flex items-center justify-center p-4"
            onClick={() => setDeleteConfirm(null)}
          >
            <div
              role="alertdialog"
              aria-modal="true"
              aria-label="Confirm deletion"
              onClick={(e) => e.stopPropagation()}
              className="w-full max-w-md rounded-2xl p-6 rush-card space-y-4"
            >
              <div className="space-y-1.5">
                <h2 className="text-lg font-bold">
                  Move {isDecks ? `${totalDeckCount} deck${totalDeckCount === 1 ? '' : 's'}` : `${affectedCardCount} card${affectedCardCount === 1 ? '' : 's'}`} to Trash?
                </h2>
                {isDecks ? (
                  <p className="text-sm leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                    {affectedSubdeckCount > 0
                      ? `This includes ${affectedSubdeckCount} nested subdeck${affectedSubdeckCount === 1 ? '' : 's'}. `
                      : ''}
                    {affectedCardCount > 0 || affectedNoteCount > 0
                      ? `Their ${affectedCardCount} card${affectedCardCount === 1 ? '' : 's'} and ${affectedNoteCount} note${affectedNoteCount === 1 ? '' : 's'} will be kept intact with full review history inside Trash until restored or permanently deleted.`
                      : 'You can restore deleted decks anytime from Trash or press Ctrl+Z to undo.'}
                  </p>
                ) : (
                  <p className="text-sm leading-relaxed" style={{ color: 'var(--rush-on-muted)' }}>
                    Selected cards will be moved to Trash with their review history preserved. You can restore them anytime from Trash or press Ctrl+Z to undo.
                  </p>
                )}
              </div>
              <div className="flex justify-end gap-2 pt-1">
                <button
                  type="button"
                  onClick={() => setDeleteConfirm(null)}
                  className="px-4 py-2 rounded-xl text-sm font-medium"
                  style={{ backgroundColor: 'var(--rush-surface-2)' }}
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={() => {
                    if (isDecks) executeBulkDeleteDecks(deleteConfirm.ids);
                    else executeBulkDeleteCards(deleteConfirm.ids);
                  }}
                  className="px-4 py-2 rounded-xl text-sm font-semibold bg-red-600 text-white hover:bg-red-700"
                >
                  Move to Trash
                </button>
              </div>
            </div>
          </div>
        );
      })()}

      {/* Cross-device conflict resolution dialog */}
      {pendingConflict && (
        <SyncConflictDialog
          mergeResult={pendingConflict.result}
          onResolveAll={(choice) =>
            finalizeConflictResolution(
              Object.fromEntries(pendingConflict.result.conflicts.map((c) => [c.key, choice])),
            )
          }
          onResolveIndividual={(choices) => finalizeConflictResolution(choices)}
          onCancel={() => {
            setPendingConflict(null);
            setSyncState('CONFLICT');
            notify('Sync paused — neither device was overwritten.');
          }}
        />
      )}

      {/* Subtle toast feedback */}
      {toast && (
        <div
          role="status"
          className="fixed bottom-18 md:bottom-6 right-4 z-[70] px-4 py-2.5 rounded-xl text-xs font-medium shadow-lg rush-card"
        >
          {toast}
        </div>
      )}
    </div>
  );
}
