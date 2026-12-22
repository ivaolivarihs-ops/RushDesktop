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

- **App Icon:** Uses the exact monochrome silver/chrome Black Glossy Android XML vector (`public/assets/rush-icons/dark_glassy_gloss.svg` / `ic_rush_icon_dark_glassy_gloss_96bc26bd.xml`) rasterized to multi-size `electron/icon.ico` (16–256px) and `electron/icon.png` (512px) for the Windows installer, Start Menu, desktop shortcut, taskbar, and application window.
- **Full Android Feature Parity:** Includes Home (Study Heatmap + Weekly Diagnostic due card), All Decks (search/filter/sort/grid-list), Favorites, Recently Studied, 3-tier Categories (`Program → Course → Topic`), Statistics & Progress (Two-Column Course Topic Organizer), Smart Weekly Diagnostic Assessment (adaptive 45/30/25 mix, isolated 60s timer), Trash & Restore, independent Study Timers (`Flashcards` 15s / `MCQ` 40s) with bundled pop sound and red expiry border, reversible Previous Card snapshots, MCQ Cram white selection outline + manual `WRONG`/`RIGHT` grading + Cram Results screen, FSRS-6 settings, Undo/Redo (`Ctrl+Z` / `Ctrl+Y`), Deck Notes, and `.rush`/`.apkg`/Google Drive sync.

## Keyboard Shortcuts

- **Global:** `Ctrl+K` Search · `Ctrl+N` New Deck · `Ctrl+E` Export · `Ctrl+I` Import · `Ctrl+Shift+S` Sync & Backup · `Ctrl+Z` / `Ctrl+Y` Undo/Redo · `Esc` Close Dialog
- **Reviewer:** `Space` / `Enter` Reveal · `A`–`H` Multiple Choice · `←` Previous Card · `1`–`4` Recall Rate (or `1`/`2`/`S` Cram MCQ) · `Esc` Exit

## Building the Windows `.exe`

### Automated CI (GitHub Actions)

`.github/workflows/build-windows-exe.yml` runs on `windows-latest` and builds:
- NSIS Installer: `RUSH-Setup-${version}-x64.exe`
- Portable Executable: `RUSH-Portable-${version}-x64.exe`

Both include `.rush` and `.apkg` file associations and SHA-256 verification checksums. The existing Android workflow (`.github/workflows/build-android-apk.yml`) remains unchanged.

### Differential In-App Updates (GitHub Releases)

`.github/workflows/release-windows-differential.yml` is a separate release workflow that publishes Windows NSIS differential update assets directly to GitHub Releases:
- `RUSH-Setup-${version}-x64.exe`
- `RUSH-Setup-${version}-x64.exe.blockmap` (block hashes for delta downloads)
- `latest.yml` (version metadata and SHA-512 integrity check)

Trigger it by pushing a tag (for example `git tag v2.2.1 && git push origin v2.2.1`) or running **Release RUSH Windows Desktop (Differential Updates)** manually from GitHub Actions (`workflow_dispatch`) with an optional `version` and `prerelease` input.

Installed Windows desktop copies check GitHub Releases via `electron-updater` (**Settings → App Updates** or **Help → Check for Updates...**) and download **only the changed byte ranges** from the release instead of the full installer. The GitHub repository must be **Public** for unauthenticated in-app updates (or set `RUSH_GH_TOKEN` / `GH_TOKEN` as a Windows user environment variable if keeping the repo private).

### Local Windows Build

```bash
npm install
npx tsx --test src/utils/*.test.ts
npm run lint
npm run build
npm --prefix desktop install
npm --prefix desktop run build:win
```

Electron dependencies are isolated inside `desktop/package.json` so the web build stays lightweight.

## Current Limitations

- **`.exe` packaging & Android Gradle builds:** This Linux web container cannot execute Windows `electron-builder` packaging or Android Gradle builds locally. Run `.github/workflows/build-windows-exe.yml` / `.github/workflows/build-android-apk.yml` on GitHub Actions (or build locally on Windows/Android Studio) to produce the final `.exe` and `.apk` binaries.
- **Google Drive OAuth:** Drive sync accepts a user-provided OAuth Bearer access token in memory (`drive.file` / `drive` scope) with no hardcoded client secrets. Set `VITE_GOOGLE_OAUTH_CLIENT_ID` in your own environment when wiring an interactive OAuth flow.
