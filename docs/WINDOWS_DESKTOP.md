# RUSH Windows Desktop (`.exe`)

RUSH Desktop extends the existing RUSH Android application into a native Windows desktop application powered by Electron while keeping the exact same data model, `.rush` archive contract, `.apkg` import/export support, FSRS-6 scheduler, and Google Drive synchronization hierarchy.

## Compatibility Guarantees

- **`.rush` Native Archive (v1–v4):** Reads and writes Android `.rush` archives losslessly, including `manifest.json` (`programCount`, `courseCount`, `topicCount`, `historyCount`), `payload.json` (categories with 3-tier `level`, decks with `programCategoryId`/`courseCategoryId`/`topicCategoryId`, cards, notes, review history, `fsrsParameterSets`, and preserved Android tables `settings`, `diagnosticAssessments`, `diagnosticQuestionResults`, `cramSessions`, `cramQuestionStates`, `activityLogs`), plus `images/` and `note_attachments/` binary media. Future unsupported versions (v5+) are rejected cleanly.
- **`.apkg` Compatibility:** Preserves Anki `.apkg` export/import with `rush_categories_meta.json` (including `deckTierAssignments`) and `rush_notes_media/*`.
- **Google Drive Layout:** Uses Android's exact folder hierarchy without sidecar `.rushmeta.json` files:
  - `RUSH/Sync/rush_sync_latest.rush` (atomic staged temp upload `.rush_sync_staging_<ts>.tmp` + size check)
  - `RUSH/Backups/HH-mm-ss_DD-MM-YYYY RUSH Backup.rush`
- **FSRS-6 Scheduling:** Implements Android's FSRS4Anki v6.1.3 21-parameter engine (`src/utils/fsrsScheduler.ts`) so cards reviewed on Android and Windows produce identical intervals, difficulty, stability, and due dates.
- **Native Windows Storage:** In Electron, collection JSON and binary attachments persist atomically inside `%APPDATA%/rush-data` (`electron/main.cjs`). On the web, it falls back seamlessly to `localStorage` + `IndexedDB`.

## Intelligent Cross-Device Sync & Conflict Resolution

1. **Non-conflicting Auto-Merge:** 3-way snapshot diffing (`src/utils/syncEngine.ts`) automatically merges independent creates, edits, and deletes across categories, decks, cards, and notes.
2. **Digest Deduplication:** Content digests ignore volatile timestamps and `BACKUP_SYNCED` activity logs to avoid redundant full uploads.
3. **Deterministic FSRS-6 Replay:** When both Android and Windows review the same card offline, review events are unioned by ID and replayed in chronological `(reviewedAt, id)` order through FSRS-6.
4. **Conflict Resolution Dialog:** Overlapping content edits (`BOTH_MODIFIED`), delete-vs-edit collisions (`DELETE_VS_EDIT`), and colliding review IDs (`REVIEW_COLLISION`) open **Synchronization Conflict Detected** with:
   - **Keep PC Changes**
   - **Keep Android Changes**
   - **Review Differences** (per-record field diff & choice toggles)
5. **Resumable Checkpointing:** Interrupted uploads record checkpoint stages so users can safely resume without losing local state.

## Keyboard Shortcuts

- **Global:** `Ctrl+K` Search · `Ctrl+N` New Deck · `Ctrl+E` Export · `Ctrl+I` Import · `Ctrl+Shift+S` Sync & Backup · `Esc` Close Dialog
- **Reviewer:** `Space` / `Enter` Reveal · `A`–`H` Multiple Choice · `1`–`4` Recall Rate (or `1`–`3` Cram Tag) · `Esc` Exit

## Building the Windows `.exe`

### Automated CI (GitHub Actions)

`.github/workflows/build-windows-exe.yml` runs on `windows-latest` and builds:
- NSIS Installer: `RUSH-Setup-${version}-x64.exe`
- Portable Executable: `RUSH-Portable-${version}-x64.exe`

Both include `.rush` and `.apkg` file associations and SHA-256 verification checksums. The existing Android workflow (`.github/workflows/build-android-apk.yml`) remains unchanged.

### Local Windows Build

```bash
npm install
npx tsx --test src/utils/rushfileEngine.test.ts src/utils/documentSearch.test.ts src/utils/fsrsScheduler.test.ts src/utils/syncEngine.test.ts
npm run lint
npm run build
npm --prefix desktop install
npm --prefix desktop run build:win
```

Electron dependencies are isolated inside `desktop/package.json` so the web build stays lightweight.

## Current Limitations

- **`.exe` packaging & Android Gradle builds:** This Linux web container cannot execute Windows `electron-builder` packaging or Android Gradle builds locally. Run `.github/workflows/build-windows-exe.yml` / `.github/workflows/build-android-apk.yml` on GitHub Actions (or build locally on Windows/Android Studio) to produce the final `.exe` and `.apk` binaries.
- **Google Drive OAuth:** Drive sync accepts a user-provided OAuth Bearer access token in memory (`drive.file` / `drive` scope) with no hardcoded client secrets. Set `VITE_GOOGLE_OAUTH_CLIENT_ID` in your own environment when wiring an interactive OAuth flow.
